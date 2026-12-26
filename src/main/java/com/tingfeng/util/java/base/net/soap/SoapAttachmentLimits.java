package com.tingfeng.util.java.base.net.soap;

/**
 * MIME 附件与消息大小限制（不可变、线程安全），由 {@link SoapClient} 在 MIME 编解码时使用。
 *
 * <p>防止畸形或超大 MIME 消息消耗过多内存/磁盘；编解码时超过任一上限会抛出 {@link SoapException}。
 * 通过 {@link #builder()} 定制，所有限值须 {@code >= 1}，否则 {@link Builder#build()} 抛 {@link IllegalArgumentException}。</p>
 *
 * @author huitoukest
 */
public final class SoapAttachmentLimits {

    /** 默认最大 MIME 部件数：1000。 */
    public static final int DEFAULT_MAX_PARTS = 1000;
    /** 默认单部件最大字节数：100 MiB。 */
    public static final long DEFAULT_MAX_PART_BYTES = 100L * 1024 * 1024;
    /** 默认整条 MIME 消息最大字节数：256 MiB。 */
    public static final long DEFAULT_MAX_TOTAL_BYTES = 256L * 1024 * 1024;
    /** 默认 MIME 部件头最大字节数：64 KiB。 */
    public static final int DEFAULT_MAX_HEADER_BYTES = 64 * 1024;
    /** 默认 MTOM 根 XML 部件最大字节数：16 MiB。 */
    public static final long DEFAULT_MAX_ROOT_XML_BYTES = 16L * 1024 * 1024;

    private final int maxParts;
    private final long maxPartBytes;
    private final long maxTotalBytes;
    private final int maxHeaderBytes;
    private final long maxRootXmlBytes;

    private SoapAttachmentLimits(Builder builder) {
        if (builder.maxParts < 1) {
            throw new IllegalArgumentException("maxParts must be >= 1");
        }
        if (builder.maxPartBytes < 1 || builder.maxTotalBytes < 1 || builder.maxRootXmlBytes < 1) {
            throw new IllegalArgumentException("byte limits must be >= 1");
        }
        if (builder.maxHeaderBytes < 1) {
            throw new IllegalArgumentException("maxHeaderBytes must be >= 1");
        }
        this.maxParts = builder.maxParts;
        this.maxPartBytes = builder.maxPartBytes;
        this.maxTotalBytes = builder.maxTotalBytes;
        this.maxHeaderBytes = builder.maxHeaderBytes;
        this.maxRootXmlBytes = builder.maxRootXmlBytes;
    }

    /**
     * 返回全部使用默认限值的实例。
     */
    public static SoapAttachmentLimits defaults() {
        return builder().build();
    }

    /**
     * 创建非线程安全的构建器，初值为各项 {@code DEFAULT_*}。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 仅覆盖部件数、单部件字节数与总字节数，其余限值取默认值。
     *
     * @throws IllegalArgumentException 任一参数 {@code < 1}
     */
    public static SoapAttachmentLimits of(int maxParts, long maxPartBytes, long maxTotalBytes) {
        return builder().maxParts(maxParts).maxPartBytes(maxPartBytes).maxTotalBytes(maxTotalBytes).build();
    }

    /**
     * 最大 MIME 部件数（含根 XML 部件），默认 {@link #DEFAULT_MAX_PARTS}。
     */
    public int getMaxParts() {
        return maxParts;
    }

    /**
     * 单个 MIME 部件解码后的最大字节数，默认 {@link #DEFAULT_MAX_PART_BYTES}。
     */
    public long getMaxPartBytes() {
        return maxPartBytes;
    }

    /**
     * 整条 MIME 消息的最大字节数，默认 {@link #DEFAULT_MAX_TOTAL_BYTES}。
     */
    public long getMaxTotalBytes() {
        return maxTotalBytes;
    }

    /**
     * 单个 MIME 部件头的最大字节数，默认 {@link #DEFAULT_MAX_HEADER_BYTES}。
     */
    public int getMaxHeaderBytes() {
        return maxHeaderBytes;
    }

    /**
     * MTOM 根 XML 部件的最大字节数，默认 {@link #DEFAULT_MAX_ROOT_XML_BYTES}。
     */
    public long getMaxRootXmlBytes() {
        return maxRootXmlBytes;
    }

    /**
     * 限值构建器（非线程安全，单次配置使用）；{@link #build()} 校验所有限值 {@code >= 1}。
     */
    public static final class Builder {
        private int maxParts = DEFAULT_MAX_PARTS;
        private long maxPartBytes = DEFAULT_MAX_PART_BYTES;
        private long maxTotalBytes = DEFAULT_MAX_TOTAL_BYTES;
        private int maxHeaderBytes = DEFAULT_MAX_HEADER_BYTES;
        private long maxRootXmlBytes = DEFAULT_MAX_ROOT_XML_BYTES;

        private Builder() {
        }

        /** 设置最大 MIME 部件数，须 {@code >= 1}（构建时校验）。 */
        public Builder maxParts(int maxParts) {
            this.maxParts = maxParts;
            return this;
        }

        /** 设置单部件最大字节数，须 {@code >= 1}（构建时校验）。 */
        public Builder maxPartBytes(long maxPartBytes) {
            this.maxPartBytes = maxPartBytes;
            return this;
        }

        /** 设置整条消息最大字节数，须 {@code >= 1}（构建时校验）。 */
        public Builder maxTotalBytes(long maxTotalBytes) {
            this.maxTotalBytes = maxTotalBytes;
            return this;
        }

        /** 设置 MIME 部件头最大字节数，须 {@code >= 1}（构建时校验）。 */
        public Builder maxHeaderBytes(int maxHeaderBytes) {
            this.maxHeaderBytes = maxHeaderBytes;
            return this;
        }

        /** 设置 MTOM 根 XML 部件最大字节数，须 {@code >= 1}（构建时校验）。 */
        public Builder maxRootXmlBytes(long maxRootXmlBytes) {
            this.maxRootXmlBytes = maxRootXmlBytes;
            return this;
        }

        /**
         * 构建不可变限值实例。
         *
         * @throws IllegalArgumentException 任一限值 {@code < 1}
         */
        public SoapAttachmentLimits build() {
            return new SoapAttachmentLimits(this);
        }
    }
}
