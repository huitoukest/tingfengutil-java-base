package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapException;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLResolver;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;

/**
 * 仅供可选 JAXB 适配器使用的加固 StAX 工厂。
 *
 * <p>禁用 DTD 与外部实体，{@link XMLResolver} 拒绝任何外部查找；关闭 repairing namespaces，
 * 命名空间声明由 {@link JaxbCodec}/{@link JaxbFragment} 显式处理。StAX 工厂不保证线程安全，
 * 故按线程缓存（{@link ThreadLocal}）。</p>
 *
 * @author huitoukest
 */
public final class JaxbXmlSupport {

    private static final ThreadLocal<XMLInputFactory> INPUT = new ThreadLocal<XMLInputFactory>() {
        @Override
        protected XMLInputFactory initialValue() {
            XMLInputFactory factory = XMLInputFactory.newInstance();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
            factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
            factory.setXMLResolver(new XMLResolver() {
                @Override
                public Object resolveEntity(String publicID, String systemID, String baseURI, String namespace)
                        throws XMLStreamException {
                    throw new XMLStreamException("External XML entities are not allowed");
                }
            });
            return factory;
        }
    };

    private static final ThreadLocal<XMLOutputFactory> OUTPUT = new ThreadLocal<XMLOutputFactory>() {
        @Override
        protected XMLOutputFactory initialValue() {
            XMLOutputFactory factory = XMLOutputFactory.newInstance();
            factory.setProperty(XMLOutputFactory.IS_REPAIRING_NAMESPACES, Boolean.FALSE);
            return factory;
        }
    };

    private JaxbXmlSupport() {
    }

    /**
     * 用加固输入工厂从 {@link Reader} 创建 StAX 读取器。
     */
    public static XMLStreamReader createReader(Reader in) throws XMLStreamException {
        return INPUT.get().createXMLStreamReader(in);
    }

    /**
     * 从字符串创建 StAX 读取器。
     */
    public static XMLStreamReader createReader(String xml) throws XMLStreamException {
        return createReader(new StringReader(xml));
    }

    /**
     * 用非 repairing 输出工厂创建 StAX 写入器。
     */
    public static XMLStreamWriter createWriter(Writer out) throws XMLStreamException {
        return OUTPUT.get().createXMLStreamWriter(out);
    }

    /**
     * 用合成根元素包裹 SOAP Body 负载片段（允许一个或多个顶层元素），
     * 返回的读取器已定位到合成根的 START_ELEMENT。
     */
    public static XMLStreamReader createPayloadReader(String payloadXml) {
        try {
            String wrapped = "<__soap_jaxb_root>" + (payloadXml == null ? "" : payloadXml) + "</__soap_jaxb_root>";
            XMLStreamReader reader = createReader(wrapped);
            while (reader.hasNext()) {
                if (reader.next() == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
                    return reader;
                }
            }
            throw new SoapException("SOAP response payload contains no XML element");
        } catch (XMLStreamException e) {
            throw new SoapException("Invalid SOAP response payload XML", e);
        }
    }
}
