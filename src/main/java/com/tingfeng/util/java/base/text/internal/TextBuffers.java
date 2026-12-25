package com.tingfeng.util.java.base.text.internal;

import java.util.ArrayDeque;

/**
 * 文本处理内部 StringBuilder 有界栈式容量池。
 *
 * <p>按线程复用 StringBuilder，避免每次文本处理都分配输出缓冲区；
 * 每个线程最多保留 {@link #MAX_POOLED_PER_THREAD} 个 StringBuilder，且容量超过
 * {@link #MAX_RETAINED_CAPACITY} 的缓冲区归还时直接丢弃，防止大文本长期占用线程内存。
 * 使用栈结构支持同一线程内的嵌套借用。</p>
 */
public final class TextBuffers {

    private static final int INITIAL_CAPACITY = 512;
    private static final int MAX_RETAINED_CAPACITY = 16 * 1024;
    private static final int MAX_POOLED_PER_THREAD = 2;

    private static final ThreadLocal<ArrayDeque<StringBuilder>> BUILDERS =
            new ThreadLocal<ArrayDeque<StringBuilder>>() {
                @Override
                protected ArrayDeque<StringBuilder> initialValue() {
                    return new ArrayDeque<>(MAX_POOLED_PER_THREAD);
                }
            };

    private TextBuffers() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 借用一个已清空的 StringBuilder；池为空时创建初始容量 512 的新实例。
     *
     * @return 可写的 StringBuilder
     */
    public static StringBuilder borrowBuilder() {
        ArrayDeque<StringBuilder> pool = BUILDERS.get();
        StringBuilder builder = pool.pollFirst();
        if (builder == null) {
            return new StringBuilder(INITIAL_CAPACITY);
        }
        builder.setLength(0);
        return builder;
    }

    /**
     * 归还 StringBuilder；容量超过 16K 时直接丢弃，避免大文本长期占用线程内存。
     *
     * @param builder 要归还的 StringBuilder，可为 null
     */
    public static void releaseBuilder(StringBuilder builder) {
        if (builder == null || builder.capacity() > MAX_RETAINED_CAPACITY) {
            return;
        }
        builder.setLength(0);
        ArrayDeque<StringBuilder> pool = BUILDERS.get();
        if (pool.size() < MAX_POOLED_PER_THREAD) {
            pool.offerFirst(builder);
        }
    }

    /**
     * 将 StringBuilder 转为字符串并归还池。
     *
     * @param builder 已写入内容的 StringBuilder
     * @return 字符串结果
     */
    public static String finishBuilder(StringBuilder builder) {
        String result = builder.toString();
        releaseBuilder(builder);
        return result;
    }
}
