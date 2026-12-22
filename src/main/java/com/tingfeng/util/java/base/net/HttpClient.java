package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.transport.HttpTransport;
import com.tingfeng.util.java.base.net.transport.JdkHttpTransport;

import java.util.Map;

/**
 * 可复用 HTTP 客户端（不可变、线程安全）
 *
 * 持有默认配置、默认请求头、baseUrl 与传输实现；每次请求通过 get/post/... 返回独立的 {@link HttpRequest} 构建器。
 *
 * @author huitoukest
 */
public final class HttpClient {

    private final HttpConfig config;
    private final HttpHeaders defaultHeaders;
    private final String baseUrl;
    private final HttpTransport transport;

    private HttpClient(Builder builder) {
        this.config = builder.config;
        this.defaultHeaders = builder.defaultHeadersBuilder.build();
        this.baseUrl = builder.baseUrl;
        this.transport = builder.transport == null ? new JdkHttpTransport() : builder.transport;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static HttpClient defaultClient() {
        return DefaultHolder.INSTANCE;
    }

    public HttpConfig getConfig() {
        return config;
    }

    public HttpHeaders getDefaultHeaders() {
        return defaultHeaders;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public HttpTransport getTransport() {
        return transport;
    }

    public HttpRequest get(String path) {
        return new HttpRequest(this, HttpMethod.GET, resolveUrl(path));
    }

    public HttpRequest post(String path) {
        return new HttpRequest(this, HttpMethod.POST, resolveUrl(path));
    }

    public HttpRequest put(String path) {
        return new HttpRequest(this, HttpMethod.PUT, resolveUrl(path));
    }

    public HttpRequest delete(String path) {
        return new HttpRequest(this, HttpMethod.DELETE, resolveUrl(path));
    }

    public HttpRequest head(String path) {
        return new HttpRequest(this, HttpMethod.HEAD, resolveUrl(path));
    }

    public HttpRequest options(String path) {
        return new HttpRequest(this, HttpMethod.OPTIONS, resolveUrl(path));
    }

    public HttpRequest request(HttpMethod method, String path) {
        return new HttpRequest(this, method, resolveUrl(path));
    }

    private String resolveUrl(String path) {
        if (path == null || path.trim().length() == 0) {
            throw new IllegalArgumentException("url must not be null or empty");
        }
        String trimmed = path.trim();
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed;
        }
        if (baseUrl == null || baseUrl.trim().length() == 0) {
            throw new IllegalArgumentException("relative url requires baseUrl: " + path);
        }
        return HttpUrlUtils.concat(baseUrl, trimmed);
    }

    private static final class DefaultHolder {
        private static final HttpClient INSTANCE = new HttpClient(builder());
    }

    public static final class Builder {

        private HttpConfig config = HttpConfig.defaults();
        private final HttpHeaders.Builder defaultHeadersBuilder = HttpHeaders.builder();
        private String baseUrl;
        private HttpTransport transport;

        private Builder() {
        }

        public Builder config(HttpConfig config) {
            if (config == null) {
                throw new IllegalArgumentException("config must not be null");
            }
            this.config = config;
            return this;
        }

        public Builder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl == null ? null : baseUrl.trim();
            return this;
        }

        public Builder defaultHeader(String name, String value) {
            this.defaultHeadersBuilder.set(name, value);
            return this;
        }

        public Builder defaultHeaders(Map<String, String> headers) {
            this.defaultHeadersBuilder.setAll(headers);
            return this;
        }

        public Builder transport(HttpTransport transport) {
            this.transport = transport;
            return this;
        }

        public HttpClient build() {
            if (config == null) {
                throw new IllegalArgumentException("config must not be null");
            }
            return new HttpClient(this);
        }
    }
}
