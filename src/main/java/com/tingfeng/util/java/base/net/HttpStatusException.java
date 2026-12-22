package com.tingfeng.util.java.base.net;

/**
 * 非 2xx HTTP 状态异常
 *
 * 默认调用 body 数据处理方法时触发；可在请求/配置上设置 ignoreStatus(true) 跳过校验以读取错误响应体。
 *
 * @author huitoukest
 */
public class HttpStatusException extends HttpException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final HttpHeaders headers;
    private final MediaType mediaType;
    private final String finalUrl;

    public HttpStatusException(int status, HttpHeaders headers, MediaType mediaType, String finalUrl) {
        this(status, headers, mediaType, finalUrl, "unexpected HTTP status: " + status);
    }

    public HttpStatusException(int status, HttpHeaders headers, MediaType mediaType, String finalUrl,
                               String message) {
        super(message);
        this.status = status;
        this.headers = headers;
        this.mediaType = mediaType;
        this.finalUrl = finalUrl;
    }

    public int getStatus() {
        return status;
    }

    public HttpHeaders getHeaders() {
        return headers;
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public String getFinalUrl() {
        return finalUrl;
    }
}
