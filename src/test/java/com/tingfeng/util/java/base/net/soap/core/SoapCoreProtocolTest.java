package com.tingfeng.util.java.base.net.soap.core;

import com.sun.net.httpserver.HttpExchange;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.SoapResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.RawXmlCodec;
import com.tingfeng.util.java.base.net.soap.impl.StaxSoapEnvelopeCodec;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 核心 SOAP 协议与编解码测试（F-01..F-04、F-06、F-20）。
 */
public class SoapCoreProtocolTest {

    private static final String NS12 = "http://www.w3.org/2003/05/soap-envelope";
    private static final String NS11 = "http://schemas.xmlsoap.org/soap/envelope/";

    private enum Color {
        RED, BLUE
    }

    private LoopbackSoapServer server;

    @Before
    public void setUp() throws Exception {
        server = LoopbackSoapServer.start(null);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void testSoap12DefaultRequestAndResponse() throws Exception {
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapResponse response = client.call(SoapCall.builder()
                .namespace("urn:demo")
                .operation("ping")
                .action("urn:demo/ping")
                .param("id", 42)
                .build());
        try {
            assertEquals(200, response.getHttpStatus());
            assertEquals(SoapVersion.SOAP_1_2, response.getVersion());
            assertTrue(response.getPayloadXml().contains("echoResponse"));
            assertTrue(response.getPayloadXml().contains("OK"));

            LoopbackSoapServer.CapturedRequest req = server.lastRequest();
            assertEquals("POST", req.method);
            assertEquals("application/soap+xml; charset=UTF-8; action=\"urn:demo/ping\"", req.header("Content-Type"));
            assertNull(req.header("SOAPAction"));
            assertTrue(req.bodyAsString().startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));

            XMLStreamReader reader = reader(req.body);
            assertNextStart(reader, "Envelope", NS12);
            assertNextStart(reader, "Body", NS12);
            assertNextStart(reader, "ping", "urn:demo");
            assertNextStart(reader, "id", "urn:demo");
            assertEquals("42", reader.getElementText());
        } finally {
            response.close();
        }
    }

    @Test
    public void testSoap11ActionHeaderAndTextXml() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "text/xml; charset=UTF-8",
                        LoopbackSoapServer.soap11Response("<pongResponse>pong</pongResponse>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapClient client = SoapClient.builder()
                .endpoint(server.url()).soapVersion(SoapVersion.SOAP_1_1).build();
        SoapResponse response = client.call(SoapCall.builder()
                .namespace("urn:demo").operation("pong").action("urn:demo/pong").param("msg", "hi").build());
        try {
            assertEquals(SoapVersion.SOAP_1_1, response.getVersion());
            assertTrue(response.getPayloadXml().contains("pong"));
            LoopbackSoapServer.CapturedRequest req = server.lastRequest();
            assertEquals("text/xml; charset=UTF-8", req.header("Content-Type"));
            assertEquals("\"urn:demo/pong\"", req.header("SOAPAction"));
            assertTrue(req.bodyAsString().contains(NS11));
            assertFalse(req.bodyAsString().contains(NS12));
        } finally {
            response.close();
        }

        // 响应按实际信封版本识别，即使请求为 SOAP 1.1
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<mixedResponse>ok</mixedResponse>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapResponse mixed = client.call(SoapCall.builder().namespace("urn:demo").operation("pong").build());
        try {
            assertEquals(SoapVersion.SOAP_1_2, mixed.getVersion());
            assertTrue(mixed.getPayloadXml().contains("mixedResponse"));
        } finally {
            mixed.close();
        }
    }

    @Test
    public void testSoap11ActionEscaping() throws Exception {
        SoapClient client = SoapClient.builder()
                .endpoint(server.url()).soapVersion(SoapVersion.SOAP_1_1).build();
        String action = "urn:a\"b\\c";
        client.call(SoapCall.builder().namespace("urn:demo").operation("op").action(action).build()).close();
        assertEquals("\"urn:a\\\"b\\\\c\"", server.lastRequest().header("SOAPAction"));
    }

