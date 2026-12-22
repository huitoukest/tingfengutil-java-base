package com.tingfeng.util.java.base.io.cache.store;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * FileBlockCache 文件分块缓存与 CacheCleaner 缓存清理单元测试。
 *
 * @author huitoukest
 */
public class FileBlockCacheTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static byte[] data(int size) {
        byte[] result = new byte[size];
        for (int i = 0; i < size; i++) {
            result[i] = (byte) ((i * 31L + 7L) & 0xFF);
        }
        return result;
    }

    private static byte[] slice(byte[] data, int start, int length) {
        return Arrays.copyOfRange(data, start, start + length);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream stream = in) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[256];
            int n;
            while ((n = stream.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static List<CacheEntry> entries(BlockCache cache) {
        List<CacheEntry> result = new ArrayList<CacheEntry>();
        cache.traverse(result::add);
        return result;
    }

    private static List<Path> files(Path dir, String suffix) throws IOException {
        List<Path> result = new ArrayList<Path>();
        try (java.nio.file.DirectoryStream<Path> stream =
                     Files.newDirectoryStream(dir, "*" + suffix)) {
            for (Path path : stream) {
                result.add(path);
            }
        }
        return result;
    }

    private static CacheStoreConfig config(long maxSizeBytes, EvictionPolicy policy) {
        return CacheStoreConfig.builder().maxSizeBytes(maxSizeBytes).evictionPolicy(policy).build();
    }

    private static void assertBlock(FileBlockCache cache, long blockIndex, byte[] data,
            long blockSize) throws IOException {
        int start = (int) (blockIndex * blockSize);
        int length = (int) Math.min(blockSize, data.length - start);
        InputStream in = cache.openBlock(blockIndex, 0);
        Assert.assertNotNull("块应已缓存: " + blockIndex, in);
        Assert.assertArrayEquals(slice(data, start, length), readAll(in));
    }

    private static void writeFullFileBlock(FileBlockCache cache, long blockIndex, byte[] data,
            long blockSize) {
        int start = (int) (blockIndex * blockSize);
        int length = (int) Math.min(blockSize, data.length - start);
        cache.writeBlock(blockIndex, slice(data, start, start + length), length);
    }

    /**
     * 校验写入读取往返、跨实例命中及 close 幂等。
     */
    @Test
    public void testWriteReadRoundTripAndCrossInstance() throws IOException {
        Path dir = folder.newFolder("roundtrip").toPath();
        long blockSize = 64L;
        byte[] data = data((int) (3 * blockSize + 20));
        long total = data.length;
        FileBlockCache cache = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            cache.initialize(total);
            for (int i = 0; i < 4; i++) {
                writeFullFileBlock(cache, i, data, blockSize);
            }
            Assert.assertEquals(4, cache.entryCount());
            Assert.assertEquals(3L * (FileBlockCache.HEADER_SIZE + blockSize)
                    + FileBlockCache.HEADER_SIZE + 20L, cache.size());
            for (int i = 0; i < 4; i++) {
                Assert.assertTrue(cache.isCached(i));
                assertBlock(cache, i, data, blockSize);
            }
            InputStream partial = cache.openBlock(1, (int) blockSize - 8);
            Assert.assertNotNull(partial);
            Assert.assertArrayEquals(slice(data, (int) blockSize * 2 - 8, 8), readAll(partial));
        } finally {
            cache.close();
            cache.close();
        }
        Assert.assertFalse(FileBlockCache.isActiveDir(dir));

        FileBlockCache reopened = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            reopened.initialize(total);
            Assert.assertEquals(4, reopened.entryCount());
            Assert.assertTrue(reopened.isCached(0));
            for (int i = 0; i < 4; i++) {
                assertBlock(reopened, i, data, blockSize);
            }
        } finally {
            reopened.close();
        }
    }

    /**
     * 校验头部魔数、文件截断、总长度变更与旧裸文件均被识别为无效块。
     */
    @Test
    public void testHeaderAndLengthValidation() throws IOException {
        long blockSize = 64L;
        int total = 128;
        byte[] data = data(total);

        Path magicDir = folder.newFolder("magic").toPath();
        FileBlockCache first = new FileBlockCache(magicDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        first.initialize(total);
        writeFullFileBlock(first, 0, data, blockSize);
        first.close();
        Path magicFile = magicDir.resolve("0.cache");
        byte[] corrupted = Files.readAllBytes(magicFile);
        corrupted[0] ^= 0x7F;
        Files.write(magicFile, corrupted);
        FileBlockCache afterMagic = new FileBlockCache(magicDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            afterMagic.initialize(total);
            Assert.assertFalse("魔数错误应被删除", afterMagic.isCached(0));
            Assert.assertFalse(Files.exists(magicFile));
        } finally {
            afterMagic.close();
        }

        Path truncateDir = folder.newFolder("truncate").toPath();
        FileBlockCache second = new FileBlockCache(truncateDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        second.initialize(total);
        writeFullFileBlock(second, 0, data, blockSize);
        second.close();
        Path truncated = truncateDir.resolve("0.cache");
        Files.write(truncated, Arrays.copyOf(Files.readAllBytes(truncated),
                (int) Files.size(truncated) - 5));
        FileBlockCache afterTruncate = new FileBlockCache(truncateDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            afterTruncate.initialize(total);
            Assert.assertFalse("截断文件应被删除", afterTruncate.isCached(0));
            Assert.assertFalse(Files.exists(truncated));
        } finally {
            afterTruncate.close();
        }

        Path totalDir = folder.newFolder("total").toPath();
        FileBlockCache third = new FileBlockCache(totalDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        third.initialize(total);
        writeFullFileBlock(third, 0, data, blockSize);
        third.close();
        FileBlockCache afterTotal = new FileBlockCache(totalDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            afterTotal.initialize(total + 10);
            Assert.assertFalse("总长度变更应删除旧块", afterTotal.isCached(0));
            Assert.assertFalse(Files.exists(totalDir.resolve("0.cache")));
        } finally {
            afterTotal.close();
        }

        Path legacyDir = folder.newFolder("legacy").toPath();
        Files.write(legacyDir.resolve("0.cache"),
                "旧格式无头裸文件内容".getBytes(StandardCharsets.UTF_8));
        FileBlockCache afterLegacy = new FileBlockCache(legacyDir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            afterLegacy.initialize(total);
            Assert.assertFalse("旧格式裸文件应被删除", afterLegacy.isCached(0));
            Assert.assertFalse(Files.exists(legacyDir.resolve("0.cache")));
        } finally {
            afterLegacy.close();
        }
    }

    /**
     * 校验未初始化或写入长度不符时拒绝写块。
     */
    @Test
    public void testRejectInvalidWrite() throws IOException {
        Path dir = folder.newFolder("invalid-write").toPath();
        long blockSize = 64L;
        byte[] data = data(128);
        FileBlockCache cache = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            writeFullFileBlock(cache, 0, data, blockSize);
            Assert.assertFalse("未初始化不得写块", cache.isCached(0));
            Assert.assertFalse(Files.exists(dir.resolve("0.cache")));

            cache.initialize(128);
            cache.writeBlock(0, data, 10);
            Assert.assertFalse("长度不等于期望值不得写块", cache.isCached(0));
            Assert.assertFalse(Files.exists(dir.resolve("0.cache")));
            cache.writeBlock(5, data, (int) blockSize);
            Assert.assertFalse("越界块索引不得写块", cache.isCached(5));
        } finally {
            cache.close();
        }
    }

    /**
     * 校验不同 blockSize 初始化会删除旧块。
     */
    @Test
    public void testConfigurableBlockSizeMismatch() throws IOException {
        Path dir = folder.newFolder("blocksize").toPath();
        byte[] data = data(1024 * 3);
        FileBlockCache first = new FileBlockCache(dir, 1024L, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            first.initialize(data.length);
            writeFullFileBlock(first, 0, data, 1024L);
            Assert.assertTrue(first.isCached(0));
        } finally {
            first.close();
        }
        FileBlockCache second = new FileBlockCache(dir, 2048L, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            second.initialize(data.length);
            Assert.assertFalse("blockSize 不匹配应删除旧块", second.isCached(0));
            Assert.assertFalse(Files.exists(dir.resolve("0.cache")));
        } finally {
            second.close();
        }
    }

    /**
     * 校验活跃目录引用计数。
     */
    @Test
    public void testActiveDirRefCount() throws IOException {
        Path dir = folder.newFolder("active").toPath();
        CacheStoreConfig storeConfig = config(0L, FifoEvictionPolicy.INSTANCE);
        Assert.assertFalse(FileBlockCache.isActiveDir(dir));
        FileBlockCache first = new FileBlockCache(dir, 64L, storeConfig);
        FileBlockCache second = new FileBlockCache(dir, 64L, storeConfig);
        try {
            Assert.assertTrue(FileBlockCache.isActiveDir(dir));
            Assert.assertTrue(FileBlockCache.isActiveDir(dir.toAbsolutePath().normalize().toString()));
            first.close();
            Assert.assertTrue(FileBlockCache.isActiveDir(dir));
        } finally {
            second.close();
        }
        Assert.assertFalse(FileBlockCache.isActiveDir(dir));
        Assert.assertFalse(FileBlockCache.isActiveDir((Path) null));
    }

    /**
     * 校验非块对齐范围失效语义。
     */
    @Test
    public void testInvalidateRangeNonAligned() throws IOException {
        Path dir = folder.newFolder("invalidate-range").toPath();
        long blockSize = 1024L;
        int total = (int) (3 * blockSize + 500);
        byte[] data = data(total);
        FileBlockCache cache = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            cache.initialize(total);
            for (int i = 0; i < 4; i++) {
                writeFullFileBlock(cache, i, data, blockSize);
            }
            Assert.assertEquals(4, cache.entryCount());

            CleanResult cross = cache.invalidateRange(0L, blockSize + 100L);
            Assert.assertEquals(2, cross.getDeletedCount());
            Assert.assertEquals(2L * (FileBlockCache.HEADER_SIZE + blockSize), cross.getFreedBytes());
            Assert.assertFalse(cache.isCached(0));
            Assert.assertFalse(cache.isCached(1));
            Assert.assertTrue(cache.isCached(2));
            Assert.assertTrue(cache.isCached(3));
            Assert.assertFalse(Files.exists(dir.resolve("0.cache")));
            Assert.assertFalse(Files.exists(dir.resolve("1.cache")));
            Assert.assertTrue(Files.exists(dir.resolve("2.cache")));

            CleanResult empty = cache.invalidateRange(1024L, 1024L);
            Assert.assertEquals(0, empty.getDeletedCount());
            Assert.assertTrue(cache.isCached(2));

            CleanResult single = cache.invalidateRange(2 * blockSize + 10L,
                    2 * blockSize + 50L);
            Assert.assertEquals(1, single.getDeletedCount());
            Assert.assertFalse(cache.isCached(2));
            Assert.assertTrue(cache.isCached(3));

            writeFullFileBlock(cache, 2, data, blockSize);
            CleanResult toEnd = cache.invalidateRange(blockSize, null);
            Assert.assertEquals(2, toEnd.getDeletedCount());
            Assert.assertFalse(cache.isCached(0));
            Assert.assertFalse(cache.isCached(1));
            Assert.assertFalse(cache.isCached(2));
            Assert.assertFalse(cache.isCached(3));

            try {
                cache.invalidateRange(-1L, 100L);
                Assert.fail("start < 0 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
            try {
                cache.invalidateRange(100L, 50L);
                Assert.fail("end < start 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
        } finally {
            cache.close();
        }
    }

    /**
     * 校验 LFU 实际访问次数、均值与计算值规则。
     */
    @Test
    public void testLfuActualAndComputedAccessCounts() throws IOException {
        Path dir = folder.newFolder("lfu-counts").toPath();
        long blockSize = 64L;
        byte[] data = data((int) (3 * blockSize));
        FileBlockCache cache = new FileBlockCache(dir, blockSize,
                config(0L, LfuEvictionPolicy.INSTANCE));
        try {
            cache.initialize(data.length);
            writeFullFileBlock(cache, 0, data, blockSize);
            writeFullFileBlock(cache, 1, data, blockSize);
            assertBlock(cache, 0, data, blockSize);
            assertBlock(cache, 0, data, blockSize);
            writeFullFileBlock(cache, 2, data, blockSize);

            List<CacheEntry> snapshot = entries(cache);
            Assert.assertEquals(3, snapshot.size());
            for (CacheEntry entry : snapshot) {
                Assert.assertEquals("平均访问次数", 2L, entry.getAverageAccessCount());
                Assert.assertEquals(entry.getAccessCount() + entry.getAverageAccessCount(),
                        entry.getComputedAccessCount());
                if (entry.getBlockIndex() == 0L) {
                    Assert.assertEquals(3L, entry.getAccessCount());
                    Assert.assertEquals(5L, entry.getComputedAccessCount());
                } else if (entry.getBlockIndex() == 1L) {
                    Assert.assertEquals(1L, entry.getAccessCount());
                    Assert.assertEquals(3L, entry.getComputedAccessCount());
                } else if (entry.getBlockIndex() == 2L) {
                    Assert.assertEquals(2L, entry.getAccessCount());
                    Assert.assertEquals(4L, entry.getComputedAccessCount());
                } else {
                    Assert.fail("出现未预期的块索引: " + entry.getBlockIndex());
                }
            }
        } finally {
            cache.close();
        }
    }

    /**
     * 校验 FIFO、LRU、LFU 三种策略在容量限制下实际淘汰目标。
     */
    @Test
    public void testEvictionPoliciesTakeEffect() throws IOException, InterruptedException {
        long blockSize = 64L;
        long maxSize = 2L * (FileBlockCache.HEADER_SIZE + blockSize);
        byte[] data = data((int) (3 * blockSize));

        Path fifoDir = folder.newFolder("evict-fifo").toPath();
        FileBlockCache fifo = new FileBlockCache(fifoDir, blockSize, config(maxSize,
                FifoEvictionPolicy.INSTANCE));
        try {
            fifo.initialize(data.length);
            writeFullFileBlock(fifo, 0, data, blockSize);
            Thread.sleep(5L);
            writeFullFileBlock(fifo, 1, data, blockSize);
            Thread.sleep(5L);
            writeFullFileBlock(fifo, 2, data, blockSize);
            Assert.assertFalse("FIFO 应淘汰最早的块0", fifo.isCached(0));
            Assert.assertTrue(fifo.isCached(1));
            Assert.assertTrue(fifo.isCached(2));
            Assert.assertTrue(fifo.size() <= maxSize);
        } finally {
            fifo.close();
        }

        Path lruDir = folder.newFolder("evict-lru").toPath();
        FileBlockCache lru = new FileBlockCache(lruDir, blockSize, config(maxSize,
                LruEvictionPolicy.INSTANCE));
        try {
            lru.initialize(data.length);
            writeFullFileBlock(lru, 0, data, blockSize);
            writeFullFileBlock(lru, 1, data, blockSize);
            Thread.sleep(5L);
            assertBlock(lru, 0, data, blockSize);
            Thread.sleep(5L);
            writeFullFileBlock(lru, 2, data, blockSize);
            Assert.assertTrue("LRU 应保留最近访问的块0", lru.isCached(0));
            Assert.assertFalse("LRU 应淘汰久未访问的块1", lru.isCached(1));
            Assert.assertTrue(lru.isCached(2));
            Assert.assertTrue(lru.size() <= maxSize);
        } finally {
            lru.close();
        }

        Path lfuDir = folder.newFolder("evict-lfu").toPath();
        FileBlockCache lfu = new FileBlockCache(lfuDir, blockSize, config(maxSize,
                LfuEvictionPolicy.INSTANCE));
        try {
            lfu.initialize(data.length);
            writeFullFileBlock(lfu, 0, data, blockSize);
            writeFullFileBlock(lfu, 1, data, blockSize);
            assertBlock(lfu, 0, data, blockSize);
            assertBlock(lfu, 0, data, blockSize);
            writeFullFileBlock(lfu, 2, data, blockSize);
            Assert.assertTrue("LFU 应保留高频块0", lfu.isCached(0));
            Assert.assertFalse("LFU 应淘汰计算值最小的块1", lfu.isCached(1));
            Assert.assertTrue(lfu.isCached(2));
            Assert.assertTrue(lfu.size() <= maxSize);
        } finally {
            lfu.close();
        }
    }

    /**
     * 校验容量淘汰跳过正在读取的块，流关闭后可正常淘汰。
     */
    @Test
    public void testEvictionSkipsInUse() throws IOException {
        Path dir = folder.newFolder("in-use").toPath();
        long blockSize = 64L;
        long maxSize = 2L * (FileBlockCache.HEADER_SIZE + blockSize);
        byte[] data = data((int) (4 * blockSize));
        FileBlockCache cache = new FileBlockCache(dir, blockSize, config(maxSize,
                FifoEvictionPolicy.INSTANCE));
        InputStream inUseStream = null;
        try {
            cache.initialize(data.length);
            writeFullFileBlock(cache, 0, data, blockSize);
            writeFullFileBlock(cache, 1, data, blockSize);
            inUseStream = cache.openBlock(0, 0);
            Assert.assertNotNull(inUseStream);
            boolean inUseSeen = false;
            for (CacheEntry entry : entries(cache)) {
                if (entry.getBlockIndex() == 0L && entry.isInUse()) {
                    inUseSeen = true;
                }
            }
            Assert.assertTrue("未关闭块流应标记为 inUse", inUseSeen);
            writeFullFileBlock(cache, 2, data, blockSize);
            Assert.assertTrue("inUse 块0不得被淘汰", cache.isCached(0));
            Assert.assertFalse("应淘汰块1", cache.isCached(1));
            Assert.assertTrue(cache.isCached(2));
            Assert.assertTrue(cache.size() <= maxSize);

            inUseStream.close();
            inUseStream = null;
            writeFullFileBlock(cache, 3, data, blockSize);
            if (cache.isCached(0)) {
                cache.evictIfNeeded();
            }
            Assert.assertFalse("关闭流后块0可被淘汰", cache.isCached(0));
            Assert.assertTrue(cache.size() <= maxSize);
        } finally {
            if (inUseStream != null) {
                inUseStream.close();
            }
            cache.close();
        }
    }

    /**
     * 校验 traverse 元数据、CacheCleaner TTL 清理与临时文件清理。
     */
    @Test
    public void testTraverseAndCleanerTtlAndTmp() throws IOException {
        Path dir = folder.newFolder("cleaner-ttl").toPath();
        long blockSize = 64L;
        byte[] data = data((int) (2 * blockSize));
        FileBlockCache first = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        first.initialize(data.length);
        writeFullFileBlock(first, 0, data, blockSize);
        writeFullFileBlock(first, 1, data, blockSize);
        List<CacheEntry> before = entries(first);
        Assert.assertEquals(2, before.size());
        for (CacheEntry entry : before) {
            Assert.assertTrue(entry.isActive());
            Assert.assertFalse(entry.isTemporary());
            Assert.assertFalse(entry.isInUse());
            Assert.assertEquals(FileBlockCache.HEADER_SIZE + blockSize, entry.getSize());
        }
        first.close();

        Path oldBlock = dir.resolve("0.cache");
        Path oldTmp = dir.resolve("5.tmp");
        Path freshTmp = dir.resolve("6.tmp");
        long oldTime = System.currentTimeMillis() - 3L * 60L * 60L * 1000L;
        long oldTmpTime = System.currentTimeMillis() - 6L * 60L * 1000L;
        Files.setLastModifiedTime(oldBlock, FileTime.fromMillis(oldTime));
        Files.write(oldTmp, new byte[40]);
        Files.setLastModifiedTime(oldTmp, FileTime.fromMillis(oldTmpTime));
        Files.write(freshTmp, new byte[40]);

        FileBlockCache second = new FileBlockCache(dir, blockSize, CacheStoreConfig.builder()
                .maxSizeBytes(0L).skipActiveOnClean(false).build());
        try {
            second.initialize(data.length);
            CleanResult result = CacheCleaner.clean(second);
            Assert.assertEquals(2, result.getDeletedCount());
            Assert.assertEquals(FileBlockCache.HEADER_SIZE + blockSize + 40L,
                    result.getFreedBytes());
            Assert.assertFalse(Files.exists(oldBlock));
            Assert.assertFalse(Files.exists(oldTmp));
            Assert.assertTrue(Files.exists(dir.resolve("1.cache")));
            Assert.assertTrue(Files.exists(freshTmp));
            Assert.assertFalse(second.isCached(0));
            Assert.assertTrue(second.isCached(1));
        } finally {
            second.close();
        }
    }

    /**
     * 校验 skipActiveOnClean 为 true 时跳过活跃目录条目。
     */
    @Test
    public void testSkipActiveOnClean() throws IOException {
        Path dir = folder.newFolder("skip-active").toPath();
        long blockSize = 64L;
        byte[] data = data((int) blockSize);
        FileBlockCache first = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        first.initialize(data.length);
        writeFullFileBlock(first, 0, data, blockSize);
        first.close();
        Files.setLastModifiedTime(dir.resolve("0.cache"),
                FileTime.fromMillis(System.currentTimeMillis() - 3L * 60L * 60L * 1000L));

        FileBlockCache active = new FileBlockCache(dir, blockSize, CacheStoreConfig.builder()
                .maxSizeBytes(0L).skipActiveOnClean(true).build());
        try {
            active.initialize(data.length);
            CleanResult result = CacheCleaner.clean(active);
            Assert.assertEquals(0, result.getDeletedCount());
            Assert.assertTrue(result.getSkippedCount() >= 1);
            Assert.assertTrue(active.isCached(0));
        } finally {
            active.close();
        }
    }

    /**
     * 校验 cleanAll、deleteEntry 更新统计以及越界路径保护。
     */
    @Test
    public void testCleanAllDeleteEntryAndOutOfBoundsPath() throws IOException {
        Path dir = folder.newFolder("delete").toPath();
        long blockSize = 64L;
        byte[] data = data((int) (2 * blockSize));
        FileBlockCache cache = new FileBlockCache(dir, blockSize, config(0L,
                FifoEvictionPolicy.INSTANCE));
        try {
            cache.initialize(data.length);
            writeFullFileBlock(cache, 0, data, blockSize);
            writeFullFileBlock(cache, 1, data, blockSize);
            List<CacheEntry> snapshot = entries(cache);
            Assert.assertEquals(2, snapshot.size());
            CacheEntry target = null;
            for (CacheEntry entry : snapshot) {
                if (entry.getBlockIndex() == 0L) {
                    target = entry;
                }
            }
            Assert.assertNotNull(target);
            long beforeSize = cache.size();
            Assert.assertTrue(cache.deleteEntry(target));
            Assert.assertEquals(beforeSize - (FileBlockCache.HEADER_SIZE + blockSize), cache.size());
            Assert.assertEquals(1, cache.entryCount());
            Assert.assertFalse(cache.isCached(0));
            Assert.assertFalse(cache.deleteEntry(target));

            Path outside = folder.newFile("outside.dat").toPath();
            Files.write(outside, "重要外部文件".getBytes(StandardCharsets.UTF_8));
            CacheEntry outsideEntry = new CacheEntry(outside, "outside", -1L, 18L,
                    0L, 0L, 0L, 1L, 1L, 2L, false, false, false);
            Assert.assertFalse("越界路径不得删除", cache.deleteEntry(outsideEntry));
            Assert.assertTrue(Files.exists(outside));
            Assert.assertEquals("重要外部文件",
                    new String(Files.readAllBytes(outside), StandardCharsets.UTF_8));

            writeFullFileBlock(cache, 0, data, blockSize);
            CleanResult all = CacheCleaner.cleanAll(cache);
            Assert.assertEquals(2, all.getDeletedCount());
            Assert.assertTrue(all.getFreedBytes() > 0L);
            Assert.assertEquals(0, cache.size());
            Assert.assertEquals(0, cache.entryCount());
            Assert.assertTrue(files(dir, ".cache").isEmpty());
        } finally {
            cache.close();
        }
    }
}
