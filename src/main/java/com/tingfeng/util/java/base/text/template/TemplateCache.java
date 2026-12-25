package com.tingfeng.util.java.base.text.template;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 一次性模板渲染入口使用的有界编译缓存。
 *
 * <p>只缓存编译后的不可变 {@link StringTemplate}，按模板文本与分隔符做 key；
 * 读取命中走无锁 CHM，未命中时在锁内二次检查并执行 FIFO 淘汰，保证并发下
 * 条目数严格有界。超长模板不进入缓存，避免少数字符串长期占用内存。</p>
 */
public final class TemplateCache {

    private static final int MAX_ENTRIES = 256;
    private static final int MAX_CACHED_TEMPLATE_CHARS = 16 * 1024;
    private static final Object LOCK = new Object();

    private static final ConcurrentHashMap<Key, StringTemplate> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<Key> EVICTION_QUEUE = new ConcurrentLinkedQueue<>();

    private TemplateCache() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 获取或编译模板；命中走无锁 CHM，未命中在锁内二次检查并按 FIFO 淘汰，
     * 超过 16K 字符的模板不进入缓存。
     *
     * @param startFlag 开始标记；null/空串使用默认值
     * @param endFlag   结束标记；null/空串使用默认值
     * @param content   模板内容，不能为 null
     * @return 编译后的不可变模板
     */
    public static StringTemplate getOrCompile(String startFlag, String endFlag, String content) {
        Objects.requireNonNull(content, "content");
        String start = TemplateParser.normalizeStartFlag(startFlag);
        String end = TemplateParser.normalizeEndFlag(endFlag);
        Key key = new Key(start, end, content);
        StringTemplate template = CACHE.get(key);
        if (template != null) {
            return template;
        }
        StringTemplate compiled = StringTemplate.compile(start, end, content);
        if (content.length() > MAX_CACHED_TEMPLATE_CHARS) {
            return compiled;
        }
        synchronized (LOCK) {
            StringTemplate existing = CACHE.get(key);
            if (existing != null) {
                return existing;
            }
            while (CACHE.size() >= MAX_ENTRIES) {
                Key victim = EVICTION_QUEUE.poll();
                if (victim == null) {
                    break;
                }
                CACHE.remove(victim);
            }
            CACHE.put(key, compiled);
            EVICTION_QUEUE.offer(key);
        }
        return compiled;
    }

    /**
     * 清空编译缓存（主要用于测试或显式释放缓存引用）。
     */
    public static void clear() {
        synchronized (LOCK) {
            CACHE.clear();
            EVICTION_QUEUE.clear();
        }
    }

    /**
     * 当前缓存条目数。
     *
     * @return 缓存条目数量
     */
    public static int size() {
        return CACHE.size();
    }

    private static final class Key {
        final String startFlag;
        final String endFlag;
        final String content;

        Key(String startFlag, String endFlag, String content) {
            this.startFlag = startFlag;
            this.endFlag = endFlag;
            this.content = content;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            Key key = (Key) o;
            return startFlag.equals(key.startFlag)
                    && endFlag.equals(key.endFlag)
                    && content.equals(key.content);
        }

        @Override
        public int hashCode() {
            int result = startFlag.hashCode();
            result = 31 * result + endFlag.hashCode();
            result = 31 * result + content.hashCode();
            return result;
        }
    }
}
