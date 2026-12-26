package com.tingfeng.util.java.base.support.test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * 并发测试执行核心实现（包级私有）。
 */
final class ConcurrentTestOps {

    private ConcurrentTestOps() {
    }

    static void runConcurrentTest(int thread, int cycleCountInThread,
                                  BiConsumer<Integer, Integer> action) {
        runConcurrentTest(thread, cycleCountInThread, action, TestOpsSupport.DEFAULT_TIMEOUT_MS);
    }

    static void runConcurrentTest(int thread, int cycleCountInThread,
                                  BiConsumer<Integer, Integer> action,
                                  long timeoutMs) {
        TestOpsSupport.validateParams(thread, cycleCountInThread);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(thread);
        AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int j = 0; j < cycleCountInThread && error.get() == null; j++) {
                            action.accept(threadNo, j);
                        }
                    } catch (Throwable e) {
                        error.compareAndSet(null, e);
                    } finally {
                        doneLatch.countDown();
                    }
                }
            }).start();
        }

        startLatch.countDown();
        boolean completed = TestOpsSupport.awaitLatch(doneLatch, timeoutMs);
        if (!completed) {
            throw new TestTimeoutException("Test execution timeout after " + timeoutMs + "ms", timeoutMs);
        }
        Throwable failure = error.get();
        if (failure != null) {
            throw new TestExecutionException("Test execution failed", failure);
        }
    }

    static void runConcurrentTest(int thread, int cycleCountInThread,
                                  BiConsumer<Integer, Integer> action,
                                  BiFunction<Integer, Integer, Boolean> progressCallback,
                                  long timeoutMs) {
        TestOpsSupport.validateParams(thread, cycleCountInThread);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(thread);
        AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int j = 0; j < cycleCountInThread && error.get() == null; j++) {
                            if (progressCallback != null) {
                                Boolean shouldContinue = progressCallback.apply(threadNo, j);
                                if (shouldContinue == null || !shouldContinue) {
                                    break;
                                }
                            }
                            action.accept(threadNo, j);
                        }
                    } catch (Throwable e) {
                        error.compareAndSet(null, e);
                    } finally {
                        doneLatch.countDown();
                    }
                }
            }).start();
        }

        startLatch.countDown();
        boolean completed = TestOpsSupport.awaitLatch(doneLatch, timeoutMs);
        if (!completed) {
            throw new TestTimeoutException("Test execution timeout after " + timeoutMs + "ms", timeoutMs);
        }
        Throwable failure = error.get();
        if (failure != null) {
            throw new TestExecutionException("Test execution failed", failure);
        }
    }

    static <T> List<T> runConcurrentTestWithResults(
            int thread, int cycles,
            IntFunction<T> resultFactory,
            BiConsumer<Integer, T> action,
            long timeoutMs) {
        TestOpsSupport.validateParams(thread, cycles);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(thread);
        List<T> results = Collections.synchronizedList(new ArrayList<T>(thread));
        AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            final T localResult = resultFactory.apply(i);
            results.add(localResult);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int j = 0; j < cycles && error.get() == null; j++) {
                            action.accept(threadNo, localResult);
                        }
                    } catch (Throwable e) {
                        error.compareAndSet(null, e);
                    } finally {
                        doneLatch.countDown();
                    }
                }
            }).start();
        }

        startLatch.countDown();
        boolean completed = TestOpsSupport.awaitLatch(doneLatch, timeoutMs);
        if (!completed) {
            throw new TestTimeoutException("Test execution timeout after " + timeoutMs + "ms", timeoutMs);
        }
        Throwable failure = error.get();
        if (failure != null) {
            throw new TestExecutionException("Test execution failed", failure);
        }
        return results;
    }

    static void runConcurrentTestWithBarrier(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action,
            long timeoutMs) {
        TestOpsSupport.validateParams(thread, cycles);
        final CyclicBarrier barrier = new CyclicBarrier(thread);
        final CountDownLatch doneLatch = new CountDownLatch(thread);
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        barrier.await();
                        for (int j = 0; j < cycles && error.get() == null; j++) {
                            action.accept(threadNo, j);
                        }
                    } catch (Throwable e) {
                        if (!(e instanceof BrokenBarrierException)) {
                            error.compareAndSet(null, e);
                        }
                    } finally {
                        doneLatch.countDown();
                    }
                }
            }).start();
        }

        boolean completed = TestOpsSupport.awaitLatch(doneLatch, timeoutMs);
        if (!completed) {
            throw new TestTimeoutException("Test execution timeout after " + timeoutMs + "ms", timeoutMs);
        }
        Throwable failure = error.get();
        if (failure != null) {
            throw new TestExecutionException("Test execution failed", failure);
        }
    }

    static void runRepeated(int times, int thread, int cycles,
                            BiConsumer<Integer, Integer> action) {
        for (int i = 0; i < times; i++) {
            runConcurrentTest(thread, cycles, action);
        }
    }

    static void runRepeated(int times, int thread, int cycles,
                            BiConsumer<Integer, Integer> action,
                            BiConsumer<Integer, Integer> onFailure) {
        for (int i = 0; i < times; i++) {
            try {
                runConcurrentTest(thread, cycles, action);
            } catch (Throwable e) {
                onFailure.accept(i, i);
            }
        }
    }

    static List<Throwable> runAndCollectAllErrors(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action) {
        TestOpsSupport.validateParams(thread, cycles);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(thread);
        final List<Throwable> errors = Collections.synchronizedList(new ArrayList<Throwable>());

        for (int i = 0; i < thread; i++) {
            final int threadNo = i;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int j = 0; j < cycles; j++) {
                            try {
                                action.accept(threadNo, j);
                            } catch (Throwable e) {
                                errors.add(e);
                            }
                        }
                    } catch (Throwable e) {
                        errors.add(e);
                    } finally {
                        doneLatch.countDown();
                    }
                }
            }).start();
        }

        startLatch.countDown();
        boolean completed = TestOpsSupport.awaitLatch(doneLatch, TestOpsSupport.DEFAULT_TIMEOUT_MS);
        if (!completed) {
            throw new TestTimeoutException(
                    "runAndCollectAllErrors timeout after " + TestOpsSupport.DEFAULT_TIMEOUT_MS + "ms",
                    TestOpsSupport.DEFAULT_TIMEOUT_MS);
        }
        return errors;
    }

    static void printTime(int thread, int cycleCountInThread,
                          BiConsumer<Integer, Integer> action) {
        runConcurrentTest(thread, cycleCountInThread, action);
    }

    static void printTime(int thread, int cycleCountInThread,
                          Consumer<Integer> action) {
        runConcurrentTest(thread, cycleCountInThread, (t, c) -> action.accept(c));
    }
}
