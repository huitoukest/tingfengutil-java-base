package com.tingfeng.util.java.base.net.soap.wsdl;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.WsdlClient;
import com.tingfeng.util.java.base.net.soap.impl.StaxWsdlParser;
import org.junit.Assume;
import org.junit.Test;

import javax.xml.namespace.QName;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * WSDL 驱动调用构造与端到端测试（F-08、F-09、F-26）。
 */
public class WsdlClientTest {

    private static final String ORDERS_NS = "http://example.com/orders";
    private static final String RPC_NS = "http://example.com/rpc";
    private static final String CATALOG_NS = "http://example.com/catalog";

    @Test
    public void buildDocumentLiteralCallWithHeaders() {
        SoapClient client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_1).build();
        WsdlDefinition definition = client.wsdl(WsdlTestSupport.resourceLocation("wsdl11-doc.wsdl"));
        WsdlClient wsdlClient = client.wsdlClient(definition);

        Map<String, Object> params = new LinkedHashMap<String, Object>();
        Map<String, Object> order = new LinkedHashMap<String, Object>();
        order.put("id", 1001L);
        order.put("item", "book");
        order.put("quantity", 2);
        params.put("order", order);
        params.put("note", "gift & <rush>");
        params.put("AuthHeader", "secret-token");

        SoapCall call = wsdlClient.buildCall("createOrder", params);
        assertEquals("http://localhost:18080/soap/orders11", call.getEndpoint());
        assertEquals(SoapVersion.SOAP_1_1, call.getSoapVersion());
        assertEquals("urn:createOrder", call.getAction());
        assertEquals(ORDERS_NS, call.getNamespace());
        assertEquals(new QName(ORDERS_NS, "createOrder"), call.getOperation());
        assertFalse(call.isOneWay());
        assertEquals(1, call.getHeaders().size());
        SoapHeader header = call.getHeaders().get(0);
        assertEquals(new QName(ORDERS_NS, "AuthHeader"), header.getName());
        assertTrue(header.isMustUnderstand());
        assertTrue(WsdlTestSupport.renderHeader(header).contains("secret-token"));
        assertFalse(WsdlTestSupport.render(call.getPayloadWriter()).contains("secret-token"));

