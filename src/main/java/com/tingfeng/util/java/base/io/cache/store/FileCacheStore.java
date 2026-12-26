package com.tingfeng.util.java.base.io.cache.store;

import com.tingfeng.util.java.base.support.log.LogUtils;
import com.tingfeng.util.java.base.io.cache.exception.CacheStorageException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 通用键值文件缓存实现，证明公共缓存存储层可复用于非分块场景。
 *
 * @author huitoukest
 */
public class FileCacheStore implements CacheStore {

    private static final String CACHE_SUFFIX = ".cache";
    private static final String TMP_SUFFIX = ".tmp";

    private final Path cacheDir;
    private final CacheStoreConfig config;
    private final Object ioLock = new Object();
    private final Map<String, EntryMeta> entries = new HashMap<String, EntryMeta>();

    private boolean loaded;
    private long totalSize;
    private long accessCountSum;
    private volatile boolean closed;

    /**
     * 创建通用文件缓存存储。
     *
     * @param cacheDir 缓存目录
     * @param config 存储配置
     */
    public FileCacheStore(Path cacheDir, CacheStoreConfig config) {
        if (cacheDir == null || config == null) {
            throw new IllegalArgumentException("cacheDir and config must not be null");
        }
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            LogUtils.error("创建缓存目录失败: " + cacheDir, e);
            throw new IllegalStateException("无法创建缓存目录: " + cacheDir, e);
        }
        this.cacheDir = cacheDir.toAbsolutePath().normalize();
        this.config = config;
    }

    /**
     * 写入缓存数据。
     *
     * @param key 缓存键
     * @param data 数据内容
     * @throws CacheStorageException 写入失败
     */
    public void put(String key, byte[] data) throws CacheStorageException {
        if (key == null || key.isEmpty() || data == null) {
            throw new IllegalArgumentException("key and data must not be null or empty");
        }
        synchronized (ioLock) {
            ensureLoadedLocked();
            if (closed) {
                throw new CacheStorageException("缓存已关闭: " + key);
            }
            Path target = cacheFile(key);
            Path tmp = tmpFile(key);
            try {
                Files.write(tmp, data);
                moveAtomically(tmp, target);
            } catch (IOException e) {
                deleteQuietly(tmp);
                LogUtils.error("写入缓存失败: " + key, e);
                throw new CacheStorageException("写入缓存失败: " + key, e);
            }
            long now = System.currentTimeMillis();
            long initialAccess = entries.isEmpty() ? 1L : averageAccessCountLocked();
            EntryMeta old = entries.remove(key);
            if (old != null) {
                totalSize = Math.max(0L, totalSize - old.size);
                accessCountSum = Math.max(0L, accessCountSum - old.accessCount);
            }
            EntryMeta meta = new EntryMeta(key, data.length, now, now, now, initialAccess);
            entries.put(key, meta);
            totalSize += meta.size;
            accessCountSum += initialAccess;
            evictIfNeeded();
            LogUtils.debug("写入文件缓存: key=" + key + ", size=" + data.length);
        }
    }

    /**
     * 打开缓存读取流。
     *
     * @param key 缓存键
     * @return 读取流，不存在时返回 null
     * @throws CacheStorageException 读取失败
     */
    public InputStream get(String key) throws CacheStorageException {
        if (key == null) {
            return null;
        }
        synchronized (ioLock) {
            ensureLoadedLocked();
            if (closed) {
                return null;
            }
            Path file = cacheFile(key);
            EntryMeta meta = entries.get(key);
            if (meta == null && !Files.isRegularFile(file)) {
                return null;
            }
            if (meta == null) {
                long size;
                long mtime;
                try {
                    size = Files.size(file);
                    mtime = lastModifiedMillis(file);
                } catch (IOException e) {
                    throw new CacheStorageException("读取缓存元数据失败: " + key, e);
                }
                long initialAccess = entries.isEmpty() ? 1L : averageAccessCountLocked();
                meta = new EntryMeta(key, size, mtime, mtime, mtime, initialAccess);
                entries.put(key, meta);
                totalSize += size;
                accessCountSum += initialAccess;
            }
            try {
                InputStream in = Files.newInputStream(file);
                long now = System.currentTimeMillis();
                meta.lastAccessMillis = now;
                meta.accessCount++;
                accessCountSum++;
                return in;
            } catch (IOException e) {
                LogUtils.error("打开缓存失败: " + key, e);
                throw new CacheStorageException("打开缓存失败: " + key, e);
            }
        }
    }

    /**
     * 判断缓存键是否存在。
     *
     * @param key 缓存键
     * @return 是否存在
     */
    public boolean containsKey(String key) {
        if (key == null) {
            return false;
        }
        synchronized (ioLock) {
            ensureLoadedLocked();
            if (closed) {
                return false;
            }
            if (entries.containsKey(key)) {
                return true;
            }
            try {
                return Files.isRegularFile(cacheFile(key));
            } catch (RuntimeException e) {
                LogUtils.warn("检查缓存文件失败: " + key + ", " + e.getMessage());
                return false;
            }
        }
    }

    /**
     * 删除指定键的缓存。
     *
     * @param key 缓存键
     * @return 是否删除成功
     */
    public boolean remove(String key) {
        if (key == null) {
            return false;
        }
        synchronized (ioLock) {
            ensureLoadedLocked();
            if (closed) {
                return false;
            }
            boolean deleted;
            try {
                deleted = Files.deleteIfExists(cacheFile(key));
            } catch (IOException e) {
                LogUtils.warn("删除缓存文件失败: " + key + ", " + e.getMessage());
                return false;
            }
            EntryMeta meta = entries.remove(key);
            if (meta != null) {
                totalSize = Math.max(0L, totalSize - meta.size);
                accessCountSum = Math.max(0L, accessCountSum - meta.accessCount);
            }
            return deleted || meta != null;
        }
    }

    @Override
    public CacheStoreConfig getConfig() {
        return config;
    }

    @Override
    public long size() {
        synchronized (ioLock) {
            ensureLoadedLocked();
            return totalSize;
        }
    }

    @Override
    public int entryCount() {
        synchronized (ioLock) {
            ensureLoadedLocked();
            return entries.size();
        }
    }

    @Override
    public void traverse(CacheEntryVisitor visitor) {
        if (visitor == null) {
            return;
        }
        List<CacheEntry> snapshot = new ArrayList<CacheEntry>();
        synchronized (ioLock) {
            ensureLoadedLocked();
            long average = averageAccessCountLocked();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDir)) {
                for (Path file : stream) {
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    String name = file.getFileName().toString();
                    boolean temporary = name.endsWith(TMP_SUFFIX);
                    if (!temporary && !name.endsWith(CACHE_SUFFIX)) {
                        continue;
                    }
                    long size;
                    long mtime;
                    try {
                        size = Files.size(file);
                        mtime = lastModifiedMillis(file);
                    } catch (IOException e) {
                        LogUtils.warn("读取缓存文件信息失败: " + name + ", " + e.getMessage());
                        continue;
                    }
                    String key = decodeKey(name, temporary ? TMP_SUFFIX : CACHE_SUFFIX);
                    if (temporary) {
                        snapshot.add(new CacheEntry(file, key, -1L, size,
                                mtime, mtime, mtime, 0L, average, average, true, false, false));
                    } else {
                        EntryMeta meta = entries.get(key);
                        if (meta != null) {
                            snapshot.add(new CacheEntry(file, key, -1L, meta.size,
                                    meta.cachedAtMillis, mtime,
                                    meta.lastAccessMillis, meta.accessCount, average,
                                    meta.accessCount + average, false, false, false));
                        } else {
                            snapshot.add(new CacheEntry(file, key, -1L, size,
                                    mtime, mtime, mtime, 0L, average, average, false, false, false));
                        }
                    }
                }
            } catch (IOException e) {
                LogUtils.error("遍历缓存目录失败: " + cacheDir, e);
            }
        }
        for (CacheEntry entry : snapshot) {
            visitor.visit(entry);
        }
    }

    @Override
    public boolean deleteEntry(CacheEntry entry) {
        if (entry == null) {
            return false;
        }
        synchronized (ioLock) {
            ensureLoadedLocked();
            if (closed) {
                return false;
            }
            Path path = entry.getPath();
            if (path != null) {
                Path normalized = path.toAbsolutePath().normalize();
                if (normalized.startsWith(cacheDir)) {
                    path = normalized;
                } else {
                    LogUtils.warn("忽略越界缓存文件路径: " + path);
                    path = null;
                }
            }
            String key = entry.getKey();
            if (path == null && key != null && !entry.isTemporary()) {
                path = cacheFile(key);
            }
            if (path == null) {
                return false;
            }
            boolean deleted;
            try {
                deleted = Files.deleteIfExists(path);
            } catch (IOException e) {
                LogUtils.warn("删除缓存文件失败: " + path.getFileName() + ", " + e.getMessage());
                return false;
            }
            boolean removedMeta = false;
            if (!entry.isTemporary() && key != null) {
                EntryMeta meta = entries.remove(key);
                if (meta != null) {
                    totalSize = Math.max(0L, totalSize - meta.size);
                    accessCountSum = Math.max(0L, accessCountSum - meta.accessCount);
                    removedMeta = true;
                }
            }
            return deleted || removedMeta;
        }
    }

    @Override
    public void close() {
        synchronized (ioLock) {
            if (closed) {
                return;
            }
            closed = true;
            entries.clear();
            totalSize = 0L;
            accessCountSum = 0L;
            LogUtils.info("关闭文件缓存存储: dir=%s", cacheDir);
        }
    }

    private long averageAccessCountLocked() {
        return entries.isEmpty() ? 0L : Math.round((double) accessCountSum / entries.size());
    }

    private void ensureLoadedLocked() {
        if (loaded || closed) {
            return;
        }
        loaded = true;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDir,
                "*" + CACHE_SUFFIX)) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                String name = file.getFileName().toString();
                String key = decodeKey(name, CACHE_SUFFIX);
                if (key == null) {
                    continue;
                }
                long size;
                long mtime;
                try {
                    size = Files.size(file);
                    mtime = lastModifiedMillis(file);
                } catch (IOException e) {
                    LogUtils.warn("读取缓存文件信息失败: " + name + ", " + e.getMessage());
                    continue;
                }
                EntryMeta meta = new EntryMeta(key, size, mtime, mtime, mtime, 1L);
                entries.put(key, meta);
                totalSize += size;
                accessCountSum += 1L;
            }
        } catch (IOException e) {
            LogUtils.error("懒加载缓存目录失败: " + cacheDir, e);
        }
    }

    private Path cacheFile(String key) {
        return cacheDir.resolve(encodeKey(key) + CACHE_SUFFIX);
    }

    private Path tmpFile(String key) {
        return cacheDir.resolve(encodeKey(key) + TMP_SUFFIX);
    }

    private static String encodeKey(String key) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(key.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeKey(String fileName, String suffix) {
        if (fileName == null || !fileName.endsWith(suffix)) {
            return fileName;
        }
        String encoded = fileName.substring(0, fileName.length() - suffix.length());
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(encoded);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return fileName;
        }
    }

    private static void moveAtomically(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static long lastModifiedMillis(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return file.toFile().lastModified();
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LogUtils.warn("删除缓存文件失败: " + file.getFileName() + ", " + e.getMessage());
        }
    }

    /** 通用键值缓存元数据，由 ioLock 保护 */
    private static final class EntryMeta {

        private final String key;
        private final long size;
        private final long cachedAtMillis;
        private final long lastModifiedMillis;
        private long lastAccessMillis;
        private long accessCount;

        private EntryMeta(String key, long size, long cachedAtMillis,
                long lastModifiedMillis, long lastAccessMillis, long accessCount) {
            this.key = key;
            this.size = size;
            this.cachedAtMillis = cachedAtMillis;
            this.lastModifiedMillis = lastModifiedMillis;
            this.lastAccessMillis = lastAccessMillis;
            this.accessCount = accessCount;
        }
    }
}
