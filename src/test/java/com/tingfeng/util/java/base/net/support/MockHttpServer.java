package com.tingfeng.util.java.base.net.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 本地 Mock HTTP 服务测试基座（JDK 自带 com.sun.net.httpserver，零第三方依赖）
 *
 * 场景路由：
 * - /echo                 回显 method/uri/body/headers
 * - /gzip                 gzip 响应（Content-Encoding: gzip）
 * - /deflate              deflate 响应（Content-Encoding: deflate）
 * - /redirect/302|303|307 重定向到 /echo?from=redirect
 * - /redirect/loop        重定向循环
 * - /redirect/cross       跨源（localhost）重定向到 /echo?from=cross
 * - /status/{code}        指定状态码
 * - /slow?delay={ms}      延迟响应
 * - /binary               0-255 字节序列
 * - /large?size={bytes}   指定大小二进制流
 * - /charset/gbk          GBK 中文文本（Content-Type 带 charset）
 * - /lines                多行文本（混合换行）
 * - /sse?count={n}&delay={ms} 分块延迟输出 SSE 事件
 *
 * 记录每次请求的 client remote port，用于断言连接复用。
 *
 * @author huitoukest
 */
public class MockHttpServer implements Closeable {

    private final HttpServer server;
    private final Set<Integer> remotePorts = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
    private static final Map<String, java.util.concurrent.atomic.AtomicInteger> RETRY_COUNTERS =
            new ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>();

    private MockHttpServer(HttpServer server) {
        this.server = server;
    }

