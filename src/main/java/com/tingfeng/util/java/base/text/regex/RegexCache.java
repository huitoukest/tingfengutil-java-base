package com.tingfeng.util.java.base.text.regex;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Pattern;

/**
 * 有界、线程安全的 Pattern 缓存。
 *
 * <p>缓存键包含正则表达式与 flags。默认 flags=0 场景使用字符串 key 的无锁命中的
 * CHM；未命中时在锁内二次检查并执行 FIFO 淘汰，保证并发下容量严格有界。
 * 带 flags 场景统一放入一个受同一上限约束的缓存，避免 flags 维度无限增长。</p>
 */
public final class RegexCache {

    private static final int MAX_ENTRIES = 512;
    private static final Object DEFAULT_LOCK = new Object();
    private static final Object FLAGS_LOCK = new Object();

    private static final ConcurrentHashMap<String, Pattern> DEFAULT_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<String> DEFAULT_QUEUE = new ConcurrentLinkedQueue<>();

    private static final ConcurrentHashMap<FlagKey, Pattern> FLAGS_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<FlagKey> FLAGS_QUEUE = new ConcurrentLinkedQueue<>();

    private RegexCache() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 按正则与 flags 获取缓存 Pattern；命中走无锁 CHM，未命中在锁内二次检查并 FIFO 淘汰。
     *
     * @param regex 正则表达式，不能为 null
     * @param flags Pattern 编译标志
     * @return 编译后的 Pattern
     * @throws IllegalArgumentException regex 为 null
     */
    public static Pattern get(String regex, int flags) {
        if (regex == null) {
            throw new IllegalArgumentException("regex must not be null");
        }
        if (flags == 0) {
            Pattern pattern = DEFAULT_CACHE.get(regex);
            if (pattern != null) {
                return pattern;
            }
            Pattern compiled = Pattern.compile(regex);
            synchronized (DEFAULT_LOCK) {
                Pattern existing = DEFAULT_CACHE.get(regex);
                if (existing != null) {
                    return existing;
                }
                while (DEFAULT_CACHE.size() >= MAX_ENTRIES) {
                    String victim = DEFAULT_QUEUE.poll();
                    if (victim == null) {
                        break;
                    }
                    DEFAULT_CACHE.remove(victim);
                }
                DEFAULT_CACHE.put(regex, compiled);
                DEFAULT_QUEUE.offer(regex);
            }
            return compiled;
        }
        FlagKey key = new FlagKey(regex, flags);
        Pattern pattern = FLAGS_CACHE.get(key);
        if (pattern != null) {
            return pattern;
        }
        Pattern compiled = Pattern.compile(regex, flags);
        synchronized (FLAGS_LOCK) {
            Pattern existing = FLAGS_CACHE.get(key);
            if (existing != null) {
                return existing;
            }
            while (FLAGS_CACHE.size() >= MAX_ENTRIES) {
                FlagKey victim = FLAGS_QUEUE.poll();
                if (victim == null) {
                    break;
                }
                FLAGS_CACHE.remove(victim);
            }
            FLAGS_CACHE.put(key, compiled);
            FLAGS_QUEUE.offer(key);
        }
        return compiled;
    }

    /**
     * 当前缓存条目总数（默认缓存 + flags 缓存）。
     *
     * @return 缓存条目数
     */
    public static int size() {
        return DEFAULT_CACHE.size() + FLAGS_CACHE.size();
    }

    private static final class FlagKey {
        final String regex;
        final int flags;

        FlagKey(String regex, int flags) {
            this.regex = regex;
            this.flags = flags;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof FlagKey)) {
                return false;
            }
            FlagKey other = (FlagKey) o;
            return flags == other.flags && regex.equals(other.regex);
        }

        @Override
        public int hashCode() {
            return 31 * regex.hashCode() + flags;
        }
    }
}
