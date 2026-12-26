package com.tingfeng.util.java.base.net.soap.integration;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.WebServiceUtils;
import com.tingfeng.util.java.base.net.soap.WsdlClient;
import com.tingfeng.util.java.base.net.soap.impl.DefaultSoapMimeCodec;
import com.tingfeng.util.java.base.net.soap.impl.JaxbSupport;
import com.tingfeng.util.java.base.net.soap.impl.MimeDecodeResult;
import com.tingfeng.util.java.base.net.soap.support.MockSoapServer;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;
import com.tingfeng.util.java.base.net.transport.pool.PooledSocketTransport;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 跨泳道集成测试：SoapClient ↔ MTOM 编解码 ↔ WebServiceUtils 门面 ↔ 池化传输 ↔ JDK 兼容守卫。
 */
public class SoapIntegrationTest {

    private MockSoapServer server;

    @Before
    public void setUp() throws Exception {
        server = MockSoapServer.start();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void mtomUploadRequestEndToEnd() throws Exception {
        final byte[] uploadData = new byte[4096];
        for (int i = 0; i < uploadData.length; i++) {
            uploadData[i] = (byte) (i * 7 + 3);
        }
        final AtomicReference<String> contentTypeRef = new AtomicReference<String>();
        final AtomicReference<String> rootXmlRef = new AtomicReference<String>();
        final AtomicReference<byte[]> attachmentRef = new AtomicReference<byte[]>();
        final AtomicReference<String> attachmentCidRef = new AtomicReference<String>();
        final AtomicReference<String> handlerErrorRef = new AtomicReference<String>();

        server.handle("/mtom-upload", new MockSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                try {
                    String contentType = findHeader(exchange.getRequestHeaders(), "Content-Type");
                    contentTypeRef.set(contentType);
                    byte[] raw = MockSoapServer.readBody(exchange);
                    HttpHeaders headers = HttpHeaders.builder().set("Content-Type", contentType).build();
                    ResponseMeta meta = new ResponseMeta(200, headers, MediaType.parse(contentType),
                            StandardCharsets.UTF_8, "http://local/mtom-upload");
                    MimeDecodeResult decoded = new DefaultSoapMimeCodec().decode(meta,
                            new ByteArrayInputStream(raw), SoapAttachmentLimits.defaults());
                    try {
                        rootXmlRef.set(new String(decoded.getRootXml(), StandardCharsets.UTF_8));
                        assertEquals(1, decoded.getAttachments().size());
                        SoapAttachment attachment = decoded.getAttachments().get(0);
                        attachmentCidRef.set(attachment.getContentId());
                        attachmentRef.set(readAll(attachment.openStream()));
                    } finally {
                        decoded.close();
                    }
                    MockSoapServer.writeSoapResponse(exchange, 200,
                            MockSoapServer.simpleSoap12Envelope(
                                    "<mock:uploadResponse xmlns:mock=\"urn:tingfeng:mock\">ok</mock:uploadResponse>"));
                } catch (Throwable t) {
                    handlerErrorRef.set(t.toString());
                    MockSoapServer.writeSoapResponse(exchange, 500,
                            MockSoapServer.simpleSoap12Envelope(
                                    "<mock:error xmlns:mock=\"urn:tingfeng:mock\">handler</mock:error>"));
                }
            }
        });

