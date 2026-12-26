package com.tingfeng.util.java.base.net.soap.impl;

import javax.xml.namespace.NamespaceContext;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 边写边录制格式良好的 StAX XML 片段，并可回放至任意 {@link XMLStreamWriter}（如 SOAP 信封写入器），
 * 无需 repairing writer 即可保证前缀与命名空间声明正确。
 *
 * <p>录制写入器委派给真实 JDK StAX 写入器，保持与直接编组一致的 {@link NamespaceContext}
 * 与前缀绑定语义；回放时若目标已有前缀冲突则生成 {@code jaxbrN} 新前缀重映射，
 * {@link #replayInner(XMLStreamWriter)} 仍保留外层元素上的命名空间声明以保证内部前缀可解析。
 * DTD 写入被拒绝。</p>
 *
 * @author huitoukest
 */
public final class JaxbFragment {

    private static final AtomicLong PREFIX_SEQ = new AtomicLong();

    private final List<Op> ops = new ArrayList<Op>();
    private final StringWriter text = new StringWriter();
    private final Recorder recorder;

    public JaxbFragment() {
        try {
            recorder = new Recorder(JaxbXmlSupport.createWriter(text));
        } catch (XMLStreamException e) {
            throw new IllegalStateException("Unable to create StAX writer", e);
        }
    }

    /**
     * 返回录制写入器，调用方照常写 StAX 事件即可。
     */
    public XMLStreamWriter writer() {
        return recorder;
    }

    /**
     * 刷新底层写入器并以字符串形式返回录制的 XML。
     */
    public String toXml() {
        recorder.flushQuietly();
        return text.toString();
    }

    /**
     * 回放完整片段（含最外层元素）。
     */
    public void replay(XMLStreamWriter target) throws XMLStreamException {
        replay(target, false);
    }

    /**
     * 仅回放最外层元素的子节点内容；最外层元素上的命名空间声明仍会重放，
     * 以保证内部前缀在目标写入器上可解析。
     */
    public void replayInner(XMLStreamWriter target) throws XMLStreamException {
        replay(target, true);
    }

    /**
     * 按顺序回放录制的操作；{@code inner=true} 时跳过根元素的 Start/End，
     * 并通过 {@code remap} 跟踪因目标前缀冲突而重命名的前缀。
     */
    private void replay(XMLStreamWriter target, boolean inner) throws XMLStreamException {
        int skipStart = 0;
        int skipEnd = 0;
        if (inner) {
            for (int i = 0; i < ops.size(); i++) {
                if (ops.get(i).kind == Op.START_ELEMENT) {
                    skipStart = i;
                    int depth = 1;
                    for (int j = i + 1; j < ops.size(); j++) {
                        if (ops.get(j).kind == Op.START_ELEMENT) {
                            depth++;
                        } else if (ops.get(j).kind == Op.END_ELEMENT) {
                            depth--;
                            if (depth == 0) {
                                skipEnd = j;
                                break;
                            }
                        }
                    }
                    break;
                }
            }
        }
        Map<String, String> remap = new HashMap<String, String>();
        for (int i = 0; i < ops.size(); i++) {
            if (inner && (i == skipStart || i == skipEnd)) {
                continue;
            }
            Op op = ops.get(i);
            switch (op.kind) {
                case Op.START_ELEMENT:
                    writeStart(target, op, remap);
                    break;
                case Op.END_ELEMENT:
                    target.writeEndElement();
                    break;
                case Op.NAMESPACE:
                    writeNamespace(target, remap.get(op.prefix) == null ? op.prefix : remap.get(op.prefix), op.value);
                    break;
                case Op.DEFAULT_NAMESPACE:
                    writeNamespace(target, "", op.value);
                    break;
                case Op.ATTRIBUTE:
                    writeAttribute(target, op, remap);
                    break;
                case Op.CHARACTERS:
                    target.writeCharacters(op.value);
                    break;
                case Op.CDATA:
                    target.writeCData(op.value);
                    break;
                case Op.COMMENT:
                    target.writeComment(op.value);
                    break;
                case Op.PROCESSING_INSTRUCTION:
                    target.writeProcessingInstruction(op.prefix, op.value);
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * 回放 StartElement，必要时显式声明命名空间或重映射冲突前缀，并清空目标已有的默认命名空间。
     */
    private static void writeStart(XMLStreamWriter target, Op op, Map<String, String> remap)
            throws XMLStreamException {
        String prefix = op.prefix == null ? "" : op.prefix;
        String ns = op.value == null ? "" : op.value;
        String local = op.local;
        if (ns.isEmpty()) {
            target.writeStartElement(local);
            NamespaceContext nc = target.getNamespaceContext();
            if (nc != null && nc.getNamespaceURI("") != null && !nc.getNamespaceURI("").isEmpty()) {
                target.writeDefaultNamespace("");
            }
            return;
        }
        if (!prefix.isEmpty()) {
            String bound = boundUri(target, prefix);
            if (bound == null || bound.isEmpty()) {
                target.writeStartElement(prefix, local, ns);
                target.writeNamespace(prefix, ns);
            } else if (!ns.equals(bound)) {
                String fresh = "jaxbr" + PREFIX_SEQ.incrementAndGet();
                remap.put(prefix, fresh);
                prefix = fresh;
                target.writeStartElement(prefix, local, ns);
                target.writeNamespace(prefix, ns);
            } else {
                target.writeStartElement(prefix, local, ns);
            }
            return;
        }
        // 录制元素使用默认命名空间，需在目标上显式绑定该命名空间
        String defaultBound = boundUri(target, "");
        if (ns.equals(defaultBound)) {
            target.writeStartElement("", local, ns);
        } else if (defaultBound == null || defaultBound.isEmpty()) {
            target.writeStartElement("", local, ns);
            target.writeDefaultNamespace(ns);
        } else {
            String fresh = "jaxbr" + PREFIX_SEQ.incrementAndGet();
            remap.put("", fresh);
            target.writeStartElement(fresh, local, ns);
            target.writeNamespace(fresh, ns);
        }
    }

    /**
     * 仅当目标尚未绑定对应前缀/URI 时写出命名空间声明，避免重复声明。
     */
    private static void writeNamespace(XMLStreamWriter target, String prefix, String uri)
            throws XMLStreamException {
        String p = prefix == null ? "" : prefix;
        String u = uri == null ? "" : uri;
        if (p.isEmpty()) {
            if (!u.isEmpty() && !u.equals(boundUri(target, ""))) {
                target.writeDefaultNamespace(u);
            }
            return;
        }
        if (u.isEmpty() || u.equals(boundUri(target, p))) {
            return;
        }
        target.writeNamespace(p, u);
    }

    /**
     * 回放属性，带命名空间的属性跟随前缀重映射表。
     */
    private static void writeAttribute(XMLStreamWriter target, Op op, Map<String, String> remap)
            throws XMLStreamException {
        String prefix = op.prefix == null ? "" : op.prefix;
        String ns = op.namespace == null ? "" : op.namespace;
        String local = op.local;
        String value = op.value == null ? "" : op.value;
        if (prefix.isEmpty() && ns.isEmpty()) {
            target.writeAttribute(local, value);
            return;
        }
        if (!prefix.isEmpty() && remap.containsKey(prefix)) {
            prefix = remap.get(prefix);
        }
        target.writeAttribute(prefix, ns, local, value);
    }

    private static String boundUri(XMLStreamWriter writer, String prefix) {
        NamespaceContext nc = writer.getNamespaceContext();
        if (nc == null) {
            return null;
        }
        return nc.getNamespaceURI(prefix == null ? "" : prefix);
    }

    /**
     * 录制代理：每写一个 StAX 事件即追加一条 {@link Op}，并同步委派给真实写入器以维护前缀上下文。
     */
    private final class Recorder implements XMLStreamWriter {

        private final XMLStreamWriter delegate;

        private Recorder(XMLStreamWriter delegate) {
            this.delegate = delegate;
        }

        private void flushQuietly() {
            try {
                delegate.flush();
            } catch (XMLStreamException ignored) {
                // StringWriter 的 flush 无实际操作
            }
        }

        private void add(int kind, String prefix, String local, String namespace, String value) {
            ops.add(new Op(kind, prefix, local, namespace, value));
        }

        @Override
        public void writeStartElement(String localName) throws XMLStreamException {
            delegate.writeStartElement(localName);
            add(Op.START_ELEMENT, "", localName, "", "");
        }

        @Override
        public void writeStartElement(String namespaceURI, String localName) throws XMLStreamException {
            delegate.writeStartElement(namespaceURI, localName);
            add(Op.START_ELEMENT, "", localName, namespaceURI, namespaceURI);
        }

        @Override
        public void writeStartElement(String prefix, String localName, String namespaceURI)
                throws XMLStreamException {
            delegate.writeStartElement(prefix, localName, namespaceURI);
            add(Op.START_ELEMENT, prefix, localName, null, namespaceURI);
        }

        @Override
        public void writeEmptyElement(String localName) throws XMLStreamException {
            delegate.writeEmptyElement(localName);
            add(Op.START_ELEMENT, "", localName, "", "");
            add(Op.END_ELEMENT, null, null, null, null);
        }

        @Override
        public void writeEmptyElement(String namespaceURI, String localName) throws XMLStreamException {
            delegate.writeEmptyElement(namespaceURI, localName);
            add(Op.START_ELEMENT, "", localName, namespaceURI, namespaceURI);
            add(Op.END_ELEMENT, null, null, null, null);
        }

        @Override
        public void writeEmptyElement(String prefix, String localName, String namespaceURI)
                throws XMLStreamException {
            delegate.writeEmptyElement(prefix, localName, namespaceURI);
            add(Op.START_ELEMENT, prefix, localName, null, namespaceURI);
            add(Op.END_ELEMENT, null, null, null, null);
        }

        @Override
        public void writeEndElement() throws XMLStreamException {
            delegate.writeEndElement();
            add(Op.END_ELEMENT, null, null, null, null);
        }

        @Override
        public void writeEndDocument() throws XMLStreamException {
            delegate.writeEndDocument();
        }

        @Override
        public void close() throws XMLStreamException {
            delegate.close();
        }

        @Override
        public void flush() throws XMLStreamException {
            delegate.flush();
        }

        @Override
        public void writeAttribute(String localName, String value) throws XMLStreamException {
            delegate.writeAttribute(localName, value);
            add(Op.ATTRIBUTE, "", localName, "", value);
        }

        @Override
        public void writeAttribute(String namespaceURI, String localName, String value)
                throws XMLStreamException {
            delegate.writeAttribute(namespaceURI, localName, value);
            add(Op.ATTRIBUTE, "", localName, namespaceURI, value);
        }

        @Override
        public void writeAttribute(String prefix, String namespaceURI, String localName, String value)
                throws XMLStreamException {
            delegate.writeAttribute(prefix, namespaceURI, localName, value);
            add(Op.ATTRIBUTE, prefix, localName, namespaceURI, value);
        }

        @Override
        public void writeNamespace(String prefix, String namespaceURI) throws XMLStreamException {
            delegate.writeNamespace(prefix, namespaceURI);
            add(Op.NAMESPACE, prefix, null, null, namespaceURI);
        }

        @Override
        public void writeDefaultNamespace(String namespaceURI) throws XMLStreamException {
            delegate.writeDefaultNamespace(namespaceURI);
            add(Op.DEFAULT_NAMESPACE, "", null, null, namespaceURI);
        }

        @Override
        public void writeComment(String data) throws XMLStreamException {
            delegate.writeComment(data);
            add(Op.COMMENT, null, null, null, data);
        }

        @Override
        public void writeProcessingInstruction(String target) throws XMLStreamException {
            delegate.writeProcessingInstruction(target);
            add(Op.PROCESSING_INSTRUCTION, target, null, null, "");
        }

        @Override
        public void writeProcessingInstruction(String target, String data) throws XMLStreamException {
            delegate.writeProcessingInstruction(target, data);
            add(Op.PROCESSING_INSTRUCTION, target, null, null, data);
        }

        @Override
        public void writeCData(String data) throws XMLStreamException {
            delegate.writeCData(data);
            add(Op.CDATA, null, null, null, data);
        }

        @Override
        public void writeDTD(String dtd) throws XMLStreamException {
            throw new XMLStreamException("DTD is not allowed in SOAP payloads");
        }

        @Override
        public void writeEntityRef(String name) throws XMLStreamException {
            delegate.writeEntityRef(name);
            add(Op.CHARACTERS, null, null, null, "&" + name + ";");
        }

        @Override
        public void writeStartDocument() throws XMLStreamException {
            delegate.writeStartDocument();
        }

        @Override
        public void writeStartDocument(String version) throws XMLStreamException {
            delegate.writeStartDocument(version);
        }

        @Override
        public void writeStartDocument(String encoding, String version) throws XMLStreamException {
            delegate.writeStartDocument(encoding, version);
        }

        @Override
        public void writeCharacters(String text) throws XMLStreamException {
            delegate.writeCharacters(text);
            if (text != null && !text.isEmpty()) {
                add(Op.CHARACTERS, null, null, null, text);
            }
        }

        @Override
        public void writeCharacters(char[] text, int start, int len) throws XMLStreamException {
            delegate.writeCharacters(text, start, len);
            if (len > 0) {
                add(Op.CHARACTERS, null, null, null, new String(text, start, len));
            }
        }

        @Override
        public String getPrefix(String uri) throws XMLStreamException {
            return delegate.getPrefix(uri);
        }

        @Override
        public void setPrefix(String prefix, String uri) throws XMLStreamException {
            delegate.setPrefix(prefix, uri);
            if (prefix != null && uri != null) {
                add(Op.NAMESPACE, prefix, null, null, uri);
            }
        }

        @Override
        public void setDefaultNamespace(String uri) throws XMLStreamException {
            delegate.setDefaultNamespace(uri);
            add(Op.DEFAULT_NAMESPACE, "", null, null, uri);
        }

        @Override
        public void setNamespaceContext(NamespaceContext context) throws XMLStreamException {
            delegate.setNamespaceContext(context);
        }

        @Override
        public NamespaceContext getNamespaceContext() {
            return delegate.getNamespaceContext();
        }

        @Override
        public Object getProperty(String name) throws IllegalArgumentException {
            return delegate.getProperty(name);
        }
    }

    /**
     * 单个录制事件（元素、命名空间、属性、字符等）。
     */
    private static final class Op {
        private static final int START_ELEMENT = 1;
        private static final int END_ELEMENT = 2;
        private static final int NAMESPACE = 3;
        private static final int DEFAULT_NAMESPACE = 4;
        private static final int ATTRIBUTE = 5;
        private static final int CHARACTERS = 6;
        private static final int CDATA = 7;
        private static final int COMMENT = 8;
        private static final int PROCESSING_INSTRUCTION = 9;

        private final int kind;
        private final String prefix;
        private final String local;
        private final String namespace;
        private final String value;

        private Op(int kind, String prefix, String local, String namespace, String value) {
            this.kind = kind;
            this.prefix = prefix;
            this.local = local;
            this.namespace = namespace;
            this.value = value;
        }
    }

    /**
     * 将 reader 当前 START_ELEMENT 起的完整子树复制到 {@code writer}，reader 停在匹配的 END_ELEMENT。
     */
    public static void copySubtree(XMLStreamReader reader, XMLStreamWriter writer) throws XMLStreamException {
        copySubtree(reader, writer, null);
    }

    /**
     * 同 {@link #copySubtree(XMLStreamReader, XMLStreamWriter)}，并在复制的根元素上补声明
     * {@code inheritedNamespaces}（祖先作用域继承的绑定），使片段自包含、可独立解析。
     */
    public static void copySubtree(XMLStreamReader reader, XMLStreamWriter writer,
                                   Map<String, String> inheritedNamespaces) throws XMLStreamException {
        int depth = 0;
        do {
            int event = reader.getEventType();
            switch (event) {
                case XMLStreamConstants.START_ELEMENT:
                    depth++;
                    copyStartElement(reader, writer, depth == 1 ? inheritedNamespaces : null);
                    break;
                case XMLStreamConstants.END_ELEMENT:
                    writer.writeEndElement();
                    depth--;
                    break;
                case XMLStreamConstants.CHARACTERS:
                case XMLStreamConstants.SPACE:
                case XMLStreamConstants.ENTITY_REFERENCE:
                    writer.writeCharacters(reader.getText());
                    break;
                case XMLStreamConstants.CDATA:
                    writer.writeCData(reader.getText());
                    break;
                case XMLStreamConstants.COMMENT:
                    writer.writeComment(reader.getText());
                    break;
                case XMLStreamConstants.PROCESSING_INSTRUCTION:
                    writer.writeProcessingInstruction(reader.getPITarget(), reader.getPIData());
                    break;
                default:
                    break;
            }
            if (depth == 0) {
                return;
            }
        } while (reader.hasNext() && reader.next() != XMLStreamConstants.END_DOCUMENT);
        throw new XMLStreamException("Unexpected end of XML while copying element");
    }

    /**
     * 复制单个 StartElement 的 QName、显式 xmlns 声明与属性，并按需补写继承的命名空间绑定。
     */
    private static void copyStartElement(XMLStreamReader reader, XMLStreamWriter writer,
                                         Map<String, String> inheritedNamespaces) throws XMLStreamException {
        String prefix = reader.getPrefix() == null ? "" : reader.getPrefix();
        String ns = reader.getNamespaceURI() == null ? "" : reader.getNamespaceURI();
        String local = reader.getLocalName();
        boolean defaultDeclared = false;
        if (ns.isEmpty()) {
            writer.writeStartElement(local);
        } else if (prefix.isEmpty()) {
            writer.writeStartElement("", local, ns);
            writer.writeDefaultNamespace(ns);
            defaultDeclared = true;
        } else {
            writer.writeStartElement(prefix, local, ns);
        }
        java.util.Set<String> declared = new java.util.HashSet<String>();
        if (defaultDeclared) {
            declared.add("");
        }
        int nsCount = reader.getNamespaceCount();
        for (int i = 0; i < nsCount; i++) {
            String declaredPrefix = reader.getNamespacePrefix(i);
            declared.add(declaredPrefix == null ? "" : declaredPrefix);
        }
        int count = reader.getAttributeCount();
        for (int i = 0; i < count; i++) {
            String attrNs = reader.getAttributeNamespace(i);
            String attrPrefix = reader.getAttributePrefix(i);
            String attrLocal = reader.getAttributeLocalName(i);
            String attrValue = reader.getAttributeValue(i);
            if ("http://www.w3.org/2000/xmlns/".equals(attrNs) || "xmlns".equals(attrPrefix)
                    || "xmlns".equals(attrLocal)) {
                String declPrefix = "xmlns".equals(attrLocal) ? "" : attrLocal;
                declared.add(declPrefix);
                if (declPrefix.isEmpty()) {
                    if (!defaultDeclared) {
                        writer.writeDefaultNamespace(attrValue);
                    }
                } else {
                    writer.writeNamespace(declPrefix, attrValue);
                }
            } else if (attrNs == null || attrNs.isEmpty()) {
                writer.writeAttribute(attrLocal, attrValue);
            } else {
                writer.writeAttribute(attrPrefix == null ? "" : attrPrefix, attrNs, attrLocal, attrValue);
            }
        }
        if (inheritedNamespaces != null) {
            for (Map.Entry<String, String> entry : inheritedNamespaces.entrySet()) {
                String p = entry.getKey() == null ? "" : entry.getKey();
                String u = entry.getValue() == null ? "" : entry.getValue();
                if ("xml".equals(p) || "xmlns".equals(p) || u.isEmpty() || declared.contains(p)) {
                    continue;
                }
                if (p.isEmpty()) {
                    writer.writeDefaultNamespace(u);
                } else {
                    writer.writeNamespace(p, u);
                }
                declared.add(p);
            }
        }
    }

    /**
     * 将前缀到 URI 的映射适配为 StAX {@link NamespaceContext}，供 QName 词法解析使用；
     * 内置 {@code xml} 与 {@code xmlns} 保留前缀。
     */
    public static NamespaceContext namespaceContext(final Map<String, String> prefixes) {
        return new NamespaceContext() {
            @Override
            public String getNamespaceURI(String prefix) {
                String p = prefix == null ? "" : prefix;
                if ("xml".equals(p)) {
                    return "http://www.w3.org/XML/1998/namespace";
                }
                if ("xmlns".equals(p)) {
                    return "http://www.w3.org/2000/xmlns/";
                }
                String uri = prefixes.get(p);
                return uri == null ? "" : uri;
            }

            @Override
            public String getPrefix(String namespaceURI) {
                if (namespaceURI == null) {
                    return null;
                }
                for (Map.Entry<String, String> entry : prefixes.entrySet()) {
                    if (namespaceURI.equals(entry.getValue())) {
                        return entry.getKey();
                    }
                }
                return null;
            }

            @Override
            public Iterator<String> getPrefixes(String namespaceURI) {
                List<String> result = new ArrayList<String>();
                if (namespaceURI != null) {
                    for (Map.Entry<String, String> entry : prefixes.entrySet()) {
                        if (namespaceURI.equals(entry.getValue())) {
                            result.add(entry.getKey());
                        }
                    }
                }
                return result.iterator();
            }
        };
    }

    /**
     * 收集 reader 当前 START_ELEMENT 上的命名空间声明（含 {@code xmlns} 属性形式）为前缀到 URI 映射。
     */
    public static Map<String, String> collectNamespaces(XMLStreamReader reader) {
        Map<String, String> map = new HashMap<String, String>();
        for (int i = 0; i < reader.getNamespaceCount(); i++) {
            String prefix = reader.getNamespacePrefix(i);
            map.put(prefix == null ? "" : prefix,
                    reader.getNamespaceURI(i) == null ? "" : reader.getNamespaceURI(i));
        }
        int attrs = reader.getAttributeCount();
        for (int i = 0; i < attrs; i++) {
            String attrNs = reader.getAttributeNamespace(i);
            if ("http://www.w3.org/2000/xmlns/".equals(attrNs)) {
                String local = reader.getAttributeLocalName(i);
                String prefix = "xmlns".equals(local) ? "" : local;
                map.put(prefix, reader.getAttributeValue(i) == null ? "" : reader.getAttributeValue(i));
            }
        }
        return map;
    }

    /**
     * 读取 reader 当前 START_ELEMENT 的 QName（含命名空间与前缀）。
     */
    public static QName currentName(XMLStreamReader reader) {
        String ns = reader.getNamespaceURI();
        String prefix = reader.getPrefix();
        return new QName(ns == null ? "" : ns, reader.getLocalName(), prefix == null ? "" : prefix);
    }
}
