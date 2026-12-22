package com.tingfeng.util.java.base.io.cache.store;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * FileCacheStore 通用键值文件缓存及 CacheCleaner 逻辑单元测试。
 *
 * @author huitoukest
 */
public class CacheStoreLayerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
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

    private static List<Path> files(Path dir, String suffix) throws IOException {
        List<Path> result = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + suffix)) {
            for (Path path : stream) {
                result.add(path);
            }
        }
        return result;
    }

    /**
     * 校验 put/get 往返、中文与特殊字符键、containsKey/remove、size/entryCount 及无 tmp 残留。
     */
    @Test
    public void testPutGetAndBasicOperations() throws IOException {
        Path dir = folder.newFolder("store-basic").toPath();
        FileCacheStore store = new FileCacheStore(dir, CacheStoreConfig.defaults());
        try {
            store.put("hello", bytes("world"));
            store.put("中文键/路径:特殊?字符&=", bytes("中文内容"));
            Assert.assertTrue(store.containsKey("hello"));
            Assert.assertTrue(store.containsKey("中文键/路径:特殊?字符&="));
            Assert.assertFalse(store.containsKey("missing"));
            Assert.assertArrayEquals(bytes("world"), readAll(store.get("hello")));
            Assert.assertArrayEquals(bytes("中文内容"),
                    readAll(store.get("中文键/路径:特殊?字符&=")));
            Assert.assertNull(store.get("missing"));
            Assert.assertEquals(2, store.entryCount());
            Assert.assertEquals(bytes("world").length + bytes("中文内容").length, store.size());
            Assert.assertTrue(files(dir, ".tmp").isEmpty());
            Assert.assertEquals(2, files(dir, ".cache").size());

            store.put("hello", bytes("updated"));
            Assert.assertArrayEquals(bytes("updated"), readAll(store.get("hello")));
            Assert.assertEquals(2, store.entryCount());
            Assert.assertTrue(files(dir, ".tmp").isEmpty());

            Assert.assertTrue(store.remove("hello"));
            Assert.assertFalse(store.containsKey("hello"));
            Assert.assertNull(store.get("hello"));
            Assert.assertEquals(1, store.entryCount());
            Assert.assertFalse(store.remove("missing"));

            try {
                store.put(null, bytes("x"));
                Assert.fail("null key 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
        } finally {
            store.close();
            store.close();
        }
    }

    /**
     * 校验新实例同目录懒加载旧缓存。
     */
    @Test
    public void testLazyLoadOnNewInstance() throws IOException {
        Path dir = folder.newFolder("store-lazy").toPath();
        FileCacheStore first = new FileCacheStore(dir, CacheStoreConfig.defaults());
        first.put("key-1", bytes("value-1"));
        first.close();

        FileCacheStore second = new FileCacheStore(dir, CacheStoreConfig.defaults());
        try {
            Assert.assertTrue(second.containsKey("key-1"));
            Assert.assertEquals(1, second.entryCount());
            Assert.assertArrayEquals(bytes("value-1"), readAll(second.get("key-1")));
        } finally {
            second.close();
        }
    }

    /**
     * 校验容量上限触发 FIFO/LRU 淘汰。
     */
    @Test
    public void testCapacityEviction() throws IOException, InterruptedException {
        Path fifoDir = folder.newFolder("store-fifo").toPath();
        FileCacheStore fifo = new FileCacheStore(fifoDir, CacheStoreConfig.builder()
                .maxSizeBytes(20L).evictionPolicy(FifoEvictionPolicy.INSTANCE).build());
        try {
            fifo.put("a", bytes("1234567890"));
            fifo.put("b", bytes("1234567890"));
            fifo.put("c", bytes("1234567890"));
            Assert.assertTrue(fifo.size() <= 20L);
            Assert.assertFalse("FIFO 应淘汰最早的 a", fifo.containsKey("a"));
            Assert.assertTrue(fifo.containsKey("b"));
            Assert.assertTrue(fifo.containsKey("c"));
        } finally {
            fifo.close();
        }

        Path lruDir = folder.newFolder("store-lru").toPath();
        FileCacheStore lru = new FileCacheStore(lruDir, CacheStoreConfig.builder()
                .maxSizeBytes(20L).evictionPolicy(LruEvictionPolicy.INSTANCE).build());
        try {
            lru.put("a", bytes("1234567890"));
            Thread.sleep(5L);
            lru.put("b", bytes("1234567890"));
            Thread.sleep(5L);
            Assert.assertArrayEquals(bytes("1234567890"), readAll(lru.get("a")));
            Thread.sleep(5L);
            lru.put("c", bytes("1234567890"));
            Assert.assertTrue("LRU 应保留刚访问的 a", lru.containsKey("a"));
            Assert.assertFalse("LRU 应淘汰久未访问的 b", lru.containsKey("b"));
            Assert.assertTrue(lru.containsKey("c"));
            Assert.assertTrue(lru.size() <= 20L);
        } finally {
            lru.close();
        }
    }

    /**
     * 校验 traverse、deleteEntry、TTL 清理及 close 幂等。
     */
    @Test
    public void testTraverseDeleteEntryAndCleanTtl() throws IOException {
        Path dir = folder.newFolder("store-clean").toPath();
        FileCacheStore first = new FileCacheStore(dir, CacheStoreConfig.defaults());
        first.put("old", bytes("old-value"));
        first.put("fresh", bytes("fresh-value"));
        List<CacheEntry> snapshot = new ArrayList<CacheEntry>();
        first.traverse(snapshot::add);
        Assert.assertEquals(2, snapshot.size());
        Path oldFile = null;
        for (CacheEntry entry : snapshot) {
            Assert.assertFalse(entry.isTemporary());
            Assert.assertEquals(-1L, entry.getBlockIndex());
            if ("old".equals(entry.getKey())) {
                oldFile = entry.getPath();
            }
        }
        Assert.assertNotNull(oldFile);
        first.close();
        first.close();

        Files.setLastModifiedTime(oldFile,
                FileTime.fromMillis(System.currentTimeMillis() - 3L * 60L * 60L * 1000L));
        FileCacheStore second = new FileCacheStore(dir, CacheStoreConfig.defaults());
        try {
            CleanResult result = CacheCleaner.clean(second);
            Assert.assertEquals(1, result.getDeletedCount());
            Assert.assertEquals(bytes("old-value").length, result.getFreedBytes());
            Assert.assertFalse(second.containsKey("old"));
            Assert.assertTrue(second.containsKey("fresh"));

            List<CacheEntry> remaining = new ArrayList<CacheEntry>();
            second.traverse(remaining::add);
            Assert.assertEquals(1, remaining.size());
            CacheEntry entry = remaining.get(0);
            Assert.assertTrue(second.deleteEntry(entry));
            Assert.assertEquals(0, second.entryCount());
            Assert.assertEquals(0L, second.size());
            Assert.assertFalse(second.deleteEntry(entry));
        } finally {
            second.close();
        }
    }

    /**
     * 测试替身：简单内存 CacheStore，用于独立验证 CacheCleaner 判定逻辑。
     */
    private static final class MemoryCacheStore implements CacheStore {

        private final CacheStoreConfig config;
        private final List<CacheEntry> entries;
        private long size;
        private boolean closed;

        MemoryCacheStore(CacheStoreConfig config, List<CacheEntry> entries) {
            this.config = config;
            this.entries = new ArrayList<CacheEntry>(entries);
            for (CacheEntry entry : this.entries) {
                if (entry != null) {
                    size += entry.getSize();
                }
            }
        }

        @Override
        public CacheStoreConfig getConfig() {
            return config;
        }

        @Override
        public long size() {
            return size;
        }

        @Override
        public int entryCount() {
            return entries.size();
        }

        @Override
        public void traverse(CacheEntryVisitor visitor) {
            for (CacheEntry entry : new ArrayList<CacheEntry>(entries)) {
                visitor.visit(entry);
            }
        }

        @Override
        public boolean deleteEntry(CacheEntry entry) {
            boolean removed = entries.remove(entry);
            if (removed) {
                size -= entry.getSize();
            }
            return removed;
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean isClosed() {
            return closed;
        }
    }

    private static CacheEntry mockEntry(String key, long size, long lastModified,
            long cachedAt, long lastAccess, long computed, boolean temporary,
            boolean active, boolean inUse) {
        return new CacheEntry(null, key, -1L, size, cachedAt, lastModified, lastAccess,
                computed, 1L, computed, temporary, active, inUse);
    }

    /**
     * 校验 CacheCleaner 的 TTL、skipActive、inUse、cleanAll 与 evictIfNeeded。
     */
    @Test
    public void testCacheCleanerLogicWithMockStore() {
        long now = System.currentTimeMillis();
        long oldTime = now - 10L * 60L * 60L * 1000L;
        CacheEntry expired = mockEntry("expired", 10L, oldTime, oldTime, now, 1L,
                false, false, false);
        CacheEntry fresh = mockEntry("fresh", 20L, now, now, now, 1L, false, false, false);
        CacheEntry activeExpired = mockEntry("active", 30L, oldTime, oldTime, now, 1L,
                false, true, false);
        CacheEntry inUseExpired = mockEntry("inUse", 40L, oldTime, oldTime, now, 1L,
                false, false, true);
        CacheEntry oldTmp = mockEntry("oldTmp", 5L, now - 10L * 60L * 1000L,
                now, now, 1L, true, false, false);
        CacheEntry freshTmp = mockEntry("freshTmp", 6L, now, now, now, 1L,
                true, false, false);

        CacheStoreConfig config = CacheStoreConfig.builder()
                .cacheTtlMillis(2L * 60L * 60L * 1000L)
                .tmpTtlMillis(5L * 60L * 1000L)
                .skipActiveOnClean(true)
                .maxSizeBytes(0L)
                .build();
        MemoryCacheStore store = new MemoryCacheStore(config,
                Arrays.asList(expired, fresh, activeExpired, inUseExpired, oldTmp, freshTmp));
        CleanResult result = CacheCleaner.clean(store);
        Assert.assertEquals(2, result.getDeletedCount());
        Assert.assertEquals(15L, result.getFreedBytes());
        Assert.assertEquals(2, result.getSkippedCount());
        Assert.assertEquals(4, store.entryCount());
        Assert.assertTrue(store.entries.contains(fresh));
        Assert.assertTrue(store.entries.contains(activeExpired));
        Assert.assertTrue(store.entries.contains(inUseExpired));
        Assert.assertTrue(store.entries.contains(freshTmp));
        CleanResult nullResult = CacheCleaner.clean(null);
        Assert.assertEquals(0, nullResult.getDeletedCount());
        Assert.assertEquals(0L, nullResult.getFreedBytes());
        Assert.assertEquals(0, nullResult.getSkippedCount());

        CleanResult all = CacheCleaner.cleanAll(store);
        Assert.assertEquals(4, all.getDeletedCount());
        Assert.assertEquals(0, store.entryCount());
        Assert.assertEquals(0L, store.size());

        CacheEntry lowCount = mockEntry("low", 50L, now, oldTime, now, 1L,
                false, false, false);
        CacheEntry highCount = mockEntry("high", 50L, now, now, now, 9L,
                false, false, false);
        CacheEntry tempBig = mockEntry("temp", 50L, now, now, now, 0L,
                true, false, false);
        CacheEntry inUseBig = mockEntry("inUseBig", 50L, now, now, now, 0L,
                false, false, true);
        MemoryCacheStore lfuStore = new MemoryCacheStore(
                CacheStoreConfig.builder().maxSizeBytes(150L)
                        .evictionPolicy(LfuEvictionPolicy.INSTANCE).build(),
                Arrays.asList(lowCount, highCount, tempBig, inUseBig));
        Assert.assertEquals(1, CacheCleaner.evictIfNeeded(lfuStore));
        Assert.assertTrue(lfuStore.size() <= 150L);
        Assert.assertFalse(lfuStore.entries.contains(lowCount));
        Assert.assertTrue(lfuStore.entries.contains(highCount));
        Assert.assertTrue(lfuStore.entries.contains(tempBig));
        Assert.assertTrue(lfuStore.entries.contains(inUseBig));
        Assert.assertEquals(0, CacheCleaner.evictIfNeeded(null));
    }
}
