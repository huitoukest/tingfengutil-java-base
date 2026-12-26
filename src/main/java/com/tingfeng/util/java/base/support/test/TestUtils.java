package com.tingfeng.util.java.base.support.test;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 测试工具类门面：并发测试、超时、死锁检测、内存屏障、并发极限探测与中断响应测试。
 *
 * <p>公开 API 集中在本门面，具体实现拆分到同包的包级私有 Ops：
 * {@code ConcurrentTestOps}（并发执行/重复执行/异常收集）、
 * {@code ConcurrencyDiagnosticOps}（中断/ThreadLocal/死锁/内存屏障/并发极限）、
 * {@code TimeoutTestOps}（超时执行）。</p>
 */
public final class TestUtils {

    private TestUtils() {
    }

    // ==================== 核心并发测试 ====================

    /**
     * 并发执行测试任务（默认超时 30s）
     */
    public static void runConcurrentTest(int thread, int cycleCountInThread,
                                         BiConsumer<Integer, Integer> action) {
        ConcurrentTestOps.runConcurrentTest(thread, cycleCountInThread, action);
    }

    /**
     * 并发执行测试任务
     */
    public static void runConcurrentTest(int thread, int cycleCountInThread,
                                         BiConsumer<Integer, Integer> action,
                                         long timeoutMs) {
        ConcurrentTestOps.runConcurrentTest(thread, cycleCountInThread, action, timeoutMs);
    }

    /**
     * 并发执行测试任务（带进度回调，回调返回 false 时该线程提前结束）
     */
    public static void runConcurrentTest(int thread, int cycleCountInThread,
                                         BiConsumer<Integer, Integer> action,
                                         BiFunction<Integer, Integer, Boolean> progressCallback,
                                         long timeoutMs) {
        ConcurrentTestOps.runConcurrentTest(thread, cycleCountInThread, action, progressCallback, timeoutMs);
    }

    // ==================== 结果收集 / 栅栏同步 / 重复执行 ====================

    /**
     * 并发执行并按线程收集结果
     */
    public static <T> List<T> runConcurrentTestWithResults(
            int thread, int cycles,
            IntFunction<T> resultFactory,
            BiConsumer<Integer, T> action,
            long timeoutMs) {
        return ConcurrentTestOps.runConcurrentTestWithResults(
                thread, cycles, resultFactory, action, timeoutMs);
    }

    /**
     * 使用 CyclicBarrier 同步起点后并发执行
     */
    public static void runConcurrentTestWithBarrier(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action,
            long timeoutMs) {
        ConcurrentTestOps.runConcurrentTestWithBarrier(thread, cycles, action, timeoutMs);
    }

    /**
     * 重复执行多轮并发测试
     */
    public static void runRepeated(int times, int thread, int cycles,
                                   BiConsumer<Integer, Integer> action) {
        ConcurrentTestOps.runRepeated(times, thread, cycles, action);
    }

    /**
     * 重复执行多轮并发测试，失败时回调 onFailure(轮次, 轮次)
     */
    public static void runRepeated(int times, int thread, int cycles,
                                   BiConsumer<Integer, Integer> action,
                                   BiConsumer<Integer, Integer> onFailure) {
        ConcurrentTestOps.runRepeated(times, thread, cycles, action, onFailure);
    }

    // ==================== 并发诊断 ====================

    /**
     * 测试 worker 线程对中断信号的响应行为
     *
     * @param action   worker 线程执行的任务
     * @param expected 预期的中断响应行为
     * @throws TestInterruptedException join 过程中被中断
     * @throws AssertionError          worker 未观测到中断信号或未按预期终止
     */
    public static void testInterruptResponse(
            Runnable action,
            ExpectedInterruptBehavior expected) {
        ConcurrencyDiagnosticOps.testInterruptResponse(action, expected);
    }

    /**
     * 验证 ThreadLocal 在 worker 线程结束后可被 GC 回收
     */
    public static <T> boolean testThreadLocalCleanup(
            Supplier<T> threadLocalSupplier,
            Runnable action,
            long timeoutMs) throws Exception {
        return ConcurrencyDiagnosticOps.testThreadLocalCleanup(threadLocalSupplier, action, timeoutMs);
    }

    /**
     * 并发执行并检测死锁
     */
    public static DeadlockResult testForDeadlock(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action,
            long timeoutMs) {
        return ConcurrencyDiagnosticOps.testForDeadlock(thread, cycles, action, timeoutMs);
    }

    /**
     * 验证写线程到读线程的 happens-before 可见性
     */
    public static <W> boolean testHappensBefore(
            Supplier<W> writerAction,
            Consumer<W> readerAction,
            Predicate<W> assertion,
            long timeoutMs) throws Exception {
        return ConcurrencyDiagnosticOps.testHappensBefore(writerAction, readerAction, assertion, timeoutMs);
    }

    /**
     * 逐级增加线程数探测并发极限
     */
    public static ConcurrencyLimitResult findConcurrencyLimit(
            IntUnaryOperator actionPerThread,
            int maxThreads,
            long timeoutPerLevel) {
        return ConcurrencyDiagnosticOps.findConcurrencyLimit(actionPerThread, maxThreads, timeoutPerLevel);
    }

    // ==================== 超时+返回值 ====================

    /**
     * 在超时时间内执行并返回结果
     */
    public static <T> TimedResult<T> runWithTimeout(
            Supplier<T> supplier,
            long timeoutMs,
            TimeUnit unit) {
        return TimeoutTestOps.runWithTimeout(supplier, timeoutMs, unit);
    }

    /**
     * 在超时时间内执行并返回结果（毫秒）
     */
    public static <T> TimedResult<T> runWithTimeout(
            Supplier<T> supplier,
            long timeoutMs) {
        return TimeoutTestOps.runWithTimeout(supplier, timeoutMs);
    }

    // ==================== 异常收集 ====================

    /**
     * 并发执行并收集全部异常
     */
    public static List<Throwable> runAndCollectAllErrors(
            int thread, int cycles,
            BiConsumer<Integer, Integer> action) {
        return ConcurrentTestOps.runAndCollectAllErrors(thread, cycles, action);
    }

    // ==================== 兼容性保留方法 ====================

    /**
     * @deprecated Use {@link #runConcurrentTest(int, int, BiConsumer)} instead
     */
    @Deprecated
    public static void printTime(int thread, int cycleCountInThread,
                                  BiConsumer<Integer, Integer> functionVTwo) {
        ConcurrentTestOps.printTime(thread, cycleCountInThread, functionVTwo);
    }

    /**
     * @deprecated Use {@link #runConcurrentTest(int, int, BiConsumer)} instead
     */
    @Deprecated
    public static void printTime(int thread, int cycleCountInThread,
                                  Consumer<Integer> functionVOne) {
        ConcurrentTestOps.printTime(thread, cycleCountInThread, functionVOne);
    }
}
