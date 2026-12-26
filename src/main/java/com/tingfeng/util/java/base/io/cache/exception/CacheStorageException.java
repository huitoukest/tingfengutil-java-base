package com.tingfeng.util.java.base.io.cache.exception;

/**
 * 缓存存储层异常（初始化/遍历/删除等失败）。
 *
 * @author huitoukest
 */
public class CacheStorageException extends CacheStreamException {

    private static final long serialVersionUID = 1L;

    public CacheStorageException(String message) {
        super(message);
    }

    public CacheStorageException(String message, Throwable cause) {
        super(message, cause);
    }

    public CacheStorageException(String message, Throwable cause, String cacheKey,
            Long rangeStart, Long rangeEndExclusive, Long position, Long blockIndex) {
        super(message, cause, cacheKey, rangeStart, rangeEndExclusive, position, blockIndex);
    }
}
