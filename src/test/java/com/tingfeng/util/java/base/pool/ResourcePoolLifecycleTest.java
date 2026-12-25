package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import com.tingfeng.util.java.base.lang.base.TimedResult;
import com.tingfeng.util.java.base.lang.exception.BaseException;
import com.tingfeng.util.java.base.lang.exception.PoolAcquireTimeoutException;
import com.tingfeng.util.java.base.lang.exception.PoolException;
import com.tingfeng.util.java.base.lang.exception.PoolRejectedException;
import com.tingfeng.util.java.base.lang.exception.PoolShutdownException;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * ResourcePool 生命周期与淘汰契约测试。
 * <p>
 * 覆盖 keepAlive / maxLifetime 淘汰、维护线程懒启动与及时唤醒、
 * 优雅关闭与立即关闭、等待终止、异常计数守恒以及简单/固定预设池行为。
 */
public class ResourcePoolLifecycleTest {

    // ==================== 配置与异常契约 ====================

    @Test
    public void testConfigDefaultsAndRequiredFields() {
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(4)
                .build();

        Assert.assertEquals(1, config.getCorePoolSize());
        Assert.assertEquals(4, config.getMaximumPoolSize());
        Assert.assertEquals(MemberCreationPolicy.QUEUE_FIRST, config.getMemberCreationPolicy());
        Assert.assertEquals(Integer.MAX_VALUE, config.getWaitQueueCapacity());
        Assert.assertFalse(config.isAllowCoreMemberTimeout());
        Assert.assertEquals(60_000L, config.getKeepAliveMillis());
        Assert.assertEquals(1000L, config.getMaintenanceIntervalMillis());
        Assert.assertEquals(0L, config.getMaxLifetimeMillis());
        Assert.assertEquals(0L, config.getAcquireTimeoutMillis());

        assertBuilderRejected(() -> PoolConfig.builder().maximumPoolSize(2).build(), "缺少 corePoolSize 应失败");
        assertBuilderRejected(() -> PoolConfig.builder().corePoolSize(2).build(), "缺少 maximumPoolSize 应失败");
        assertBuilderRejected(() -> PoolConfig.builder().corePoolSize(3).maximumPoolSize(2).build(),
                "maximumPoolSize 小于 corePoolSize 应失败");
    }

    @Test
    public void testExceptionHierarchy() {
        String[] messages = {"pool", "timeout", "rejected", "shutdown"};
        RuntimeException[] exceptions = new RuntimeException[]{
                new PoolException(messages[0]),
                new PoolAcquireTimeoutException(messages[1]),
                new PoolRejectedException(messages[2]),
                new PoolShutdownException(messages[3])
        };
        for (int i = 0; i < exceptions.length; i++) {
            Assert.assertTrue(exceptions[i].getClass().getName() + " 应继承 BaseException",
                    exceptions[i] instanceof BaseException);
            Assert.assertEquals(messages[i], exceptions[i].getMessage());
        }
        Throwable cause = new IllegalStateException("root");
        PoolException withCause = new PoolException("wrap", cause);
        PoolShutdownException shutdownWithCause = new PoolShutdownException("shutdown", cause);
        Assert.assertSame(cause, withCause.getCause());
        Assert.assertSame(cause, shutdownWithCause.getCause());
        Assert.assertTrue(new PoolAcquireTimeoutException("t", cause) instanceof BaseException);
        Assert.assertTrue(new PoolRejectedException("r", cause) instanceof BaseException);
    }

    // ==================== 基本借还 API ====================

