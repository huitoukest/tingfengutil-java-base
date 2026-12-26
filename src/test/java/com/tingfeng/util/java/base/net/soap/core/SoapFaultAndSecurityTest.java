package com.tingfeng.util.java.base.net.soap.core;

import com.sun.net.httpserver.HttpExchange;
import com.tingfeng.util.java.base.net.HttpStatusException;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapFault;
import com.tingfeng.util.java.base.net.soap.SoapFaultException;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * SOAP Fault、HTTP 状态、异步、oneWay 与 XXE 安全测试（F-05、F-07、F-23）。
 */
public class SoapFaultAndSecurityTest {

    private static final String NS12 = "http://www.w3.org/2003/05/soap-envelope";
    private static final String NS11 = "http://schemas.xmlsoap.org/soap/envelope/";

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

    private static final String FAULT_12 =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<soap:Envelope xmlns:soap=\"" + NS12 + "\" xmlns:h=\"urn:hdr\">"
            + "<soap:Header><h:Trace>t1</h:Trace></soap:Header>"
            + "<soap:Body><soap:Fault>"
            + "<soap:Code><soap:Value>soap:Sender</soap:Value>"
            + "<soap:Subcode><soap:Value>err:Invalid</soap:Value></soap:Subcode></soap:Code>"
            + "<soap:Reason><soap:Text xml:lang=\"en\">Bad request</soap:Text></soap:Reason>"
            + "<soap:Node>urn:node</soap:Node><soap:Role>urn:role</soap:Role>"
            + "<soap:Detail><err:Info xmlns:err=\"urn:err\"><err:Field>id</err:Field></err:Info></soap:Detail>"
            + "</soap:Fault></soap:Body></soap:Envelope>";

    private static final String FAULT_11 =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<soap:Envelope xmlns:soap=\"" + NS11 + "\">"
            + "<soap:Body><soap:Fault>"
            + "<faultcode>soap:Client</faultcode>"
            + "<faultstring>Invalid parameter</faultstring>"
            + "<faultactor>urn:actor</faultactor>"
            + "<detail><err:Info xmlns:err=\"urn:err\">bad</err:Info></detail>"
            + "</soap:Fault></soap:Body></soap:Envelope>";

    @Test
    public void testSoap12FaultOn200And500() throws Exception {
        final int[] statuses = new int[] {200, 500};
        for (final int status : statuses) {
            server.setHandler(new LoopbackSoapServer.Handler() {
                @Override
                public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                        throws IOException {
                    exchange.getResponseHeaders().set("X-Fault-Case", "12-" + status);
                    LoopbackSoapServer.send(exchange, status, "application/soap+xml; charset=UTF-8",
                            FAULT_12.getBytes(StandardCharsets.UTF_8), false);
                }
            });
            SoapClient client = SoapClient.builder().endpoint(server.url()).build();
            try {
                client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
                fail("expected SoapFaultException for status " + status);
            } catch (SoapFaultException e) {
                assertEquals(status, e.getHttpStatus());
                assertEquals("12-" + status, e.getHttpHeaders().get("X-Fault-Case"));
                SoapFault fault = e.getFault();
                assertEquals("soap:Sender", fault.getCode());
                assertEquals("err:Invalid", fault.getSubcode());
                assertEquals("Bad request", fault.getReason());
                assertEquals("urn:node", fault.getNode());
                assertEquals("urn:role", fault.getRole());
                assertNotNull(fault.getDetailXml());
                assertTrue(fault.getDetailXml().contains("<err:Field>id</err:Field>"));
            }
        }
    }

    @Test
    public void testSoap11FaultOn200And500() throws Exception {
        final int[] statuses = new int[] {200, 500};
        for (final int status : statuses) {
            server.setHandler(new LoopbackSoapServer.Handler() {
                @Override
                public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                        throws IOException {
                    LoopbackSoapServer.send(exchange, status, "text/xml; charset=UTF-8",
                            FAULT_11.getBytes(StandardCharsets.UTF_8), false);
                }
            });
            SoapClient client = SoapClient.builder()
                    .endpoint(server.url()).soapVersion(SoapVersion.SOAP_1_1).build();
            try {
                client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
                fail("expected SoapFaultException");
            } catch (SoapFaultException e) {
                assertEquals(status, e.getHttpStatus());
                SoapFault fault = e.getFault();
                assertEquals("soap:Client", fault.getCode());
                assertNull(fault.getSubcode());
                assertEquals("Invalid parameter", fault.getReason());
                assertEquals("urn:actor", fault.getNode());
                assertNull(fault.getRole());
                assertTrue(fault.getDetailXml().contains("bad"));
            }
        }
    }

