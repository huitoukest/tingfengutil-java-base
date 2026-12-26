package com.tingfeng.util.java.base.support.test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 并发诊断与压力测试实现（包级私有）：中断响应、ThreadLocal 清理、死锁检测、happens-before、并发极限。
 */
final class ConcurrencyDiagnosticOps {

    private ConcurrencyDiagnosticOps() {
    }

    static void testInterruptResponse(
            Runnable action,
            ExpectedInterruptBehavior expected) {
        final AtomicBoolean interruptWasObserved = new AtomicBoolean(false);
        Thread worker = new Thread(() -> {
            try {
                action.run();
            } finally {
                interruptWasObserved.set(Thread.currentThread().isInterrupted());
            }
        });

        worker.start();
        worker.interrupt();

        if (expected == ExpectedInterruptBehavior.SET_FLAG_ONLY) {
            try {
                worker.join(TestOpsSupport.DEFAULT_TIMEOUT_MS);
            } catch (InterruptedException e) {
                throw new TestInterruptedException("Join interrupted", e);
            }
            if (worker.isAlive()) {
                worker.interrupt();
            }
        } else {
            try {
                worker.join(TestOpsSupport.DEFAULT_TIMEOUT_MS);
            } catch (InterruptedException e) {
                throw new TestInterruptedException("Join interrupted", e);
            }
            if (worker.isAlive()) {
                worker.interrupt();
                throw new AssertionError("Thread did not terminate");
            }
        }

        if (!interruptWasObserved.get()) {
            throw new AssertionError("Worker thread did not observe the interrupt signal");
        }
    }

    static <T> boolean testThreadLocalCleanup(
            Supplier<T> threadLocalSupplier,
            Runnable action,
            long timeoutMs) throws Exception {
        final AtomicReference<WeakReference<T>> refHolder =
                new AtomicReference<WeakReference<T>>(new WeakReference<T>(null));
        final CountDownLatch doneLatch = new CountDownLatch(1);

        Thread worker = new Thread(() -> {
            try {
                T value = threadLocalSupplier.get();
                refHolder.set(new WeakReference<T>(value));
                action.run();
            } finally {
                doneLatch.countDown();
            }
        });

        worker.start();
        boolean completed = TestOpsSupport.awaitLatch(doneLatch, timeoutMs);
        if (!completed) {
            worker.interrupt();
            throw new TestTimeoutException("Thread did not complete", timeoutMs);
        }

        System.gc();
        Thread.sleep(100);

        WeakReference<T> ref = refHolder.get();
        return ref == null || ref.get() == null;
    }

    static DeadlockResult testForDeadlock(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action,
            long timeoutMs) {
        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();
        ExecutorService executor = Executors.newFixedThreadPool(thread);
        CountDownLatch startLatch = new CountDownLatch(1);
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    for (int j = 0; j < cycles && error.get() == null; j++) {
                        action.accept(threadNo, j);
                    }
                } catch (Throwable e) {
                    error.compareAndSet(null, e);
                }
            });
        }

        startLatch.countDown();
        executor.shutdown();
        boolean completed;
        try {
            completed = executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            completed = false;
        }

        if (!completed) {
            executor.shutdownNow();
        }

        Throwable failure = error.get();
        if (failure != null) {
            throw new TestExecutionException("Test execution failed", failure);
        }

        long[] deadlockedThreads = threadMXBean.findDeadlockedThreads();
        if (deadlockedThreads != null && deadlockedThreads.length > 0) {
            Map<Long, String> traces = new HashMap<Long, String>();
            List<Long> ids = new ArrayList<Long>();
            for (long id : deadlockedThreads) {
                ThreadInfo info = threadMXBean.getThreadInfo(id);
                if (info != null) {
                    traces.put(id, info.toString());
                    ids.add(id);
                }
            }
            return DeadlockResult.withDeadlock(ids, traces);
        }

        return DeadlockResult.noDeadlock();
    }

    static <W> boolean testHappensBefore(
            Supplier<W> writerAction,
            Consumer<W> readerAction,
            Predicate<W> assertion,
            long timeoutMs) throws Exception {
        final AtomicReference<W> sharedRef = new AtomicReference<W>();
        final AtomicBoolean writeCompleted = new AtomicBoolean(false);
        CountDownLatch latch = new CountDownLatch(2);
        final AtomicReference<Throwable> readerError = new AtomicReference<Throwable>();

        Thread writer = new Thread(() -> {
            try {
                W value = writerAction.get();
                sharedRef.set(value);
                writeCompleted.set(true);
            } finally {
                latch.countDown();
            }
        });

        Thread reader = new Thread(() -> {
            try {
                while (!writeCompleted.get()) {
                    Thread.sleep(TestOpsSupport.DEFAULT_SLEEP_MS);
                }
                W value = sharedRef.get();
                readerAction.accept(value);
            } catch (Throwable e) {
                readerError.set(e);
            } finally {
                latch.countDown();
            }
        });

        writer.start();
        reader.start();

        boolean completed = TestOpsSupport.awaitLatch(latch, timeoutMs);
        if (!completed) {
            throw new TestTimeoutException("Happens-before test timeout", timeoutMs);
        }

        Throwable readerErr = readerError.get();
        if (readerErr != null) {
            if (readerErr instanceof RuntimeException) {
                throw (RuntimeException) readerErr;
            }
            if (readerErr instanceof Error) {
                throw (Error) readerErr;
            }
            throw new RuntimeException("Reader thread failed", readerErr);
        }

        W result = sharedRef.get();
        if (assertion != null && result != null) {
            return assertion.test(result);
        }
        return result != null;
    }

    static ConcurrencyLimitResult findConcurrencyLimit(
            IntUnaryOperator actionPerThread,
            int maxThreads,
            long timeoutPerLevel) {
        long startTime = System.currentTimeMillis();

        for (int i = 1; i <= maxThreads; i++) {
            ExecutorService executor = Executors.newFixedThreadPool(i);
            final CountDownLatch latch = new CountDownLatch(i);
            final AtomicReference<Throwable> error = new AtomicReference<Throwable>();

            for (int j = 0; j < i; j++) {
                final int threadNo = j;
                executor.submit(() -> {
                    try {
                        actionPerThread.applyAsInt(threadNo);
                    } catch (Throwable e) {
                        error.compareAndSet(null, e);
                    } finally {
                        latch.countDown();
                    }
                });
            }

            boolean completed;
            try {
                completed = latch.await(timeoutPerLevel, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                executor.shutdownNow();
                break;
            }

            executor.shutdownNow();

            if (!completed || error.get() != null) {
                long duration = System.currentTimeMillis() - startTime;
                String reason = !completed ? "timeout" :
                        "exception: " + (error.get() != null ? error.get().getMessage() : "unknown");
                return new ConcurrencyLimitResult(i - 1, i, duration, reason);
            }
        }

        long duration = System.currentTimeMillis() - startTime;
        return new ConcurrencyLimitResult(maxThreads, 0, duration, null);
    }
}
