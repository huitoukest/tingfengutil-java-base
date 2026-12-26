package com.tingfeng.util.java.base.net.soap.jaxb;

import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.impl.JaxbCodec;
import com.tingfeng.util.java.base.net.soap.impl.JaxbContextCache;
import com.tingfeng.util.java.base.net.soap.impl.JaxbFragment;
import com.tingfeng.util.java.base.net.soap.impl.JaxbSupport;
import com.tingfeng.util.java.base.net.soap.impl.JaxbXmlSupport;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.activation.DataHandler;
import javax.activation.DataSource;
import javax.xml.bind.JAXBContext;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests for JAXB availability probing, context caching, scalar conversion, StAX/JAXB
 * marshalling and MTOM AttachmentMarshaller/AttachmentUnmarshaller integration.
 *
 * @author huitoukest
 */
public class JaxbCodecTest {

    @BeforeClass
    public static void requireJaxb() {
        Assume.assumeTrue("JDK 8 built-in JAXB or javax JAXB 2.3 runtime required", JaxbSupport.isAvailable());
    }

    @Test
    public void availabilityAndGuidanceMessage() {
        assertTrue(JaxbSupport.isAvailable());
        JaxbSupport.requireAvailable();
        assertTrue(JaxbSupport.MISSING_MESSAGE.contains("javax.xml.bind:jaxb-api"));
        assertTrue(JaxbSupport.MISSING_MESSAGE.contains("jaxb-runtime"));
    }

