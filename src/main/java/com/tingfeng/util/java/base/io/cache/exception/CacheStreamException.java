package com.tingfeng.util.java.base.io.cache.exception;

/**
 * 缓存流工具异常基类：继承标准 IOException，并携带缓存流上下文信息。
 *
 * @author huitoukest
 */
public class CacheStreamException extends java.io.IOException {

    private static final long serialVersionUID = 1L;

    private final String cacheKey;
    private final Long rangeStart;
    private final Long rangeEndExclusive;
    private final Long position;
    private final Long blockIndex;

    /**
     * 创建异常
     * @param message 异常信息
     */
    public CacheStreamException(String message) {
        this(message, null, null, null, null, null, null);
    }

    /**
     * 创建异常
     * @param message 异常信息
     * @param cause 原因
     */
    public CacheStreamException(String message, Throwable cause) {
        this(message, cause, null, null, null, null, null);
    }

    /**
     * 创建带上下文信息的异常
     * @param message 异常信息
     * @param cause 原因
     * @param cacheKey 缓存标识
     * @param rangeStart 区间起点（含）
     * @param rangeEndExclusive 区间终点（不含）
     * @param position 当前读取位置
     * @param blockIndex 块索引
     */
    public CacheStreamException(String message, Throwable cause, String cacheKey,
            Long rangeStart, Long rangeEndExclusive, Long position, Long blockIndex) {
        super(message, cause);
        this.cacheKey = cacheKey;
        this.rangeStart = rangeStart;
        this.rangeEndExclusive = rangeEndExclusive;
        this.position = position;
        this.blockIndex = blockIndex;
    }

    public String getCacheKey() {
        return cacheKey;
    }

    public Long getRangeStart() {
        return rangeStart;
    }

    public Long getRangeEndExclusive() {
        return rangeEndExclusive;
    }

    public Long getPosition() {
        return position;
    }

    public Long getBlockIndex() {
        return blockIndex;
    }
}
