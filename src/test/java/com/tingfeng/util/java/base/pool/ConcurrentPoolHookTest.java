package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import com.tingfeng.util.java.base.lang.base.DeadlockResult;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * PoolMemberFactory 钩子与异常隔离测试
 */
public class ConcurrentPoolHookTest {

    private static PoolConfig config(int core, int max, int queue) {
        return PoolConfig.builder()
                .corePoolSize(core)
                .maximumPoolSize(max)
                .waitQueueCapacity(queue)
                .keepAlive(1, TimeUnit.HOURS)
                .maintenanceInterval(10, TimeUnit.SECONDS)
                .build();
    }

    private static class RecordingFactory implements PoolMemberFactory<Integer> {
        final AtomicInteger idGen = new AtomicInteger();
        final List<String> events = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public Integer acquire() throws Exception {
            int id = idGen.incrementAndGet();
            events.add("acquire:" + id);
            return id;
        }

        @Override
        public void release(Integer member) throws Exception {
            events.add("release:" + member);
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

    private static void assertEvents(RecordingFactory factory, String... expected) {
        List<String> actual = new ArrayList<>(factory.events);
        Assert.assertEquals(actual.toString(), Arrays.asList(expected), actual);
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

    @Test
    public void testHookOrderForCreateReuseAndRelease() throws Exception {
        RecordingFactory factory = new RecordingFactory();
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), first);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1");

            pool.release(first);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1");

            Integer second = pool.acquire();
            Assert.assertSame(first, second);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1", "beforeAcquire:1", "afterAcquire:1");
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(0, pool.stats().getDestroyedCount());

            pool.release(second);
        }
    }

    @Test
    public void testFactoryWithOnlyCreateAndDestroyWorks() throws Exception {
        PoolMemberFactory<Object> factory = new PoolMemberFactory<Object>() {
            @Override
            public Object acquire() {
                return new Object();
            }

            @Override
            public void release(Object member) {
            }
        };
        try (ConcurrentPool<Object> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Object member = pool.acquire();
            Assert.assertNotNull(member);
            pool.release(member);

            Assert.assertSame(member, pool.run(m -> m));
            final AtomicBoolean accepted = new AtomicBoolean();
            pool.accept(m -> accepted.set(m == member));
            Assert.assertTrue(accepted.get());
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            Assert.assertEquals(0, pool.stats().getDestroyedCount());
        }
    }