    @Test
    public void contextCacheReusesSameSetAndSeparatesDifferentSets() {
        JaxbContextCache cache = new JaxbContextCache();
        JAXBContext first = cache.getContext(JaxbTestModels.Order.class, JaxbTestModels.Customer.class);
        JAXBContext second = cache.getContext(JaxbTestModels.Customer.class, JaxbTestModels.Order.class);
        assertSame(first, second);
        assertEquals(1, cache.size());
        JAXBContext other = cache.getContext(JaxbTestModels.TraceHeader.class);
        assertNotSame(first, other);
        assertEquals(2, cache.size());
        JAXBContext shared = JaxbContextCache.shared().getContext(
                Arrays.asList(JaxbTestModels.Order.class, JaxbTestModels.Customer.class));
        assertTrue(shared != null);
        assertSame(shared, JaxbContextCache.shared().getContext(
                JaxbTestModels.Customer.class, JaxbTestModels.Order.class));
        try {
            cache.getContext();
            fail("empty class set should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        cache.clear();
        assertEquals(0, cache.size());
    }

    @Test
    public void escapedScalarTextRoundTrip() throws Exception {
        String xml = "<echoResult xmlns=\"" + JaxbTestModels.NS
                + "\">ECHO:hello &amp; &lt;world&gt;</echoResult>";
        XMLStreamReader reader = JaxbXmlSupport.createReader(xml);
        while (reader.hasNext() && reader.next() != XMLStreamConstants.START_ELEMENT) {
            // skip
        }
        assertEquals("ECHO:hello & <world>", JaxbCodec.unmarshalElement(reader, String.class, null));
    }

    @Test
    public void scalarRoundTrip() throws Exception {
        assertTrue(JaxbCodec.isScalar(String.class));
        assertTrue(JaxbCodec.isScalar(int.class));
        assertTrue(JaxbCodec.isScalar(Integer.class));
        assertTrue(JaxbCodec.isScalar(BigDecimal.class));
        assertTrue(JaxbCodec.isScalar(boolean.class));
        assertTrue(JaxbCodec.isScalar(JaxbTestModels.Status.class));
        assertTrue(JaxbCodec.isScalar(QName.class));
        assertTrue(JaxbCodec.isScalar(byte[].class));
        assertFalse(JaxbCodec.isScalar(JaxbTestModels.Order.class));

        assertEquals("hello & <xml>", JaxbCodec.parseScalar("hello & <xml>", String.class));
        assertEquals(Integer.valueOf(42), JaxbCodec.parseScalar("42", int.class));
        assertEquals(Boolean.TRUE, JaxbCodec.parseScalar("true", Boolean.class));
        assertEquals(Boolean.FALSE, JaxbCodec.parseScalar("0", boolean.class));
        assertEquals(new BigDecimal("12.34"), JaxbCodec.parseScalar("12.34", BigDecimal.class));
        assertEquals(new BigInteger("9876543210"), JaxbCodec.parseScalar("9876543210", BigInteger.class));
        assertEquals(JaxbTestModels.Status.DONE, JaxbCodec.parseScalar("DONE", JaxbTestModels.Status.class));
        assertEquals(Character.valueOf('A'), JaxbCodec.parseScalar("A", Character.class));
        assertEquals(Character.valueOf('B'), JaxbCodec.parseScalar("B", char.class));
        assertArrayEquals(new byte[]{1, 2, 3, 4}, JaxbCodec.parseScalar("AQIDBA==", byte[].class));

        StringWriter out = new StringWriter();
        XMLStreamWriter writer = JaxbXmlSupport.createWriter(out);
        writer.writeStartElement("root");
        writer.writeNamespace("ex", JaxbTestModels.NS);
        writer.writeStartElement("bytes");
        JaxbCodec.writeScalar(writer, new byte[]{1, 2, 3, 4});
        writer.writeEndElement();
        writer.writeStartElement("enum");
        JaxbCodec.writeScalar(writer, JaxbTestModels.Status.NEW);
        writer.writeEndElement();
        writer.writeStartElement("qname");
        JaxbCodec.writeScalar(writer, new QName(JaxbTestModels.NS, "thing"));
        writer.writeEndElement();
        writer.writeEndElement();
        writer.flush();

        XMLStreamReader reader = JaxbXmlSupport.createReader(out.toString());
        nextStart(reader);
        assertEquals("root", reader.getLocalName());
        nextStart(reader);
        assertEquals("AQIDBA==", JaxbCodec.readElementText(reader));
        nextStart(reader);
        assertEquals("NEW", JaxbCodec.readElementText(reader));
        nextStart(reader);
        javax.xml.namespace.NamespaceContext nc = reader.getNamespaceContext();
        String lexical = JaxbCodec.readElementText(reader);
        assertEquals("ex:thing", lexical);
        assertEquals(JaxbTestModels.NS, nc.getNamespaceURI("ex"));
        assertEquals(new QName(JaxbTestModels.NS, "thing", "ex"),
                JaxbCodec.parseScalar(lexical, QName.class, nc));
    }

    @Test
    public void complexElementRoundTripThroughStax() throws Exception {
        JaxbTestModels.Order order = new JaxbTestModels.Order(17, "Alice", JaxbTestModels.Status.DONE);
        order.tags = new byte[]{9, 8, 7};
        order.qname = new QName(JaxbTestModels.NS, "invoice");

        QName name = new QName(JaxbTestModels.NS, "orderElement");
        JaxbFragment fragment = new JaxbFragment();
        JaxbCodec.writeElement(name, order, fragment.writer(), null);
        String xml = fragment.toXml();
        assertTrue(xml.contains("orderElement"));
        assertTrue(xml.contains("Alice"));
        assertTrue(xml.contains("DONE"));

        // Replay into a fresh writer to verify namespace/prefix handling on a different StAX writer.
        StringWriter replayed = new StringWriter();
        XMLStreamWriter target = JaxbXmlSupport.createWriter(replayed);
        target.writeStartElement("body");
        fragment.replay(target);
        target.writeEndElement();
        target.flush();

        XMLStreamReader reader = JaxbXmlSupport.createReader(replayed.toString());
        nextStart(reader);
        nextStart(reader);
        assertEquals(new QName(JaxbTestModels.NS, "orderElement"), JaxbFragment.currentName(reader));
        JaxbTestModels.Order parsed = JaxbCodec.unmarshalElement(reader, JaxbTestModels.Order.class, null);
        assertEquals(order, parsed);
        assertArrayEquals(order.tags, parsed.tags);
    }

    @Test
    public void writeComplexContentForHeaderWithoutOuterWrapper() throws Exception {
        JaxbTestModels.TraceHeader trace = new JaxbTestModels.TraceHeader("req-42");
        JaxbFragment content = new JaxbFragment();
        JaxbCodec.writeElement(new QName(JaxbTestModels.NS, "trace"), trace, content.writer(), null);

        StringWriter out = new StringWriter();
        XMLStreamWriter writer = JaxbXmlSupport.createWriter(out);
        writer.writeStartElement("hdr");
        writer.writeNamespace("t", JaxbTestModels.NS);
        writer.writeStartElement("t", "trace", JaxbTestModels.NS);
        content.replayInner(writer);
        writer.writeEndElement();
        writer.writeEndElement();
        writer.flush();

        XMLStreamReader reader = JaxbXmlSupport.createReader(out.toString());
        nextStart(reader);
        nextStart(reader);
        nextStart(reader);
        assertEquals("requestId", reader.getLocalName());
        assertEquals("req-42", JaxbCodec.readElementText(reader));
    }

    @Test
    public void mtomAttachmentMarshallerAndUnmarshaller() throws Exception {
        byte[] data = new byte[]{10, 20, 30, 40, 50};
        JaxbTestModels.Order order = new JaxbTestModels.Order(5, "Bob", JaxbTestModels.Status.NEW);
        order.payload = new DataHandler(new BytesDataSource(data, "application/octet-stream"));

        JaxbCodec.AttachmentCollector collector = new JaxbCodec.AttachmentCollector();
        JaxbFragment fragment = new JaxbFragment();
        JaxbCodec.writeElement(new QName(JaxbTestModels.NS, "upload"), order, fragment.writer(), collector);
        String xml = fragment.toXml();

        assertEquals(1, collector.getAttachments().size());
        SoapAttachment attachment = collector.getAttachments().get(0);
        String cid = SoapAttachment.normalizeContentId(attachment.getContentId());
        assertTrue("expected xop:Include with cid in " + xml, xml.contains("xop:Include"));
        assertTrue("expected cid reference in " + xml, xml.contains("cid:" + cid));

        XMLStreamReader reader = JaxbXmlSupport.createReader(xml);
        nextStart(reader);
        Map<String, SoapAttachment> map = JaxbCodec.attachmentMap(collector.getAttachments());
        assertEquals(1, map.size());
        JaxbTestModels.Order parsed = JaxbCodec.unmarshalElement(reader, JaxbTestModels.Order.class, map);
        assertEquals(5, parsed.id);
        assertEquals("Bob", parsed.customer.name);
        assertArrayEquals(data, readAll(parsed.payload.getInputStream()));
        assertEquals("application/octet-stream", parsed.payload.getContentType());
    }

    @Test
    public void attachmentUnmarshallerResolvesByteArraysAndRejectsUnknownCid() throws Exception {
        byte[] data = new byte[]{7, 7, 7};
        Map<String, SoapAttachment> map = JaxbCodec.attachmentMap(
                Arrays.asList(SoapAttachment.fromBytes("cid:abc@soap", "application/octet-stream", data)));
        JaxbCodec.JaxbAttachmentUnmarshaller unmarshaller = new JaxbCodec.JaxbAttachmentUnmarshaller(map);
        assertTrue(unmarshaller.isXOPPackage());
        assertArrayEquals(data, unmarshaller.getAttachmentAsByteArray("cid:abc@soap"));
        assertArrayEquals(data, readAll(unmarshaller.getAttachmentAsDataHandler("<abc@soap>").getInputStream()));
        assertEquals(null, unmarshaller.getAttachmentAsDataHandler("cid:missing@soap"));
        assertEquals(null, unmarshaller.getAttachmentAsByteArray("cid:missing@soap"));
    }

    @Test
    public void unsupportedScalarThrowsSoapException() throws Exception {
        StringWriter out = new StringWriter();
        XMLStreamWriter writer = JaxbXmlSupport.createWriter(out);
        writer.writeStartElement("root");
        try {
            JaxbCodec.writeScalar(writer, new Object());
            fail("unsupported scalar must fail");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("Unsupported scalar"));
        }
        try {
            JaxbCodec.parseScalar("x", JaxbTestModels.Order.class);
            fail("unsupported scalar target must fail");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("Unsupported scalar"));
        }
    }

    private static void nextStart(XMLStreamReader reader) {
        try {
            while (reader.hasNext() && reader.next() != XMLStreamConstants.START_ELEMENT) {
                // skip non-start events
            }
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static final class BytesDataSource implements DataSource {
        private final byte[] data;
        private final String contentType;

        private BytesDataSource(byte[] data, String contentType) {
            this.data = data;
            this.contentType = contentType;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(data);
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            throw new IOException("read-only");
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public String getName() {
            return "bytes.bin";
        }
    }
}
