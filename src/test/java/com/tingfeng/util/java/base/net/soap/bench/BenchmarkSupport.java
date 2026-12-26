package com.tingfeng.util.java.base.net.soap.bench;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.Locale;

/**
 * 轻量基准测量工具（JDK 8+，零第三方依赖，不纳入 surefire 单测）。
 *
 * <p>供 {@code net.soap.bench} 下各 P-01..P-10 基准入口复用：
 * <ul>
 *   <li>P-01 信封序列化：StAX / StringBuilder / DOM 对比</li>
 *   <li>P-02 响应解析：StAX cursor / DOM / JAXB 对比</li>
 *   <li>P-03 JAXBContext 缓存：newInstance vs 缓存</li>
 *   <li>P-04 端到端回环吞吐/延迟：共享 vs 新建 HttpClient，raw vs proxy</li>
 *   <li>P-05 附件吞吐/内存：base64 内联 vs MTOM 缓冲/流式</li>
 *   <li>P-06 大响应流式 vs 物化</li>
 *   <li>P-07 WSDL 解析与缓存（冷/热/single-flight）</li>
 *   <li>P-08 并发扩展性（1→32 线程）</li>
 *   <li>P-09 安全配置与校验开销</li>
 *   <li>P-10 资源/泄漏压测（临时文件/FD）</li>
 * </ul>
 *
 * <p>典型用法：
 * <pre>
 * BenchmarkSupport.Stats s = BenchmarkSupport.measure("StAX-1KB", 5000, 20000, () -&gt; {
 *     // 每次迭代包含功能断言，防止“跑得快但错”
 * });
 * System.out.println(s.toCsv());
 * </pre>
 *
 * @author huitoukest
 */
public final class BenchmarkSupport {

    /** 单次基准迭代；异常直接向上抛出，不吞掉功能断言失败。 */
    public interface Task {
        void run() throws Exception;
    }

    /** 一轮测量的统计结果，延迟单位均为纳秒。 */
    public static final class Stats {
        private final String label;
        private final int warmupIterations;
        private final int iterations;
        private final long elapsedNanos;
        private final long minNanos;
        private final long medianNanos;
        private final long p95Nanos;
        private final long p99Nanos;
        private final double opsPerSecond;
        private final long allocatedBytes;

        private Stats(String label, int warmupIterations, int iterations, long elapsedNanos,
                      long minNanos, long medianNanos, long p95Nanos, long p99Nanos,
                      long allocatedBytes) {
            this.label = label;
            this.warmupIterations = warmupIterations;
            this.iterations = iterations;
            this.elapsedNanos = elapsedNanos;
            this.minNanos = minNanos;
            this.medianNanos = medianNanos;
            this.p95Nanos = p95Nanos;
            this.p99Nanos = p99Nanos;
            this.allocatedBytes = allocatedBytes;
            this.opsPerSecond = elapsedNanos > 0 ? iterations * 1_000_000_000.0d / elapsedNanos : 0.0d;
        }

        public String getLabel() {
            return label;
        }

        public int getWarmupIterations() {
            return warmupIterations;
        }

        public int getIterations() {
            return iterations;
        }

        public long getElapsedNanos() {
            return elapsedNanos;
        }

        public long getMinNanos() {
            return minNanos;
        }

        public long getMedianNanos() {
            return medianNanos;
        }

        public long getP95Nanos() {
            return p95Nanos;
        }

        public long getP99Nanos() {
            return p99Nanos;
        }

        public double getOpsPerSecond() {
            return opsPerSecond;
        }

        /** -1 表示当前 JVM 不支持 ThreadMXBean 分配字节计数。 */
        public long getAllocatedBytes() {
            return allocatedBytes;
        }

        public String toCsv() {
            return String.format(Locale.ROOT,
                    "%s,warmup=%d,iters=%d,elapsedMs=%.2f,ops=%.1f,minUs=%.2f,medianUs=%.2f,p95Us=%.2f,p99Us=%.2f,allocB=%d",
                    label, warmupIterations, iterations, elapsedNanos / 1_000_000.0d, opsPerSecond,
                    minNanos / 1_000.0d, medianNanos / 1_000.0d,
                    p95Nanos / 1_000.0d, p99Nanos / 1_000.0d, allocatedBytes);
        }

        @Override
        public String toString() {
            return toCsv();
        }
    }

    private BenchmarkSupport() {
    }

    public static Stats measure(int warmupIterations, int measuredIterations, Task task) throws Exception {
        return measure("", warmupIterations, measuredIterations, task);
    }

    public static Stats measure(String label, int warmupIterations, int measuredIterations, Task task)
            throws Exception {
        if (warmupIterations < 0 || measuredIterations <= 0) {
            throw new IllegalArgumentException("warmupIterations >= 0 and measuredIterations > 0 required");
        }
        if (task == null) {
            throw new IllegalArgumentException("task must not be null");
        }
        for (int i = 0; i < warmupIterations; i++) {
            task.run();
        }
        long[] latencies = new long[measuredIterations];
        long allocBefore = currentThreadAllocatedBytes();
        long start = System.nanoTime();
        for (int i = 0; i < measuredIterations; i++) {
            long t0 = System.nanoTime();
            task.run();
            latencies[i] = System.nanoTime() - t0;
        }
        long elapsed = System.nanoTime() - start;
        long allocAfter = currentThreadAllocatedBytes();
        long allocated = allocBefore >= 0 && allocAfter >= allocBefore ? allocAfter - allocBefore : -1L;

        long[] sorted = latencies.clone();
        Arrays.sort(sorted);
        return new Stats(label, warmupIterations, measuredIterations, elapsed,
                sorted[0], percentile(sorted, 0.50d), percentile(sorted, 0.95d), percentile(sorted, 0.99d),
                allocated);
    }

    /** nearest-rank 分位数，n >= 1。 */
    private static long percentile(long[] sorted, double ratio) {
        int index = (int) Math.ceil(ratio * sorted.length) - 1;
        if (index < 0) {
            index = 0;
        }
        if (index >= sorted.length) {
            index = sorted.length - 1;
        }
        return sorted[index];
    }

    /**
     * 返回当前线程已分配字节数；JVM 不支持或接口不可用时返回 -1。
     */
    public static long currentThreadAllocatedBytes() {
        try {
            ThreadMXBean bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean) {
                return ((com.sun.management.ThreadMXBean) bean)
                        .getThreadAllocatedBytes(Thread.currentThread().getId());
            }
        } catch (LinkageError ignored) {
            // 非 HotSpot 或 com.sun.management 不可用时降级为 -1
        } catch (UnsupportedOperationException ignored) {
            // 同上
        }
        return -1L;
    }
}
