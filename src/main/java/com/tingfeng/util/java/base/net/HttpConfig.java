package com.tingfeng.util.java.base.net;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.net.Proxy;
import java.nio.file.Path;

/**
 * HTTP 客户端不可变总配置，通过 Builder 构造。
 *
 * @author huitoukest
 */
public final class HttpConfig {

    private final HttpTimeouts timeouts;
    private final HttpRedirectPolicy redirectPolicy;
    private final HttpTlsConfig tls;
    private final HttpBufferConfig buffer;
    private final boolean keepAlive;
    private final boolean autoDecompress;
    private final boolean ignoreStatus;
    private final Proxy proxy;
    private final RetryPolicy retryPolicy;
    private final RequestSpoolConfig requestSpoolConfig;

    private HttpConfig(Builder builder) {
        HttpTimeouts builtTimeouts = builder.timeoutsBuilder == null
                ? null : builder.timeoutsBuilder.build();
        HttpRedirectPolicy builtRedirectPolicy = builder.redirectPolicyBuilder == null
                ? null : builder.redirectPolicyBuilder.build();
        HttpTlsConfig builtTls = builder.tlsBuilder == null
                ? null : builder.tlsBuilder.build();
        HttpBufferConfig builtBuffer = builder.bufferBuilder == null
                ? null : builder.bufferBuilder.build();
        if (builtTimeouts == null) {
            throw new IllegalArgumentException("timeouts must not be null");
        }
        if (builtRedirectPolicy == null) {
            throw new IllegalArgumentException("redirectPolicy must not be null");
        }
        if (builtTls == null) {
            throw new IllegalArgumentException("tls must not be null");
        }
        if (builtBuffer == null) {
            throw new IllegalArgumentException("buffer must not be null");
        }
        this.timeouts = builtTimeouts;
        this.redirectPolicy = builtRedirectPolicy;
        this.tls = builtTls;
        this.buffer = builtBuffer;
        this.keepAlive = builder.keepAlive;
        this.autoDecompress = builder.autoDecompress;
        this.ignoreStatus = builder.ignoreStatus;
        this.proxy = builder.proxy;
        this.retryPolicy = builder.retryPolicyBuilder.build();
        this.requestSpoolConfig = builder.requestSpoolConfigBuilder.build();
    }

    /**
     * 返回全部使用默认值的 HTTP 配置。
     *
     * @return 默认 HTTP 配置
     */
    public static HttpConfig defaults() {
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
        Builder builder = new Builder();
        builder.timeoutsBuilder = timeouts.toBuilder();
        builder.redirectPolicyBuilder = redirectPolicy.toBuilder();
        builder.tlsBuilder = tls.toBuilder();
        builder.bufferBuilder = buffer.toBuilder();
        builder.keepAlive = keepAlive;
        builder.autoDecompress = autoDecompress;
        builder.ignoreStatus = ignoreStatus;
        builder.proxy = proxy;
        builder.retryPolicyBuilder = retryPolicy.toBuilder();
        builder.requestSpoolConfigBuilder = requestSpoolConfig.toBuilder();
        return builder;
    }

    public HttpTimeouts getTimeouts() {
        return timeouts;
    }

    public HttpRedirectPolicy getRedirectPolicy() {
        return redirectPolicy;
    }

    public HttpTlsConfig getTls() {
        return tls;
    }

    public HttpBufferConfig getBuffer() {
        return buffer;
    }

    public boolean isKeepAlive() {
        return keepAlive;
    }

    public boolean isAutoDecompress() {
        return autoDecompress;
    }

    public boolean isIgnoreStatus() {
        return ignoreStatus;
    }

    public Proxy getProxy() {
        return proxy;
    }

    public RetryPolicy getRetryPolicy() {
        return retryPolicy;
    }

    public RequestSpoolConfig getRequestSpoolConfig() {
        return requestSpoolConfig;
    }

    /**
     * HTTP 配置构建器，支持直接设置子配置或其便捷委托方法。
     */
    public static final class Builder {

        private HttpTimeouts.Builder timeoutsBuilder = HttpTimeouts.builder();
        private HttpRedirectPolicy.Builder redirectPolicyBuilder = HttpRedirectPolicy.builder();
        private HttpTlsConfig.Builder tlsBuilder = HttpTlsConfig.builder();
        private HttpBufferConfig.Builder bufferBuilder = HttpBufferConfig.builder();
        private boolean keepAlive = true;
        private boolean autoDecompress = true;
        private boolean ignoreStatus = false;
        private Proxy proxy;
        private RetryPolicy.Builder retryPolicyBuilder = RetryPolicy.builder();
        private RequestSpoolConfig.Builder requestSpoolConfigBuilder = RequestSpoolConfig.builder();

        private Builder() {
        }

        public Builder timeouts(HttpTimeouts timeouts) {
            if (timeouts == null) {
                throw new IllegalArgumentException("timeouts must not be null");
            }
            this.timeoutsBuilder = timeouts.toBuilder();
            return this;
        }

        public Builder redirectPolicy(HttpRedirectPolicy redirectPolicy) {
            if (redirectPolicy == null) {
                throw new IllegalArgumentException("redirectPolicy must not be null");
            }
            this.redirectPolicyBuilder = redirectPolicy.toBuilder();
            return this;
        }

