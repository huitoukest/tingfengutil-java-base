package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.transport.HttpTransport;
import com.tingfeng.util.java.base.net.transport.TransportRequest;
import com.tingfeng.util.java.base.net.transport.TransportResponse;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * HTTP 编排层（包内实现）：配置合并、默认头、状态忽略、手动重定向循环、传输调用与异常统一
 *
 * @author huitoukest
 */
final class HttpExecutor {

    private static final String DEFAULT_USER_AGENT = "tingfengutil-java-base/1.0";
    private static final long REDIRECT_DRAIN_LIMIT = 64 * 1024;

    private HttpExecutor() {
    }

    static HttpResponse execute(HttpClient client, HttpRequest request) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        HttpConfig config = request.getConfig();
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        HttpMethod method = request.getMethod();
        RequestBody body = request.getResolvedBody();
        if (body != null && !allowsBody(method)) {
            throw new IllegalArgumentException("method " + method + " does not allow a request body");
        }

        String currentUrl = request.getUrlWithQuery();
        HttpHeaders currentHeaders = buildInitialHeaders(client, request, config, body);
        boolean ignoreStatus = request.getIgnoreStatusOverride() != null
                ? request.getIgnoreStatusOverride()
                : config.isIgnoreStatus();
        HttpTransport transport = client.getTransport();
        HttpRedirectPolicy redirectPolicy = config.getRedirectPolicy();
        Set<String> visited = new HashSet<String>();
        visited.add(method.name() + " " + currentUrl);
        int redirectCount = 0;

        while (true) {
            URL parsedUrl = validateUrl(currentUrl);
            TransportRequest transportRequest = new TransportRequest(method, parsedUrl, currentHeaders, body, config);
            TransportResponse transportResponse;
            try {
                transportResponse = transport.execute(transportRequest);
            } catch (HttpException e) {
                throw e;
            } catch (IOException e) {
                if (e instanceof java.net.SocketTimeoutException) {
                    throw new HttpTimeoutException("HTTP timeout: " + method + " " + currentUrl, e);
                }
                throw new HttpException("HTTP transport failed: " + method + " " + currentUrl, e);
            }
            HttpResponse response = new HttpResponse(transportResponse, config, ignoreStatus, currentUrl);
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

    private static HttpHeaders buildInitialHeaders(HttpClient client, HttpRequest request,
                                                   HttpConfig config, RequestBody body) {
        HttpHeaders.Builder builder = HttpHeaders.builder();
        builder.addAll(client.getDefaultHeaders());
        HttpHeaders requestHeaders = request.getHeaders();
        if (requestHeaders != null) {
            // 请求头覆盖客户端默认头（同名替换）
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
}