    @Test
    public void testParamsOrderedRepeatedQNameBooleanBase64EscapingUnicodeAndXmlWriter() throws Exception {
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        byte[] binary = new byte[] {1, 2, 3, 4, 5};
        String special = "<a>&\"' 中文 ✓";
        SoapResponse response = client.call(SoapCall.builder()
                .namespace("urn:demo")
                .operation("send")
                .param("item", "first")
                .param("item", "second")
                .param(new QName("urn:types", "type"), new QName("urn:qname", "OrderType"))
                .param("flag", Boolean.TRUE)
                .param("data", binary)
                .param("text", special)
                .param("color", Color.BLUE)
                .param("omitted", (Object) null)
                .param("frag", writer -> {
                    writer.writeStartElement("inner");
                    writer.writeAttribute("k", "v");
                    writer.writeCharacters("body<&");
                    writer.writeEndElement();
                })
                .build());
        try {
            assertEquals(200, response.getHttpStatus());
            XMLStreamReader reader = reader(server.lastRequest().body);
            assertNextStart(reader, "Envelope", NS12);
            assertNextStart(reader, "Body", NS12);
            assertNextStart(reader, "send", "urn:demo");
            assertNextStart(reader, "item", "urn:demo");
            assertEquals("first", reader.getElementText());
            assertNextStart(reader, "item", "urn:demo");
            assertEquals("second", reader.getElementText());
            assertNextStart(reader, "type", "urn:types");
            String qnameText = reader.getElementText();
            String[] parts = qnameText.split(":");
            assertEquals(2, parts.length);
            assertNotNull(reader.getNamespaceContext().getNamespaceURI(parts[0]));
            assertEquals("urn:qname", reader.getNamespaceContext().getNamespaceURI(parts[0]));
            assertEquals("OrderType", parts[1]);
            assertNextStart(reader, "flag", "urn:demo");
            assertEquals("true", reader.getElementText());
            assertNextStart(reader, "data", "urn:demo");
            assertEquals(Base64.getEncoder().encodeToString(binary), reader.getElementText());
            assertNextStart(reader, "text", "urn:demo");
            assertEquals(special, reader.getElementText());
            assertNextStart(reader, "color", "urn:demo");
            assertEquals("BLUE", reader.getElementText());
            assertNextStart(reader, "frag", "urn:demo");
            assertNextStart(reader, "inner", "");
            assertEquals("v", reader.getAttributeValue(null, "k"));
            assertEquals("body<&", reader.getElementText());
            reader.nextTag(); // frag END_ELEMENT
            reader.nextTag(); // send END_ELEMENT
            assertEquals(XMLStreamConstants.END_ELEMENT, reader.getEventType());
            assertEquals("send", reader.getLocalName());
            // null 参数被省略
            assertFalse(server.lastRequest().bodyAsString().contains("omitted"));
        } finally {
            response.close();
        }
    }

    @Test
    public void testHeadersMustUnderstandAndRole12And11() throws Exception {
        SoapHeader header12 = SoapHeader.of(new QName("urn:hdr", "Auth"),
                writer -> writer.writeCharacters("token"),
                true, "http://example.com/role");
        SoapClient client12 = SoapClient.builder().endpoint(server.url()).build();
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<soap:Envelope xmlns:soap=\"" + NS12 + "\" xmlns:h=\"urn:hdr\">"
                        + "<soap:Header><h:Trace>trace-1</h:Trace><h:Meta><h:K>v</h:K></h:Meta></soap:Header>"
                        + "<soap:Body><ok/></soap:Body></soap:Envelope>";
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        xml.getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapResponse resp12 = client12.call(SoapCall.builder()
                .namespace("urn:demo").operation("op").header(header12).build());
        try {
            XMLStreamReader reader = reader(server.lastRequest().body);
            assertNextStart(reader, "Envelope", NS12);
            assertNextStart(reader, "Header", NS12);
            assertNextStart(reader, "Auth", "urn:hdr");
            assertEquals("true", reader.getAttributeValue(NS12, "mustUnderstand"));
            assertEquals("http://example.com/role", reader.getAttributeValue(NS12, "role"));
            assertNull(reader.getAttributeValue(NS12, "actor"));
            assertEquals("token", reader.getElementText());

            assertEquals(2, resp12.getSoapHeaders().size());
            assertEquals(new QName("urn:hdr", "Trace"), resp12.getSoapHeaders().get(0).getName());
            assertTrue(resp12.getSoapHeaders().get(0).getXml().contains("trace-1"));
            assertEquals(new QName("urn:hdr", "Meta"), resp12.getSoapHeaders().get(1).getName());
            assertTrue(resp12.getSoapHeaders().get(1).getXml().contains("<h:K>v</h:K>"));
        } finally {
            resp12.close();
        }

        SoapClient client11 = SoapClient.builder()
                .endpoint(server.url()).soapVersion(SoapVersion.SOAP_1_1).build();
        client11.call(SoapCall.builder().namespace("urn:demo").operation("op").header(header12).build()).close();
        XMLStreamReader reader11 = reader(server.lastRequest().body);
        assertNextStart(reader11, "Envelope", NS11);
        assertNextStart(reader11, "Header", NS11);
        assertNextStart(reader11, "Auth", "urn:hdr");
        assertEquals("1", reader11.getAttributeValue(NS11, "mustUnderstand"));
        assertEquals("http://example.com/role", reader11.getAttributeValue(NS11, "actor"));
        assertNull(reader11.getAttributeValue(NS11, "role"));
    }

