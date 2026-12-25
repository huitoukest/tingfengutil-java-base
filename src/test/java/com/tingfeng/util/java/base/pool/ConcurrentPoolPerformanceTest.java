package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * ConcurrentPool 8 线程 / 16 线程性能分析测试。
 *
 * <p>默认跳过，使用 {@code -Dpool.perf=true} 启用。仅输出吞吐指标供性能分析与回归对比，
 * 不做与具体机器绑定的绝对阈值断言。</p>
 */
public class ConcurrentPoolPerformanceTest {

    private static final int WARMUP_ROUNDS = 2;
    private static final int MEASURE_ROUNDS = 3;

    private static final class Slot {
        final StringBuilder sb = new StringBuilder(128);

        int work(int mode) {
            sb.setLength(0);
            if (mode == 0) {
                sb.append("abc");
                return sb.length();
            }
            sb.append("token=").append(123456789L).append('&').append("user=alice");
            return sb.toString().length();
        }
    }

    private static PoolMemberFactory<Slot> newFactory() {
        return new PoolMemberFactory<Slot>() {
            @Override
            public Slot acquire() {
                return new Slot();
            }

            @Override
            public void release(Slot member) {
            }
        };
    }

    private static double measure(String name, int threads, int cycles, Pool<Slot> pool, final int mode) {
        for (int i = 0; i < WARMUP_ROUNDS; i++) {
            TestUtils.runConcurrentTestWithBarrier(threads, cycles,
                    (t, c) -> pool.run(slot -> slot.work(mode)), 60_000L);
        }
        double[] rounds = new double[MEASURE_ROUNDS];
        for (int r = 0; r < MEASURE_ROUNDS; r++) {
            long start = System.nanoTime();
            TestUtils.runConcurrentTestWithBarrier(threads, cycles,
                    (t, c) -> pool.run(slot -> slot.work(mode)), 60_000L);
            long elapsed = System.nanoTime() - start;
            rounds[r] = (double) threads * cycles / (elapsed / 1e9);
        }
        double[] sorted = rounds.clone();
        Arrays.sort(sorted);
        double median = sorted[sorted.length / 2];
        System.out.printf("[POOL-PERF] %-46s median=%12.0f ops/s rounds=%s%n",
                name, median, Arrays.toString(rounds));
        return median;
    }

    @Test
    public void testPoolThroughputAt8And16Threads() {
        Assume.assumeTrue("pool perf test is disabled; enable with -Dpool.perf=true",
                Boolean.getBoolean("pool.perf"));
        System.out.println("[POOL-PERF] java=" + System.getProperty("java.version")
                + " processors=" + Runtime.getRuntime().availableProcessors());
        int[] threadCounts = {8, 16};
        for (int threads : threadCounts) {
            int cycles = threads == 8 ? 200_000 : 150_000;
            Pool<Slot> fixed8 = Pools.newFixedPool(8, newFactory());
            try {
                measure("fixed size=8 threads=" + threads + " mode=0", threads, cycles, fixed8, 0);
                measure("fixed size=8 threads=" + threads + " mode=1", threads, cycles / 2, fixed8, 1);
            } finally {
                shutdownAndAwait(fixed8);
            }
            Pool<Slot> lazy8 = Pools.newLazyFixedPool(8, newFactory());
            try {
                measure("lazy  size=8 threads=" + threads + " mode=0", threads, cycles, lazy8, 0);
            } finally {
                shutdownAndAwait(lazy8);
            }
            Pool<Slot> fixed16 = Pools.newFixedPool(16, newFactory());
            try {
                measure("fixed size=16 threads=" + threads + " mode=0", threads, cycles, fixed16, 0);
            } finally {
                shutdownAndAwait(fixed16);
            }
        }
    }

    private static void shutdownAndAwait(Pool<?> pool) {
        pool.shutdownNow();
        try {
            Assert.assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Assert.fail("awaitTermination interrupted");
        }
    }
}