    @Test
    public void testSoap11QualifiedFaultChildren() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soap:Envelope xmlns:soap=\"" + NS11 + "\"><soap:Body><soap:Fault>"
                + "<soap:faultcode>soap:Server</soap:faultcode>"
                + "<soap:faultstring>boom</soap:faultstring>"
                + "</soap:Fault></soap:Body></soap:Envelope>";
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 500, "text/xml", xml.getBytes(StandardCharsets.UTF_8), false);
            }
        });
        try {
            SoapClient.builder().endpoint(server.url()).soapVersion(SoapVersion.SOAP_1_1).build()
                    .call(SoapCall.builder().namespace("urn:demo").operation("op").build());
            fail("expected SoapFaultException");
        } catch (SoapFaultException e) {
            assertEquals("soap:Server", e.getFault().getCode());
            assertEquals("boom", e.getFault().getReason());
        }
    }

    @Test
    public void testNonFault500BecomesHttpStatusException() throws Exception {
        final String[] bodies = new String[] {
                "<html><body>server down</body></html>",
                LoopbackSoapServer.soap12Response("<error>not a fault</error>"),
                "<soap:Envelope><broken"
        };
        for (final String body : bodies) {
            server.setHandler(new LoopbackSoapServer.Handler() {
                @Override
                public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                        throws IOException {
                    LoopbackSoapServer.send(exchange, 500, "application/soap+xml; charset=UTF-8",
                            body.getBytes(StandardCharsets.UTF_8), false);
                }
            });
            SoapClient client = SoapClient.builder().endpoint(server.url()).build();
            try {
                client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
                fail("expected HttpStatusException for body: " + body);
            } catch (HttpStatusException e) {
                assertEquals(500, e.getStatus());
                assertNotNull(e.getHeaders());
            }
        }
    }

    @Test
    public void testMalformed200BecomesSoapException() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        "<not-closed".getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        try {
            client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
            fail("expected SoapException");
        } catch (SoapException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void testDoctypeAndExternalEntityRejected() throws Exception {
        String base = LoopbackSoapServer.soap12Response("<r>&xxe;</r>");
        String envelopeOnly = base.substring(base.indexOf("<soap:Envelope"));
        final String[] attacks = new String[] {
                "<?xml version=\"1.0\"?><!DOCTYPE Envelope [<!ENTITY xxe \"boom\">]>" + envelopeOnly,
                "<?xml version=\"1.0\"?><!DOCTYPE Envelope [<!ENTITY xxe SYSTEM \"file:///C:/Windows/win.ini\">]>"
                        + envelopeOnly
        };
        for (final String attack : attacks) {
            server.setHandler(new LoopbackSoapServer.Handler() {
                @Override
                public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                        throws IOException {
                    LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                            attack.getBytes(StandardCharsets.UTF_8), false);
                }
            });
            SoapClient client = SoapClient.builder().endpoint(server.url()).build();
            try {
                client.call(SoapCall.builder().namespace("urn:demo").operation("op").build());
                fail("expected SoapException for DTD/XXE payload");
            } catch (SoapException expected) {
                assertTrue("message=" + expected.getMessage(),
                        expected.getMessage().toLowerCase().contains("dtd")
                                || expected.getMessage().toLowerCase().contains("entity")
                                || expected.getMessage().toLowerCase().contains("doctype"));
            }
        }
    }

    @Test
    public void testOneWaySyncAndAsync() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 202, "application/xml", new byte[0], false);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapCall call = SoapCall.builder().namespace("urn:demo").operation("notify")
                .param("msg", "hello").oneWay(true).build();
        SoapResponse resp = client.call(call);
        try {
            assertEquals(202, resp.getHttpStatus());
            assertEquals("", resp.getPayloadXml());
            assertEquals(SoapVersion.SOAP_1_2, resp.getVersion());
            assertTrue(resp.getSoapHeaders().isEmpty());
            assertTrue(resp.getAttachments().isEmpty());
            assertTrue(server.lastRequest().bodyAsString().contains("hello"));
        } finally {
            resp.close();
        }
        SoapResponse asyncResp = client.callAsync(call).get();
        try {
            assertEquals(202, asyncResp.getHttpStatus());
            assertEquals("", asyncResp.getPayloadXml());
        } finally {
            asyncResp.close();
        }

        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 503, "text/plain",
                        "unavailable".getBytes(StandardCharsets.UTF_8), false);
            }
        });
        try {
            client.call(call);
            fail("expected HttpStatusException for oneWay non-2xx");
        } catch (HttpStatusException expected) {
            assertEquals(503, expected.getStatus());
        }
        try {
            client.callAsync(call).get();
            fail("expected future failure for oneWay non-2xx");
        } catch (ExecutionException e) {
            assertTrue("cause=" + e.getCause(), e.getCause() instanceof HttpStatusException);
        }
    }

    @Test
    public void testAsyncCallAndMapperAndFault() throws Exception {
        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 200, "application/soap+xml; charset=UTF-8",
                        LoopbackSoapServer.soap12Response("<asyncResult>99</asyncResult>")
                                .getBytes(StandardCharsets.UTF_8), false);
            }
        });
        SoapClient client = SoapClient.builder().endpoint(server.url()).build();
        SoapCall call = SoapCall.builder().namespace("urn:demo").operation("get").build();
        SoapResponse resp = client.callAsync(call).get();
        try {
            assertTrue(resp.getPayloadXml().contains("99"));
        } finally {
            resp.close();
        }
        String mapped = client.callAsync(call, (meta, payload) -> {
            while (payload.hasNext()) {
                if (payload.next() == XMLStreamConstants.CHARACTERS) {
                    return payload.getText();
                }
            }
            return null;
        }).get();
        assertEquals("99", mapped);

        server.setHandler(new LoopbackSoapServer.Handler() {
            @Override
            public void handle(HttpExchange exchange, LoopbackSoapServer.CapturedRequest request)
                    throws IOException {
                LoopbackSoapServer.send(exchange, 500, "application/soap+xml; charset=UTF-8",
                        FAULT_12.getBytes(StandardCharsets.UTF_8), false);
            }
        });
        try {
            client.callAsync(call).get();
            fail("expected SoapFaultException from async call");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            assertTrue("cause=" + cause, cause instanceof SoapFaultException);
            assertEquals("Bad request", ((SoapFaultException) cause).getFault().getReason());
        }
    }
}
