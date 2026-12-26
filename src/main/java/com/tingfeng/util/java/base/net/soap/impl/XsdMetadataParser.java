package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.wsdl.XsdElementInfo;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLResolver;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 轻量 XSD 元数据解析器：提取顶层 element 及其直接子元素结构，支撑 document/literal wrapped 参数映射。
 *
 * <p>不构建 {@code javax.xml.validation.Schema}，不做完整 XSD 校验；识别 element/complexType、
 * sequence/all/choice、complexContent/simpleContent 的 extension/restriction 与 import/include/redefine，
 * 其余构造安全忽略。{@code visitedSchemas} 与 {@code visited} 集合防止 schema 及类型递归环，
 * 外部文档加载委托 {@link SourceResolver}（由 {@link StaxWsdlParser} 提供同源/预算/循环策略）。
 * 所有 XML 解析均通过 {@link #secureFactory()} 禁用 DTD 与外部实体（XXE）。</p>
 *
 * @author huitoukest
 */
public final class XsdMetadataParser {

    public static final String XSD_NS = "http://www.w3.org/2001/XMLSchema";

    /**
     * 文档加载回调（由 {@link StaxWsdlParser} 提供同源校验、文档预算与循环检测）。
     */
    public interface SourceResolver {

        /**
         * 将相对位置按给定基准解析为绝对位置，并执行来源安全策略。
         */
        String resolve(String baseLocation, String relativeLocation);

        /**
         * 加载并解析给定绝对位置的 XSD 文档字节，返回其原始字节。
         */
        byte[] load(String absoluteLocation);
    }

    private static final Set<String> CONTAINER_NAMES = new LinkedHashSet<String>();

    static {
        CONTAINER_NAMES.add("sequence");
        CONTAINER_NAMES.add("all");
        CONTAINER_NAMES.add("choice");
    }

    private final SourceResolver resolver;
    private final Map<QName, ElementDecl> topElements = new LinkedHashMap<QName, ElementDecl>();
    private final Map<QName, List<RawChild>> complexTypes = new LinkedHashMap<QName, List<RawChild>>();
    private final Map<QName, String> complexTypeBases = new LinkedHashMap<QName, String>();
    private final Map<QName, QName> elementAliases = new LinkedHashMap<QName, QName>();
    private final Set<String> visitedSchemas = new HashSet<String>();

    /**
     * 使用给定文档加载回调构造解析器（实例非线程安全，供单次 WSDL 解析独占使用）。
     */
    public XsdMetadataParser(SourceResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * 创建禁用 DTD/外部实体的加固 StAX 工厂（包内共享）：
     * 关闭 SUPPORT_DTD 与外部实体、设置空 ACCESS_EXTERNAL_DTD/SCHEMA，并用 XMLResolver 拒绝外部查找；
     * JDK 8 若不支持 JAXP 1.5 属性则忽略该设置。
     */
    static XMLInputFactory secureFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
        factory.setProperty(XMLInputFactory.IS_COALESCING, Boolean.TRUE);
        try {
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (IllegalArgumentException ignored) {
            // JDK 8 StAX 实现可能不支持 JAXP 1.5 属性；SUPPORT_DTD 已关闭
        }
        factory.setXMLResolver(new XMLResolver() {
            @Override
            public Object resolveEntity(String publicID, String systemID, String baseURI, String namespace)
                    throws XMLStreamException {
                throw new XMLStreamException("external entity / DTD is not allowed: " + systemID);
            }
        });
        return factory;
    }

    /**
     * 返回当前已收集的顶层 element 元数据（按当前状态重建的不可变映射）。
     */
    public Map<QName, XsdElementInfo> getElements() {
        return Collections.unmodifiableMap(buildElements());
    }

    /**
     * 解析 reader 当前所在的 xs:schema 子树及其 import/include，返回顶层 element 元数据。
     */
    public Map<QName, XsdElementInfo> parseSchema(XMLStreamReader reader, String location) {
        try {
            return parseSchema(readNodeTree(reader), location);
        } catch (XMLStreamException e) {
            throw new SoapException("failed to parse XSD schema: " + location, e);
        }
    }

    /**
     * 解析已读取的 xs:schema 子树（供 WSDL types 内联 schema 复用）；重复 location 直接跳过。
     */
    Map<QName, XsdElementInfo> parseSchema(XmlNode root, String location) {
        if (location != null && !visitedSchemas.add(location)) {
            return Collections.emptyMap();
        }
        if (root != null) {
            collectSchema(root, location);
        }
        return buildElements();
    }

    /**
     * 用加固 StAX 解析独立 XSD 文档（外部 schema 或 import/include 目标）；
     * 仅处理根元素为 xs:schema 的文档，重复 location 直接跳过。
     */
    public Map<QName, XsdElementInfo> parseDocument(byte[] bytes, String location) {
        if (location != null && !visitedSchemas.add(location)) {
            return Collections.emptyMap();
        }
        if (bytes == null || bytes.length == 0) {
            return Collections.emptyMap();
        }
        XMLStreamReader reader = null;
        try {
            reader = secureFactory().createXMLStreamReader(new ByteArrayInputStream(bytes));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    if (XSD_NS.equals(reader.getNamespaceURI())
                            && "schema".equals(reader.getLocalName())) {
                        XmlNode root = readNodeTree(reader);
                        if (root != null) {
                            collectSchema(root, location);
                        }
                    }
                    break;
                }
            }
        } catch (XMLStreamException e) {
            throw new SoapException("failed to parse XSD schema: " + location, e);
        } finally {
            closeQuietly(reader);
        }
        return buildElements();
    }

    /**
     * 收集 targetNamespace/elementFormDefault、顶层 element 与命名 complexType，
     * 并通过 {@link SourceResolver} 递归解析 import/include/redefine 指定的 schemaLocation。
     */
    void collectSchema(XmlNode root, String location) {
        String targetNamespace = attr(root, "targetNamespace");
        if (targetNamespace == null) {
            targetNamespace = "";
        }
        boolean qualified = "qualified".equals(attr(root, "elementFormDefault"));
        List<XmlNode> imports = new ArrayList<XmlNode>();

        for (XmlNode child : root.children) {
            if (!XSD_NS.equals(child.name.getNamespaceURI())) {
                continue;
            }
            String local = child.name.getLocalPart();
            if ("import".equals(local) || "include".equals(local) || "redefine".equals(local)) {
                if (attr(child, "schemaLocation") != null) {
                    imports.add(child);
                }
            } else if ("element".equals(local)) {
                String name = attr(child, "name");
                if (name == null || name.length() == 0) {
                    continue;
                }
                QName qname = new QName(targetNamespace, name);
                String type = attr(child, "type");
                String ref = attr(child, "ref");
                boolean nillable = isTrue(attr(child, "nillable"));
                if (ref != null) {
                    elementAliases.put(qname, resolveQName(child, ref, targetNamespace));
                } else {
                    List<RawChild> inline = null;
                    if (type == null) {
                        XmlNode inlineType = findChild(child, "complexType");
                        if (inlineType != null) {
                            inline = collectTypeBody(inlineType, qualified, targetNamespace).children;
                        }
                    }
                    topElements.put(qname, new ElementDecl(qname,
                            type == null ? null : resolveQName(child, type, targetNamespace).toString(),
                            nillable, inline));
                }
            } else if ("complexType".equals(local)) {
                String name = attr(child, "name");
                if (name != null && name.length() == 0) {
                    continue;
                }
                if (name == null) {
                    continue;
                }
                QName qname = new QName(targetNamespace, name);
                TypeBody body = collectTypeBody(child, qualified, targetNamespace);
                complexTypes.put(qname, body.children);
                if (body.base != null) {
                    complexTypeBases.put(qname, body.base);
                }
            }
        }

        for (XmlNode imp : imports) {
            String schemaLocation = attr(imp, "schemaLocation");
            String resolved = resolver.resolve(location, schemaLocation);
            byte[] bytes = resolver.load(resolved);
            parseDocument(bytes, resolved);
        }
    }

    /**
     * 提取 complexType 的直接子元素声明及 complexContent/simpleContent 的 base 类型名。
     */
    private TypeBody collectTypeBody(XmlNode complexTypeNode, boolean qualified, String targetNamespace) {
        List<RawChild> children = new ArrayList<RawChild>();
        String base = null;
        for (XmlNode child : complexTypeNode.children) {
            if (!XSD_NS.equals(child.name.getNamespaceURI())) {
                continue;
            }
            String local = child.name.getLocalPart();
            if ("complexContent".equals(local) || "simpleContent".equals(local)) {
                for (XmlNode content : child.children) {
                    String contentLocal = content.name.getLocalPart();
                    if (XSD_NS.equals(content.name.getNamespaceURI())
                            && ("extension".equals(contentLocal) || "restriction".equals(contentLocal))) {
                        String baseAttr = attr(content, "base");
                        if (baseAttr != null) {
                            base = resolveQName(content, baseAttr, targetNamespace).toString();
                        }
                        collectContainerChildren(content, qualified, targetNamespace, children);
                    }
                }
            } else if (CONTAINER_NAMES.contains(local)) {
                collectContainerChildren(child, qualified, targetNamespace, children);
            }
        }
        return new TypeBody(children, base);
    }

    /**
     * 递归展开 sequence/all/choice 容器内的 element 声明。
     */
    private void collectContainerChildren(XmlNode container, boolean qualified, String targetNamespace,
                                          List<RawChild> target) {
        for (XmlNode child : container.children) {
            if (!XSD_NS.equals(child.name.getNamespaceURI())) {
                continue;
            }
            String local = child.name.getLocalPart();
            if ("element".equals(local)) {
                target.add(readChildDeclaration(child, qualified, targetNamespace));
            } else if (CONTAINER_NAMES.contains(local)) {
                collectContainerChildren(child, qualified, targetNamespace, target);
            }
        }
    }

    /**
     * 读取子元素声明：{@code ref} 直接解析 QName，否则按 {@code form}/{@code elementFormDefault}
     * 决定局部元素是否限定 targetNamespace，并保留内联 complexType 子结构。
     */
    private RawChild readChildDeclaration(XmlNode node, boolean qualified, String targetNamespace) {
        String name = attr(node, "name");
        String ref = attr(node, "ref");
        String type = attr(node, "type");
        boolean nillable = isTrue(attr(node, "nillable"));
        String form = attr(node, "form");
        List<RawChild> inline = null;
        if (name != null && type == null && ref == null) {
            XmlNode inlineType = findChild(node, "complexType");
            if (inlineType != null) {
                inline = collectTypeBody(inlineType, qualified, targetNamespace).children;
            }
        }
        QName childName;
        if (ref != null) {
            childName = resolveQName(node, ref, targetNamespace);
        } else if (name != null) {
            boolean useTargetNs = "qualified".equals(form) || (form == null && qualified);
            childName = new QName(useTargetNs ? targetNamespace : "", name);
        } else {
            childName = new QName(targetNamespace, "");
        }
        return new RawChild(childName,
                ref != null,
                type == null ? null : resolveQName(node, type, targetNamespace).toString(),
                nillable,
                inline);
    }

    /**
     * 将收集到的顶层声明与 element ref 别名组装为不可变 {@link XsdElementInfo} 映射。
     */
    private Map<QName, XsdElementInfo> buildElements() {
        Map<QName, XsdElementInfo> result = new LinkedHashMap<QName, XsdElementInfo>();
        for (Map.Entry<QName, ElementDecl> entry : topElements.entrySet()) {
            result.put(entry.getKey(), buildElement(entry.getValue(), new HashSet<QName>()));
        }
        for (Map.Entry<QName, QName> alias : elementAliases.entrySet()) {
            XsdElementInfo target = result.get(alias.getValue());
            if (target != null) {
                result.put(alias.getKey(), new XsdElementInfo(alias.getKey(), target.getTypeName(),
                        target.isNillable(), target.getChildren()));
            }
        }
        return result;
    }

    private XsdElementInfo buildElement(ElementDecl decl, Set<QName> visited) {
        List<RawChild> raw = decl.inlineChildren;
        if (raw == null && decl.typeName != null) {
            raw = complexTypes.get(parseTypeName(decl.typeName));
        }
        return new XsdElementInfo(decl.name, decl.typeName, decl.nillable, buildChildren(raw, visited));
    }

    /**
     * 展开直接子元素的类型/引用结构；{@code visited} 防止复杂类型递归自引用导致栈溢出。
     */
    private List<XsdElementInfo> buildChildren(List<RawChild> rawList, Set<QName> visited) {
        if (rawList == null || rawList.isEmpty()) {
            return Collections.emptyList();
        }
        List<XsdElementInfo> result = new ArrayList<XsdElementInfo>(rawList.size());
        for (RawChild raw : rawList) {
            if (raw.name.getLocalPart().length() == 0) {
                continue;
            }
            String typeName = raw.typeName;
            List<RawChild> nested = raw.inlineChildren;
            boolean nillable = raw.nillable;
            if (raw.isRef) {
                ElementDecl referenced = topElements.get(raw.name);
                if (referenced != null) {
                    if (typeName == null) {
                        typeName = referenced.typeName;
                    }
                    if (nested == null) {
                        nested = referenced.inlineChildren;
                    }
                    nillable = referenced.nillable;
                }
            }
            List<XsdElementInfo> children;
            if (nested != null) {
                children = buildChildren(nested, visited);
            } else if (typeName != null) {
                QName typeQName = parseTypeName(typeName);
                if (visited.add(typeQName)) {
                    children = buildChildren(collectTypeChildren(typeQName, visited), visited);
                    visited.remove(typeQName);
                } else {
                    children = Collections.emptyList();
                }
            } else {
                children = Collections.emptyList();
            }
            result.add(new XsdElementInfo(raw.name, typeName, nillable, children));
        }
        return result;
    }

    /**
     * 合并 complexContent 基类型与当前类型的直接子声明（基类在前），并防继承环。
     */
    private List<RawChild> collectTypeChildren(QName typeQName, Set<QName> visited) {
        List<RawChild> direct = complexTypes.get(typeQName);
        String base = complexTypeBases.get(typeQName);
        if (base == null) {
            return direct == null ? Collections.<RawChild>emptyList() : direct;
        }
        QName baseQName = parseTypeName(base);
        List<RawChild> result = new ArrayList<RawChild>();
        if (visited.add(baseQName)) {
            result.addAll(collectTypeChildren(baseQName, visited));
            visited.remove(baseQName);
        }
        if (direct != null) {
            result.addAll(direct);
        }
        return result;
    }

    private static XmlNode findChild(XmlNode parent, String localName) {
        for (XmlNode child : parent.children) {
            if (XSD_NS.equals(child.name.getNamespaceURI()) && localName.equals(child.name.getLocalPart())) {
                return child;
            }
        }
        return null;
    }

    /**
     * 将 StAX 事件流的当前元素子树读为 {@link XmlNode} 树，并在每个节点保留继承后的命名空间映射
     * 与以 QName 字符串为键的属性表。
     */
    static XmlNode readNodeTree(XMLStreamReader reader) throws XMLStreamException {
        XmlNode root = null;
        Deque<XmlNode> stack = new ArrayDeque<XmlNode>();
        int event = reader.getEventType();
        while (true) {
            if (event == XMLStreamConstants.START_ELEMENT) {
                Map<String, String> namespaces = new LinkedHashMap<String, String>();
                if (!stack.isEmpty()) {
                    namespaces.putAll(stack.peek().namespaces);
                }
                for (int i = 0; i < reader.getNamespaceCount(); i++) {
                    String prefix = reader.getNamespacePrefix(i);
                    namespaces.put(prefix == null ? "" : prefix, reader.getNamespaceURI(i));
                }
                Map<String, String> attributes = new LinkedHashMap<String, String>();
                for (int i = 0; i < reader.getAttributeCount(); i++) {
                    String ns = reader.getAttributeNamespace(i);
                    String key = new QName(ns == null ? "" : ns, reader.getAttributeLocalName(i)).toString();
                    attributes.put(key, reader.getAttributeValue(i));
                }
                XmlNode node = new XmlNode(new QName(reader.getNamespaceURI(), reader.getLocalName()),
                        attributes, namespaces, null);
                if (stack.isEmpty()) {
                    root = node;
                } else {
                    stack.peek().children.add(node);
                }
                stack.push(node);
            } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                if (!stack.isEmpty()) {
                    XmlNode current = stack.peek();
                    if (current.text == null) {
                        current.text = new StringBuilder();
                    }
                    current.text.append(reader.getText());
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                if (stack.isEmpty()) {
                    break;
                }
                stack.pop();
                if (stack.isEmpty()) {
                    return root;
                }
            }
            if (!reader.hasNext()) {
                break;
            }
            event = reader.next();
        }
        return root;
    }

    /**
     * 读取无命名空间属性（WSDL 1.1 属性均为无命名空间）。
     */
    static String attr(XmlNode node, String localName) {
        String value = node.attributes.get(localName);
        return value == null ? null : value.trim();
    }

    /**
     * 读取指定命名空间属性（WSDL 2.0 Adjuncts 属性）。
     */
    /**
     * 读取指定命名空间属性（如 WSDL 2.0 Adjuncts 属性）。
     */
    static String attrNs(XmlNode node, String namespace, String localName) {
        String value = node.attributes.get(new QName(namespace, localName).toString());
        return value == null ? null : value.trim();
    }

    /**
     * 读取任意命名空间中 localName 匹配且命名空间以 {@code /soap} 结尾的属性
     * （兼容 WSDL 2.0 SOAP 1.2 Adjuncts 与 SOAP 1.1 Binding Note）。
     */
    static String attrSoap(XmlNode node, String localName) {
        for (Map.Entry<String, String> entry : node.attributes.entrySet()) {
            String key = entry.getKey();
            QName qname = parseTypeName(key);
            if (localName.equals(qname.getLocalPart()) && qname.getNamespaceURI().endsWith("/soap")) {
                return entry.getValue() == null ? null : entry.getValue().trim();
            }
        }
        return null;
    }

    /**
     * 解析 QName 形式的属性值，按节点上的命名空间上下文解析前缀。
     */
    static QName resolveQName(XmlNode node, String value, String defaultNamespace) {
        if (value == null) {
            return new QName(defaultNamespace == null ? "" : defaultNamespace, "");
        }
        String trimmed = value.trim();
        int colon = trimmed.indexOf(':');
        if (colon < 0) {
            String ns = node.namespaces.get("");
            if (ns == null) {
                ns = defaultNamespace == null ? "" : defaultNamespace;
            }
            return new QName(ns, trimmed);
        }
        String prefix = trimmed.substring(0, colon);
        String ns = node.namespaces.get(prefix);
        if (ns == null && defaultNamespace != null) {
            ns = "";
        }
        return new QName(ns == null ? "" : ns, trimmed.substring(colon + 1));
    }

    /**
     * 返回节点文本（去首尾空白），无文本时返回空串。
     */
    static String text(XmlNode node) {
        return node.text == null ? "" : node.text.toString().trim();
    }

    /**
     * 将 {@code {ns}local} 或 {@code prefix:local} 形式的 QName 字符串解析为 {@link QName}；
     * 无命名空间上下文时丢弃前缀并置空命名空间。
     */
    private static QName parseTypeName(String typeName) {
        int start = typeName.indexOf('{');
        if (start >= 0) {
            int end = typeName.indexOf('}', start + 1);
            if (end > start) {
                return new QName(typeName.substring(start + 1, end), typeName.substring(end + 1));
            }
        }
        int colon = typeName.indexOf(':');
        if (colon >= 0) {
            return new QName("", typeName.substring(colon + 1));
        }
        return new QName("", typeName);
    }

    private static boolean isTrue(String value) {
        return "true".equals(value) || "1".equals(value);
    }

    private static void closeQuietly(XMLStreamReader reader) {
        if (reader != null) {
            try {
                reader.close();
            } catch (XMLStreamException ignored) {
                // 尽力关闭，忽略关闭异常
            }
        }
    }

    /**
     * 轻量 XML 元素节点（保留命名空间/属性上下文，供 WSDL 与 XSD 解析共享）。
     */
    static final class XmlNode {
        final QName name;
        final Map<String, String> attributes;
        final Map<String, String> namespaces;
        final List<XmlNode> children = new ArrayList<XmlNode>();
        StringBuilder text;

        private XmlNode(QName name, Map<String, String> attributes, Map<String, String> namespaces,
                        StringBuilder text) {
            this.name = name;
            this.attributes = attributes;
            this.namespaces = namespaces;
            this.text = text;
        }
    }

    private static final class TypeBody {
        private final List<RawChild> children;
        private final String base;

        private TypeBody(List<RawChild> children, String base) {
            this.children = children;
            this.base = base;
        }
    }

    private static final class ElementDecl {
        private final QName name;
        private final String typeName;
        private final boolean nillable;
        private final List<RawChild> inlineChildren;

        private ElementDecl(QName name, String typeName, boolean nillable, List<RawChild> inlineChildren) {
            this.name = name;
            this.typeName = typeName;
            this.nillable = nillable;
            this.inlineChildren = inlineChildren;
        }
    }

    private static final class RawChild {
        private final QName name;
        private final boolean isRef;
        private final String typeName;
        private final boolean nillable;
        private final List<RawChild> inlineChildren;

        private RawChild(QName name, boolean isRef, String typeName, boolean nillable,
                         List<RawChild> inlineChildren) {
            this.name = name;
            this.isRef = isRef;
            this.typeName = typeName;
            this.nillable = nillable;
            this.inlineChildren = inlineChildren;
        }
    }
}
