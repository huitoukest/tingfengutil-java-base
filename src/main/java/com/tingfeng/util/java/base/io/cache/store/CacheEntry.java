package com.tingfeng.util.java.base.io.cache.store;

import java.nio.file.Path;

/**
 * 缓存条目的不可变元数据快照。
 *
 * @author huitoukest
 */
public final class CacheEntry {

    private final Path path;
    private final String key;
    private final long blockIndex;
    private final long size;
    private final long cachedAtMillis;
    private final long lastModifiedMillis;
    private final long lastAccessMillis;
    private final long accessCount;
    private final long averageAccessCount;
    private final long computedAccessCount;
    private final boolean temporary;
    private final boolean active;
    private final boolean inUse;

    /**
     * 创建缓存条目。
     *
     * @param path 缓存文件路径
     * @param key 缓存键
     * @param blockIndex 块索引，非块缓存为 -1
     * @param size 文件字节数
     * @param cachedAtMillis 写入缓存的时间戳
     * @param lastModifiedMillis 文件最后修改时间戳
     * @param lastAccessMillis 最后访问时间戳
     * @param accessCount 实际访问次数
     * @param averageAccessCount 平均访问次数
     * @param computedAccessCount 用于 LFU 淘汰计算的访问次数
     * @param temporary 是否为临时文件
     * @param active 目录是否处于活跃状态
     * @param inUse 是否正在被读取使用
     */
    public CacheEntry(Path path, String key, long blockIndex, long size,
            long cachedAtMillis, long lastModifiedMillis, long lastAccessMillis,
            long accessCount, long averageAccessCount, long computedAccessCount,
            boolean temporary, boolean active, boolean inUse) {
        this.path = path;
        this.key = key;
        this.blockIndex = blockIndex;
        this.size = size;
        this.cachedAtMillis = cachedAtMillis;
        this.lastModifiedMillis = lastModifiedMillis;
        this.lastAccessMillis = lastAccessMillis;
        this.accessCount = accessCount;
        this.averageAccessCount = averageAccessCount;
        this.computedAccessCount = computedAccessCount;
        this.temporary = temporary;
        this.active = active;
        this.inUse = inUse;
    }

    public Path getPath() {
        return path;
    }

    public String getKey() {
        return key;
    }

    public long getBlockIndex() {
        return blockIndex;
    }

    public long getSize() {
        return size;
    }

    public long getCachedAtMillis() {
        return cachedAtMillis;
    }

    public long getLastModifiedMillis() {
        return lastModifiedMillis;
    }

    public long getLastAccessMillis() {
        return lastAccessMillis;
    }

    public long getAccessCount() {
        return accessCount;
    }

    public long getAverageAccessCount() {
        return averageAccessCount;
    }

    public long getComputedAccessCount() {
        return computedAccessCount;
    }

    public boolean isTemporary() {
        return temporary;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isInUse() {
        return inUse;
    }
}
