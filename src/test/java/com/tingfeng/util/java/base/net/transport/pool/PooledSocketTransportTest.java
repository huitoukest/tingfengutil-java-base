package com.tingfeng.util.java.base.net.transport.pool;

import com.tingfeng.util.java.base.net.HttpCancelledException;
import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.HttpMethod;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.HttpTimeoutException;
import com.tingfeng.util.java.base.net.MultipartBody;
import com.tingfeng.util.java.base.net.RequestBody;
import com.tingfeng.util.java.base.net.sse.Sse;
import com.tingfeng.util.java.base.net.sse.SseCallback;
import com.tingfeng.util.java.base.net.sse.SseEvent;
import com.tingfeng.util.java.base.net.sse.SseResult;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import com.tingfeng.util.java.base.net.transport.CancelToken;
import com.tingfeng.util.java.base.net.transport.TransportRequest;
import com.tingfeng.util.java.base.net.transport.TransportResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * PooledSocketTransport 连接池传输集成测试（本地 MockHttpServer，零外网依赖）。
 *
 * @author huitoukest
 */
public class PooledSocketTransportTest {

    private MockHttpServer server;
    private PooledSocketTransport transport;

    @Before
    public void setUp() throws Exception {
        server = MockHttpServer.start();
        transport = new PooledSocketTransport();
    }

    @After
    public void tearDown() {
        if (transport != null) {
            transport.close();
        }
        if (server != null) {
            server.close();
        }
    }

    private HttpClient client() {
        return client(transport, HttpConfig.defaults());
    }

    private HttpClient client(PooledSocketTransport t, HttpConfig config) {
        return HttpClient.builder()
                .config(config)
                .baseUrl(server.getBaseUrl())
                .transport(t)
                .build();
    }

    private static void readFully(InputStream in) throws IOException {
        byte[] buffer = new byte[4096];
        while (in.read(buffer) != -1) {
            // drain
        }
    }

    private static String readUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private TransportRequest request(HttpMethod method, String url, HttpHeaders headers,
                                     RequestBody body, HttpConfig config, CancelToken token) throws Exception {
        return new TransportRequest(method, new URL(url), headers, body, config, token);
    }

    // ==================== 配置与统计 ====================

