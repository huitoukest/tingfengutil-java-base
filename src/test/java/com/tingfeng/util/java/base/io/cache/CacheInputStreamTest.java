package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.CacheStreamException;
import com.tingfeng.util.java.base.io.cache.exception.RangeOutOfBoundsException;
import com.tingfeng.util.java.base.io.cache.exception.UpstreamStreamException;
import com.tingfeng.util.java.base.io.cache.store.CacheStoreConfig;
import com.tingfeng.util.java.base.io.cache.store.CleanResult;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * FileBlockCacheInputStream 缓存流行为单元测试。
 *
 * @author huitoukest
 */
public class CacheInputStreamTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static byte[] data(int size) {
        byte[] result = new byte[size];
        for (int i = 0; i < size; i++) {
            result[i] = (byte) ((i * 73L + 19L) & 0xFF);
        }
        return result;
    }

    private static byte[] slice(byte[] data, int start, int end) {
        return Arrays.copyOfRange(data, start, end);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[64];
            int n;
            while ((n = stream.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private List<Path> cacheFiles(String cacheKey, String suffix) throws IOException {
        return listFiles(folder.getRoot().toPath().resolve(cacheKey), suffix);
    }

    private static List<Path> listFiles(Path dir, String suffix) throws IOException {
        List<Path> result = new ArrayList<Path>();
        if (!Files.isDirectory(dir)) {
            return result;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + suffix)) {
            for (Path path : stream) {
                result.add(path);
            }
        }
        return result;
    }

    private CacheStreamConfig config(int blockSize) {
        return config("file1", blockSize, 1024L, 2);
    }

    private CacheStreamConfig config(String cacheKey, int blockSize, long maxRunBytes,
            int maxOpenAttempts) {
        return CacheStreamConfig.builder()
                .cacheDir(folder.getRoot().toPath())
                .cacheKey(cacheKey)
                .blockSize(blockSize)
                .networkBufferSize(32)
                .maxRunBytes(maxRunBytes)
                .maxOpenAttempts(maxOpenAttempts)
                .retryDelayMillis(0L)
                .maxResumesPerRun(32)
                .maxZeroProgressRetries(2)
                .storeConfig(CacheStoreConfig.builder().maxSizeBytes(0L).build())
                .build();
    }

    /**
     * 可配置故障注入的内存 RangeDataSource 测试替身。
     */
    static class MemoryRangeDataSource implements RangeDataSource {

        private final byte[] data;
        private final boolean totalKnown;
        final List<long[]> openRequests = Collections.synchronizedList(new ArrayList<long[]>());
        final List<MemoryStream> activeStreams =
                Collections.synchronizedList(new ArrayList<MemoryStream>());
        private int failFirstOpens;
        private int maxBytesPerStream = -1;
        volatile boolean stallOnRead;
        volatile boolean cancelled;
        volatile boolean closed;

        MemoryRangeDataSource(byte[] data, boolean totalKnown) {
            this.data = data;
            this.totalKnown = totalKnown;
        }

        void setFailFirstOpens(int count) {
            this.failFirstOpens = count;
        }

        void setMaxBytesPerStream(int limit) {
            this.maxBytesPerStream = limit;
        }

        @Override
        public long getTotalLength() {
            return totalKnown ? data.length : -1L;
        }

        @Override
        public boolean ensureTotalLength() {
            return totalKnown && data.length > 0;
        }

        @Override
        public InputStream open(long start, Long endExclusive) throws IOException {
            openRequests.add(new long[]{start, endExclusive == null ? -1L : endExclusive});
            if (cancelled || closed) {
                throw new IOException("数据源已取消或关闭");
            }
            synchronized (this) {
                if (failFirstOpens > 0) {
                    failFirstOpens--;
                    throw new IOException("模拟上游打开失败");
                }
            }
            if (start < 0) {
                throw new IllegalArgumentException("start 不能为负数: " + start);
            }
            if (start >= data.length) {
                if (endExclusive == null) {
                    return new MemoryStream(data.length, 0);
                }
                throw new RangeOutOfBoundsException("起点越界: " + start);
            }
            long effectiveEnd = endExclusive == null
                    ? data.length : Math.min(endExclusive, data.length);
            int limit = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, effectiveEnd - start));
            if (maxBytesPerStream >= 0) {
                limit = Math.min(limit, maxBytesPerStream);
            }
            MemoryStream stream = new MemoryStream((int) start, limit);
            activeStreams.add(stream);
            return stream;
        }

        @Override
        public void cancel() {
            cancelled = true;
            List<MemoryStream> snapshot = new ArrayList<MemoryStream>(activeStreams);
            for (MemoryStream stream : snapshot) {
                stream.close();
            }
        }

        @Override
        public void abortCurrentRequest() {
            List<MemoryStream> snapshot = new ArrayList<MemoryStream>(activeStreams);
            if (!snapshot.isEmpty()) {
                snapshot.get(snapshot.size() - 1).close();
            }
        }

        @Override
        public void close() {
            closed = true;
            cancel();
        }

        /**
         * 单次打开产生的区间读取流，支持截断与阻塞故障注入。
         */
        final class MemoryStream extends InputStream {

            private final int start;
            private final int limit;
            private final Object lock = new Object();
            private int pos;
            private volatile boolean aborted;

            private MemoryStream(int start, int limit) {
                this.start = start;
                this.limit = limit;
            }

            @Override
            public int read() throws IOException {
                byte[] b = new byte[1];
                int n = read(b, 0, 1);
                return n < 0 ? -1 : (b[0] & 0xFF);
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                Objects.requireNonNull(b, "b");
                if (off < 0 || len < 0 || len > b.length - off) {
                    throw new IndexOutOfBoundsException();
                }
                if (len == 0) {
                    return 0;
                }
                if (stallOnRead) {
                    synchronized (lock) {
                        while (!aborted && !cancelled && !closed) {
                            try {
                                lock.wait(30L);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IOException("阻塞读被中断", e);
                            }
                        }
                    }
                }
                if (aborted || cancelled || closed) {
                    throw new IOException("上游流已取消");
                }
                if (pos >= limit) {
                    return -1;
                }
                int n = Math.min(len, limit - pos);
                System.arraycopy(data, start + pos, b, off, n);
                pos += n;
                return n;
            }

            @Override
            public void close() {
                if (aborted) {
                    return;
                }
                aborted = true;
                synchronized (lock) {
                    lock.notifyAll();
                }
                activeStreams.remove(this);
            }
        }
    }

    /**
     * 顺序读取全量数据并生成缓存块，跨实例二次读取零上游请求。
     */
    @Test
    public void testSequentialReadAndCrossInstanceCacheHit() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertEquals(-1L, stream.getTotalLength());
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertEquals(200L, stream.getTotalLength());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[37];
            int n;
            while ((n = stream.read(buf, 0, buf.length)) >= 0) {
                out.write(buf, 0, n);
            }
            Assert.assertArrayEquals(data, out.toByteArray());
            Assert.assertEquals(-1, stream.read());
            for (int i = 0; i < 4; i++) {
                Assert.assertTrue("缓存块应存在: " + i,
                        Files.exists(folder.getRoot().toPath().resolve("file1/" + i + ".cache")));
            }
        } finally {
            stream.close();
        }

        MemoryRangeDataSource secondSource = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream second = new FileBlockCacheInputStream(secondSource, config(64));
        try {
            Assert.assertTrue(second.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(second.open(0, 200L)));
            Assert.assertEquals(0, secondSource.openRequests.size());
        } finally {
            second.close();
        }
    }

    /**
     * 校验标准 InputStream 契约：参数检查、skip、seek、mark/reset 及关闭后行为。
     */
    @Test
    public void testInputStreamSemantics() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            byte[] buf = new byte[32];
            try {
                stream.read(null, 0, 1);
                Assert.fail("null 数组应抛 NPE");
            } catch (NullPointerException expected) {
                // 预期异常
            }
            try {
                stream.read(buf, -1, 1);
                Assert.fail("负 off 应抛 IOOBE");
            } catch (IndexOutOfBoundsException expected) {
                // 预期异常
            }
            try {
                stream.read(buf, 0, 33);
                Assert.fail("len 越界应抛 IOOBE");
            } catch (IndexOutOfBoundsException expected) {
                // 预期异常
            }
            Assert.assertEquals(0, stream.read(buf, 0, 0));
            Assert.assertEquals(data[0] & 0xFF, stream.read());
            Assert.assertEquals(0L, stream.skip(0L));
            Assert.assertEquals(0L, stream.skip(-1L));
            Assert.assertEquals(99L, stream.skip(99L));
            Assert.assertArrayEquals(slice(data, 100, 110), readAll(stream.open(100, 110L)));
            stream.seek(20L);
            Assert.assertEquals(20L, stream.getPosition());
            Assert.assertEquals(5, stream.read(buf, 0, 5));
            Assert.assertArrayEquals(slice(data, 20, 25), Arrays.copyOf(buf, 5));
            try {
                stream.seek(-1L);
                Assert.fail("负 seek 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
            try {
                stream.seek(201L);
                Assert.fail("越界 seek 应抛 RangeOutOfBoundsException");
            } catch (RangeOutOfBoundsException expected) {
                // 预期异常
            }
            Assert.assertTrue(stream.markSupported());
            stream.seek(0L);
            stream.mark(20);
            Assert.assertEquals(7, stream.read(buf, 0, 7));
            stream.reset();
            Assert.assertEquals(0L, stream.getPosition());
            Assert.assertEquals(7, stream.read(buf, 0, 7));
            Assert.assertArrayEquals(slice(data, 0, 7), Arrays.copyOf(buf, 7));
        } finally {
            stream.close();
        }

        try {
            stream.read();
            Assert.fail("关闭后 read 应抛 CacheStreamException");
        } catch (CacheStreamException expected) {
            // 预期异常
        }
        try {
            stream.seek(0L);
            Assert.fail("关闭后 seek 应抛 CacheStreamException");
        } catch (CacheStreamException expected) {
            // 预期异常
        }
        try {
            stream.available();
            Assert.fail("关闭后 available 应抛 CacheStreamException");
        } catch (CacheStreamException expected) {
            // 预期异常
        }
        try {
            stream.open(0, 10L);
            Assert.fail("关闭后 open 应抛 CacheStreamException");
        } catch (CacheStreamException expected) {
            // 预期异常
        }
        try {
            stream.reset();
            Assert.fail("关闭后 reset 应抛 CacheStreamException");
        } catch (CacheStreamException expected) {
            // 预期异常
        }
        stream.close();
    }

    /**
     * 校验 available 在未缓存及已缓存块内的取值。
     */
    @Test
    public void testAvailable() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertEquals(0, stream.available());
            byte[] buf = new byte[256];
            Assert.assertEquals(70, stream.read(buf, 0, 70));
            stream.seek(30L);
            int available = stream.available();
            Assert.assertTrue("已缓存块内 available 应大于 0", available > 0);
            Assert.assertTrue("available 不应超过块剩余字节", available <= 64 - 30);
        } finally {
            stream.close();
        }
    }

    /**
     * 校验 open 区间精确语义及越界异常。
     */
    @Test
    public void testOpenRanges() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(slice(data, 10, 50), readAll(stream.open(10, 50L)));
            Assert.assertArrayEquals(slice(data, 10, 200), readAll(stream.open(10, null)));
            Assert.assertArrayEquals(slice(data, 10, 200), readAll(stream.open(10, 500L)));
            Assert.assertEquals(-1, stream.open(10, 10L).read());
            try {
                stream.open(200, null);
                Assert.fail("open(total, null) 应抛 RangeOutOfBoundsException");
            } catch (RangeOutOfBoundsException expected) {
                // 预期异常
            }
            try {
                stream.open(100, 50L);
                Assert.fail("end < start 应抛 RangeOutOfBoundsException");
            } catch (RangeOutOfBoundsException expected) {
                // 预期异常
            }
            try {
                stream.open(-1, 10L);
                Assert.fail("负 start 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
        } finally {
            stream.close();
        }
    }

    /**
     * 校验跨块区间按块起点对齐拉取，以及小块区间不放大请求。
     */
    @Test
    public void testSeekAlignmentAndNoAmplification() throws IOException {
        int blockSize = 1024;
        byte[] data = data(3 * blockSize);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(blockSize));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            int start = blockSize + 256;
            int end = 2 * blockSize + 256;
            Assert.assertArrayEquals(slice(data, start, end), readAll(stream.open(start,
                    (long) end)));
            Assert.assertFalse("上游请求应从块1起点开始", source.openRequests.isEmpty());
            Assert.assertEquals(blockSize, source.openRequests.get(0)[0]);
            Assert.assertTrue(Files.exists(folder.getRoot().toPath()
                    .resolve("file1/1.cache")));
            Assert.assertFalse("未覆盖完整块2不应写缓存", Files.exists(folder.getRoot().toPath()
                    .resolve("file1/2.cache")));

            int requestsBefore = source.openRequests.size();
            Assert.assertArrayEquals(slice(data, blockSize + 100, blockSize + 200),
                    readAll(stream.open(blockSize + 100, (long) (blockSize + 200))));
            Assert.assertEquals("已缓存块内读取不应请求上游", requestsBefore,
                    source.openRequests.size());

            Assert.assertEquals(1, stream.cleanAll().getDeletedCount());
            requestsBefore = source.openRequests.size();
            int smallStart = 2 * blockSize + 256;
            int smallEnd = 2 * blockSize + 320;
            Assert.assertArrayEquals(slice(data, smallStart, smallEnd),
                    readAll(stream.open(smallStart, (long) smallEnd)));
            Assert.assertEquals("小块不应回拉到块起点", smallStart,
                    source.openRequests.get(requestsBefore)[0]);
            Assert.assertFalse("小块不完整不应缓存块2", Files.exists(folder.getRoot().toPath()
                    .resolve("file1/2.cache")));
        } finally {
            stream.close();
        }
    }

    /**
     * 校验缓存块损坏或删除后自动降级上游并重建缓存。
     */
    @Test
    public void testCorruptedCacheFallback() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(stream.open(0, 200L)));
            Path block0 = folder.getRoot().toPath().resolve("file1/0.cache");
            Path block1 = folder.getRoot().toPath().resolve("file1/1.cache");
            Files.write(block0, "损坏的缓存数据".getBytes("UTF-8"));
            Files.delete(block1);

            stream.seek(0L);
            byte[] buf = new byte[128];
            Assert.assertEquals(128, stream.read(buf, 0, 128));
            Assert.assertArrayEquals(slice(data, 0, 128), Arrays.copyOf(buf, 128));
            Assert.assertEquals(32 + 64L, Files.size(block0));
            Assert.assertEquals(32 + 64L, Files.size(block1));
            Assert.assertTrue(stream.getCache().isCached(0));
            Assert.assertTrue(stream.getCache().isCached(1));
        } finally {
            stream.close();
        }
    }

    /**
     * 校验旧格式无头缓存文件在初始化时被删除并重建。
     */
    @Test
    public void testLegacyCacheRemovedOnInitialize() throws IOException {
        byte[] data = data(200);
        Path cacheDir = folder.getRoot().toPath().resolve("file1");
        Files.createDirectories(cacheDir);
        Path legacy = cacheDir.resolve("0.cache");
        Files.write(legacy, "旧格式裸缓存内容".getBytes("UTF-8"));

        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertFalse("旧格式文件应在初始化时被删除", Files.exists(legacy));
            Assert.assertArrayEquals(data, readAll(stream.open(0, 200L)));
            Assert.assertEquals(32 + 64L, Files.size(legacy));
        } finally {
            stream.close();
        }
    }

    /**
     * 校验总长未知时透传上游且不生成缓存文件。
     */
    @Test
    public void testUnknownTotalLengthPassthrough() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, false);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertFalse(stream.ensureTotalLength());
            Assert.assertEquals(-1L, stream.getTotalLength());
            Assert.assertArrayEquals(slice(data, 100, 200), readAll(stream.open(100, 200L)));
            Assert.assertArrayEquals(data, readAll(stream.open(0, null)));
            Assert.assertTrue("总长未知不应写缓存文件",
                    cacheFiles("file1", ".cache").isEmpty());
        } finally {
            stream.close();
        }
    }

    /**
     * 校验上游流提前 EOF 时断点续传并输出完整数据。
     */
    @Test
    public void testTruncatedUpstreamResume() throws IOException {
        byte[] data = data(512);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        source.setMaxBytesPerStream(150);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[32];
            int n;
            while ((n = stream.read(buf, 0, buf.length)) >= 0) {
                out.write(buf, 0, n);
            }
            Assert.assertArrayEquals(data, out.toByteArray());
            Assert.assertTrue("应发生多次续传打开", source.openRequests.size() > 1);
            Assert.assertEquals(8, cacheFiles("file1", ".cache").size());
        } finally {
            stream.close();
        }
    }

    /**
     * 校验每次打开均零字节 EOF 时快速熔断而不挂起。
     */
    @Test(timeout = 10000)
    public void testNoProgressCircuitBreaker() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        source.setMaxBytesPerStream(0);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            readAll(stream.open(0, 200L));
            Assert.fail("连续无进展应抛 UpstreamStreamException");
        } catch (UpstreamStreamException expected) {
            // 预期异常
        } finally {
            stream.close();
        }
    }

    /**
     * 校验打开上游失败重试与次数上限。
     */
    @Test
    public void testOpenRetry() throws IOException {
        byte[] data = data(128);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        source.setFailFirstOpens(1);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(stream.open(0, 128L)));
            Assert.assertTrue("失败打开也应计入请求次数", source.openRequests.size() >= 2);
        } finally {
            stream.close();
        }

        MemoryRangeDataSource failSource = new MemoryRangeDataSource(data, true);
        failSource.setFailFirstOpens(1);
        FileBlockCacheInputStream failStream = new FileBlockCacheInputStream(failSource,
                config("retry-once", 64, 1024L, 1));
        try {
            Assert.assertTrue(failStream.ensureTotalLength());
            readAll(failStream.open(0, 128L));
            Assert.fail("maxOpenAttempts=1 时失败应抛 UpstreamStreamException");
        } catch (UpstreamStreamException expected) {
            // 预期异常
        } finally {
            failStream.close();
        }
    }

    /**
     * 校验 cancel 与 close 的幂等及取消后操作抛异常。
     */
    @Test
    public void testCancelAndClose() throws IOException {
        byte[] data = data(128);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        InputStream range = stream.open(0, 64L);
        Assert.assertEquals(10, range.read(new byte[10]));
        stream.cancel();
        stream.cancel();
        try {
            range.read(new byte[10]);
            Assert.fail("cancel 后已打开流读取应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
        try {
            stream.open(0, 10L);
            Assert.fail("cancel 后 open 应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
        try {
            source.open(0, 10L);
            Assert.fail("数据源已取消，open 应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
        stream.close();

        MemoryRangeDataSource source2 = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream2 = new FileBlockCacheInputStream(source2,
                config("closed", 64, 1024L, 2));
        InputStream range2 = stream2.open(0, 64L);
        Assert.assertEquals(10, range2.read(new byte[10]));
        stream2.close();
        stream2.close();
        try {
            range2.read(new byte[10]);
            Assert.fail("close 后读取应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
        try {
            stream2.open(0, 10L);
            Assert.fail("close 后 open 应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
    }

    /**
     * 校验 close 能唤醒阻塞在读取上的线程并使其异常退出。
     */
    @Test
    public void testStallCloseWakesThread() throws Exception {
        byte[] data = data(128);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        source.stallOnRead = true;
        final FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source,
                config("stall", 64, 1024L, 2));
        final boolean[] failedWithIo = new boolean[1];
        Thread reader = new Thread(() -> {
            try (InputStream range = stream.open(0, 64L)) {
                range.read(new byte[16]);
            } catch (IOException e) {
                failedWithIo[0] = true;
            }
        });
        reader.setDaemon(true);
        reader.start();
        waitForOpenRequests(source, 1);
        stream.close();
        reader.join(3000L);
        Assert.assertFalse("close 应在 3 秒内唤醒阻塞读线程", reader.isAlive());
        Assert.assertTrue("阻塞读应异常退出而非静默 EOF", failedWithIo[0]);
    }

    /**
     * 校验单流抢占可唤醒旧读线程，且 beginRequest 后可读取新区间。
     */
    @Test
    public void testPreemptionAndNewRequest() throws Exception {
        byte[] data = data(128);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        source.stallOnRead = true;
        final FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source,
                config("preempt", 64, 1024L, 2));
        final boolean[] failedWithIo = new boolean[1];
        Thread reader = new Thread(() -> {
            try (InputStream range = stream.open(0, 64L, false)) {
                range.read(new byte[16]);
            } catch (IOException e) {
                failedWithIo[0] = true;
            }
        });
        reader.setDaemon(true);
        reader.start();
        waitForOpenRequests(source, 1);
        stream.abortCurrentRequest();
        reader.join(3000L);
        Assert.assertFalse("抢占应在 3 秒内唤醒旧读线程", reader.isAlive());
        Assert.assertTrue("旧读应异常退出", failedWithIo[0]);

        source.stallOnRead = false;
        stream.beginRequest();
        Assert.assertArrayEquals(slice(data, 64, 128),
                readAll(stream.open(64, 128L, false)));
        stream.close();
    }

    private static void waitForOpenRequests(MemoryRangeDataSource source, int expected)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000L;
        while (source.openRequests.size() < expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        Assert.assertTrue("等待上游打开请求超时", source.openRequests.size() >= expected);
    }

    /**
     * 校验 useCache=false 直通读取不写缓存，且后续 useCache=true 正常命中。
     */
    @Test
    public void testUseCacheFalse() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(slice(data, 0, 64),
                    readAll(stream.open(0, 64L, false)));
            byte[] buf = new byte[64];
            stream.seek(0L);
            Assert.assertEquals(64, stream.read(buf, 0, 64, false));
            Assert.assertArrayEquals(slice(data, 0, 64), buf);
            Assert.assertTrue("直通模式下不得写缓存", cacheFiles("file1", ".cache").isEmpty());

            stream.seek(0L);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int n;
            while ((n = stream.read(buf, 0, buf.length, true)) > 0) {
                out.write(buf, 0, n);
            }
            Assert.assertArrayEquals(data, out.toByteArray());
            Assert.assertEquals(4, cacheFiles("file1", ".cache").size());

            int requestsBefore = source.openRequests.size();
            Assert.assertArrayEquals(slice(data, 0, 64),
                    readAll(stream.open(0, 64L, false)));
            Assert.assertTrue("已有缓存时 useCache=false 仍应请求上游",
                    source.openRequests.size() > requestsBefore);
            Assert.assertEquals(4, cacheFiles("file1", ".cache").size());

            requestsBefore = source.openRequests.size();
            Assert.assertArrayEquals(slice(data, 0, 64),
                    readAll(stream.open(0, 64L, true)));
            Assert.assertEquals("useCache=true 应命中缓存", requestsBefore,
                    source.openRequests.size());
        } finally {
            stream.close();
        }
    }

    /**
     * 校验跨块 cleanRange 与 cleanAll 的清理结果和后续回源。
     */
    @Test
    public void testCleanRangeAndCleanAll() throws IOException {
        int blockSize = 128;
        byte[] data = data(3 * blockSize + 50);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(blockSize));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(stream.open(0, null)));
            Assert.assertEquals(4, cacheFiles("file1", ".cache").size());

            CleanResult rangeResult = stream.cleanRange(0L, blockSize + 100L);
            Assert.assertEquals(2, rangeResult.getDeletedCount());
            Assert.assertEquals(2L * (32 + blockSize), rangeResult.getFreedBytes());
            Assert.assertFalse(stream.getCache().isCached(0));
            Assert.assertFalse(stream.getCache().isCached(1));
            Assert.assertTrue(stream.getCache().isCached(2));
            Assert.assertTrue(stream.getCache().isCached(3));
            Assert.assertEquals(2, cacheFiles("file1", ".cache").size());

            CleanResult allResult = stream.cleanAll();
            Assert.assertEquals(2, allResult.getDeletedCount());
            Assert.assertTrue(allResult.getFreedBytes() > 0L);
            Assert.assertTrue(cacheFiles("file1", ".cache").isEmpty());

            int requestsBefore = source.openRequests.size();
            Assert.assertArrayEquals(slice(data, 0, blockSize),
                    readAll(stream.open(0, (long) blockSize)));
            Assert.assertTrue("清理后读取应回源", source.openRequests.size() > requestsBefore);
        } finally {
            stream.close();
        }
    }

    /**
     * 固定种子随机 seek/open 压力测试，校验数据一致且无 tmp 残留。
     */
    @Test
    public void testRandomSeekStress() throws IOException {
        byte[] data = data(1500);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Random random = new Random(42L);
            for (int i = 0; i < 40; i++) {
                int start = random.nextInt(data.length);
                int end = start + random.nextInt(data.length - start + 1);
                Assert.assertArrayEquals(slice(data, start, end),
                        readAll(stream.open(start, (long) end)));
                if (i % 4 == 0) {
                    int seekPos = random.nextInt(data.length + 1);
                    stream.seek(seekPos);
                    byte[] buf = new byte[17];
                    int n = stream.read(buf, 0, buf.length);
                    int expectLen = (int) Math.min(buf.length, data.length - seekPos);
                    if (expectLen == 0) {
                        Assert.assertEquals(-1, n);
                    } else {
                        Assert.assertEquals(expectLen, n);
                        Assert.assertArrayEquals(slice(data, seekPos, seekPos + expectLen),
                                Arrays.copyOf(buf, expectLen));
                    }
                }
            }
            Assert.assertTrue("不应残留 tmp 文件", cacheFiles("file1", ".tmp").isEmpty());
        } finally {
            stream.close();
        }
    }

    /**
     * 校验跨会话新实例命中已有缓存且无上游 open 请求。
     */
    @Test
    public void testNewSessionCacheHit() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource firstSource = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream first = new FileBlockCacheInputStream(firstSource, config(64));
        try {
            Assert.assertArrayEquals(data, readAll(first.open(0, 200L)));
        } finally {
            first.close();
        }

        MemoryRangeDataSource secondSource = new MemoryRangeDataSource(data, true);
        FileBlockCacheInputStream second = new FileBlockCacheInputStream(secondSource, config(64));
        try {
            Assert.assertTrue(second.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(second.open(0, 200L)));
            Assert.assertEquals("跨会话命中不应请求上游", 0, secondSource.openRequests.size());
            second.seek(10L);
            byte[] buf = new byte[30];
            Assert.assertEquals(30, second.read(buf, 0, buf.length));
            Assert.assertArrayEquals(slice(data, 10, 40), buf);
            Assert.assertEquals(0, secondSource.openRequests.size());
        } finally {
            second.close();
        }
    }

    /**
     * 校验总长未知时顺序读 EOF 后重复 read 不再触发上游打开请求。
     */
    @Test
    public void testUnknownTotalSequentialEofNotReopening() throws IOException {
        byte[] data = data(150);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, false);
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, config(64));
        try {
            Assert.assertFalse(stream.ensureTotalLength());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[32];
            int n;
            while ((n = stream.read(buf, 0, buf.length)) > 0) {
                out.write(buf, 0, n);
            }
            Assert.assertArrayEquals(data, out.toByteArray());
            int requestsAfterEof = source.openRequests.size();
            Assert.assertEquals(-1, stream.read());
            Assert.assertEquals(-1, stream.read());
            Assert.assertEquals("EOF 后重复 read 不应再打开上游",
                    requestsAfterEof, source.openRequests.size());
            stream.seek(10L);
            Assert.assertEquals(data[10] & 0xFF, stream.read());
        } finally {
            stream.close();
        }
    }

    /**
     * 校验 cacheEnabled=false 时顺序读取直通上游且不写缓存。
     */
    @Test
    public void testCacheDisabledInConfigBypassesCache() throws IOException {
        byte[] data = data(200);
        MemoryRangeDataSource source = new MemoryRangeDataSource(data, true);
        CacheStreamConfig disabled = CacheStreamConfig.builder()
                .cacheDir(folder.getRoot().toPath())
                .cacheKey("disabled")
                .blockSize(64)
                .networkBufferSize(32)
                .retryDelayMillis(0L)
                .cacheEnabled(false)
                .storeConfig(CacheStoreConfig.builder().maxSizeBytes(0L).build())
                .build();
        FileBlockCacheInputStream stream = new FileBlockCacheInputStream(source, disabled);
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            Assert.assertArrayEquals(data, readAll(stream));
            Assert.assertTrue("cacheEnabled=false 不应写缓存",
                    cacheFiles("disabled", ".cache").isEmpty());
            Assert.assertTrue("cacheEnabled=false 应请求上游", source.openRequests.size() > 0);
        } finally {
            stream.close();
        }
    }
}
