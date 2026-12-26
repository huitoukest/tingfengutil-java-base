package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.BodyMapper;
import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpRequest;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.HttpStatusException;
import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapPayloadMapper;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.SoapResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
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
 * SOAP 客户端核心引擎（内部实现，封装请求构建、MIME/信封编解码、WSDL 缓存与代理创建）。
 *
 * <p>由公开门面 {@link SoapClient} 持有并委托调用，属于 {@code net.soap.impl} 内部实现细节。</p>
 */
public final class SoapEngine {

    private final HttpClient httpClient;
    private final SoapVersion soapVersion;
    private final String endpoint;
    private final SoapAttachmentLimits attachmentLimits;
    private final WsdlCache wsdlCache;
    private final SoapMimeCodec mimeCodec;

    public SoapEngine(HttpClient httpClient, SoapVersion soapVersion, String endpoint,
                      SoapAttachmentLimits attachmentLimits,
                      int wsdlCacheMaxEntries, long wsdlCacheTtlMillis) {
        this.httpClient = httpClient == null ? HttpClient.defaultClient() : httpClient;
        this.soapVersion = soapVersion == null ? SoapVersion.SOAP_1_2 : soapVersion;
        this.endpoint = endpoint;
        this.attachmentLimits = attachmentLimits == null
                ? SoapAttachmentLimits.defaults() : attachmentLimits;
        this.wsdlCache = new WsdlCache(this.httpClient, wsdlCacheMaxEntries, wsdlCacheTtlMillis);
        this.mimeCodec = new DefaultSoapMimeCodec();
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    public SoapVersion getSoapVersion() {
        return soapVersion;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public SoapAttachmentLimits getAttachmentLimits() {
        return attachmentLimits;
    }

    public SoapResponse call(SoapCall call) {
        return call(call, null);
    }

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

    public CompletableFuture<SoapResponse> callAsync(SoapCall call) {
        return callAsync(call, null);
    }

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

    public WsdlDefinition wsdl(String location) {
        if (location == null || location.trim().length() == 0) {
            throw new IllegalArgumentException("wsdl location must not be null or empty");
        }
        return wsdlCache.get(location.trim());
    }

    public void clearWsdlCache() {
        wsdlCache.clear();
    }

    public <T> T proxy(SoapClient client, Class<T> serviceInterface, String endpoint) {
        if (serviceInterface == null || !serviceInterface.isInterface()) {
            throw new IllegalArgumentException("serviceInterface must not be an interface");
        }
        return ProxyFactory.create(client, serviceInterface, endpoint);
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
}
