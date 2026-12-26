package com.tingfeng.util.java.base.cache;

import com.tingfeng.util.java.base.support.test.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * SimpleCacheHelper 无锁热点并发测试
 */
public class SimpleCacheHelperConcurrencyTest {

    private static final long TIMEOUT_MS = 15000L;

    /**
     * 高并发 get/set 混合：容量不超限，读到的值均为合法写入格式，无异常
     */
    @Test
    public void testHighConcurrencyGetSetMixed() {
        final int maxSize = 64;
        final SimpleCacheHelper<Integer, String> cache = new SimpleCacheHelper<>(maxSize);
        final AtomicInteger invalidValues = new AtomicInteger(0);

        TestUtils.runConcurrentTestWithBarrier(8, 1000, (threadNo, cycle) -> {
            int key = (threadNo * 31 + cycle) % 128;
            if ((cycle & 1) == 0) {
                cache.set(key, "v-" + threadNo + "-" + cycle);
            } else {
                String value = cache.get(key);
                if (value != null && !value.startsWith("v-")) {
                    invalidValues.incrementAndGet();
                }
            }
        }, TIMEOUT_MS);

        Assert.assertEquals(0, invalidValues.get());
        Assert.assertTrue("size must not exceed maxSize", cache.size() <= maxSize);
        Assert.assertTrue("map key count must not exceed maxSize", cache.keySet().size() <= maxSize);
    }

    /**
     * 满容量高频 get 权重更新并发安全，且伴随新 key 插入触发驱逐后仍不超限
     */
    @Test
    public void testFullCapacityConcurrentWeightUpdates() {
        final int maxSize = 32;
        final SimpleCacheHelper<Integer, String> cache = new SimpleCacheHelper<>(maxSize);
        for (int i = 0; i < maxSize; i++) {
            cache.set(i, "init-" + i);
        }

        TestUtils.runConcurrentTestWithBarrier(8, 500, (threadNo, cycle) -> {
            cache.get((threadNo + cycle) % maxSize);
            if (cycle % 50 == 0) {
                int newKey = maxSize + (threadNo * 10 + cycle) % 64;
                cache.set(newKey, "extra-" + threadNo + "-" + cycle);
            }
        }, TIMEOUT_MS);

        Assert.assertTrue("size must not exceed maxSize", cache.size() <= maxSize);
        Assert.assertTrue("map key count must not exceed maxSize", cache.keySet().size() <= maxSize);
    }

    /**
     * 并发过期清理：短 expireTime 写入后并发 get / cleanExpired 不抛异常，过期项不再返回
     */
    @Test
    public void testConcurrentExpirationAndCleanExpired() {
        final int maxSize = 128;
        final SimpleCacheHelper<Integer, String> cache = new SimpleCacheHelper<>(maxSize);
        long expiredAt = System.currentTimeMillis() - 10;
        for (int i = 0; i < 64; i++) {
            cache.set(i, "expired-" + i, expiredAt);
        }
        final AtomicInteger expiredReturned = new AtomicInteger(0);

        TestUtils.runConcurrentTestWithBarrier(8, 300, (threadNo, cycle) -> {
            if (cycle % 3 == 0) {
                cache.cleanExpired();
            } else {
                int key = (threadNo * 13 + cycle) % 64;
                String value = cache.get(key);
                if (value != null) {
                    expiredReturned.incrementAndGet();
                }
            }
        }, TIMEOUT_MS);

        Assert.assertEquals("expired entries must not be returned", 0, expiredReturned.get());
        cache.cleanExpired();
        Assert.assertTrue("all expired entries should be gone", cache.keySet().isEmpty());
        Assert.assertTrue("size must not exceed maxSize", cache.size() <= maxSize);
    }

    /**
     * set 已有 key 更新值/权重并发可见性
     */
    @Test
    public void testConcurrentSetExistingKeyVisibility() {
        final SimpleCacheHelper<Integer, Integer> cache = new SimpleCacheHelper<>(16);
        cache.set(0, -1);
        final AtomicInteger invalidReads = new AtomicInteger(0);

        TestUtils.runConcurrentTestWithBarrier(8, 1000, (threadNo, cycle) -> {
            cache.set(0, threadNo * 1000 + cycle);
            Integer value = cache.get(0);
            if (value == null || value < 0) {
                invalidReads.incrementAndGet();
            }
        }, TIMEOUT_MS);

        Assert.assertEquals(0, invalidReads.get());
        Assert.assertEquals(1, cache.size());
        Integer finalValue = cache.get(0);
        Assert.assertNotNull(finalValue);
        Assert.assertTrue("latest value must be visible", finalValue >= 0);
    }
}