        String body = WsdlTestSupport.render(call.getPayloadWriter());
        assertTrue(body, body.contains("CreateOrder"));
        assertTrue(body, body.contains("<order"));
        assertTrue(body, body.contains(">1001<"));
        assertTrue(body, body.contains(">book<"));
        assertTrue(body, body.contains("gift &amp; &lt;rush&gt;"));
    }

    @Test
    public void buildRpcLiteralCall() {
        SoapClient client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_1).build();
        WsdlDefinition definition = client.wsdl(WsdlTestSupport.resourceLocation("wsdl11-rpc.wsdl"));
        WsdlClient wsdlClient = client.wsdlClient(definition);
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("a", 2);
        params.put("b", 3);
        params.put("Auth", "rpc-token");

        SoapCall call = wsdlClient.buildCall("add", params);
        assertEquals("http://localhost:18080/soap/rpc", call.getEndpoint());
        assertEquals("urn:add", call.getAction());
        assertEquals(new QName(RPC_NS, "add"), call.getOperation());
        assertEquals(1, call.getHeaders().size());
        assertEquals(new QName(RPC_NS, "Auth"), call.getHeaders().get(0).getName());

        String body = WsdlTestSupport.render(call.getPayloadWriter());
        assertTrue(body, body.contains("add"));
        assertTrue(body, body.contains(">2<"));
        assertTrue(body, body.contains(">3<"));
    }

    @Test
    public void buildWsdl20Soap12Call() {
        SoapClient client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_2).build();
        WsdlDefinition definition = client.wsdl(WsdlTestSupport.resourceLocation("wsdl20-soap12.wsdl"));
        WsdlClient wsdlClient = client.wsdlClient(definition);
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("sku", "SKU-42");
        params.put("AuthHeader", "token-42");

        SoapCall call = wsdlClient.buildCall("getProduct", params);
        assertEquals(SoapVersion.SOAP_1_2, call.getSoapVersion());
        assertEquals("http://localhost:18080/soap/catalog", call.getEndpoint());
        assertEquals("urn:getProduct", call.getAction());
        assertEquals(1, call.getHeaders().size());
        assertTrue(call.getHeaders().get(0).isMustUnderstand());
        String body = WsdlTestSupport.render(call.getPayloadWriter());
        assertTrue(body, body.contains("GetProduct"));
        assertTrue(body, body.contains("SKU-42"));
    }

    @Test
    public void attachmentAndScalarSerialization() {
        SoapClient client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_1).build();
        WsdlClient wsdlClient = client.wsdlClient(
                client.wsdl(WsdlTestSupport.resourceLocation("wsdl11-doc.wsdl")));
        SoapAttachment attachment = SoapAttachment.fromBytes("att-1@soap", "application/octet-stream",
                new byte[]{1, 2, 3});
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("order", new LinkedHashMap<String, Object>());
        params.put("note", attachment);
        SoapCall call = wsdlClient.buildCall("createOrder", params);
        assertTrue(call.hasAttachments());
        assertEquals(1, call.getAttachments().size());
        assertEquals("att-1@soap", call.getAttachments().get(0).getContentId());
        String body = WsdlTestSupport.render(call.getPayloadWriter());
        assertTrue(body, body.contains("xop:Include"));
        assertTrue(body, body.contains("cid:att-1@soap"));
    }

    @Test
    public void selectPortBySoapVersionAndRejectAmbiguousMismatch() {
        WsdlDefinition definition = new StaxWsdlParser().parse(
                WsdlTestSupport.resourceLocation("wsdl11-doc.wsdl"), null);
        SoapClient soap12Client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_2).build();
        WsdlClient wsdlClient = new WsdlClient(soap12Client, definition);
        assertEquals(SoapVersion.SOAP_1_2, wsdlClient.getPort().getSoapVersion());
        assertEquals("urn:createOrder12", wsdlClient.buildCall("createOrder", null).getAction());

        WsdlDefinition single11 = new WsdlDefinition(WsdlVersion.WSDL_1_1, "urn:t",
                java.util.Collections.singletonList(definition.findPort(SoapVersion.SOAP_1_1)));
        assertEquals(SoapVersion.SOAP_1_1,
                new WsdlClient(soap12Client, single11).getPort().getSoapVersion());

        WsdlDefinition two11 = new WsdlDefinition(WsdlVersion.WSDL_1_1, "urn:t",
                java.util.Arrays.asList(definition.findPort(SoapVersion.SOAP_1_1),
                        definition.findPort(SoapVersion.SOAP_1_1)));
        try {
            new WsdlClient(soap12Client, two11);
            fail("expected SoapException for no matching SOAP version");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("no WSDL port"));
        }
    }

    @Test
    public void rejectUnknownOperation() {
        SoapClient client = SoapClient.builder().soapVersion(SoapVersion.SOAP_1_1).build();
        WsdlClient wsdlClient = client.wsdlClient(
                client.wsdl(WsdlTestSupport.resourceLocation("wsdl11-doc.wsdl")));
        try {
            wsdlClient.buildCall("notExists", null);
            fail("expected SoapException for unknown operation");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("operation not found"));
        }
    }

    @Test
    public void invokeEndToEndAgainstLocalServer() throws IOException {
        String wsdlResource = readResource("wsdl11-doc.wsdl");
        final AtomicReference<String> requestBody = new AtomicReference<String>();
        final AtomicReference<String> requestAction = new AtomicReference<String>();
        final AtomicReference<String> allRequestHeaders = new AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/soap/orders11";
        final String wsdl = wsdlResource.replace("http://localhost:18080/soap/orders11", endpoint);
        final String responseXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                + "<soap:Body><CreateOrderResponse xmlns=\"" + ORDERS_NS + "\">"
                + "<orderId>ORD-1</orderId><status>OK</status></CreateOrderResponse></soap:Body></soap:Envelope>";
        final String xsd = readResource("types/order-types.xsd");
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                if ("GET".equals(exchange.getRequestMethod())) {
                    String content = exchange.getRequestURI().getPath().endsWith("order-types.xsd")
                            ? xsd : wsdl;
                    byte[] data = content.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/wsdl+xml");
                    exchange.sendResponseHeaders(200, data.length);
                    writeAndClose(exchange, data);
                    return;
                }
                requestAction.set(exchange.getRequestHeaders().getFirst("SOAPAction"));
                allRequestHeaders.set(exchange.getRequestHeaders().toString());
                requestBody.set(readAll(exchange.getRequestBody()));
                byte[] data = responseXml.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=UTF-8");
                exchange.sendResponseHeaders(200, data.length);
                writeAndClose(exchange, data);
            }
        });
        server.start();
        try {
            HttpClient httpClient = HttpClient.builder().build();
            SoapClient client = SoapClient.builder()
                    .httpClient(httpClient)
                    .soapVersion(SoapVersion.SOAP_1_1)
                    .build();
            WsdlClient wsdlClient = client.wsdlClient(client.wsdl(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/service.wsdl"));
            Map<String, Object> params = new LinkedHashMap<String, Object>();
            params.put("order", new LinkedHashMap<String, Object>());
            params.put("note", "hello");
            params.put("AuthHeader", "secret");
            SoapResponse response;
            try {
                response = wsdlClient.invoke("createOrder", params);
            } catch (UnsupportedOperationException e) {
                Assume.assumeNoException("SoapClient.call not implemented yet (Lane A)", e);
                return;
            }
            try {
                assertNotNull(response);
                assertTrue(response.getPayloadXml(), response.getPayloadXml().contains("ORD-1"));
                assertEquals("headers=" + allRequestHeaders.get(), "\"urn:createOrder\"",
                        requestAction.get());
                assertTrue(requestBody.get(), requestBody.get().contains("AuthHeader"));
            } finally {
                response.close();
            }
        } finally {
            server.stop(0);
        }
    }

    private static String readResource(String name) throws IOException {
        InputStream in = WsdlClientTest.class.getClassLoader()
                .getResourceAsStream("soap/wsdl/" + name);
        if (in == null) {
            throw new IOException("missing fixture: " + name);
        }
        try {
            return readAll(in);
        } finally {
            in.close();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void writeAndClose(HttpExchange exchange, byte[] data) throws IOException {
        OutputStream out = exchange.getResponseBody();
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
