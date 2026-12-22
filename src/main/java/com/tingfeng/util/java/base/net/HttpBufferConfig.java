package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.body.BodyStore;
import com.tingfeng.util.java.base.net.body.DefaultBodyStore;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * HTTP 缓冲区与临时文件配置，不可变对象，通过 Builder 构造。
 *
 * @author huitoukest
 */
public final class HttpBufferConfig {

    /** 默认 IO 缓冲区大小：8KB */
    public static final int DEFAULT_IO_BUFFER_SIZE = 8192;
    /** 默认响应体内存缓存上限：10MiB */
    public static final long DEFAULT_MAX_MEMORY_SIZE = 10L * 1024 * 1024;

    private final int ioBufferSize;
    private final long defaultMaxMemorySize;
    private final Path tempDirectory;
    private final BodyStore bodyStore;

    private HttpBufferConfig(Builder builder) {
        this.ioBufferSize = builder.ioBufferSize;
        this.defaultMaxMemorySize = builder.defaultMaxMemorySize;
        this.tempDirectory = builder.tempDirectory == null
                ? resolveDefaultTempDirectory() : builder.tempDirectory;
        this.bodyStore = builder.bodyStore == null ? DefaultBodyStore.INSTANCE : builder.bodyStore;
        validate();
    }

    private void validate() {
        if (ioBufferSize <= 0) {
            throw new IllegalArgumentException("ioBufferSize 必须大于 0: " + ioBufferSize);
        }
        if (defaultMaxMemorySize < 0) {
            throw new IllegalArgumentException("defaultMaxMemorySize 不能为负数: " + defaultMaxMemorySize);
        }
        if (bodyStore == null) {
            throw new IllegalArgumentException("bodyStore 不能为 null");
        }
    }

    /**
     * 解析系统默认临时目录；系统属性为空或空白时回退到当前目录。
     *
     * @return 默认临时目录路径
     */
    private static Path resolveDefaultTempDirectory() {
        String property = System.getProperty("java.io.tmpdir");
        if (property == null || property.trim().isEmpty()) {
            return Paths.get(".");
        }
        return Paths.get(property);
    }

    /**
     * 返回默认缓冲配置。
     *
     * @return 默认缓冲配置
     */
    public static HttpBufferConfig defaults() {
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
                .ioBufferSize(ioBufferSize)
                .defaultMaxMemorySize(defaultMaxMemorySize)
                .tempDirectory(tempDirectory)
                .bodyStore(bodyStore);
    }

    public int getIoBufferSize() {
        return ioBufferSize;
    }

    public long getDefaultMaxMemorySize() {
        return defaultMaxMemorySize;
    }

    public Path getTempDirectory() {
        return tempDirectory;
    }

    public BodyStore getBodyStore() {
        return bodyStore;
    }

    /**
     * HTTP 缓冲配置构建器。
     */
    public static final class Builder {

        private int ioBufferSize = DEFAULT_IO_BUFFER_SIZE;
        private long defaultMaxMemorySize = DEFAULT_MAX_MEMORY_SIZE;
        private Path tempDirectory;
        private BodyStore bodyStore = DefaultBodyStore.INSTANCE;

        private Builder() {
        }

        public Builder ioBufferSize(int ioBufferSize) {
            this.ioBufferSize = ioBufferSize;
            return this;
        }

        public Builder defaultMaxMemorySize(long defaultMaxMemorySize) {
            this.defaultMaxMemorySize = defaultMaxMemorySize;
            return this;
        }

        /**
         * 设置临时目录，传 null 表示构建时使用系统默认临时目录。
         *
         * @param tempDirectory 临时目录或 null
         * @return 当前 Builder
         */
        public Builder tempDirectory(Path tempDirectory) {
            this.tempDirectory = tempDirectory;
            return this;
        }

        public Builder bodyStore(BodyStore bodyStore) {
            if (bodyStore == null) {
                throw new IllegalArgumentException("bodyStore 不能为 null");
            }
            this.bodyStore = bodyStore;
            return this;
        }

        public HttpBufferConfig build() {
            return new HttpBufferConfig(this);
        }
    }
}
