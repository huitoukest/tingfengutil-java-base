package com.tingfeng.util.java.base.net.soap.core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;

/**
 * 测试专用回环 SOAP HTTP 服务（仅使用 JDK HttpServer，不依赖其他泳道类）。
 */
final class LoopbackSoapServer implements Closeable {

    interface Handler {

        void handle(HttpExchange exchange, CapturedRequest request) throws IOException;
    }

    static final class CapturedRequest {

        final String method;
        final String uri;
        final Map<String, List<String>> headers;
        final byte[] body;

        CapturedRequest(String method, String uri, Map<String, List<String>> headers, byte[] body) {
            this.method = method;
            this.uri = uri;
            this.headers = Collections.unmodifiableMap(
                    new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER) {
                        private static final long serialVersionUID = 1L;
                        {
                            putAll(headers);
                        }
                    });
            this.body = body;
        }

        String header(String name) {
            List<String> values = headers.get(name);
            return values == null || values.isEmpty() ? null : values.get(0);
        }

        String bodyAsString() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private final HttpServer server;
    private final AtomicReference<CapturedRequest> lastRequest = new AtomicReference<CapturedRequest>();
    private volatile Handler handler;

    private LoopbackSoapServer(HttpServer server, Handler handler) {
        this.server = server;
        this.handler = handler;
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                CapturedRequest captured;
                try {
                    byte[] body = readAll(exchange.getRequestBody());
                    captured = new CapturedRequest(exchange.getRequestMethod(),
                            exchange.getRequestURI().toString(), exchange.getRequestHeaders(), body);
                } finally {
                    // 即使读取失败也尝试关闭请求
                }
                lastRequest.set(captured);
                try {
                    Handler current = LoopbackSoapServer.this.handler;
                    if (current == null) {
                        send(exchange, 200, "application/soap+xml; charset=UTF-8",
                                soap12Response("<echoResponse>OK</echoResponse>").getBytes(StandardCharsets.UTF_8),
                                false);
                    } else {
                        current.handle(exchange, captured);
                    }
                } catch (RuntimeException e) {
                    send(exchange, 500, "text/plain", e.toString().getBytes(StandardCharsets.UTF_8), false);
                }
            }
        });
        server.start();
    }

    static LoopbackSoapServer start(Handler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        return new LoopbackSoapServer(server, handler);
    }

    String url() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/soap";
    }

    CapturedRequest lastRequest() {
        return lastRequest.get();
    }

    void setHandler(Handler handler) {
        this.handler = handler;
    }

    static void send(HttpExchange exchange, int status, String contentType, byte[] body, boolean gzip)
            throws IOException {
        byte[] payload = body == null ? new byte[0] : body;
        exchange.getResponseHeaders().set("Content-Type", contentType);
        if (gzip) {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            GZIPOutputStream gzipOut = new GZIPOutputStream(compressed);
            gzipOut.write(payload);
            gzipOut.close();
            payload = compressed.toByteArray();
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
        }
        exchange.sendResponseHeaders(status, payload.length);
        OutputStream out = exchange.getResponseBody();
        try {
            out.write(payload);
        } finally {
            out.close();
        }
    }

    static String soap12Response(String bodyChildren) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap:Body>" + bodyChildren + "</soap:Body></soap:Envelope>";
    }

    static String soap11Response(String bodyChildren) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                + "<soap:Body>" + bodyChildren + "</soap:Body></soap:Envelope>";
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
