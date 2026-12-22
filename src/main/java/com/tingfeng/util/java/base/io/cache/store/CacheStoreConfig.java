package com.tingfeng.util.java.base.io.cache.store;

import java.util.concurrent.TimeUnit;

/**
 * 缓存存储配置，不可变对象，通过 builder 构建。
 *
 * @author huitoukest
 */
public final class CacheStoreConfig {

    /** 默认最大容量，32GB */
    public static final long DEFAULT_MAX_SIZE_BYTES = 32L * 1024 * 1024 * 1024;

    /** 默认正式缓存存活时间，2 小时 */
    public static final long DEFAULT_CACHE_TTL_MILLIS = TimeUnit.HOURS.toMillis(2);

    /** 默认临时文件存活时间，5 分钟 */
    public static final long DEFAULT_TMP_TTL_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private final long maxSizeBytes;
    private final EvictionPolicy evictionPolicy;
    private final long cacheTtlMillis;
    private final long tmpTtlMillis;
    private final boolean skipActiveOnClean;

    private CacheStoreConfig(Builder builder) {
        this.maxSizeBytes = builder.maxSizeBytes;
        this.evictionPolicy = builder.evictionPolicy;
        this.cacheTtlMillis = builder.cacheTtlMillis;
        this.tmpTtlMillis = builder.tmpTtlMillis;
        this.skipActiveOnClean = builder.skipActiveOnClean;
    }

    /**
     * 返回默认配置实例。
     *
     * @return 默认配置
     */
    public static CacheStoreConfig defaults() {
        return builder().build();
    }

    /**
     * 创建配置构建器。
     *
     * @return 构建器
     */
    public static Builder builder() {
        return new Builder();
    }

    public long getMaxSizeBytes() {
        return maxSizeBytes;
    }

    public EvictionPolicy getEvictionPolicy() {
        return evictionPolicy;
    }

    public long getCacheTtlMillis() {
        return cacheTtlMillis;
    }

    public long getTmpTtlMillis() {
        return tmpTtlMillis;
    }

    public boolean isSkipActiveOnClean() {
        return skipActiveOnClean;
    }

    /**
     * 缓存存储配置构建器，默认值与 defaults() 一致。
     */
    public static final class Builder {

        private long maxSizeBytes = DEFAULT_MAX_SIZE_BYTES;
        private EvictionPolicy evictionPolicy = FifoEvictionPolicy.INSTANCE;
        private long cacheTtlMillis = DEFAULT_CACHE_TTL_MILLIS;
        private long tmpTtlMillis = DEFAULT_TMP_TTL_MILLIS;
        private boolean skipActiveOnClean = true;

        public Builder maxSizeBytes(long maxSizeBytes) {
            if (maxSizeBytes < 0) {
                throw new IllegalArgumentException("maxSizeBytes must be >= 0");
            }
            this.maxSizeBytes = maxSizeBytes;
            return this;
        }

        public Builder evictionPolicy(EvictionPolicy evictionPolicy) {
            if (evictionPolicy == null) {
                throw new IllegalArgumentException("evictionPolicy must not be null");
            }
            this.evictionPolicy = evictionPolicy;
            return this;
        }

        public Builder cacheTtlMillis(long cacheTtlMillis) {
            if (cacheTtlMillis < 0) {
                throw new IllegalArgumentException("cacheTtlMillis must be >= 0");
            }
            this.cacheTtlMillis = cacheTtlMillis;
            return this;
        }

        public Builder tmpTtlMillis(long tmpTtlMillis) {
            if (tmpTtlMillis < 0) {
                throw new IllegalArgumentException("tmpTtlMillis must be >= 0");
            }
            this.tmpTtlMillis = tmpTtlMillis;
            return this;
        }

        public Builder skipActiveOnClean(boolean skipActiveOnClean) {
            this.skipActiveOnClean = skipActiveOnClean;
            return this;
        }

        /**
         * 构建不可变配置。
         *
         * @return 配置实例
         */
        public CacheStoreConfig build() {
            return new CacheStoreConfig(this);
        }
    }
}