    @Test
    public void testBasicAcquireReleaseRunAcceptAndTryAcquireTimeout() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .acquireTimeout(30, TimeUnit.MILLISECONDS)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config, factory)) {
            TrackedMember first = pool.acquire();
            Assert.assertNotNull(first);
            Assert.assertEquals(1, factory.createCount.get());
            Assert.assertEquals(1, pool.stats().getActiveCount());

            try {
                pool.acquire();
                Assert.fail("配置 acquireTimeout 后无可用成员应抛出 PoolAcquireTimeoutException");
            } catch (PoolAcquireTimeoutException expected) {
                // 预期
            }
            Assert.assertNull("tryAcquire 超时应返回 null", pool.tryAcquire(20, TimeUnit.MILLISECONDS));

            pool.release(first);
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            TrackedMember reused = pool.tryAcquire(200, TimeUnit.MILLISECONDS);
            Assert.assertSame("空闲成员应被复用", first, reused);
            pool.release(reused);

            String result = pool.run(m -> "id=" + m.getId());
            Assert.assertEquals("id=" + first.getId(), result);
            Assert.assertEquals(0, pool.stats().getActiveCount());

            pool.accept(m -> Assert.assertFalse(m.isDestroyed()));
            Assert.assertEquals(0, pool.stats().getActiveCount());

            try {
                pool.run(m -> {
                    throw new IllegalStateException("boom");
                });
                Assert.fail("函数异常应向上传播");
            } catch (IllegalStateException expected) {
                Assert.assertEquals("boom", expected.getMessage());
            }
            Assert.assertEquals("函数抛异常后也应归还成员", 0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            assertStatsNonNegative(pool.stats());
        }
    }

    @Test
    public void testIllegalReleaseArguments() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        TrackingFactory otherFactory = new TrackingFactory();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory);
             Pool<TrackedMember> otherPool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), otherFactory)) {
            TrackedMember foreign = otherPool.acquire();
            try {
                assertIllegalRelease(() -> pool.release(null), "release(null)");
                assertIllegalRelease(() -> pool.release(foreign), "release 外池成员");

                TrackedMember own = pool.acquire();
                pool.release(own);
                assertIllegalRelease(() -> pool.release(own), "重复 release");
            } finally {
                otherPool.release(foreign);
            }
        }
    }

    // ==================== keepAlive / allowCoreMemberTimeout ====================

    @Test
    public void testKeepAliveEvictsOnlyAboveCore() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(3)
                .memberCreationPolicy(MemberCreationPolicy.MAX_MEMBER_FIRST)
                .keepAlive(60, TimeUnit.MILLISECONDS)
                .maintenanceInterval(15, TimeUnit.MILLISECONDS)
                .build();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config, factory)) {
            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            TrackedMember m3 = pool.acquire();
            Assert.assertEquals(3, pool.stats().getActiveCount());
            pool.release(m1);
            pool.release(m2);
            pool.release(m3);

            waitUntil(() -> pool.stats().getIdleCount() == 1
                            && pool.stats().getPoolSize() == 1
                            && factory.destroyCount.get() == 2,
                    2000, "keepAlive 应只淘汰超出 core 的空闲成员");
            Assert.assertEquals(2, factory.destroyedIds.size());
            Assert.assertEquals(3, pool.stats().getCreatedCount());

            TrackedMember retained = pool.acquire();
            Assert.assertTrue("保留的 core 成员应为已有实例",
                    retained == m1 || retained == m2 || retained == m3);
            Assert.assertFalse(retained.isDestroyed());
            pool.release(retained);
            assertStatsNonNegative(pool.stats());
        }
    }

    @Test
    public void testAllowCoreMemberTimeoutEvictsToZero() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(2)
                .memberCreationPolicy(MemberCreationPolicy.MAX_MEMBER_FIRST)
                .keepAlive(60, TimeUnit.MILLISECONDS)
                .maintenanceInterval(15, TimeUnit.MILLISECONDS)
                .allowCoreMemberTimeout(true)
                .build();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config, factory)) {
            TrackedMember first = pool.acquire();
            pool.release(first);

            waitUntil(() -> pool.stats().getPoolSize() == 0
                            && pool.stats().getIdleCount() == 0
                            && factory.destroyCount.get() == 1,
                    2000, "allowCoreMemberTimeout=true 时 core 空闲成员也应淘汰到 0");
            Assert.assertTrue(first.isDestroyed());

            TrackedMember next = pool.acquire();
            Assert.assertNotEquals("-core 成员淘汰后应重新创建", first.getId(), next.getId());
            pool.release(next);
        }
    }

    // ==================== maxLifetime ====================

    @Test
    public void testMaxLifetimeNotDestroyedWhileBorrowedAndDestroyedOnRelease() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 80, 15, false), factory)) {
            TrackedMember borrowed = pool.acquire();
            long deadline = System.currentTimeMillis() + 150;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(5);
            }
            Assert.assertEquals("借出中到期成员不得被销毁", 0, factory.destroyCount.get());
            Assert.assertFalse(borrowed.isDestroyed());

            pool.release(borrowed);
            waitUntil(() -> factory.destroyCount.get() == 1 && pool.stats().getDestroyedCount() == 1,
                    1500, "归还时已到期成员应直接销毁");
            Assert.assertTrue(borrowed.isDestroyed());

            TrackedMember fresh = pool.acquire();
            Assert.assertNotEquals("到期后应得到新实例", borrowed.getId(), fresh.getId());
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            pool.release(fresh);
        }
    }

    @Test
    public void testMaxLifetimeDestroysExpiredIdleIncludingCore() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 80, 15, false), factory)) {
            TrackedMember first = pool.acquire();
            pool.release(first);

            waitUntil(() -> factory.destroyedIds.contains(first.getId())
                            && pool.stats().getIdleCount() == 0
                            && pool.stats().getPoolSize() == 0,
                    2000, "维护线程应销毁已到期的 core 空闲成员");

            TrackedMember next = pool.acquire();
            Assert.assertNotEquals("core 空闲成员到期后应懒创建新实例", first.getId(), next.getId());
            pool.release(next);
        }
    }

    @Test
    public void testMaxLifetimeDoesNotResetOnReuse() throws Exception {
        // 维护周期设长，确保成员更新只来自 acquire 路径的到期判定，而非维护线程淘汰。
        TrackingFactory factory = new TrackingFactory();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 150, 60_000, false), factory)) {
            TrackedMember first = pool.acquire();
            int firstId = first.getId();
            pool.release(first);

            long deadline = System.currentTimeMillis() + 800;
            boolean replaced = false;
            while (System.currentTimeMillis() < deadline && !replaced) {
                TrackedMember m = pool.acquire();
                try {
                    if (m.getId() != firstId) {
                        replaced = true;
                    }
                } finally {
                    pool.release(m);
                }
                Thread.sleep(25);
            }
            Assert.assertTrue("反复短借还累计超过 maxLifetime 后应更换实例（创建时间不重置）", replaced);
            Assert.assertTrue("旧实例应被销毁", factory.destroyedIds.contains(firstId));
            Assert.assertTrue(pool.stats().getCreatedCount() >= 2);
        }
    }

    @Test
    public void testAcquireDoesNotHandOutExpiredIdle() throws Exception {
        // 维护周期远大于 maxLifetime，强制由 acquire 判断 idle 成员是否到期。
        TrackingFactory factory = new TrackingFactory();
        try (Pool<TrackedMember> pool = new ResourcePool<>(config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 60, 60_000, false), factory)) {
            TrackedMember old = pool.acquire();
            pool.release(old);

            long deadline = System.currentTimeMillis() + 120;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(5);
            }
            Assert.assertEquals("维护线程尚未触发，旧成员仍在 idle", 0, factory.destroyCount.get());

            TrackedMember fresh = pool.acquire();
            Assert.assertNotEquals("不得发出已过期的 idle 成员", old.getId(), fresh.getId());
            Assert.assertTrue("过期 idle 成员应被销毁", factory.destroyedIds.contains(old.getId()));
            pool.release(fresh);
        }
    }

    // ==================== 维护线程 ====================

    @Test
    public void testMaintenanceThreadLazyStartAndPromptShutdown() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        Set<Long> before = maintenanceThreadIds();

        PoolConfig config = config(1, 2, MemberCreationPolicy.MAX_MEMBER_FIRST, 60, 0, 60_000, false);
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        try {
            Assert.assertNull("无成员创建前不应启动维护线程", findNewMaintenanceThread(before));

            TrackedMember m = pool.acquire();
            Thread maintenance = null;
            long deadline = System.currentTimeMillis() + 1500;
            while (System.currentTimeMillis() < deadline && maintenance == null) {
                maintenance = findNewMaintenanceThread(before);
                if (maintenance == null) {
                    Thread.sleep(10);
                }
            }
            Assert.assertNotNull("存在可淘汰条件且已创建成员后应懒启动维护线程", maintenance);
            Assert.assertTrue("维护线程必须是 daemon", maintenance.isDaemon());
            Assert.assertTrue(maintenance.getName().startsWith("pool-maintenance-"));
            final Thread maintenanceThread = maintenance;

            pool.release(m);
            long start = System.currentTimeMillis();
            pool.shutdown();
            Assert.assertTrue("shutdown 应快速唤醒维护线程并终止池",
                    pool.awaitTermination(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("不应等到 maintenanceInterval 周期才退出",
                    System.currentTimeMillis() - start < 1000);
            waitUntil(() -> !maintenanceThread.isAlive(), 1000, "维护线程应在 shutdown 后退出");
            Assert.assertTrue(pool.isTerminated());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    // ==================== shutdown / shutdownNow / awaitTermination / close ====================

    @Test
    public void testGracefulShutdownServesWaiters() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory);
        TrackedMember m1 = pool.acquire();
        AtomicReference<TrackedMember> waiterMember = new AtomicReference<>();
        AtomicReference<Throwable> waiterError = new AtomicReference<>();
        CountDownLatch waiterDone = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                waiterMember.set(pool.acquire());
            } catch (Throwable e) {
                waiterError.set(e);
            } finally {
                waiterDone.countDown();
            }
        });
        waiter.start();
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() >= 1, 1000, "等待者应进入等待队列");

            pool.shutdown();
            Assert.assertTrue(pool.isShutdown());
            assertShutdownRejected(pool);

            pool.release(m1);
            Assert.assertTrue("等待者应被归还的成员服务", waiterDone.await(1500, TimeUnit.MILLISECONDS));
            Assert.assertNull("等待者不应失败", waiterError.get());
            Assert.assertSame("优雅关闭下应把归还成员交接给等待者", m1, waiterMember.get());

            // 等待者使用完毕后归还，池才能进入 TERMINATED。
            pool.release(waiterMember.get());
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getDestroyedCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(0, pool.stats().getWaitQueueSize());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        } finally {
            TrackedMember held = waiterMember.get();
            if (held != null && pool.stats().getActiveCount() > 0) {
                try {
                    pool.release(held);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
            }
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    public void testShutdownNowFailsWaitersAndDestroysOnRelease() throws Exception {
        // 不保留 idle 成员，确保等待者确实进入等待队列而非直接拿到 idle 成员。
        TrackingFactory factory = new TrackingFactory();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory);
        TrackedMember active = pool.acquire();

        AtomicReference<Throwable> waiterError = new AtomicReference<>();
        CountDownLatch waiterDone = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                pool.acquire();
            } catch (Throwable e) {
                waiterError.set(e);
            } finally {
                waiterDone.countDown();
            }
        });
        waiter.start();
        boolean released = false;
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() >= 1, 1000, "等待者应已进入队列");

            pool.shutdownNow();
            Assert.assertTrue("等待者应立即失败", waiterDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("shutdownNow 应让等待者以 PoolShutdownException 失败",
                    waiterError.get() instanceof PoolShutdownException);
            Assert.assertFalse("借出成员不得被强行销毁", active.isDestroyed());
            Assert.assertEquals(0, pool.stats().getDestroyedCount());
            assertShutdownRejected(pool);

            pool.release(active);
            released = true;
            Assert.assertTrue(pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue("借出成员归还时应被销毁", active.isDestroyed());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getDestroyedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        } finally {
            if (!released) {
                try {
                    pool.release(active);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
            }
            waiter.interrupt();
            pool.shutdownNow();
        }
    }

    @Test
    public void testShutdownNowDestroysIdleImmediately() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(
                config(2, 2, MemberCreationPolicy.MAX_MEMBER_FIRST, 0, 0, 1000, false), factory);
        TrackedMember m1 = pool.acquire();
        TrackedMember m2 = pool.acquire();
        pool.release(m1);
        pool.release(m2);
        try {
            Assert.assertEquals(2, pool.stats().getIdleCount());
            pool.shutdownNow();
            Assert.assertTrue("idle 成员应立即销毁", m1.isDestroyed() && m2.isDestroyed());
            Assert.assertEquals(0, pool.stats().getIdleCount());
            Assert.assertEquals(2, pool.stats().getDestroyedCount());
            Assert.assertTrue(pool.awaitTermination(1000, TimeUnit.MILLISECONDS));
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void testShutdownNowDuringBeforeAcquireRejectsInFlightAcquire() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean firstBeforeAcquire = new AtomicBoolean(false);
        CountDownLatch beforeAcquireEntered = new CountDownLatch(1);
        CountDownLatch releaseBeforeAcquire = new CountDownLatch(1);
        PoolMemberFactory<TrackedMember> factory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }

            @Override
            public boolean beforeAcquire(TrackedMember member) throws Exception {
                if (firstBeforeAcquire.compareAndSet(false, true)) {
                    beforeAcquireEntered.countDown();
                    releaseBeforeAcquire.await();
                }
                return true;
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(0)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        AtomicReference<TrackedMember> acquired = new AtomicReference<>();
        AtomicReference<Throwable> acquireError = new AtomicReference<>();
        CountDownLatch acquireDone = new CountDownLatch(1);
        Thread acquirer = new Thread(() -> {
            try {
                acquired.set(pool.acquire());
            } catch (Throwable e) {
                acquireError.set(e);
            } finally {
                acquireDone.countDown();
            }
        });
        acquirer.start();
        try {
            Assert.assertTrue("beforeAcquire 应已进入阻塞",
                    beforeAcquireEntered.await(1000, TimeUnit.MILLISECONDS));

            pool.shutdownNow();
            releaseBeforeAcquire.countDown();

            Assert.assertTrue("shutdownNow 后 in-flight acquire 应尽快退出",
                    acquireDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull("不应返回成员", acquired.get());
            Assert.assertTrue("应抛出 PoolShutdownException 而非返回成员",
                    acquireError.get() instanceof PoolShutdownException);
            waitUntil(() -> {
                PoolStats s = pool.stats();
                return s.getPoolSize() == 0 && s.getActiveCount() == 0 && s.getIdleCount() == 0
                        && s.getCreatedCount() == 1 && s.getDestroyedCount() == 1
                        && s.getPendingCreateCount() == 0;
            }, 1000, "in-flight 成员应被销毁且统计清零");
            Assert.assertTrue(pool.awaitTermination(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue(pool.isTerminated());
            Assert.assertEquals(base.createdIds, base.destroyedIds);
        } finally {
            releaseBeforeAcquire.countDown();
            acquirer.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
    }

    // ==================== 优雅关闭活性与 prestart 失败授权 ====================

    @Test
    public void testGracefulShutdownFailsWaitersWhenCreateAborted() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean firstCreateStarted = new AtomicBoolean(false);
        CountDownLatch createEntered = new CountDownLatch(1);
        CountDownLatch releaseCreate = new CountDownLatch(1);
        PoolMemberFactory<TrackedMember> factory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                if (firstCreateStarted.compareAndSet(false, true)) {
                    createEntered.countDown();
                    releaseCreate.await();
                }
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(2)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        AtomicReference<TrackedMember> pMember = new AtomicReference<>();
        AtomicReference<Throwable> pError = new AtomicReference<>();
        CountDownLatch pDone = new CountDownLatch(1);
        AtomicReference<TrackedMember> wMember = new AtomicReference<>();
        AtomicReference<Throwable> wError = new AtomicReference<>();
        CountDownLatch wDone = new CountDownLatch(1);
        Thread producer = new Thread(() -> {
            try {
                pMember.set(pool.acquire());
            } catch (Throwable e) {
                pError.set(e);
            } finally {
                pDone.countDown();
            }
        });
        Thread waiter = new Thread(() -> {
            try {
                wMember.set(pool.acquire());
            } catch (Throwable e) {
                wError.set(e);
            } finally {
                wDone.countDown();
            }
        });
        producer.start();
        try {
            Assert.assertTrue("首次 create 应已进入阻塞", createEntered.await(1000, TimeUnit.MILLISECONDS));
            waitUntil(() -> pool.stats().getPendingCreateCount() == 1, 1000, "pendingCreate 应为 1");
            waiter.start();
            waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应进入队列");

            pool.shutdown();
            releaseCreate.countDown();

            Assert.assertTrue("创建线程应尽快退出", pDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("等待者应尽快退出且不挂起", wDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull("创建线程不应返回成员", pMember.get());
            Assert.assertNull("等待者不应返回成员", wMember.get());
            Assert.assertTrue("创建线程应收到 PoolShutdownException",
                    pError.get() instanceof PoolShutdownException);
            Assert.assertTrue("等待者应收到 PoolShutdownException",
                    wError.get() instanceof PoolShutdownException);
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
            waitUntil(() -> {
                PoolStats s = pool.stats();
                return s.getPoolSize() == 0 && s.getActiveCount() == 0 && s.getIdleCount() == 0
                        && s.getWaitQueueSize() == 0 && s.getPendingCreateCount() == 0
                        && s.getCreatedCount() == 1 && s.getDestroyedCount() == 1;
            }, 1000, "中止创建的成员与等待队列应全部清理");
            Assert.assertEquals(base.createdIds, base.destroyedIds);
        } finally {
            releaseCreate.countDown();
            producer.interrupt();
            waiter.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
    }

    @Test
    public void testGracefulShutdownFailsWaitersWhenReturnedMemberInvalid() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean rejectBeforeRelease = new AtomicBoolean(false);
        PoolMemberFactory<TrackedMember> factory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }

            @Override
            public boolean beforeRelease(TrackedMember member) throws Exception {
                return !rejectBeforeRelease.get();
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(2)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        TrackedMember m = pool.acquire();
        rejectBeforeRelease.set(true);
        AtomicReference<TrackedMember> wMember = new AtomicReference<>();
        AtomicReference<Throwable> wError = new AtomicReference<>();
        CountDownLatch wDone = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                wMember.set(pool.acquire());
            } catch (Throwable e) {
                wError.set(e);
            } finally {
                wDone.countDown();
            }
        });
        waiter.start();
        boolean released = false;
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应进入队列");
            pool.shutdown();
            pool.release(m);
            released = true;

            Assert.assertTrue("等待者应尽快退出且不挂起", wDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull("等待者不应返回已失效成员", wMember.get());
            Assert.assertTrue("等待者应收到 PoolShutdownException",
                    wError.get() instanceof PoolShutdownException);
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("失效成员应被销毁", m.isDestroyed());
            PoolStats stats = pool.stats();
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getDestroyedCount());
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(base.createdIds, base.destroyedIds);
        } finally {
            if (!released) {
                try {
                    pool.release(m);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
                TrackedMember wm = wMember.get();
                if (wm != null) {
                    try {
                        pool.release(wm);
                    } catch (IllegalArgumentException ignored) {
                        // 已归还
                    }
                }
            }
            waiter.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
    }

    @Test
    public void testGracefulShutdownFailsRemainingWaitersAfterHandoffRejected() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean rejectBeforeAcquire = new AtomicBoolean(false);
        PoolMemberFactory<TrackedMember> factory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }

            @Override
            public boolean beforeAcquire(TrackedMember member) throws Exception {
                return !rejectBeforeAcquire.get();
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(2)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        TrackedMember m = pool.acquire();
        rejectBeforeAcquire.set(true);
        AtomicReference<TrackedMember> w1Member = new AtomicReference<>();
        AtomicReference<Throwable> w1Error = new AtomicReference<>();
        CountDownLatch w1Done = new CountDownLatch(1);
        AtomicReference<TrackedMember> w2Member = new AtomicReference<>();
        AtomicReference<Throwable> w2Error = new AtomicReference<>();
        CountDownLatch w2Done = new CountDownLatch(1);
        Thread waiter1 = new Thread(() -> {
            try {
                w1Member.set(pool.acquire());
            } catch (Throwable e) {
                w1Error.set(e);
            } finally {
                w1Done.countDown();
            }
        });
        Thread waiter2 = new Thread(() -> {
            try {
                w2Member.set(pool.acquire());
            } catch (Throwable e) {
                w2Error.set(e);
            } finally {
                w2Done.countDown();
            }
        });
        waiter1.start();
        boolean released = false;
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "W1 应进入队列");
            waiter2.start();
            waitUntil(() -> pool.stats().getWaitQueueSize() == 2, 1000, "W2 应进入队列");

            pool.shutdown();
            pool.release(m);
            released = true;

            Assert.assertTrue("W1 应尽快退出", w1Done.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("剩余 W2 应被及时中止而非挂起", w2Done.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull(w1Member.get());
            Assert.assertNull(w2Member.get());
            Assert.assertTrue("W1 应收到 PoolShutdownException",
                    w1Error.get() instanceof PoolShutdownException);
            Assert.assertTrue("W2 应收到 PoolShutdownException",
                    w2Error.get() instanceof PoolShutdownException);
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
            PoolStats stats = pool.stats();
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getDestroyedCount());
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(base.createdIds, base.destroyedIds);
        } finally {
            if (!released) {
                try {
                    pool.release(m);
                } catch (IllegalArgumentException ignored) {
                    // 已归还
                }
                TrackedMember w1m = w1Member.get();
                if (w1m != null) {
                    try {
                        pool.release(w1m);
                    } catch (IllegalArgumentException ignored) {
                        // 已归还
                    }
                }
                TrackedMember w2m = w2Member.get();
                if (w2m != null) {
                    try {
                        pool.release(w2m);
                    } catch (IllegalArgumentException ignored) {
                        // 已归还
                    }
                }
            }
            waiter1.interrupt();
            waiter2.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
    }

    @Test
    public void testPrestartCreateFailureGrantsWaiter() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean firstCreateStarted = new AtomicBoolean(false);
        CountDownLatch createEntered = new CountDownLatch(1);
        CountDownLatch releaseCreate = new CountDownLatch(1);
        PoolMemberFactory<TrackedMember> factory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                if (firstCreateStarted.compareAndSet(false, true)) {
                    createEntered.countDown();
                    releaseCreate.await();
                    throw new IOException("first create failed");
                }
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(2)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        AtomicBoolean prestartResult = new AtomicBoolean(false);
        AtomicReference<Throwable> prestartError = new AtomicReference<>();
        CountDownLatch prestartDone = new CountDownLatch(1);
        AtomicReference<TrackedMember> wMember = new AtomicReference<>();
        AtomicReference<Throwable> wError = new AtomicReference<>();
        CountDownLatch wDone = new CountDownLatch(1);
        Thread prestartThread = new Thread(() -> {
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
                wMember.set(pool.acquire());
            } catch (Throwable e) {
                wError.set(e);
            } finally {
                wDone.countDown();
            }
        });
        prestartThread.start();
        boolean released = false;
        try {
            Assert.assertTrue("首次 create 应已进入阻塞", createEntered.await(1000, TimeUnit.MILLISECONDS));
            waitUntil(() -> pool.stats().getPendingCreateCount() == 1, 1000, "pendingCreate 应为 1");
            waiter.start();
            waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000, "等待者应进入队列");

            releaseCreate.countDown();
            Assert.assertTrue("prestart 线程应尽快结束", prestartDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("prestart 失败应抛 PoolException", prestartError.get() instanceof PoolException);
            Assert.assertTrue("PoolException 应包装 IOException",
                    prestartError.get().getCause() instanceof IOException);
            Assert.assertFalse(prestartResult.get());

            Assert.assertTrue("等待者应被授权创建并成功返回", wDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull("等待者不应异常", wError.get());
            Assert.assertNotNull("等待者应拿到第二次创建的成员", wMember.get());
            PoolStats stats = pool.stats();
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(0, stats.getPendingCreateCount());

            pool.release(wMember.get());
            released = true;
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());
        } finally {
            releaseCreate.countDown();
            if (!released) {
                TrackedMember wm = wMember.get();
                if (wm != null) {
                    try {
                        pool.release(wm);
                    } catch (IllegalArgumentException ignored) {
                        // 已归还
                    }
                }
            }
            prestartThread.interrupt();
            waiter.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
        Assert.assertEquals(base.createCount.get(), base.destroyCount.get());
        Assert.assertEquals(base.createdIds, base.destroyedIds);
    }

    @Test
    public void testAwaitTerminationTimeoutTrueAndInterrupt() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory);
        TrackedMember held = pool.acquire();
        try {
            pool.shutdown();
            Assert.assertFalse("仍有借出成员时 awaitTermination 应返回 false",
                    pool.awaitTermination(40, TimeUnit.MILLISECONDS));
            Assert.assertFalse(pool.isTerminated());

            AtomicBoolean interruptedSeen = new AtomicBoolean(false);
            Thread interruptedWaiter = new Thread(() -> {
                Thread.currentThread().interrupt();
                try {
                    pool.awaitTermination(500, TimeUnit.MILLISECONDS);
                } catch (InterruptedException expected) {
                    interruptedSeen.set(true);
                }
            });
            interruptedWaiter.start();
            waitUntil(interruptedSeen::get, 1000, "保持中断状态时 awaitTermination 应抛 InterruptedException");

            pool.release(held);
            Assert.assertTrue("全部归还后 awaitTermination 应返回 true",
                    pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isShutdown());
            Assert.assertTrue(pool.isTerminated());
        } finally {
            if (pool.stats().getActiveCount() > 0) {
                pool.release(held);
            }
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    public void testRepeatedShutdownIdempotentAndClose() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory);
        TrackedMember m = pool.acquire();
        pool.release(m);
        pool.shutdown();
        pool.shutdown();
        Assert.assertTrue(pool.awaitTermination(1000, TimeUnit.MILLISECONDS));
        pool.shutdownNow();
        pool.shutdown();
        Assert.assertTrue(pool.isTerminated());
        Assert.assertEquals(pool.stats().getCreatedCount(), pool.stats().getDestroyedCount());
        Assert.assertEquals(factory.createdIds, factory.destroyedIds);

        TrackingFactory closeFactory = new TrackingFactory();
        try (Pool<TrackedMember> closePool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), closeFactory)) {
            TrackedMember cm = closePool.acquire();
            closePool.release(cm);
        }
        // try-with-resources 退出后 close() 应完成关闭
        Assert.assertEquals(closeFactory.createCount.get(), closeFactory.destroyCount.get());
    }

    @Test
    public void testDestroyExceptionStillTerminatesAndCounts() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        factory.failDestroy = true;
        try (Pool<TrackedMember> pool = new ResourcePool<>(
                config(1, 1, MemberCreationPolicy.QUEUE_FIRST, 0, 0, 1000, false), factory)) {
            TrackedMember m = pool.acquire();
            pool.release(m);
            pool.shutdown();
            Assert.assertTrue("destroy 抛异常不应阻止终止", pool.awaitTermination(1500, TimeUnit.MILLISECONDS));
            Assert.assertTrue(pool.isTerminated());
            Assert.assertEquals("销毁次数应守恒", pool.stats().getCreatedCount(), pool.stats().getDestroyedCount());
            Assert.assertEquals(factory.createdIds, factory.destroyedIds);
        }
    }

    // ==================== 预设池与预启动 ====================

    @Test
    public void testSimplePoolPreset() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        Set<Long> before = maintenanceThreadIds();
        try (Pool<TrackedMember> pool = Pools.newSimplePool(2, factory)) {
            Assert.assertEquals("simple 池应懒创建", 0, factory.createCount.get());
            Assert.assertEquals(0, pool.stats().getPoolSize());

            TrackedMember m1 = pool.acquire();
            Assert.assertEquals(1, factory.createCount.get());
            pool.release(m1);
            TrackedMember reused = pool.acquire();
            Assert.assertSame("simple 池应复用 idle 成员", m1, reused);

            TrackedMember m2 = pool.acquire();
            Assert.assertEquals(2, factory.createCount.get());
            Assert.assertNull("simple 池不得超过并发上限", pool.tryAcquire(40, TimeUnit.MILLISECONDS));
            pool.release(reused);
            pool.release(m2);
            Assert.assertNull("simple 预设不应启动维护线程", findNewMaintenanceThread(before));
        }
    }

    @Test
    public void testFixedPoolPreset() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        Set<Long> before = maintenanceThreadIds();
        try (Pool<TrackedMember> pool = Pools.newFixedPool(3, factory)) {
            waitUntil(() -> pool.stats().getPoolSize() == 3 && factory.createCount.get() == 3,
                    1000, "fixed 池应预创建全部成员");

            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            TrackedMember m3 = pool.acquire();
            Assert.assertNull("fixed 池并发上限应为 maxSize", pool.tryAcquire(40, TimeUnit.MILLISECONDS));
            pool.release(m1);
            pool.release(m2);
            pool.release(m3);
            Assert.assertEquals("fixed 池应复用预创建成员", 3, factory.createCount.get());
            Assert.assertNull("fixed 预设不应启动维护线程", findNewMaintenanceThread(before));
        }
        Assert.assertEquals(3, factory.destroyCount.get());
    }

    @Test
    public void testPrestartCoreMembers() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(2)
                .maximumPoolSize(4)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        try (ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory)) {
            Assert.assertEquals(0, pool.stats().getCreatedCount());
            Assert.assertTrue(pool.prestartCoreMember());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.prestartAllCoreMembers();
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertEquals(2, pool.stats().getIdleCount());

            TrackedMember m1 = pool.acquire();
            TrackedMember m2 = pool.acquire();
            Assert.assertEquals("预启动成员应直接被借用", 2, pool.stats().getCreatedCount());
            pool.release(m1);
            pool.release(m2);
        }
    }

    @Test
    public void testPrestartCreateHandsOffToQueuedWaiter() throws Exception {
        TrackingFactory base = new TrackingFactory();
        AtomicBoolean firstCreateStarted = new AtomicBoolean(false);
        CountDownLatch firstCreateRelease = new CountDownLatch(1);
        PoolMemberFactory<TrackedMember> blockingFactory = new PoolMemberFactory<TrackedMember>() {
            @Override
            public TrackedMember create() throws Exception {
                if (firstCreateStarted.compareAndSet(false, true)) {
                    firstCreateRelease.await();
                }
                return base.create();
            }

            @Override
            public void destroy(TrackedMember member) throws Exception {
                base.destroy(member);
            }
        };
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(2)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, blockingFactory);
        AtomicBoolean prestartResult = new AtomicBoolean(false);
        AtomicReference<Throwable> prestartError = new AtomicReference<>();
        CountDownLatch prestartDone = new CountDownLatch(1);
        AtomicReference<TrackedMember> waiterMember = new AtomicReference<>();
        AtomicReference<Throwable> waiterError = new AtomicReference<>();
        CountDownLatch waiterDone = new CountDownLatch(1);

        Thread prestartThread = new Thread(() -> {
            try {
                prestartResult.set(pool.prestartCoreMember());
            } catch (Throwable e) {
                prestartError.set(e);
            } finally {
                prestartDone.countDown();
            }
        });
        Thread waiterThread = new Thread(() -> {
            try {
                waiterMember.set(pool.acquire());
            } catch (Throwable e) {
                waiterError.set(e);
            } finally {
                waiterDone.countDown();
            }
        });
        prestartThread.start();
        boolean released = false;
        try {
            waitUntil(() -> firstCreateStarted.get() && pool.stats().getPendingCreateCount() == 1,
                    1000, "prestart 的首次 create 应已阻塞并计入 pendingCreate");
            waiterThread.start();
            waitUntil(() -> pool.stats().getWaitQueueSize() == 1, 1000,
                    "acquire 应在 prestart 创建期间进入等待队列");

            firstCreateRelease.countDown();
            Assert.assertTrue("prestart 线程应完成", prestartDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertTrue("等待者应快速获得交接成员", waiterDone.await(1000, TimeUnit.MILLISECONDS));
            Assert.assertNull("prestart 不应异常", prestartError.get());
            Assert.assertNull("等待者不应异常", waiterError.get());
            Assert.assertTrue("prestartCoreMember 应返回 true", prestartResult.get());
            Assert.assertNotNull(waiterMember.get());

            PoolStats stats = pool.stats();
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(0, stats.getPendingCreateCount());

            pool.release(waiterMember.get());
            released = true;
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());
        } finally {
            firstCreateRelease.countDown();
            if (!released) {
                TrackedMember m = waiterMember.get();
                if (m != null) {
                    try {
                        pool.release(m);
                    } catch (IllegalArgumentException ignored) {
                        // 已归还
                    }
                }
            }
            prestartThread.interrupt();
            waiterThread.interrupt();
            pool.shutdownNow();
            pool.awaitTermination(2000, TimeUnit.MILLISECONDS);
        }
        Assert.assertEquals(base.createCount.get(), base.destroyCount.get());
        Assert.assertEquals(base.createdIds, base.destroyedIds);
    }

    @Test
    public void testBoundedWaitQueueRejects() throws Exception {
        TrackingFactory factory = new TrackingFactory();
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(1)
                .maximumPoolSize(1)
                .memberCreationPolicy(MemberCreationPolicy.QUEUE_FIRST)
                .waitQueueCapacity(1)
                .keepAlive(0, TimeUnit.MILLISECONDS)
                .maintenanceInterval(1000, TimeUnit.MILLISECONDS)
                .build();
        ResourcePool<TrackedMember> pool = new ResourcePool<>(config, factory);
        TrackedMember held = pool.acquire();
        AtomicReference<TrackedMember> waiterMember = new AtomicReference<>();
        AtomicReference<Throwable> waiterError = new AtomicReference<>();
        Thread waiter = new Thread(() -> {
            try {
                waiterMember.set(pool.acquire());
            } catch (Throwable e) {
                waiterError.set(e);
            }
        });
        waiter.start();
        try {
            waitUntil(() -> pool.stats().getWaitQueueSize() >= 1, 1000, "等待者应进入有界队列");
            try {
                pool.tryAcquire(100, TimeUnit.MILLISECONDS);
                Assert.fail("等待队列已满且达到最大成员数时应抛出 PoolRejectedException");
            } catch (PoolRejectedException expected) {
                // 预期
            }
            pool.release(held);
            waitUntil(() -> !waiter.isAlive(), 1000, "等待者应获得归还的成员并退出");
            Assert.assertNull("等待者不应失败", waiterError.get());
            TrackedMember wm = waiterMember.get();
            Assert.assertNotNull(wm);
            pool.release(wm);
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2000, TimeUnit.MILLISECONDS));
        }
    }

    // ==================== 辅助方法 ====================

    private static PoolConfig config(int core, int max, MemberCreationPolicy policy,
                                     long keepAliveMs, long maxLifetimeMs, long maintenanceMs,
                                     boolean allowCoreTimeout) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .memberCreationPolicy(policy)
                .keepAlive(keepAliveMs, TimeUnit.MILLISECONDS)
                .maxLifetime(maxLifetimeMs, TimeUnit.MILLISECONDS)
                .maintenanceInterval(maintenanceMs, TimeUnit.MILLISECONDS)
                .allowCoreMemberTimeout(allowCoreTimeout)
                .build();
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
        Assert.assertEquals("shutdown 后 acquire 应立即抛 PoolShutdownException", Boolean.TRUE, result.getResult());
    }

    private static void assertIllegalRelease(Runnable action, String description) {
        try {
            action.run();
            Assert.fail(description + " 应抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
    }

    private static void assertBuilderRejected(Runnable build, String description) {
        try {
            build.run();
            Assert.fail(description);
        } catch (RuntimeException expected) {
            // 预期（IllegalArgumentException / IllegalStateException / NullPointerException）
        }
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

    private static final class TrackedMember {
        private final int id;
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
    }

    private static class TrackingFactory implements PoolMemberFactory<TrackedMember> {
        private final AtomicInteger idSeq = new AtomicInteger();
        private final AtomicInteger createCount = new AtomicInteger();
        private final AtomicInteger destroyCount = new AtomicInteger();
        private final Set<Integer> createdIds = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
        private final Set<Integer> destroyedIds = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
        private volatile boolean failDestroy = false;

        @Override
        public TrackedMember create() throws Exception {
            TrackedMember member = new TrackedMember(idSeq.incrementAndGet());
            createCount.incrementAndGet();
            createdIds.add(member.getId());
            return member;
        }

        @Override
        public void destroy(TrackedMember member) throws Exception {
            member.destroyed.set(true);
            if (destroyedIds.add(member.getId())) {
                destroyCount.incrementAndGet();
            }
            if (failDestroy) {
                throw new RuntimeException("destroy failed: " + member.getId());
            }
        }
    }
}
