package com.tingfeng.util.java.base.concurrent;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class BaseFrequencyHelperTest {

    @Test(timeout = 3000)
    public void testWithinLimitThenOverLimit() {
        for (int attempt = 0; attempt < 3; attempt++) {
            long startSecond = System.currentTimeMillis() / 1000L;
            FrequencyLimitHelper<Void> helper = new FrequencyLimitHelper<>(3, (count, max) -> 1L);
            boolean matched = !helper.isRateLimited()
                    && !helper.isRateLimited()
                    && !helper.isRateLimited()
                    && helper.isRateLimited()
                    && helper.isRateLimited();
            if (matched && System.currentTimeMillis() / 1000L == startSecond) {
                return;
            }
        }
        Assert.fail("限流阈值内应返回 false，超出后应返回 true");
    }

    @Test(timeout = 3000)
    public void testNegativeMaxCountMeansUnlimited() {
        FrequencyLimitHelper<Void> helper = new FrequencyLimitHelper<>(-1, (count, max) -> 1L);
        for (int i = 0; i < 100; i++) {
            Assert.assertFalse("secondMaxCount < 0 应不限制", helper.isRateLimited());
        }
    }

    @Test(timeout = 3000)
    public void testCrossSecondResetsCount() throws InterruptedException {
        for (int attempt = 0; attempt < 3; attempt++) {
            long startSecond = System.currentTimeMillis() / 1000L;
            FrequencyLimitHelper<Void> helper = new FrequencyLimitHelper<>(1, (count, max) -> 1L);
            if (helper.isRateLimited() || !helper.isRateLimited()
                    || System.currentTimeMillis() / 1000L != startSecond) {
                continue;
            }
            while (System.currentTimeMillis() / 1000L == startSecond) {
                Thread.sleep(5);
            }
            Assert.assertFalse("跨秒后应重新计数", helper.isRateLimited());
            return;
        }
        Assert.fail("跨秒测试未能完成");
    }

    @Test(timeout = 3000)
    public void testWaitIfRateLimitedInterruptRestoresFlag() throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            long startSecond = System.currentTimeMillis() / 1000L;
            FrequencyLimitHelper<Void> helper = new FrequencyLimitHelper<>(0, (count, max) -> 50L);
            Assert.assertTrue(helper.isRateLimited());
            if (System.currentTimeMillis() / 1000L != startSecond) {
                continue;
            }
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            AtomicBoolean restoredFlag = new AtomicBoolean(false);
            Thread worker = new Thread(() -> {
                try {
                    helper.waitIfRateLimited();
                } catch (Throwable e) {
                    thrown.set(e);
                    restoredFlag.set(Thread.currentThread().isInterrupted());
                }
            });
            worker.start();
            Thread.sleep(20);
            worker.interrupt();
            worker.join(1000);
            if (System.currentTimeMillis() / 1000L != startSecond) {
                continue;
            }
            Assert.assertTrue("应抛出 InterruptedException", thrown.get() instanceof InterruptedException);
            Assert.assertTrue("应恢复中断标志", restoredFlag.get());
            return;
        }
        Assert.fail("中断恢复测试未能完成");
    }

    @Test(timeout = 3000)
    public void testSleepCalculatorReceivesCountAndMax() {
        AtomicInteger capturedCount = new AtomicInteger();
        AtomicInteger capturedMax = new AtomicInteger();
        BaseFrequencyHelper helper = new BaseFrequencyHelper(2) {
            @Override
            public long getSleepTimeWhileOverMaxCount(int incrementalCount, int secondMaxCount) {
                capturedCount.set(incrementalCount);
                capturedMax.set(secondMaxCount);
                return 0L; // <= 0 时按 1ms 处理，避免忙等
            }
        };
        Assert.assertFalse(helper.isRateLimited());
        Assert.assertFalse(helper.isRateLimited());
        Assert.assertTrue(helper.isRateLimited());
        try {
            helper.waitIfRateLimited();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Assert.fail("不应被中断");
        }
        Assert.assertEquals(2, capturedMax.get());
        Assert.assertTrue("应传入当前计数", capturedCount.get() >= 3);
    }

    @Test(timeout = 5000)
    public void testConcurrentCalls() {
        FrequencyLimitHelper<Void> helper = new FrequencyLimitHelper<>(100000, (count, max) -> 1L);
        TestUtils.runConcurrentTest(8, 500, (threadNo, cycle) -> helper.isRateLimited(), 3000L);

        FrequencyLimitHelper<Void> waitHelper = new FrequencyLimitHelper<>(1000, (count, max) -> 1L);
        TestUtils.runConcurrentTest(6, 10, (threadNo, cycle) -> {
            try {
                waitHelper.waitIfRateLimited();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        }, 3000L);
    }
}
