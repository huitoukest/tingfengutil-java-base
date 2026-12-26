package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.support.test.TestUtils;
import com.tingfeng.util.java.base.support.test.DeadlockResult;
import com.tingfeng.util.java.base.support.test.TimedResult;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * ConcurrentPool 并发行为测试。
 * <p>
 * 覆盖 8 线程多轮独占借还、两种成员获取策略、死锁检测、重复压力、
 * 慢获取/钩子阻塞时的非阻塞借还，以及与 shutdown 交错时的无泄漏验证。
 */
public class ConcurrentPoolConcurrencyTest {

    // ==================== 8 线程多轮独占借还（两种策略） ====================

    @Test
    public void testConcurrentExclusivityQueueFirst() throws Exception {
        runExclusivityTest(MemberAcquirePolicy.QUEUE_FIRST);
    }

    @Test
    public void testConcurrentExclusivityMaxMemberFirst() throws Exception {
        runExclusivityTest(MemberAcquirePolicy.MAX_MEMBER_FIRST);
    }

    private static void runExclusivityTest(MemberAcquirePolicy policy) throws Exception {
        final int max = 4;
        TrackingSource source = new TrackingSource();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(2)
                .maximumPoolSize(max)
                .memberAcquirePolicy(policy)
                .waitQueueCapacity(8)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        try (Pool<LeaseMember> pool = new ConcurrentPool<>(config, source)) {
            AtomicInteger borrowed = new AtomicInteger();
            AtomicInteger maxConcurrency = new AtomicInteger();

            TestUtils.runConcurrentTestWithBarrier(8, 25, (t, c) -> {
                LeaseMember m = pool.acquire();
                boolean owned = false;
                boolean counted = false;
                try {
                    owned = m.held.compareAndSet(false, true);
                    Assert.assertTrue("同一实例绝不能被两个线程同时持有", owned);
                    counted = true;
                    updateMax(maxConcurrency, borrowed.incrementAndGet());
                    Thread.yield();
                    Assert.assertTrue("借用期间实例应保持独占", m.held.get());
                } finally {
                    if (counted) {
                        borrowed.decrementAndGet();
                    }
                    if (owned) {
                        Assert.assertTrue(m.held.compareAndSet(true, false));
                    }
                    pool.release(m);
                }
            }, 4000);

            PoolStats stats = pool.stats();
            assertStatsNonNegative(stats);
            Assert.assertEquals(0, borrowed.get());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertTrue("最大并发不应超过 max", maxConcurrency.get() <= max);
            Assert.assertTrue("应有成功借用", maxConcurrency.get() >= 1);
            Assert.assertTrue("获取数不应超过 max", stats.getAcquiredCount() <= max);

            pool.shutdown();
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            assertAllReleasedOnce(pool.stats(), source);
        }
    }

    // ==================== 死锁检测与重复压力 ====================

    @Test
    public void testNoDeadlockMixedAcquireReleaseTimeout() throws Exception {
        TrackingSource source = new TrackingSource();
        PoolConfig config = config(2, 4, MemberAcquirePolicy.MAX_MEMBER_FIRST, 60, 20, true, 20);
        try (Pool<LeaseMember> pool = new ConcurrentPool<>(config, source)) {
            DeadlockResult result = TestUtils.testForDeadlock(6, 20, (t, c) -> {
                try {
                    if (c % 2 == 0) {
                        LeaseMember m = pool.tryAcquire(20, TimeUnit.MILLISECONDS);
                        if (m != null) {
                            try {
                                Assert.assertTrue(m.held.compareAndSet(false, true));
                                Thread.yield();
                            } finally {
                                m.held.set(false);
                                pool.release(m);
                            }
                        }
                    } else {
                        pool.run(m -> {
                            Assert.assertTrue(m.held.compareAndSet(false, true));
                            try {
                                Thread.yield();
                                return m.getId();
                            } finally {
                                m.held.set(false);
                            }
                        });
                    }
                } catch (RuntimeException e) {
                    if (!(e instanceof PoolAcquireTimeoutException || e instanceof PoolRejectedException)) {
                        throw e;
                    }
                }
            }, 4000);
            Assert.assertFalse("混合 acquire/release/timeout 场景不应死锁", result.isDeadlockDetected());

            pool.shutdown();
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            assertStatsNonNegative(pool.stats());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            assertAllReleasedOnce(pool.stats(), source);
        }
    }

