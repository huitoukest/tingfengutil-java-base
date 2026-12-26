package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.StaxWsdlParser;
import org.junit.Test;

import javax.xml.namespace.QName;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * WSDL 2.0 解析测试（F-26）。
 */
public class Wsdl20ParserTest {

    private static final String CATALOG_NS = "http://example.com/catalog";
    private final StaxWsdlParser parser = new StaxWsdlParser();

    @Test
    public void parseSoap12Description() {
        WsdlDefinition definition = parser.parse(WsdlTestSupport.resourceLocation("wsdl20-soap12.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_2_0, definition.getVersion());
        assertEquals(CATALOG_NS, definition.getTargetNamespace());
        assertEquals(1, definition.getPorts().size());
        WsdlPort port = definition.getPorts().get(0);
        assertEquals("CatalogSoapEndpoint", port.getName().getLocalPart());
        assertEquals(SoapVersion.SOAP_1_2, port.getSoapVersion());
        assertEquals("http://localhost:18080/soap/catalog", port.getEndpointAddress());

        WsdlOperation op = port.getOperation("getProduct");
        assertNotNull(op);
        assertEquals(new QName(CATALOG_NS, "getProduct"), op.getName());
        assertEquals("urn:getProduct", op.getAction());
        assertEquals(WsdlOperation.Style.DOCUMENT, op.getStyle());
        assertEquals(WsdlOperation.Use.LITERAL, op.getUse());
        assertFalse(op.isOneWay());
        assertEquals(new QName(CATALOG_NS, "GetProduct"), op.getInputElement());
        assertEquals(new QName(CATALOG_NS, "GetProductResponse"), op.getOutputElement());
        assertEquals(1, op.getInputChildren().size());
        assertEquals("sku", op.getInputChildren().get(0).getName().getLocalPart());
        assertEquals(2, op.getOutputChildren().size());
        assertEquals("price", op.getOutputChildren().get(1).getName().getLocalPart());

        assertEquals(1, op.getInputHeaders().size());
        WsdlHeaderPart header = op.getInputHeaders().get(0);
        assertEquals(new QName(CATALOG_NS, "AuthHeader"), header.getElement());
        assertTrue(header.isMustUnderstand());
        assertTrue(header.isRequired());

        assertEquals(1, op.getFaults().size());
        WsdlFaultInfo fault = op.getFaults().get(0);
        assertEquals("ProductFault", fault.getName());
        assertEquals(new QName(CATALOG_NS, "ProductFault"), fault.getRef());
        assertEquals(new QName(CATALOG_NS, "ProductFaultDetail"), fault.getElement());
        assertEquals("soap:Sender", fault.getSoapCode());
        assertEquals("tns:InvalidSku", fault.getSoapSubcodes());

        WsdlOperation ping = port.getOperation("ping");
        assertNotNull(ping);
        assertTrue(ping.isOneWay());
        assertEquals("urn:ping", ping.getAction());
    }

    @Test
    public void parseSoap11BindingNote() {
        WsdlDefinition definition = parser.parse(
                WsdlTestSupport.resourceLocation("wsdl20-soap11-note.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_2_0, definition.getVersion());
        WsdlPort port = definition.getPorts().get(0);
        assertEquals(SoapVersion.SOAP_1_1, port.getSoapVersion());
        WsdlOperation echo = port.getOperation("echo");
        assertNotNull(echo);
        assertEquals("urn:echo11", echo.getAction());
        assertEquals(new QName("http://example.com/echo20", "Echo"), echo.getInputElement());
        assertEquals(new QName("http://example.com/echo20", "EchoResponse"), echo.getOutputElement());
    }

    @Test
    public void parseIncludeAndDirectTypesInclude() {
        WsdlDefinition definition = parser.parse(
                WsdlTestSupport.resourceLocation("wsdl20-include/main.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_2_0, definition.getVersion());
        WsdlOperation hello = definition.getPorts().get(0).getOperation("hello");
        assertNotNull(hello);
        assertEquals("urn:hello", hello.getAction());
        assertEquals(new QName("http://example.com/inc", "Hello"), hello.getInputElement());
        assertEquals(1, hello.getInputChildren().size());
        assertEquals("who", hello.getInputChildren().get(0).getName().getLocalPart());
    }

    @Test
    public void parseImport() {
        WsdlDefinition definition = parser.parse(
                WsdlTestSupport.resourceLocation("wsdl20-import/main.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_2_0, definition.getVersion());
        WsdlOperation quote = definition.getPorts().get(0).getOperation("quote");
        assertNotNull(quote);
        assertEquals("urn:quote", quote.getAction());
        assertEquals(new QName("http://example.com/iface", "Quote"), quote.getInputElement());
        assertEquals(new QName("http://example.com/iface", "QuoteResponse"), quote.getOutputElement());
    }

    @Test
    public void rejectNonSoapHttpBinding() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("wsdl20-whttp.wsdl"), null);
            fail("expected SoapException for non-SOAP HTTP binding");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("non-SOAP"));
        }
    }

    @Test
    public void rejectUnsupportedMep() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("wsdl20-bad-mep.wsdl"), null);
            fail("expected SoapException for unsupported MEP");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("MEP"));
        }
    }
}
