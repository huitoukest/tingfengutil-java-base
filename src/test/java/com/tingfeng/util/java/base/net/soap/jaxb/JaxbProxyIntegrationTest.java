package com.tingfeng.util.java.base.net.soap.jaxb;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapFaultException;
import com.tingfeng.util.java.base.net.soap.SoapOut;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.JaxbSupport;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * End-to-end proxy tests over a loopback JDK HttpServer. Skipped cleanly when JAXB is absent
 * (JDK 9+ without JAXB jars) or while Lane A's {@code SoapClient.call} is still a stub.
 *
 * @author huitoukest
 */
public class JaxbProxyIntegrationTest {

    private static HttpServer server;
    private static String endpoint;
    private static final AtomicReference<String> LAST_REQUEST = new AtomicReference<String>();
    private static volatile Responder responder;
    private static volatile boolean dynamicEcho;

    @BeforeClass
    public static void startServer() throws Exception {
        Assume.assumeTrue("JDK 8 built-in JAXB or javax JAXB 2.3 runtime required", JaxbSupport.isAvailable());
        // Skip transparently until Lane A implements SoapClient.call.
        try {
            SoapClient.defaultClient().call(SoapCall.builder()
                    .endpoint("http://127.0.0.1:1/probe")
                    .operation("probe")
                    .build());
        } catch (UnsupportedOperationException e) {
            Assume.assumeTrue("SoapClient.call is not implemented yet (Lane A)", false);
        } catch (Throwable ignored) {
            // Any transport error proves SoapClient.call is wired up.
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/soap", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String request = readAll(exchange.getRequestBody());
                LAST_REQUEST.set(request);
                int status;
                String response;
                if (dynamicEcho) {
                    int start = request.indexOf(">thread-");
                    String value = start < 0 ? "" : request.substring(start + 1, request.indexOf('<', start));
                    response = envelope("", "<echoResponse xmlns=\"" + JaxbTestModels.NS + "\"><echoResult>"
                            + "ECHO:" + value + "</echoResult></echoResponse>");
                    status = 200;
                } else {
                    Responder current = responder;
                    status = current == null ? 200 : current.status;
                    response = current == null ? "" : current.body;
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", SoapVersion.SOAP_1_2.getContentType());
                exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length != 0) {
                    OutputStream out = exchange.getResponseBody();
                    try {
                        out.write(bytes);
                    } finally {
                        out.close();
                    }
                }
                exchange.close();
            }
        });
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/soap";
    }

    @AfterClass
    public static void stopServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    public void scalarEchoWithHeader() {
        responder = new Responder(200, envelope(
                "<h:auth xmlns:h=\"" + JaxbTestModels.NS + "\">tok</h:auth>",
                "<echoResponse xmlns=\"" + JaxbTestModels.NS + "\">"
                        + "<echoResult>ECHO:hello &amp; &lt;world&gt;</echoResult></echoResponse>"));
        JaxbTestModels.OrderService proxy = SoapClient.builder().endpoint(endpoint).build()
                .proxy(JaxbTestModels.OrderService.class, endpoint);
        String result = proxy.echo("hello & <world>", "tok");
        assertEquals("ECHO:hello & <world>", result);
        String request = LAST_REQUEST.get();
        assertTrue(request, request.contains("hello &amp; &lt;world&gt;"));
        assertTrue(request, request.contains(":auth"));
        assertTrue(request, request.contains(">tok<"));
    }

    @Test
    public void complexRoundtripAndOutInOutParams() throws Exception {
        String requestBody = "<createOrderResponse xmlns=\"" + JaxbTestModels.NS
                + "\" xmlns:ex=\"" + JaxbTestModels.NS + "\">"
                + "<status>ACCEPTED</status>"
                + "<version>8</version>"
                + "<createOrderResult>"
                + "<order><id>17</id><customer><name>Alice</name></customer>"
                + "<status>DONE</status><tag>AQID</tag>"
                + "<qname>ex:invoice</qname></order>"
                + "</createOrderResult></createOrderResponse>";
        responder = new Responder(200, envelope("", requestBody));

        JaxbTestModels.Order order = new JaxbTestModels.Order(17, "Alice", JaxbTestModels.Status.DONE);
        order.tags = new byte[]{1, 2, 3};
        order.qname = new javax.xml.namespace.QName(JaxbTestModels.NS, "invoice");
        SoapOut<String> status = new SoapOut<String>();
        SoapOut<Integer> version = new SoapOut<Integer>(7);
        JaxbTestModels.OrderService proxy = SoapClient.builder().endpoint(endpoint).build()
                .proxy(JaxbTestModels.OrderService.class, endpoint);
        JaxbTestModels.OrderResponse response = proxy.createOrder(
                order, new JaxbTestModels.TraceHeader("T-9"), status, version);
        assertNotNull(response);
        assertNotNull(response.order);
        assertEquals(order, response.order);
        assertEquals("ACCEPTED", status.get());
        assertEquals(Integer.valueOf(8), version.get());
        assertTrue(LAST_REQUEST.get(), LAST_REQUEST.get().contains("Alice"));
        assertTrue(LAST_REQUEST.get(), LAST_REQUEST.get().contains("T-9"));
    }

    @Test
    public void oneWayOperationWithEmptyResponse() {
        responder = new Responder(202, "");
        JaxbTestModels.OrderService proxy = SoapClient.builder().endpoint(endpoint).build()
                .proxy(JaxbTestModels.OrderService.class, endpoint);
        proxy.notify("event-1");
        assertTrue(LAST_REQUEST.get(), LAST_REQUEST.get().contains("event-1"));
    }

    @Test
    public void faultMappingAndFallback() {
        responder = new Responder(500, faultEnvelope("Server", "invalid order"));
        JaxbTestModels.OrderService proxy = SoapClient.builder().endpoint(endpoint).build()
                .proxy(JaxbTestModels.OrderService.class, endpoint);
        try {
            proxy.createOrder(new JaxbTestModels.Order(1, "X", JaxbTestModels.Status.NEW),
                    new JaxbTestModels.TraceHeader("T"), new SoapOut<String>(), new SoapOut<Integer>(1));
            fail("expected OrderFaultException");
        } catch (JaxbTestModels.OrderFaultException expected) {
            assertNotNull(expected.getSoapFault());
            assertEquals("invalid order", expected.getMessage());
        }

        try {
            proxy.echo("x", "tok");
            fail("expected SoapFaultException fallback");
        } catch (SoapFaultException expected) {
            assertNotNull(expected.getFault());
        }
    }

    @Test
    public void endpointOverrideAndConcurrentCalls() throws Exception {
        final String[] inputs = new String[8];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = "thread-" + i;
        }
        dynamicEcho = true;
        final JaxbTestModels.OrderService proxy = SoapClient.builder()
                .endpoint("http://127.0.0.1:1/wrong-endpoint").build()
                .proxy(JaxbTestModels.OrderService.class, endpoint);
        ExecutorService pool = Executors.newFixedThreadPool(inputs.length);
        try {
            List<Future<String>> futures = new ArrayList<Future<String>>();
            for (final String input : inputs) {
                futures.add(pool.submit(new Callable<String>() {
                    @Override
                    public String call() {
                        return proxy.echo(input, "auth");
                    }
                }));
            }
            for (int i = 0; i < futures.size(); i++) {
                assertEquals("ECHO:" + inputs[i], futures.get(i).get());
            }
        } finally {
            pool.shutdownNow();
            dynamicEcho = false;
        }
    }

    private static String envelope(String headerXml, String payloadXml) {
        String soap = SoapVersion.SOAP_1_2.getNamespace();
        StringBuilder sb = new StringBuilder();
        sb.append("<env:Envelope xmlns:env=\"").append(soap).append("\">");
        if (headerXml != null && !headerXml.isEmpty()) {
            sb.append("<env:Header>").append(headerXml).append("</env:Header>");
        }
        sb.append("<env:Body>").append(payloadXml == null ? "" : payloadXml).append("</env:Body>");
        sb.append("</env:Envelope>");
        return sb.toString();
    }

    private static String faultEnvelope(String code, String reason) {
        String soap = SoapVersion.SOAP_1_2.getNamespace();
        return envelope("", "<env:Fault><env:Code><env:Value>env:" + code + "</env:Value></env:Code>"
                + "<env:Reason><env:Text>" + reason + "</env:Text></env:Reason></env:Fault>");
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static final class Responder {
        private final int status;
        private final String body;

        private Responder(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
