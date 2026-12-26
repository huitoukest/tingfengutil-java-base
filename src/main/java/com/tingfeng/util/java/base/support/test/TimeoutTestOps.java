package com.tingfeng.util.java.base.support.test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * 超时执行与返回值测试实现（包级私有）。
 */
final class TimeoutTestOps {

    private TimeoutTestOps() {
    }

    static <T> TimedResult<T> runWithTimeout(
            Supplier<T> supplier,
            long timeoutMs,
            TimeUnit unit) {
        long startTime = System.currentTimeMillis();
        FutureTask<T> task = new FutureTask<>(supplier::get);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.execute(task);
            T result = task.get(timeoutMs, unit);
            long elapsed = System.currentTimeMillis() - startTime;
            return TimedResult.success(result, elapsed);
        } catch (TimeoutException e) {
            task.cancel(true);
            long elapsed = System.currentTimeMillis() - startTime;
            return TimedResult.timeout(elapsed);
        } catch (Exception e) {
            task.cancel(true);
            long elapsed = System.currentTimeMillis() - startTime;
            return new TimedResult<T>(null, elapsed, false);
        } finally {
            executor.shutdownNow();
        }
    }

    static <T> TimedResult<T> runWithTimeout(
            Supplier<T> supplier,
            long timeoutMs) {
        return runWithTimeout(supplier, timeoutMs, TimeUnit.MILLISECONDS);
    }
}
