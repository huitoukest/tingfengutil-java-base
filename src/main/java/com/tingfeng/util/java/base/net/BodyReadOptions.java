package com.tingfeng.util.java.base.net;

import java.nio.file.Path;

/**
 * 响应体读取选项，不可变对象，通过 Builder 构造。
 *
 * @author huitoukest
 */
public final class BodyReadOptions {

    private final boolean async;
    private final long maxMemorySize;
    private final Path tempDirectory;

    private BodyReadOptions(Builder builder) {
        this.async = builder.async;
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
     * 返回默认读取选项：同步读取、内存上限 10MiB、临时目录由调用方解析。
     *
     * @return 默认读取选项
     */
    public static BodyReadOptions defaults() {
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
                .async(async)
                .maxMemorySize(maxMemorySize)
                .tempDirectory(tempDirectory);
    }

    public boolean isAsync() {
        return async;
    }

    public long getMaxMemorySize() {
        return maxMemorySize;
    }

    /**
     * 获取临时目录覆盖值，null 表示使用 HttpResponse 所持有配置的默认临时目录。
     *
     * @return 临时目录或 null
     */
    public Path getTempDirectory() {
        return tempDirectory;
    }

    /**
     * 响应体读取选项构建器。
     */
    public static final class Builder {

        private boolean async = false;
        private long maxMemorySize = HttpBufferConfig.DEFAULT_MAX_MEMORY_SIZE;
        private Path tempDirectory;

        private Builder() {
        }

        public Builder async(boolean async) {
            this.async = async;
            return this;
        }

        public Builder maxMemorySize(long maxMemorySize) {
            this.maxMemorySize = maxMemorySize;
            return this;
        }

        public Builder tempDirectory(Path tempDirectory) {
            this.tempDirectory = tempDirectory;
            return this;
        }

        public BodyReadOptions build() {
            return new BodyReadOptions(this);
        }
    }
}