    public static MockHttpServer start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        return configure(server);
    }

    /**
     * 启动本地 HTTPS Mock 服务（随机端口）
     */
    public static MockHttpServer startHttps(SSLContext sslContext, final boolean needClientAuth)
            throws IOException {
        HttpsServer server = HttpsServer.create(new InetSocketAddress(0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(sslContext) {
            @Override
            public void configure(HttpsParameters params) {
                SSLContext context = getSSLContext();
                SSLParameters sslParams = context.getDefaultSSLParameters();
                sslParams.setNeedClientAuth(needClientAuth);
                params.setSSLParameters(sslParams);
            }
        });
        return configure(server);
    }

    private static MockHttpServer configure(HttpServer server) throws IOException {
        MockHttpServer mock = new MockHttpServer(server);
        mock.context("/echo", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleEcho(exchange);
            }
        });
        mock.context("/redirect", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleRedirect(exchange);
            }
        });
        mock.context("/gzip", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleGzip(exchange);
            }
        });
        mock.context("/deflate", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleDeflate(exchange);
            }
        });
        mock.context("/status", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleStatus(exchange);
            }
        });
        mock.context("/slow", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleSlow(exchange);
            }
        });
        mock.context("/binary", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleBinary(exchange);
            }
        });
        mock.context("/large", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleLarge(exchange);
            }
        });
        mock.context("/charset", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleCharset(exchange);
            }
        });
        mock.context("/lines", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleLines(exchange);
            }
        });
        mock.context("/sse", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleSse(exchange);
            }
        });
        mock.context("/json", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleJson(exchange);
            }
        });
        mock.context("/retry", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleRetry(exchange);
            }
        });
        mock.context("/cookie", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleCookie(exchange);
            }
        });
        mock.context("/slow-body", new Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handleSlowBody(exchange);
            }
        });
        server.start();
        return mock;
    }

    private void context(String path, final Handler handler) {
        server.createContext(path, new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                remotePorts.add(exchange.getRemoteAddress().getPort());
                try {
                    handler.handle(exchange);
                } finally {
                    exchange.close();
                }
            }
        });
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public String getBaseUrl() {
        return "http://127.0.0.1:" + getPort();
    }

    public String getHttpsBaseUrl() {
        return "https://localhost:" + getPort();
    }

    public String getUrl(String path) {
        return getBaseUrl() + path;
    }

    /**
     * 返回已观察到的客户端 remote port 快照
     */
    public Set<Integer> getRemotePorts() {
        return new HashSet<Integer>(remotePorts);
    }

    public void resetRemotePorts() {
        remotePorts.clear();
    }

    public static void resetRetryCounters() {
        RETRY_COUNTERS.clear();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private static void handleEcho(HttpExchange exchange) throws IOException {
        byte[] requestBody = readAll(exchange.getRequestBody());
        if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            exchange.sendResponseHeaders(200, -1);
            return;
        }
        StringBuilder response = new StringBuilder();
        response.append("method=").append(exchange.getRequestMethod()).append('\n');
        response.append("uri=").append(exchange.getRequestURI().toString()).append('\n');
        response.append("body=").append(new String(requestBody, StandardCharsets.UTF_8)).append('\n');
        for (Map.Entry<String, List<String>> header : exchange.getRequestHeaders().entrySet()) {
            response.append("header-").append(header.getKey()).append('=').append(header.getValue()).append('\n');
        }
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        writeResponse(exchange, 200, response.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void handleRedirect(HttpExchange exchange) throws IOException {
        // 读取请求体，避免服务端在客户端仍在写 chunked body 时提前关闭导致连接重置
        readAll(exchange.getRequestBody());
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/loop")) {
            exchange.getResponseHeaders().set("Location", "/redirect/loop");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        if (path.endsWith("/cross")) {
            exchange.getResponseHeaders().set("Location",
                    "http://localhost:" + exchange.getLocalAddress().getPort() + "/echo?from=cross");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        if (path.endsWith("/custom")) {
            String query = exchange.getRequestURI().getRawQuery();
            int code = 302;
            String location = null;
            if (query != null) {
                for (String pair : query.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String key = pair.substring(0, eq);
                    String value = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    if ("code".equals(key)) {
                        code = Integer.parseInt(value);
                    } else if ("location".equals(key)) {
                        location = value;
                    }
                }
            }
            if (location != null) {
                exchange.getResponseHeaders().set("Location", location);
                exchange.sendResponseHeaders(code, -1);
                return;
            }
        }
        String host = exchange.getRequestHeaders().getFirst("Host");
        String location = "http://" + host + "/echo?from=redirect";
        exchange.getResponseHeaders().set("Location", location);
        int code = 302;
        if (path.endsWith("/307")) {
            code = 307;
        } else if (path.endsWith("/303")) {
            code = 303;
        }
        exchange.sendResponseHeaders(code, -1);
    }

    private static void handleGzip(HttpExchange exchange) throws IOException {
        byte[] content = "gzip-response-content".getBytes(StandardCharsets.UTF_8);
        byte[] gzipBytes = gzip(content);
        exchange.getResponseHeaders().set("Content-Encoding", "gzip");
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        writeResponse(exchange, 200, gzipBytes);
    }

    private static void handleDeflate(HttpExchange exchange) throws IOException {
        byte[] content = "deflate-response-content".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DeflaterOutputStream deflater = new DeflaterOutputStream(output);
        deflater.write(content);
        deflater.close();
        exchange.getResponseHeaders().set("Content-Encoding", "deflate");
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        writeResponse(exchange, 200, output.toByteArray());
    }

    private static void handleStatus(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        int code = Integer.parseInt(path.substring(path.lastIndexOf('/') + 1));
        if (code == 204 || code == 304) {
            exchange.sendResponseHeaders(code, -1);
            return;
        }
        byte[] content = ("status-" + code).getBytes(StandardCharsets.UTF_8);
        writeResponse(exchange, code, content);
    }

    private static void handleSlow(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        int delay = 5000;
        if (query != null && query.startsWith("delay=")) {
            delay = Integer.parseInt(query.substring("delay=".length()));
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] content = "slow-done".getBytes(StandardCharsets.UTF_8);
        writeResponse(exchange, 200, content);
    }

    private static void handleBinary(HttpExchange exchange) throws IOException {
        byte[] content = new byte[256];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        writeResponse(exchange, 200, content);
    }

    private static void handleLarge(HttpExchange exchange) throws IOException {
        int size = 1024;
        String query = exchange.getRequestURI().getQuery();
        if (query != null && query.startsWith("size=")) {
            size = Integer.parseInt(query.substring("size=".length()));
        }
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        exchange.sendResponseHeaders(200, size);
        OutputStream output = exchange.getResponseBody();
        byte[] chunk = new byte[8192];
        int written = 0;
        while (written < size) {
            int len = Math.min(chunk.length, size - written);
            for (int i = 0; i < len; i++) {
                chunk[i] = (byte) ((written + i) % 251);
            }
            output.write(chunk, 0, len);
            written += len;
        }
        output.flush();
    }

    private static void handleCharset(HttpExchange exchange) throws IOException {
        byte[] content = "中文内容".getBytes(Charset.forName("GBK"));
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=GBK");
        writeResponse(exchange, 200, content);
    }

    private static void handleLines(HttpExchange exchange) throws IOException {
        byte[] content = "line1\r\nline2\nline3\rline4\n".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        writeResponse(exchange, 200, content);
    }

    private static void handleSse(HttpExchange exchange) throws IOException {
        int count = 3;
        long delay = 20;
        String query = exchange.getRequestURI().getQuery();
        if (query != null) {
            for (String pair : query.split("&")) {
                if (pair.startsWith("count=")) {
                    count = Integer.parseInt(pair.substring("count=".length()));
                } else if (pair.startsWith("delay=")) {
                    delay = Long.parseLong(pair.substring("delay=".length()));
                }
            }
        }
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);
        OutputStream output = exchange.getResponseBody();
        try {
            writeAndFlush(output, ": keepalive\n\n");
            for (int i = 0; i < count; i++) {
                if (delay > 0) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                String event = "event: message\nid: " + i + "\ndata: chunk-" + i + "\n\n";
                writeAndFlush(output, event);
            }
            writeAndFlush(output, "data: [DONE]\n\n");
        } finally {
            output.close();
        }
    }

    private static void handleJson(HttpExchange exchange) throws IOException {
        byte[] content = "{\"name\":\"张三\",\"age\":18}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        writeResponse(exchange, 200, content);
    }

    private static void handleRetry(HttpExchange exchange) throws IOException {
        byte[] requestBody = readAll(exchange.getRequestBody());
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        String key = params.containsKey("key") ? params.get("key") : "default";
        int fail = params.containsKey("fail") ? Integer.parseInt(params.get("fail")) : 0;
        int code = params.containsKey("code") ? Integer.parseInt(params.get("code")) : 503;
        java.util.concurrent.atomic.AtomicInteger counter = RETRY_COUNTERS.get(key);
        if (counter == null) {
            java.util.concurrent.atomic.AtomicInteger created = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger existing = RETRY_COUNTERS.putIfAbsent(key, created);
            counter = existing == null ? created : existing;
        }
        int attempt = counter.incrementAndGet();
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        if (attempt <= fail) {
            if (params.containsKey("retryAfter")) {
                exchange.getResponseHeaders().set("Retry-After", params.get("retryAfter"));
            }
            writeResponse(exchange, code, ("retry-fail-" + attempt).getBytes(StandardCharsets.UTF_8));
            return;
        }
        String body = "retry-ok-" + attempt + "|body=" + new String(requestBody, StandardCharsets.UTF_8)
                + "|method=" + exchange.getRequestMethod();
        writeResponse(exchange, 200, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void handleCookie(HttpExchange exchange) throws IOException {
        readAll(exchange.getRequestBody());
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/set")) {
            exchange.getResponseHeaders().add("Set-Cookie", "sid=abc; Path=/; HttpOnly");
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            writeResponse(exchange, 200, "cookie-set".getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (path.endsWith("/redirect")) {
            exchange.getResponseHeaders().add("Set-Cookie", "r=fromredirect; Path=/");
            exchange.getResponseHeaders().set("Location", "/echo?from=cookie");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        exchange.sendResponseHeaders(404, -1);
    }

    private static void handleSlowBody(HttpExchange exchange) throws IOException {
        Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
        int size = params.containsKey("size") ? Integer.parseInt(params.get("size")) : 65536;
        long delay = params.containsKey("delay") ? Long.parseLong(params.get("delay")) : 20L;
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        exchange.sendResponseHeaders(200, size);
        OutputStream output = exchange.getResponseBody();
        byte[] chunk = new byte[1024];
        int written = 0;
        try {
            while (written < size) {
                int len = Math.min(chunk.length, size - written);
                for (int i = 0; i < len; i++) {
                    chunk[i] = (byte) ((written + i) % 251);
                }
                output.write(chunk, 0, len);
                output.flush();
                written += len;
                if (delay > 0 && written < size) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        } finally {
            output.close();
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> params = new java.util.LinkedHashMap<String, String>();
        if (query == null || query.length() == 0) {
            return params;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            params.put(pair.substring(0, eq), pair.substring(eq + 1));
        }
        return params;
    }

    private static void writeAndFlush(OutputStream output, String text) throws IOException {
        output.write(text.getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    private static void writeResponse(HttpExchange exchange, int code, byte[] body) throws IOException {
        exchange.sendResponseHeaders(code, body.length);
        OutputStream output = exchange.getResponseBody();
        output.write(body);
        output.close();
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        GZIPOutputStream gzip = new GZIPOutputStream(output);
        gzip.write(data);
        gzip.close();
        return output.toByteArray();
    }
}
