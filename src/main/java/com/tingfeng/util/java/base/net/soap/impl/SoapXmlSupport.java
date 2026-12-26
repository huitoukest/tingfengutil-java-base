package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapException;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLResolver;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 安全加固的 StAX 工厂缓存与 XML 读写辅助（仅使用 JDK 8+ 保留的 {@code javax.xml.stream} API）。
 *
 * <p>仅将工厂对象缓存在 {@link ThreadLocal}（避免热路径重复发现/初始化，同时规避工厂并发问题）；
 * 每次调用创建独立的 reader/writer，不共享解析器状态或 writer 实例。</p>
 *
 * <p>所有 {@code XMLInputFactory} 关闭 DTD 与外部实体、开启命名空间感知、设置拒绝型
 * {@link XMLResolver}；DTD/外部实体触发的异常经 {@link #parseException} 统一转为
 * {@link SoapException}。{@code XMLOutputFactory} 开启命名空间修复，文本与属性转义由 StAX writer
 * 完成；片段捕获（{@link #captureElementXml} 等）配合 {@link NamespaceScope} 保留祖先作用域的
 * 命名空间声明，使响应 Header/Detail/XML 片段可独立解析。</p>
 *
 * <p>本类不可实例化且无共享可变状态；各线程仅通过自己的 ThreadLocal 工厂创建独立实例。</p>
 *
 * @author huitoukest
 */
public final class SoapXmlSupport {

    /** MTOM/XOP Include 命名空间。 */
    public static final String XOP_NAMESPACE = "http://www.w3.org/2004/08/xop/include";

    /** XML 命名空间。 */
    public static final String XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace";

    /** XMLNS 命名空间。 */
    public static final String XMLNS_NAMESPACE = "http://www.w3.org/2000/xmlns/";

    private static final ThreadLocal<XMLInputFactory> INPUT_FACTORY = new ThreadLocal<XMLInputFactory>() {
        @Override
        protected XMLInputFactory initialValue() {
            return createInputFactory();
        }
    };

    private static final ThreadLocal<XMLOutputFactory> OUTPUT_FACTORY = new ThreadLocal<XMLOutputFactory>() {
        @Override
        protected XMLOutputFactory initialValue() {
            return createOutputFactory();
        }
    };

    private SoapXmlSupport() {
    }

    /**
     * 返回当前线程缓存的加固 XMLInputFactory（禁 DTD/外部实体 + 拒绝型 resolver）。
     */
    public static XMLInputFactory inputFactory() {
        return INPUT_FACTORY.get();
    }

    /**
     * 返回当前线程缓存的 XMLOutputFactory（开启命名空间修复）。
     */
    public static XMLOutputFactory outputFactory() {
        return OUTPUT_FACTORY.get();
    }

    // 加固项：SUPPORT_DTD/外部实体关闭、命名空间感知、拒绝型 resolver；禁止 XXE 与实体扩展攻击
    private static XMLInputFactory createInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.TRUE);
        factory.setProperty(XMLInputFactory.IS_COALESCING, Boolean.FALSE);
        factory.setXMLResolver(new XMLResolver() {
            @Override
            public Object resolveEntity(String publicID, String systemID, String baseURI, String namespace)
                    throws XMLStreamException {
                throw new XMLStreamException("External entity resolution is forbidden: " + systemID);
            }
        });
        return factory;
    }

    private static XMLOutputFactory createOutputFactory() {
        XMLOutputFactory factory = XMLOutputFactory.newInstance();
        factory.setProperty(XMLOutputFactory.IS_REPAIRING_NAMESPACES, Boolean.TRUE);
        return factory;
    }

    /**
     * 按指定字符集（null 时 UTF-8）创建安全 XMLStreamReader；reader 为本次调用独占，
     * XML 声明编码仍由解析器处理，调用方负责关闭。
     */
    public static XMLStreamReader createReader(InputStream in, Charset charset) {
        Charset cs = charset == null ? StandardCharsets.UTF_8 : charset;
        try {
            return inputFactory().createXMLStreamReader(new InputStreamReader(in, cs));
        } catch (XMLStreamException e) {
            throw parseException("create SOAP XML reader", e);
        }
    }

    /**
     * 从字节数组创建安全 XMLStreamReader，语义同流式入口。
     */
    public static XMLStreamReader createReader(byte[] xml, Charset charset) {
        return createReader(new ByteArrayInputStream(xml), charset);
    }

    /**
     * 直接向输出流创建 XMLStreamWriter（encoding 为空时默认 UTF-8，避免中间 String 转码），
     * 每次调用新建 writer，不共享实例。
     */
    public static XMLStreamWriter createWriter(OutputStream out, String encoding) {
        String enc = encoding == null || encoding.length() == 0 ? "UTF-8" : encoding;
        try {
            return outputFactory().createXMLStreamWriter(out, enc);
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to create StAX XML writer", e);
        }
    }

    /**
     * 把 XMLStreamException 转换为 SoapException；命中 DTD/外部实体关键字时使用明确的安全错误描述。
     */
    public static SoapException parseException(String action, XMLStreamException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("doctype") || lower.contains("dtd") || lower.contains("external entity")) {
            return new SoapException("DTD and external entities are forbidden in SOAP XML (" + action + ")", e);
        }
        return new SoapException("Failed to " + action + " (DTD and external entities are forbidden): "
                + message, e);
    }

    /**
     * 写出元素起始标签并按需声明 QName 对应的命名空间前缀；空命名空间不声明前缀。
     */
    public static void startElement(XMLStreamWriter out, QName name) throws XMLStreamException {
        if (name == null) {
            throw new XMLStreamException("element QName must not be null");
        }
        String uri = name.getNamespaceURI();
        String local = name.getLocalPart();
        if (uri == null || uri.length() == 0) {
            out.writeStartElement(local);
            return;
        }
        PrefixResolution resolution = resolvePrefix(out, uri);
        out.writeStartElement(resolution.prefix, local, uri);
        if (resolution.declare) {
            out.writeNamespace(resolution.prefix, uri);
        }
    }

    private static PrefixResolution resolvePrefix(XMLStreamWriter out, String namespaceUri)
            throws XMLStreamException {
        javax.xml.namespace.NamespaceContext ctx = out.getNamespaceContext();
        if (ctx != null) {
            try {
                String existing = ctx.getPrefix(namespaceUri);
                if (existing != null && existing.length() > 0) {
                    return new PrefixResolution(existing, false);
                }
            } catch (RuntimeException ignored) {
                // 部分实现不支持反向查找，按新建前缀处理
            }
        }
        return new PrefixResolution(generatePrefix(ctx, null), true);
    }

    /**
     * 在当前已打开的元素上为 URI 解析/声明可用前缀并返回（空串表示无命名空间），
     * 供 QName 文本值使用。
     */
    public static String declareNamespace(XMLStreamWriter out, String namespaceUri) throws XMLStreamException {
        if (namespaceUri == null || namespaceUri.length() == 0) {
            return "";
        }
        javax.xml.namespace.NamespaceContext ctx = out.getNamespaceContext();
        String existing = null;
        if (ctx != null) {
            try {
                existing = ctx.getPrefix(namespaceUri);
            } catch (RuntimeException ignored) {
                // 部分实现不支持反向查找，按新建前缀处理
            }
        }
        if (existing != null && existing.length() > 0) {
            return existing;
        }
        String prefix = generatePrefix(ctx, null);
        out.writeNamespace(prefix, namespaceUri);
        return prefix;
    }

    private static String generatePrefix(javax.xml.namespace.NamespaceContext ctx, String preferred)
            throws XMLStreamException {
        if (preferred != null && preferred.length() > 0
                && !"xml".equals(preferred) && !"xmlns".equals(preferred)) {
            if (ctx == null || ctx.getNamespaceURI(preferred) == null) {
                return preferred;
            }
        }
        for (int i = 1; i < Integer.MAX_VALUE; i++) {
            String candidate = "ns" + i;
            if (ctx == null || ctx.getNamespaceURI(candidate) == null) {
                return candidate;
            }
        }
        throw new XMLStreamException("Unable to generate a unique namespace prefix");
    }

    /**
     * 写出 QName 文本值（{@code prefix:local}）并在包含元素上声明其命名空间（前缀缺失时自动生成），
     * 文本由 StAX writer 转义。
     */
    public static void writeQNameValue(XMLStreamWriter out, QName value) throws XMLStreamException {
        if (value == null) {
            return;
        }
        String uri = value.getNamespaceURI();
        String local = value.getLocalPart();
        if (uri == null || uri.length() == 0) {
            out.writeCharacters(local);
            return;
        }
        String prefix = declareNamespace(out, uri);
        out.writeCharacters(prefix.length() == 0 ? local : prefix + ":" + local);
    }

    /**
     * 读取当前 START_ELEMENT 的文本内容并停留在对应 END_ELEMENT；跳过注释/PI/子元素。
     */
    public static String readText(XMLStreamReader reader) throws XMLStreamException {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA
                    || event == XMLStreamConstants.SPACE || event == XMLStreamConstants.ENTITY_REFERENCE) {
                sb.append(reader.getText());
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
        return sb.toString().trim();
    }

    /**
     * 跳过当前 START_ELEMENT 的整个子树，停留在它的 END_ELEMENT。
     */
    public static void skipElement(XMLStreamReader reader) throws XMLStreamException {
        if (reader.getEventType() != XMLStreamConstants.START_ELEMENT) {
            return;
        }
        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    /**
     * 将 reader 当前 START_ELEMENT 的完整子树序列化为独立 XML 片段（不含 XML 声明），
     * 停留在对应 END_ELEMENT；输出文本/属性经 StAX 转义，并保留元素自身及
     * {@code inheritedNamespaces} 中的祖先作用域命名空间声明。
     */
    public static String captureElementXml(XMLStreamReader reader, Map<String, String> inheritedNamespaces)
            throws XMLStreamException {
        StringWriter sw = new StringWriter();
        XMLStreamWriter writer = outputFactory().createXMLStreamWriter(sw);
        writeCurrentStartElement(reader, writer, inheritedNamespaces);
        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
                writeCurrentStartElement(reader, writer, null);
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
                writer.writeEndElement();
            } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA
                    || event == XMLStreamConstants.SPACE) {
                writer.writeCharacters(reader.getText());
            } else if (event == XMLStreamConstants.COMMENT) {
                writer.writeComment(reader.getText());
            }
        }
        writer.flush();
        return sw.toString();
    }

    /**
     * 序列化当前 START_ELEMENT 子树（无显式继承作用域）。
     */
    public static String captureElementXml(XMLStreamReader reader) throws XMLStreamException {
        return captureElementXml(reader, null);
    }

    /**
     * 序列化当前 START_ELEMENT 的所有直接子元素 XML（不含外层标签），停留在对应 END_ELEMENT；
     * 用于 Fault detail 等片段捕获，保留继承命名空间。
     */
    public static String captureChildrenXml(XMLStreamReader reader, Map<String, String> inheritedNamespaces)
            throws XMLStreamException {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                if (depth == 1) {
                    sb.append(captureElementXml(reader, inheritedNamespaces));
                } else {
                    depth++;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
        return sb.toString();
    }

    /**
     * 序列化从当前位置到 Body 结束之间的全部子元素 XML。
     *
     * <p>reader 应位于 Body 首个子元素 START_ELEMENT 或 Body END_ELEMENT；
     * 若已位于 END_ELEMENT 则返回空串。</p>
     */
    public static String captureRemainingBodyXml(XMLStreamReader reader, Map<String, String> inheritedNamespaces)
            throws XMLStreamException {
        if (reader.getEventType() == XMLStreamConstants.END_ELEMENT
                || reader.getEventType() == XMLStreamConstants.END_DOCUMENT) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (reader.getEventType() == XMLStreamConstants.START_ELEMENT) {
            sb.append(captureElementXml(reader, inheritedNamespaces));
        }
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                sb.append(captureElementXml(reader, inheritedNamespaces));
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return sb.toString();
    }

    // 片段捕获时重写起始标签：跳过 xmlns 属性形式、补写祖先命名空间声明，属性/文本由 writer 转义
    private static void writeCurrentStartElement(XMLStreamReader reader, XMLStreamWriter writer,
                                                 Map<String, String> inheritedNamespaces)
            throws XMLStreamException {
        String uri = reader.getNamespaceURI();
        String prefix = reader.getPrefix();
        String local = reader.getLocalName();
        if (uri == null || uri.length() == 0) {
            writer.writeStartElement(local);
        } else {
            writer.writeStartElement(prefix == null ? "" : prefix, local, uri);
        }

        Set<String> declared = new HashSet<String>();
        int nsCount = reader.getNamespaceCount();
        for (int i = 0; i < nsCount; i++) {
            String p = reader.getNamespacePrefix(i);
            String u = reader.getNamespaceURI(i);
            String normalized = p == null ? "" : p;
            if ("xml".equals(normalized) || "xmlns".equals(normalized)) {
                continue;
            }
            if (normalized.length() == 0) {
                writer.writeDefaultNamespace(u == null ? "" : u);
            } else {
                writer.writeNamespace(normalized, u == null ? "" : u);
            }
            declared.add(normalized);
        }
        if (inheritedNamespaces != null) {
            for (Map.Entry<String, String> entry : inheritedNamespaces.entrySet()) {
                String p = entry.getKey();
                String u = entry.getValue();
                if (p == null || "xml".equals(p) || "xmlns".equals(p) || u == null || u.length() == 0
                        || declared.contains(p)) {
                    continue;
                }
                if (p.length() == 0) {
                    writer.writeDefaultNamespace(u);
                } else {
                    writer.writeNamespace(p, u);
                }
            }
        }

        int attrCount = reader.getAttributeCount();
        for (int i = 0; i < attrCount; i++) {
            String attrNs = reader.getAttributeNamespace(i);
            if (XMLNS_NAMESPACE.equals(attrNs)) {
                continue;
            }
            String attrPrefix = reader.getAttributePrefix(i);
            String attrLocal = reader.getAttributeLocalName(i);
            String attrValue = reader.getAttributeValue(i);
            if (attrPrefix == null || attrPrefix.length() == 0) {
                writer.writeAttribute(attrLocal, attrValue);
            } else {
                writer.writeAttribute(attrPrefix, attrNs == null ? "" : attrNs,
                        attrLocal, attrValue);
            }
        }
    }

    private static final class PrefixResolution {
        private final String prefix;
        private final boolean declare;

        private PrefixResolution(String prefix, boolean declare) {
            this.prefix = prefix;
            this.declare = declare;
        }
    }

    /**
     * 解析期间跟踪 StAX reader 的命名空间作用域，供片段序列化保留继承声明。
     * 每次解析独立创建，非线程共享；push/pop 须与 START_ELEMENT/END_ELEMENT 配对。
     */
    public static final class NamespaceScope {

        private final Map<String, String> current = new HashMap<String, String>();
        private final Deque<List<String>> undoStack = new ArrayDeque<List<String>>();

        /**
         * 进入一个 START_ELEMENT 时调用，记录该元素声明的命名空间。
         */
        public void push(XMLStreamReader reader) {
            List<String> undo = new ArrayList<String>();
            int count = reader.getNamespaceCount();
            for (int i = 0; i < count; i++) {
                String prefix = reader.getNamespacePrefix(i);
                String uri = reader.getNamespaceURI(i);
                String key = prefix == null ? "" : prefix;
                if ("xml".equals(key) || "xmlns".equals(key) || uri == null) {
                    continue;
                }
                if (!current.containsKey(key)) {
                    undo.add(key);
                }
                current.put(key, uri);
            }
            undoStack.push(undo);
        }

        /**
         * 离开一个 END_ELEMENT 时调用，撤销该元素作用域内的声明。
         */
        public void pop() {
            if (undoStack.isEmpty()) {
                return;
            }
            for (String prefix : undoStack.pop()) {
                current.remove(prefix);
            }
        }

        /**
         * 返回当前作用域的快照。
         */
        public Map<String, String> snapshot() {
            return new HashMap<String, String>(current);
        }
    }
}
