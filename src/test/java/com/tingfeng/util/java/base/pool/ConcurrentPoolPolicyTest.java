package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.support.test.TestUtils;
import com.tingfeng.util.java.base.support.test.DeadlockResult;
import com.tingfeng.util.java.base.support.test.ExpectedInterruptBehavior;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 获取策略、等待队列、超时、中断与统计行为测试
 */
public class ConcurrentPoolPolicyTest {

    private static PoolConfig config(MemberAcquirePolicy policy, int core, int max, int queue, long acquireTimeoutMs) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .memberAcquirePolicy(policy)
                .waitQueueCapacity(queue)
                .acquireTimeout(acquireTimeoutMs, TimeUnit.MILLISECONDS)
                .keepAlive(1, TimeUnit.HOURS)
                .maintenanceInterval(10, TimeUnit.SECONDS)
                .build();
    }

    private static PoolMemberSource<Object> simpleSource() {
        return new PoolMemberSource<Object>() {
            @Override
            public Object acquire() {
                return new Object();
            }

            @Override
            public void release(Object member) {
            }
        };
    }

    private static boolean awaitLatch(CountDownLatch latch, long timeoutMs) {
        return TestUtils.runWithTimeout(() -> {
            try {
                return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }, timeoutMs + 1000).getResult();
    }

    private static boolean awaitCondition(BooleanSupplierLike condition, long timeoutMs) {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.get()) {
                return true;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return condition.get();
            }
        }
        return condition.get();
    }

    private interface BooleanSupplierLike {
        boolean get();
    }

    private static final class AcquireTask {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Object> result = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();

        AcquireTask(final Pool<Object> pool) {
            Thread thread = new Thread(() -> {
                try {
                    result.set(pool.acquire());
                } catch (Throwable e) {
                    error.set(e);
                } finally {
                    done.countDown();
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        boolean awaitDone(long timeoutMs) {
            return awaitLatch(done, timeoutMs);
        }
    }

    private static final class Cleanup implements AutoCloseable {
        final Pool<Object> pool;
        final List<Object> held = new ArrayList<>();
        final List<AcquireTask> tasks = new ArrayList<>();

        Cleanup(Pool<Object> pool) {
            this.pool = pool;
        }

        void track(Object member) {
            if (member != null) {
                held.add(member);
            }
        }

        AcquireTask task() {
            AcquireTask task = new AcquireTask(pool);
            tasks.add(task);
            return task;
        }

        void release(Object member) {
            try {
                pool.release(member);
            } catch (RuntimeException ignored) {
                // 清理阶段忽略非法归还或关闭后的异常
            }
        }

        @Override
        public void close() {
            for (Object member : new ArrayList<>(held)) {
                release(member);
            }
            for (AcquireTask task : tasks) {
                if (task.result.get() != null) {
                    release(task.result.get());
                }
            }
            pool.shutdownNow();
            try {
                pool.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    public void testQueueFirstFullScenario() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 2, 5, 3, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object o1 = pool.acquire();
            Object o2 = pool.acquire();
            c.track(o1);
            c.track(o2);
            Assert.assertEquals(2, pool.stats().getAcquiredCount());

            AcquireTask w1 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
            AcquireTask w2 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 2, 5000));
            AcquireTask w3 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 3, 5000));
            Assert.assertEquals(2, pool.stats().getAcquiredCount());
            Assert.assertEquals(2, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getIdleCount());

            c.release(o1);
            Assert.assertTrue("释放应直接交接给队首", w1.awaitDone(5000));
            Assert.assertNull(w1.error.get());
            Assert.assertSame(o1, w1.result.get());
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 2, 5000));
            Assert.assertEquals(2, pool.stats().getAcquiredCount());
            Assert.assertEquals(2, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getIdleCount());

            AcquireTask w4 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 3, 5000));
            Assert.assertEquals(2, pool.stats().getAcquiredCount());

            AcquireTask w5 = c.task();
            Assert.assertTrue("队列满且总数小于 max 时应扩容", w5.awaitDone(5000));
            Object m3 = w5.result.get();
            Assert.assertNotNull(m3);
            c.track(m3);
            AcquireTask w6 = c.task();
            Assert.assertTrue(w6.awaitDone(5000));
            Object m4 = w6.result.get();
            c.track(m4);
            AcquireTask w7 = c.task();
            Assert.assertTrue(w7.awaitDone(5000));
            Object m5 = w7.result.get();
            c.track(m5);

            PoolStats peak = pool.stats();
            Assert.assertEquals(5, peak.getPoolSize());
            Assert.assertEquals(5, peak.getActiveCount());
            Assert.assertEquals(0, peak.getIdleCount());
            Assert.assertEquals(5, peak.getAcquiredCount());
            Assert.assertEquals(5, peak.getLargestPoolSize());
            Assert.assertEquals(3, peak.getWaitQueueSize());

            AcquireTask w8 = c.task();
            Assert.assertTrue("队列满且总数达到 max 时应立即拒绝", w8.awaitDone(5000));
            Assert.assertTrue(w8.error.get() instanceof PoolRejectedException);
            Assert.assertEquals(3, pool.stats().getWaitQueueSize());
            Assert.assertEquals(5, pool.stats().getActiveCount());

            c.release(o2);
            Assert.assertTrue(w2.awaitDone(5000));
            Assert.assertSame(o2, w2.result.get());
            c.release(o1);
            Assert.assertTrue(w3.awaitDone(5000));
            Assert.assertSame(o1, w3.result.get());
            c.release(m3);
            Assert.assertTrue(w4.awaitDone(5000));
            Assert.assertSame(m3, w4.result.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());

            for (Object member : Arrays.asList(m4, m5, o2, o1, m3)) {
                c.release(member);
            }
            PoolStats settled = pool.stats();
            Assert.assertEquals(5, settled.getPoolSize());
            Assert.assertEquals(0, settled.getActiveCount());
            Assert.assertEquals(5, settled.getIdleCount());
            Assert.assertEquals(0, settled.getWaitQueueSize());
            Assert.assertEquals(5, settled.getAcquiredCount());
            Assert.assertEquals(5, settled.getLargestPoolSize());
        }
        Assert.assertEquals(5, pool.stats().getReleasedCount());
        Assert.assertEquals(0, pool.stats().getPoolSize());
    }

    @Test
    public void testMaxMemberFirstFullScenario() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.MAX_MEMBER_FIRST, 2, 5, 3, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object o1 = pool.acquire();
            Object o2 = pool.acquire();
            c.track(o1);
            c.track(o2);

            AcquireTask w1 = c.task();
            Assert.assertTrue("核心满后应先获取到 max", w1.awaitDone(5000));
            Object m3 = w1.result.get();
            Assert.assertNotNull(m3);
            c.track(m3);
            Assert.assertEquals(3, pool.stats().getAcquiredCount());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());

            AcquireTask w2 = c.task();
            Assert.assertTrue(w2.awaitDone(5000));
            Object m4 = w2.result.get();
            c.track(m4);
            AcquireTask w3 = c.task();
            Assert.assertTrue(w3.awaitDone(5000));
            Object m5 = w3.result.get();
            c.track(m5);

            PoolStats peak = pool.stats();
            Assert.assertEquals(5, peak.getAcquiredCount());
            Assert.assertEquals(5, peak.getActiveCount());
            Assert.assertEquals(5, peak.getLargestPoolSize());
            Assert.assertEquals(0, peak.getWaitQueueSize());

            AcquireTask w4 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
            AcquireTask w5 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 2, 5000));
            AcquireTask w6 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 3, 5000));
            Assert.assertEquals(5, pool.stats().getAcquiredCount());
            Assert.assertEquals(5, pool.stats().getActiveCount());

            AcquireTask w7 = c.task();
            Assert.assertTrue("max 与队列均满时应立即拒绝", w7.awaitDone(5000));
            Assert.assertTrue(w7.error.get() instanceof PoolRejectedException);
            Assert.assertEquals(3, pool.stats().getWaitQueueSize());

            c.release(o2);
            Assert.assertTrue(w4.awaitDone(5000));
            Assert.assertSame(o2, w4.result.get());
            c.release(o1);
            Assert.assertTrue(w5.awaitDone(5000));
            Assert.assertSame(o1, w5.result.get());
            c.release(m3);
            Assert.assertTrue(w6.awaitDone(5000));
            Assert.assertSame(m3, w6.result.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());

            for (Object member : Arrays.asList(m4, m5, o2, o1, m3)) {
                c.release(member);
            }
            PoolStats settled = pool.stats();
            Assert.assertEquals(5, settled.getPoolSize());
            Assert.assertEquals(5, settled.getIdleCount());
            Assert.assertEquals(0, settled.getActiveCount());
            Assert.assertEquals(5, settled.getAcquiredCount());
        }
        Assert.assertEquals(5, pool.stats().getReleasedCount());
    }

    @Test
    public void testCoreEqualsMaxBehavesSameForBothPolicies() {
        for (MemberAcquirePolicy policy : MemberAcquirePolicy.values()) {
            ConcurrentPool<Object> pool = new ConcurrentPool<>(
                    config(policy, 2, 2, 1, 0), simpleSource());
            try (Cleanup c = new Cleanup(pool)) {
                Object a = pool.acquire();
                Object b = pool.acquire();
                c.track(a);
                c.track(b);
                Assert.assertEquals(2, pool.stats().getAcquiredCount());

                AcquireTask w1 = c.task();
                Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
                Assert.assertEquals(2, pool.stats().getAcquiredCount());

                AcquireTask w2 = c.task();
                Assert.assertTrue(w2.awaitDone(5000));
                Assert.assertTrue(w2.error.get() instanceof PoolRejectedException);
                Assert.assertEquals(1, pool.stats().getWaitQueueSize());

                c.release(a);
                Assert.assertTrue(w1.awaitDone(5000));
                Assert.assertSame(a, w1.result.get());
                Assert.assertEquals(0, pool.stats().getWaitQueueSize());
                Assert.assertEquals(2, pool.stats().getAcquiredCount());
            }
        }
    }

    @Test
    public void testCoreZeroBootstrapThenNoQueueAcquiresUpToMax() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 0, 2, 0, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Assert.assertEquals(0, pool.stats().getPoolSize());
            Object first = pool.acquire();
            c.track(first);
            PoolStats afterBootstrap = pool.stats();
            Assert.assertEquals(1, afterBootstrap.getPoolSize());
            Assert.assertEquals(1, afterBootstrap.getAcquiredCount());
            Assert.assertEquals(1, afterBootstrap.getActiveCount());
            Assert.assertEquals(1, afterBootstrap.getLargestPoolSize());

            Object second = pool.acquire();
            c.track(second);
            Assert.assertNotSame(first, second);
            Assert.assertEquals(2, pool.stats().getAcquiredCount());
            Assert.assertEquals(2, pool.stats().getActiveCount());

            c.release(first);
            c.release(second);
            Assert.assertEquals(2, pool.stats().getIdleCount());
            // 线程本地空闲缓存为 LIFO，后归还的成员优先复用
            Assert.assertSame(second, pool.acquire());
            Assert.assertEquals(2, pool.stats().getAcquiredCount());
        }
    }

    @Test
    public void testCoreZeroBootstrapThenFollowsCoreZeroQueueRule() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 0, 2, 2, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object first = pool.acquire();
            c.track(first);
            Assert.assertEquals(1, pool.stats().getAcquiredCount());

            AcquireTask waiter = c.task();
            Assert.assertTrue("core=0 时首个成员之后应进入队列",
                    awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
            Assert.assertEquals(1, pool.stats().getAcquiredCount());
            Assert.assertFalse(waiter.awaitDone(100));

            c.release(first);
            Assert.assertTrue(waiter.awaitDone(5000));
            Assert.assertSame(first, waiter.result.get());
            Assert.assertEquals(1, pool.stats().getAcquiredCount());
        }
    }

    @Test
    public void testQueueCapacityZeroNeverQueues() {
        for (MemberAcquirePolicy policy : MemberAcquirePolicy.values()) {
            ConcurrentPool<Object> pool = new ConcurrentPool<>(
                    config(policy, 2, 3, 0, 0), simpleSource());
            try (Cleanup c = new Cleanup(pool)) {
                Object a = pool.acquire();
                Object b = pool.acquire();
                c.track(a);
                c.track(b);

                AcquireTask w1 = c.task();
                Assert.assertTrue(w1.awaitDone(5000));
                Object extra = w1.result.get();
                Assert.assertNotNull(extra);
                c.track(extra);
                Assert.assertEquals(3, pool.stats().getAcquiredCount());
                Assert.assertEquals(0, pool.stats().getWaitQueueSize());

                AcquireTask w2 = c.task();
                Assert.assertTrue(w2.awaitDone(5000));
                Assert.assertTrue(w2.error.get() instanceof PoolRejectedException);
                PoolStats stats = pool.stats();
                Assert.assertEquals(3, stats.getAcquiredCount());
                Assert.assertEquals(3, stats.getActiveCount());
                Assert.assertEquals(0, stats.getIdleCount());
                Assert.assertEquals(0, stats.getWaitQueueSize());
            }
        }
    }

    @Test
    public void testUnboundedQueueQueueFirstNeverExceedsCore() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 2, 5, Integer.MAX_VALUE, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object a = pool.acquire();
            Object b = pool.acquire();
            c.track(a);
            c.track(b);

            AcquireTask w1 = c.task();
            // 确保 w1 先进入等待队列，避免线程调度导致 w2 先入队使后续 FIFO 交接断言不稳定
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
            AcquireTask w2 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 2, 5000));
            Assert.assertEquals(2, pool.stats().getAcquiredCount());
            Assert.assertEquals(2, pool.stats().getPoolSize());

            c.release(a);
            Assert.assertTrue(w1.awaitDone(5000));
            Assert.assertSame(a, w1.result.get());
            c.release(b);
            Assert.assertTrue(w2.awaitDone(5000));
            Assert.assertSame(b, w2.result.get());

            PoolStats stats = pool.stats();
            Assert.assertEquals(2, stats.getAcquiredCount());
            Assert.assertEquals(2, stats.getLargestPoolSize());
            Assert.assertEquals(0, stats.getWaitQueueSize());
        }
    }

    @Test
    public void testTryAcquireTimeoutReleasesWaitSlotWithoutLosingQueuedWaiter() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 2, 5000), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object held = pool.acquire();
            c.track(held);
            AcquireTask waiter = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));

            Assert.assertNull("tryAcquire 超时应返回 null", pool.tryAcquire(120, TimeUnit.MILLISECONDS));
            Assert.assertEquals("等待位应释放，排队中的线程仍在等待", 1, pool.stats().getWaitQueueSize());

            c.release(held);
            Assert.assertTrue(waiter.awaitDone(5000));
            Assert.assertSame(held, waiter.result.get());
            c.release(held);

            Object again = pool.acquire();
            Assert.assertSame(held, again);
            Assert.assertEquals("超时不应造成成员丢失或重复获取", 1, pool.stats().getAcquiredCount());
            c.release(again);
        }
    }

    @Test
    public void testConfiguredAcquireTimeoutThrowsAndReleasesWaitSlot() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 2, 150), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object held = pool.acquire();
            c.track(held);

            AtomicReference<Throwable> caught = new AtomicReference<>();
            String outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 5000).getResult();
            Assert.assertEquals("thrown", outcome);
            Assert.assertTrue(caught.get() instanceof PoolAcquireTimeoutException);
            Assert.assertEquals("超时后等待位应归零", 0, pool.stats().getWaitQueueSize());

            c.release(held);
            Object again = pool.acquire();
            Assert.assertSame(held, again);
            Assert.assertEquals("超时不应造成成员丢失或重复获取", 1, pool.stats().getAcquiredCount());
            c.release(again);
        }
    }

    @Test
    public void testTryAcquireTimeoutZeroAndNegative() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 2, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            try {
                pool.tryAcquire(-1, TimeUnit.MILLISECONDS);
                Assert.fail("负超时应抛出 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // expected
            }

            Object held = pool.acquire();
            c.track(held);
            Assert.assertNull("0 超时且无空闲成员时应立即返回 null", pool.tryAcquire(0, TimeUnit.MILLISECONDS));
            Assert.assertNull("超时后应返回 null", pool.tryAcquire(120, TimeUnit.MILLISECONDS));
            Assert.assertTrue("tryAcquire 超时不应残留等待位",
                    awaitCondition(() -> pool.stats().getWaitQueueSize() == 0, 1000));

            c.release(held);
            Assert.assertSame("有空闲成员时 0 超时也应立即成功", held, pool.tryAcquire(0, TimeUnit.MILLISECONDS));
            c.release(held);
            Assert.assertEquals(1, pool.stats().getAcquiredCount());
        }
    }

    @Test
    public void testInterruptWhileWaitingRestoresFlagAndReleasesWaitSlot() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 2, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object held = pool.acquire();
            c.track(held);

            final AtomicReference<Throwable> caught = new AtomicReference<>();
            final AtomicBoolean interruptedObserved = new AtomicBoolean();
            final CountDownLatch done = new CountDownLatch(1);
            Thread waiter = new Thread(() -> {
                try {
                    pool.acquire();
                } catch (Throwable e) {
                    caught.set(e);
                } finally {
                    interruptedObserved.set(Thread.currentThread().isInterrupted());
                    done.countDown();
                }
            });
            waiter.setDaemon(true);
            waiter.start();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));

            waiter.interrupt();
            Assert.assertTrue("被中断的等待线程应退出", awaitLatch(done, 5000));
            Assert.assertTrue(caught.get() instanceof PoolException);
            Assert.assertTrue("cause 应为 InterruptedException", caught.get().getCause() instanceof InterruptedException);
            Assert.assertTrue("应恢复线程中断标记", interruptedObserved.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertEquals(1, pool.stats().getPoolSize());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(1, pool.stats().getAcquiredCount());

            c.release(held);
            Object again = pool.acquire();
            Assert.assertSame(held, again);
            Assert.assertEquals(1, pool.stats().getAcquiredCount());
            c.release(again);
        }
    }

    @Test
    public void testInterruptResponseHelperOnSaturatedPool() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 0, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object held = pool.acquire();
            c.track(held);
            TestUtils.testInterruptResponse(() -> {
                try {
                    pool.acquire();
                } catch (PoolException e) {
                    // 预期的中断响应
                }
            }, ExpectedInterruptBehavior.SET_FLAG_ONLY);
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
        }
    }

    @Test
    public void testReleaseHandsSameInstanceToQueueHeadInFifoOrder() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 3, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object member = pool.acquire();
            c.track(member);
            AcquireTask w1 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));
            AcquireTask w2 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 2, 5000));
            AcquireTask w3 = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 3, 5000));

            c.release(member);
            Assert.assertTrue(w1.awaitDone(5000));
            Assert.assertSame(member, w1.result.get());
            Assert.assertEquals(2, pool.stats().getWaitQueueSize());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(1, pool.stats().getActiveCount());

            c.release(member);
            Assert.assertTrue(w2.awaitDone(5000));
            Assert.assertSame(member, w2.result.get());
            Assert.assertEquals(1, pool.stats().getWaitQueueSize());
            Assert.assertEquals(0, pool.stats().getIdleCount());

            c.release(member);
            Assert.assertTrue(w3.awaitDone(5000));
            Assert.assertSame(member, w3.result.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(1, pool.stats().getActiveCount());

            c.release(member);
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getAcquiredCount());
        }
    }

    @Test
    public void testInvalidReleaseDoesNotChangeStats() {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 0, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object member = pool.acquire();
            c.track(member);
            assertIllegalArgument(() -> pool.release(null));
            assertIllegalArgument(() -> pool.release(new Object()));
            Assert.assertEquals(1, pool.stats().getPoolSize());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(1, pool.stats().getAcquiredCount());

            pool.release(member);
            assertIllegalArgument(() -> pool.release(member));
            PoolStats stats = pool.stats();
            Assert.assertEquals(1, stats.getPoolSize());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(1, stats.getIdleCount());
            Assert.assertEquals(1, stats.getAcquiredCount());
            Assert.assertSame(member, pool.acquire());
            c.release(member);
        }
    }

    @Test
    public void testStatsConservationAndLargestPoolSizeUnderConcurrency() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.MAX_MEMBER_FIRST, 2, 4, 2, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            TestUtils.runConcurrentTest(8, 30, (t, cycle) -> {
                Object member;
                try {
                    member = pool.acquire();
                } catch (PoolRejectedException rejected) {
                    PoolStats s = pool.stats();
                    Assert.assertEquals(s.getPoolSize(), s.getActiveCount() + s.getIdleCount());
                    Assert.assertTrue(s.getPoolSize() + s.getPendingAcquireCount() <= s.getMaximumPoolSize());
                    return;
                }
                try {
                    Assert.assertNotNull(member);
                    PoolStats s = pool.stats();
                    Assert.assertEquals(s.getPoolSize(), s.getActiveCount() + s.getIdleCount());
                    Assert.assertTrue(s.getPoolSize() + s.getPendingAcquireCount() <= s.getMaximumPoolSize());
                } finally {
                    pool.release(member);
                }
            }, 10000);

            DeadlockResult deadlock = TestUtils.testForDeadlock(4, 20, (t, cycle) -> {
                try {
                    pool.accept(m -> {
                    });
                } catch (PoolRejectedException ignored) {
                    // 饱和时拒绝属于预期行为
                }
            }, 10000);
            Assert.assertFalse("不应发生死锁", deadlock.isDeadlockDetected());

            PoolStats settled = pool.stats();
            Assert.assertEquals(0, settled.getActiveCount());
            Assert.assertEquals(0, settled.getWaitQueueSize());
            Assert.assertEquals(0, settled.getPendingAcquireCount());
            Assert.assertEquals(settled.getPoolSize(), settled.getIdleCount());
            Assert.assertEquals(settled.getAcquiredCount(), settled.getPoolSize());
            Assert.assertTrue(settled.getLargestPoolSize() >= 2);
            Assert.assertTrue(settled.getLargestPoolSize() <= settled.getMaximumPoolSize());
            Assert.assertEquals(settled.getAcquiredCount(), settled.getLargestPoolSize());
        }
        PoolStats afterShutdown = pool.stats();
        Assert.assertEquals(0, afterShutdown.getPoolSize());
        Assert.assertEquals(0, afterShutdown.getIdleCount());
        Assert.assertEquals(0, afterShutdown.getActiveCount());
        Assert.assertEquals(afterShutdown.getAcquiredCount(), afterShutdown.getReleasedCount());
    }

    @Test
    public void testShutdownRejectsAcquireAndReleasesAllMembers() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 2, 2, 0, 0), simpleSource());
        try {
            Assert.assertEquals(2, pool.prestartAllCoreMembers());
            pool.shutdown();
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
            Assert.assertTrue(pool.isTerminated());

            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(2, stats.getAcquiredCount());
            Assert.assertEquals(2, stats.getReleasedCount());

            try {
                pool.acquire();
                Assert.fail("关闭后 acquire 应抛出 PoolShutdownException");
            } catch (PoolShutdownException expected) {
                // expected
            }
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testShutdownNowWakesWaiterAndTerminates() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 1, 1, 2, 0), simpleSource());
        try (Cleanup c = new Cleanup(pool)) {
            Object held = pool.acquire();
            c.track(held);
            AcquireTask waiter = c.task();
            Assert.assertTrue(awaitCondition(() -> pool.stats().getWaitQueueSize() == 1, 5000));

            pool.shutdownNow();
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue("shutdownNow 应唤醒等待者", waiter.awaitDone(5000));
            Assert.assertTrue(waiter.error.get() instanceof PoolException);
            c.release(held);

            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
            Assert.assertTrue(pool.isTerminated());
            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(stats.getAcquiredCount(), stats.getReleasedCount());
        }
    }

    @Test
    public void testCloseAutoCloseableShutsDownPool() throws Exception {
        ConcurrentPool<Object> pool;
        try (ConcurrentPool<Object> autoPool = new ConcurrentPool<>(
                config(MemberAcquirePolicy.QUEUE_FIRST, 2, 2, 0, 0), simpleSource())) {
            pool = autoPool;
            Object first = autoPool.acquire();
            Object second = autoPool.acquire();
            Assert.assertEquals(2, autoPool.stats().getAcquiredCount());
            autoPool.release(first);
            autoPool.release(second);
            Assert.assertEquals(2, autoPool.stats().getIdleCount());
        }
        Assert.assertTrue(pool.isShutdown());
        Assert.assertTrue(pool.isTerminated());
        Assert.assertEquals(0, pool.stats().getPoolSize());
        Assert.assertEquals(0, pool.stats().getIdleCount());
        Assert.assertEquals(0, pool.stats().getActiveCount());
        Assert.assertEquals(2, pool.stats().getAcquiredCount());
        Assert.assertEquals(2, pool.stats().getReleasedCount());
    }

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
            Assert.fail("预期抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
