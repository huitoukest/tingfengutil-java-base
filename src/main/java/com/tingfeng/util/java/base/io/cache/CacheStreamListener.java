package com.tingfeng.util.java.base.io.cache;

/**
 * 缓存流事件监听器（可选扩展，默认全部空实现）。
 * 实现方不应抛出异常，避免影响读取主路径。
 *
 * @author huitoukest
 */
public interface CacheStreamListener {

    /** 默认空实现 */
    CacheStreamListener NOOP = new CacheStreamListener() {
    };

    /**
     * 总长探测成功
     * @param totalLength 数据总长度
     */
    default void onTotalLengthProbed(long totalLength) {
    }

    /**
     * 缓存块命中
     * @param blockIndex 块索引
     */
    default void onCacheHit(long blockIndex) {
    }

    /**
     * 缓存块未命中
     * @param blockIndex 块索引
     */
    default void onCacheMiss(long blockIndex) {
    }

    /**
     * 完整块已写入缓存
     * @param blockIndex 块索引
     * @param length 块数据长度
     */
    default void onBlockCached(long blockIndex, int length) {
    }

    /**
     * 缓存块失效/被清理
     * @param blockIndex 块索引
     * @param cause 原因（可为 null）
     */
    default void onBlockInvalidated(long blockIndex, Throwable cause) {
    }

    /**
     * 上游打开重试
     * @param start 起点
     * @param endExclusive 终点（不含，未知为 -1）
     * @param attempt 第几次尝试（从 1 开始）
     * @param cause 失败原因
     */
    default void onUpstreamRetry(long start, long endExclusive, int attempt, Throwable cause) {
    }

    /**
     * 上游读取中断后断点续传
     * @param position 续传位置
     * @param resumeCount 本次 run 内第几次续传
     * @param cause 中断原因
     */
    default void onUpstreamResume(long position, int resumeCount, Throwable cause) {
    }

    /**
     * 缓存读取失败降级上游
     * @param blockIndex 块索引
     * @param cause 原因
     */
    default void onCacheFallback(long blockIndex, Throwable cause) {
    }
}
