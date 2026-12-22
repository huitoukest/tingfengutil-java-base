package com.tingfeng.util.java.base.net;

import java.nio.file.Path;

/**
 * 请求体落盘/缓存配置，不可变对象，通过 Builder 构造。
 *
 * 用于重试、重定向等需要重放不可重复请求体的场景：
 * 先将请求体内容捕获到内存或临时文件，再生成可重复写出的请求体。
 *
 * @author huitoukest
 */
public final class RequestSpoolConfig {

    /** 默认是否启用请求体缓存 */
    public static final boolean DEFAULT_ENABLED = false;
    /** 默认内存阈值：0 表示内容始终写入临时文件 */
    public static final long DEFAULT_MAX_MEMORY_SIZE = 0L;
    /** 默认临时目录：null 表示使用 HttpBufferConfig 的临时目录 */
    public static final Path DEFAULT_TEMP_DIRECTORY = null;

    private final boolean enabled;
    private final long maxMemorySize;
    private final Path tempDirectory;

    private RequestSpoolConfig(Builder builder) {
        this.enabled = builder.enabled;
        this.maxMemorySize = builder.maxMemorySize;
        this.tempDirectory = builder.tempDirectory;
        validate();
    }

    private void validate() {
        if (maxMemorySize < 0) {
            throw new IllegalArgumentException("maxMemorySize 不能为负数: " + maxMemorySize);
        }
    }

    /**
     * 返回默认请求体缓存配置（未启用，阈值 0，临时目录跟随缓冲配置）。
     *
     * @return 默认配置
     */
    public static RequestSpoolConfig defaults() {
        return builder().build();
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
     * 基于当前配置创建 Builder。
     *
     * @return 预填当前值的 Builder
     */
    public Builder toBuilder() {
        return builder()
                .enabled(enabled)
                .maxMemorySize(maxMemorySize)
                .tempDirectory(tempDirectory);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public long getMaxMemorySize() {
        return maxMemorySize;
    }

    public Path getTempDirectory() {
        return tempDirectory;
    }

    @Override
    public String toString() {
        return "RequestSpoolConfig{"
                + "enabled=" + enabled
                + ", maxMemorySize=" + maxMemorySize
                + ", tempDirectory=" + tempDirectory
                + '}';
    }

    /**
     * 请求体缓存配置构建器。
     */
    public static final class Builder {

        private boolean enabled = DEFAULT_ENABLED;
        private long maxMemorySize = DEFAULT_MAX_MEMORY_SIZE;
        private Path tempDirectory = DEFAULT_TEMP_DIRECTORY;

        private Builder() {
        }

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        /**
         * 设置内存缓存上限（字节），0 表示始终落临时文件。
         *
         * @param maxMemorySize 内存上限，必须 >= 0
         * @return 当前 Builder
         */
        public Builder maxMemorySize(long maxMemorySize) {
            this.maxMemorySize = maxMemorySize;
            return this;
        }

        /**
         * 设置临时目录，null 表示使用 HttpBufferConfig 的临时目录。
         *
         * @param tempDirectory 临时目录或 null
         * @return 当前 Builder
         */
        public Builder tempDirectory(Path tempDirectory) {
            this.tempDirectory = tempDirectory;
            return this;
        }

        public RequestSpoolConfig build() {
            return new RequestSpoolConfig(this);
        }
    }
}
