package com.tingfeng.util.java.base.net.soap.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

/**
 * 本地 SOAP Mock 服务测试基座（JDK 自带 com.sun.net.httpserver，零第三方依赖）。
 *
 * <p>特点：
 * <ul>
 *   <li>回环随机端口，{@link #start()} 返回即可用；{@link #close()} 停止服务并关闭线程池。</li>
 *   <li>根上下文统一分发，重复 {@link #handle(String, HttpHandler)} 同一路径会覆盖旧处理器，
 *       匹配时取最长注册路径前缀（便于同时注册 {@code /wsdl} 与 {@code /wsdl/import}）。</li>
 *   <li>记录每次请求数与客户端 remote port（断言 HTTP 连接复用），以及最后一次请求的元数据。</li>
 *   <li>内置常用夹具：{@code /soap}（按请求版本回显）、{@code /soap/fault}、{@code /soap/gzip}、
 *       {@code /soap/slow?delay=ms}、{@code /soap/mtom}、{@code /echo}；均可通过 handle 覆盖。</li>
 * </ul>
 *
 * <p>不缓存请求体，避免大附件/MTOM 低堆测试被 Mock 服务本身撑爆内存。
 *
 * @author huitoukest
 */
public final class MockSoapServer implements Closeable {

    private static final String SOAP_11_NS = "http://schemas.xmlsoap.org/soap/envelope/";
    private static final String SOAP_12_NS = "http://www.w3.org/2003/05/soap-envelope";

    private final HttpServer server;
    private final ExecutorService executor;
    private final Map<String, HttpHandler> handlers =
            new ConcurrentHashMap<String, HttpHandler>();
    private final Set<Integer> remotePorts = ConcurrentHashMap.newKeySet();
    private final AtomicInteger requestCount = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile RequestRecord lastRequest;

    /** 简化的处理器接口，避免总是写匿名 HttpHandler。 */
    public interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    /** 单次请求的元数据快照（不含请求体，避免大附件缓冲到堆）。 */
    public static final class RequestRecord {
        private final String method;
        private final String path;
        private final String query;
        private final int remotePort;
        private final Map<String, List<String>> headers;