        public Builder tls(HttpTlsConfig tls) {
            if (tls == null) {
                throw new IllegalArgumentException("tls must not be null");
            }
            this.tlsBuilder = tls.toBuilder();
            return this;
        }

        public Builder buffer(HttpBufferConfig buffer) {
            if (buffer == null) {
                throw new IllegalArgumentException("buffer must not be null");
            }
            this.bufferBuilder = buffer.toBuilder();
            return this;
        }

        public Builder keepAlive(boolean keepAlive) {
            this.keepAlive = keepAlive;
            return this;
        }

        public Builder autoDecompress(boolean autoDecompress) {
            this.autoDecompress = autoDecompress;
            return this;
        }

        public Builder ignoreStatus(boolean ignoreStatus) {
            this.ignoreStatus = ignoreStatus;
            return this;
        }

        public Builder proxy(Proxy proxy) {
            this.proxy = proxy;
            return this;
        }

        public Builder retryPolicy(RetryPolicy retryPolicy) {
            if (retryPolicy == null) {
                throw new IllegalArgumentException("retryPolicy must not be null");
            }
            this.retryPolicyBuilder = retryPolicy.toBuilder();
            return this;
        }

        public Builder requestSpoolConfig(RequestSpoolConfig requestSpoolConfig) {
            if (requestSpoolConfig == null) {
                throw new IllegalArgumentException("requestSpoolConfig must not be null");
            }
            this.requestSpoolConfigBuilder = requestSpoolConfig.toBuilder();
            return this;
        }

        public Builder maxAttempts(int maxAttempts) {
            this.retryPolicyBuilder.maxAttempts(maxAttempts);
            return this;
        }

        public Builder requestSpoolEnabled(boolean enabled) {
            this.requestSpoolConfigBuilder.enabled(enabled);
            return this;
        }

        public Builder connectTimeout(int connectTimeout) {
            this.timeoutsBuilder.connectTimeout(connectTimeout);
            return this;
        }

        public Builder readTimeout(int readTimeout) {
            this.timeoutsBuilder.readTimeout(readTimeout);
            return this;
        }

        public Builder callTimeout(long callTimeout) {
            this.timeoutsBuilder.callTimeout(callTimeout);
            return this;
        }

        public Builder tlsHandshakeTimeout(int tlsHandshakeTimeout) {
            this.timeoutsBuilder.tlsHandshakeTimeout(tlsHandshakeTimeout);
            return this;
        }

        public Builder writeTimeout(int writeTimeout) {
            this.timeoutsBuilder.writeTimeout(writeTimeout);
            return this;
        }

        public Builder poolAcquireTimeout(long poolAcquireTimeout) {
            this.timeoutsBuilder.poolAcquireTimeout(poolAcquireTimeout);
            return this;
        }

        public Builder followRedirects(boolean followRedirects) {
            this.redirectPolicyBuilder.followRedirects(followRedirects);
            return this;
        }

        public Builder maxRedirects(int maxRedirects) {
            this.redirectPolicyBuilder.maxRedirects(maxRedirects);
            return this;
        }

        public Builder allowHttpsToHttp(boolean allowHttpsToHttp) {
            this.redirectPolicyBuilder.allowHttpsToHttp(allowHttpsToHttp);
            return this;
        }

        public Builder stripSensitiveHeadersOnCrossOrigin(boolean stripSensitiveHeadersOnCrossOrigin) {
            this.redirectPolicyBuilder.stripSensitiveHeadersOnCrossOrigin(stripSensitiveHeadersOnCrossOrigin);
            return this;
        }

        public Builder ioBufferSize(int ioBufferSize) {
            this.bufferBuilder.ioBufferSize(ioBufferSize);
            return this;
        }

        public Builder defaultMaxMemorySize(long defaultMaxMemorySize) {
            this.bufferBuilder.defaultMaxMemorySize(defaultMaxMemorySize);
            return this;
        }

        public Builder tempDirectory(Path tempDirectory) {
            this.bufferBuilder.tempDirectory(tempDirectory);
            return this;
        }

        public Builder bodyStore(com.tingfeng.util.java.base.net.body.BodyStore bodyStore) {
            this.bufferBuilder.bodyStore(bodyStore);
            return this;
        }

        public Builder sslContext(SSLContext sslContext) {
            this.tlsBuilder.sslContext(sslContext);
            return this;
        }

        public Builder sslSocketFactory(SSLSocketFactory sslSocketFactory) {
            this.tlsBuilder.sslSocketFactory(sslSocketFactory);
            return this;
        }

        public Builder protocols(String... protocols) {
            this.tlsBuilder.protocols(protocols);
            return this;
        }

        public Builder cipherSuites(String... cipherSuites) {
            this.tlsBuilder.cipherSuites(cipherSuites);
            return this;
        }

        public Builder hostnameVerifier(HostnameVerifier hostnameVerifier) {
            this.tlsBuilder.hostnameVerifier(hostnameVerifier);
            return this;
        }

        public HttpConfig build() {
            return new HttpConfig(this);
        }
    }
}