    @Test
    public void testRepeatedConcurrentStress() throws Exception {
        TrackingSource source = new TrackingSource();
        PoolConfig config = config(2, 4, MemberAcquirePolicy.QUEUE_FIRST, 0, 1000, false, 0);
        try (Pool<LeaseMember> pool = new ConcurrentPool<>(config, source)) {
            TestUtils.runRepeated(3, 6, 10, (t, c) -> {
                LeaseMember m = pool.acquire();
                boolean owned = false;
                try {
                    owned = m.held.compareAndSet(false, true);
                    Assert.assertTrue("重复压力下也不得重复发放实例", owned);
                    Thread.yield();
                } finally {
                    if (owned) {
                        m.held.set(false);
                    }
                    pool.release(m);
                }
            });
            assertStatsNonNegative(pool.stats());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertTrue(pool.stats().getAcquiredCount() <= 4);

            pool.shutdown();
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            assertAllReleasedOnce(pool.stats(), source);
        }
    }

    // ==================== 慢获取 / 钩子阻塞 ====================

    @Test
    public void testSlowAcquireDoesNotBlockReleaseAndRespectsMax() throws Exception {
        final int max = 2;
        TrackingSource base = new TrackingSource();
        AtomicInteger acquireCalls = new AtomicInteger();
        CountDownLatch acquireEntered = new CountDownLatch(1);
        CountDownLatch unblockAcquire = new CountDownLatch(1);

        PoolMemberSource<LeaseMember> slowSource = new PoolMemberSource<LeaseMember>() {
            @Override
            public LeaseMember acquire() throws Exception {
                if (acquireCalls.incrementAndGet() > 1) {
                    acquireEntered.countDown();
                    unblockAcquire.await();
                }
                return base.acquire();
            }

            @Override
            public void release(LeaseMember member) throws Exception {
                base.release(member);
            }
        };

        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(max)
                .memberAcquirePolicy(MemberAcquirePolicy.MAX_MEMBER_FIRST)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ConcurrentPool<LeaseMember> pool = new ConcurrentPool<>(config, slowSource);
        LeaseMember first = pool.acquire();
        AtomicReference<LeaseMember> secondHolder = new AtomicReference<>();
        AtomicReference<Throwable> secondError = new AtomicReference<>();
        CountDownLatch secondDone = new CountDownLatch(1);
        Thread creator = new Thread(() -> {
            try {
                secondHolder.set(pool.acquire());
            } catch (Throwable e) {
                secondError.set(e);
            } finally {
                secondDone.countDown();
            }
        });
        creator.start();
        try {
            Assert.assertTrue("慢获取应已进入 acquire", acquireEntered.await(1000, TimeUnit.MILLISECONDS));
            PoolStats stats = pool.stats();
            assertStatsNonNegative(stats);
            Assert.assertTrue("总成员数（含 pendingAcquire）不得超过 max",
                    stats.getActiveCount() + stats.getIdleCount() + stats.getPendingAcquireCount() <= max);
            Assert.assertTrue(stats.getPoolSize() <= max);

            TimedResult<Boolean> releaseResult = TestUtils.runWithTimeout(() -> {
                pool.release(first);
                return Boolean.TRUE;
            }, 500, TimeUnit.MILLISECONDS);
            Assert.assertFalse("acquire 阻塞时 release 应快速完成", releaseResult.isTimedOut());
            Assert.assertEquals(Boolean.TRUE, releaseResult.getResult());
        } finally {
            unblockAcquire.countDown();
            Assert.assertTrue("获取线程应完成", secondDone.await(1500, TimeUnit.MILLISECONDS));
            LeaseMember second = secondHolder.get();
            if (second != null) {
                pool.release(second);
            }
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
        Assert.assertNull("获取线程不应异常", secondError.get());
        assertAllReleasedOnce(pool.stats(), base);
    }

    @Test
    public void testBeforeAcquireBlockingDoesNotBlockOtherRelease() throws Exception {
        HookSource source = new HookSource();
        PoolConfig config = config(1, 2, MemberAcquirePolicy.MAX_MEMBER_FIRST, 0, 1000, false, 0);
        ConcurrentPool<LeaseMember> pool = new ConcurrentPool<>(config, source);
        LeaseMember first = pool.acquire();
        AtomicReference<LeaseMember> otherHolder = new AtomicReference<>();
        AtomicReference<Throwable> otherError = new AtomicReference<>();
        CountDownLatch otherDone = new CountDownLatch(1);
        try {
            source.blockBeforeAcquire.set(true);
            Thread blockedAcquirer = new Thread(() -> {
                try {
                    otherHolder.set(pool.acquire());
                } catch (Throwable e) {
                    otherError.set(e);
                } finally {
                    otherDone.countDown();
                }
            });
            blockedAcquirer.start();
            try {
                waitUntil(() -> source.beforeAcquireEntered.getCount() == 0, 1000,
                        "beforeAcquire 应已进入阻塞");
                TimedResult<Boolean> releaseResult = TestUtils.runWithTimeout(() -> {
                    pool.release(first);
                    return Boolean.TRUE;
                }, 500, TimeUnit.MILLISECONDS);
                Assert.assertFalse("beforeAcquire 阻塞不应影响其他线程 release", releaseResult.isTimedOut());
                Assert.assertEquals(Boolean.TRUE, releaseResult.getResult());
            } finally {
                source.unblockBeforeAcquire.countDown();
                Assert.assertTrue("解除阻塞后借用线程应完成", otherDone.await(1500, TimeUnit.MILLISECONDS));
            }
            Assert.assertNull(otherError.get());
            Assert.assertNotNull(otherHolder.get());
            Assert.assertTrue(source.beforeAcquireCalls.get() >= 2);
            Assert.assertTrue(source.afterAcquireCalls.get() >= 2);
        } finally {
            LeaseMember other = otherHolder.get();
            if (other != null) {
                pool.release(other);
            }
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    public void testBeforeReleaseBlockingDoesNotBlockOtherBorrow() throws Exception {
        HookSource source = new HookSource();
        PoolConfig config = config(2, 3, MemberAcquirePolicy.MAX_MEMBER_FIRST, 0, 1000, false, 0);
        ConcurrentPool<LeaseMember> pool = new ConcurrentPool<>(config, source);
        LeaseMember first = pool.acquire();
        LeaseMember idleMember = pool.acquire();
        pool.release(idleMember);
        CountDownLatch releaseDone = new CountDownLatch(1);
        AtomicReference<Throwable> releaseError = new AtomicReference<>();
        try {
            source.blockBeforeRelease.set(true);
            Thread blockedReleaser = new Thread(() -> {
                try {
                    pool.release(first);
                } catch (Throwable e) {
                    releaseError.set(e);
                } finally {
                    releaseDone.countDown();
                }
            });
            blockedReleaser.start();
            try {
                waitUntil(() -> source.beforeReleaseEntered.getCount() == 0, 1000,
                        "beforeRelease 应已进入阻塞");
                TimedResult<LeaseMember> borrowResult = TestUtils.runWithTimeout(
                        () -> pool.acquire(), 500, TimeUnit.MILLISECONDS);
                Assert.assertFalse("beforeRelease 阻塞不应影响其他线程 acquire", borrowResult.isTimedOut());
                Assert.assertNotNull(borrowResult.getResult());
                source.blockBeforeRelease.set(false);
                pool.release(borrowResult.getResult());
            } finally {
                source.unblockBeforeRelease.countDown();
                Assert.assertTrue("解除阻塞后归还线程应完成", releaseDone.await(1500, TimeUnit.MILLISECONDS));
            }
            Assert.assertNull(releaseError.get());
            Assert.assertTrue(source.beforeReleaseCalls.get() >= 2);
            Assert.assertTrue(source.afterReleaseCalls.get() >= 2);
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    // ==================== 与 shutdown 交错 / 等待中断与超时 ====================

    @Test
    public void testAcquireReleaseInterleavedWithGracefulShutdown() throws Exception {
        runShutdownInterleaved(false);
    }

    @Test
    public void testAcquireReleaseInterleavedWithShutdownNow() throws Exception {
        runShutdownInterleaved(true);
    }

    private static void runShutdownInterleaved(boolean shutdownNow) throws Exception {
        TrackingSource source = new TrackingSource();
        PoolConfig config = config(2, 4, MemberAcquirePolicy.MAX_MEMBER_FIRST, 0, 1000, false, 50);
        try (Pool<LeaseMember> pool = new ConcurrentPool<>(config, source)) {
            AtomicInteger shutdownCalls = new AtomicInteger();
            TestUtils.runConcurrentTest(8, 25, (t, c) -> {
                if (t == 3 && c == 8 && shutdownCalls.compareAndSet(0, 1)) {
                    if (shutdownNow) {
                        pool.shutdownNow();
                    } else {
                        pool.shutdown();
                    }
                }
                LeaseMember m = null;
                boolean owned = false;
                try {
                    m = pool.tryAcquire(60, TimeUnit.MILLISECONDS);
                    if (m != null) {
                        owned = m.held.compareAndSet(false, true);
                        Assert.assertTrue("交错关闭时实例仍须独占", owned);
                        Thread.yield();
                    }
                } catch (RuntimeException e) {
                    if (!(e instanceof PoolAcquireTimeoutException
                            || e instanceof PoolRejectedException
                            || e instanceof PoolShutdownException)) {
                        throw e;
                    }
                } finally {
                    if (owned) {
                        m.held.set(false);
                    }
                    if (m != null) {
                        pool.release(m);
                    }
                }
            }, 4000);

            Assert.assertTrue("关闭后应最终终止", pool.awaitTermination(2500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue(pool.isTerminated());
            assertStatsNonNegative(pool.stats());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            assertAllReleasedOnce(pool.stats(), source);
        }
    }

    @Test
    public void testWaiterInterruptAndTimeoutLeaveNoStatsLeak() throws Exception {
        TrackingSource source = new TrackingSource();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberAcquirePolicy(MemberAcquirePolicy.QUEUE_FIRST)
                .waitQueueCapacity(4)
                .acquireTimeout(0, TimeUnit.MILLISECONDS)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ConcurrentPool<LeaseMember> pool = new ConcurrentPool<>(config, source);
        LeaseMember held = pool.acquire();
        AtomicReference<Throwable> interruptedError = new AtomicReference<>();
        AtomicBoolean timedOutAsExpected = new AtomicBoolean(false);
        AtomicReference<LeaseMember> servedMember = new AtomicReference<>();
        CountDownLatch interruptedDone = new CountDownLatch(1);
        CountDownLatch timeoutDone = new CountDownLatch(1);
        CountDownLatch servedDone = new CountDownLatch(1);

        Thread interruptedWaiter = new Thread(() -> {
            try {
                pool.acquire();
            } catch (Throwable e) {
                interruptedError.set(e);
            } finally {
                interruptedDone.countDown();
            }
        });
        Thread timeoutWaiter = new Thread(() -> {
            try {
                timedOutAsExpected.set(pool.tryAcquire(80, TimeUnit.MILLISECONDS) == null);
            } finally {
                timeoutDone.countDown();
            }
        });
        Thread servedWaiter = new Thread(() -> {
            try {
                LeaseMember m = pool.acquire();
                servedMember.set(m);
                pool.release(m);
            } catch (Throwable e) {
                // 仅在测试失败路径出现
            } finally {
                servedDone.countDown();
            }
        });
        interruptedWaiter.start();
        timeoutWaiter.start();
        servedWaiter.start();
        boolean released = false;
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() >= 3, 1000, "三个等待者应进入等待队列");
            interruptedWaiter.interrupt();
            Assert.assertTrue("被中断的等待者应尽快退出", interruptedDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("超时的等待者应尽快退出", timeoutDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNotNull("被中断等待者应收到异常", interruptedError.get());
            Assert.assertTrue("超时等待者 tryAcquire 应返回 null", timedOutAsExpected.get());
            Assert.assertFalse("正常等待者此时应仍在等待 held 归还", servedDone.await(10, TimeUnit.MILLISECONDS));

            assertStatsNonNegative(pool.stats());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals("仅剩正常等待者仍在队列中", 1, pool.stats().getWaitQueueSize());
            Assert.assertEquals(0, pool.stats().getPendingAcquireCount());

            pool.release(held);
            released = true;
            Assert.assertTrue("正常等待者应被归还成员服务", servedDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertSame(held, servedMember.get());
            assertStatsNonNegative(pool.stats());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
        } finally {
            if (!released) {
                try {
                    pool.release(held);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
            }
            interruptedWaiter.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
        assertAllReleasedOnce(pool.stats(), source);
    }

    // ==================== 辅助方法 ====================

    private static PoolConfig config(int core, int max, MemberAcquirePolicy policy,
                                     long keepAliveMs, long maintenanceMs,
                                     boolean allowCoreTimeout, long acquireTimeoutMs) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .memberAcquirePolicy(policy)
                .waitQueueCapacity(8)
                .acquireTimeout(acquireTimeoutMs, TimeUnit.MILLISECONDS)
                .keepAlive(keepAliveMs, TimeUnit.MILLISECONDS)
                .maintenanceInterval(maintenanceMs, TimeUnit.MILLISECONDS)
                .allowCoreMemberTimeout(allowCoreTimeout)
                .build();
    }

    private static void updateMax(AtomicInteger max, int value) {
        int current;
        do {
            current = max.get();
            if (value <= current) {
                return;
            }
        } while (!max.compareAndSet(current, value));
    }

    private static void waitUntil(BooleanSupplier condition, long timeoutMs, String message) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                Assert.fail(message);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Assert.fail(message + " (interrupted)");
            }
        }
    }

    private static void assertStatsNonNegative(PoolStats s) {
        Assert.assertTrue(s.getCorePoolSize() >= 0);
        Assert.assertTrue(s.getMaximumPoolSize() >= 0);
        Assert.assertTrue(s.getPoolSize() >= 0);
        Assert.assertTrue(s.getActiveCount() >= 0);
        Assert.assertTrue(s.getIdleCount() >= 0);
        Assert.assertTrue(s.getWaitQueueSize() >= 0);
        Assert.assertTrue(s.getPendingAcquireCount() >= 0);
        Assert.assertTrue(s.getLargestPoolSize() >= 0);
        Assert.assertTrue(s.getAcquiredCount() >= 0);
        Assert.assertTrue(s.getReleasedCount() >= 0);
    }

    private static void assertAllReleasedOnce(PoolStats stats, TrackingSource source) {
        assertStatsNonNegative(stats);
        Assert.assertEquals("获取数与释放数应守恒", stats.getAcquiredCount(), stats.getReleasedCount());
        Assert.assertEquals(source.acquiredIds, source.releasedIds);
        for (Integer id : source.acquiredIds) {
            AtomicInteger count = source.releaseCounts.get(id);
            Assert.assertNotNull(count);
            Assert.assertEquals("成员应恰好释放一次: " + id, 1, count.get());
        }
    }

    private static final class LeaseMember {
        private final int id;
        private final AtomicBoolean held = new AtomicBoolean(false);
        private final AtomicBoolean released = new AtomicBoolean(false);

        private LeaseMember(int id) {
            this.id = id;
        }

        private int getId() {
            return id;
        }
    }

    private static class TrackingSource implements PoolMemberSource<LeaseMember> {
        private final AtomicInteger idSeq = new AtomicInteger();
        private final Set<Integer> acquiredIds = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
        private final Set<Integer> releasedIds = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
        private final Map<Integer, AtomicInteger> releaseCounts = new ConcurrentHashMap<>();

        @Override
        public LeaseMember acquire() throws Exception {
            LeaseMember member = new LeaseMember(idSeq.incrementAndGet());
            acquiredIds.add(member.id);
            return member;
        }

        @Override
        public void release(LeaseMember member) throws Exception {
            member.released.set(true);
            releasedIds.add(member.id);
            AtomicInteger count = releaseCounts.computeIfAbsent(member.id, k -> new AtomicInteger());
            count.incrementAndGet();
        }
    }

    private static final class HookSource extends TrackingSource {
        private final AtomicBoolean blockBeforeAcquire = new AtomicBoolean(false);
        private final AtomicBoolean blockBeforeRelease = new AtomicBoolean(false);
        private final CountDownLatch beforeAcquireEntered = new CountDownLatch(1);
        private final CountDownLatch unblockBeforeAcquire = new CountDownLatch(1);
        private final CountDownLatch beforeReleaseEntered = new CountDownLatch(1);
        private final CountDownLatch unblockBeforeRelease = new CountDownLatch(1);
        private final AtomicInteger beforeAcquireCalls = new AtomicInteger();
        private final AtomicInteger afterAcquireCalls = new AtomicInteger();
        private final AtomicInteger beforeReleaseCalls = new AtomicInteger();
        private final AtomicInteger afterReleaseCalls = new AtomicInteger();

        @Override
        public boolean beforeAcquire(LeaseMember member) throws Exception {
            beforeAcquireCalls.incrementAndGet();
            if (blockBeforeAcquire.get()) {
                beforeAcquireEntered.countDown();
                unblockBeforeAcquire.await();
            }
            return true;
        }

        @Override
        public void afterAcquire(LeaseMember member) {
            afterAcquireCalls.incrementAndGet();
        }

        @Override
        public boolean beforeRelease(LeaseMember member) throws Exception {
            beforeReleaseCalls.incrementAndGet();
            if (blockBeforeRelease.get()) {
                beforeReleaseEntered.countDown();
                unblockBeforeRelease.await();
            }
            return true;
        }

        @Override
        public void afterRelease(LeaseMember member) {
            afterReleaseCalls.incrementAndGet();
        }
    }
}
