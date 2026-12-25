package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import com.tingfeng.util.java.base.lang.base.DeadlockResult;
import com.tingfeng.util.java.base.lang.base.TimedResult;
import com.tingfeng.util.java.base.lang.exception.PoolAcquireTimeoutException;
import com.tingfeng.util.java.base.lang.exception.PoolException;
import com.tingfeng.util.java.base.lang.exception.PoolRejectedException;
import com.tingfeng.util.java.base.lang.exception.PoolShutdownException;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * ConcurrentBagResourcePool（ThreadLocal 空闲缓存 + 共享列表 CAS + SynchronousQueue 交接）契约测试。
 * <p>
 * 覆盖构造校验、预设池与预启动、工厂钩子与异常隔离、交接/FIFO/超时/中断/拒绝、
 * 优雅关闭与立即关闭、非法归还、并发独占性与统计守恒。
 */
public class ConcurrentBagResourcePoolTest {

    // ==================== 构造校验 ====================

    @Test
    public void testConstructorRejectsUnsupportedConfigs() {
        TrackingFactory factory = new TrackingFactory();
        assertIllegalArgument(() -> new ConcurrentBagResourcePool<TrackedMember>(
                fixedConfig(1, 2, 0, 0), factory), "corePoolSize != maximumPoolSize 应拒绝");
        assertIllegalArgument(() -> new ConcurrentBagResourcePool<TrackedMember>(
                PoolConfig.builder().corePoolSize(1).maximumPoolSize(1)
                        .maxLifetime(50, TimeUnit.MILLISECONDS).build(), factory),
                "maxLifetimeMillis > 0 应拒绝");
        assertIllegalArgument(() -> new ConcurrentBagResourcePool<TrackedMember>(
                PoolConfig.builder().corePoolSize(1).maximumPoolSize(1)
                        .allowCoreMemberTimeout(true).build(), factory),
                "allowCoreMemberTimeout=true 应拒绝");

        try (ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(2, 2, 0, 0), factory)) {
            PoolStats s = pool.stats();
            Assert.assertEquals(2, s.getCorePoolSize());
            Assert.assertEquals(2, s.getMaximumPoolSize());
            Assert.assertEquals(0, s.getPoolSize());
            Assert.assertEquals(0, s.getCreatedCount());
            Assert.assertFalse(pool.isShutdown());
            Assert.assertFalse(pool.isTerminated());
        }
        Assert.assertEquals(0, factory.createdIds.size());
    }

    // ==================== 预设池与预启动 ====================

    @Test
    public void testSimplePresetLazyCreateReuseCapAndStats() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        Set<Long> before = maintenanceThreadIds();
        try (Pool<TrackedMember> pool = Pools.newSimplePool(2, factory)) {
            Assert.assertEquals("simple 池应懒创建", 0, factory.createdIds.size());
            PoolStats initial = pool.stats();
            Assert.assertEquals(2, initial.getCorePoolSize());
            Assert.assertEquals(2, initial.getMaximumPoolSize());
            Assert.assertEquals(0, initial.getPoolSize());
            Assert.assertEquals(0, initial.getCreatedCount());
            Assert.assertEquals(0, initial.getLargestPoolSize());

            TrackedMember m1 = pool.acquire();
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(m1);
            Assert.assertSame("应复用同一实例", m1, pool.acquire());

            TrackedMember m2 = pool.acquire();
            Assert.assertNotSame(m1, m2);
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertNull("simple 池上限 2 时 tryAcquire 超时应返回 null",
                    pool.tryAcquire(40, TimeUnit.MILLISECONDS));
            pool.release(m1);
            pool.release(m2);

            PoolStats settled = pool.stats();
            Assert.assertEquals(2, settled.getPoolSize());
            Assert.assertEquals(2, settled.getIdleCount());
            Assert.assertEquals(0, settled.getActiveCount());
            Assert.assertEquals(0, settled.getWaitQueueSize());
            Assert.assertEquals(2, settled.getCreatedCount());
            Assert.assertEquals(2, settled.getLargestPoolSize());
            Assert.assertEquals(settled.getPoolSize(), settled.getActiveCount() + settled.getIdleCount());
            assertStatsNonNegative(settled);
            Assert.assertNull("simple 预设不应启动维护线程", findNewMaintenanceThread(before));
        }
        Assert.assertEquals(2, factory.destroyedIds.size());
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);
    }

    @Test
    public void testFixedPresetPrestartsAllIdleReuseAndCap() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        Set<Long> before = maintenanceThreadIds();
        try (Pool<TrackedMember> pool = Pools.newFixedPool(3, factory)) {
            waitUntil(() -> pool.stats().getPoolSize() == 3
                            && pool.stats().getIdleCount() == 3
                            && factory.createdIds.size() == 3,
                    1000, "fixed 池应预创建全部成员且均为 idle");
            PoolStats initial = pool.stats();
            Assert.assertEquals(3, initial.getCorePoolSize());
            Assert.assertEquals(3, initial.getMaximumPoolSize());
            Assert.assertEquals(3, initial.getCreatedCount());
            Assert.assertEquals(3, initial.getLargestPoolSize());

            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            TrackedMember m3 = pool.acquire();
            Set<TrackedMember> distinct = new HashSet<>(Arrays.asList(m1, m2, m3));
            Assert.assertEquals(3, distinct.size());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertNull("fixed 池不得超过并发上限 3",
                    pool.tryAcquire(40, TimeUnit.MILLISECONDS));
            pool.release(m1);
            pool.release(m2);
            pool.release(m3);

            Assert.assertEquals("应复用预创建成员", 3, factory.createdIds.size());
            Assert.assertEquals(3, pool.stats().getIdleCount());
            Assert.assertEquals(3, pool.stats().getPoolSize());
            TrackedMember reused = pool.acquire();
            Assert.assertTrue("再次借用应命中已有实例", distinct.contains(reused));
            pool.release(reused);
            Assert.assertEquals(3, pool.stats().getCreatedCount());
            Assert.assertNull("fixed 预设不应启动维护线程", findNewMaintenanceThread(before));
            assertStatsNonNegative(pool.stats());
        }
        Assert.assertEquals(3, factory.destroyedIds.size());
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);
    }

    @Test
    public void testPrestartCoreMemberAndAllCoreMembers() {
        TrackingFactory factory = new TrackingFactory();
        try (ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(3, 3, 0, 0), factory)) {
            Assert.assertTrue("prestartCoreMember 应创建一个成员", pool.prestartCoreMember());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            Assert.assertEquals("prestartAllCoreMembers 应补齐剩余成员", 2,
                    pool.prestartAllCoreMembers());
            PoolStats s = pool.stats();
            Assert.assertEquals(3, s.getCreatedCount());
            Assert.assertEquals(3, s.getIdleCount());
            Assert.assertEquals(3, s.getPoolSize());
            Assert.assertEquals(3, s.getLargestPoolSize());

            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            TrackedMember m3 = pool.acquire();
            Assert.assertEquals(3, new HashSet<>(Arrays.asList(m1, m2, m3)).size());
            Assert.assertEquals(3, pool.stats().getCreatedCount());
            pool.release(m1);
            pool.release(m2);
            pool.release(m3);
        }
        Assert.assertEquals(3, factory.createdIds.size());
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);
    }

    @Test
    public void testPrestartCreateFailureGrantsWaiter() throws Exception {
        AtomicBoolean firstCreateStarted = new AtomicBoolean(false);
        CountDownLatch createEntered = new CountDownLatch(1);
        CountDownLatch releaseCreate = new CountDownLatch(1);
        TrackingFactory factory = new TrackingFactory() {
            @Override
            public TrackedMember create() throws Exception {
                if (firstCreateStarted.compareAndSet(false, true)) {
                    createEntered.countDown();
                    if (!releaseCreate.await(2, TimeUnit.SECONDS)) {
                        throw new IOException("create gate timeout");
                    }
                    throw new IOException("first create failed");
                }
                return super.create();
            }
        };
        ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory);
        AtomicBoolean prestartResult = new AtomicBoolean(false);
        AtomicReference<Throwable> prestartError = new AtomicReference<>();
        CountDownLatch prestartDone = new CountDownLatch(1);
        AtomicReference<TrackedMember> waiterMember = new AtomicReference<>();
        AtomicReference<Throwable> waiterError = new AtomicReference<>();
        CountDownLatch waiterDone = new CountDownLatch(1);
        Thread producer = new Thread(() -> {
            try {
                prestartResult.set(pool.prestartCoreMember());
            } catch (Throwable e) {
                prestartError.set(e);
            } finally {
                prestartDone.countDown();
            }
        });
        Thread waiter = new Thread(() -> {
            try {
                waiterMember.set(pool.acquire());
            } catch (Throwable e) {
                waiterError.set(e);
            } finally {
                waiterDone.countDown();
            }
        });
        producer.setDaemon(true);
        waiter.setDaemon(true);
        boolean released = false;
        producer.start();
        try {
            Assert.assertTrue("首次 create 应已进入阻塞", awaitLatch(createEntered, 1000));
            waiter.start();
            Assert.assertTrue("等待者应进入队列",
                    waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            releaseCreate.countDown();
            Assert.assertTrue("prestart 线程应尽快结束", awaitLatch(prestartDone, 1500));
            Assert.assertFalse("prestart 未成功创建成员", prestartResult.get());
            Assert.assertTrue("prestart 失败应抛 PoolException",
                    prestartError.get() instanceof PoolException);
            Assert.assertTrue("PoolException 应包装 IOException",
                    prestartError.get().getCause() instanceof IOException);
            Assert.assertEquals("first create failed", prestartError.get().getCause().getMessage());

            Assert.assertTrue("等待者应被授权创建并成功返回", awaitLatch(waiterDone, 1500));
            Assert.assertNull("等待者不应异常", waiterError.get());
            Assert.assertNotNull("等待者应拿到第二次创建的成员", waiterMember.get());
            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(0, stats.getPendingCreateCount());
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());

            pool.release(waiterMember.get());
            released = true;
            PoolStats afterRelease = pool.stats();
            Assert.assertEquals(1, afterRelease.getIdleCount());
            Assert.assertEquals(0, afterRelease.getActiveCount());
            Assert.assertEquals(1, afterRelease.getCreatedCount());
            Assert.assertEquals(0, afterRelease.getPendingCreateCount());
        } finally {
            releaseCreate.countDown();
            TrackedMember wm = waiterMember.get();
            if (!released && wm != null) {
                try {
                    pool.release(wm);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
            }
            producer.interrupt();
            waiter.interrupt();
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);
    }

    // ==================== 工厂钩子与异常隔离 ====================

    @Test
    public void testHookOrderForCreateReuseAndRelease() {
        RecordingFactory factory = new RecordingFactory();
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), first);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1");

            pool.release(first);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1");

            Integer second = pool.acquire();
            Assert.assertSame(first, second);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1",
                    "beforeAcquire:1", "afterAcquire:1");
            Assert.assertEquals(1, pool.stats().getCreatedCount());

            pool.release(second);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1",
                    "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1");
        }
        assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                "beforeRelease:1", "afterRelease:1",
                "beforeAcquire:1", "afterAcquire:1",
                "beforeRelease:1", "afterRelease:1", "destroy:1");
    }

    @Test
    public void testBeforeAcquireFalseOnIdleDestroysAndCreatesNew() {
        AtomicInteger checks = new AtomicInteger();
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                return checks.incrementAndGet() != 2;
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            Assert.assertNotSame(first, second);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1",
                    "beforeAcquire:1", "destroy:1", "create:2", "beforeAcquire:2", "afterAcquire:2");
            PoolStats s = pool.stats();
            Assert.assertEquals(2, s.getCreatedCount());
            Assert.assertEquals(1, s.getDestroyedCount());
            Assert.assertEquals(1, s.getActiveCount());
            Assert.assertEquals(0, s.getIdleCount());
            pool.release(second);
        }
    }

    @Test
    public void testBeforeAcquireThrowsOnIdleDestroysAndCreatesNew() {
        AtomicInteger checks = new AtomicInteger();
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                if (checks.incrementAndGet() == 2) {
                    throw new IOException("idle invalid");
                }
                return true;
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            Assert.assertTrue(factory.events.contains("destroy:1"));
            Assert.assertTrue(factory.events.indexOf("destroy:1") < factory.events.indexOf("create:2"));
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getDestroyedCount());
            pool.release(second);
        }
    }

    @Test
    public void testBeforeAcquireFalseOnNewDestroysAndThrowsWithoutLoop() {
        AtomicBoolean reject = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                return !reject.get();
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            TimedResult<String> outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 1500);
            Assert.assertFalse("不应挂起循环重试", outcome.isTimedOut());
            Assert.assertEquals("thrown", outcome.getResult());
            Assert.assertTrue(caught.get() instanceof PoolException);
            assertEvents(factory, "create:1", "beforeAcquire:1", "destroy:1");
            PoolStats afterFailure = pool.stats();
            Assert.assertEquals(1, afterFailure.getCreatedCount());
            Assert.assertEquals(1, afterFailure.getDestroyedCount());
            Assert.assertEquals(0, afterFailure.getPoolSize());
            Assert.assertEquals(0, afterFailure.getActiveCount());
            Assert.assertEquals(0, afterFailure.getIdleCount());

            reject.set(false);
            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), member);
            pool.release(member);
        }
    }

    @Test
    public void testBeforeAcquireThrowsOnNewDestroysAndThrowsPoolException() {
        AtomicBoolean reject = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                if (reject.get()) {
                    throw new IOException("new member invalid");
                }
                return true;
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            TimedResult<String> outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 1500);
            Assert.assertFalse(outcome.isTimedOut());
            Assert.assertEquals("thrown", outcome.getResult());
            Assert.assertTrue(caught.get() instanceof PoolException);
            Assert.assertEquals("destroy:1", factory.events.get(factory.events.size() - 1));
            Assert.assertEquals(1, pool.stats().getDestroyedCount());
            Assert.assertEquals(0, pool.stats().getPoolSize());

            reject.set(false);
            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), member);
            pool.release(member);
        }
    }

    @Test
    public void testBeforeReleaseFalseDestroysMemberWithoutThrowing() {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeRelease(Integer member) throws Exception {
                super.beforeRelease(member);
                return member.intValue() != 1;
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "destroy:1", "afterRelease:1");
            PoolStats s = pool.stats();
            Assert.assertEquals(0, s.getPoolSize());
            Assert.assertEquals(0, s.getIdleCount());
            Assert.assertEquals(1, s.getCreatedCount());
            Assert.assertEquals(1, s.getDestroyedCount());

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            pool.release(second);
            Assert.assertEquals(1, pool.stats().getIdleCount());
        }
    }

    @Test
    public void testBeforeReleaseThrowsDestroysMemberWithoutThrowing() {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeRelease(Integer member) throws Exception {
                super.beforeRelease(member);
                if (member.intValue() == 1) {
                    throw new IOException("release check failed");
                }
                return true;
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);
            assertEvents(factory, "create:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "destroy:1", "afterRelease:1");
            Assert.assertEquals(0, pool.stats().getPoolSize());

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            pool.release(second);
            Assert.assertEquals(1, pool.stats().getIdleCount());
        }
    }

    @Test
    public void testAfterAcquireAndAfterReleaseExceptionsAreIsolated() {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public void afterAcquire(Integer member) {
                super.afterAcquire(member);
                throw new IllegalStateException("afterAcquire failed");
            }

            @Override
            public void afterRelease(Integer member) {
                super.afterRelease(member);
                throw new IllegalStateException("afterRelease failed");
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            Integer first = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), first);
            pool.release(first);
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            Integer second = pool.acquire();
            Assert.assertSame(first, second);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(second);
        }
    }

    @Test
    public void testCreateFailurePreservesCauseAndSubsequentCreateSucceeds() {
        AtomicBoolean failOnce = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public Integer create() throws Exception {
                if (failOnce.compareAndSet(true, false)) {
                    throw new IOException("create failed");
                }
                return super.create();
            }
        };
        try (ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory)) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            TimedResult<String> outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 1500);
            Assert.assertFalse(outcome.isTimedOut());
            Assert.assertEquals("thrown", outcome.getResult());
            Assert.assertTrue(caught.get() instanceof PoolException);
            Assert.assertTrue("应保留原始 cause", caught.get().getCause() instanceof IOException);
            Assert.assertEquals("create failed", caught.get().getCause().getMessage());
            PoolStats afterFailure = pool.stats();
            Assert.assertEquals(0, afterFailure.getCreatedCount());
            Assert.assertEquals(0, afterFailure.getPoolSize());
            Assert.assertEquals(0, afterFailure.getActiveCount());
            Assert.assertEquals(0, afterFailure.getIdleCount());

            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), member);
            pool.release(member);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testDestroyFailureIsolatedAndShutdownContinues() throws Exception {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public void destroy(Integer member) throws Exception {
                super.destroy(member);
                if (member.intValue() == 1) {
                    throw new IllegalStateException("destroy failed");
                }
            }

            @Override
            public boolean beforeRelease(Integer member) throws Exception {
                super.beforeRelease(member);
                return member.intValue() != 1;
            }
        };
        ConcurrentBagResourcePool<Integer> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(2, 2, 0, 0), factory);
        try {
            Integer first = pool.acquire();
            Integer second = pool.acquire();
            pool.release(first);
            Assert.assertTrue(factory.events.contains("destroy:1"));
            pool.release(second);

            pool.shutdownNow();
            Assert.assertTrue("destroy 异常不应阻止终止",
                    pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            Assert.assertTrue(factory.events.contains("destroy:2"));
            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(stats.getCreatedCount(), stats.getDestroyedCount());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
        }
    }

    // ==================== 等待、交接、超时、中断与拒绝 ====================

    @Test
    public void testWaiterReceivesReleasedInstanceInFifoOrder() {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);

            AcquireTask<TrackedMember> w1 = c.task();
            Assert.assertTrue("W1 应进入等待队列",
                    waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "W1 应入队"));
            AcquireTask<TrackedMember> w2 = c.task();
            Assert.assertTrue("W2 应进入等待队列",
                    waitUntil(() -> pool.stats().getWaitQueueSize() == 2, 1000, "W2 应入队"));

            pool.release(held);
            Assert.assertTrue("W1 应获得交接成员", w1.awaitDone(1500));
            Assert.assertNull(w1.error.get());
            Assert.assertSame("应交接同一个实例", held, w1.member.get());
            Assert.assertTrue("W2 仍在队列",
                    waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "W2 应留在队列"));

            pool.release(held);
            Assert.assertTrue("W2 应随后获得交接成员", w2.awaitDone(1500));
            Assert.assertNull(w2.error.get());
            Assert.assertSame(held, w2.member.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());

            pool.release(held);
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testTryAcquireTimeoutAndConfiguredAcquireTimeoutClearWaitSlot() {
        TrackingFactory factory = new TrackingFactory();
        try (ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 80), factory)) {
            TrackedMember held = pool.acquire();
            TimedResult<TrackedMember> tried = TestUtils.runWithTimeout(
                    () -> pool.tryAcquire(40, TimeUnit.MILLISECONDS), 1500);
            Assert.assertFalse(tried.isTimedOut());
            Assert.assertNull("tryAcquire 超时应返回 null", tried.getResult());
            Assert.assertEquals("超时后等待位应清零", 0, pool.stats().getWaitQueueSize());

            AtomicReference<Throwable> caught = new AtomicReference<>();
            TimedResult<String> outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 1500);
            Assert.assertFalse(outcome.isTimedOut());
            Assert.assertEquals("thrown", outcome.getResult());
            Assert.assertTrue(caught.get() instanceof PoolAcquireTimeoutException);
            Assert.assertEquals("超时后等待位应清零", 0, pool.stats().getWaitQueueSize());

            pool.release(held);
            Assert.assertSame("超时不应造成成员丢失或重复创建", held, pool.acquire());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(held);
        }
    }

    @Test
    public void testTimeoutDoesNotDisturbAlreadyQueuedWaiter() {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);
            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            Assert.assertNull("tryAcquire 超时应返回 null",
                    TestUtils.runWithTimeout(() -> pool.tryAcquire(40, TimeUnit.MILLISECONDS), 1000).getResult());
            Assert.assertEquals("排队中的等待者不应被超时清除", 1, pool.stats().getWaitQueueSize());

            pool.release(held);
            Assert.assertTrue(waiter.awaitDone(1500));
            Assert.assertNull(waiter.error.get());
            Assert.assertSame(held, waiter.member.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testInterruptWhileWaitingRestoresFlagAndClearsQueue() {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);

            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));
            waiter.thread.interrupt();
            Assert.assertTrue("被中断的等待者应退出", waiter.awaitDone(1500));
            Assert.assertTrue(waiter.error.get() instanceof PoolException);
            Assert.assertTrue("cause 应为 InterruptedException",
                    waiter.error.get().getCause() instanceof InterruptedException);
            Assert.assertTrue("应恢复中断标记", waiter.interrupted.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getCreatedCount());

            pool.release(held);
            Assert.assertSame(held, pool.acquire());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(held);
        }
    }

    @Test
    public void testBoundedWaitQueueFullRejectsAcquire() {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 1, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);
            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            AtomicReference<Throwable> caught = new AtomicReference<>();
            TimedResult<String> outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 1000);
            Assert.assertFalse("队列已满且满员应立即拒绝", outcome.isTimedOut());
            Assert.assertEquals("thrown", outcome.getResult());
            Assert.assertTrue(caught.get() instanceof PoolRejectedException);
            Assert.assertEquals(1, pool.stats().getWaitQueueSize());
            Assert.assertEquals(1, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getCreatedCount());

            pool.release(held);
            Assert.assertTrue(waiter.awaitDone(1500));
            Assert.assertSame(held, waiter.member.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
        }
    }

    // ==================== 关闭与非法归还 ====================

    @Test
    public void testGracefulShutdownServesExistingWaiterThenTerminates() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);
            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            pool.shutdown();
            Assert.assertTrue(pool.isShutdown());
            assertShutdownRejected(pool);

            pool.release(held);
            Assert.assertTrue("已有等待者应被归还成员服务", waiter.awaitDone(1500));
            Assert.assertNull(waiter.error.get());
            Assert.assertSame(held, waiter.member.get());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());

            pool.release(held);
            Assert.assertTrue("等待者释放后池应终止",
                    pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            PoolStats s = pool.stats();
            Assert.assertEquals(0, s.getPoolSize());
            Assert.assertEquals(0, s.getActiveCount());
            Assert.assertEquals(0, s.getIdleCount());
            Assert.assertEquals(1, s.getCreatedCount());
            Assert.assertEquals(1, s.getDestroyedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        }
    }

    @Test
    public void testShutdownFailsUnservableWaiterWhenReturnedMemberRejected() throws Exception {
        TrackingFactory factory = new TrackingFactory() {
            @Override
            public boolean beforeRelease(TrackedMember member) {
                return false;
            }
        };
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember held = pool.acquire();
            c.track(held);
            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            pool.shutdown();
            pool.release(held);
            Assert.assertTrue("归还成员不可用且池已关闭时等待者应尽快退出", waiter.awaitDone(1500));
            Assert.assertNull(waiter.member.get());
            Assert.assertTrue("不可服务等待者应以 PoolShutdownException 结束",
                    waiter.error.get() instanceof PoolShutdownException);
            Assert.assertTrue("等待者释放等待位后池应终止",
                    pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            Assert.assertTrue("被拒绝成员应被销毁", held.isDestroyed());
            PoolStats s = pool.stats();
            Assert.assertEquals(0, s.getPoolSize());
            Assert.assertEquals(0, s.getActiveCount());
            Assert.assertEquals(0, s.getIdleCount());
            Assert.assertEquals(0, s.getWaitQueueSize());
            Assert.assertEquals(1, s.getCreatedCount());
            Assert.assertEquals(1, s.getDestroyedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        }
    }

    @Test
    public void testShutdownNowFailsWaiterAndDestroysActiveOnRelease() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        try (Cleanup<TrackedMember> c = new Cleanup<>(new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 2, 0), factory))) {
            Pool<TrackedMember> pool = c.pool;
            TrackedMember active = pool.acquire();
            c.track(active);
            AcquireTask<TrackedMember> waiter = c.task();
            Assert.assertTrue(waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应入队"));

            pool.shutdownNow();
            Assert.assertTrue("shutdownNow 应立即失败等待者", waiter.awaitDone(1000));
            Assert.assertTrue(waiter.error.get() instanceof PoolShutdownException);
            Assert.assertFalse("借出成员不应被强行销毁", active.isDestroyed());
            Assert.assertEquals(0, pool.stats().getDestroyedCount());
            assertShutdownRejected(pool);

            pool.release(active);
            Assert.assertTrue("借出成员归还时应被销毁", active.isDestroyed());
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue(pool.isTerminated());
            PoolStats s = pool.stats();
            Assert.assertEquals(0, s.getPoolSize());
            Assert.assertEquals(0, s.getActiveCount());
            Assert.assertEquals(0, s.getIdleCount());
            Assert.assertEquals(1, s.getCreatedCount());
            Assert.assertEquals(1, s.getDestroyedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        }
    }

    @Test
    public void testShutdownNowDestroysIdleImmediately() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        try (ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(2, 2, 0, 0), factory)) {
            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            pool.release(m1);
            pool.release(m2);
            Assert.assertEquals(2, pool.stats().getIdleCount());

            pool.shutdownNow();
            Assert.assertTrue("idle 成员应立即销毁", m1.isDestroyed() && m2.isDestroyed());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(2, pool.stats().getDestroyedCount());
            Assert.assertTrue(pool.awaitTermination(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        }
    }

    @Test
    public void testIllegalReleaseDoesNotChangeStatsAndRepeatedShutdownIdempotent() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        TrackingFactory otherFactory = new TrackingFactory();
        ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), factory);
        ConcurrentBagResourcePool<TrackedMember> other = new ConcurrentBagResourcePool<>(
                fixedConfig(1, 1, 0, 0), otherFactory);
        try {
            TrackedMember foreign = other.acquire();
            try {
                assertIllegalArgument(() -> pool.release(null), "release(null)");
                assertIllegalArgument(() -> pool.release(foreign), "release 外池成员");
                PoolStats before = pool.stats();
                Assert.assertEquals(0, before.getPoolSize());
                Assert.assertEquals(0, before.getCreatedCount());

                TrackedMember own = pool.acquire();
                pool.release(own);
                assertIllegalArgument(() -> pool.release(own), "重复 release");
                PoolStats after = pool.stats();
                Assert.assertEquals(1, after.getPoolSize());
                Assert.assertEquals(0, after.getActiveCount());
                Assert.assertEquals(1, after.getIdleCount());
                Assert.assertEquals(1, after.getCreatedCount());
                Assert.assertEquals(0, after.getDestroyedCount());

                pool.shutdown();
                pool.shutdown();
                pool.close();
                pool.shutdownNow();
                assertShutdownRejected(pool);
                Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
                Assert.assertTrue(pool.isShutdown());
                Assert.assertTrue(pool.isTerminated());
                Assert.assertEquals(1, pool.stats().getDestroyedCount());
                Assert.assertEquals(factory.createdIds, factory.destroyedIds);
            } finally {
                other.release(foreign);
            }
        } finally {
            other.shutdownNow();
            Assert.assertTrue(other.awaitTermination(1500, TimeUnit.MILLISECONDS));
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
        }
    }

    // ==================== 并发独占与死锁 ====================

    @Test
    public void testConcurrentExclusiveBorrowSimpleAndFixed() {
        TrackingFactory simpleFactory = new TrackingFactory();
        assertExclusiveConcurrency(Pools.newSimplePool(4, simpleFactory), 4);
        Assert.assertEquals(simpleFactory.createdIds, simpleFactory.destroyedIds);

        TrackingFactory fixedFactory = new TrackingFactory();
        assertExclusiveConcurrency(Pools.newFixedPool(4, fixedFactory), 4);
        Assert.assertEquals(fixedFactory.createdIds, fixedFactory.destroyedIds);
    }

    @Test
    public void testDeadlockFreeMixedOperations() {
        TrackingFactory factory = new TrackingFactory();
        try (ConcurrentBagResourcePool<TrackedMember> pool = new ConcurrentBagResourcePool<>(
                fixedConfig(4, 4, 16, 0), factory)) {
            DeadlockResult deadlock = TestUtils.testForDeadlock(6, 50, (t, cycle) -> {
                switch (cycle % 4) {
                    case 0:
                        pool.accept(m -> Assert.assertNotNull(m));
                        break;
                    case 1: {
                        TrackedMember m = pool.tryAcquire(5, TimeUnit.MILLISECONDS);
                        if (m != null) {
                            pool.release(m);
                        }
                        break;
                    }
                    case 2:
                        Assert.assertNotNull(pool.run(m -> m));
                        break;
                    default: {
                        TrackedMember m = pool.tryAcquire(0, TimeUnit.MILLISECONDS);
                        if (m != null) {
                            pool.release(m);
                        }
                        break;
                    }
                }
            }, 10000);
            Assert.assertFalse("混合 borrow/tryAcquire/run/timeout 不应死锁",
                    deadlock.isDeadlockDetected());

            PoolStats s = pool.stats();
            assertStatsNonNegative(s);
            Assert.assertEquals(0, s.getActiveCount());
            Assert.assertEquals(0, s.getWaitQueueSize());
            Assert.assertEquals(s.getPoolSize(), s.getActiveCount() + s.getIdleCount());
            Assert.assertTrue(s.getCreatedCount() <= 4);
            Assert.assertTrue(s.getLargestPoolSize() <= 4);
        }
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);
    }

    private static void assertExclusiveConcurrency(Pool<TrackedMember> pool, int maxSize) {
        try {
            TestUtils.runConcurrentTestWithBarrier(8, 500, (t, cycle) -> {
                TrackedMember member = pool.acquire();
                Assert.assertNotNull(member);
                Assert.assertTrue("同一实例绝不能被两个线程同时持有", member.tryEnter());
                try {
                    if (cycle % 50 == 0) {
                        assertStatsNonNegative(pool.stats());
                    }
                } finally {
                    member.leave();
                    pool.release(member);
                }
            }, 10000);

            PoolStats settled = pool.stats();
            assertStatsNonNegative(settled);
            Assert.assertEquals(0, settled.getActiveCount());
            Assert.assertEquals(0, settled.getWaitQueueSize());
            Assert.assertEquals(settled.getPoolSize(), settled.getActiveCount() + settled.getIdleCount());
            Assert.assertTrue("成员创建数不得超过上限", settled.getCreatedCount() <= maxSize);
            Assert.assertTrue(settled.getLargestPoolSize() <= maxSize);
            Assert.assertEquals(settled.getCreatedCount(), settled.getLargestPoolSize());
        } finally {
            pool.shutdownNow();
            try {
                Assert.assertTrue(pool.awaitTermination(3000, TimeUnit.MILLISECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        PoolStats afterClose = pool.stats();
        Assert.assertEquals(0, afterClose.getPoolSize());
        Assert.assertEquals(0, afterClose.getIdleCount());
        Assert.assertEquals(0, afterClose.getActiveCount());
        Assert.assertEquals(afterClose.getCreatedCount(), afterClose.getDestroyedCount());
    }

    // ==================== 辅助方法 ====================

    private static PoolConfig fixedConfig(int core, int max, int queueCapacity, long acquireTimeoutMs) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .waitQueueCapacity(queueCapacity)
                .acquireTimeout(acquireTimeoutMs, TimeUnit.MILLISECONDS)
                .keepAlive(1, TimeUnit.HOURS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
    }

    private static void assertIllegalArgument(Runnable action, String message) {
        try {
            action.run();
            Assert.fail(message + " 应抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
    }

    private static void assertShutdownRejected(Pool<?> pool) {
        TimedResult<Boolean> result = TestUtils.runWithTimeout(() -> {
            try {
                pool.acquire();
                return Boolean.FALSE;
            } catch (PoolShutdownException expected) {
                return Boolean.TRUE;
            }
        }, 500, TimeUnit.MILLISECONDS);
        Assert.assertFalse("shutdown 后 acquire 不应阻塞", result.isTimedOut());
        Assert.assertEquals("shutdown 后 acquire 应立即抛 PoolShutdownException",
                Boolean.TRUE, result.getResult());
    }

    private static void assertStatsNonNegative(PoolStats s) {
        Assert.assertTrue(s.getCorePoolSize() >= 0);
        Assert.assertTrue(s.getMaximumPoolSize() >= 0);
        Assert.assertTrue(s.getPoolSize() >= 0);
        Assert.assertTrue(s.getActiveCount() >= 0);
        Assert.assertTrue(s.getIdleCount() >= 0);
        Assert.assertTrue(s.getWaitQueueSize() >= 0);
        Assert.assertTrue(s.getPendingCreateCount() >= 0);
        Assert.assertTrue(s.getLargestPoolSize() >= 0);
        Assert.assertTrue(s.getCreatedCount() >= 0);
        Assert.assertTrue(s.getDestroyedCount() >= 0);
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

    private static boolean waitUntil(BooleanSupplier condition, long timeoutMs, String message) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                return false;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return condition.getAsBoolean();
            }
        }
        return true;
    }

    private static Set<Long> maintenanceThreadIds() {
        Set<Long> ids = new HashSet<>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().startsWith("pool-maintenance-")) {
                ids.add(t.getId());
            }
        }
        return ids;
    }

    private static Thread findNewMaintenanceThread(Set<Long> knownIds) {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().startsWith("pool-maintenance-") && !knownIds.contains(t.getId())) {
                return t;
            }
        }
        return null;
    }

    private static void assertEvents(RecordingFactory factory, String... expected) {
        List<String> actual = new ArrayList<>(factory.events);
        Assert.assertEquals(actual.toString(), Arrays.asList(expected), actual);
    }

    private static final class AcquireTask<T> {
        final Thread thread;
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<T> member = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final AtomicBoolean interrupted = new AtomicBoolean();

        AcquireTask(final Pool<T> pool) {
            thread = new Thread(() -> {
                try {
                    member.set(pool.acquire());
                } catch (Throwable e) {
                    error.set(e);
                } finally {
                    interrupted.set(Thread.currentThread().isInterrupted());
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

    private static final class Cleanup<T> implements AutoCloseable {
        final Pool<T> pool;
        final List<T> held = Collections.synchronizedList(new ArrayList<T>());
        final List<AcquireTask<T>> tasks = Collections.synchronizedList(new ArrayList<AcquireTask<T>>());

        Cleanup(Pool<T> pool) {
            this.pool = pool;
        }

        void track(T member) {
            if (member != null) {
                held.add(member);
            }
        }

        AcquireTask<T> task() {
            AcquireTask<T> task = new AcquireTask<>(pool);
            tasks.add(task);
            return task;
        }

        void release(T member) {
            if (member == null) {
                return;
            }
            try {
                pool.release(member);
            } catch (RuntimeException ignored) {
                // 清理阶段忽略非法归还
            }
        }

        @Override
        public void close() {
            for (T member : new ArrayList<>(held)) {
                release(member);
            }
            for (AcquireTask<T> task : new ArrayList<>(tasks)) {
                release(task.member.get());
                if (task.thread.isAlive()) {
                    task.thread.interrupt();
                }
            }
            pool.shutdownNow();
            try {
                pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class TrackedMember {
        private final int id;
        private final AtomicBoolean inUse = new AtomicBoolean(false);
        private final AtomicBoolean destroyed = new AtomicBoolean(false);

        private TrackedMember(int id) {
            this.id = id;
        }

        private int getId() {
            return id;
        }

        private boolean isDestroyed() {
            return destroyed.get();
        }

        private boolean tryEnter() {
            return inUse.compareAndSet(false, true);
        }

        private void leave() {
            inUse.set(false);
        }
    }

    private static class TrackingFactory implements PoolMemberFactory<TrackedMember> {
        private final AtomicInteger idSeq = new AtomicInteger();
        private final Set<Integer> createdIds = Collections.newSetFromMap(
                new ConcurrentHashMap<Integer, Boolean>());
        private final Set<Integer> destroyedIds = Collections.newSetFromMap(
                new ConcurrentHashMap<Integer, Boolean>());

        @Override
        public TrackedMember create() throws Exception {
            TrackedMember member = new TrackedMember(idSeq.incrementAndGet());
            createdIds.add(member.getId());
            return member;
        }

        @Override
        public void destroy(TrackedMember member) {
            member.destroyed.set(true);
            destroyedIds.add(member.getId());
        }
    }

    private static class RecordingFactory implements PoolMemberFactory<Integer> {
        final AtomicInteger idGen = new AtomicInteger();
        final List<String> events = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public Integer create() throws Exception {
            int id = idGen.incrementAndGet();
            events.add("create:" + id);
            return id;
        }

        @Override
        public void destroy(Integer member) throws Exception {
            events.add("destroy:" + member);
        }

        @Override
        public boolean beforeAcquire(Integer member) throws Exception {
            events.add("beforeAcquire:" + member);
            return true;
        }

        @Override
        public void afterAcquire(Integer member) {
            events.add("afterAcquire:" + member);
        }

        @Override
        public boolean beforeRelease(Integer member) throws Exception {
            events.add("beforeRelease:" + member);
            return true;
        }

        @Override
        public void afterRelease(Integer member) {
            events.add("afterRelease:" + member);
        }
    }
}
