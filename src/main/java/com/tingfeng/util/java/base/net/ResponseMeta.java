package com.tingfeng.util.java.base.net;

import java.nio.charset.Charset;

/**
 * 响应元信息（供 BodyMapper 等转换器使用，不持有响应体流）
 *
 * @author huitoukest
 */
public final class ResponseMeta {

    private final int status;
    private final HttpHeaders headers;
    private final MediaType mediaType;
    private final Charset charset;
    private final String finalUrl;

    public ResponseMeta(int status, HttpHeaders headers, MediaType mediaType, Charset charset,
                        String finalUrl) {
        this.status = status;
        this.headers = headers == null ? HttpHeaders.empty() : headers;
        this.mediaType = mediaType;
        this.charset = charset;
        this.finalUrl = finalUrl;
    }

    public int getStatus() {
        return status;
    }

    public HttpHeaders getHeaders() {
        return headers;
    }

    public String getHeader(String name) {
        return headers.get(name);
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public Charset getCharset() {
        return charset;
    }

    public String getFinalUrl() {
        return finalUrl;
    }
}