    @Test
    public void testBeforeAcquireFalseOnIdleDestroysAndCreatesNew() throws Exception {
        final AtomicInteger acquireChecks = new AtomicInteger();
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                return acquireChecks.incrementAndGet() != 2;
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            Assert.assertNotSame(first, second);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "afterRelease:1",
                    "beforeAcquire:1", "release:1", "acquire:2", "beforeAcquire:2", "afterAcquire:2");
            PoolStats stats = pool.stats();
            Assert.assertEquals(2, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getDestroyedCount());
            Assert.assertEquals(1, stats.getPoolSize());
            Assert.assertEquals(1, stats.getActiveCount());
            Assert.assertEquals(0, stats.getIdleCount());
            pool.release(second);
        }
    }

    @Test
    public void testBeforeAcquireThrowsOnIdleDestroysAndCreatesNew() throws Exception {
        final AtomicInteger acquireChecks = new AtomicInteger();
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                if (acquireChecks.incrementAndGet() == 2) {
                    throw new IOException("idle member invalid");
                }
                return true;
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            Assert.assertTrue(factory.events.contains("release:1"));
            Assert.assertTrue(factory.events.indexOf("release:1") < factory.events.indexOf("acquire:2"));
            Assert.assertEquals(2, pool.stats().getCreatedCount());
            Assert.assertEquals(1, pool.stats().getDestroyedCount());
            pool.release(second);
        }
    }

    @Test
    public void testBeforeAcquireFalseOnNewDoesNotLoopForever() throws Exception {
        final AtomicBoolean reject = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                return !reject.get();
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            String outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (PoolException e) {
                    return "PoolException";
                }
            }, 2000).getResult();
            Assert.assertEquals("PoolException", outcome);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "release:1");
            PoolStats afterFailure = pool.stats();
            Assert.assertEquals(1, afterFailure.getCreatedCount());
            Assert.assertEquals(1, afterFailure.getDestroyedCount());
            Assert.assertEquals(0, afterFailure.getPoolSize());
            Assert.assertEquals(0, afterFailure.getActiveCount());
            Assert.assertEquals(0, afterFailure.getIdleCount());
            Assert.assertEquals(0, afterFailure.getPendingCreateCount());

            reject.set(false);
            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), member);
            Assert.assertEquals(1, pool.stats().getActiveCount());
            pool.release(member);
        }
    }

    @Test
    public void testBeforeAcquireThrowsOnNewDestroysAndThrowsPoolException() throws Exception {
        final AtomicBoolean reject = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                super.beforeAcquire(member);
                if (reject.get()) {
                    throw new Exception("new member invalid");
                }
                return true;
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            String outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 2000).getResult();
            Assert.assertEquals("thrown", outcome);
            Assert.assertTrue(caught.get() instanceof PoolException);
            Assert.assertEquals("release:1", factory.events.get(factory.events.size() - 1));
            Assert.assertEquals(0, pool.stats().getPoolSize());
            Assert.assertEquals(1, pool.stats().getDestroyedCount());

            reject.set(false);
            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), member);
            pool.release(member);
        }
    }

    @Test
    public void testBeforeReleaseFalseDestroysMemberInsteadOfReusing() throws Exception {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeRelease(Integer member) throws Exception {
                super.beforeRelease(member);
                return member.intValue() != 1;
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "release:1", "afterRelease:1");
            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(1, stats.getCreatedCount());
            Assert.assertEquals(1, stats.getDestroyedCount());

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            pool.release(second);
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(2, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testBeforeReleaseThrowsDestroysMemberWithoutThrowingOut() throws Exception {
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
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);
            assertEvents(factory, "acquire:1", "beforeAcquire:1", "afterAcquire:1",
                    "beforeRelease:1", "release:1", "afterRelease:1");
            Assert.assertEquals(0, pool.stats().getPoolSize());

            Integer second = pool.acquire();
            Assert.assertEquals(Integer.valueOf(2), second);
            pool.release(second);
        }
    }

    @Test
    public void testAfterAcquireExceptionIsIsolated() throws Exception {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public void afterAcquire(Integer member) {
                super.afterAcquire(member);
                throw new IllegalStateException("afterAcquire failed");
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), first);
            pool.release(first);

            Integer second = pool.acquire();
            Assert.assertSame(first, second);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(second);
        }
    }

    @Test
    public void testAfterReleaseExceptionIsIsolated() throws Exception {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public void afterRelease(Integer member) {
                super.afterRelease(member);
                throw new IllegalStateException("afterRelease failed");
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            Integer first = pool.acquire();
            pool.release(first);
            Assert.assertEquals(1, pool.stats().getIdleCount());
            Assert.assertEquals(0, pool.stats().getActiveCount());

            Integer second = pool.acquire();
            Assert.assertSame(first, second);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
            pool.release(second);
        }
    }

    @Test
    public void testCreateFailurePreservesCauseAndCapacity() throws Exception {
        final AtomicBoolean failOnce = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public Integer acquire() throws Exception {
                if (failOnce.compareAndSet(true, false)) {
                    throw new IOException("create failed");
                }
                return super.acquire();
            }
        };
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            String outcome = TestUtils.runWithTimeout(() -> {
                try {
                    pool.acquire();
                    return "acquired";
                } catch (Throwable e) {
                    caught.set(e);
                    return "thrown";
                }
            }, 2000).getResult();
            Assert.assertEquals("thrown", outcome);
            Assert.assertTrue(caught.get() instanceof PoolException);
            Assert.assertTrue("应保留原始 cause", caught.get().getCause() instanceof IOException);
            Assert.assertEquals("create failed", caught.get().getCause().getMessage());
            PoolStats afterFailure = pool.stats();
            Assert.assertEquals(0, afterFailure.getCreatedCount());
            Assert.assertEquals(0, afterFailure.getPoolSize());
            Assert.assertEquals(0, afterFailure.getActiveCount());
            Assert.assertEquals(0, afterFailure.getIdleCount());
            Assert.assertEquals(0, afterFailure.getPendingCreateCount());

            Integer member = pool.acquire();
            Assert.assertEquals(Integer.valueOf(1), member);
            pool.release(member);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testDestroyFailureIsIsolatedAndShutdownContinues() throws Exception {
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public void release(Integer member) throws Exception {
                super.release(member);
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
        ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 2, 0), factory);
        try {
            Integer first = pool.acquire();
            Integer second = pool.acquire();
            pool.release(first);
            Assert.assertTrue(factory.events.contains("release:1"));
            pool.release(second);

            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
            Assert.assertTrue(factory.events.contains("release:2"));
            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getPoolSize());
            Assert.assertEquals(0, stats.getIdleCount());
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(stats.getCreatedCount(), stats.getDestroyedCount());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testBeforeAcquireHookRunsOutsideMainLock() throws Exception {
        final CountDownLatch hookEntered = new CountDownLatch(1);
        final CountDownLatch hookGate = new CountDownLatch(1);
        final AtomicBoolean blocking = new AtomicBoolean(false);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeAcquire(Integer member) throws Exception {
                if (blocking.get() && member.intValue() == 2) {
                    hookEntered.countDown();
                    Assert.assertTrue("钩子等待超时", hookGate.await(2, TimeUnit.SECONDS));
                }
                return super.beforeAcquire(member);
            }
        };
        ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(2, 2, 0), factory);
        final AtomicReference<Integer> waiterResult = new AtomicReference<>();
        final AtomicReference<Throwable> waiterError = new AtomicReference<>();
        final CountDownLatch waiterDone = new CountDownLatch(1);
        try {
            Integer first = pool.acquire();
            Integer second = pool.acquire();
            pool.release(second);
            blocking.set(true);

            Thread waiter = new Thread(() -> {
                try {
                    waiterResult.set(pool.acquire());
                } catch (Throwable e) {
                    waiterError.set(e);
                } finally {
                    waiterDone.countDown();
                }
            });
            waiter.setDaemon(true);
            waiter.start();
            Assert.assertTrue("等待线程应进入 beforeAcquire 钩子", awaitLatch(hookEntered, 2000));

            Integer extra = TestUtils.runWithTimeout(() -> {
                pool.release(first);
                Integer acquired = pool.tryAcquire(1000, TimeUnit.MILLISECONDS);
                if (acquired != null) {
                    pool.release(acquired);
                }
                return acquired;
            }, 2000).getResult();
            Assert.assertEquals("钩子阻塞期间其他线程的 release/acquire 应可完成", first, extra);

            blocking.set(false);
            hookGate.countDown();
            Assert.assertTrue("等待线程应完成 acquire", awaitLatch(waiterDone, 2000));
            Assert.assertNull(waiterError.get());
            Assert.assertEquals(second, waiterResult.get());
            pool.release(waiterResult.get());
        } finally {
            blocking.set(false);
            hookGate.countDown();
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testBeforeReleaseHookRunsOutsideMainLock() throws Exception {
        final CountDownLatch hookEntered = new CountDownLatch(1);
        final CountDownLatch hookGate = new CountDownLatch(1);
        final AtomicBoolean blocking = new AtomicBoolean(true);
        RecordingFactory factory = new RecordingFactory() {
            @Override
            public boolean beforeRelease(Integer member) throws Exception {
                if (blocking.get() && member.intValue() == 1) {
                    hookEntered.countDown();
                    Assert.assertTrue("钩子等待超时", hookGate.await(2, TimeUnit.SECONDS));
                }
                return super.beforeRelease(member);
            }
        };
        ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 2, 0), factory);
        final AtomicReference<Throwable> releaserError = new AtomicReference<>();
        final CountDownLatch releaserDone = new CountDownLatch(1);
        try {
            Integer first = pool.acquire();
            Integer second = pool.acquire();

            Thread releaser = new Thread(() -> {
                try {
                    pool.release(first);
                } catch (Throwable e) {
                    releaserError.set(e);
                } finally {
                    releaserDone.countDown();
                }
            });
            releaser.setDaemon(true);
            releaser.start();
            Assert.assertTrue("释放线程应进入 beforeRelease 钩子", awaitLatch(hookEntered, 2000));

            Integer acquired = TestUtils.runWithTimeout(() -> {
                pool.release(second);
                return pool.tryAcquire(1000, TimeUnit.MILLISECONDS);
            }, 2000).getResult();
            Assert.assertEquals("钩子阻塞期间其他线程的 release/acquire 应可完成", second, acquired);
            if (acquired != null) {
                pool.release(acquired);
            }

            blocking.set(false);
            hookGate.countDown();
            Assert.assertTrue("释放线程应完成 release", awaitLatch(releaserDone, 2000));
            Assert.assertNull(releaserError.get());
        } finally {
            blocking.set(false);
            hookGate.countDown();
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    public void testRunAndAcceptReturnMemberOnCallbackException() throws Exception {
        RecordingFactory factory = new RecordingFactory();
        try (ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(1, 1, 0), factory)) {
            final IllegalStateException runBoom = new IllegalStateException("run boom");
            try {
                pool.run(m -> {
                    throw runBoom;
                });
                Assert.fail("run 应原样抛出回调异常");
            } catch (IllegalStateException e) {
                Assert.assertSame(runBoom, e);
            }
            PoolStats afterRun = pool.stats();
            Assert.assertEquals(0, afterRun.getActiveCount());
            Assert.assertEquals(1, afterRun.getIdleCount());
            Assert.assertEquals(1, afterRun.getCreatedCount());

            final IllegalArgumentException acceptBoom = new IllegalArgumentException("accept boom");
            try {
                pool.accept(m -> {
                    throw acceptBoom;
                });
                Assert.fail("accept 应原样抛出回调异常");
            } catch (IllegalArgumentException e) {
                Assert.assertSame(acceptBoom, e);
            }
            Assert.assertEquals(0, pool.stats().getActiveCount());
            Assert.assertEquals(1, pool.stats().getIdleCount());

            Integer member = pool.run(m -> m);
            Assert.assertEquals(Integer.valueOf(1), member);
            Assert.assertEquals(1, pool.stats().getCreatedCount());
        }
    }

    @Test
    public void testConcurrentHookStressNoDeadlock() throws Exception {
        RecordingFactory factory = new RecordingFactory();
        ConcurrentPool<Integer> pool = new ConcurrentPool<>(config(2, 4, 2), factory);
        try {
            TestUtils.runConcurrentTest(6, 25, (t, c) -> {
                Integer member = pool.acquire();
                try {
                    Assert.assertNotNull(member);
                } finally {
                    pool.release(member);
                }
            }, 10000);

            DeadlockResult result = TestUtils.testForDeadlock(4, 20, (t, c) -> pool.accept(m -> {
            }), 10000);
            Assert.assertFalse("不应发生死锁", result.isDeadlockDetected());

            PoolStats stats = pool.stats();
            Assert.assertEquals(0, stats.getActiveCount());
            Assert.assertEquals(0, stats.getWaitQueueSize());
            Assert.assertEquals(stats.getPoolSize(), stats.getActiveCount() + stats.getIdleCount());
            Assert.assertTrue(stats.getPoolSize() + stats.getPendingCreateCount() <= stats.getMaximumPoolSize());
        } finally {
            pool.shutdownNow();
            Assert.assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS));
        }
        Assert.assertEquals(pool.stats().getCreatedCount(), pool.stats().getDestroyedCount());
        Assert.assertEquals(0, pool.stats().getPoolSize());
    }
}
