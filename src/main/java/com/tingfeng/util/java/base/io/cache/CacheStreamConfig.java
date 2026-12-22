package com.tingfeng.util.java.base.io.cache;

import com.tingfeng.util.java.base.io.cache.store.CacheStoreConfig;
import com.tingfeng.util.java.base.io.cache.store.FileBlockCache;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 缓存流不可变配置，通过 Builder 构造。
 *
 * @author huitoukest
 */
public final class CacheStreamConfig {

    /** 默认缓存块大小：512KB */
    public static final long DEFAULT_BLOCK_SIZE = 512L * 1024L;
    /** 默认网络读取缓冲：64KB */
    public static final int DEFAULT_NETWORK_BUFFER_SIZE = 64 * 1024;
    /** 默认单次连续拉取上限：8MB */
    public static final long DEFAULT_MAX_RUN_BYTES = 8L * 1024 * 1024;
    /** 默认打开上游段最大尝试次数 */
    public static final int DEFAULT_MAX_OPEN_ATTEMPTS = 2;
    /** 默认打开上游段重试间隔（毫秒） */
    public static final long DEFAULT_RETRY_DELAY_MILLIS = 500L;
    /** 默认单次 run 内最大断点续传次数 */
    public static final int DEFAULT_MAX_RESUMES_PER_RUN = 32;
    /** 默认连续无进展中断次数上限 */
    public static final int DEFAULT_MAX_ZERO_PROGRESS_RETRIES = 2;
    /** 默认总长探测退避基数（毫秒） */
    public static final long DEFAULT_PROBE_COOLDOWN_MILLIS = 3000L;
    /** 默认总长探测退避上限（毫秒） */
    public static final long DEFAULT_PROBE_MAX_COOLDOWN_MILLIS = 30000L;

    private final Path cacheDir;
    private final String cacheKey;
    private final long blockSize;
    private final int networkBufferSize;
    private final long maxRunBytes;
    private final int maxOpenAttempts;
    private final long retryDelayMillis;
    private final int maxResumesPerRun;
    private final int maxZeroProgressRetries;
    private final long probeCooldownMillis;
    private final long probeMaxCooldownMillis;
    private final boolean cacheEnabled;
    private final CacheStoreConfig storeConfig;
    private final CacheStreamListener listener;

