package com.tingfeng.util.java.base.io.cache.store;

import java.io.Closeable;

/**
 * 通用缓存存储抽象，所有方法不抛受检异常。
 *
 * @author huitoukest
 */
public interface CacheStore extends Closeable {

    /**
     * 返回存储配置。
     *
     * @return 配置
     */
    CacheStoreConfig getConfig();

    /**
     * 返回当前缓存占用的总字节数。
     *
     * @return 已用字节数
     */
    long size();

    /**
     * 返回当前有效缓存条目数量。
     *
     * @return 条目数
     */
    int entryCount();

    /**
     * 遍历当前缓存条目快照。
     *
     * @param visitor 访问器
     */
    void traverse(CacheEntryVisitor visitor);

    /**
     * 删除指定缓存条目。
     *
     * @param entry 缓存条目
     * @return 是否删除成功
     */
    boolean deleteEntry(CacheEntry entry);

    /**
     * 清空全部缓存条目。
     */
    default void clear() {
        traverse(entry -> deleteEntry(entry));
    }

    /**
     * 如超出容量限制则按淘汰策略淘汰条目。
     *
     * @return 实际淘汰的条目数
     */
    default int evictIfNeeded() {
        return CacheCleaner.evictIfNeeded(this);
    }

    @Override
    void close();
}
