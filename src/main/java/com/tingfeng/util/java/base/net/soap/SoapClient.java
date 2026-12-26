package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.soap.impl.SoapEngine;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;

import java.util.concurrent.CompletableFuture;

/**
 * 可复用的 SOAP 客户端（{@link #builder()} 创建后不可变、线程安全，可并发共享）。
 *
 * <p>持有 {@link HttpClient}、默认 SOAP 版本/endpoint、{@link SoapAttachmentLimits} 与 WSDL 缓存；
 * 每次调用由不可变的 {@link SoapCall} 描述。默认版本 {@link SoapVersion#SOAP_1_2}、XML 编码 UTF-8，
 * 默认 {@code HttpClient.defaultClient()} 与 {@link SoapAttachmentLimits#defaults()}。
 * 核心默认路径仅使用 JDK 8+ 保留的 JAXP/StAX API，不依赖 JAXB 或 {@code javax.activation}。</p>
 *
 * <p>异常语义（均为非受检异常）：服务端返回 SOAP Fault 时抛 {@link SoapFaultException}（优先于 HTTP 状态码判断）；
 * HTTP 非 2xx 且无 SOAP Fault 时抛 {@link com.tingfeng.util.java.base.net.HttpStatusException}；
 * 信封编解码、MIME 超限、缺少 endpoint、WSDL 解析或配置错误抛 {@link SoapException}。
 * 使用 JAXB 代理/编解码时若 JDK 9+ 缺少 {@code javax.xml.bind}，抛 {@link SoapException} 并附带
 * 添加 {@code javax.xml.bind:jaxb-api} 与 JAXB 运行时（如 {@code org.glassfish.jaxb:jaxb-runtime}）的提示。</p>
 *
 * @author huitoukest
 */
public final class SoapClient {

    private final SoapEngine engine;

    private SoapClient(Builder builder) {
        this.engine = new SoapEngine(builder.httpClient, builder.soapVersion, builder.endpoint,
                builder.attachmentLimits, builder.wsdlCacheMaxEntries, builder.wsdlCacheTtlMillis);
    }

    /**
     * 创建非线程安全的客户端构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 返回共享的默认单例客户端（SOAP 1.2、默认 HttpClient 与默认附件限制，不可修改配置）。
     */
    public static SoapClient defaultClient() {
        return DefaultHolder.INSTANCE;
    }

    /** 底层 HTTP 客户端。 */
    public HttpClient getHttpClient() {
        return engine.getHttpClient();
    }

    /** 默认 SOAP 版本（{@link SoapVersion#SOAP_1_2}）。 */
    public SoapVersion getSoapVersion() {
        return engine.getSoapVersion();
    }

    /** 默认服务端点，可为 null（此时每个 {@link SoapCall} 必须提供 endpoint）。 */
    public String getEndpoint() {
        return engine.getEndpoint();
    }

    /** MIME 附件大小限制。 */
    public SoapAttachmentLimits getAttachmentLimits() {
        return engine.getAttachmentLimits();
    }

    /** 同步调用并物化响应（一次性 {@link SoapResponse}，含 MTOM 附件时必须 close）。 */
    public SoapResponse call(SoapCall call) {
        return engine.call(call);
    }

    /** 同步调用并流式提取 Body 内容，底层 HTTP 响应在 mapper 返回后关闭。 */
    public <T> T call(SoapCall call, SoapPayloadMapper<T> mapper) {
        return engine.call(call, mapper);
    }

    /** 异步调用并物化为一次性 {@link SoapResponse}（复用 net 的异步能力，不新建线程池）。 */
    public CompletableFuture<SoapResponse> callAsync(SoapCall call) {
        return engine.callAsync(call);
    }

    /** 异步调用并流式提取 Body 内容。 */
    public <T> CompletableFuture<T> callAsync(SoapCall call, SoapPayloadMapper<T> mapper) {
        return engine.callAsync(call, mapper);
    }

    /**
     * 解析/获取（带缓存，single-flight，可选 TTL）WSDL 定义，自动识别 WSDL 1.1 / 2.0。
     */
    public WsdlDefinition wsdl(String location) {
        return engine.wsdl(location);
    }

