package com.tingfeng.util.java.base.net.soap.jaxb;

import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapFault;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapOut;
import com.tingfeng.util.java.base.net.soap.impl.JaxbProxySupport;
import com.tingfeng.util.java.base.net.soap.impl.JaxbSupport;
import com.tingfeng.util.java.base.net.soap.impl.JaxbXmlSupport;
import com.tingfeng.util.java.base.net.soap.impl.ProxyFactory;
import com.tingfeng.util.java.base.net.soap.impl.SoapProxyMetadata;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.xml.namespace.QName;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Verifies annotation metadata, endpoint resolution and JAXB request serialization without
 * requiring a live SOAP endpoint.
 *
 * @author huitoukest
 */
public class SoapProxyRequestTest {

    @BeforeClass
    public static void requireJaxb() {
        Assume.assumeTrue("JDK 8 built-in JAXB or javax JAXB 2.3 runtime required", JaxbSupport.isAvailable());
    }

    @Test
    public void proxyFactoryCreatesProxyAndHandlesObjectMethods() {
        SoapClient client = SoapClient.builder().endpoint("http://localhost:8080/ws").build();
        JaxbTestModels.PlainService proxy = ProxyFactory.create(client, JaxbTestModels.PlainService.class, null);
        assertNotNull(proxy.toString());
        assertEquals(proxy.hashCode(), proxy.hashCode());
        assertTrue(proxy.equals(proxy));
        assertFalse(proxy.equals(new Object()));
        try {
            ProxyFactory.create(client, String.class, null);
            fail("non-interface must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void endpointPrecedenceAndMissingEndpoint() throws Exception {
        SoapClient client = SoapClient.builder().endpoint("http://localhost:8080/client-ws").build();
        SoapProxyMetadata meta = SoapProxyMetadata.of(JaxbTestModels.OrderService.class);
        SoapProxyMetadata.MethodMetadata echo = method(meta, "echo", String.class, String.class, String.class);

        assertEquals(JaxbTestModels.NS, meta.getTargetNamespace());
        assertEquals("http://example.com/annotated-endpoint", meta.getEndpoint());

        SoapCall override = JaxbProxySupport.buildCall(client, meta, echo,
                new Object[]{"hi", "token"}, "http://localhost:9999/override");
        assertEquals("http://localhost:9999/override", override.getEndpoint());

        SoapCall annotated = JaxbProxySupport.buildCall(client, meta, echo,
                new Object[]{"hi", "token"}, null);
        assertEquals("http://example.com/annotated-endpoint", annotated.getEndpoint());

        SoapProxyMetadata plain = SoapProxyMetadata.of(JaxbTestModels.PlainService.class);
        SoapProxyMetadata.MethodMetadata ping = method(plain, "ping", String.class, String.class);
        SoapCall fromClient = JaxbProxySupport.buildCall(client, plain, ping, new Object[]{"x"}, "  ");
        assertEquals("http://localhost:8080/client-ws", fromClient.getEndpoint());

        try {
            JaxbProxySupport.buildCall(null, plain, ping, new Object[]{"x"}, null);
            fail("missing endpoint must fail with SoapException");
        } catch (com.tingfeng.util.java.base.net.soap.SoapException expected) {
            assertTrue(expected.getMessage().contains("endpoint"));
        }
    }

    @Test
    public void scalarHeaderAndResultMetadata() throws Exception {
        SoapProxyMetadata meta = SoapProxyMetadata.of(JaxbTestModels.OrderService.class);
        SoapProxyMetadata.MethodMetadata echo = method(meta, "echo", String.class, String.class, String.class);
        assertEquals(new QName(JaxbTestModels.NS, "echo"), echo.getOperationQName());
        assertEquals("urn:echo", echo.getAction());
        assertEquals(new QName(JaxbTestModels.NS, "echoResult"), echo.getResultQName());
        assertTrue(echo.isExplicitResult());

        SoapClient client = SoapClient.builder().endpoint("http://localhost:8080/ws").build();
        SoapCall call = JaxbProxySupport.buildCall(client, meta, echo,
                new Object[]{"hello & world", "secret"}, null);
        assertEquals("urn:echo", call.getAction());
        assertFalse(call.isOneWay());
        String payload = payloadXml(call);
        assertTrue(payload, payload.contains("echo"));
        assertTrue(payload, payload.contains("hello &amp; world"));
        assertTrue(payload, payload.contains(JaxbTestModels.NS));

        List<SoapHeader> headers = call.getHeaders();
        assertEquals(1, headers.size());
        assertEquals(new QName(JaxbTestModels.NS, "auth"), headers.get(0).getName());
        String headerInner = headerXml(headers.get(0));
        assertTrue(headerInner, headerInner.contains("secret"));
    }

    @Test
    public void complexOutInOutOneWayAndAttachmentRequest() throws Exception {
        SoapClient client = SoapClient.builder().endpoint("http://localhost:8080/ws").build();
        SoapProxyMetadata meta = SoapProxyMetadata.of(JaxbTestModels.OrderService.class);

        JaxbTestModels.Order order = new JaxbTestModels.Order(3, "Carol", JaxbTestModels.Status.NEW);
        SoapOut<String> status = new SoapOut<String>();
        SoapOut<Integer> version = new SoapOut<Integer>(7);
        SoapProxyMetadata.MethodMetadata create = method(meta, "createOrder",
                JaxbTestModels.OrderResponse.class, JaxbTestModels.Order.class,
                JaxbTestModels.TraceHeader.class, SoapOut.class, SoapOut.class);
        SoapCall call = JaxbProxySupport.buildCall(client, meta, create,
                new Object[]{order, new JaxbTestModels.TraceHeader("T-1"), status, version}, null);

        String payload = payloadXml(call);
        assertTrue(payload, payload.contains("createOrder"));
        assertTrue(payload, payload.contains("Carol"));
        int statusElements = 0;
        int idx = 0;
        while ((idx = payload.indexOf(":status>", idx)) >= 0) {
            statusElements++;
            idx += 8;
        }
        assertEquals("only Order.status start/end tags should appear; OUT status must be omitted",
                2, statusElements);
        assertTrue("INOUT value must appear in request", payload.contains(">7<"));
        assertEquals(1, call.getHeaders().size());
        assertEquals(new QName(JaxbTestModels.NS, "trace"), call.getHeaders().get(0).getName());
        assertTrue(headerXml(call.getHeaders().get(0)).contains("T-1"));

        SoapProxyMetadata.MethodMetadata notify = method(meta, "notify", void.class, String.class);
        SoapCall oneWay = JaxbProxySupport.buildCall(client, meta, notify, new Object[]{"created"}, null);
        assertTrue(oneWay.isOneWay());
        assertTrue(payloadXml(oneWay).contains("created"));

        byte[] bytes = new byte[]{1, 2, 3};
        SoapProxyMetadata.MethodMetadata upload = method(meta, "uploadBinary", String.class, SoapAttachment.class);
        SoapCall attachmentCall = JaxbProxySupport.buildCall(client, meta, upload,
                new Object[]{SoapAttachment.fromBytes("cid:file1@soap", "application/octet-stream", bytes)}, null);
        String uploadXml = payloadXml(attachmentCall);
        assertTrue(uploadXml, uploadXml.contains("xop:Include"));
        assertTrue(uploadXml, uploadXml.contains("cid:file1@soap"));
        assertEquals(1, attachmentCall.getAttachments().size());
        assertEquals("file1@soap", SoapAttachment.normalizeContentId(
                attachmentCall.getAttachments().get(0).getContentId()));
    }

    @Test
    public void faultMappingMetadata() throws Exception {
        SoapProxyMetadata meta = SoapProxyMetadata.of(JaxbTestModels.OrderService.class);
        SoapProxyMetadata.MethodMetadata create = method(meta, "createOrder",
                JaxbTestModels.OrderResponse.class, JaxbTestModels.Order.class,
                JaxbTestModels.TraceHeader.class, SoapOut.class, SoapOut.class);
        assertEquals(1, create.getFaultMappings().size());
        SoapProxyMetadata.FaultMapping mapping = create.getFaultMappings().get(0);
        assertEquals(JaxbTestModels.OrderFaultException.class, mapping.getExceptionType());
        SoapFault fault = new SoapFault("Server", null, "bad order", null, null, null);
        Throwable mapped = mapping.create(fault, null);
        assertTrue(mapped instanceof JaxbTestModels.OrderFaultException);
        assertEquals("bad order", mapped.getMessage());
    }

    private static SoapProxyMetadata.MethodMetadata method(SoapProxyMetadata meta,
                                                           String name, Class<?> returnType, Class<?>... params)
            throws NoSuchMethodException {
        Method method = meta.getServiceInterface().getMethod(name, params);
        assertEquals(returnType, method.getReturnType());
        return meta.getMethod(method);
    }

    private static String payloadXml(SoapCall call) {
        return writePayload(call.getPayloadWriter());
    }

    private static String writePayload(com.tingfeng.util.java.base.net.soap.SoapPayloadWriter writer) {
        StringWriter out = new StringWriter();
        try {
            javax.xml.stream.XMLStreamWriter xml = JaxbXmlSupport.createWriter(out);
            writer.write(xml);
            xml.flush();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out.toString();
    }

    private static String headerXml(final SoapHeader header) {
        return writePayload(xml -> {
            xml.writeStartElement("header");
            header.getWriter().write(xml);
            xml.writeEndElement();
        });
    }
}

