package com.tingfeng.util.java.base.net.transport;

import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.HttpMethod;
import com.tingfeng.util.java.base.net.RequestBody;

import java.net.URL;

/**
 * 单跳传输请求（已合并配置与请求头，不包含重定向语义）
 *
 * @author huitoukest
 */
public final class TransportRequest {

    private final HttpMethod method;
    private final URL url;
    private final HttpHeaders headers;
    private final RequestBody body;
    private final HttpConfig config;
    private final CancelToken cancelToken;

    public TransportRequest(HttpMethod method, URL url, HttpHeaders headers, RequestBody body,
                            HttpConfig config) {
        this(method, url, headers, body, config, null);
    }

    public TransportRequest(HttpMethod method, URL url, HttpHeaders headers, RequestBody body,
                            HttpConfig config, CancelToken cancelToken) {
        if (method == null) {
            throw new IllegalArgumentException("method must not be null");
        }
        if (url == null) {
            throw new IllegalArgumentException("url must not be null");
        }
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.method = method;
        this.url = url;
        this.headers = headers == null ? HttpHeaders.empty() : headers;
        this.body = body;
        this.config = config;
        this.cancelToken = cancelToken;
    }

    public HttpMethod getMethod() {
        return method;
    }

    public URL getUrl() {
        return url;
    }

    public HttpHeaders getHeaders() {
        return headers;
    }

    public RequestBody getBody() {
        return body;
    }

    public HttpConfig getConfig() {
        return config;
    }

    public CancelToken getCancelToken() {
        return cancelToken;
    }
}