    @Test
    public void testPoolConfigDefaultsValidationAndToBuilder() {
        ConnectionPoolConfig defaults = ConnectionPoolConfig.defaults();
        assertEquals(64, defaults.getMaxTotal());
        assertEquals(8, defaults.getMaxPerRoute());
        assertEquals(60000L, defaults.getIdleTimeoutMillis());
        assertEquals(5000L, defaults.getAcquireTimeoutMillis());

        ConnectionPoolConfig custom = ConnectionPoolConfig.builder()
                .maxTotal(10).maxPerRoute(3).idleTimeoutMillis(1000).acquireTimeoutMillis(0).build();
        assertEquals(10, custom.getMaxTotal());
        assertEquals(3, custom.getMaxPerRoute());
        assertEquals(1000L, custom.getIdleTimeoutMillis());
        assertEquals(0L, custom.getAcquireTimeoutMillis());
        assertEquals(custom, custom.toBuilder().build());
        assertEquals(3, custom.toBuilder().build().getMaxPerRoute());

        try {
            ConnectionPoolConfig.builder().maxTotal(0);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            ConnectionPoolConfig.builder().maxPerRoute(0);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            ConnectionPoolConfig.builder().idleTimeoutMillis(-1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            ConnectionPoolConfig.builder().acquireTimeoutMillis(-1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        assertEquals(ConnectionPoolConfig.defaults(), transport.getPoolConfig());
    }

    @Test
    public void testInitialPoolStats() {
        ConnectionPoolStats stats = transport.getPoolStats();
        assertEquals(0L, stats.getCreatedCount());
        assertEquals(0L, stats.getReusedCount());
        assertEquals(0L, stats.getClosedCount());
        assertEquals(0L, stats.getEvictedCount());
        assertEquals(0, stats.getIdleCount());
        assertEquals(0, stats.getInUseCount());
        assertEquals(0, stats.getTotalOpenCount());
    }

    @Test
    public void testUnsupportedProtocol() throws Exception {
        try {
            transport.execute(request(HttpMethod.GET, "ftp://127.0.0.1/file", null, null,
                    HttpConfig.defaults(), null));
            fail("expected IOException/IllegalArgumentException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("http") || expected.getMessage().contains("https"));
        }
    }

    // ==================== 方法 / 头 / 请求体 ====================

    @Test
    public void testAllMethodsQueryAndHeaders() throws Exception {
        HttpClient http = client();
        HttpResponse get = http.get("/echo").query("a", "中文 值").rawQuery("b=2")
                .header("X-Custom", "v1").header("X-Custom", "v2").execute();
        String body = get.getBodyAsString();
        assertEquals(200, get.getStatus());
        assertTrue(body.contains("method=GET"));
        assertTrue(body.contains("uri=/echo?a=%E4%B8%AD%E6%96%87+%E5%80%BC&b=2"));
        assertTrue(body.contains("header-X-custom=[v2]"));
        assertTrue(body.contains("header-Host=[127.0.0.1:" + server.getPort() + "]"));

        // 多行同名头由传输层逐行写出
        HttpHeaders multi = HttpHeaders.builder().add("X-Multi", "v1").add("X-Multi", "v2").build();
        TransportResponse multiResp = transport.execute(request(HttpMethod.GET,
                server.getUrl("/echo"), multi, null, HttpConfig.defaults(), null));
        assertTrue(readUtf8(multiResp.getBody()).contains("header-X-multi=[v1, v2]"));
        multiResp.close();

        String putEcho = http.put("/echo").body("put-data").execute().getBodyAsString();
        assertTrue(putEcho.contains("method=PUT"));
        assertTrue(putEcho.contains("body=put-data"));

        String deleteEcho = http.delete("/echo").body("delete-data").execute().getBodyAsString();
        assertTrue(deleteEcho.contains("method=DELETE"));
        assertTrue(deleteEcho.contains("body=delete-data"));

        HttpResponse head = http.head("/echo").execute();
        assertEquals(200, head.getStatus());
        assertEquals("", head.getBodyAsString());

        HttpResponse options = http.options("/echo").execute();
        assertTrue(options.getBodyAsString().contains("method=OPTIONS"));
    }

    @Test
    public void testRequestBodiesFormBytesStreamChunkedAndMultipart() throws Exception {
        HttpClient http = client();
        Map<String, String> form = new HashMap<String, String>();
        form.put("k", "v 中");
        form.put("n", "2");
        String formEcho = http.post("/echo").form(form).execute().getBodyAsString();
        assertTrue(formEcho.contains("body=k=v+%E4%B8%AD&n=2"));
        assertTrue(formEcho.contains("application/x-www-form-urlencoded"));

        byte[] raw = new byte[512];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (byte) (i & 0xff);
        }
        HttpResponse bytesResponse = http.post("/echo").body(RequestBody.bytes(raw, "application/octet-stream"))
                .execute();
        String bytesEcho = bytesResponse.getBodyAsString();
        assertTrue(bytesEcho.contains("method=POST"));
        assertTrue(bytesEcho.contains("Content-length=[" + raw.length + "]"));
        // 回显文本包含二进制字节，直接检查请求头长度声明即可，避免字符集替换干扰

        HttpResponse streamResponse = http.post("/echo")
                .body(RequestBody.stream(new ByteArrayInputStream("stream-chunked-body".getBytes(StandardCharsets.UTF_8)),
                        -1L, "text/plain"))
                .execute();
        String streamEcho = streamResponse.getBodyAsString();
        assertTrue(streamEcho.contains("body=stream-chunked-body"));
        assertTrue(streamEcho.contains("Transfer-encoding=[chunked]") || streamEcho.contains("Transfer-Encoding=[chunked]"));

        MultipartBody multipart = MultipartBody.builder()
                .text("field", "value")
                .bytes("file", "a.bin", "application/octet-stream", "payload".getBytes(StandardCharsets.UTF_8))
                .build();
        String multipartEcho = http.post("/echo").body(multipart).execute().getBodyAsString();
        assertTrue(multipartEcho.contains("body=--" + multipart.getBoundary()));
        assertTrue(multipartEcho.contains("name=\"field\""));
        assertTrue(multipartEcho.contains("payload"));
    }

    // ==================== 解压 / 状态 / 重定向 / SSE ====================

    @Test
    public void testDecompressionStatusAndRedirects() {
        HttpClient http = client();
        assertEquals("gzip-response-content", http.get("/gzip").execute().getBodyAsString());
        assertEquals("deflate-response-content", http.get("/deflate").execute().getBodyAsString());

        assertEquals(404, http.get("/status/404").ignoreStatus(true).execute().getStatus());
        assertEquals(500, http.get("/status/500").ignoreStatus(true).execute().getStatus());
        HttpResponse noContent = http.get("/status/204").execute();
        assertEquals(204, noContent.getStatus());
        assertEquals("", noContent.getBodyAsString());

        assertTrue(http.get("/redirect/302").execute().getBodyAsString().contains("uri=/echo?from=redirect"));
        assertTrue(http.get("/redirect/303").execute().getBodyAsString().contains("uri=/echo?from=redirect"));
        assertTrue(http.get("/redirect/307").execute().getBodyAsString().contains("uri=/echo?from=redirect"));
    }

    @Test
    public void testSseStreaming() {
        final List<String> data = new ArrayList<String>();
        SseResult result = Sse.read(client().get("/sse?count=3&delay=5").execute(), new SseCallback() {
            @Override
            public boolean onEvent(SseEvent event) {
                data.add(event.getData());
                return true;
            }

            @Override
            public void onComment(String comment) {
            }

            @Override
            public void onComplete() {
            }
        });
        assertEquals(Arrays.asList("chunk-0", "chunk-1", "chunk-2", "[DONE]"), data);
        assertEquals(4, result.getEventCount());
    }

    // ==================== 连接复用与空闲淘汰 ====================

    @Test
    public void testConnectionReuseAndKeepAliveFalse() {
        HttpClient http = client();
        assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
        assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
        assertEquals(1, server.getRemotePorts().size());
        assertEquals(1L, transport.getPoolStats().getCreatedCount());
        assertTrue(transport.getPoolStats().getReusedCount() >= 1L);
        assertEquals(1, transport.getPoolStats().getIdleCount());

        PooledSocketTransport noKeepAlive = new PooledSocketTransport();
        try {
            HttpClient clientNoKeepAlive = client(noKeepAlive, HttpConfig.builder().keepAlive(false).build());
            assertTrue(clientNoKeepAlive.get("/echo").execute().getBodyAsString().contains("method=GET"));
            assertTrue(clientNoKeepAlive.get("/echo").execute().getBodyAsString().contains("method=GET"));
            assertTrue(server.getRemotePorts().size() >= 2);
            assertEquals(0, noKeepAlive.getPoolStats().getIdleCount());
            assertEquals(2L, noKeepAlive.getPoolStats().getCreatedCount());
        } finally {
            noKeepAlive.close();
        }
    }

    @Test
    public void testIdleTimeoutEviction() throws Exception {
        PooledSocketTransport shortIdle = new PooledSocketTransport(
                ConnectionPoolConfig.builder().idleTimeoutMillis(120).build());
        try {
            HttpClient http = client(shortIdle, HttpConfig.defaults());
            assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
            assertEquals(1, server.getRemotePorts().size());
            Thread.sleep(250);
            assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
            assertEquals(2, server.getRemotePorts().size());
            ConnectionPoolStats stats = shortIdle.getPoolStats();
            assertEquals(2L, stats.getCreatedCount());
            assertTrue(stats.getEvictedCount() >= 1L);
            assertEquals(stats.getCreatedCount(), stats.getClosedCount() + stats.getTotalOpenCount());
        } finally {
            shortIdle.close();
        }
    }

    @Test
    public void testCloseTransportRejectsFurtherExecute() throws Exception {
        HttpClient http = client();
        assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
        assertEquals(1, transport.getPoolStats().getIdleCount());
        transport.close();
        transport.close(); // 幂等
        assertEquals(0, transport.getPoolStats().getIdleCount());
        assertTrue(transport.getPoolStats().getClosedCount() >= 1L);
        try {
            transport.execute(request(HttpMethod.GET, server.getUrl("/echo"), null, null,
                    HttpConfig.defaults(), null));
            fail("expected IOException('transport closed')");
        } catch (IOException e) {
            assertEquals("transport closed", e.getMessage());
        }
    }

    // ==================== 并发与限额 ====================

    @Test
    public void testConcurrentRequestsNoLeak() throws Exception {
        final HttpClient http = client();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> futures = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 16; i++) {
                final int index = i;
                futures.add(pool.submit(new Callable<Integer>() {
                    @Override
                    public Integer call() {
                        HttpResponse response = http.get("/echo").query("i", String.valueOf(index)).execute();
                        String body = response.getBodyAsString();
                        assertTrue(body.contains("uri=/echo?i=" + index));
                        return response.getStatus();
                    }
                }));
            }
            for (Future<Integer> future : futures) {
                assertEquals(Integer.valueOf(200), future.get(20, TimeUnit.SECONDS));
            }
            ConnectionPoolStats stats = transport.getPoolStats();
            assertEquals(0, stats.getInUseCount());
            assertEquals(stats.getCreatedCount(), stats.getClosedCount() + stats.getTotalOpenCount());
            assertTrue(stats.getCreatedCount() <= 8L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void testMaxPerRouteAndMaxTotalQueueing() throws Exception {
        final PooledSocketTransport limited = new PooledSocketTransport(
                ConnectionPoolConfig.builder().maxTotal(2).maxPerRoute(2).acquireTimeoutMillis(5000).build());
        try {
            final HttpClient http = client(limited, HttpConfig.defaults());
            ExecutorService pool = Executors.newFixedThreadPool(6);
            try {
                List<Future<Integer>> futures = new ArrayList<Future<Integer>>();
                for (int i = 0; i < 6; i++) {
                    futures.add(pool.submit(new Callable<Integer>() {
                        @Override
                        public Integer call() {
                            HttpResponse r = http.get("/slow?delay=120").execute();
                            assertEquals("slow-done", r.getBodyAsString());
                            return r.getStatus();
                        }
                    }));
                }
                for (Future<Integer> future : futures) {
                    assertEquals(Integer.valueOf(200), future.get(20, TimeUnit.SECONDS));
                }
                ConnectionPoolStats stats = limited.getPoolStats();
                assertTrue(stats.getCreatedCount() <= 2L);
                assertEquals(0, stats.getInUseCount());
                assertEquals(stats.getCreatedCount(), stats.getClosedCount() + stats.getTotalOpenCount());
            } finally {
                pool.shutdownNow();
            }
        } finally {
            limited.close();
        }
    }

    @Test
    public void testAcquireTimeoutWhenPoolFull() throws Exception {
        final PooledSocketTransport limited = new PooledSocketTransport(
                ConnectionPoolConfig.builder().maxTotal(1).maxPerRoute(1).acquireTimeoutMillis(0).build());
        try {
            final HttpConfig config = HttpConfig.builder().poolAcquireTimeout(200).readTimeout(5000).build();
            final HttpClient http = client(limited, config);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final CountDownLatch started = new CountDownLatch(1);
                Future<Integer> holder = pool.submit(new Callable<Integer>() {
                    @Override
                    public Integer call() {
                        HttpResponse response = http.get("/slow?delay=1200").execute();
                        started.countDown();
                        return response.getStatus();
                    }
                });
                Thread.sleep(150);
                try {
                    limited.execute(request(HttpMethod.GET, server.getUrl("/echo"), null, null, config, null));
                    fail("expected pool acquire HttpTimeoutException");
                } catch (HttpTimeoutException e) {
                    assertTrue(e.getMessage().contains("pool"));
                    assertTrue(e.getMessage().contains("127.0.0.1"));
                }
                assertEquals(Integer.valueOf(200), holder.get(10, TimeUnit.SECONDS));
            } finally {
                pool.shutdownNow();
            }
        } finally {
            limited.close();
        }
    }

    // ==================== 响应体帧与提前关闭 ====================

    @Test
    public void testChunkedAndLargeFixedBody() throws Exception {
        HttpClient http = client();
        String sse = readUtf8(http.get("/sse?count=3&delay=2").execute().getBody(true));
        assertTrue(sse.contains("data: chunk-0"));
        assertTrue(sse.contains("data: [DONE]"));

        int size = 200000;
        byte[] large = http.get("/large?size=" + size).execute().getBodyAsBytes();
        assertEquals(size, large.length);
        for (int i = 0; i < size; i++) {
            assertEquals((byte) (i % 251), large[i]);
        }

        InputStream stream = http.get("/large?size=" + size).execute().getBody(true);
        try {
            byte[] buffer = new byte[4096];
            ByteArrayOutputStream collected = new ByteArrayOutputStream();
            int n;
            while ((n = stream.read(buffer)) != -1) {
                collected.write(buffer, 0, n);
            }
            assertArrayEquals(large, collected.toByteArray());
        } finally {
            stream.close();
        }
        // 完整读取后连接可复用
        assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
        assertTrue(transport.getPoolStats().getReusedCount() >= 1L);
    }

    @Test
    public void testEarlyCloseDoesNotReuseConnection() throws Exception {
        HttpClient http = client();
        TransportRequest req = request(HttpMethod.GET, server.getUrl("/large?size=100000"),
                null, null, HttpConfig.defaults(), null);
        TransportResponse response = transport.execute(req);
        InputStream in = response.getBody();
        assertEquals(0, in.read());
        response.close();
        assertEquals(0L, transport.getPoolStats().getReusedCount());
        assertEquals(1L, transport.getPoolStats().getClosedCount());

        // 提前关闭后仍可正常发起新请求
        assertEquals(200, http.get("/echo").execute().getStatus());
        assertEquals(2L, transport.getPoolStats().getCreatedCount());
    }

    @Test
    public void testHeadNoBodyDoesNotPoisonConnection() {
        HttpClient http = client();
        assertEquals("", http.head("/echo").execute().getBodyAsString());
        assertTrue(http.get("/echo").execute().getBodyAsString().contains("method=GET"));
        assertEquals(1, server.getRemotePorts().size());
    }

    // ==================== 超时与取消 ====================

    @Test
    public void testReadTimeoutAndCallTimeout() throws Exception {
        HttpConfig readConfig = HttpConfig.builder().readTimeout(200).build();
        try {
            client(transport, readConfig).get("/slow?delay=800").execute();
            fail("expected read timeout");
        } catch (HttpTimeoutException expected) {
            assertNotNull(expected.getMessage());
        }

        HttpConfig callConfig = HttpConfig.builder().callTimeout(200).readTimeout(5000).build();
        try {
            transport.execute(request(HttpMethod.GET, server.getUrl("/slow?delay=900"),
                    null, null, callConfig, null));
            fail("expected call timeout");
        } catch (HttpTimeoutException expected) {
            assertTrue(expected.getMessage().contains("call timeout"));
        }
        assertEquals(0, transport.getPoolStats().getInUseCount());
    }

    @Test
    public void testCancelTokenBeforeAndDuringRequest() throws Exception {
        CancelToken preCancelled = new CancelToken();
        preCancelled.cancel();
        try {
            transport.execute(request(HttpMethod.GET, server.getUrl("/echo"), null, null,
                    HttpConfig.defaults(), preCancelled));
            fail("expected HttpCancelledException");
        } catch (HttpCancelledException expected) {
            // ok
        }

        final CancelToken token = new CancelToken();
        final TransportRequest slow = request(HttpMethod.GET, server.getUrl("/slow?delay=1500"),
                null, null, HttpConfig.builder().readTimeout(5000).build(), token);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<TransportResponse> future = executor.submit(new Callable<TransportResponse>() {
                @Override
                public TransportResponse call() throws Exception {
                    return transport.execute(slow);
                }
            });
            Thread.sleep(150);
            token.cancel();
            try {
                future.get(5, TimeUnit.SECONDS);
                fail("expected HttpCancelledException");
            } catch (java.util.concurrent.ExecutionException e) {
                assertTrue("unexpected cause: " + e.getCause(),
                        e.getCause() instanceof HttpCancelledException
                                || e.getCause() instanceof IOException);
            }
            assertEquals(0, transport.getPoolStats().getInUseCount());
        } finally {
            executor.shutdownNow();
        }
    }

    // ==================== HTTP 代理绝对路径请求行 ====================

    @Test
    public void testHttpProxyAbsoluteRequestTarget() throws Exception {
        final AtomicReference<String> requestLine = new AtomicReference<String>();
        ServerSocket proxyServer = new ServerSocket(0);
        ExecutorService proxyExecutor = Executors.newSingleThreadExecutor();
        try {
            proxyExecutor.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    Socket socket = proxyServer.accept();
                    try {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(
                                socket.getInputStream(), StandardCharsets.ISO_8859_1));
                        requestLine.set(reader.readLine());
                        String line;
                        while ((line = reader.readLine()) != null && line.length() > 0) {
                            // consume headers
                        }
                        byte[] body = "via-proxy".getBytes(StandardCharsets.UTF_8);
                        OutputStream out = socket.getOutputStream();
                        out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length
                                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                        out.write(body);
                        out.flush();
                    } finally {
                        socket.close();
                    }
                    return null;
                }
            });

            HttpConfig proxyConfig = HttpConfig.builder()
                    .proxy(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                            new InetSocketAddress("127.0.0.1", proxyServer.getLocalPort())))
                    .build();
            PooledSocketTransport proxyTransport = new PooledSocketTransport();
            try {
                HttpClient http = client(proxyTransport, proxyConfig);
                assertEquals("via-proxy", http.get("http://example.invalid/proxy/path?x=1").execute()
                        .getBodyAsString());
            } finally {
                proxyTransport.close();
            }
            assertEquals("GET http://example.invalid/proxy/path?x=1 HTTP/1.1", requestLine.get());
        } finally {
            proxyExecutor.shutdownNow();
            proxyServer.close();
        }
    }
}
