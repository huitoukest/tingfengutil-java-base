package com.tingfeng.util.java.base.support.test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 测试支撑 Ops 共享常量与辅助方法（包级私有）。
 */
final class TestOpsSupport {

    static final long DEFAULT_TIMEOUT_MS = 30_000L;
    static final long DEFAULT_SLEEP_MS = 10L;

    private TestOpsSupport() {
    }

    static void validateParams(int thread, int cycles) {
        if (thread <= 0) {
            throw new IllegalArgumentException("thread must be positive");
        }
        if (cycles <= 0) {
            throw new IllegalArgumentException("cycleCountInThread must be positive");
        }
    }

    static boolean awaitLatch(CountDownLatch latch, long timeoutMs) {
        try {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
