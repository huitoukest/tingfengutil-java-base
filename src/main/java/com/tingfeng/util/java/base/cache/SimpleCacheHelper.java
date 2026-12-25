package com.tingfeng.util.java.base.cache;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于访问频率的简单缓存实现（无锁热点并发版）
 *
 * 特性：
 * - 核心存储使用 ConcurrentHashMap，get / 过期清理 / 已有 key 更新均无锁
 * - 每个 entry 用 AtomicLong 维护权重，容量满时 get 命中累加权重
 * - 仅新 key 插入与容量驱逐在 evictionLock 内串行，避免并发插入导致容量超限
 * - 驱逐按「权重最小优先，权重相同按插入 sequence 最小（FIFO）」选择 victim
 *
 * @param <K> 键类型
 * @param <V> 值类型
 */
public class SimpleCacheHelper<K, V> {
    private final int maxSize;
    private final AtomicInteger currentSize = new AtomicInteger(0);

    /**
     * 主缓存 Map：key → 缓存条目
     */
    private final ConcurrentHashMap<K, CacheEntry<V>> map;

    /**
     * 仅用于新 key 插入与驱逐的串行化锁，get / 更新 / 过期清理不获取该锁
     */
    private final Object evictionLock = new Object();

    /**
     * 插入顺序号，用于权重相同时的 FIFO 驱逐
     */
    private final AtomicLong sequenceGenerator = new AtomicLong(0);

    public SimpleCacheHelper(int maxSize) {
        this.maxSize = maxSize;
        this.map = new ConcurrentHashMap<>();
    }

    /**
     * 缓存条目：value / expireTime 为 volatile 保证并发可见性，weight 原子递增
     */
    private static class CacheEntry<V> {
        volatile V value;
        volatile long expireTime;
        final AtomicLong weight;
        final long sequence;

        CacheEntry(V value, long expireTime, long weight, long sequence) {
            this.value = value;
            this.expireTime = expireTime;
            this.weight = new AtomicLong(weight);
            this.sequence = sequence;
        }
    }

    /**
     * 从缓存中取值，容量已满且命中时权重 +1
     *
     * 惰性删除：获取时发现已过期的 entry 会立即移除并返回 null
     *
     * @param key 键
     * @return 值，不存在或已过期则返回 null
     */
    public V get(K key) {
        if (key == null) {
            throw new IllegalArgumentException("key cannot be null");
        }
        CacheEntry<V> entry = map.get(key);
        if (entry == null) {
            return null;
        }
        long expireTime = entry.expireTime;
        if (expireTime > 0 && System.currentTimeMillis() > expireTime) {
            if (map.remove(key, entry)) {
                currentSize.decrementAndGet();
            }
            return null;
        }
        V value = entry.value;
        if (currentSize.get() >= maxSize) {
            entry.weight.incrementAndGet();
        }
        return value;
    }

    /**
     * 设置缓存值（永不过期）
     *
     * @param key   键
     * @param value 值
     */
    public void set(K key, V value) {
        set(key, value, 0);
    }