    /** 基于已解析的 WSDL 定义创建 WSDL 驱动客户端。 */
    public WsdlClient wsdlClient(WsdlDefinition definition) {
        return new WsdlClient(this, definition);
    }

    /** 从指定 WSDL 位置创建 WSDL 驱动客户端（使用本客户端缓存）。 */
    public WsdlClient wsdlClient(String location) {
        return new WsdlClient(this, wsdl(location));
    }

    /** 清空本客户端的 WSDL 缓存。 */
    public void clearWsdlCache() {
        engine.clearWsdlCache();
    }

    /**
     * 创建 JAXB 注解接口代理，端点取显式参数、{@code @SoapService.endpoint} 或 client 默认 endpoint。
     */
    public <T> T proxy(Class<T> serviceInterface) {
        return proxy(serviceInterface, null);
    }

    /**
     * 创建 JAXB 注解接口代理并显式覆盖端点。
     */
    public <T> T proxy(Class<T> serviceInterface, String endpoint) {
        return engine.proxy(this, serviceInterface, endpoint);
    }

    private static final class DefaultHolder {
        private static final SoapClient INSTANCE = new SoapClient(builder());
    }

    /**
     * SoapClient 构建器（非线程安全；{@link #build()} 后客户端不可变且线程安全）。
     * 默认 SOAP 1.2、UTF-8、{@code HttpClient.defaultClient()}、默认附件限制、WSDL 缓存 64 条且 TTL 为 0（不过期）。
     */
    public static final class Builder {

        private HttpClient httpClient;
        private SoapVersion soapVersion = SoapVersion.SOAP_1_2;
        private String endpoint;
        private SoapAttachmentLimits attachmentLimits = SoapAttachmentLimits.defaults();
        private int wsdlCacheMaxEntries = 64;
        private long wsdlCacheTtlMillis = 0L;

        private Builder() {
        }

        /** 设置底层 HTTP 客户端；默认 {@code HttpClient.defaultClient()}，不得为 null。 */
        public Builder httpClient(HttpClient httpClient) {
            if (httpClient == null) {
                throw new IllegalArgumentException("httpClient must not be null");
            }
            this.httpClient = httpClient;
            return this;
        }

        /** 设置默认 SOAP 版本；默认 {@link SoapVersion#SOAP_1_2}，不得为 null。 */
        public Builder soapVersion(SoapVersion soapVersion) {
            if (soapVersion == null) {
                throw new IllegalArgumentException("soapVersion must not be null");
            }
            this.soapVersion = soapVersion;
            return this;
        }

        /** 设置默认服务端点（自动 trim）；{@link SoapCall} 可覆盖。 */
        public Builder endpoint(String endpoint) {
            this.endpoint = endpoint == null ? null : endpoint.trim();
            return this;
        }

        /** 设置 MIME 附件大小限制；默认 {@link SoapAttachmentLimits#defaults()}，不得为 null。 */
        public Builder attachmentLimits(SoapAttachmentLimits attachmentLimits) {
            if (attachmentLimits == null) {
                throw new IllegalArgumentException("attachmentLimits must not be null");
            }
            this.attachmentLimits = attachmentLimits;
            return this;
        }

        /** 设置 WSDL 缓存最大条目数（默认 64），须 {@code >= 1}。 */
        public Builder wsdlCacheMaxEntries(int wsdlCacheMaxEntries) {
            if (wsdlCacheMaxEntries < 1) {
                throw new IllegalArgumentException("wsdlCacheMaxEntries must be >= 1");
            }
            this.wsdlCacheMaxEntries = wsdlCacheMaxEntries;
            return this;
        }

        /** 设置 WSDL 缓存 TTL（毫秒，默认 0 表示不过期），须 {@code >= 0}。 */
        public Builder wsdlCacheTtlMillis(long wsdlCacheTtlMillis) {
            if (wsdlCacheTtlMillis < 0) {
                throw new IllegalArgumentException("wsdlCacheTtlMillis must be >= 0");
            }
            this.wsdlCacheTtlMillis = wsdlCacheTtlMillis;
            return this;
        }

        /** 构建不可变且线程安全的 {@link SoapClient}。 */
        public SoapClient build() {
            return new SoapClient(this);
        }
    }
}
