package com.tingfeng.util.java.base.net;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * HTTP TLS/SSL 配置，不可变对象，通过 Builder 构造。
 * 所有字段均可为 null，表示使用 JDK 默认行为。
 *
 * @author huitoukest
 */
public final class HttpTlsConfig {

    private static final Map<SSLContext, SSLSocketFactory> CONTEXT_FACTORY_CACHE =
            Collections.synchronizedMap(new WeakHashMap<SSLContext, SSLSocketFactory>());

    private final SSLContext sslContext;
    private final SSLSocketFactory sslSocketFactory;
    private final String[] protocols;
    private final String[] cipherSuites;
    private final HostnameVerifier hostnameVerifier;

    private HttpTlsConfig(Builder builder) {
        this.sslContext = builder.sslContext;
        this.sslSocketFactory = builder.sslSocketFactory;
        this.protocols = copyArray(builder.protocols);
        this.cipherSuites = copyArray(builder.cipherSuites);
        this.hostnameVerifier = builder.hostnameVerifier;
    }

    /**
     * 数组为 null 或空时统一存为 null，否则克隆保存。
     */
    private static String[] copyArray(String[] source) {
        if (source == null || source.length == 0) {
            return null;
        }
        return source.clone();
    }

    /**
     * 返回全部使用 JDK 默认行为的 TLS 配置。
     *
     * @return 默认 TLS 配置
     */
    public static HttpTlsConfig defaults() {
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
                .sslContext(sslContext)
                .sslSocketFactory(sslSocketFactory)
                .protocols(protocols)
                .cipherSuites(cipherSuites)
                .hostnameVerifier(hostnameVerifier);
    }

    public SSLContext getSslContext() {
        return sslContext;
    }

    public SSLSocketFactory getSslSocketFactory() {
        return sslSocketFactory;
    }

    /**
     * 解析实际使用的 SSLSocketFactory：优先显式 sslSocketFactory，否则使用按 SSLContext 缓存的工厂
     * （SSLContext.getSocketFactory() 每次调用可能返回新实例，缓存以保证 JDK keep-alive 复用）
     */
    public SSLSocketFactory resolveSocketFactory() {
        if (sslSocketFactory != null) {
            return sslSocketFactory;
        }
        if (sslContext == null) {
            return null;
        }
        synchronized (CONTEXT_FACTORY_CACHE) {
            SSLSocketFactory factory = CONTEXT_FACTORY_CACHE.get(sslContext);
            if (factory == null) {
                factory = sslContext.getSocketFactory();
                CONTEXT_FACTORY_CACHE.put(sslContext, factory);
            }
            return factory;
        }
    }

    /**
     * 获取 TLS 协议列表副本，未设置时返回 null。
     *
     * @return 协议数组副本或 null
     */
    public String[] getProtocols() {
        return protocols == null ? null : protocols.clone();
    }

    /**
     * 获取加密套件列表副本，未设置时返回 null。
     *
     * @return 加密套件数组副本或 null
     */
    public String[] getCipherSuites() {
        return cipherSuites == null ? null : cipherSuites.clone();
    }

    public HostnameVerifier getHostnameVerifier() {
        return hostnameVerifier;
    }

    /**
     * HTTP TLS 配置构建器。
     */
    public static final class Builder {

        private SSLContext sslContext;
        private SSLSocketFactory sslSocketFactory;
        private String[] protocols;
        private String[] cipherSuites;
        private HostnameVerifier hostnameVerifier;

        private Builder() {
        }

        public Builder sslContext(SSLContext sslContext) {
            this.sslContext = sslContext;
            return this;
        }

        public Builder sslSocketFactory(SSLSocketFactory sslSocketFactory) {
            this.sslSocketFactory = sslSocketFactory;
            return this;
        }

        public Builder protocols(String... protocols) {
            this.protocols = copyArray(protocols);
            return this;
        }

        public Builder cipherSuites(String... cipherSuites) {
            this.cipherSuites = copyArray(cipherSuites);
            return this;
        }

        public Builder hostnameVerifier(HostnameVerifier hostnameVerifier) {
            this.hostnameVerifier = hostnameVerifier;
            return this;
        }

        public HttpTlsConfig build() {
            return new HttpTlsConfig(this);
        }
    }
}
