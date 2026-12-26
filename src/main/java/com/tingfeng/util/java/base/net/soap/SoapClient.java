package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.BodyMapper;
import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.HttpRequest;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.HttpStatusException;
import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.impl.DefaultSoapMimeCodec;
import com.tingfeng.util.java.base.net.soap.impl.MimeDecodeResult;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeRequest;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeResult;
import com.tingfeng.util.java.base.net.soap.impl.ProxyFactory;
import com.tingfeng.util.java.base.net.soap.impl.SoapMimeCodec;
import com.tingfeng.util.java.base.net.soap.impl.SoapXmlSupport;
import com.tingfeng.util.java.base.net.soap.impl.StaxSoapEnvelopeCodec;
import com.tingfeng.util.java.base.net.soap.impl.WsdlCache;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;

import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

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

    private final HttpClient httpClient;
    private final SoapVersion soapVersion;
    private final String endpoint;
    private final SoapAttachmentLimits attachmentLimits;
    private final WsdlCache wsdlCache;
    private final SoapMimeCodec mimeCodec;

    private SoapClient(Builder builder) {
        this.httpClient = builder.httpClient == null ? HttpClient.defaultClient() : builder.httpClient;
        this.soapVersion = builder.soapVersion == null ? SoapVersion.SOAP_1_2 : builder.soapVersion;
        this.endpoint = builder.endpoint;
        this.attachmentLimits = builder.attachmentLimits == null
                ? SoapAttachmentLimits.defaults() : builder.attachmentLimits;
        this.wsdlCache = new WsdlCache(this.httpClient, builder.wsdlCacheMaxEntries,
                builder.wsdlCacheTtlMillis);
        this.mimeCodec = new DefaultSoapMimeCodec();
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
        return httpClient;
    }

    /** 默认 SOAP 版本（{@link SoapVersion#SOAP_1_2}）。 */
    public SoapVersion getSoapVersion() {
        return soapVersion;
    }

    /** 默认服务端点，可为 null（此时每个 {@link SoapCall} 必须提供 endpoint）。 */
    public String getEndpoint() {
        return endpoint;
    }

    /** MIME 附件大小限制。 */
    public SoapAttachmentLimits getAttachmentLimits() {
        return attachmentLimits;
    }

    /**
     * 同步调用并物化响应：返回一次性 {@link SoapResponse}（含 Body 内部 XML 与 MTOM 附件）。
     *
     * <p>{@code SoapResponse} 可能占用临时文件，使用完毕必须调用 {@link SoapResponse#close()}；
     * 流式读取请改用 {@link #call(SoapCall, SoapPayloadMapper)}。</p>
     *
     * @throws SoapFaultException 响应含 SOAP Fault
     * @throws com.tingfeng.util.java.base.net.HttpStatusException HTTP 非 2xx 且无 SOAP Fault
     * @throws SoapException 信封/MIME 编解码或配置错误
     */
    public SoapResponse call(SoapCall call) {
        return call(call, null);
    }

    /**
     * 同步调用并流式提取 Body 内容，底层 HTTP 响应在 mapper 返回后关闭。
     *
     * <p>mapper 执行期间 {@link SoapResponseMeta#getAttachments()} 有效；返回后
     * MTOM 附件与临时文件资源由客户端自动关闭，不应跨调用保留附件引用。
     * one-way 调用仅校验 HTTP 2xx 并返回 {@code null}。</p>
     *
     * @throws SoapFaultException 响应含 SOAP Fault
     * @throws com.tingfeng.util.java.base.net.HttpStatusException HTTP 非 2xx 且无 SOAP Fault
     * @throws SoapException 信封/MIME 编解码或配置错误
     */
    public <T> T call(SoapCall call, SoapPayloadMapper<T> mapper) {
        HttpRequest request = buildRequest(call);
        SoapVersion version = resolveVersion(call);
        HttpResponse response = request.execute();
        try {
            if (call.isOneWay()) {
                checkOneWayStatus(response);
                return mapper == null ? (T) emptyResponse(response, version) : null;
            }
            return response.getBodyAs(responseMapper(mapper));
        } finally {
            response.close();
        }
    }

    /**
     * 异步调用并物化为一次性 {@link SoapResponse}（复用 net 的异步能力，不新建线程池）。
     *
     * <p>调用方负责 {@link SoapResponse#close()}；异常语义同 {@link #call(SoapCall)}，
     * 以 {@link CompletableFuture} 异常完成。</p>
     */
    public CompletableFuture<SoapResponse> callAsync(SoapCall call) {
        return callAsync(call, null);
    }

    /**
     * 异步调用并流式提取 Body 内容；异常语义与附件生命周期同 {@link #call(SoapCall, SoapPayloadMapper)}。
     */
    public <T> CompletableFuture<T> callAsync(SoapCall call, SoapPayloadMapper<T> mapper) {
        final HttpRequest request = buildRequest(call);
        final SoapVersion version = resolveVersion(call);
        final boolean oneWay = call.isOneWay();
        return request.executeAsync().thenApply(new Function<HttpResponse, T>() {
            @Override
            public T apply(HttpResponse response) {
                try {
                    if (oneWay) {
                        checkOneWayStatus(response);
                        return mapper == null ? (T) emptyResponse(response, version) : null;
                    }
                    return response.getBodyAs(responseMapper(mapper));
                } finally {
                    response.close();
                }
            }
        });
    }

    /**
     * 解析/获取（带缓存，single-flight，可选 TTL）WSDL 定义，自动识别 WSDL 1.1 / 2.0。
     *
     * @throws IllegalArgumentException {@code location} 为 null 或空串
     * @throws SoapException WSDL 获取或解析失败
     */
    public WsdlDefinition wsdl(String location) {
        if (location == null || location.trim().length() == 0) {
            throw new IllegalArgumentException("wsdl location must not be null or empty");
        }
        return wsdlCache.get(location.trim());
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
        wsdlCache.clear();
    }

    /**
     * 创建 JAXB 注解接口代理，端点取显式参数、{@code @SoapService.endpoint} 或 client 默认 endpoint。
     *
     * @throws IllegalArgumentException {@code serviceInterface} 不是接口
     * @throws SoapException JAXB 不可用或代理创建失败（JDK 9+ 需补齐 JAXB API 与运行时）
     */
    public <T> T proxy(Class<T> serviceInterface) {
        return proxy(serviceInterface, null);
    }

    /**
     * 创建 JAXB 注解接口代理并显式覆盖端点。
     *
     * @throws IllegalArgumentException {@code serviceInterface} 不是接口
     * @throws SoapException JAXB 不可用或代理创建失败（JDK 9+ 需补齐 JAXB API 与运行时）
     */
    public <T> T proxy(Class<T> serviceInterface, String endpoint) {
        if (serviceInterface == null || !serviceInterface.isInterface()) {
            throw new IllegalArgumentException("serviceInterface must not be an interface");
        }
        return ProxyFactory.create(this, serviceInterface, endpoint);
    }

    // ==================== 请求构建 ====================

    private SoapVersion resolveVersion(SoapCall call) {
        return call.getSoapVersion() == null ? soapVersion : call.getSoapVersion();
    }

    private String resolveEndpoint(SoapCall call) {
        String target = call.getEndpoint();
        if (target == null || target.trim().length() == 0) {
            target = endpoint;
        }
        if (target == null || target.trim().length() == 0) {
            throw new IllegalArgumentException("SOAP endpoint must not be null or empty");
        }
        return target.trim();
    }

    private HttpRequest buildRequest(SoapCall call) {
        if (call == null) {
            throw new IllegalArgumentException("call must not be null");
        }
        String target = resolveEndpoint(call);
        SoapVersion version = resolveVersion(call);
        String action = call.getAction();
        byte[] envelopeXml = StaxSoapEnvelopeCodec.encodeEnvelope(call, version);

        HttpRequest request = httpClient.post(target).ignoreStatus(true);
        request.headers(call.getHttpHeaders());
        if (call.hasAttachments()) {
            MimeEncodeRequest encodeRequest = new MimeEncodeRequest(envelopeXml, version, action,
                    call.getAttachments(), attachmentLimits, call.getProgressListener());
            MimeEncodeResult encoded = mimeCodec.encode(encodeRequest);
            request.body(encoded.getBody());
            request.contentType(encoded.getContentType());
        } else {
            request.body(envelopeXml);
            request.contentType(version.contentTypeWithAction(action));
        }
        if (version.isSoap11() && action != null && action.length() > 0) {
            request.header("SOAPAction", '"' + escapeSoapAction(action) + '"');
        }
        return request;
    }

    private static String escapeSoapAction(String action) {
        if (action.indexOf('\r') >= 0 || action.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("SOAPAction must not contain CR/LF");
        }
        StringBuilder sb = new StringBuilder(action.length() + 4);
        for (int i = 0; i < action.length(); i++) {
            char c = action.charAt(i);
            if (c == '\\' || c == '"') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    // ==================== 响应处理 ====================

    private static void checkOneWayStatus(HttpResponse response) {
        int status = response.getStatus();
        if (status < 200 || status >= 300) {
            throw new HttpStatusException(status, response.getHeaders(),
                    response.getMediaType(), response.getFinalUrl());
        }
    }

    private static SoapResponse emptyResponse(HttpResponse response, SoapVersion version) {
        return new SoapResponse(response.getStatus(), response.getHeaders(), version,
                Collections.<SoapHeader>emptyList(), "", Collections.<SoapAttachment>emptyList(),
                Collections.<Closeable>emptyList());
    }

    private <T> BodyMapper<T> responseMapper(final SoapPayloadMapper<T> mapper) {
        return new BodyMapper<T>() {
            @Override
            public T map(ResponseMeta meta, InputStream body) throws IOException {
                MimeDecodeResult decoded = null;
                boolean transferOwnership = false;
                try {
                    InputStream xml = body;
                    List<SoapAttachment> attachments = Collections.<SoapAttachment>emptyList();
                    List<Closeable> resources = Collections.<Closeable>emptyList();
                    if (isMultipartRelated(meta)) {
                        decoded = mimeCodec.decode(meta, body, attachmentLimits);
                        xml = new ByteArrayInputStream(decoded.getRootXml());
                        attachments = decoded.getAttachments();
                        resources = decoded.getResources();
                    }
                    final List<SoapAttachment> soapAttachments = attachments;
                    final List<Closeable> soapResources = resources;
                    T result = StaxSoapEnvelopeCodec.parseEnvelope(xml, charsetOf(meta), meta,
                            new StaxSoapEnvelopeCodec.EnvelopeConsumer<T>() {
                                @Override
                                @SuppressWarnings("unchecked")
                                public T onBody(XMLStreamReader reader, SoapVersion detected,
                                                List<SoapHeader> soapHeaders) throws Exception {
                                    if (mapper != null) {
                                        // MTOM 附件由 finally 关闭；JAXB 等 mapper 应使用默认 call 处理 MTOM 响应
                                        return mapper.map(SoapResponseMeta.from(meta, detected, soapAttachments),
                                                reader);
                                    }
                                    String payloadXml = SoapXmlSupport.captureRemainingBodyXml(reader, null);
                                    return (T) new SoapResponse(meta.getStatus(), meta.getHeaders(), detected,
                                            soapHeaders, payloadXml, soapAttachments, soapResources);
                                }
                            });
                    // 默认调用：附件与资源所有权转移给 SoapResponse，由调用方 close() 清理
                    if (mapper == null) {
                        transferOwnership = true;
                    }
                    return result;
                } finally {
                    if (decoded != null && !transferOwnership) {
                        decoded.close();
                    }
                }
            }
        };
    }

    private static Charset charsetOf(ResponseMeta meta) {
        Charset charset = meta == null ? null : meta.getCharset();
        return charset == null ? StandardCharsets.UTF_8 : charset;
    }

    private static boolean isMultipartRelated(ResponseMeta meta) {
        if (meta == null) {
            return false;
        }
        MediaType mediaType = meta.getMediaType();
        if (mediaType != null) {
            return "multipart".equalsIgnoreCase(mediaType.getType())
                    && "related".equalsIgnoreCase(mediaType.getSubtype());
        }
        String contentType = meta.getHeader("Content-Type");
        return contentType != null
                && contentType.trim().toLowerCase(Locale.ROOT).startsWith("multipart/related");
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
