package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapPayloadWriter;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;
import java.net.URL;

/**
 * WSDL 测试辅助（加载 classpath 夹具、渲染 SoapPayloadWriter 为 XML 字符串）。
 */
final class WsdlTestSupport {

    private WsdlTestSupport() {
    }

    static String resourceLocation(String name) {
        URL url = WsdlTestSupport.class.getClassLoader().getResource("soap/wsdl/" + name);
        if (url == null) {
            throw new IllegalStateException("missing test fixture: soap/wsdl/" + name);
        }
        return url.toString();
    }

    static String render(SoapPayloadWriter writer) {
        try {
            StringWriter out = new StringWriter();
            XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
            writer.write(xml);
            xml.flush();
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException("failed to render payload writer", e);
        }
    }

    static String renderHeader(SoapHeader header) {
        try {
            StringWriter out = new StringWriter();
            XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
            xml.writeStartElement("", header.getName().getLocalPart(), header.getName().getNamespaceURI());
            header.getWriter().write(xml);
            xml.writeEndElement();
            xml.flush();
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException("failed to render header writer", e);
        }
    }
}
