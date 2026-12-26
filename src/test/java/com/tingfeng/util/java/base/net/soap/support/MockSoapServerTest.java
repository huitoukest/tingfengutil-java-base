package com.tingfeng.util.java.base.net.soap.support;

import com.tingfeng.util.java.base.net.soap.bench.BenchmarkSupport;
import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;

/**
 * MockSoapServer 与 BenchmarkSupport 自测（纯 JDK，无外部网络）。
 */
public class MockSoapServerTest {

    @Test
    public void testDefaultSoapEchoAndTracking() throws Exception {
        MockSoapServer server = MockSoapServer.start();
        try {
            Assert.assertTrue(server.getPort() > 0);
            Assert.assertTrue(server.getBaseUrl().startsWith("http://127.0.0.1:"));
            Assert.assertEquals(server.getBaseUrl() + "/soap", server.getUrl("soap"));
            Assert.assertEquals(server.getBaseUrl() + "/soap", server.getUrl("/soap"));

            String request = "<env:Envelope xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\">"
                    + "<env:Body><ping>hello</ping></env:Body></env:Envelope>";
            Response resp = post(server.getUrl("/soap"), request.getBytes(StandardCharsets.UTF_8),
                    "application/soap+xml; charset=UTF-8");
            Assert.assertEquals(200, resp.status);
            Assert.assertTrue(resp.contentType.startsWith("application/soap+xml"));
            Assert.assertTrue(resp.body.contains("&lt;ping&gt;hello&lt;/ping&gt;"));
            Assert.assertTrue(resp.body.contains("http://www.w3.org/2003/05/soap-envelope"));

            Assert.assertEquals(1, server.getRequestCountValue());
            Assert.assertEquals(1, server.getRemotePorts().size());
            MockSoapServer.RequestRecord record = server.getLastRequest();
            Assert.assertNotNull(record);
            Assert.assertEquals("POST", record.getMethod());
            Assert.assertEquals("/soap", record.getPath());

            server.resetRequestCount();
            server.resetRemotePorts();
            Assert.assertEquals(0, server.getRequestCountValue());
            Assert.assertTrue(server.getRemotePorts().isEmpty());
        } finally {
            server.close();
            server.close(); // 幂等
        }
    }

