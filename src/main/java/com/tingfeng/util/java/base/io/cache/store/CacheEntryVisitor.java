package com.tingfeng.util.java.base.io.cache.store;

/**
 * 缓存条目访问器。
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface CacheEntryVisitor {

    /**
     * 访问单个缓存条目。
     *
     * @param entry 缓存条目快照
     */
    void visit(CacheEntry entry);
}