    private CacheStreamConfig(Builder builder) {
        if (builder.cacheDir == null) {
            throw new IllegalArgumentException("cacheDir must not be null");
        }
        if (builder.storeConfig == null) {
            throw new IllegalArgumentException("storeConfig must not be null");
        }
        if (builder.listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        this.cacheDir = builder.cacheDir;
        this.cacheKey = builder.cacheKey;
        this.blockSize = builder.blockSize;
        this.networkBufferSize = builder.networkBufferSize;
        this.maxRunBytes = builder.maxRunBytes;
        this.maxOpenAttempts = builder.maxOpenAttempts;
        this.retryDelayMillis = builder.retryDelayMillis;
        this.maxResumesPerRun = builder.maxResumesPerRun;
        this.maxZeroProgressRetries = builder.maxZeroProgressRetries;
        this.probeCooldownMillis = builder.probeCooldownMillis;
        this.probeMaxCooldownMillis = builder.probeMaxCooldownMillis;
        this.cacheEnabled = builder.cacheEnabled;
        this.storeConfig = builder.storeConfig;
        this.listener = builder.listener;
        validate();
    }

    private void validate() {
        if (blockSize <= 0 || blockSize > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("blockSize 必须大于 0 且不超过 Integer.MAX_VALUE: " + blockSize);
        }
        if (networkBufferSize <= 0) {
            throw new IllegalArgumentException("networkBufferSize 必须大于 0: " + networkBufferSize);
        }
        if (maxRunBytes <= 0) {
            throw new IllegalArgumentException("maxRunBytes 必须大于 0: " + maxRunBytes);
        }
        if (maxOpenAttempts < 1) {
            throw new IllegalArgumentException("maxOpenAttempts 必须大于等于 1: " + maxOpenAttempts);
        }
        if (retryDelayMillis < 0) {
            throw new IllegalArgumentException("retryDelayMillis 不能为负数: " + retryDelayMillis);
        }
        if (maxResumesPerRun < 0) {
            throw new IllegalArgumentException("maxResumesPerRun 不能为负数: " + maxResumesPerRun);
        }
        if (maxZeroProgressRetries < 1) {
            throw new IllegalArgumentException("maxZeroProgressRetries 必须大于等于 1: "
                    + maxZeroProgressRetries);
        }
        if (probeCooldownMillis < 0) {
            throw new IllegalArgumentException("probeCooldownMillis 不能为负数: " + probeCooldownMillis);
        }
        if (probeMaxCooldownMillis < probeCooldownMillis) {
            throw new IllegalArgumentException("probeMaxCooldownMillis 不能小于 probeCooldownMillis: "
                    + probeMaxCooldownMillis + " < " + probeCooldownMillis);
        }
        long maxSizeBytes = storeConfig.getMaxSizeBytes();
        long minRequired = blockSize + FileBlockCache.HEADER_SIZE;
        if (maxSizeBytes > 0 && maxSizeBytes < minRequired) {
            throw new IllegalArgumentException("storeConfig.maxSizeBytes 过小: " + maxSizeBytes
                    + " < " + minRequired);
        }
    }

    /**
     * 返回使用系统临时目录的默认配置。
     *
     * @return 默认配置
     */
    public static CacheStreamConfig defaults() {
        return builder()
                .cacheDir(Paths.get(System.getProperty("java.io.tmpdir"), "tingfeng-cache"))
                .build();
    }

    /**
     * 创建 Builder。
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 解析当前缓存目录：cacheKey 非空时在 cacheDir 下追加一级子目录。
     *
     * @return 缓存目录路径
     */
    public Path resolveCacheDir() {
        return cacheKey != null && !cacheKey.isEmpty() ? cacheDir.resolve(cacheKey) : cacheDir;
    }

    public Path getCacheDir() {
        return cacheDir;
    }

    public String getCacheKey() {
        return cacheKey;
    }

    public long getBlockSize() {
        return blockSize;
    }

    public int getNetworkBufferSize() {
        return networkBufferSize;
    }

    public long getMaxRunBytes() {
        return maxRunBytes;
    }

    public int getMaxOpenAttempts() {
        return maxOpenAttempts;
    }

    public long getRetryDelayMillis() {
        return retryDelayMillis;
    }

    public int getMaxResumesPerRun() {
        return maxResumesPerRun;
    }

    public int getMaxZeroProgressRetries() {
        return maxZeroProgressRetries;
    }

    public long getProbeCooldownMillis() {
        return probeCooldownMillis;
    }

    public long getProbeMaxCooldownMillis() {
        return probeMaxCooldownMillis;
    }

    public boolean isCacheEnabled() {
        return cacheEnabled;
    }

    public CacheStoreConfig getStoreConfig() {
        return storeConfig;
    }

    public CacheStreamListener getListener() {
        return listener;
    }

    /**
     * 缓存流配置构建器。
     */
    public static final class Builder {

        private Path cacheDir;
        private String cacheKey;
        private long blockSize = DEFAULT_BLOCK_SIZE;
        private int networkBufferSize = DEFAULT_NETWORK_BUFFER_SIZE;
        private long maxRunBytes = DEFAULT_MAX_RUN_BYTES;
        private int maxOpenAttempts = DEFAULT_MAX_OPEN_ATTEMPTS;
        private long retryDelayMillis = DEFAULT_RETRY_DELAY_MILLIS;
        private int maxResumesPerRun = DEFAULT_MAX_RESUMES_PER_RUN;
        private int maxZeroProgressRetries = DEFAULT_MAX_ZERO_PROGRESS_RETRIES;
        private long probeCooldownMillis = DEFAULT_PROBE_COOLDOWN_MILLIS;
        private long probeMaxCooldownMillis = DEFAULT_PROBE_MAX_COOLDOWN_MILLIS;
        private boolean cacheEnabled = true;
        private CacheStoreConfig storeConfig = CacheStoreConfig.defaults();
        private CacheStreamListener listener = CacheStreamListener.NOOP;

        private Builder() {
        }

        public Builder cacheDir(Path cacheDir) {
            this.cacheDir = cacheDir;
            return this;
        }

        public Builder cacheKey(String cacheKey) {
            this.cacheKey = cacheKey;
            return this;
        }

        public Builder blockSize(long blockSize) {
            this.blockSize = blockSize;
            return this;
        }

        public Builder networkBufferSize(int networkBufferSize) {
            this.networkBufferSize = networkBufferSize;
            return this;
        }

        public Builder maxRunBytes(long maxRunBytes) {
            this.maxRunBytes = maxRunBytes;
            return this;
        }

        public Builder maxOpenAttempts(int maxOpenAttempts) {
            this.maxOpenAttempts = maxOpenAttempts;
            return this;
        }

        public Builder retryDelayMillis(long retryDelayMillis) {
            this.retryDelayMillis = retryDelayMillis;
            return this;
        }

        public Builder maxResumesPerRun(int maxResumesPerRun) {
            this.maxResumesPerRun = maxResumesPerRun;
            return this;
        }

        public Builder maxZeroProgressRetries(int maxZeroProgressRetries) {
            this.maxZeroProgressRetries = maxZeroProgressRetries;
            return this;
        }

        public Builder probeCooldownMillis(long probeCooldownMillis) {
            this.probeCooldownMillis = probeCooldownMillis;
            return this;
        }

        public Builder probeMaxCooldownMillis(long probeMaxCooldownMillis) {
            this.probeMaxCooldownMillis = probeMaxCooldownMillis;
            return this;
        }

        public Builder cacheEnabled(boolean cacheEnabled) {
            this.cacheEnabled = cacheEnabled;
            return this;
        }

        public Builder storeConfig(CacheStoreConfig storeConfig) {
            this.storeConfig = storeConfig;
            return this;
        }

        public Builder listener(CacheStreamListener listener) {
            this.listener = listener;
            return this;
        }

        public CacheStreamConfig build() {
            return new CacheStreamConfig(this);
        }
    }
}
