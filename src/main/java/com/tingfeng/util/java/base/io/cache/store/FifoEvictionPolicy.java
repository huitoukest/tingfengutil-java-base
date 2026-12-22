package com.tingfeng.util.java.base.io.cache.store;

import java.util.Collection;
import java.util.Comparator;

/**
 * 先进先出淘汰策略：优先淘汰最早写入的缓存条目。
 *
 * @author huitoukest
 */
public final class FifoEvictionPolicy implements EvictionPolicy {

    public static final FifoEvictionPolicy INSTANCE = new FifoEvictionPolicy();

    public FifoEvictionPolicy() {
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

    private static long createdTime(CacheEntry entry) {
        long cachedAt = entry.getCachedAtMillis();
        return cachedAt > 0 ? cachedAt : entry.getLastModifiedMillis();
    }

    private static int compare(CacheEntry left, CacheEntry right) {
        int cmp = Long.compare(createdTime(left), createdTime(right));
        if (cmp != 0) {
            return cmp;
        }
        cmp = Long.compare(left.getLastAccessMillis(), right.getLastAccessMillis());
        if (cmp != 0) {
            return cmp;
        }
        String leftKey = left.getKey();
        String rightKey = right.getKey();
        if (leftKey == null && rightKey == null) {
            cmp = 0;
        } else if (leftKey == null) {
            cmp = -1;
        } else if (rightKey == null) {
            cmp = 1;
        } else {
            cmp = Comparator.nullsFirst(String::compareTo).compare(leftKey, rightKey);
        }
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(left.getBlockIndex(), right.getBlockIndex());
    }
}
