package com.tingfeng.util.java.base.io.cache.store;

import java.util.Collection;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 随机淘汰策略：从候选集合中随机选择一个条目。
 *
 * @author huitoukest
 */
public final class RandomEvictionPolicy implements EvictionPolicy {

    public static final RandomEvictionPolicy INSTANCE = new RandomEvictionPolicy();

    public RandomEvictionPolicy() {
        // 允许实例化
    }

    @Override
    public CacheEntry selectVictim(Collection<CacheEntry> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        int index = ThreadLocalRandom.current().nextInt(candidates.size());
        for (CacheEntry entry : candidates) {
            if (index == 0) {
                return entry;
            }
            index--;
        }
        return null;
    }
}
