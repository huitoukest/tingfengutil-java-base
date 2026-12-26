package com.tingfeng.util.java.base.io.cache.exception;

/**
 * 请求区间越界/不合法异常。
 *
 * @author huitoukest
 */
public class RangeOutOfBoundsException extends CacheStreamException {

    private static final long serialVersionUID = 1L;

    public RangeOutOfBoundsException(String message) {
        super(message);
    }

    public RangeOutOfBoundsException(String message, Throwable cause) {
        super(message, cause);
    }

    public RangeOutOfBoundsException(String message, Throwable cause, String cacheKey,
            Long rangeStart, Long rangeEndExclusive, Long position, Long blockIndex) {
        super(message, cause, cacheKey, rangeStart, rangeEndExclusive, position, blockIndex);
    }
}
