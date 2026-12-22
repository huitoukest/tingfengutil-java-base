package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.cookie.CookieJar;
import com.tingfeng.util.java.base.net.transport.HttpTransport;
import com.tingfeng.util.java.base.net.transport.JdkHttpTransport;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 可复用 HTTP 客户端（不可变语义、线程安全）
 *
 * 持有默认配置、默认请求头、baseUrl、拦截器、CookieJar、异步执行器与传输实现；
 * 每次请求通过 get/post/... 返回独立的 {@link HttpRequest} 构建器。
 *
 * @author huitoukest
 */
public final class HttpClient implements Closeable {

    private static final AtomicInteger ASYNC_THREAD_SEQ = new AtomicInteger(1);

    private final HttpConfig config;
    private final HttpHeaders defaultHeaders;
    private final String baseUrl;
    private final HttpTransport transport;
    private final List<HttpInterceptor> interceptors;
    private final CookieJar cookieJar;
    private final Executor asyncExecutor;
    private final boolean ownsAsyncExecutor;
    private volatile boolean closed;

    private HttpClient(Builder builder) {
        this.config = builder.config;
        this.defaultHeaders = builder.defaultHeadersBuilder.build();
        this.baseUrl = builder.baseUrl;
        this.transport = builder.transport == null ? new JdkHttpTransport() : builder.transport;
        this.interceptors = Collections.unmodifiableList(new ArrayList<HttpInterceptor>(builder.interceptors));
        this.cookieJar = builder.cookieJar;
        if (builder.asyncExecutor != null) {
            this.asyncExecutor = builder.asyncExecutor;
            this.ownsAsyncExecutor = false;
        } else {
            this.asyncExecutor = Executors.newCachedThreadPool(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "tingfeng-http-async-" + ASYNC_THREAD_SEQ.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            });
            this.ownsAsyncExecutor = true;
        }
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

    public List<HttpInterceptor> getInterceptors() {
        return interceptors;
    }

    public CookieJar getCookieJar() {
        return cookieJar;
    }

    public Executor getAsyncExecutor() {
        return asyncExecutor;
    }

    public boolean isClosed() {
        return closed;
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

    /**
     * 关闭客户端持有的默认异步线程池与可关闭传输（如 PooledSocketTransport）；幂等
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (ownsAsyncExecutor && asyncExecutor instanceof ExecutorService) {
            ((ExecutorService) asyncExecutor).shutdownNow();
        }
        if (transport instanceof Closeable) {
            try {
                ((Closeable) transport).close();
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    private static final class DefaultHolder {
        private static final HttpClient INSTANCE = new HttpClient(builder());
    }

    public static final class Builder {

        private HttpConfig config = HttpConfig.defaults();
        private final HttpHeaders.Builder defaultHeadersBuilder = HttpHeaders.builder();
        private String baseUrl;
        private HttpTransport transport;
        private final List<HttpInterceptor> interceptors = new ArrayList<HttpInterceptor>();
        private CookieJar cookieJar;
        private Executor asyncExecutor;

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

        public Builder interceptor(HttpInterceptor interceptor) {
            if (interceptor == null) {
                throw new IllegalArgumentException("interceptor must not be null");
            }
            this.interceptors.add(interceptor);
            return this;
        }

        public Builder interceptors(HttpInterceptor... interceptors) {
            if (interceptors != null) {
                for (HttpInterceptor interceptor : interceptors) {
                    interceptor(interceptor);
                }
            }
            return this;
        }

        public Builder interceptors(List<HttpInterceptor> interceptors) {
            if (interceptors != null) {
                for (HttpInterceptor interceptor : interceptors) {
                    interceptor(interceptor);
                }
            }
            return this;
        }

        public Builder cookieJar(CookieJar cookieJar) {
            this.cookieJar = cookieJar;
            return this;
        }

        public Builder executor(Executor asyncExecutor) {
            if (asyncExecutor == null) {
                throw new IllegalArgumentException("executor must not be null");
            }
            this.asyncExecutor = asyncExecutor;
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
