package com.tingfeng.util.java.base.net.soap.wsdl;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.impl.WsdlCache;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * WSDL HTTP 加载、安全策略与 WsdlCache 并发测试（F-10、P-07）。
 */
public class WsdlCacheTest {

    private static final String SIMPLE_WSDL =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<wsdl:definitions xmlns:wsdl=\"http://schemas.xmlsoap.org/wsdl/\""
            + " xmlns:soap=\"http://schemas.xmlsoap.org/wsdl/soap/\""
            + " xmlns:tns=\"http://example.com/http\""
            + " targetNamespace=\"http://example.com/http\">"
            + "<wsdl:message name=\"Req\"><wsdl:part name=\"p\" element=\"tns:ReqEl\"/></wsdl:message>"
            + "<wsdl:message name=\"Resp\"><wsdl:part name=\"p\" element=\"tns:RespEl\"/></wsdl:message>"
            + "<wsdl:portType name=\"PT\"><wsdl:operation name=\"op\">"
            + "<wsdl:input message=\"tns:Req\"/><wsdl:output message=\"tns:Resp\"/>"
            + "</wsdl:operation></wsdl:portType>"
            + "<wsdl:binding name=\"B\" type=\"tns:PT\">"
            + "<soap:binding style=\"document\" transport=\"http://schemas.xmlsoap.org/soap/http\"/>"
            + "<wsdl:operation name=\"op\"><soap:operation soapAction=\"urn:op\"/>"
            + "<wsdl:input><soap:body use=\"literal\"/></wsdl:input>"
            + "<wsdl:output><soap:body use=\"literal\"/></wsdl:output></wsdl:operation></wsdl:binding>"
            + "<wsdl:service name=\"S\"><wsdl:port name=\"P\" binding=\"tns:B\">"
            + "<soap:address location=\"http://localhost/soap\"/></wsdl:port></wsdl:service>"
            + "</wsdl:definitions>";

