package com.tingfeng.util.java.base.net;

import java.io.File;
import java.io.InputStream;
import com.tingfeng.util.java.base.net.transport.CancelToken;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * HTTP 请求构建器（链式调用，非线程安全，每次请求独立创建）
 *
 * 通过 {@link HttpClient} 执行，或者直接调用 {@link #execute()} 使用默认客户端。
 *
 * @author huitoukest
 */
public final class HttpRequest {

    private final HttpClient client;
    private final HttpMethod method;
    private final String url;
    private HttpConfig.Builder configBuilder;
    private final HttpHeaders.Builder headers = HttpHeaders.builder();
    private final List<QueryPart> queryParts = new ArrayList<QueryPart>();
    private RequestBody body;
    private LinkedHashMap<String, Object> formParams;
    private Boolean ignoreStatusOverride;

    HttpRequest(HttpClient client, HttpMethod method, String url) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (method == null) {
            throw new IllegalArgumentException("method must not be null");
        }
        if (url == null || url.trim().length() == 0) {
            throw new IllegalArgumentException("url must not be null or empty");
        }
        this.client = client;
        this.method = method;
        this.url = url.trim();
        this.configBuilder = client.getConfig().toBuilder();
    }

    public static HttpRequest get(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.GET, url);
    }

    public static HttpRequest post(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.POST, url);
    }

    public static HttpRequest put(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.PUT, url);
    }

    public static HttpRequest delete(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.DELETE, url);
    }

    public static HttpRequest head(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.HEAD, url);
    }

    public static HttpRequest options(String url) {
        return new HttpRequest(HttpClient.defaultClient(), HttpMethod.OPTIONS, url);
    }

    public static HttpRequest request(HttpMethod method, String url) {
        return new HttpRequest(HttpClient.defaultClient(), method, url);
    }

    // ==================== URL / query ====================

    /**
     * 追加编码后的 query 参数（UTF-8），可多次调用
     */
    public HttpRequest query(String name, Object value) {
        if (name == null) {
            throw new IllegalArgumentException("query name must not be null");
        }
        Map<String, Object> single = new LinkedHashMap<String, Object>(1);
        single.put(name, value);
        queryParts.add(QueryPart.params(single));
        return this;
    }

    public HttpRequest query(Map<String, ?> params) {
        if (params != null && !params.isEmpty()) {
            queryParts.add(QueryPart.params(new LinkedHashMap<String, Object>(params)));
        }
        return this;
    }

    /**
     * 追加已编码的 raw query 字符串（原样拼接，不做编码）
     */
    public HttpRequest rawQuery(String rawQuery) {
        if (rawQuery != null && rawQuery.length() > 0) {
            queryParts.add(QueryPart.raw(rawQuery));
        }
        return this;
    }

    // ==================== headers ====================

    public HttpRequest header(String name, String value) {
        headers.set(name, value);
        return this;
    }

    public HttpRequest headers(Map<String, String> headers) {
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                this.headers.set(entry.getKey(), entry.getValue());
            }
        }
        return this;
    }

    public HttpRequest contentType(String contentType) {
        if (contentType == null) {
            headers.remove("Content-Type");
        } else {
            headers.set("Content-Type", contentType);
        }
        return this;
    }

    public HttpRequest bearerToken(String token) {
        if (token == null) {
            throw new IllegalArgumentException("token must not be null");
        }
        return header("Authorization", "Bearer " + token);
    }

    // ==================== body ====================

    public HttpRequest body(byte[] body) {
        if (body == null) {
            this.body = null;
        } else {
            this.body = RequestBody.bytes(body, null);
        }
        this.formParams = null;
        return this;
    }

    /**
     * 文本请求体（UTF-8，默认 Content-Type: text/plain; charset=UTF-8）
     */
    public HttpRequest body(String body) {
        return body(body, StandardCharsets.UTF_8);
    }

    public HttpRequest body(String body, Charset charset) {
        Charset cs = charset == null ? StandardCharsets.UTF_8 : charset;
        if (body == null) {
            this.body = null;
        } else {
            this.body = RequestBody.text(body, cs, "text/plain; charset=" + cs.name());
        }
        this.formParams = null;
        return this;
    }

    public HttpRequest body(File file) {
        this.body = file == null ? null : RequestBody.file(file, "application/octet-stream");
        this.formParams = null;
        return this;
    }

    public HttpRequest body(Path path) {
        this.body = path == null ? null : RequestBody.file(path, "application/octet-stream");
        this.formParams = null;
        return this;
    }

    public HttpRequest body(InputStream in) {
        this.body = in == null ? null : RequestBody.stream(in, -1L, "application/octet-stream");
        this.formParams = null;
        return this;
    }

    public HttpRequest body(InputStream in, long contentLength) {
        this.body = in == null ? null : RequestBody.stream(in, contentLength, "application/octet-stream");
        this.formParams = null;
        return this;
    }

    public HttpRequest body(RequestBody body) {
        this.body = body;
        this.formParams = null;
        return this;
    }

    public HttpRequest multipart(MultipartBody multipart) {
        this.body = multipart;
        this.formParams = null;
        return this;
    }

    /**
     * 追加表单参数，使用 application/x-www-form-urlencoded; charset=UTF-8
     */
    public HttpRequest form(String name, Object value) {
        if (name == null) {
            throw new IllegalArgumentException("form name must not be null");
        }
        if (formParams == null) {
            formParams = new LinkedHashMap<String, Object>();
        }
        formParams.put(name, value);
        body = null;
        return this;
    }

    public HttpRequest form(Map<String, ?> params) {
        if (params != null && !params.isEmpty()) {
            if (formParams == null) {
                formParams = new LinkedHashMap<String, Object>();
            }
            formParams.putAll(params);
            body = null;
        }
        return this;
    }

    // ==================== config / overrides ====================

    public HttpRequest config(HttpConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.configBuilder = config.toBuilder();
        return this;
    }

    public HttpRequest ignoreStatus(boolean ignoreStatus) {
        this.ignoreStatusOverride = ignoreStatus;
        return this;
    }

    public HttpRequest connectTimeout(int connectTimeoutMs) {
        configBuilder.connectTimeout(connectTimeoutMs);
        return this;
    }

    public HttpRequest readTimeout(int readTimeoutMs) {
        configBuilder.readTimeout(readTimeoutMs);
        return this;
    }

    public HttpRequest callTimeout(long callTimeoutMs) {
        configBuilder.callTimeout(callTimeoutMs);
        return this;
    }

    public HttpRequest tlsHandshakeTimeout(int timeoutMs) {
        configBuilder.tlsHandshakeTimeout(timeoutMs);
        return this;
    }

    public HttpRequest writeTimeout(int timeoutMs) {
        configBuilder.writeTimeout(timeoutMs);
        return this;
    }

    public HttpRequest poolAcquireTimeout(long timeoutMs) {
        configBuilder.poolAcquireTimeout(timeoutMs);
        return this;
    }

    public HttpRequest timeout(int connectTimeoutMs, int readTimeoutMs) {
        configBuilder.connectTimeout(connectTimeoutMs);
        configBuilder.readTimeout(readTimeoutMs);
        return this;
    }

    public HttpRequest followRedirects(boolean follow) {
        configBuilder.followRedirects(follow);
        return this;
    }

    public HttpRequest maxRedirects(int maxRedirects) {
        configBuilder.maxRedirects(maxRedirects);
        return this;
    }

    public HttpRequest allowHttpsToHttp(boolean allow) {
        configBuilder.allowHttpsToHttp(allow);
        return this;
    }

    public HttpRequest keepAlive(boolean keepAlive) {
        configBuilder.keepAlive(keepAlive);
        return this;
    }

    public HttpRequest autoDecompress(boolean autoDecompress) {
        configBuilder.autoDecompress(autoDecompress);
        return this;
    }

    public HttpRequest retryPolicy(RetryPolicy retryPolicy) {
        configBuilder.retryPolicy(retryPolicy);
        return this;
    }

    public HttpRequest maxAttempts(int maxAttempts) {
        configBuilder.maxAttempts(maxAttempts);
        return this;
    }

    public HttpRequest requestSpoolConfig(RequestSpoolConfig spoolConfig) {
        configBuilder.requestSpoolConfig(spoolConfig);
        return this;
    }

    public HttpRequest requestSpool(boolean enabled) {
        configBuilder.requestSpoolEnabled(enabled);
        return this;
    }

    // ==================== execute ====================

    /**
     * 执行请求并返回响应（任何 HTTP 状态都正常返回，不抛异常；传输失败抛 HttpException）
     */
    public HttpResponse execute() {
        return HttpExecutor.execute(client, this, null);
    }

    /**
     * 异步执行请求：在工作线程中执行到拿到响应头/流后完成 future；取消 future 会中止底层连接
     */
    public CompletableFuture<HttpResponse> executeAsync() {
        return executeAsync(client.getAsyncExecutor());
    }

    /**
     * 异步执行请求：使用指定 Executor 执行
     */
    public CompletableFuture<HttpResponse> executeAsync(Executor executor) {
        if (executor == null) {
            throw new IllegalArgumentException("executor must not be null");
        }
        final CancelToken cancelToken = new CancelToken();
        final CancellableFuture<HttpResponse> future = new CancellableFuture<HttpResponse>(cancelToken, null);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (cancelToken.isCancelled()) {
                    future.completeExceptionally(new HttpCancelledException("HTTP call cancelled"));
                    return;
                }
                try {
                    HttpResponse response = HttpExecutor.execute(client, HttpRequest.this, cancelToken);
                    if (cancelToken.isCancelled()) {
                        response.close();
                        future.completeExceptionally(new HttpCancelledException("HTTP call cancelled"));
                    } else if (!future.complete(response)) {
                        response.close();
                    }
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            }
        });
        return future;
    }

    // ==================== package-private accessors ====================

    HttpMethod getMethod() {
        return method;
    }

    String getUrlWithQuery() {
        String result = url;
        for (QueryPart part : queryParts) {
            if (part.raw) {
                result = HttpUrlUtils.appendQueryRaw(result, part.rawQuery);
            } else {
                result = HttpUrlUtils.appendQuery(result, part.params, StandardCharsets.UTF_8);
            }
        }
        return result;
    }

    HttpHeaders getHeaders() {
        return headers.build();
    }

    RequestBody getResolvedBody() {
        if (formParams != null) {
            return RequestBody.form(formParams, StandardCharsets.UTF_8);
        }
        return body;
    }

    HttpConfig getConfig() {
        return configBuilder.build();
    }

    Boolean getIgnoreStatusOverride() {
        return ignoreStatusOverride;
    }

    private static final class QueryPart {

        private final boolean raw;
        private final String rawQuery;
        private final Map<String, ?> params;

        private QueryPart(boolean raw, String rawQuery, Map<String, ?> params) {
            this.raw = raw;
            this.rawQuery = rawQuery;
            this.params = params;
        }

        private static QueryPart raw(String rawQuery) {
            return new QueryPart(true, rawQuery, null);
        }

        private static QueryPart params(Map<String, ?> params) {
            return new QueryPart(false, null, params);
        }
    }
}
