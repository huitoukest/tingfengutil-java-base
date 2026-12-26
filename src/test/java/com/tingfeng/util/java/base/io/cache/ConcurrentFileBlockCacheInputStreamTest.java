package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.RangeOutOfBoundsException;
import com.tingfeng.util.java.base.io.cache.store.CacheStoreConfig;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * ConcurrentFileBlockCacheInputStream 并发读取与生命周期测试。
 *
 * @author huitoukest
 */
public class ConcurrentFileBlockCacheInputStreamTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static byte[] data(int size) {
        byte[] result = new byte[size];
        for (int i = 0; i < size; i++) {
            result[i] = (byte) ((i * 41L + 11L) & 0xFF);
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

    private static List<Path> cacheFiles(Path root, String suffix) throws IOException {
        Path dir = root.resolve("concurrent");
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

    private CacheStreamConfig config() {
        return CacheStreamConfig.builder()
                .cacheDir(folder.getRoot().toPath())
                .cacheKey("concurrent")
                .blockSize(64)
                .networkBufferSize(32)
                .maxRunBytes(1024L)
                .maxOpenAttempts(2)
                .retryDelayMillis(0L)
                .maxResumesPerRun(32)
                .maxZeroProgressRetries(2)
                .storeConfig(CacheStoreConfig.builder().maxSizeBytes(0L).build())
                .build();
    }

    /**
     * 线程安全的内存 RangeDataSource 测试替身。
     */
    static final class ConcurrentMemoryRangeDataSource implements RangeDataSource {

        private final byte[] data;
        final List<long[]> openRequests = Collections.synchronizedList(new ArrayList<long[]>());
        private final List<RangeInputStream> activeStreams =
                Collections.synchronizedList(new ArrayList<RangeInputStream>());
        volatile boolean stallOnRead;
        volatile boolean cancelled;
        volatile boolean closed;

        ConcurrentMemoryRangeDataSource(byte[] data) {
            this.data = data;
        }

        @Override
        public long getTotalLength() {
            return data.length;
        }

        @Override
        public boolean ensureTotalLength() {
            return data.length > 0;
        }

        @Override
        public InputStream open(long start, Long endExclusive) throws IOException {
            openRequests.add(new long[]{start, endExclusive == null ? -1L : endExclusive});
            if (cancelled || closed) {
                throw new IOException("数据源已取消或关闭");
            }
            if (start < 0 || start >= data.length) {
                throw new RangeOutOfBoundsException("起点越界: " + start);
            }
            long effectiveEnd = endExclusive == null
                    ? data.length : Math.min(endExclusive, data.length);
            RangeInputStream stream = new RangeInputStream((int) start,
                    (int) Math.max(0L, effectiveEnd - start));
            activeStreams.add(stream);
            return stream;
        }

        @Override
        public void cancel() {
            cancelled = true;
            for (RangeInputStream stream : new ArrayList<RangeInputStream>(activeStreams)) {
                stream.close();
            }
        }

        @Override
        public void close() {
            closed = true;
            cancel();
        }

        /**
         * 每次打开独立的区间流，支持阻塞唤醒。
         */
        private final class RangeInputStream extends InputStream {

            private final int start;
            private final int length;
            private final Object lock = new Object();
            private int pos;
            private volatile boolean aborted;

            private RangeInputStream(int start, int length) {
                this.start = start;
                this.length = length;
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
                if (pos >= length) {
                    return -1;
                }
                int n = Math.min(len, length - pos);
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
     * 校验四个线程并发打开范围读取共享缓存，数据均正确且无 tmp 残留。
     */
    @Test
    public void testConcurrentRangeReads() throws Exception {
        byte[] data = data(1024);
        ConcurrentMemoryRangeDataSource source = new ConcurrentMemoryRangeDataSource(data);
        final ConcurrentFileBlockCacheInputStream stream =
                new ConcurrentFileBlockCacheInputStream(source, config());
        Assert.assertTrue(stream.ensureTotalLength());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        final CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<Future<?>>();
        try {
            for (int t = 0; t < 4; t++) {
                final int threadIndex = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    Random random = new Random(100L + threadIndex);
                    for (int i = 0; i < 20; i++) {
                        int begin = threadIndex == 0 && i == 0
                                ? 0 : random.nextInt(data.length);
                        int end = threadIndex == 0 && i == 0
                                ? 64 : begin + random.nextInt(data.length - begin + 1);
                        byte[] actual = readAll(stream.open(begin, (long) end));
                        Assert.assertArrayEquals("线程 " + threadIndex + " 区间 ["
                                + begin + ", " + end + ")", slice(data, begin, end), actual);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20L, TimeUnit.SECONDS);
            }
            int requestsBefore = source.openRequests.size();
            Assert.assertArrayEquals(slice(data, 0, 64), readAll(stream.open(0, 64L)));
            Assert.assertEquals("已缓存块应零上游请求", requestsBefore, source.openRequests.size());
        } finally {
            pool.shutdownNow();
            stream.close();
        }

        Assert.assertTrue("共享缓存应生成缓存块",
                cacheFiles(folder.getRoot().toPath(), ".cache").size() > 0);
        Assert.assertTrue("不应残留 tmp 文件",
                cacheFiles(folder.getRoot().toPath(), ".tmp").isEmpty());
    }

    /**
     * 校验顺序 read/seek 基本可用，且关闭一个 range 流不影响其他流。
     */
    @Test
    public void testSequentialReadSeekAndIndependentStreams() throws IOException {
        byte[] data = data(256);
        ConcurrentMemoryRangeDataSource source = new ConcurrentMemoryRangeDataSource(data);
        ConcurrentFileBlockCacheInputStream stream =
                new ConcurrentFileBlockCacheInputStream(source, config());
        try {
            Assert.assertTrue(stream.ensureTotalLength());
            byte[] buf = new byte[37];
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int n;
            while ((n = stream.read(buf, 0, buf.length)) >= 0) {
                out.write(buf, 0, n);
            }
            Assert.assertArrayEquals(data, out.toByteArray());
            stream.seek(30L);
            Assert.assertEquals(10, stream.read(buf, 0, 10));
            Assert.assertArrayEquals(slice(data, 30, 40), Arrays.copyOf(buf, 10));

            InputStream first = stream.open(0, 64L);
            InputStream second = stream.open(64, 128L);
            first.close();
            Assert.assertArrayEquals(slice(data, 64, 128), readAll(second));
            second.close();
        } finally {
            stream.close();
        }
    }

    /**
     * 校验 cancel 唤醒全部阻塞读线程并取消后续打开，close 幂等。
     */
    @Test
    public void testCancelAndCloseAll() throws Exception {
        byte[] data = data(256);
        ConcurrentMemoryRangeDataSource source = new ConcurrentMemoryRangeDataSource(data);
        source.stallOnRead = true;
        final ConcurrentFileBlockCacheInputStream stream =
                new ConcurrentFileBlockCacheInputStream(source, config());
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
        long deadline = System.currentTimeMillis() + 2000L;
        while (source.openRequests.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        Assert.assertFalse("等待上游打开超时", source.openRequests.isEmpty());

        stream.cancel();
        stream.cancel();
        reader.join(3000L);
        Assert.assertFalse("cancel 应在 3 秒内唤醒阻塞读", reader.isAlive());
        Assert.assertTrue("阻塞读应异常退出", failedWithIo[0]);
        try {
            stream.open(0, 10L);
            Assert.fail("cancel 后 open 应抛 IOException");
        } catch (IOException expected) {
            // 预期异常
        }
        stream.close();
        stream.close();
    }
}
