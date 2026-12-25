package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.LogUtils;
import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import java.util.Arrays;

/**
 * 8 线程性能对比测试。
 *
 * <p>默认跳过，使用以下命令运行：
 * {@code mvn -q -Dpool.perf=true -Dtest=PoolPerformanceComparisonTest test}</p>
 *
 * <p>比较旧 {@code FixedPoolHelper} 与新的 fixed 预设、以及新 simple 预设在
 * 8 线程无竞争/有竞争场景下的吞吐。旧 {@code FixedPoolHelper} 仅在 8 线程实测
 * 明确更快时才考虑替换；否则保持原结构不动。</p>
 *
 * @author huitoukest
 */
public class PoolPerformanceComparisonTest {

    private static final int THREADS = 8;

    private static final class Slot {
        final StringBuilder sb = new StringBuilder(128);

        int work(int mode) {
            if (mode == 0) {
                sb.append("abc");
                return sb.length();
            }
            sb.setLength(0);
            sb.append("token-").append(123456789L);
            return sb.length();
        }
    }

    private interface Operation {
        void run(int threadNo, int cycle);
    }

    private static PoolMemberFactory<Slot> newFactory() {
        return new PoolMemberFactory<Slot>() {
            @Override
            public Slot create() {
                return new Slot();
            }

            @Override
            public void destroy(Slot member) {
            }
        };
    }

    private static double measure(String name, int cycles, int warmupRounds, int measureRounds,
                                  Operation operation) {
        for (int r = 0; r < warmupRounds; r++) {
            TestUtils.runConcurrentTestWithBarrier(THREADS, cycles,
                    (t, c) -> operation.run(t, c), 120_000);
        }
        double[] rates = new double[measureRounds];
        for (int r = 0; r < measureRounds; r++) {
            long start = System.nanoTime();
            TestUtils.runConcurrentTestWithBarrier(THREADS, cycles,
                    (t, c) -> operation.run(t, c), 120_000);
            long elapsed = System.nanoTime() - start;
            rates[r] = (THREADS * (double) cycles) / (elapsed / 1_000_000_000.0);
        }
        Arrays.sort(rates);
        double median = rates[rates.length / 2];
        LogUtils.info("[POOL-PERF] %s: median=%.0f ops/s, rounds=%s",
                name, median, Arrays.toString(rates));
        return median;
    }

    private static double measureLegacyFixed(final int poolSize, final int mode, int cycles) {
        final FixedPoolHelper<Slot> pool = new FixedPoolHelper<Slot>(poolSize,
                new java.util.concurrent.Callable<Slot>() {
                    @Override
                    public Slot call() {
                        return new Slot();
                    }
                });
        try {
            return measure("legacy-fixed size=" + poolSize + " mode=" + mode, cycles, 2, 3,
                    (t, c) -> pool.run(s -> s.work(mode)));
        } finally {
            pool.close();
        }
    }

    private static double measureNewFixed(final int poolSize, final int mode, int cycles) {
        final ResourcePool<Slot> pool = Pools.newFixedPool(poolSize, newFactory());
        try {
            return measure("new-fixed size=" + poolSize + " mode=" + mode, cycles, 2, 3,
                    (t, c) -> pool.run(s -> s.work(mode)));
        } finally {
            pool.shutdownNow();
        }
    }

    private static double measureNewSimple(final int poolSize, final int mode, int cycles) {
        final ResourcePool<Slot> pool = Pools.newSimplePool(poolSize, newFactory());
        try {
            return measure("new-simple size=" + poolSize + " mode=" + mode, cycles, 2, 3,
                    (t, c) -> pool.run(s -> s.work(mode)));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test(timeout = 180_000)
    public void compareFixedAndSimplePresetsUnderEightThreads() {
        Assume.assumeTrue("set -Dpool.perf=true to run the 8-thread performance benchmark",
                Boolean.getBoolean("pool.perf"));
        LogUtils.info("[POOL-PERF] start threads=%d processors=%d java=%s",
                THREADS, Runtime.getRuntime().availableProcessors(),
                System.getProperty("java.version"));

        double legacyFixed8 = measureLegacyFixed(8, 0, 50_000);
        double newFixed8 = measureNewFixed(8, 0, 50_000);
        double legacyFixed8Mode1 = measureLegacyFixed(8, 1, 50_000);
        double newFixed8Mode1 = measureNewFixed(8, 1, 50_000);

        double legacyFixed4 = measureLegacyFixed(4, 0, 5_000);
        double newFixed4 = measureNewFixed(4, 0, 5_000);

        double newSimple8 = measureNewSimple(8, 0, 50_000);
        double newSimple8Mode1 = measureNewSimple(8, 1, 50_000);

        boolean fixedPresetFaster = newFixed8 > legacyFixed8
                && newFixed8Mode1 > legacyFixed8Mode1
                && newFixed4 > legacyFixed4;
        LogUtils.info("[POOL-PERF] fixed-gate(without hooks) legacy8=%.0f new8=%.0f legacy8m1=%.0f "
                        + "new8m1=%.0f legacy4=%.0f new4=%.0f => newFaster=%s",
                legacyFixed8, newFixed8, legacyFixed8Mode1, newFixed8Mode1,
                legacyFixed4, newFixed4, fixedPresetFaster);
        LogUtils.info("[POOL-PERF] simple-preset new8=%.0f new8m1=%.0f",
                newSimple8, newSimple8Mode1);

        Assert.assertTrue("legacy fixed throughput should be positive", legacyFixed8 > 0);
        Assert.assertTrue("new fixed throughput should be positive", newFixed8 > 0);
        Assert.assertTrue("new simple throughput should be positive", newSimple8 > 0);
    }
}
