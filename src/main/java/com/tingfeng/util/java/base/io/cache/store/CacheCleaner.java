package com.tingfeng.util.java.base.io.cache.store;

import java.util.ArrayList;
import java.util.List;

/**
 * 缓存清理与容量淘汰工具类。
 *
 * @author huitoukest
 */
public final class CacheCleaner {

    /** 单次淘汰循环的最大迭代次数，防止死循环 */
    private static final int MAX_EVICT_LOOP = 100000;

    private CacheCleaner() {
        // 工具类禁止实例化
    }

    /**
     * 按 TTL 清理过期缓存条目。
     *
     * @param store 缓存存储
     * @return 清理结果
     */
    public static CleanResult clean(CacheStore store) {
        if (store == null) {
            return CleanResult.empty();
        }
        List<CacheEntry> entries = collect(store);
        CacheStoreConfig config = store.getConfig();
        boolean skipActive = config != null && config.isSkipActiveOnClean();
        long cacheTtl = config == null ? 0L : config.getCacheTtlMillis();
        long tmpTtl = config == null ? 0L : config.getTmpTtlMillis();
        long now = System.currentTimeMillis();
        int deletedCount = 0;
        long freedBytes = 0L;
        int skippedCount = 0;
        for (CacheEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (skipActive && entry.isActive()) {
                skippedCount++;
                continue;
            }
            if (entry.isInUse()) {
                skippedCount++;
                continue;
            }
            long ttl = entry.isTemporary() ? tmpTtl : cacheTtl;
            if (ttl <= 0 || now - entry.getLastModifiedMillis() <= ttl) {
                continue;
            }
            if (store.deleteEntry(entry)) {
                deletedCount++;
                freedBytes += entry.getSize();
            } else {
                skippedCount++;
            }
        }
        return new CleanResult(deletedCount, freedBytes, skippedCount);
    }

    /**
     * 无条件删除全部缓存条目，不跳过活跃或正在使用的条目。
     *
     * @param store 缓存存储
     * @return 清理结果
     */
    public static CleanResult cleanAll(CacheStore store) {
        if (store == null) {
            return CleanResult.empty();
        }
        List<CacheEntry> entries = collect(store);
        int deletedCount = 0;
        long freedBytes = 0L;
        int skippedCount = 0;
        for (CacheEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (store.deleteEntry(entry)) {
                deletedCount++;
                freedBytes += entry.getSize();
            } else {
                skippedCount++;
            }
        }
        return new CleanResult(deletedCount, freedBytes, skippedCount);
    }

    /**
     * 容量超出上限时按配置的淘汰策略循环淘汰条目。
     *
     * @param store 缓存存储
     * @return 实际淘汰数量
     */
    public static int evictIfNeeded(CacheStore store) {
        if (store == null) {
            return 0;
        }
        CacheStoreConfig config = store.getConfig();
        if (config == null || config.getMaxSizeBytes() <= 0) {
            return 0;
        }
        long maxSize = config.getMaxSizeBytes();
        if (store.size() <= maxSize) {
            return 0;
        }
        EvictionPolicy policy = config.getEvictionPolicy();
        if (policy == null) {
            return 0;
        }
        int limit = Math.min(Math.max(store.entryCount() + 100, 100), MAX_EVICT_LOOP);
        int evicted = 0;
        for (int i = 0; i < limit && store.size() > maxSize; i++) {
            List<CacheEntry> candidates = new ArrayList<CacheEntry>();
            for (CacheEntry entry : collect(store)) {
                if (entry != null && !entry.isTemporary() && !entry.isInUse()) {
                    candidates.add(entry);
                }
            }
            if (candidates.isEmpty()) {
                break;
            }
            CacheEntry victim = policy.selectVictim(candidates);
            if (victim == null || !store.deleteEntry(victim)) {
                break;
            }
            evicted++;
        }
        return evicted;
    }

    private static List<CacheEntry> collect(CacheStore store) {
        List<CacheEntry> entries = new ArrayList<CacheEntry>();
        try {
            store.traverse(entries::add);
        } catch (RuntimeException e) {
            com.tingfeng.util.java.base.support.log.LogUtils.warn("遍历缓存条目失败: " + e.getMessage());
        }
        return entries;
    }
}