        private RequestRecord(HttpExchange exchange) {
            this.method = exchange.getRequestMethod();
            this.path = exchange.getRequestURI().getPath();
            this.query = exchange.getRequestURI().getRawQuery();
            this.remotePort = exchange.getRemoteAddress().getPort();
            Map<String, List<String>> copy = new LinkedHashMap<String, List<String>>();
            for (Map.Entry<String, List<String>> entry : exchange.getRequestHeaders().entrySet()) {
                copy.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<String>(entry.getValue())));
            }
            this.headers = Collections.unmodifiableMap(copy);
        }

        public String getMethod() {
            return method;
        }

        public String getPath() {
            return path;
        }

        public String getQuery() {
            return query;
        }

        public int getRemotePort() {
            return remotePort;
        }

        public Map<String, List<String>> getHeaders() {
            return headers;
        }

        public String getHeader(String name) {
            List<String> values = headers.get(name);
            return values == null || values.isEmpty() ? null : values.get(0);
        }
    }

    private MockSoapServer() throws IOException {
        final AtomicInteger threadSeq = new AtomicInteger();
        this.executor = Executors.newCachedThreadPool(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "mock-soap-server-" + threadSeq.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            }
        });
        this.server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        this.server.setExecutor(executor);
        this.server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                dispatch(exchange);
            }
        });
        registerDefaultFixtures();
        this.server.start();
    }

    public static MockSoapServer start() throws IOException {
        return new MockSoapServer();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public String getBaseUrl() {
        return "http://127.0.0.1:" + getPort();
    }

    public String getUrl(String path) {
        if (path == null || path.length() == 0) {
            return getBaseUrl() + "/";
        }
        return getBaseUrl() + (path.charAt(0) == '/' ? path : "/" + path);
    }

    public AtomicInteger getRequestCount() {
        return requestCount;
    }

    public int getRequestCountValue() {
        return requestCount.get();
    }

    /** 返回已观察到的客户端 remote port 快照。 */
    public Set<Integer> getRemotePorts() {
        return new HashSet<Integer>(remotePorts);
    }

    public void resetRemotePorts() {
        remotePorts.clear();
    }

    public void resetRequestCount() {
        requestCount.set(0);
    }

    public RequestRecord getLastRequest() {
        return lastRequest;
    }

    /** 注册 JDK HttpHandler（同路径重复注册会覆盖）。 */
    public void handle(String path, HttpHandler handler) {
        if (handler == null) {
            throw new IllegalArgumentException("handler must not be null");
        }
        handlers.put(normalizePath(path), handler);
    }

    /** 注册简化 Handler；同路径重复注册会覆盖。 */
    public void handle(String path, final Handler handler) {
        if (handler == null) {
            throw new IllegalArgumentException("handler must not be null");
        }
        handle(path, new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                handler.handle(exchange);
            }
        });
    }

    /** 与 {@link #handle(String, HttpHandler)} 等价，便于 lambda 调用（不产生重载歧义）。 */
    public void handleHttp(String path, HttpHandler handler) {
        handle(path, handler);
    }

    /** 注册返回固定状态码/内容类型/文本体的处理器。 */
    public void handleStatic(String path, int status, String contentType, String body) {
        final byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        handleHttp(path, new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                writeResponse(exchange, status, contentType, bytes);
            }
        });
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            server.stop(0);
            executor.shutdownNow();
            handlers.clear();
        }
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        requestCount.incrementAndGet();
        remotePorts.add(exchange.getRemoteAddress().getPort());
        lastRequest = new RequestRecord(exchange);
        try {
            String requestPath = exchange.getRequestURI().getPath();
            HttpHandler handler = resolve(requestPath);
            if (handler == null) {
                writeResponse(exchange, 404, "text/plain; charset=UTF-8",
                        ("No mock handler for " + requestPath).getBytes(StandardCharsets.UTF_8));
                return;
            }
            handler.handle(exchange);
        } finally {
            exchange.close();
        }
    }

    private HttpHandler resolve(String requestPath) {
        HttpHandler best = null;
        int bestLength = -1;
        for (Map.Entry<String, HttpHandler> entry : handlers.entrySet()) {
            String prefix = entry.getKey();
            if ("/".equals(prefix)) {
                if (bestLength < 0) {
                    best = entry.getValue();
                    bestLength = 0;
                }
                continue;
            }
            if (requestPath.equals(prefix)
                    || requestPath.startsWith(prefix + "/")
                    || (prefix.endsWith("/") && requestPath.startsWith(prefix))) {
                if (prefix.length() > bestLength) {
                    best = entry.getValue();
                    bestLength = prefix.length();
                }
            }
        }
        return best;
    }

    private static String normalizePath(String path) {
        if (path == null || path.length() == 0 || "/".equals(path)) {
            return "/";
        }
        String normalized = path.charAt(0) == '/' ? path : "/" + path;
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        int queryIndex = normalized.indexOf('?');
        if (queryIndex > 0) {
            normalized = normalized.substring(0, queryIndex);
        }
        return normalized;
    }

    private void registerDefaultFixtures() {
        // /soap: 按请求信封版本回显原始请求体（测试断言请求确实到达服务端）
        handleHttp("/soap", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String requestBody = readBodyAsString(exchange);
                boolean soap11 = requestBody.contains(SOAP_11_NS);
                String envelopeNs = soap11 ? SOAP_11_NS : SOAP_12_NS;
                String responseXml = "<env:Envelope xmlns:env=\"" + envelopeNs + "\">"
                        + "<env:Body><mock:echoResponse xmlns:mock=\"urn:tingfeng:mock\">"
                        + escapeXml(requestBody)
                        + "</mock:echoResponse></env:Body></env:Envelope>";
                writeSoapResponse(exchange, 200, responseXml);
            }
        });

        // /soap/fault?version=11|12&status=500
        handleHttp("/soap/fault", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                readBody(exchange);
                String query = exchange.getRequestURI().getRawQuery();
                boolean soap11 = query != null && query.contains("version=11");
                int status = 500;
                if (query != null && query.contains("status=")) {
                    try {
                        status = Integer.parseInt(query.substring(query.indexOf("status=") + 7).split("&")[0]);
                    } catch (NumberFormatException ignored) {
                        // keep 500
                    }
                }
                String fault = soap11
                        ? soap11FaultEnvelope("Server", "Mock SOAP 1.1 fault")
                        : soap12FaultEnvelope("Receiver", "Mock SOAP 1.2 fault");
                writeSoapResponse(exchange, status, fault);
            }
        });

        // /soap/gzip: gzip 压缩的 SOAP 响应
        handleHttp("/soap/gzip", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                readBody(exchange);
                byte[] xml = simpleSoap12Envelope("<mock:gzipResponse xmlns:mock=\"urn:tingfeng:mock\">ok</mock:gzipResponse>")
                        .getBytes(StandardCharsets.UTF_8);
                byte[] gzipped = gzip(xml);
                exchange.getResponseHeaders().set("Content-Encoding", "gzip");
                exchange.getResponseHeaders().set("Content-Type", "application/soap+xml; charset=UTF-8");
                writeResponse(exchange, 200, null, gzipped);
            }
        });

        // /soap/slow?delay=ms
        handleHttp("/soap/slow", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                readBody(exchange);
                long delay = 200L;
                String query = exchange.getRequestURI().getRawQuery();
                if (query != null && query.contains("delay=")) {
                    try {
                        delay = Long.parseLong(query.substring(query.indexOf("delay=") + 6).split("&")[0]);
                    } catch (NumberFormatException ignored) {
                        // keep default
                    }
                }
                if (delay > 0) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                writeSoapResponse(exchange, 200,
                        simpleSoap12Envelope("<mock:slowResponse xmlns:mock=\"urn:tingfeng:mock\">done</mock:slowResponse>"));
            }
        });

        // /soap/mtom: MTOM/XOP multipart 响应（根部件 + 一个 cid 附件）
        handleHttp("/soap/mtom", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                readBody(exchange);
                String boundary = "mock-soap-boundary";
                String rootXml = simpleSoap12Envelope(
                        "<mock:downloadResponse xmlns:mock=\"urn:tingfeng:mock\" xmlns:xop=\"http://www.w3.org/2004/08/xop/include\">"
                                + "<mock:file><xop:Include href=\"cid:mock-attachment-1\"/></mock:file>"
                                + "</mock:downloadResponse>");
                StringBuilder builder = new StringBuilder();
                builder.append("--").append(boundary).append("\r\n");
                builder.append("Content-Type: application/xop+xml; charset=UTF-8; type=\"application/soap+xml\"\r\n");
                builder.append("Content-Transfer-Encoding: binary\r\n");
                builder.append("Content-ID: <mock-root-1>\r\n\r\n");
                builder.append(rootXml).append("\r\n");
                builder.append("--").append(boundary).append("\r\n");
                builder.append("Content-Type: application/octet-stream\r\n");
                builder.append("Content-Transfer-Encoding: binary\r\n");
                builder.append("Content-ID: <mock-attachment-1>\r\n\r\n");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(builder.toString().getBytes(StandardCharsets.UTF_8));
                for (int i = 0; i < 256; i++) {
                    out.write(i);
                }
                out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
                writeResponse(exchange, 200,
                        "multipart/related; boundary=\"" + boundary
                                + "\"; type=\"application/xop+xml\"; start=\"<mock-root-1>\"",
                        out.toByteArray());
            }
        });

        // /echo: 纯文本回显，便于 HTTP 层集成断言
        handleHttp("/echo", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                byte[] body = readBody(exchange);
                String text = "method=" + exchange.getRequestMethod()
                        + "\nuri=" + exchange.getRequestURI().toString()
                        + "\nbody=" + new String(body, StandardCharsets.UTF_8) + "\n";
                writeResponse(exchange, 200, "text/plain; charset=UTF-8", text.getBytes(StandardCharsets.UTF_8));
            }
        });
    }

    // ------------------------------------------------------------------
    // 静态响应/请求辅助方法
    // ------------------------------------------------------------------

    public static byte[] readBody(HttpExchange exchange) throws IOException {
        InputStream input = exchange.getRequestBody();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    public static String readBodyAsString(HttpExchange exchange) throws IOException {
        return new String(readBody(exchange), StandardCharsets.UTF_8);
    }

    public static void writeResponse(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        if (contentType != null) {
            exchange.getResponseHeaders().set("Content-Type", contentType);
        }
        if (body == null || body.length == 0 || status == 204 || status == 304) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, body.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(body);
            output.flush();
        } finally {
            output.close();
        }
    }

    public static void writeSoapResponse(HttpExchange exchange, int httpStatus, String envelopeXml)
            throws IOException {
        String contentType = envelopeXml != null && envelopeXml.contains(SOAP_11_NS)
                ? "text/xml; charset=UTF-8"
                : "application/soap+xml; charset=UTF-8";
        byte[] bytes = envelopeXml == null
                ? new byte[0]
                : envelopeXml.getBytes(StandardCharsets.UTF_8);
        writeResponse(exchange, httpStatus, contentType, bytes);
    }

    public static String simpleSoap12Envelope(String bodyXml) {
        return "<env:Envelope xmlns:env=\"" + SOAP_12_NS + "\"><env:Body>"
                + bodyXml + "</env:Body></env:Envelope>";
    }

    public static String soap11FaultEnvelope(String code, String reason) {
        return "<env:Envelope xmlns:env=\"" + SOAP_11_NS + "\"><env:Body>"
                + "<env:Fault><faultcode>env:" + escapeXml(code) + "</faultcode>"
                + "<faultstring>" + escapeXml(reason) + "</faultstring>"
                + "</env:Fault></env:Body></env:Envelope>";
    }

    public static String soap12FaultEnvelope(String code, String reason) {
        return "<env:Envelope xmlns:env=\"" + SOAP_12_NS + "\"><env:Body>"
                + "<env:Fault><env:Code><env:Value>env:" + escapeXml(code) + "</env:Value></env:Code>"
                + "<env:Reason><env:Text xml:lang=\"en\">" + escapeXml(reason) + "</env:Text></env:Reason>"
                + "</env:Fault></env:Body></env:Envelope>";
    }

    public static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        GZIPOutputStream gzip = new GZIPOutputStream(output);
        try {
            gzip.write(data);
        } finally {
            gzip.close();
        }
        return output.toByteArray();
    }

    public static String escapeXml(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }
}
