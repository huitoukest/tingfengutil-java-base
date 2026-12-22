package com.tingfeng.util.java.base.io.cache.store;

import java.util.Collection;

/**
 * 最近最少使用淘汰策略：优先淘汰最久未访问的缓存条目。
 *
 * @author huitoukest
 */
public final class LruEvictionPolicy implements EvictionPolicy {

    public static final LruEvictionPolicy INSTANCE = new LruEvictionPolicy();

    public LruEvictionPolicy() {
        // 允许实例化
    }

    @Override
    public CacheEntry selectVictim(Collection<CacheEntry> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        CacheEntry victim = null;
        for (CacheEntry entry : candidates) {
            if (entry == null) {
                continue;
            }
            if (victim == null || compare(entry, victim) < 0) {
                victim = entry;
            }
        }
        return victim;
    }

    private static int compare(CacheEntry left, CacheEntry right) {
        int cmp = Long.compare(left.getLastAccessMillis(), right.getLastAccessMillis());
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(left.getCachedAtMillis(), right.getCachedAtMillis());
    }
}
