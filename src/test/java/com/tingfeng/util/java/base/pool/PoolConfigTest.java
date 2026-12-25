package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * PoolConfig / Pools / prestart 行为测试
 */
public class PoolConfigTest {

    private static PoolConfig config(int core, int max) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .keepAlive(1, TimeUnit.HOURS)
                .maintenanceInterval(10, TimeUnit.SECONDS)
                .build();
    }

    private static PoolMemberFactory<Object> simpleFactory() {
        return new PoolMemberFactory<Object>() {
            @Override
            public Object acquire() {
                return new Object();
            }

            @Override
            public void release(Object member) {
            }
        };
    }

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
            Assert.fail("预期抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static void assertNullPointer(Runnable action) {
        try {
            action.run();
            Assert.fail("预期抛出 NullPointerException");
        } catch (NullPointerException expected) {
            // expected
        }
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

    private static List<Thread> maintenanceThreads() {
        List<Thread> threads = new ArrayList<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().startsWith("pool-maintenance-")) {
                threads.add(thread);
            }
        }
        return threads;
    }

    private static boolean awaitNoMaintenanceThread(long timeoutMs) {
        return awaitCondition(() -> maintenanceThreads().isEmpty(), timeoutMs);
    }

    @Test
    public void testRequiredSizesMustBeSet() {
        assertIllegalArgument(() -> PoolConfig.builder().build());
        assertIllegalArgument(() -> PoolConfig.builder().corePoolSize(1).build());
        assertIllegalArgument(() -> PoolConfig.builder().maximumPoolSize(2).build());
    }

    @Test
    public void testInvalidSizeAndQueueValues() {
        assertIllegalArgument(() -> PoolConfig.builder().corePoolSize(0).maximumPoolSize(0).build());
        assertIllegalArgument(() -> PoolConfig.builder().corePoolSize(0).maximumPoolSize(-1).build());
        assertIllegalArgument(() -> PoolConfig.builder().corePoolSize(-1).maximumPoolSize(2).build());
        assertIllegalArgument(() -> PoolConfig.builder().corePoolSize(3).maximumPoolSize(2).build());
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).waitQueueCapacity(-1).build());
    }

    @Test
    public void testInvalidTimeValuesAndNullArguments() {
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).acquireTimeout(-1, TimeUnit.MILLISECONDS).build());
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).keepAlive(-1, TimeUnit.SECONDS).build());
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).maxLifetime(-1, TimeUnit.SECONDS).build());
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).maintenanceInterval(-1, TimeUnit.MILLISECONDS).build());
        assertIllegalArgument(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).maintenanceInterval(0, TimeUnit.MILLISECONDS).build());

        assertNullPointer(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).memberCreationPolicy(null).build());
        assertNullPointer(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).acquireTimeout(1, null).build());
        assertNullPointer(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).keepAlive(1, null).build());
        assertNullPointer(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).maxLifetime(1, null).build());
        assertNullPointer(() -> PoolConfig.builder()
                .corePoolSize(1).maximumPoolSize(2).maintenanceInterval(1, null).build());
    }

    @Test
    public void testDefaultsMatchJdkThreadPoolExecutor() {
        PoolConfig config = PoolConfig.builder().corePoolSize(2).maximumPoolSize(4).build();
        Assert.assertEquals(MemberCreationPolicy.QUEUE_FIRST, config.getMemberCreationPolicy());
        Assert.assertEquals(Integer.MAX_VALUE, config.getWaitQueueCapacity());
        Assert.assertEquals(0L, config.getAcquireTimeoutMillis());
        Assert.assertEquals(60000L, config.getKeepAliveMillis());
        Assert.assertEquals(0L, config.getMaxLifetimeMillis());
        Assert.assertEquals(1000L, config.getMaintenanceIntervalMillis());
        Assert.assertFalse(config.isAllowCoreMemberTimeout());
        Assert.assertEquals(2, config.getCorePoolSize());
        Assert.assertEquals(4, config.getMaximumPoolSize());
    }

    @Test
    public void testBuilderSettersAndTimeUnitConversion() {
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(10)
                .memberCreationPolicy(MemberCreationPolicy.MAX_MEMBER_FIRST)
                .waitQueueCapacity(7)
                .acquireTimeout(1500, TimeUnit.MILLISECONDS)
                .keepAlive(2, TimeUnit.SECONDS)
                .maxLifetime(3, TimeUnit.SECONDS)
                .maintenanceInterval(500, TimeUnit.MILLISECONDS)
                .allowCoreMemberTimeout(true)
                .build();

        Assert.assertEquals(1, config.getCorePoolSize());
        Assert.assertEquals(10, config.getMaximumPoolSize());
        Assert.assertEquals(MemberCreationPolicy.MAX_MEMBER_FIRST, config.getMemberCreationPolicy());
        Assert.assertEquals(7, config.getWaitQueueCapacity());
        Assert.assertEquals(1500L, config.getAcquireTimeoutMillis());
        Assert.assertEquals(2000L, config.getKeepAliveMillis());
        Assert.assertEquals(3000L, config.getMaxLifetimeMillis());
        Assert.assertEquals(500L, config.getMaintenanceIntervalMillis());
        Assert.assertTrue(config.isAllowCoreMemberTimeout());
    }

    @Test
    public void testConfigAndStatsSnapshotAreImmutable() throws Exception {
        PoolConfig first = config(1, 2);
        PoolConfig second = config(3, 6);
        Assert.assertEquals(1, first.getCorePoolSize());
        Assert.assertEquals(2, first.getMaximumPoolSize());
        Assert.assertEquals(3, second.getCorePoolSize());
        Assert.assertEquals(6, second.getMaximumPoolSize());

        ConcurrentPool<Object> pool = new ConcurrentPool<>(first, simpleFactory());
        try {
            PoolStats before = pool.stats();
            Object member = pool.acquire();
            pool.release(member);
            PoolStats after = pool.stats();

            Assert.assertEquals(0, before.getCreatedCount());
            Assert.assertEquals(0, before.getIdleCount());
            Assert.assertEquals(1, after.getCreatedCount());
            Assert.assertEquals(1, after.getIdleCount());
            Assert.assertEquals(1, first.getCorePoolSize());
            Assert.assertEquals(2, first.getMaximumPoolSize());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testLazyFixedPoolIsLazyAndHasNoMaintenanceThread() throws Exception {
        Assert.assertTrue("测试开始前不应有残留维护线程", awaitNoMaintenanceThread(1000));
        Pool<Object> pool = Pools.newLazyFixedPool(3, simpleFactory());
        try {
            PoolStats stats = pool.stats();
            Assert.assertEquals(3, stats.getCorePoolSize());
            Assert.assertEquals(3, stats.getMaximumPoolSize());
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getCreatedCount());
            Assert.assertEquals(0, stats.getDestroyedCount());
            Assert.assertFalse("延迟固定池不应启动维护线程", awaitCondition(() -> !maintenanceThreads().isEmpty(), 100));

            Object member = pool.acquire();
            Assert.assertNotNull(member);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            pool.release(member);

            PoolStats after = pool.stats();
            Assert.assertEquals(1, after.getCreatedCount());
            Assert.assertEquals(0, after.getDestroyedCount());
            Assert.assertEquals(1, after.getIdleCount());
            Assert.assertEquals(0, after.getActiveCount());
            Assert.assertFalse(awaitCondition(() -> !maintenanceThreads().isEmpty(), 100));
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testFixedPoolPrecreatesMembersAndHasNoMaintenanceThread() throws Exception {
        Assert.assertTrue("测试开始前不应有残留维护线程", awaitNoMaintenanceThread(1000));
        Pool<Object> pool = Pools.newFixedPool(3, simpleFactory());
        try {
            PoolStats stats = pool.stats();
            Assert.assertEquals(3, stats.getCorePoolSize());
            Assert.assertEquals(3, stats.getMaximumPoolSize());
            Assert.assertEquals(3, stats.getPoolSize());
            Assert.assertEquals(3, stats.getIdleCount());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(3, stats.getCreatedCount());
            Assert.assertEquals(0, stats.getDestroyedCount());
            Assert.assertFalse("固定池不应启动维护线程", awaitCondition(() -> !maintenanceThreads().isEmpty(), 100));

            Object member = pool.acquire();
            Assert.assertNotNull(member);
            Assert.assertEquals(3, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals(2, pool.stats().getIdleCount());
            pool.release(member);

            Assert.assertEquals(3, pool.stats().getIdleCount());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
        Assert.assertEquals(3, pool.stats().getDestroyedCount());
        Assert.assertEquals(0, pool.stats().getPoolSize());
    }

    @Test
    public void testMaintenanceThreadIsDaemonAndNamedCorrectly() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(2)
                .keepAlive(20, TimeUnit.MILLISECONDS)
                .maintenanceInterval(20, TimeUnit.MILLISECONDS)
                .allowCoreMemberTimeout(true)
                .build(), simpleFactory());
        try {
            Object member = pool.acquire();
            pool.release(member);
            Boolean started = TestUtils.runWithTimeout(
                    () -> awaitCondition(() -> !maintenanceThreads().isEmpty(), 1500), 2000).getResult();
            Assert.assertTrue("应启动维护线程", Boolean.TRUE.equals(started));
            List<Thread> threads = maintenanceThreads();
            Assert.assertFalse(threads.isEmpty());
            for (Thread thread : threads) {
                Assert.assertTrue("维护线程必须是 daemon", thread.isDaemon());
                Assert.assertTrue(thread.getName().startsWith("pool-maintenance-"));
            }
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testPrestartCoreMemberAndAllCoreMembers() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(config(2, 4), simpleFactory());
        try {
            Assert.assertEquals(0, pool.stats().getPoolSize());
            Assert.assertTrue(pool.prestartCoreMember());
            Assert.assertEquals(1, pool.stats().getPoolSize());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            Assert.assertEquals(1, pool.prestartAllCoreMembers());
            PoolStats stats = pool.stats();
            Assert.assertEquals(2, stats.getPoolSize());
            Assert.assertEquals(2, stats.getIdleCount());
            Assert.assertEquals(2, stats.getCreatedCount());
            Assert.assertEquals(2, stats.getLargestPoolSize());

            Assert.assertFalse("核心已满时 prestartCoreMember 应返回 false", pool.prestartCoreMember());
            Assert.assertEquals("核心已满时 prestartAllCoreMembers 应返回 0", 0, pool.prestartAllCoreMembers());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
        Assert.assertFalse(pool.prestartCoreMember());
        Assert.assertEquals(0, pool.prestartAllCoreMembers());
    }

    @Test
    public void testPrestartWithZeroCorePoolSize() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(config(0, 2), simpleFactory());
        try {
            Assert.assertFalse(pool.prestartCoreMember());
            Assert.assertEquals(0, pool.prestartAllCoreMembers());
            Assert.assertEquals(0, pool.stats().getPoolSize());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testPrestartAllCoreMembersOnFreshPool() throws Exception {
        ConcurrentPool<Object> pool = new ConcurrentPool<>(config(3, 5), simpleFactory());
        try {
            Assert.assertEquals(3, pool.prestartAllCoreMembers());
            Assert.assertEquals(3, pool.stats().getPoolSize());
            Assert.assertEquals(3, pool.stats().getIdleCount());
            Assert.assertEquals(3, pool.stats().getCreatedCount());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }
}
