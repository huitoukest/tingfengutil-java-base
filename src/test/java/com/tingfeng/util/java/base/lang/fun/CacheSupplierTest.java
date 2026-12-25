package com.tingfeng.util.java.base.lang.fun;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class CacheSupplierTest {

    @Test
    public void getCallsSupplierOnceAndCaches() {
        AtomicInteger calls = new AtomicInteger();
        CacheSupplier<String> cache = new CacheSupplier<>(() -> {
            calls.incrementAndGet();
            return "cached";
        });

        Assert.assertEquals(0, calls.get());
        Assert.assertEquals("cached", cache.get());
        Assert.assertEquals("cached", cache.get());
        Assert.assertEquals("cached", cache.get());
        Assert.assertEquals(1, calls.get());
    }

    @Test
    public void getConcurrent16ThreadsCallsSupplierOnce() throws InterruptedException {
        AtomicInteger calls = new AtomicInteger();
        CacheSupplier<String> cache = CacheSupplier.build(() -> {
            calls.incrementAndGet();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "shared";
        });

        TestUtils.runConcurrentTestWithBarrier(16, 10, (threadNo, cycle) ->
                Assert.assertEquals("shared", cache.get()), 30_000L);

        Assert.assertEquals(1, calls.get());
    }

    @Test
    public void getRecomputesWhenSupplierReturnsNull() {
        AtomicInteger calls = new AtomicInteger();
        CacheSupplier<String> cache = CacheSupplier.build(() -> {
            calls.incrementAndGet();
            return null;
        });

        Assert.assertNull(cache.get());
        Assert.assertNull(cache.get());
        Assert.assertNull(cache.get());
        Assert.assertEquals(3, calls.get());
    }

    @Test
    public void buildFactoryMethod() {
        AtomicInteger calls = new AtomicInteger();
        CacheSupplier<Integer> cache = CacheSupplier.build(calls::incrementAndGet);

        Assert.assertNotNull(cache);
        Assert.assertEquals(Integer.valueOf(1), cache.get());
        Assert.assertEquals(Integer.valueOf(1), cache.get());
        Assert.assertEquals(1, calls.get());
    }
}
