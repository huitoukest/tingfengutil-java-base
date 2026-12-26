package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.StaxWsdlParser;
import org.junit.Test;

import javax.xml.namespace.QName;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * WSDL 1.1 解析测试（F-08、F-09、F-10、F-23 WSDL 部分）。
 */
public class Wsdl11ParserTest {

    private static final String ORDERS_NS = "http://example.com/orders";
    private static final String RPC_NS = "http://example.com/rpc";

    private final StaxWsdlParser parser = new StaxWsdlParser();

    @Test
    public void parseDocumentLiteralWrapped() {
        WsdlDefinition definition = parser.parse(WsdlTestSupport.resourceLocation("wsdl11-doc.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_1_1, definition.getVersion());
        assertEquals(ORDERS_NS, definition.getTargetNamespace());
        assertEquals(2, definition.getPorts().size());

        WsdlPort soap11 = definition.findPort(SoapVersion.SOAP_1_1);
        assertNotNull(soap11);
        assertEquals("OrderSoap11Port", soap11.getName().getLocalPart());
        assertEquals("OrderService", soap11.getServiceName().getLocalPart());
        assertEquals("http://localhost:18080/soap/orders11", soap11.getEndpointAddress());
        assertEquals(WsdlOperation.Style.DOCUMENT, soap11.getStyle());

        WsdlOperation create = soap11.getOperation("createOrder");
        assertNotNull(create);
        assertEquals(new QName(ORDERS_NS, "createOrder"), create.getName());
        assertEquals("createOrder", create.getOperationName());
        assertEquals("urn:createOrder", create.getAction());
        assertEquals(SoapVersion.SOAP_1_1, create.getSoapVersion());
        assertEquals(WsdlOperation.Style.DOCUMENT, create.getStyle());
        assertEquals(WsdlOperation.Use.LITERAL, create.getUse());
        assertFalse(create.isOneWay());
        assertEquals(new QName(ORDERS_NS, "CreateOrder"), create.getInputElement());
        assertEquals(new QName(ORDERS_NS, "CreateOrderResponse"), create.getOutputElement());

        assertEquals(1, create.getInputHeaders().size());
        WsdlHeaderPart header = create.getInputHeaders().get(0);
        assertEquals(new QName(ORDERS_NS, "AuthHeader"), header.getElement());
        assertEquals("header", header.getLocalName());
        assertTrue(header.isMustUnderstand());

        assertEquals(1, create.getFaults().size());
        WsdlFaultInfo fault = create.getFaults().get(0);
        assertEquals("OrderFault", fault.getName());
        assertEquals(new QName(ORDERS_NS, "OrderFaultDetail"), fault.getElement());
        assertNull(fault.getRef());

        List<XsdElementInfo> inputChildren = create.getInputChildren();
        assertEquals(2, inputChildren.size());
        assertEquals(new QName(ORDERS_NS, "order"), inputChildren.get(0).getName());
        assertEquals("{http://example.com/orders}OrderType", inputChildren.get(0).getTypeName());
        assertEquals(3, inputChildren.get(0).getChildren().size());
        assertTrue(inputChildren.get(0).findChild("quantity").isNillable());
        assertEquals(new QName(ORDERS_NS, "note"), inputChildren.get(1).getName());
        assertEquals(2, create.getOutputChildren().size());
        assertEquals("orderId", create.getOutputChildren().get(0).getName().getLocalPart());

        assertEquals("", soap11.getOperation("ping").getAction());
        WsdlOperation notify = soap11.getOperation("notify");
        assertNotNull(notify);
        assertTrue(notify.isOneWay());
        assertNull(notify.getOutputElement());

        WsdlPort soap12 = definition.findPort(SoapVersion.SOAP_1_2);
        assertNotNull(soap12);
        assertEquals("http://localhost:18080/soap/orders12", soap12.getEndpointAddress());
        assertEquals("urn:createOrder12", soap12.getOperation("createOrder").getAction());
    }

    @Test
    public void parseRpcLiteral() {
        WsdlDefinition definition = parser.parse(WsdlTestSupport.resourceLocation("wsdl11-rpc.wsdl"), null);
        assertEquals(WsdlVersion.WSDL_1_1, definition.getVersion());
        WsdlPort port = definition.findPort(SoapVersion.SOAP_1_1);
        assertNotNull(port);
        assertEquals(WsdlOperation.Style.RPC, port.getStyle());
        WsdlOperation add = port.getOperation("add");
        assertNotNull(add);
        assertEquals(WsdlOperation.Style.RPC, add.getStyle());
        assertEquals("urn:add", add.getAction());
        assertNull(add.getInputElement());
        assertNull(add.getOutputElement());
        assertEquals(1, add.getInputHeaders().size());
        assertEquals(new QName(RPC_NS, "Auth"), add.getInputHeaders().get(0).getElement());
        assertFalse(add.getInputHeaders().get(0).isMustUnderstand());
        assertEquals(1, add.getFaults().size());
        assertEquals(new QName(RPC_NS, "AddFaultDetail"), add.getFaults().get(0).getElement());
    }

    @Test
    public void rejectRpcEncoded() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("wsdl11-encoded.wsdl"), null);
            fail("expected SoapException for rpc/encoded");
        } catch (SoapException e) {
            assertTrue(e.getMessage().contains("encoded"));
        }
    }

    @Test
    public void parseWsdlImport() {
        WsdlDefinition definition = parser.parse(
                WsdlTestSupport.resourceLocation("wsdl11-import/main.wsdl"), null);
        assertEquals(1, definition.getPorts().size());
        WsdlPort port = definition.getPorts().get(0);
        assertEquals("http://localhost:18080/soap/imported11", port.getEndpointAddress());
        WsdlOperation hello = port.getOperation("hello");
        assertNotNull(hello);
        assertEquals("urn:hello11", hello.getAction());
        assertEquals(new QName("http://example.com/imp11", "Hello"), hello.getInputElement());
    }

    @Test
    public void rejectCyclicImport() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("cycle/a.wsdl"), null);
            fail("expected SoapException for cyclic import");
        } catch (SoapException e) {
            assertTrue(e.getMessage().toLowerCase().contains("cyclic"));
        }
    }

    @Test
    public void rejectXxe() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("xxe.wsdl"), null);
            fail("expected SoapException for DTD/XXE");
        } catch (SoapException e) {
            assertNotNull(e.getMessage());
        }
    }

    @Test
    public void rejectXxeInImportedXsd() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("wsdl11-xsd-xxe.wsdl"), null);
            fail("expected SoapException for DTD in imported XSD");
        } catch (SoapException e) {
            assertNotNull(e.getMessage());
        }
    }

    @Test
    public void rejectMalformedXml() {
        try {
            parser.parse(WsdlTestSupport.resourceLocation("malformed.wsdl"), null);
            fail("expected SoapException for malformed XML");
        } catch (SoapException e) {
            assertNotNull(e.getMessage());
        }
    }
}
