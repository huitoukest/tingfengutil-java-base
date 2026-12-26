package com.tingfeng.util.java.base.io.cache.store;

import com.tingfeng.util.java.base.support.log.LogUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于本地文件的分块缓存实现，每个块文件包含 32 字节头部与块数据。
 *
 * @author huitoukest
 */
public class FileBlockCache implements BlockCache {

    /** 块文件头部字节数 */
    public static final int HEADER_SIZE = 32;

    /** 块文件魔数 */
    public static final int MAGIC = 0x54464331;

    /** 块文件格式版本 */
    public static final int VERSION = 1;

    private static final String CACHE_SUFFIX = ".cache";
    private static final String TMP_SUFFIX = ".tmp";

    /** 活跃缓存目录引用计数，key 为绝对规范路径 */
    private static final ConcurrentHashMap<String, Integer> ACTIVE_DIRS = new ConcurrentHashMap<String, Integer>();

    private final Path cacheDir;
    private final long blockSize;
    private final CacheStoreConfig config;
    private final Object ioLock = new Object();
    private final Map<Long, BlockMeta> blocks = new HashMap<Long, BlockMeta>();

    private long totalSize;
    private long accessCountSum;
    private long totalLength = -1L;
    private boolean initialized;
    private volatile boolean closed;

    /**
     * 创建文件分块缓存。
     *
     * @param cacheDir 缓存目录
     * @param blockSize 块大小，需大于 0 且不超过 Integer.MAX_VALUE
     * @param config 存储配置
     */
    public FileBlockCache(Path cacheDir, long blockSize, CacheStoreConfig config) {
        if (cacheDir == null) {
            throw new IllegalArgumentException("cacheDir must not be null");
        }
        if (blockSize <= 0 || blockSize > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("blockSize must be in (0, Integer.MAX_VALUE]");
        }
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        long maxSize = config.getMaxSizeBytes();
        if (maxSize > 0 && maxSize < blockSize + HEADER_SIZE) {
            throw new IllegalArgumentException("maxSizeBytes is smaller than one block with header");
        }
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            LogUtils.error("创建缓存目录失败: " + cacheDir, e);
            throw new IllegalStateException("无法创建缓存目录: " + cacheDir, e);
        }
        this.cacheDir = cacheDir.toAbsolutePath().normalize();
        this.blockSize = blockSize;
        this.config = config;
        incrementActiveDir(dirKey(this.cacheDir));
    }

    /**
     * 判断指定目录是否存在活跃的缓存实例。
     *
     * @param dir 目录路径
     * @return 是否活跃
     */
    public static boolean isActiveDir(Path dir) {
        return dir != null && isActiveDir(dir.toAbsolutePath().normalize().toString());
    }

    /**
     * 判断指定绝对规范路径是否存在活跃的缓存实例。
     *
     * @param absPath 绝对规范路径字符串
     * @return 是否活跃
     */
    public static boolean isActiveDir(String absPath) {
        if (absPath == null) {
            return false;
        }
        Integer count = ACTIVE_DIRS.get(absPath);
        return count != null && count > 0;
    }

    @Override
    public CacheStoreConfig getConfig() {
        return config;
    }

    @Override
    public long getBlockSize() {
        return blockSize;
    }

    @Override
    public long size() {
        synchronized (ioLock) {
            return totalSize;
        }
    }

    @Override
    public int entryCount() {
        synchronized (ioLock) {
            return blocks.size();
        }
    }

    private long averageAccessCount() {
        return blocks.isEmpty() ? 0L : Math.round((double) accessCountSum / blocks.size());
    }

    @Override
    public void initialize(long totalLength) {
        synchronized (ioLock) {
            if (closed) {
                return;
            }
            if (initialized && this.totalLength == totalLength) {
                return;
            }
            blocks.clear();
            totalSize = 0L;
            accessCountSum = 0L;
            if (totalLength <= 0) {
                this.totalLength = totalLength;
                initialized = true;
                return;
            }
            scanExistingBlocks(totalLength);
            this.totalLength = totalLength;
            initialized = true;
            LogUtils.info("初始化文件块缓存完成: dir=%s, totalLength=%d, blocks=%d, size=%d",
                    cacheDir, totalLength, blocks.size(), totalSize);
            evictIfNeeded();
        }
    }

    private void scanExistingBlocks(long totalLength) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDir, "*" + CACHE_SUFFIX)) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                String name = file.getFileName().toString();
                long blockIndex = parseBlockIndex(name, CACHE_SUFFIX);
                boolean valid = false;
                long expected = 0L;
                if (blockIndex >= 0) {
                    try {
                        expected = readValidatedBlockLength(file, blockIndex, totalLength);
                        valid = expected > 0;
                    } catch (IOException e) {
                        LogUtils.warn("校验缓存块失败: " + name + ", " + e.getMessage());
                    }
                }
                if (!valid) {
                    deleteQuietly(file);
                    LogUtils.warn("删除无效缓存文件: " + name);
                    continue;
                }
                long mtime = lastModifiedMillis(file);
                BlockMeta meta = new BlockMeta(blockIndex, (int) expected, HEADER_SIZE + expected,
                        mtime, mtime, mtime, 1L, 0);
                blocks.put(blockIndex, meta);
                totalSize += meta.fileSize;
                accessCountSum += 1L;
            }
        } catch (IOException e) {
            LogUtils.error("扫描缓存目录失败: " + cacheDir, e);
        }
    }

    @Override
    public boolean isCached(long blockIndex) {
        synchronized (ioLock) {
            return !closed && blocks.containsKey(blockIndex);
        }
    }

    @Override
    public InputStream openBlock(long blockIndex, int offsetInBlock) throws IOException {
        synchronized (ioLock) {
            if (closed || offsetInBlock < 0) {
                return null;
            }
            BlockMeta meta = blocks.get(blockIndex);
            if (meta == null) {
                return null;
            }
            try {
                long expected = expectedBlockSize(blockIndex, totalLength);
                if (expected <= 0 || offsetInBlock > expected) {
                    invalidateBlock(blockIndex);
                    return null;
                }
                Path file = blockFile(blockIndex);
                long validated = readValidatedBlockLength(file, blockIndex, totalLength);
                if (validated != expected) {
                    invalidateBlock(blockIndex);
                    return null;
                }
                FileInputStreamHolder holder = new FileInputStreamHolder(file);
                try {
                    skipFully(holder.stream, HEADER_SIZE + (long) offsetInBlock);
                } catch (IOException e) {
                    holder.closeQuietly();
                    invalidateBlock(blockIndex);
                    LogUtils.warn("跳过缓存块数据失败: " + file.getFileName() + ", " + e.getMessage());
                    return null;
                }
                long now = System.currentTimeMillis();
                meta.lastAccessMillis = now;
                meta.accessCount++;
                accessCountSum++;
                meta.openCount++;
                return new TrackedBlockInputStream(holder.stream, meta);
            } catch (IOException | RuntimeException e) {
                LogUtils.warn("读取缓存块失败: blockIndex=" + blockIndex + ", " + e.getMessage());
                invalidateBlock(blockIndex);
                return null;
            }
        }
    }

    @Override
    public void writeBlock(long blockIndex, byte[] data, int length) {
        synchronized (ioLock) {
            if (closed) {
                return;
            }
            long expected = expectedBlockSize(blockIndex, totalLength);
            if (totalLength <= 0 || expected <= 0 || length != expected
                    || data == null || data.length < length) {
                LogUtils.warn("写入缓存块参数无效: blockIndex=%d, expected=%d, length=%d",
                        blockIndex, expected, length);
                return;
            }
            if (blocks.containsKey(blockIndex)) {
                return;
            }
            Path target = blockFile(blockIndex);
            Path tmp = tmpFile(blockIndex);
            try {
                writeBlockFile(tmp, blockIndex, (int) expected, data, length);
                moveAtomically(tmp, target);
            } catch (IOException e) {
                deleteQuietly(tmp);
                LogUtils.error("写入缓存块失败: " + target.getFileName(), e);
                return;
            }
            long now = System.currentTimeMillis();
            long initialAccess = blocks.isEmpty() ? 1L : averageAccessCount();
            BlockMeta meta = new BlockMeta(blockIndex, (int) expected, HEADER_SIZE + expected,
                    now, now, now, initialAccess, 0);
            blocks.put(blockIndex, meta);
            totalSize += meta.fileSize;
            accessCountSum += initialAccess;
            evictIfNeeded();
        }
    }

    @Override
    public void invalidateBlock(long blockIndex) {
        synchronized (ioLock) {
            removeMeta(blockIndex);
            deleteQuietly(blockFile(blockIndex));
        }
    }

    @Override
    public CleanResult invalidateRange(long start, Long endExclusive) {
        if (start < 0 || (endExclusive != null && endExclusive < start)) {
            throw new IllegalArgumentException("无效的失效区间: start=" + start
                    + ", endExclusive=" + endExclusive);
        }
        if (endExclusive != null && endExclusive == start) {
            return CleanResult.empty();
        }
        synchronized (ioLock) {
            if (closed) {
                return CleanResult.empty();
            }
            long firstBlock = start / blockSize;
            long lastBlock = endExclusive == null ? Long.MAX_VALUE : (endExclusive - 1) / blockSize;
            List<Long> keys = new ArrayList<Long>(blocks.keySet());
            int deletedCount = 0;
            int skippedCount = 0;
            long freedBytes = 0L;
            for (Long index : keys) {
                if (index == null || index < firstBlock || index > lastBlock) {
                    continue;
                }
                BlockMeta meta = removeMeta(index.longValue());
                try {
                    boolean deleted = Files.deleteIfExists(blockFile(index.longValue()));
                    if (deleted || meta != null) {
                        deletedCount++;
                        if (meta != null) {
                            freedBytes += meta.fileSize;
                        }
                    } else {
                        skippedCount++;
                    }
                } catch (IOException e) {
                    LogUtils.warn("失效缓存块失败: " + blockFile(index.longValue()).getFileName()
                            + ", " + e.getMessage());
                    skippedCount++;
                }
            }
            return new CleanResult(deletedCount, freedBytes, skippedCount);
        }
    }

    @Override
    public void traverse(CacheEntryVisitor visitor) {
        if (visitor == null) {
            return;
        }
        List<CacheEntry> snapshot = new ArrayList<CacheEntry>();
        synchronized (ioLock) {
            long average = averageAccessCount();
            boolean active = isActiveDir(cacheDir);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDir)) {
                for (Path file : stream) {
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    String name = file.getFileName().toString();
                    boolean temporary = name.endsWith(TMP_SUFFIX);
                    boolean cacheFile = name.endsWith(CACHE_SUFFIX);
                    if (!temporary && !cacheFile) {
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
                    long blockIndex = parseBlockIndex(name, temporary ? TMP_SUFFIX : CACHE_SUFFIX);
                    if (temporary) {
                        snapshot.add(new CacheEntry(file, name, blockIndex, size,
                                mtime, mtime, mtime, 0L, average, average, true, active, false));
                    } else {
                        BlockMeta meta = blockIndex >= 0 ? blocks.get(blockIndex) : null;
                        if (meta != null) {
                            snapshot.add(new CacheEntry(file, String.valueOf(blockIndex), blockIndex,
                                    meta.fileSize, meta.cachedAtMillis, mtime,
                                    meta.lastAccessMillis, meta.accessCount, average,
                                    meta.accessCount + average, false, active, meta.openCount > 0));
                        } else {
                            String key = blockIndex >= 0 ? String.valueOf(blockIndex) : name;
                            snapshot.add(new CacheEntry(file, key, blockIndex, size,
                                    mtime, mtime, mtime, 0L, average, average, false, active, false));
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
        synchronized (ioLock) {
            if (entry == null || closed) {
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
            long blockIndex = entry.getBlockIndex();
            if (path == null && blockIndex >= 0) {
                path = blockFile(blockIndex);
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
            if (!entry.isTemporary() && blockIndex >= 0) {
                removedMeta = removeMeta(blockIndex) != null;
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
            blocks.clear();
            totalSize = 0L;
            accessCountSum = 0L;
            decrementActiveDir(dirKey(cacheDir));
            LogUtils.info("关闭文件块缓存: dir=%s", cacheDir);
        }
    }

    private BlockMeta removeMeta(long blockIndex) {
        BlockMeta meta = blocks.remove(blockIndex);
        if (meta != null) {
            totalSize = Math.max(0L, totalSize - meta.fileSize);
            accessCountSum = Math.max(0L, accessCountSum - meta.accessCount);
        }
        return meta;
    }

    private long expectedBlockSize(long blockIndex, long totalLength) {
        if (totalLength <= 0 || blockIndex < 0 || blockSize <= 0) {
            return 0L;
        }
        long firstByte;
        try {
            firstByte = Math.multiplyExact(blockIndex, blockSize);
        } catch (ArithmeticException e) {
            return 0L;
        }
        if (firstByte < 0 || firstByte >= totalLength) {
            return 0L;
        }
        long remaining = totalLength - firstByte;
        return Math.min(blockSize, remaining);
    }

    private Path blockFile(long blockIndex) {
        return cacheDir.resolve(blockIndex + CACHE_SUFFIX);
    }

    private Path tmpFile(long blockIndex) {
        return cacheDir.resolve(blockIndex + TMP_SUFFIX);
    }

    private long readValidatedBlockLength(Path file, long blockIndex, long totalLength)
            throws IOException {
        long expected = expectedBlockSize(blockIndex, totalLength);
        if (expected <= 0 || Files.size(file) != HEADER_SIZE + expected) {
            return -1L;
        }
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file)))) {
            int magic = in.readInt();
            int version = in.readInt();
            long fileTotalLength = in.readLong();
            long headerBlockIndex = in.readLong();
            int headerBlockLength = in.readInt();
            int headerBlockSize = in.readInt();
            if (magic != MAGIC || version != VERSION || fileTotalLength != totalLength
                    || headerBlockIndex != blockIndex || headerBlockLength != expected
                    || headerBlockSize != blockSize) {
                return -1L;
            }
            return expected;
        } catch (EOFException e) {
            return -1L;
        }
    }

    private void writeBlockFile(Path tmp, long blockIndex, int expected, byte[] data, int length)
            throws IOException {
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp)))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeLong(totalLength);
            out.writeLong(blockIndex);
            out.writeInt(expected);
            out.writeInt((int) blockSize);
            out.write(data, 0, length);
            out.flush();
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

    private static void skipFully(InputStream in, long count) throws IOException {
        long remaining = count;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else if (in.read() == -1) {
                throw new EOFException("缓存文件数据不足，期望跳过 " + count + " 字节");
            } else {
                remaining--;
            }
        }
    }

    private static long parseBlockIndex(String fileName, String suffix) {
        if (fileName == null || suffix == null || !fileName.endsWith(suffix)) {
            return -1L;
        }
        String number = fileName.substring(0, fileName.length() - suffix.length());
        if (number.isEmpty()) {
            return -1L;
        }
        try {
            return Long.parseLong(number);
        } catch (NumberFormatException e) {
            return -1L;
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

    private static String dirKey(Path dir) {
        return dir.toAbsolutePath().normalize().toString();
    }

    private static void incrementActiveDir(String key) {
        ACTIVE_DIRS.merge(key, 1, Integer::sum);
    }

    private static void decrementActiveDir(String key) {
        ACTIVE_DIRS.computeIfPresent(key, (k, count) -> count <= 1 ? null : count - 1);
    }

    /** 块文件元数据，由 ioLock 保护 */
    private static final class BlockMeta {

        private final long blockIndex;
        private final int dataLength;
        private final long fileSize;
        private final long cachedAtMillis;
        private final long lastModifiedMillis;
        private long lastAccessMillis;
        private long accessCount;
        private int openCount;

        private BlockMeta(long blockIndex, int dataLength, long fileSize,
                long cachedAtMillis, long lastModifiedMillis, long lastAccessMillis,
                long accessCount, int openCount) {
            this.blockIndex = blockIndex;
            this.dataLength = dataLength;
            this.fileSize = fileSize;
            this.cachedAtMillis = cachedAtMillis;
            this.lastModifiedMillis = lastModifiedMillis;
            this.lastAccessMillis = lastAccessMillis;
            this.accessCount = accessCount;
            this.openCount = openCount;
        }
    }

    /** 底层文件输入流持有者 */
    private static final class FileInputStreamHolder {

        private final java.io.FileInputStream stream;

        private FileInputStreamHolder(Path file) throws IOException {
            this.stream = new java.io.FileInputStream(file.toFile());
        }

        private void closeQuietly() {
            try {
                stream.close();
            } catch (IOException e) {
                LogUtils.warn("关闭缓存流失败: " + e.getMessage());
            }
        }
    }

    /** 关闭时递减打开计数的块输入流 */
    private final class TrackedBlockInputStream extends FilterInputStream {

        private final BlockMeta meta;
        private boolean streamClosed;

        private TrackedBlockInputStream(InputStream in, BlockMeta meta) {
            super(in);
            this.meta = meta;
        }

        @Override
        public void close() throws IOException {
            if (streamClosed) {
                return;
            }
            streamClosed = true;
            try {
                super.close();
            } finally {
                synchronized (ioLock) {
                    if (meta.openCount > 0) {
                        meta.openCount--;
                    }
                }
            }
        }
    }
}
