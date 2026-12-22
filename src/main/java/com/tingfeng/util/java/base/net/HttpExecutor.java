package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.cookie.Cookie;
import com.tingfeng.util.java.base.net.cookie.CookieJar;
import com.tingfeng.util.java.base.net.transport.CancelToken;
import com.tingfeng.util.java.base.net.transport.HttpTransport;
import com.tingfeng.util.java.base.net.transport.TransportRequest;
import com.tingfeng.util.java.base.net.transport.TransportResponse;

import java.io.Closeable;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * HTTP 编排层（包内实现）：拦截器链、配置合并、Cookie、重试、Spool、手动重定向、取消与异常统一
 *
 * @author huitoukest
 */
final class HttpExecutor {

    private static final String DEFAULT_USER_AGENT = "tingfengutil-java-base/1.0";

    private HttpExecutor() {
    }

    static HttpResponse execute(HttpClient client, HttpRequest request) {
        return execute(client, request, null);
    }

    static HttpResponse execute(final HttpClient client, final HttpRequest request,
                                final CancelToken cancelToken) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        if (client.isClosed()) {
            throw new IllegalStateException("HTTP client is closed");
        }
        if (cancelToken != null && cancelToken.isCancelled()) {
            throw new HttpCancelledException("HTTP call cancelled");
        }
        final List<HttpInterceptor> interceptors = client.getInterceptors();
        HttpInterceptor.Chain chain = new RealChain(client, request, cancelToken, interceptors, 0);
        try {
            return chain.proceed();
        } catch (HttpException e) {
            throw e;
        } catch (IOException e) {
            throw new HttpException("HTTP interceptor failed", e);
        }
    }

    private static final class RealChain implements HttpInterceptor.Chain {

        private final HttpClient client;
        private final HttpRequest request;
        private final CancelToken cancelToken;
        private final List<HttpInterceptor> interceptors;
        private final int index;

        private RealChain(HttpClient client, HttpRequest request, CancelToken cancelToken,
                          List<HttpInterceptor> interceptors, int index) {
            this.client = client;
            this.request = request;
            this.cancelToken = cancelToken;
            this.interceptors = interceptors;
            this.index = index;
        }

        @Override
        public HttpRequest request() {
            return request;
        }

        @Override
        public HttpResponse proceed() throws IOException {
            if (index >= interceptors.size()) {
                return executeWithRetry(client, request, cancelToken);
            }
            HttpInterceptor interceptor = interceptors.get(index);
            return interceptor.intercept(new RealChain(client, request, cancelToken, interceptors, index + 1));
        }
    }

    private static HttpResponse executeWithRetry(HttpClient client, HttpRequest request,
                                                 CancelToken cancelToken) {
        final HttpConfig config = request.getConfig();
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        final HttpMethod method = request.getMethod();
        final RequestBody originalBody = request.getResolvedBody();
        if (originalBody != null && !allowsBody(method)) {
            throw new IllegalArgumentException("method " + method + " does not allow a request body");
        }
        final RetryPolicy retryPolicy = config.getRetryPolicy();
        final RequestSpoolConfig spoolConfig = config.getRequestSpoolConfig();
        RequestBody effectiveBody = originalBody;
        Closeable spooledCloseable = null;
        if (originalBody != null && !originalBody.isRepeatable() && spoolConfig.isEnabled()) {
            try {
                RequestBody spooled = RequestSpooler.spool(originalBody, spoolConfig, config.getBuffer());
                effectiveBody = spooled;
                if (spooled instanceof Closeable) {
                    spooledCloseable = (Closeable) spooled;
                }
            } catch (IOException e) {
                throw new HttpException("failed to spool request body", e);
            }
        }
        try {
            long callStart = System.currentTimeMillis();
            long callDeadline = config.getTimeouts().getCallTimeout() > 0
                    ? callStart + config.getTimeouts().getCallTimeout() : 0L;
            int maxAttempts = retryPolicy.getMaxAttempts();
            int attempt = 1;
            while (true) {
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new HttpCancelledException("HTTP call cancelled");
                }
                try {
                    HttpResponse response = executeRedirects(client, request, method, effectiveBody,
                            config, cancelToken, callDeadline);
                    int status = response.getStatus();
                    boolean replayable = effectiveBody == null || effectiveBody.isRepeatable();
                    boolean canRetry = attempt < maxAttempts
                            && retryPolicy.isRetryableMethod(method)
                            && retryPolicy.isRetryableStatus(status)
                            && replayable
                            && (cancelToken == null || !cancelToken.isCancelled());
                    if (!canRetry) {
                        return response;
                    }
                    String retryAfter = response.getHeader("Retry-After");
                    long delay = retryPolicy.delayMillis(attempt, status, retryAfter);
                    if (!canWaitForRetry(retryPolicy, callStart, delay, callDeadline)) {
                        return response;
                    }
                    response.drainAndCloseForRedirect();
                    notifyRetry(retryPolicy, attempt, maxAttempts, delay, status, null, method, request);
                    waitBeforeRetry(delay, cancelToken);
                    attempt++;
                } catch (HttpCancelledException e) {
                    throw e;
                } catch (TransportFailureException e) {
                    if (!shouldRetryFailure(retryPolicy, attempt, maxAttempts, effectiveBody, cancelToken)) {
                        throw e;
                    }
                    long delay = retryPolicy.delayMillis(attempt, 0, null);
                    if (!canWaitForRetry(retryPolicy, callStart, delay, callDeadline)) {
                        throw e;
                    }
                    notifyRetry(retryPolicy, attempt, maxAttempts, delay, 0, e, method, request);
                    waitBeforeRetry(delay, cancelToken);
                    attempt++;
                } catch (HttpTimeoutException e) {
                    if (!shouldRetryFailure(retryPolicy, attempt, maxAttempts, effectiveBody, cancelToken)) {
                        throw e;
                    }
                    long delay = retryPolicy.delayMillis(attempt, 0, null);
                    if (!canWaitForRetry(retryPolicy, callStart, delay, callDeadline)) {
                        throw e;
                    }
                    notifyRetry(retryPolicy, attempt, maxAttempts, delay, 0, e, method, request);
                    waitBeforeRetry(delay, cancelToken);
                    attempt++;
                }
            }
        } finally {
            closeQuietly(spooledCloseable);
        }
    }

    private static boolean shouldRetryFailure(RetryPolicy policy, int attempt, int maxAttempts,
                                              RequestBody body, CancelToken cancelToken) {
        if (!policy.isRetryOnIOException() || attempt >= maxAttempts) {
            return false;
        }
        if (body != null && !body.isRepeatable()) {
            return false;
        }
        return cancelToken == null || !cancelToken.isCancelled();
    }

    private static boolean canWaitForRetry(RetryPolicy policy, long startMillis, long delayMillis,
                                           long callDeadlineMillis) {
        long now = System.currentTimeMillis();
        if (policy.getMaxElapsedMillis() > 0 && now - startMillis + delayMillis > policy.getMaxElapsedMillis()) {
            return false;
        }
        if (callDeadlineMillis > 0 && now + delayMillis >= callDeadlineMillis) {
            return false;
        }
        return true;
    }

    private static void notifyRetry(RetryPolicy policy, int attempt, int maxAttempts, long delayMillis,
                                    int statusCode, Throwable error, HttpMethod method, HttpRequest request) {
        RetryListener listener = policy.getListener();
        if (listener == null) {
            return;
        }
        listener.onRetry(new RetryEvent(attempt, maxAttempts, delayMillis, statusCode, error,
                method, request.getUrlWithQuery()));
    }

    private static void waitBeforeRetry(long delayMillis, CancelToken cancelToken) {
        long remaining = delayMillis;
        while (remaining > 0) {
            if (cancelToken != null && cancelToken.isCancelled()) {
                throw new HttpCancelledException("HTTP call cancelled during retry wait");
            }
            long slice = Math.min(remaining, 50L);
            try {
                Thread.sleep(slice);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new HttpCancelledException("HTTP retry wait interrupted", e);
            }
            remaining -= slice;
        }
        if (cancelToken != null && cancelToken.isCancelled()) {
            throw new HttpCancelledException("HTTP call cancelled during retry wait");
        }
    }

    private static HttpResponse executeRedirects(HttpClient client, HttpRequest request,
                                                 HttpMethod method, RequestBody body,
                                                 HttpConfig config, CancelToken cancelToken,
                                                 long callDeadline) {
        HttpHeaders currentHeaders = buildInitialHeaders(client, request, config, body);
        boolean ignoreStatus = request.getIgnoreStatusOverride() != null
                ? request.getIgnoreStatusOverride()
                : config.isIgnoreStatus();
        HttpTransport transport = client.getTransport();
        HttpRedirectPolicy redirectPolicy = config.getRedirectPolicy();
        CookieJar cookieJar = client.getCookieJar();
        String currentUrl = request.getUrlWithQuery();
        Set<String> visited = new HashSet<String>();
        visited.add(method.name() + " " + currentUrl);
        int redirectCount = 0;

        while (true) {
            if (cancelToken != null && cancelToken.isCancelled()) {
                throw new HttpCancelledException("HTTP call cancelled");
            }
            URL parsedUrl = validateUrl(currentUrl);
            HttpHeaders attemptHeaders = headersWithCookies(currentHeaders, cookieJar, parsedUrl);
            HttpConfig hopConfig = withRemainingCallTimeout(config, callDeadline);
            TransportResponse transportResponse;
            try {
                transportResponse = transport.execute(new TransportRequest(method, parsedUrl,
                        attemptHeaders, body, hopConfig, cancelToken));
            } catch (HttpException e) {
                if (cancelToken != null && cancelToken.isCancelled() && !(e instanceof HttpCancelledException)) {
                    throw new HttpCancelledException("HTTP call cancelled: " + currentUrl, e);
                }
                throw e;
            } catch (IOException e) {
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new HttpCancelledException("HTTP call cancelled: " + currentUrl, e);
                }
                if (e instanceof SocketTimeoutException) {
                    throw new HttpTimeoutException("HTTP timeout: " + method + " " + currentUrl, e);
                }
                throw new TransportFailureException("HTTP transport failed: " + method + " " + currentUrl, e);
            }
            HttpResponse response = new HttpResponse(transportResponse, config, ignoreStatus,
                    currentUrl, client.getAsyncExecutor());
            saveResponseCookies(cookieJar, response, parsedUrl);
            int status = response.getStatus();
            String location = response.getHeader("Location");

            if (!redirectPolicy.isFollowRedirects() || !isRedirectStatus(status)
                    || location == null || location.trim().length() == 0) {
                return response;
            }
            if (redirectCount >= redirectPolicy.getMaxRedirects()) {
                response.close();
                throw new HttpException("too many redirects (max " + redirectPolicy.getMaxRedirects()
                        + "): " + currentUrl);
            }

            URL nextUrl;
            try {
                nextUrl = new URL(parsedUrl, location.trim());
            } catch (MalformedURLException e) {
                response.close();
                throw new HttpException("invalid redirect location: " + location, e);
            }
            String nextProtocol = nextUrl.getProtocol().toLowerCase(Locale.ROOT);
            if (!"http".equals(nextProtocol) && !"https".equals(nextProtocol)) {
                response.close();
                throw new HttpException("redirect target must use http or https: " + nextUrl);
            }
            if ("https".equalsIgnoreCase(parsedUrl.getProtocol())
                    && "http".equalsIgnoreCase(nextUrl.getProtocol())
                    && !redirectPolicy.isAllowHttpsToHttp()) {
                return response;
            }

            HttpMethod nextMethod = method;
            RequestBody nextBody = body;
            boolean bodyDropped = false;
            if (status == 303) {
                if (method != HttpMethod.HEAD) {
                    nextMethod = HttpMethod.GET;
                    nextBody = null;
                    bodyDropped = true;
                }
            } else if (status == 301 || status == 302) {
                if (method == HttpMethod.POST) {
                    nextMethod = HttpMethod.GET;
                    nextBody = null;
                    bodyDropped = true;
                }
            }
            if (nextBody != null && !nextBody.isRepeatable()) {
                response.close();
                throw new HttpException("cannot replay non-repeatable request body on redirect ("
                        + status + "): " + currentUrl);
            }

            HttpHeaders.Builder nextHeaders = HttpHeaders.builder().addAll(currentHeaders);
            if (bodyDropped) {
                nextHeaders.remove("Content-Type");
                nextHeaders.remove("Content-Encoding");
            }
            if (redirectPolicy.isStripSensitiveHeadersOnCrossOrigin()
                    && !sameOrigin(parsedUrl, nextUrl)) {
                nextHeaders.remove("Authorization");
                nextHeaders.remove("Proxy-Authorization");
                nextHeaders.remove("Cookie");
            }
            String nextUrlString = nextUrl.toExternalForm();
            String visitKey = nextMethod.name() + " " + nextUrlString;
            if (!visited.add(visitKey)) {
                response.close();
                throw new HttpException("redirect loop detected: " + nextUrlString);
            }

            response.drainAndCloseForRedirect();

            currentUrl = nextUrlString;
            currentHeaders = nextHeaders.build();
            method = nextMethod;
            body = nextBody;
            redirectCount++;
        }
    }

    private static HttpConfig withRemainingCallTimeout(HttpConfig config, long deadline) {
        if (deadline <= 0) {
            return config;
        }
        long remaining = deadline - System.currentTimeMillis();
        if (remaining <= 0) {
            throw new HttpTimeoutException("HTTP call timeout exceeded");
        }
        return config.toBuilder().callTimeout(remaining).build();
    }

    private static HttpHeaders buildInitialHeaders(HttpClient client, HttpRequest request,
                                                   HttpConfig config, RequestBody body) {
        HttpHeaders.Builder builder = HttpHeaders.builder();
        builder.addAll(client.getDefaultHeaders());
        HttpHeaders requestHeaders = request.getHeaders();
        if (requestHeaders != null) {
            for (Map.Entry<String, List<String>> entry : requestHeaders.asMap().entrySet()) {
                builder.remove(entry.getKey());
                for (String value : entry.getValue()) {
                    builder.add(entry.getKey(), value);
                }
            }
        }
        if (!builder.contains("User-Agent")) {
            builder.set("User-Agent", DEFAULT_USER_AGENT);
        }
        if (!builder.contains("Accept")) {
            builder.set("Accept", "*/*");
        }
        if (config.isAutoDecompress() && !builder.contains("Accept-Encoding")) {
            builder.set("Accept-Encoding", "gzip, deflate");
        }
        if (!config.isKeepAlive() && !builder.contains("Connection")) {
            builder.set("Connection", "close");
        }
        if (body != null && !builder.contains("Content-Type") && body.getContentType() != null
                && body.getContentType().length() > 0) {
            builder.set("Content-Type", body.getContentType());
        }
        return builder.build();
    }

    private static HttpHeaders headersWithCookies(HttpHeaders headers, CookieJar jar, URL url) {
        if (jar == null) {
            return headers;
        }
        URI uri = toUri(url);
        if (uri == null) {
            return headers;
        }
        List<Cookie> cookies = jar.getCookies(uri);
        if (cookies == null || cookies.isEmpty()) {
            return headers;
        }
        String explicit = headers.get("Cookie");
        Set<String> existingNames = new HashSet<String>();
        if (explicit != null) {
            for (String part : explicit.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0) {
                    existingNames.add(part.substring(0, eq).trim());
                }
            }
        }
        StringBuilder cookieValue = new StringBuilder(explicit == null ? "" : explicit);
        for (Cookie cookie : cookies) {
            if (cookie == null || existingNames.contains(cookie.getName())) {
                continue;
            }
            if (cookieValue.length() > 0) {
                cookieValue.append("; ");
            }
            cookieValue.append(cookie.toHeaderValue());
        }
        if (cookieValue.length() == 0) {
            return headers;
        }
        HttpHeaders.Builder builder = HttpHeaders.builder().addAll(headers);
        builder.remove("Cookie");
        builder.set("Cookie", cookieValue.toString());
        return builder.build();
    }

    private static void saveResponseCookies(CookieJar jar, HttpResponse response, URL url) {
        if (jar == null) {
            return;
        }
        List<String> headers = new ArrayList<String>();
        headers.addAll(response.getHeaderValues("Set-Cookie"));
        headers.addAll(response.getHeaderValues("Set-Cookie2"));
        if (headers.isEmpty()) {
            return;
        }
        URI uri = toUri(url);
        if (uri == null) {
            return;
        }
        List<Cookie> parsed = new ArrayList<Cookie>();
        for (String header : headers) {
            Cookie cookie = Cookie.parseSetCookie(header, uri);
            if (cookie != null && isCookieAcceptable(cookie, uri.getHost())) {
                parsed.add(cookie);
            }
        }
        if (!parsed.isEmpty()) {
            jar.saveCookies(uri, parsed);
        }
    }

    private static boolean isCookieAcceptable(Cookie cookie, String requestHost) {
        if (requestHost == null) {
            return false;
        }
        String host = requestHost.toLowerCase(Locale.ROOT);
        String domain = cookie.getDomain();
        if (domain == null || domain.length() == 0) {
            return false;
        }
        if (cookie.isHostOnly()) {
            return host.equals(domain);
        }
        if (host.equals(domain)) {
            return true;
        }
        return !isIpLiteral(host) && host.endsWith("." + domain);
    }

    private static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c != '.' && (c < '0' || c > '9')) {
                return false;
            }
        }
        return host.length() > 0;
    }

    private static URI toUri(URL url) {
        try {
            return url.toURI();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static boolean allowsBody(HttpMethod method) {
        return method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.DELETE;
    }

    private static boolean isRedirectStatus(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static URL validateUrl(String url) {
        try {
            URL parsed = new URL(url);
            String protocol = parsed.getProtocol() == null ? "" : parsed.getProtocol().toLowerCase(Locale.ROOT);
            if (!"http".equals(protocol) && !"https".equals(protocol)) {
                throw new IllegalArgumentException("url must use http or https protocol: " + url);
            }
            if (parsed.getHost() == null || parsed.getHost().length() == 0) {
                throw new IllegalArgumentException("url must contain a host: " + url);
            }
            return parsed;
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("invalid url: " + url, e);
        }
    }

    private static boolean sameOrigin(URL a, URL b) {
        if (!a.getProtocol().equalsIgnoreCase(b.getProtocol())) {
            return false;
        }
        if (!a.getHost().equalsIgnoreCase(b.getHost())) {
            return false;
        }
        return effectivePort(a) == effectivePort(b);
    }

    private static int effectivePort(URL url) {
        return url.getPort() != -1 ? url.getPort() : url.getDefaultPort();
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    /**
     * 可重试的传输层失败（区别于重定向/参数/拦截器错误，避免误重试）
     */
    static final class TransportFailureException extends HttpException {

        private static final long serialVersionUID = 1L;

        TransportFailureException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