    @Test
    public void testCustomHandlerOverrideAndStaticFixture() throws Exception {
        MockSoapServer server = MockSoapServer.start();
        try {
            server.handle("/soap", new MockSoapServer.Handler() {
                @Override
                public void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
                    String body = MockSoapServer.readBodyAsString(exchange);
                    Assert.assertTrue(body.contains("custom"));
                    MockSoapServer.writeSoapResponse(exchange, 202,
                            MockSoapServer.simpleSoap12Envelope("<ok>custom</ok>"));
                }
            });
            server.handleStatic("/wsdl?wsdl", 200, "text/xml; charset=UTF-8", "<definitions/>");

            Response soap = post(server.getUrl("/soap"), "custom".getBytes(StandardCharsets.UTF_8), null);
            Assert.assertEquals(202, soap.status);
            Assert.assertTrue(soap.body.contains("<ok>custom</ok>"));

            Response wsdl = get(server.getUrl("/wsdl?wsdl"));
            Assert.assertEquals(200, wsdl.status);
            Assert.assertEquals("<definitions/>", wsdl.body);
            Assert.assertEquals(2, server.getRequestCountValue());
        } finally {
            server.close();
        }
    }

    @Test
    public void testBuiltInFixtures() throws Exception {
        MockSoapServer server = MockSoapServer.start();
        try {
            Response fault11 = post(server.getUrl("/soap/fault?version=11"),
                    new byte[0], "text/xml; charset=UTF-8");
            Assert.assertEquals(500, fault11.status);
            Assert.assertTrue(fault11.contentType.startsWith("text/xml"));
            Assert.assertTrue(fault11.body.contains("SOAP 1.1 fault"));

            Response fault12 = post(server.getUrl("/soap/fault"),
                    new byte[0], "application/soap+xml; charset=UTF-8");
            Assert.assertEquals(500, fault12.status);
            Assert.assertTrue(fault12.contentType.startsWith("application/soap+xml"));
            Assert.assertTrue(fault12.body.contains("SOAP 1.2 fault"));

            Response gzip = get(server.getUrl("/soap/gzip"));
            Assert.assertEquals("gzip", gzip.contentEncoding);
            Assert.assertTrue(new String(ungzip(gzip.raw), StandardCharsets.UTF_8).contains("gzipResponse"));

            Response slow = post(server.getUrl("/soap/slow?delay=20"),
                    new byte[0], "application/soap+xml; charset=UTF-8");
            Assert.assertEquals(200, slow.status);
            Assert.assertTrue(slow.body.contains("slowResponse"));

            Response mtom = get(server.getUrl("/soap/mtom"));
            Assert.assertEquals(200, mtom.status);
            Assert.assertTrue(mtom.contentType.startsWith("multipart/related"));
            Assert.assertTrue(new String(mtom.raw, StandardCharsets.UTF_8).contains("xop:Include"));

            Response echo = post(server.getUrl("/echo"),
                    "body-text".getBytes(StandardCharsets.UTF_8), "text/plain");
            Assert.assertEquals(200, echo.status);
            Assert.assertTrue(echo.body.contains("body=body-text"));

            Response missing = get(server.getUrl("/not-registered"));
            Assert.assertEquals(404, missing.status);
        } finally {
            server.close();
        }
    }

    @Test
    public void testConcurrentRequestsAndBenchmarkSupport() throws Exception {
        MockSoapServer server = MockSoapServer.start();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Response>> tasks = new ArrayList<Callable<Response>>();
            for (int i = 0; i < 12; i++) {
                final int index = i;
                tasks.add(new Callable<Response>() {
                    @Override
                    public Response call() throws Exception {
                        return post(server.getUrl("/echo"),
                                ("req-" + index).getBytes(StandardCharsets.UTF_8), "text/plain");
                    }
                });
            }
            List<Future<Response>> futures = pool.invokeAll(tasks);
            for (Future<Response> future : futures) {
                Assert.assertEquals(200, future.get().status);
            }
            Assert.assertEquals(12, server.getRequestCountValue());

            BenchmarkSupport.Stats stats = BenchmarkSupport.measure("noop", 3, 10, new BenchmarkSupport.Task() {
                @Override
                public void run() {
                    // warmup + measured smoke
                }
            });
            Assert.assertEquals(10, stats.getIterations());
            Assert.assertTrue(stats.getMinNanos() >= 0);
            Assert.assertTrue(stats.getMedianNanos() >= stats.getMinNanos());
            Assert.assertTrue(stats.getP99Nanos() >= stats.getP95Nanos());
            Assert.assertTrue(stats.getOpsPerSecond() > 0);
        } finally {
            pool.shutdownNow();
            server.close();
        }
    }

    private static Response get(String url) throws IOException {
        return request(url, "GET", null, null);
    }

    private static Response post(String url, byte[] body, String contentType) throws IOException {
        return request(url, "POST", body, contentType);
    }

    private static Response request(String url, String method, byte[] body, String contentType)
            throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        if (body != null) {
            conn.setDoOutput(true);
            if (contentType != null) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            OutputStream out = conn.getOutputStream();
            try {
                out.write(body);
            } finally {
                out.close();
            }
        }
        int status = conn.getResponseCode();
        InputStream input = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        byte[] raw = input == null ? new byte[0] : readAll(input);
        return new Response(status, conn.getContentType(), conn.getContentEncoding(), raw);
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = input.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        input.close();
        return out.toByteArray();
    }

    private static byte[] ungzip(byte[] data) throws IOException {
        InputStream input = new GZIPInputStream(new java.io.ByteArrayInputStream(data));
        try {
            return readAll(input);
        } finally {
            input.close();
        }
    }

    private static final class Response {
        private final int status;
        private final String contentType;
        private final String contentEncoding;
        private final byte[] raw;
        private final String body;

        private Response(int status, String contentType, String contentEncoding, byte[] raw) {
            this.status = status;
            this.contentType = contentType;
            this.contentEncoding = contentEncoding;
            this.raw = raw;
            this.body = new String(raw, StandardCharsets.UTF_8);
        }
    }
}
