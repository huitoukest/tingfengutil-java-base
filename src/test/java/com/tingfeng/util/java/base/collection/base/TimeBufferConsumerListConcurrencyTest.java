package com.tingfeng.util.java.base.collection.base;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

public class TimeBufferConsumerListConcurrencyTest {

    @Test(timeout = 5000)
    public void testNullElementSupported() throws InterruptedException {
        List<Object> consumed = new ArrayList<>();
        CountDownLatch latch = new CountDownLatch(1);
        TimeBufferConsumerList<Object> buffer = new TimeBufferConsumerList<>(10, 2, 2000, true, list -> {
            synchronized (consumed) {
                consumed.addAll(list);
            }
            latch.countDown();
        });
        try {
            buffer.add(null);
            buffer.add(7);
            Assert.assertTrue("应消费含 null 的批次", latch.await(1, TimeUnit.SECONDS));
            synchronized (consumed) {
                Assert.assertEquals(2, consumed.size());
                Assert.assertTrue(consumed.contains(null));
                Assert.assertTrue(consumed.contains(7));
            }
        } finally {
            buffer.shutdown();
        }
    }

    @Test(timeout = 10000)
    public void testConcurrentAddNoLossNoDuplicateAndBatchLimit() throws InterruptedException {
        final int threadCount = 4;
        final int cycle = 50;
        final int total = threadCount * cycle;
        final int batchSize = 16;
        AtomicIntegerArray seen = new AtomicIntegerArray(total);
        AtomicInteger consumedCount = new AtomicInteger(0);
        AtomicInteger maxBatchSize = new AtomicInteger(0);

        TimeBufferConsumerList<Integer> buffer = new TimeBufferConsumerList<>(10, batchSize, 100, true, list -> {
            maxBatchSize.accumulateAndGet(list.size(), Math::max);
            for (Integer value : list) {
                seen.incrementAndGet(value);
            }
            consumedCount.addAndGet(list.size());
        });
        try {
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(threadCount);
            for (int t = 0; t < threadCount; t++) {
                final int threadNo = t;
                new Thread(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < cycle; i++) {
                            buffer.add(threadNo * cycle + i);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                }).start();
            }
            start.countDown();
            Assert.assertTrue("添加线程应完成", done.await(3, TimeUnit.SECONDS));

            long deadline = System.currentTimeMillis() + 3000;
            while (consumedCount.get() < total && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            Assert.assertEquals("不应丢失元素", total, consumedCount.get());
            for (int i = 0; i < total; i++) {
                Assert.assertEquals("元素不应重复消费: " + i, 1, seen.get(i));
            }
            Assert.assertTrue("单批不应超过 batchSize", maxBatchSize.get() <= batchSize);
        } finally {
            buffer.shutdown();
        }
    }
}