    @Test
    public void testStreamingPayloadMapperAndEmptyBody() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<result><value>77</value></result>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        Integer value = client.call(SoapCall.builder().namespace("urn:demo").operation("get").build(),
                (meta, payload) -> {
                    assertEquals(200, meta.getStatus());
                    assertEquals(SoapVersion.SOAP_1_2, meta.getVersion());
                    assertEquals(XMLStreamConstants.START_ELEMENT, payload.getEventType());
                    assertEquals("result", payload.getLocalName());
                    while (payload.hasNext()) {
                        if (payload.next() == XMLStreamConstants.START_ELEMENT && "value".equals(payload.getLocalName())) {
                            return Integer.valueOf(payload.getElementText());
                        }
                    }
                    return null;
                });
        assertEquals(Integer.valueOf(77), value);

        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("").getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapResponse empty = client.call(SoapCall.builder().namespace("urn:demo").operation("get").build());
        try {
            assertEquals("", empty.getPayloadXml());
            assertTrue(empty.getSoapHeaders().isEmpty());
        } finally {
            empty.close();
        }
        String emptyMapped = client.call(SoapCall.builder().namespace("urn:demo").operation("get").build(),
                (SoapResponseMeta meta, XMLStreamReader payload) ->
                        payload.getEventType() == XMLStreamConstants.END_ELEMENT ? "empty" : "unexpected");
        assertEquals("empty", emptyMapped);
    }

    @Test
    public void testMultipleBodyChildrenAndPayloadWriter() throws Exception {
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapResponse response = client.call(SoapCall.builder()
                .payload(writer -> {
                    writer.writeStartElement("a");
                    writer.writeCharacters("1");
                    writer.writeEndElement();
                    writer.writeStartElement("b");
                    writer.writeCharacters("2");
                    writer.writeEndElement();
                }).build());
        try {
            String body = server.lastRequest().bodyAsString();
            assertTrue(body.contains("<a>1</a>"));
            assertTrue(body.contains("<b>2</b>"));
        } finally {
            response.close();
        }

        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<a>1</a><b>2</b>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapResponse multi = client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
        try {
            assertTrue(multi.getPayloadXml().contains("<a>1</a>"));
            assertTrue(multi.getPayloadXml().contains("<b>2</b>"));
        } finally {
            multi.close();
        }
    }

    @Test
    public void testGzipResponseAndCustomHttpHeader() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<zipped>中文内容</zipped>")
                                .getBytes(StandardCharsets.UTF_8), true);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapResponse response = client.call(SoapCall.builder()
                .namespace("urn:demo").operation("op")
                .httpHeader("X-Trace-Id", "trace-42")
                .build());
        try {
            assertEquals("trace-42", server.lastRequest().header("X-Trace-Id"));
            assertTrue(response.getPayloadXml().contains("中文内容"));
        } finally {
            response.close();
        }
    }

    @Test
    public void testRawXmlCodec() throws Exception {
        RawXmlCodec codec = new RawXmlCodec();
        SoapCall call = SoapCall.builder().namespace("urn:demo").operation("op")
                .param("k", "v").build();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        XMLStreamWriter writer = com.tingfeng.util.java.base.net.soap.impl.SoapXmlSupport
                .createWriter(out, "UTF-8");
        codec.writeBody(call, writer);
        writer.flush();
        String xml = new String(out.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("op"));
        assertTrue(xml.contains(">v<"));

        String responseXml = LoopbackSoapServer.soap12Response("<res>hello</res>");
        XMLStreamReader reader = com.tingfeng.util.java.base.net.soap.impl.SoapXmlSupport
                .createReader(new ByteArrayInputStream(responseXml.getBytes(StandardCharsets.UTF_8)),
                        StandardCharsets.UTF_8);
        while (reader.hasNext() && !(reader.isStartElement() && "Body".equals(reader.getLocalName()))) {
            reader.next();
        }
        reader.next();
        String captured = codec.readBody(null, reader, String.class);
        assertTrue(captured.contains("<res>hello</res>"));
        byte[] capturedBytes = null;
        XMLStreamReader reader2 = com.tingfeng.util.java.base.net.soap.impl.SoapXmlSupport
                .createReader(new ByteArrayInputStream(responseXml.getBytes(StandardCharsets.UTF_8)),
                        StandardCharsets.UTF_8);
        while (reader2.hasNext() && !(reader2.isStartElement() && "Body".equals(reader2.getLocalName()))) {
            reader2.next();
        }
        reader2.next();
        capturedBytes = codec.readBody(null, reader2, byte[].class);
        assertArrayEquals(captured.getBytes(StandardCharsets.UTF_8), capturedBytes);
        try {
            codec.readBody(null, reader2, Integer.class);
            fail("expected SoapException for unsupported type");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("RawXmlCodec cannot map"));
        }
    }

    @Test
    public void testValidationErrors() throws Exception {
        SoapClient client = SoapClient.builder().build();
        try {
            client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
            fail("expected IllegalArgumentException for missing endpoint");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("endpoint"));
        }
        SoapClient withEndpoint = SoapClient.builder().endpoint(server.url()).build();
        try {
            withEndpoint.call(SoapCall.builder().namespace("urn:demo").operation("op")
                    .action("urn:bad\r\nX-Injected: 1").build());
            fail("expected IllegalArgumentException for CRLF action");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("CR/LF"));
        }
        try {
            withEndpoint.call(SoapCall.builder().namespace("urn:demo").operation("op")
                    .param("obj", new Object()).build());
            fail("expected SoapException for unsupported param type");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("Unsupported SOAP parameter"));
        }
    }

    @Test
    public void testSharedClientConcurrentCalls() throws Exception {
        final SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        final AtomicInteger counter = new AtomicInteger();
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request) throws IOException {
                String body = request.bodyAsString();
                int idx = body.indexOf("<value>");
                int end = body.indexOf("</value>", idx);
                String value = idx >= 0 && end > idx ? body.substring(idx + 7, end) : "missing";
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<echo>" + value + "</echo>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        int threads = 8;
        List<Throwable> errors = java.util.Collections.synchronizedList(new ArrayList<Throwable>());
        Thread[] workers = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            workers[i] = new Thread(() -> {
                try {
                    for (int n = 0; n < 10; n++) {
                        String expected = "v-" + counter.incrementAndGet();
                        SoapResponse resp = client.call(SoapCall.builder()
                                .namespace("urn:demo").operation("echo")
                                .param(new QName("", "value"), expected).build());
                        try {
                            assertTrue("payload=" + resp.getPayloadXml(),
                                    resp.getPayloadXml().contains("<echo>" + expected + "</echo>"));
                        } finally {
                            resp.close();
                        }
                    }
                } catch (Throwable t) {
                    errors.add(t);
                }
            });
            workers[i].start();
        }
        for (Thread t : workers) {
            t.join(30000);
            assertFalse("worker stuck", t.isAlive());
        }
        assertTrue("errors: " + errors, errors.isEmpty());
    }

    @Test
    public void testAttachmentParamWritesXopIncludeEnvelope() throws Exception {
        SoapCall call = SoapCall.builder()
                .namespace("urn:demo").operation("upload")
                .param("file", SoapAttachment.fromBytes("att-1@example", "application/pdf", new byte[] {1, 2}))
                .build();
        byte[] envelope = StaxSoapEnvelopeCodec.encodeEnvelope(call, SoapVersion.SOAP_1_2);
        String xml = new String(envelope, StandardCharsets.UTF_8);
        assertTrue(xml.contains("http://www.w3.org/2004/08/xop/include"));
        assertTrue(xml.contains("xop:Include"));
        assertTrue(xml.contains("href=\"cid:att-1@example\""));
    }

    @Test
    public void testResponseCharsetFromContentType() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                String xml = LoopbackSoapServer.soap12Response("<latin>caf\u00e9</latin>");
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=ISO-8859-1",
                        xml.getBytes(java.nio.charset.Charset.forName("ISO-8859-1")), false);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapResponse response = client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
        try {
            assertTrue(response.getPayloadXml().contains("caf\u00e9"));
        } finally {
            response.close();
        }
    }

    private static void assertNextStart(XMLStreamReader reader, String local, String ns) throws Exception {
        while (reader.hasNext()) {
            if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                assertEquals(new QName(ns, local), reader.getName());
                return;
            }
        }
        throw new AssertionError("Missing START_ELEMENT " + ns + ":" + local);
    }

    private static XMLStreamReader reader(byte[] xml) {
        return com.tingfeng.util.java.base.net.soap.impl.SoapXmlSupport
                .createReader(new ByteArrayInputStream(xml), StandardCharsets.UTF_8);
    }
}