    /**
     * 设置缓存值并指定过期时间
     *
     * @param key             键
     * @param value           值
     * @param expireTimeMillis 过期时间戳（毫秒），0 表示不过期
     */
    public void set(K key, V value, long expireTimeMillis) {
        if (key == null) {
            throw new IllegalArgumentException("key cannot be null");
        }
        CacheEntry<V> existing = map.get(key);
        if (existing != null) {
            updateExisting(existing, value, expireTimeMillis);
            return;
        }
        synchronized (evictionLock) {
            existing = map.get(key);
            if (existing != null) {
                updateExisting(existing, value, expireTimeMillis);
                return;
            }
            // 新成员初始权重 = 当前最小权重 + 1（空 map 时 min = 0 → 初始权重 1）
            long minWeight = 0;
            for (CacheEntry<V> entry : map.values()) {
                long weight = entry.weight.get();
                if (weight < minWeight) {
                    minWeight = weight;
                }
            }
            CacheEntry<V> newEntry = new CacheEntry<>(
                    value, expireTimeMillis, minWeight + 1, sequenceGenerator.incrementAndGet());
            map.put(key, newEntry);
            currentSize.incrementAndGet();

            // 容量超限时驱逐：权重最小优先，权重相同按 sequence 最小（FIFO）
            while (map.size() > maxSize) {
                CacheEntry<V> victim = null;
                K victimKey = null;
                long victimWeight = Long.MAX_VALUE;
                long victimSequence = Long.MAX_VALUE;
                for (Map.Entry<K, CacheEntry<V>> candidate : map.entrySet()) {
                    if (candidate.getValue() == newEntry) {
                        // 新插入成员优先保留，除非它是唯一候选
                        continue;
                    }
                    CacheEntry<V> entry = candidate.getValue();
                    long weight = entry.weight.get();
                    long sequence = entry.sequence;
                    if (weight < victimWeight || (weight == victimWeight && sequence < victimSequence)) {
                        victimWeight = weight;
                        victimSequence = sequence;
                        victim = entry;
                        victimKey = candidate.getKey();
                    }
                }
                if (victim == null) {
                    for (Map.Entry<K, CacheEntry<V>> candidate : map.entrySet()) {
                        if (candidate.getValue() == newEntry) {
                            victim = newEntry;
                            victimKey = candidate.getKey();
                            break;
                        }
                    }
                }
                if (victim == null || !map.remove(victimKey, victim)) {
                    break;
                }
                currentSize.decrementAndGet();
            }
            // 校准 currentSize，避免与无锁过期删除并发时产生累积漂移
            currentSize.set(map.size());
        }
    }

    private void updateExisting(CacheEntry<V> entry, V value, long expireTimeMillis) {
        entry.value = value;
        entry.expireTime = expireTimeMillis;
        entry.weight.incrementAndGet();
    }

    /**
     * 主动清理所有已过期的 entry
     *
     * @return 清理的 entry 数量
     */
    public int cleanExpired() {
        int cleanedCount = 0;
        long now = System.currentTimeMillis();
        for (Map.Entry<K, CacheEntry<V>> candidate : map.entrySet()) {
            CacheEntry<V> entry = candidate.getValue();
            long expireTime = entry.expireTime;
            if (expireTime > 0 && now > expireTime) {
                if (map.remove(candidate.getKey(), entry)) {
                    currentSize.decrementAndGet();
                    cleanedCount++;
                }
            }
        }
        return cleanedCount;
    }

    /**
     * 是否包含键
     */
    public boolean containsKey(K key) {
        if (key == null) {
            throw new IllegalArgumentException("key cannot be null");
        }
        return map.containsKey(key);
    }

    /**
     * 返回当前缓存的所有键集合（复制一份，避免外部修改）
     */
    public Set<K> keySet() {
        return new HashSet<>(map.keySet());
    }

    public int size() {
        return currentSize.get();
    }

    public int getMaxSize() {
        return maxSize;
    }

    /**
     * 批量获取缓存值
     *
     * 边界条件：
     * - keys 为 null/空：返回空 Map
     * - 内部元素过期：自动过滤（不返回）
     *
     * @param keys 键集合
     * @return 存在的键值对Map（不包含过期/不存在的键）
     */
    public Map<K, V> getAll(Collection<K> keys) {
        if (keys == null || keys.isEmpty()) {
            return new HashMap<>();
        }
        Map<K, V> result = new HashMap<>();
        for (K key : keys) {
            V value = get(key);
            if (value != null) {
                result.put(key, value);
            }
        }
        return result;
    }

    /**
     * 批量插入缓存值（永不过期）
     *
     * 边界条件：
     * - map 为 null/空：NOP
     *
     * @param map 键值对Map
     */
    public void putAll(Map<K, V> map) {
        if (map == null || map.isEmpty()) {
            return;
        }
        for (Map.Entry<K, V> entry : map.entrySet()) {
            set(entry.getKey(), entry.getValue());
        }
    }
}
