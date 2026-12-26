package com.tingfeng.util.java.base.io.cache.exception;

/**
 * 上游数据读取中断/提前结束/续传耗尽异常。
 *
 * @author huitoukest
 */
public class UpstreamStreamException extends CacheStreamException {

    private static final long serialVersionUID = 1L;

    public UpstreamStreamException(String message) {
        super(message);
    }

    public UpstreamStreamException(String message, Throwable cause) {
        super(message, cause);
    }

    public UpstreamStreamException(String message, Throwable cause, String cacheKey,
            Long rangeStart, Long rangeEndExclusive, Long position, Long blockIndex) {
        super(message, cause, cacheKey, rangeStart, rangeEndExclusive, position, blockIndex);
    }
}
