package com.tingfeng.util.java.base.net;

/**
 * HTTP 超时配置，不可变对象，通过 Builder 构造。
 * 所有超时值单位为毫秒，0 表示不限制/使用传输默认值。
 *
 * @author huitoukest
 */
public final class HttpTimeouts {

    /** 默认连接超时：10 秒 */
    public static final int DEFAULT_CONNECT_TIMEOUT = 10000;
    /** 默认读取超时：60 秒 */
    public static final int DEFAULT_READ_TIMEOUT = 60000;
    /** 默认总调用超时：0（不限制） */
    public static final long DEFAULT_CALL_TIMEOUT = 0L;
    /** 默认 TLS 握手超时：0（沿用读取超时） */
    public static final int DEFAULT_TLS_HANDSHAKE_TIMEOUT = 0;
    /** 默认写超时：0（由 callTimeout/传输默认约束） */
    public static final int DEFAULT_WRITE_TIMEOUT = 0;
    /** 默认连接池获取超时：0（使用连接池配置默认值） */
    public static final long DEFAULT_POOL_ACQUIRE_TIMEOUT = 0L;

    private final int connectTimeout;
    private final int readTimeout;
    private final long callTimeout;
    private final int tlsHandshakeTimeout;
    private final int writeTimeout;
    private final long poolAcquireTimeout;

    private HttpTimeouts(Builder builder) {
        this.connectTimeout = builder.connectTimeout;
        this.readTimeout = builder.readTimeout;
        this.callTimeout = builder.callTimeout;
        this.tlsHandshakeTimeout = builder.tlsHandshakeTimeout;
        this.writeTimeout = builder.writeTimeout;
        this.poolAcquireTimeout = builder.poolAcquireTimeout;
        validate();
    }

    private void validate() {
        if (connectTimeout < 0) {
            throw new IllegalArgumentException("connectTimeout 不能为负数: " + connectTimeout);
        }
        if (readTimeout < 0) {
            throw new IllegalArgumentException("readTimeout 不能为负数: " + readTimeout);
        }
        if (callTimeout < 0) {
            throw new IllegalArgumentException("callTimeout 不能为负数: " + callTimeout);
        }
        if (tlsHandshakeTimeout < 0) {
            throw new IllegalArgumentException("tlsHandshakeTimeout 不能为负数: " + tlsHandshakeTimeout);
        }
        if (writeTimeout < 0) {
            throw new IllegalArgumentException("writeTimeout 不能为负数: " + writeTimeout);
        }
        if (poolAcquireTimeout < 0) {
            throw new IllegalArgumentException("poolAcquireTimeout 不能为负数: " + poolAcquireTimeout);
        }
    }

    /**
     * 返回默认超时配置。
     *
     * @return 默认超时配置
     */
    public static HttpTimeouts defaults() {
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
                .connectTimeout(connectTimeout)
                .readTimeout(readTimeout)
                .callTimeout(callTimeout)
                .tlsHandshakeTimeout(tlsHandshakeTimeout)
                .writeTimeout(writeTimeout)
                .poolAcquireTimeout(poolAcquireTimeout);
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    public long getCallTimeout() {
        return callTimeout;
    }

    public int getTlsHandshakeTimeout() {
        return tlsHandshakeTimeout;
    }

    public int getWriteTimeout() {
        return writeTimeout;
    }

    public long getPoolAcquireTimeout() {
        return poolAcquireTimeout;
    }

    /**
     * HTTP 超时配置构建器。
     */
    public static final class Builder {

        private int connectTimeout = DEFAULT_CONNECT_TIMEOUT;
        private int readTimeout = DEFAULT_READ_TIMEOUT;
        private long callTimeout = DEFAULT_CALL_TIMEOUT;
        private int tlsHandshakeTimeout = DEFAULT_TLS_HANDSHAKE_TIMEOUT;
        private int writeTimeout = DEFAULT_WRITE_TIMEOUT;
        private long poolAcquireTimeout = DEFAULT_POOL_ACQUIRE_TIMEOUT;

        private Builder() {
        }

        public Builder connectTimeout(int connectTimeout) {
            this.connectTimeout = connectTimeout;
            return this;
        }

        public Builder readTimeout(int readTimeout) {
            this.readTimeout = readTimeout;
            return this;
        }

        public Builder callTimeout(long callTimeout) {
            this.callTimeout = callTimeout;
            return this;
        }

        public Builder tlsHandshakeTimeout(int tlsHandshakeTimeout) {
            this.tlsHandshakeTimeout = tlsHandshakeTimeout;
            return this;
        }

        public Builder writeTimeout(int writeTimeout) {
            this.writeTimeout = writeTimeout;
            return this;
        }

        public Builder poolAcquireTimeout(long poolAcquireTimeout) {
            this.poolAcquireTimeout = poolAcquireTimeout;
            return this;
        }

        public HttpTimeouts build() {
            return new HttpTimeouts(this);
        }
    }
}