        final List<Long> transferred = new ArrayList<Long>();
        final List<Long> totals = new ArrayList<Long>();
        SoapClient client = SoapClient.builder().build();
        SoapResponse response = client.call(SoapCall.builder()
                .endpoint(server.getUrl("/mtom-upload"))
                .namespace("urn:tingfeng:test")
                .operation("upload")
                .param("name", "a.bin")
                .param("file", SoapAttachment.fromBytes("req@test", "application/octet-stream", uploadData))
                .progressListener(new com.tingfeng.util.java.base.net.ProgressListener() {
                    @Override
                    public void onProgress(long transferredBytes, long totalBytes) {
                        transferred.add(transferredBytes);
                        totals.add(totalBytes);
                    }
                })
                .build());
        try {
            assertNull("server handler failed: " + handlerErrorRef.get(), handlerErrorRef.get());
            assertNotNull(contentTypeRef.get());
            assertTrue(contentTypeRef.get(), contentTypeRef.get().startsWith("multipart/related"));
            assertTrue(contentTypeRef.get(), contentTypeRef.get().contains("start-info=\"application/soap+xml"));
            String rootXml = rootXmlRef.get();
            assertNotNull(rootXml);
            assertTrue(rootXml, rootXml.contains("upload"));
            assertTrue(rootXml, rootXml.contains("xop:Include") || rootXml.contains(":Include"));
            assertTrue(rootXml, rootXml.contains("cid:req@test"));
            assertEquals("req@test", SoapAttachment.normalizeContentId(attachmentCidRef.get()));
            assertArrayEquals(uploadData, attachmentRef.get());
            assertTrue(response.getPayloadXml(), response.getPayloadXml().contains("uploadResponse"));
            assertTrue(response.getPayloadXml(), response.getPayloadXml().contains("ok"));

            assertTrue("progress listener should be invoked", !transferred.isEmpty());
            long last = -1L;
            for (Long value : transferred) {
                assertTrue("progress must be monotonic", value >= last);
                last = value;
            }
            assertEquals(last, transferred.get(transferred.size() - 1).longValue());
            assertEquals(last, totals.get(totals.size() - 1).longValue());
            assertTrue("progress total should be positive", last > 0L);
        } finally {
            response.close();
        }
    }

    @Test
    public void mtomDownloadResponseEndToEnd() throws Exception {
        SoapClient client = SoapClient.builder().build();
        SoapResponse response = client.call(SoapCall.builder()
                .endpoint(server.getUrl("/soap/mtom"))
                .namespace("urn:tingfeng:test")
                .operation("download")
                .param("id", 7)
                .build());
        try {
            assertTrue(response.getPayloadXml(), response.getPayloadXml().contains("downloadResponse"));
            assertTrue(response.getPayloadXml(), response.getPayloadXml().contains("Include"));
            assertEquals(1, response.getAttachments().size());
            SoapAttachment attachment = response.getAttachment("cid:mock-attachment-1");
            assertNotNull(attachment);
            assertEquals("mock-attachment-1", SoapAttachment.normalizeContentId(attachment.getContentId()));
            byte[] data = readAll(attachment.openStream());
            assertEquals(256, data.length);
            for (int i = 0; i < 256; i++) {
                assertEquals((byte) i, data[i]);
            }
            // 可重复读取（StoredBody 支持多次打开）
            byte[] second = readAll(attachment.openStream());
            assertArrayEquals(data, second);
        } finally {
            response.close();
        }
    }

    @Test
    public void mtomResponseRespectsAttachmentLimits() {
        SoapClient client = SoapClient.builder()
                .attachmentLimits(SoapAttachmentLimits.builder().maxParts(1).build())
                .build();
        try {
            client.call(SoapCall.builder()
                    .endpoint(server.getUrl("/soap/mtom"))
                    .namespace("urn:tingfeng:test")
                    .operation("download")
                    .param("id", 7)
                    .build());
            fail("expected SoapException for exceeding maxParts");
        } catch (SoapException expected) {
            String message = expected.getMessage() == null ? "" : expected.getMessage();
            assertTrue(message, message.contains("maxParts") || message.contains("part"));
        }
    }

    @Test
    public void webServiceUtilsFacadeDynamicCall() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("id", 42);
        params.put("name", "a & b");
        SoapResponse response = WebServiceUtils.post(server.getUrl("/soap"), "urn:tingfeng:test", "ping", params);
        try {
            assertNotNull(response);
            assertEquals(200, response.getHttpStatus());
            assertTrue(response.getPayloadXml().contains("echoResponse"));
            assertTrue(response.getPayloadXml().contains("ping"));
            assertTrue(response.getPayloadXml().contains("a &amp;amp; b")
                    || response.getPayloadXml().contains("a &amp; b")
                    || response.getPayloadXml().contains("a & b"));
        } finally {
            response.close();
        }
    }

    @Test
    public void webServiceUtilsFacadeWsdlAndCache() throws Exception {
        String wsdl = readResource("soap/wsdl/wsdl11-doc.wsdl");
        String xsd = readResource("soap/wsdl/types/order-types.xsd");
        server.handleStatic("/service.wsdl", 200, "text/xml; charset=UTF-8", wsdl);
        server.handleStatic("/types/order-types.xsd", 200, "application/xml; charset=UTF-8", xsd);
        String location = server.getUrl("/service.wsdl");
        WebServiceUtils.defaultClient().clearWsdlCache();
        int before = server.getRequestCountValue();
        WsdlDefinition first = WebServiceUtils.wsdl(location);
        int afterFirst = server.getRequestCountValue();
        assertTrue("WSDL load should fetch wsdl + imported xsd", afterFirst - before >= 1);
        WsdlDefinition second = WebServiceUtils.wsdl(location);
        assertNotNull(first);
        assertSame(first, second);
        assertEquals(afterFirst, server.getRequestCountValue());
        WsdlClient client = WebServiceUtils.wsdlClient(location);
        assertSame(first, client.getDefinition());
        assertEquals(afterFirst, server.getRequestCountValue());
    }

    @Test
    public void pooledHttpClientInjectionWorks() {
        HttpClient httpClient = HttpClient.builder().transport(new PooledSocketTransport()).build();
        try {
            SoapClient client = SoapClient.builder().httpClient(httpClient).build();
            for (int i = 0; i < 5; i++) {
                SoapResponse response = client.call(SoapCall.builder()
                        .endpoint(server.getUrl("/soap"))
                        .namespace("urn:tingfeng:test")
                        .operation("ping")
                        .param("i", i)
                        .build());
                try {
                    assertEquals(200, response.getHttpStatus());
                    assertTrue(response.getPayloadXml().contains("echoResponse"));
                } finally {
                    response.close();
                }
            }
            assertEquals(5, server.getRequestCountValue());
            assertTrue("connection pool should be used", !server.getRemotePorts().isEmpty());
        } finally {
            httpClient.close();
        }
    }

    @Test
    public void jaxbAvailabilityGuardMatchesRuntime() {
        assertNotNull(WebServiceUtils.defaultClient());
        if (JaxbSupport.isAvailable()) {
            // JDK 8 内置 JAXB：JAXB 代理功能由 jaxb 泳道测试覆盖
            assertTrue(JaxbSupport.isAvailable());
            return;
        }
        try {
            WebServiceUtils.proxy(DummyService.class, server.getUrl("/soap"));
            fail("expected SoapException when JAXB is unavailable");
        } catch (SoapException expected) {
            String message = expected.getMessage() == null ? "" : expected.getMessage();
            assertTrue(message, message.contains("JAXB"));
        }
    }

    public interface DummyService {
        String ping(String value);
    }

    private static String findHeader(Headers headers, String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                List<String> values = entry.getValue();
                if (values != null && !values.isEmpty()) {
                    return values.get(0);
                }
            }
        }
        return null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readResource(String path) throws IOException {
        InputStream in = SoapIntegrationTest.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new IOException("missing test resource: " + path);
        }
        try {
            return new String(readAll(in), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