    private HttpServer server;
    private HttpClient httpClient;
    private final AtomicInteger requestCount = new AtomicInteger();
    private volatile String body = SIMPLE_WSDL;
    private volatile int status = 200;

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                requestCount.incrementAndGet();
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/wsdl+xml; charset=UTF-8");
                exchange.sendResponseHeaders(status, data.length);
                OutputStream out = exchange.getResponseBody();
                try {
                    out.write(data);
                } finally {
                    out.close();
                }
            }
        });
        server.start();
        httpClient = HttpClient.builder().build();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (httpClient != null) {
            httpClient.close();
        }
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    @Test
    public void singleFlightConcurrency() throws Exception {
        final WsdlCache cache = new WsdlCache(httpClient, 16, 0L);
        final String location = url("/service.wsdl");
        final int threads = 16;
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        final List<WsdlDefinition> results = new ArrayList<WsdlDefinition>();
        final List<Throwable> errors = new ArrayList<Throwable>();
        for (int i = 0; i < threads; i++) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        start.await();
                        synchronized (results) {
                            results.add(cache.get(location));
                        }
                    } catch (Throwable t) {
                        synchronized (errors) {
                            errors.add(t);
                        }
                    } finally {
                        done.countDown();
                    }
                }
            }).start();
        }
        start.countDown();
        done.await();
        assertTrue("errors: " + errors, errors.isEmpty());
        assertEquals(threads, results.size());
        for (WsdlDefinition definition : results) {
            assertSame(results.get(0), definition);
        }
        assertEquals(1, requestCount.get());
        assertEquals("op", results.get(0).getPorts().get(0).getOperation("op").getOperationName());
    }

    @Test
    public void ttlRefresh() throws Exception {
        WsdlCache cache = new WsdlCache(httpClient, 8, 60L);
        String location = url("/ttl.wsdl");
        assertNotNull(cache.get(location));
        assertEquals(1, requestCount.get());
        Thread.sleep(100L);
        assertNotNull(cache.get(location));
        assertEquals(2, requestCount.get());
    }

    @Test
    public void maxEntriesEviction() {
        WsdlCache cache = new WsdlCache(httpClient, 1, 0L);
        assertNotNull(cache.get(url("/first.wsdl")));
        assertNotNull(cache.get(url("/second.wsdl")));
        assertEquals(2, requestCount.get());
        assertNotNull(cache.get(url("/first.wsdl")));
        assertEquals(3, requestCount.get());
    }

    @Test
    public void failureIsNotCached() {
        WsdlCache cache = new WsdlCache(httpClient, 8, 0L);
        final String location = url("/flaky.wsdl");
        status = 404;
        try {
            cache.get(location);
            fail("expected SoapException on HTTP 404");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("404"));
        }
        status = 200;
        assertNotNull(cache.get(location));
        assertEquals(2, requestCount.get());
    }

    @Test
    public void httpSameOriginImport() {
        String root = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<wsdl:definitions xmlns:wsdl=\"http://schemas.xmlsoap.org/wsdl/\""
                + " xmlns:tns=\"http://example.com/remote\" targetNamespace=\"http://example.com/remote\">"
                + "<wsdl:import namespace=\"http://example.com/remote\" location=\"imported.wsdl\"/>"
                + "<wsdl:service name=\"RootService\"><wsdl:port name=\"RootPort\" binding=\"tns:B\">"
                + "<wsdl:documentation/></wsdl:port></wsdl:service></wsdl:definitions>";
        String imported = SIMPLE_WSDL.replace("http://example.com/http", "http://example.com/remote");
        final String[] bodies = {root, imported};
        server.removeContext("/");
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                requestCount.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                String dataStr = path.endsWith("imported.wsdl") ? bodies[1] : bodies[0];
                byte[] data = dataStr.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/wsdl+xml");
                exchange.sendResponseHeaders(200, data.length);
                OutputStream out = exchange.getResponseBody();
                try {
                    out.write(data);
                } finally {
                    out.close();
                }
            }
        });
        WsdlDefinition definition = new WsdlCache(httpClient, 8, 0L).get(url("/root.wsdl"));
        assertNotNull(definition.findOperation("op"));
        assertEquals(2, requestCount.get());
    }

    @Test
    public void rejectTooManyImportedDocuments() {
        server.removeContext("/");
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                requestCount.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                int index = Integer.parseInt(path.replaceAll("[^0-9]", ""));
                String importLine = index < 100
                        ? "<wsdl:import namespace=\"http://example.com/chain\" location=\"doc"
                                + (index + 1) + ".wsdl\"/>" : "";
                String doc = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<wsdl:definitions xmlns:wsdl=\"http://schemas.xmlsoap.org/wsdl/\""
                        + " targetNamespace=\"http://example.com/chain\">"
                        + importLine + "</wsdl:definitions>";
                byte[] data = doc.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, data.length);
                OutputStream out = exchange.getResponseBody();
                try {
                    out.write(data);
                } finally {
                    out.close();
                }
            }
        });
        try {
            new WsdlCache(httpClient, 8, 0L).get(url("/doc0.wsdl"));
            fail("expected SoapException when document limit exceeded");
        } catch (SoapException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("document limit"));
        }
        assertTrue("expected at least 64 fetched documents, got " + requestCount.get(),
                requestCount.get() >= 64);
    }

    @Test
    public void rejectCrossOriginImport() throws IOException {
        final HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        other.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                byte[] data = SIMPLE_WSDL.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, data.length);
                OutputStream out = exchange.getResponseBody();
                try {
                    out.write(data);
                } finally {
                    out.close();
                }
            }
        });
        other.start();
        try {
            String cross = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<wsdl:definitions xmlns:wsdl=\"http://schemas.xmlsoap.org/wsdl/\""
                    + " targetNamespace=\"http://example.com/cross\">"
                    + "<wsdl:import namespace=\"http://example.com/http\" location=\""
                    + "http://127.0.0.1:" + other.getAddress().getPort() + "/service.wsdl\"/>"
                    + "</wsdl:definitions>";
            server.removeContext("/");
            server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
                @Override
                public void handle(HttpExchange exchange) throws IOException {
                    byte[] data = cross.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, data.length);
                    OutputStream out = exchange.getResponseBody();
                    try {
                        out.write(data);
                    } finally {
                        out.close();
                    }
                }
            });
            try {
                new WsdlCache(httpClient, 8, 0L).get(url("/cross.wsdl"));
                fail("expected SoapException for cross-origin import");
            } catch (SoapException e) {
                assertTrue(e.getMessage().contains("origin"));
            }
        } finally {
            other.stop(0);
        }
    }
}
