package com.tingfeng.util.java.base.io.cache.store;

import java.util.Collection;

/**
 * 缓存淘汰策略：从候选集合中选出待淘汰的条目。
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface EvictionPolicy {

    /**
     * 选择淘汰对象。
     *
     * @param candidates 候选缓存条目集合
     * @return 被选中的条目，无候选时返回 null
     */
    CacheEntry selectVictim(Collection<CacheEntry> candidates);
}
