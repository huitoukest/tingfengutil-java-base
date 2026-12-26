package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpException;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.inter.WsdlParser;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlFaultInfo;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlHeaderPart;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlOperation;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlPort;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlVersion;
import com.tingfeng.util.java.base.net.soap.wsdl.XsdElementInfo;
import com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.XmlNode;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.attr;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.attrSoap;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.readNodeTree;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.resolveQName;

/**
 * 基于 JDK StAX 的 WSDL 1.1 + WSDL 2.0 统一解析器。
 *
 * <p>两种版本统一映射到不可变 {@link WsdlDefinition}（{@link WsdlPort} / {@link WsdlOperation} /
 * {@link WsdlHeaderPart} / {@link WsdlFaultInfo}），并通过 {@link XsdMetadataParser} 提取
 * document/literal 包装元素的直接子元素 {@link XsdElementInfo}；单次 parse 使用独立
 * {@link Context}，无静态可变状态，因此可并发调用。</p>
 *
 * <p>位置与安全策略：支持 http/https/file/本地路径；相对 import/include 由 {@link Context#resolve}
 * 解析并去除 fragment；HTTP(S) 导入限制同源（scheme/host/port），本地文件禁止导入远程资源；
 * 使用 {@link XsdMetadataParser#secureFactory()} 禁用 DTD/XXE 与外部实体；
 * 通过 {@code activeDocs} 检测导入循环，以 {@link #MAX_DOCUMENTS} 与 {@link #MAX_TOTAL_BYTES}
 * 限制文档数与总字节数，并按绝对位置去重缓存文档字节。</p>
 *
 * <p>不支持构造明确报错：WSDL 1.1 {@code use="encoded"}（rpc/encoded）及非 HTTP SOAP transport，
 * WSDL 2.0 非 SOAP 绑定类型/协议、未知 SOAP 版本与非常规 MEP（仅 in-out、in-only、
 * robust-in-only）。无 SOAP 端口时亦报错。</p>
 *
 * @author huitoukest
 */
public final class StaxWsdlParser implements WsdlParser {

    /** WSDL 1.1 / SOAP 1.1 / SOAP 1.2 与 WSDL 2.0 相关命名空间常量。 */
    public static final String WSDL1_NS = "http://schemas.xmlsoap.org/wsdl/";
    public static final String WSDL2_NS = "http://www.w3.org/ns/wsdl";
    public static final String SOAP11_BINDING_NS = "http://schemas.xmlsoap.org/wsdl/soap/";
    public static final String SOAP12_BINDING_NS = "http://schemas.xmlsoap.org/wsdl/soap12/";
    public static final String WSDL2_SOAP_NS = "http://www.w3.org/ns/wsdl/soap";
    public static final String WSDL2_SOAP11_NOTE_NS = "http://www.w3.org/2005/05/wsdl/soap";
    public static final String SOAP_HTTP_PROTOCOL = "http://www.w3.org/2003/05/soap/bindings/HTTP/";
    public static final String SOAP11_HTTP_TRANSPORT = "http://schemas.xmlsoap.org/soap/http";

    /** 支持的 WSDL 2.0 MEP 与 style 常量。 */
    public static final String MEP_IN_ONLY = "http://www.w3.org/ns/wsdl/in-only";
    public static final String MEP_ROBUST_IN_ONLY = "http://www.w3.org/ns/wsdl/robust-in-only";
    public static final String MEP_IN_OUT = "http://www.w3.org/ns/wsdl/in-out";
    public static final String WSDL2_STYLE_RPC = "http://www.w3.org/ns/wsdl/style/rpc";

    /** 单次 parse 可读取的 WSDL/XSD 文档数上限与去重后字节总数上限。 */
    public static final int MAX_DOCUMENTS = 64;
    public static final long MAX_TOTAL_BYTES = 8L * 1024 * 1024;

    private final HttpClient defaultHttpClient;

    /**
     * 使用默认 HTTP 客户端构造解析器。
     */
    public StaxWsdlParser() {
        this(null);
    }

    /**
     * 使用指定 HTTP 客户端读取远程 WSDL/XSD；{@code null} 时使用 {@link HttpClient#defaultClient()}。
     */
    public StaxWsdlParser(HttpClient httpClient) {
        this.defaultHttpClient = httpClient;
    }

    /**
     * 从给定位置解析 WSDL（含递归 import/include）并构建不可变 {@link WsdlDefinition}；
     * {@code httpClient} 非空时覆盖构造器默认值。
     */
    @Override
    public WsdlDefinition parse(String location, HttpClient httpClient) {
        if (location == null || location.trim().length() == 0) {
            throw new SoapException("WSDL location must not be null or empty");
        }
        HttpClient client = httpClient == null ? defaultHttpClient : httpClient;
        Context context = new Context(client);
        String absolute = context.toAbsolute(location.trim());
        context.rootLocation = absolute;
        context.parseWsdl(absolute, null);
        return context.buildDefinition();
    }

    /**
     * 解析上下文（单次 parse 独立创建，无静态可变状态）：维护文档预算、循环检测集合、
     * 已解析 WSDL 1.1/2.0 组件表与共享的 {@link XsdMetadataParser}。
     */
    private static final class Context implements XsdMetadataParser.SourceResolver {

        private final HttpClient httpClient;
        private final Set<String> activeDocs = new LinkedHashSet<String>();
        private final Set<String> completedDocs = new HashSet<String>();
        private final Set<String> completedWsdls = new HashSet<String>();
        private final Map<String, byte[]> docBytes = new HashMap<String, byte[]>();
        private final Map<String, String> targetNamespaces = new HashMap<String, String>();
        private final XsdMetadataParser xsdParser = new XsdMetadataParser(this);

        private String rootLocation;
        private String rootOrigin;
        private WsdlVersion rootVersion;
        private int readCount;
        private long totalBytes;

        // WSDL 1.1 组件
        private final Map<QName, Map<String, Part11>> messages11 =
                new LinkedHashMap<QName, Map<String, Part11>>();
        private final Map<QName, PortType11> portTypes11 = new LinkedHashMap<QName, PortType11>();
        private final Map<QName, Binding11> bindings11 = new LinkedHashMap<QName, Binding11>();
        private final Map<QName, Service11> services11 = new LinkedHashMap<QName, Service11>();

        // WSDL 2.0 组件
        private final Map<QName, Interface20> interfaces20 = new LinkedHashMap<QName, Interface20>();
        private final Map<QName, Binding20> bindings20 = new LinkedHashMap<QName, Binding20>();
        private final Map<QName, Service20> services20 = new LinkedHashMap<QName, Service20>();

        private Context(HttpClient httpClient) {
            this.httpClient = httpClient;
        }

        // ==================== 位置解析与安全策略 ====================

        /**
         * 将根位置规范为绝对 URI：HTTP(S) 记录同源基准，file/本地路径统一为规范化 file URI。
         */
        private String toAbsolute(String location) {
            try {
                String lower = location.toLowerCase(Locale.ROOT);
                URI uri;
                if (lower.startsWith("http://") || lower.startsWith("https://")) {
                    uri = new URI(location).normalize();
                    if (uri.getHost() == null || uri.getHost().length() == 0) {
                        throw new SoapException("invalid HTTP WSDL location: " + location);
                    }
                    rootOrigin = origin(uri);
                    return stripFragment(uri).toString();
                }
                if (lower.startsWith("file:")) {
                    uri = new URI(location);
                    Path path = Paths.get(uri).toAbsolutePath().normalize();
                    return path.toUri().toString();
                }
                Path path = new File(location).getAbsoluteFile().toPath().normalize();
                return path.toUri().toString();
            } catch (URISyntaxException | IllegalArgumentException e) {
                throw new SoapException("invalid WSDL location: " + location, e);
            }
        }

        /**
         * 解析相对 import/include 位置并实施同源策略：HTTP(S) 仅允许同 origin 的 HTTP(S) 目标，
         * file 基准仅允许 file 目标，拒绝跨源与远程逃逸。
         */
        @Override
        public String resolve(String baseLocation, String relativeLocation) {
            if (relativeLocation == null || relativeLocation.trim().length() == 0) {
                throw new SoapException("empty WSDL/XSD import location from " + baseLocation);
            }
            try {
                URI base = new URI(baseLocation);
                URI relative = new URI(relativeLocation.trim());
                URI resolved = base.resolve(relative).normalize();
                String scheme = resolved.getScheme() == null ? "" : resolved.getScheme().toLowerCase(Locale.ROOT);
                String baseScheme = base.getScheme() == null ? "" : base.getScheme().toLowerCase(Locale.ROOT);
                if ("http".equals(baseScheme) || "https".equals(baseScheme)) {
                    if (!"http".equals(scheme) && !"https".equals(scheme)) {
                        throw new SoapException("WSDL/XSD import must stay on same HTTP origin: "
                                + relativeLocation + " (base " + baseLocation + ")");
                    }
                    if (!origin(base).equals(origin(resolved))) {
                        throw new SoapException("WSDL/XSD import outside same origin is not allowed: "
                                + resolved);
                    }
                    return stripFragment(resolved).toString();
                }
                if ("file".equals(baseScheme)) {
                    if (!"file".equals(scheme)) {
                        throw new SoapException("file-based WSDL/XSD cannot import remote resource: "
                                + resolved);
                    }
                    return Paths.get(resolved).toAbsolutePath().normalize().toUri().toString();
                }
                throw new SoapException("unsupported WSDL/XSD base scheme: " + baseScheme);
            } catch (URISyntaxException | IllegalArgumentException e) {
                throw new SoapException("invalid WSDL/XSD import location: " + relativeLocation, e);
            }
        }

        private static URI stripFragment(URI uri) {
            try {
                return new URI(uri.getScheme(), uri.getUserInfo(), uri.getHost(), uri.getPort(),
                        uri.getPath(), uri.getQuery(), null);
            } catch (URISyntaxException e) {
                return uri;
            }
        }

        /**
         * 归一化为 {@code scheme://host:port}（缺省端口按协议补齐），用于同源判定。
         */
        private static String origin(URI uri) {
            int port = uri.getPort();
            String defaultPort = "https".equalsIgnoreCase(uri.getScheme()) ? ":443" : ":80";
            return uri.getScheme().toLowerCase(Locale.ROOT) + "://"
                    + uri.getHost().toLowerCase(Locale.ROOT) + (port == -1 ? defaultPort : ":" + port);
        }

        // ==================== 文档读取与预算 ====================

        /**
         * 取文档字节并强制执行循环检测、{@link #MAX_DOCUMENTS} 与 {@link #MAX_TOTAL_BYTES} 预算；
         * 同一绝对位置只读取一次，结果缓存复用。
         */
        private byte[] fetchBytes(String absolute) {
            if (activeDocs.contains(absolute)) {
                throw new SoapException("cyclic WSDL/XSD import/include detected: " + absolute);
            }
            byte[] cached = docBytes.get(absolute);
            if (cached != null) {
                return cached;
            }
            if (readCount >= MAX_DOCUMENTS) {
                throw new SoapException("WSDL/XSD document limit exceeded (" + MAX_DOCUMENTS + "): "
                        + absolute);
            }
            byte[] data = readBytes(absolute);
            if (totalBytes + data.length > MAX_TOTAL_BYTES) {
                throw new SoapException("WSDL/XSD total size limit exceeded (" + MAX_TOTAL_BYTES + " bytes): "
                        + absolute);
            }
            docBytes.put(absolute, data);
            readCount++;
            totalBytes += data.length;
            return data;
        }

        /**
         * 实际读取 HTTP(S) 响应体或本地文件；HTTP 非 2xx 与读取失败均包装为 {@link SoapException}。
         */
        private byte[] readBytes(String absolute) {
            String lower = absolute.toLowerCase(Locale.ROOT);
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                HttpClient client = httpClient == null ? HttpClient.defaultClient() : httpClient;
                HttpResponse response = null;
                try {
                    response = client.get(absolute)
                            .header("Accept", "application/wsdl+xml, application/xml, text/xml, */*")
                            .execute();
                    if (!response.isSuccess()) {
                        throw new SoapException("failed to fetch WSDL/XSD " + absolute
                                + ": HTTP " + response.getStatus());
                    }
                    return response.getBodyAsBytes();
                } catch (HttpException e) {
                    throw new SoapException("failed to fetch WSDL/XSD " + absolute, e);
                } finally {
                    if (response != null) {
                        response.close();
                    }
                }
            }
            if (lower.startsWith("file:")) {
                try {
                    return Files.readAllBytes(Paths.get(new URI(absolute)));
                } catch (IOException | URISyntaxException e) {
                    throw new SoapException("failed to read WSDL/XSD file: " + absolute, e);
                }
            }
            throw new SoapException("unsupported WSDL/XSD location: " + absolute);
        }

        /**
         * {@link XsdMetadataParser.SourceResolver#load} 实现：加入活动集合检测环，
         * 用加固 StAX 解析 XSD 文档并记录完成状态。
         */
        @Override
        public byte[] load(String absoluteLocation) {
            if (activeDocs.contains(absoluteLocation)) {
                throw new SoapException("cyclic WSDL/XSD import/include detected: " + absoluteLocation);
            }
            byte[] bytes = fetchBytes(absoluteLocation);
            activeDocs.add(absoluteLocation);
            try {
                xsdParser.parseDocument(bytes, absoluteLocation);
                return bytes;
            } finally {
                activeDocs.remove(absoluteLocation);
                completedDocs.add(absoluteLocation);
            }
        }

        /**
         * 用禁用 DTD/外部实体的工厂读取文档根元素为 {@link XmlNode} 树。
         */
        private XmlNode readRoot(byte[] bytes, String location) {
            if (bytes == null || bytes.length == 0) {
                throw new SoapException("empty WSDL/XSD document: " + location);
            }
            XMLStreamReader reader = null;
            try {
                XMLInputFactory factory = XsdMetadataParser.secureFactory();
                reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
                while (reader.hasNext()) {
                    if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                        return readNodeTree(reader);
                    }
                }
                throw new SoapException("no root element in XML document: " + location);
            } catch (XMLStreamException e) {
                throw new SoapException("malformed XML document or disallowed DTD/external entity: "
                        + location, e);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (XMLStreamException ignored) {
                        // 尽力关闭，忽略关闭异常
                    }
                }
            }
        }

        // ==================== WSDL 文档调度 ====================

        /**
         * 调度 WSDL 1.1 {@code definitions} / WSDL 2.0 {@code description}：
         * 校验版本一致（不允许混用）、include 的 targetNamespace 及 WSDL 导入去重。
         */
        private void parseWsdl(String absolute, String expectedTns) {
            if (completedWsdls.contains(absolute)) {
                return;
            }
            byte[] bytes = fetchBytes(absolute);
            activeDocs.add(absolute);
            try {
                XmlNode root = readRoot(bytes, absolute);
                String ns = root.name.getNamespaceURI();
                String local = root.name.getLocalPart();
                WsdlVersion version = WsdlVersion.fromNamespace(ns);
                if (version == null) {
                    throw new SoapException("unsupported WSDL namespace " + ns
                            + " in " + absolute + "; expected " + WSDL1_NS + " or " + WSDL2_NS);
                }
                if (rootVersion == null) {
                    rootVersion = version;
                } else if (rootVersion != version) {
                    throw new SoapException("mixed WSDL versions are not allowed: " + absolute);
                }
                if (WSDL1_NS.equals(ns) && "definitions".equals(local)) {
                    String tns = attr(root, "targetNamespace");
                    if (tns == null) {
                        tns = "";
                    }
                    targetNamespaces.put(absolute, tns);
                    if (expectedTns != null && !expectedTns.equals(tns)) {
                        throw new SoapException("wsdl:include targetNamespace mismatch: expected "
                                + expectedTns + " but got " + tns + " in " + absolute);
                    }
                    parseWsdl1(root, absolute, tns);
                } else if (WSDL2_NS.equals(ns) && "description".equals(local)) {
                    String tns = attr(root, "targetNamespace");
                    if (tns == null) {
                        tns = "";
                    }
                    targetNamespaces.put(absolute, tns);
                    if (expectedTns != null && !expectedTns.equals(tns)) {
                        throw new SoapException("wsdl:include targetNamespace mismatch: expected "
                                + expectedTns + " but got " + tns + " in " + absolute);
                    }
                    parseWsdl2(root, absolute, tns);
                } else {
                    throw new SoapException("unsupported WSDL root element {" + ns + "}" + local
                            + " in " + absolute);
                }
                completedWsdls.add(absolute);
            } finally {
                activeDocs.remove(absolute);
                completedDocs.add(absolute);
            }
        }

        /**
         * 按根目录类型分派 import/include：XSD schema 交 XSD 解析器，否则按 WSDL 解析。
         */
        private void importLocation(String base, String location, String expectedTns) {
            String absolute = resolve(base, location);
            byte[] bytes = fetchBytes(absolute);
            XmlNode root = readRoot(bytes, absolute);
            if (XsdMetadataParser.XSD_NS.equals(root.name.getNamespaceURI())
                    && "schema".equals(root.name.getLocalPart())) {
                load(absolute);
            } else {
                parseWsdl(absolute, expectedTns);
            }
        }

        /**
         * 解析 {@code wsdl:types} 下的内联 xs:schema 与 schema 级 import/include。
         */
        private void parseInlineSchemas(XmlNode typesNode, String base) {
            int index = 0;
            for (XmlNode child : typesNode.children) {
                String ns = child.name.getNamespaceURI();
                String local = child.name.getLocalPart();
                if (XsdMetadataParser.XSD_NS.equals(ns)) {
                    if ("schema".equals(local)) {
                        xsdParser.parseSchema(child, base + "#inline-" + index++);
                    } else if ("import".equals(local) || "include".equals(local)) {
                        String schemaLocation = attr(child, "schemaLocation");
                        if (schemaLocation != null) {
                            load(resolve(base, schemaLocation));
                        }
                    }
                }
            }
        }

        // ==================== WSDL 1.1 ====================

        /**
         * 收集 WSDL 1.1 的 import、types、message/part、portType/operation（含 fault）、binding、service/port。
         */
        private void parseWsdl1(XmlNode root, String base, String tns) {
            for (XmlNode child : root.children) {
                if (!WSDL1_NS.equals(child.name.getNamespaceURI())) {
                    continue;
                }
                String local = child.name.getLocalPart();
                if ("import".equals(local)) {
                    String location = attr(child, "location");
                    if (location != null) {
                        importLocation(base, location, null);
                    }
                } else if ("types".equals(local)) {
                    parseInlineSchemas(child, base);
                } else if ("message".equals(local)) {
                    String name = attr(child, "name");
                    if (name == null) {
                        continue;
                    }
                    Map<String, Part11> parts = new LinkedHashMap<String, Part11>();
                    for (XmlNode partNode : children(child, WSDL1_NS, "part")) {
                        String partName = attr(partNode, "name");
                        if (partName == null) {
                            continue;
                        }
                        String element = attr(partNode, "element");
                        String type = attr(partNode, "type");
                        parts.put(partName, new Part11(
                                element == null ? null : resolveQName(partNode, element, tns),
                                type == null ? null : resolveQName(partNode, type, tns)));
                    }
                    messages11.put(new QName(tns, name), parts);
                } else if ("portType".equals(local)) {
                    String name = attr(child, "name");
                    if (name == null) {
                        continue;
                    }
                    PortType11 portType = new PortType11(new QName(tns, name));
                    for (XmlNode opNode : children(child, WSDL1_NS, "operation")) {
                        String opName = attr(opNode, "name");
                        if (opName == null) {
                            continue;
                        }
                        PortTypeOperation11 op = new PortTypeOperation11(opName);
                        XmlNode input = firstChild(opNode, WSDL1_NS, "input");
                        XmlNode output = firstChild(opNode, WSDL1_NS, "output");
                        if (input != null) {
                            String message = attr(input, "message");
                            if (message != null) {
                                op.inputMessage = resolveQName(input, message, tns);
                            }
                        }
                        if (output != null) {
                            String message = attr(output, "message");
                            if (message != null) {
                                op.outputMessage = resolveQName(output, message, tns);
                            }
                        }
                        for (XmlNode faultNode : children(opNode, WSDL1_NS, "fault")) {
                            String faultName = attr(faultNode, "name");
                            String message = attr(faultNode, "message");
                            if (faultName == null || message == null) {
                                continue;
                            }
                            op.faultElements.put(faultName,
                                    firstPartElement(messages11.get(resolveQName(faultNode, message, tns))));
                        }
                        portType.operations.put(opName, op);
                    }
                    portTypes11.put(portType.name, portType);
                } else if ("binding".equals(local)) {
                    parseBinding11(child, tns);
                } else if ("service".equals(local)) {
                    String name = attr(child, "name");
                    if (name == null) {
                        continue;
                    }
                    Service11 service = new Service11(new QName(tns, name));
                    for (XmlNode portNode : children(child, WSDL1_NS, "port")) {
                        String portName = attr(portNode, "name");
                        String binding = attr(portNode, "binding");
                        if (portName == null || binding == null) {
                            continue;
                        }
                        String address = null;
                        for (XmlNode addr : portNode.children) {
                            String ns = addr.name.getNamespaceURI();
                            if ((SOAP11_BINDING_NS.equals(ns) || SOAP12_BINDING_NS.equals(ns))
                                    && "address".equals(addr.name.getLocalPart())) {
                                address = attr(addr, "location");
                                break;
                            }
                        }
                        service.ports.add(new Port11(portName, resolveQName(portNode, binding, tns), address));
                    }
                    services11.put(service.name, service);
                }
            }
        }

        /**
         * 解析 WSDL 1.1 SOAP 1.1/1.2 binding：校验 transport、记录 style/soapAction、
         * input/output header 及 fault 的 use 属性。
         */
        private void parseBinding11(XmlNode bindingNode, String tns) {
            String name = attr(bindingNode, "name");
            String type = attr(bindingNode, "type");
            if (name == null || type == null) {
                return;
            }
            String soapNs = null;
            for (XmlNode child : bindingNode.children) {
                String ns = child.name.getNamespaceURI();
                if ((SOAP11_BINDING_NS.equals(ns) || SOAP12_BINDING_NS.equals(ns))
                        && "binding".equals(child.name.getLocalPart())) {
                    soapNs = ns;
                    String transport = attr(child, "transport");
                    if (transport != null && transport.length() > 0
                            && !SOAP11_HTTP_TRANSPORT.equals(transport)
                            && !SOAP_HTTP_PROTOCOL.equals(transport)
                            && !transport.endsWith("/http")) {
                        throw new SoapException("unsupported WSDL 1.1 SOAP transport: " + transport);
                    }
                    break;
                }
            }
            if (soapNs == null) {
                return;
            }
            SoapVersion soapVersion = SOAP11_BINDING_NS.equals(soapNs)
                    ? SoapVersion.SOAP_1_1 : SoapVersion.SOAP_1_2;
            XmlNode soapBinding = firstChild(bindingNode, soapNs, "binding");
            String defaultStyle = attr(soapBinding, "style");
            Binding11 binding = new Binding11(new QName(tns, name),
                    resolveQName(bindingNode, type, tns), soapVersion,
                    "rpc".equals(defaultStyle) ? WsdlOperation.Style.RPC : WsdlOperation.Style.DOCUMENT);

            for (XmlNode opNode : children(bindingNode, WSDL1_NS, "operation")) {
                String opName = attr(opNode, "name");
                if (opName == null) {
                    continue;
                }
                XmlNode soapOperation = firstChild(opNode, soapNs, "operation");
                String opStyle = soapOperation == null ? null : attr(soapOperation, "style");
                String soapAction = soapOperation == null ? null : attr(soapOperation, "soapAction");
                BindingOperation11 bop = new BindingOperation11(opName, soapAction,
                        "rpc".equals(opStyle) ? WsdlOperation.Style.RPC
                                : ("document".equals(opStyle) ? WsdlOperation.Style.DOCUMENT : null));
                XmlNode inputNode = firstChild(opNode, WSDL1_NS, "input");
                if (inputNode != null) {
                    parseSoapIo11(inputNode, soapNs, tns, bop.inputHeaders);
                }
                XmlNode outputNode = firstChild(opNode, WSDL1_NS, "output");
                if (outputNode != null) {
                    parseSoapIo11(outputNode, soapNs, tns, bop.outputHeaders);
                }
                for (XmlNode faultNode : children(opNode, WSDL1_NS, "fault")) {
                    String faultName = attr(faultNode, "name");
                    for (XmlNode soapFault : faultNode.children) {
                        if (soapNs.equals(soapFault.name.getNamespaceURI())
                                && "fault".equals(soapFault.name.getLocalPart())) {
                            checkLiteral(attr(soapFault, "use"), faultName);
                        }
                    }
                    if (faultName != null) {
                        bop.faultNames.add(faultName);
                    }
                }
                binding.operations.put(opName, bop);
            }
            bindings11.put(binding.name, binding);
        }

        /**
         * 解析 soap:body/soap:header 的 use 与 header 绑定（message/part/mustUnderstand）。
         */
        private void parseSoapIo11(XmlNode ioNode, String soapNs, String tns,
                                   List<HeaderBinding11> headers) {
            for (XmlNode child : ioNode.children) {
                String ns = child.name.getNamespaceURI();
                String local = child.name.getLocalPart();
                if (!soapNs.equals(ns)) {
                    continue;
                }
                if ("body".equals(local)) {
                    checkLiteral(attr(child, "use"), "soap:body");
                } else if ("header".equals(local)) {
                    String message = attr(child, "message");
                    String part = attr(child, "part");
                    if (message == null || part == null) {
                        throw new SoapException("soap:header requires message and part attributes");
                    }
                    checkLiteral(attr(child, "use"), "soap:header");
                    String mu = attr(child, "mustUnderstand");
                    headers.add(new HeaderBinding11(resolveQName(child, message, tns), part,
                            "1".equals(mu) || "true".equalsIgnoreCase(mu)));
                }
            }
        }

        /**
         * 拒绝 {@code use="encoded"}（rpc/encoded 不在支持范围内）。
         */
        private static void checkLiteral(String use, String context) {
            if ("encoded".equalsIgnoreCase(use)) {
                throw new SoapException("RPC/encoded is not supported: " + context);
            }
        }

        private static QName firstPartElement(Map<String, Part11> parts) {
            if (parts == null) {
                return null;
            }
            for (Part11 part : parts.values()) {
                if (part.element != null) {
                    return part.element;
                }
            }
            return null;
        }

        // ==================== WSDL 2.0 ====================

        /**
         * 收集 WSDL 2.0 的 include/import、types、interface（fault/operation）、binding、service/endpoint。
         */
        private void parseWsdl2(XmlNode root, String base, String tns) {
            for (XmlNode child : root.children) {
                if (!WSDL2_NS.equals(child.name.getNamespaceURI())) {
                    continue;
                }
                String local = child.name.getLocalPart();
                if ("include".equals(local)) {
                    String location = attr(child, "location");
                    if (location != null) {
                        importLocation(base, location, tns);
                    }
                } else if ("import".equals(local)) {
                    String location = attr(child, "location");
                    if (location != null) {
                        importLocation(base, location, null);
                    }
                } else if ("types".equals(local)) {
                    parseInlineSchemas(child, base);
                } else if ("interface".equals(local)) {
                    parseInterface20(child, tns);
                } else if ("binding".equals(local)) {
                    parseBinding20(child, tns);
                } else if ("service".equals(local)) {
                    String name = attr(child, "name");
                    String interfaceAttr = attr(child, "interface");
                    if (name == null) {
                        continue;
                    }
                    Service20 service = new Service20(new QName(tns, name),
                            interfaceAttr == null ? null : resolveQName(child, interfaceAttr, tns));
                    for (XmlNode endpoint : children(child, WSDL2_NS, "endpoint")) {
                        String endpointName = attr(endpoint, "name");
                        String binding = attr(endpoint, "binding");
                        String address = attr(endpoint, "address");
                        if (endpointName == null || binding == null) {
                            continue;
                        }
                        service.endpoints.add(new Endpoint20(endpointName,
                                resolveQName(endpoint, binding, tns), address));
                    }
                    services20.put(service.name, service);
                }
            }
        }

        /**
         * 解析 WSDL 2.0 interface：fault 定义、operation 的 MEP/style、input/output element 与 infault/outfault 引用。
         */
        private void parseInterface20(XmlNode node, String tns) {
            String name = attr(node, "name");
            if (name == null) {
                return;
            }
            Interface20 iface = new Interface20(new QName(tns, name));
            for (XmlNode faultNode : children(node, WSDL2_NS, "fault")) {
                String faultName = attr(faultNode, "name");
                String element = attr(faultNode, "element");
                if (faultName != null) {
                    iface.faults.put(faultName, new InterfaceFault20(faultName,
                            element == null ? null : resolveQName(faultNode, element, tns)));
                }
            }
            for (XmlNode opNode : children(node, WSDL2_NS, "operation")) {
                String opName = attr(opNode, "name");
                if (opName == null) {
                    continue;
                }
                String pattern = attr(opNode, "pattern");
                if (pattern == null) {
                    pattern = MEP_IN_OUT;
                }
                InterfaceOperation20 op = new InterfaceOperation20(opName, pattern, attr(opNode, "style"));
                XmlNode input = firstChild(opNode, WSDL2_NS, "input");
                if (input != null) {
                    String element = attr(input, "element");
                    if (element != null) {
                        op.inputElement = resolveQName(input, element, tns);
                    }
                }
                XmlNode output = firstChild(opNode, WSDL2_NS, "output");
                if (output != null) {
                    String element = attr(output, "element");
                    if (element != null) {
                        op.outputElement = resolveQName(output, element, tns);
                    }
                }
                for (XmlNode faultRef : children(opNode, WSDL2_NS, "infault")) {
                    addFaultRef(op, faultRef, tns);
                }
                for (XmlNode faultRef : children(opNode, WSDL2_NS, "outfault")) {
                    addFaultRef(op, faultRef, tns);
                }
                iface.operations.put(opName, op);
            }
            interfaces20.put(iface.name, iface);
        }

        private static void addFaultRef(InterfaceOperation20 op, XmlNode faultRef, String tns) {
            String ref = attr(faultRef, "ref");
            if (ref == null) {
                return;
            }
            QName qname = resolveQName(faultRef, ref, tns);
            op.faultRefs.put(qname.getLocalPart(), qname);
        }

        /**
         * 解析 WSDL 2.0 SOAP 绑定：仅接受 SOAP 1.1/1.2 及 HTTP 协议，
         * 拒绝非 SOAP 绑定与未知协议/版本，并收集 operation 的 action/mep/header/fault。
         */
        private void parseBinding20(XmlNode node, String tns) {
            String name = attr(node, "name");
            String type = attr(node, "type");
            String interfaceAttr = attr(node, "interface");
            if (name == null) {
                return;
            }
            SoapVersion soapVersion;
            if (WSDL2_SOAP_NS.equals(type)) {
                String version = attrSoap(node, "version");
                soapVersion = "1.1".equals(version) ? SoapVersion.SOAP_1_1 : SoapVersion.SOAP_1_2;
                if (version != null && !"1.1".equals(version) && !"1.2".equals(version)) {
                    throw new SoapException("unsupported WSDL 2.0 SOAP version: " + version);
                }
            } else if (WSDL2_SOAP11_NOTE_NS.equals(type)) {
                soapVersion = SoapVersion.SOAP_1_1;
            } else {
                throw new SoapException("unsupported WSDL 2.0 binding type (non-SOAP): " + type);
            }
            String protocol = attrSoap(node, "protocol");
            if (protocol != null && !SOAP_HTTP_PROTOCOL.equals(protocol)
                    && !SOAP11_HTTP_TRANSPORT.equals(protocol)) {
                throw new SoapException("unsupported WSDL 2.0 SOAP protocol: " + protocol);
            }
            Binding20 binding = new Binding20(new QName(tns, name),
                    interfaceAttr == null ? null : resolveQName(node, interfaceAttr, tns),
                    soapVersion, attrSoap(node, "mepDefault"), attrSoap(node, "action"));

            for (XmlNode opNode : children(node, WSDL2_NS, "operation")) {
                String ref = attr(opNode, "ref");
                String operationName = ref == null ? attr(opNode, "name")
                        : resolveQName(opNode, ref, tns).getLocalPart();
                if (operationName == null) {
                    continue;
                }
                BindingOperation20 bop = new BindingOperation20(operationName,
                        attrSoap(opNode, "action"), attrSoap(opNode, "mep"));
                XmlNode input = firstChild(opNode, WSDL2_NS, "input");
                if (input != null) {
                    collectHeaders20(input, bop.inputHeaders);
                }
                XmlNode output = firstChild(opNode, WSDL2_NS, "output");
                if (output != null) {
                    collectHeaders20(output, bop.outputHeaders);
                }
                for (XmlNode faultNode : children(opNode, WSDL2_NS, "fault")) {
                    String faultName = attr(faultNode, "name");
                    String code = attrSoap(faultNode, "code");
                    String subcodes = attrSoap(faultNode, "subcodes");
                    String element = attr(faultNode, "element");
                    if (faultName != null) {
                        bop.faults.put(faultName, new BindingFault20(code, subcodes,
                                element == null ? null : resolveQName(faultNode, element, tns)));
                    }
                }
                binding.operations.put(operationName, bop);
            }
            bindings20.put(binding.name, binding);
        }

        /**
         * 收集 WSDL 2.0 SOAP adjunct 的 header 元素与 mustUnderstand/required 语义（required 默认 true）。
         */
        private static void collectHeaders20(XmlNode ioNode, List<WsdlHeaderPart> headers) {
            for (XmlNode child : ioNode.children) {
                if (isSoapNs(child.name.getNamespaceURI()) && "header".equals(child.name.getLocalPart())) {
                    String element = attr(child, "element");
                    if (element == null) {
                        throw new SoapException("wsoap:header requires element attribute");
                    }
                    QName qname = resolveQName(child, element, "");
                    String mu = attr(child, "mustUnderstand");
                    String required = attr(child, "required");
                    boolean mustUnderstand = mu == null ? false
                            : ("true".equalsIgnoreCase(mu) || "1".equals(mu));
                    boolean isRequired = required == null ? true
                            : !("false".equalsIgnoreCase(required) || "0".equals(required));
                    headers.add(new WsdlHeaderPart(qname, mustUnderstand, isRequired));
                }
            }
        }

        private static boolean isSoapNs(String ns) {
            return ns != null && ns.endsWith("/soap");
        }

        // ==================== 统一模型构建 ====================

        /**
         * 根据根 WSDL 版本构建统一模型；未找到任何 SOAP 端口时报错。
         */
        private WsdlDefinition buildDefinition() {
            List<WsdlPort> ports = new ArrayList<WsdlPort>();
            if (rootVersion == WsdlVersion.WSDL_1_1) {
                buildPorts11(ports);
            } else if (rootVersion == WsdlVersion.WSDL_2_0) {
                buildPorts20(ports);
            }
            if (ports.isEmpty()) {
                throw new SoapException("no SOAP ports found in WSDL: " + rootLocation);
            }
            String targetNamespace = targetNamespaces.get(rootLocation);
            return new WsdlDefinition(rootVersion, targetNamespace == null ? "" : targetNamespace, ports);
        }

        /**
         * 将 WSDL 1.1 service/port + binding + portType + message 映射为 {@link WsdlPort}/{@link WsdlOperation}：
         * document 风格取首个 part 的 element 作为输入/输出包装元素，无 outputMessage 视为 oneWay，
         * 并关联 soapAction、header 与 fault 元素。
         */
        private void buildPorts11(List<WsdlPort> ports) {
            for (Service11 service : services11.values()) {
                for (Port11 port : service.ports) {
                    Binding11 binding = bindings11.get(port.binding);
                    if (binding == null || port.address == null) {
                        continue;
                    }
                    PortType11 portType = portTypes11.get(binding.portType);
                    if (portType == null) {
                        throw new SoapException("WSDL 1.1 portType not found: " + binding.portType);
                    }
                    Map<String, WsdlOperation> operations = new LinkedHashMap<String, WsdlOperation>();
                    for (BindingOperation11 bop : binding.operations.values()) {
                        PortTypeOperation11 pop = portType.operations.get(bop.name);
                        if (pop == null) {
                            continue;
                        }
                        WsdlOperation.Style style = bop.style == null ? binding.style : bop.style;
                        Map<String, Part11> inputParts = messages11.get(pop.inputMessage);
                        Map<String, Part11> outputParts = messages11.get(pop.outputMessage);
                        QName inputElement = style == WsdlOperation.Style.DOCUMENT
                                ? firstPartElement(inputParts) : null;
                        QName outputElement = style == WsdlOperation.Style.DOCUMENT
                                ? firstPartElement(outputParts) : null;
                        boolean oneWay = pop.outputMessage == null;
                        List<WsdlHeaderPart> inputHeaders = resolveHeaders11(bop.inputHeaders);
                        List<WsdlHeaderPart> outputHeaders = resolveHeaders11(bop.outputHeaders);
                        List<WsdlFaultInfo> faults = new ArrayList<WsdlFaultInfo>();
                        for (Map.Entry<String, QName> fault : pop.faultElements.entrySet()) {
                            faults.add(new WsdlFaultInfo(fault.getKey(), null, fault.getValue(), null, null));
                        }
                        operations.put(bop.name, new WsdlOperation(
                                new QName(portType.name.getNamespaceURI(), pop.name),
                                pop.name, bop.soapAction, binding.soapVersion, style,
                                WsdlOperation.Use.LITERAL, inputElement, outputElement, oneWay,
                                inputHeaders, outputHeaders, faults,
                                childrenOf(inputElement), childrenOf(outputElement)));
                    }
                    ports.add(new WsdlPort(new QName(service.name.getNamespaceURI(), port.name),
                            port.binding, service.name, port.address, binding.soapVersion,
                            binding.style, operations));
                }
            }
        }

        /**
         * 将 soap:header 的 message/part 解析为对应 part 的元素 QName；缺失 element 时报错。
         */
        private List<WsdlHeaderPart> resolveHeaders11(List<HeaderBinding11> bindings) {
            List<WsdlHeaderPart> result = new ArrayList<WsdlHeaderPart>();
            for (HeaderBinding11 binding : bindings) {
                Map<String, Part11> parts = messages11.get(binding.message);
                Part11 part = parts == null ? null : parts.get(binding.part);
                if (part == null || part.element == null) {
                    throw new SoapException("soap:header part has no element QName: message="
                            + binding.message + ", part=" + binding.part);
                }
                result.add(new WsdlHeaderPart(part.element, binding.part, binding.mustUnderstand, false));
            }
            return result;
        }

        /**
         * 将 WSDL 2.0 service/endpoint + binding + interface 映射为统一模型：
         * MEP 限定为 in-out/in-only/robust-in-only（其余报错），style 为 rpc 时清空包装元素，
         * 合并 interface fault 与 binding fault 的 element/code/subcodes。
         */
        private void buildPorts20(List<WsdlPort> ports) {
            for (Service20 service : services20.values()) {
                for (Endpoint20 endpoint : service.endpoints) {
                    Binding20 binding = bindings20.get(endpoint.binding);
                    if (binding == null) {
                        throw new SoapException("WSDL 2.0 binding not found: " + endpoint.binding);
                    }
                    QName interfaceName = binding.interfaceName == null
                            ? service.interfaceName : binding.interfaceName;
                    Interface20 iface = interfaces20.get(interfaceName);
                    if (iface == null) {
                        throw new SoapException("WSDL 2.0 interface not found: " + interfaceName);
                    }
                    Map<String, WsdlOperation> operations = new LinkedHashMap<String, WsdlOperation>();
                    WsdlOperation.Style portStyle = WsdlOperation.Style.DOCUMENT;
                    for (InterfaceOperation20 iop : iface.operations.values()) {
                        BindingOperation20 bop = binding.operations.get(iop.name);
                        String mep = bop != null && bop.mep != null ? bop.mep
                                : (binding.mepDefault != null ? binding.mepDefault : iop.pattern);
                        boolean oneWay;
                        if (MEP_IN_OUT.equals(mep)) {
                            oneWay = false;
                        } else if (MEP_IN_ONLY.equals(mep) || MEP_ROBUST_IN_ONLY.equals(mep)) {
                            oneWay = true;
                        } else {
                            throw new SoapException("unsupported WSDL 2.0 MEP: " + mep
                                    + " for operation " + iop.name);
                        }
                        String action = bop != null && bop.action != null ? bop.action : binding.defaultAction;
                        WsdlOperation.Style style = WSDL2_STYLE_RPC.equals(iop.style)
                                ? WsdlOperation.Style.RPC : WsdlOperation.Style.DOCUMENT;
                        portStyle = style;
                        QName inputElement = style == WsdlOperation.Style.DOCUMENT ? iop.inputElement : null;
                        QName outputElement = !oneWay && style == WsdlOperation.Style.DOCUMENT
                                ? iop.outputElement : null;
                        List<WsdlFaultInfo> faults = new ArrayList<WsdlFaultInfo>();
                        for (Map.Entry<String, QName> refEntry : iop.faultRefs.entrySet()) {
                            String local = refEntry.getKey();
                            QName ref = refEntry.getValue();
                            InterfaceFault20 ifault = iface.faults.get(ref.getLocalPart());
                            BindingFault20 bfault = bop == null ? null : bop.faults.get(local);
                            QName element = bfault != null && bfault.element != null
                                    ? bfault.element : (ifault == null ? null : ifault.element);
                            faults.add(new WsdlFaultInfo(local, ref, element,
                                    bfault == null ? null : bfault.code,
                                    bfault == null ? null : bfault.subcodes));
                        }
                        operations.put(iop.name, new WsdlOperation(
                                new QName(iface.name.getNamespaceURI(), iop.name),
                                iop.name, action, binding.soapVersion, style,
                                WsdlOperation.Use.LITERAL, inputElement, outputElement, oneWay,
                                bop == null ? Collections.<WsdlHeaderPart>emptyList() : bop.inputHeaders,
                                bop == null ? Collections.<WsdlHeaderPart>emptyList() : bop.outputHeaders,
                                faults, childrenOf(inputElement), childrenOf(outputElement)));
                    }
                    ports.add(new WsdlPort(new QName(service.name.getNamespaceURI(), endpoint.name),
                            endpoint.binding, service.name, endpoint.address, binding.soapVersion,
                            portStyle, operations));
                }
            }
        }

        /**
         * 从 XSD 元素元数据中取包装元素的直接子元素列表，用于 document/literal wrapped 参数映射。
         */
        private List<XsdElementInfo> childrenOf(QName element) {
            if (element == null) {
                return Collections.emptyList();
            }
            XsdElementInfo info = findElement(element);
            return info == null ? Collections.<XsdElementInfo>emptyList() : info.getChildren();
        }

        /**
         * 先按完整 QName 查找 XSD 顶层元素，未命中时按 localName 兜底匹配。
         */
        private XsdElementInfo findElement(QName qname) {
            if (qname == null) {
                return null;
            }
            Map<QName, XsdElementInfo> elements = xsdParser.getElements();
            XsdElementInfo exact = elements.get(qname);
            if (exact != null) {
                return exact;
            }
            for (Map.Entry<QName, XsdElementInfo> entry : elements.entrySet()) {
                if (entry.getKey().getLocalPart().equals(qname.getLocalPart())) {
                    return entry.getValue();
                }
            }
            return null;
        }

        // ==================== 树查询辅助 ====================

        private static List<XmlNode> children(XmlNode parent, String ns, String local) {
            List<XmlNode> result = new ArrayList<XmlNode>();
            for (XmlNode child : parent.children) {
                if (ns.equals(child.name.getNamespaceURI()) && local.equals(child.name.getLocalPart())) {
                    result.add(child);
                }
            }
            return result;
        }

        private static XmlNode firstChild(XmlNode parent, String ns, String local) {
            for (XmlNode child : parent.children) {
                if (ns.equals(child.name.getNamespaceURI()) && local.equals(child.name.getLocalPart())) {
                    return child;
                }
            }
            return null;
        }


    }

    // ==================== WSDL 1.1 临时组件 ====================

    private static final class Part11 {
        private final QName element;
        private final QName type;

        private Part11(QName element, QName type) {
            this.element = element;
            this.type = type;
        }
    }

    private static final class PortTypeOperation11 {
        private final String name;
        private QName inputMessage;
        private QName outputMessage;
        private final Map<String, QName> faultElements = new LinkedHashMap<String, QName>();

        private PortTypeOperation11(String name) {
            this.name = name;
        }
    }

    private static final class PortType11 {
        private final QName name;
        private final Map<String, PortTypeOperation11> operations =
                new LinkedHashMap<String, PortTypeOperation11>();

        private PortType11(QName name) {
            this.name = name;
        }
    }

    private static final class HeaderBinding11 {
        private final QName message;
        private final String part;
        private final boolean mustUnderstand;

        private HeaderBinding11(QName message, String part, boolean mustUnderstand) {
            this.message = message;
            this.part = part;
            this.mustUnderstand = mustUnderstand;
        }
    }

    private static final class BindingOperation11 {
        private final String name;
        private final String soapAction;
        private final WsdlOperation.Style style;
        private final List<HeaderBinding11> inputHeaders = new ArrayList<HeaderBinding11>();
        private final List<HeaderBinding11> outputHeaders = new ArrayList<HeaderBinding11>();
        private final Set<String> faultNames = new LinkedHashSet<String>();

        private BindingOperation11(String name, String soapAction, WsdlOperation.Style style) {
            this.name = name;
            this.soapAction = soapAction;
            this.style = style;
        }
    }

    private static final class Binding11 {
        private final QName name;
        private final QName portType;
        private final SoapVersion soapVersion;
        private final WsdlOperation.Style style;
        private final Map<String, BindingOperation11> operations =
                new LinkedHashMap<String, BindingOperation11>();

        private Binding11(QName name, QName portType, SoapVersion soapVersion, WsdlOperation.Style style) {
            this.name = name;
            this.portType = portType;
            this.soapVersion = soapVersion;
            this.style = style;
        }
    }

    private static final class Port11 {
        private final String name;
        private final QName binding;
        private final String address;

        private Port11(String name, QName binding, String address) {
            this.name = name;
            this.binding = binding;
            this.address = address;
        }
    }

    private static final class Service11 {
        private final QName name;
        private final List<Port11> ports = new ArrayList<Port11>();

        private Service11(QName name) {
            this.name = name;
        }
    }

    // ==================== WSDL 2.0 临时组件 ====================

    private static final class InterfaceFault20 {
        private final String name;
        private final QName element;

        private InterfaceFault20(String name, QName element) {
            this.name = name;
            this.element = element;
        }
    }

    private static final class InterfaceOperation20 {
        private final String name;
        private final String pattern;
        private final String style;
        private QName inputElement;
        private QName outputElement;
        private final Map<String, QName> faultRefs = new LinkedHashMap<String, QName>();

        private InterfaceOperation20(String name, String pattern, String style) {
            this.name = name;
            this.pattern = pattern;
            this.style = style;
        }
    }

    private static final class Interface20 {
        private final QName name;
        private final Map<String, InterfaceFault20> faults = new LinkedHashMap<String, InterfaceFault20>();
        private final Map<String, InterfaceOperation20> operations =
                new LinkedHashMap<String, InterfaceOperation20>();

        private Interface20(QName name) {
            this.name = name;
        }
    }

    private static final class BindingFault20 {
        private final String code;
        private final String subcodes;
        private final QName element;

        private BindingFault20(String code, String subcodes, QName element) {
            this.code = code;
            this.subcodes = subcodes;
            this.element = element;
        }
    }

    private static final class BindingOperation20 {
        private final String name;
        private final String action;
        private final String mep;
        private final List<WsdlHeaderPart> inputHeaders = new ArrayList<WsdlHeaderPart>();
        private final List<WsdlHeaderPart> outputHeaders = new ArrayList<WsdlHeaderPart>();
        private final Map<String, BindingFault20> faults = new LinkedHashMap<String, BindingFault20>();

        private BindingOperation20(String name, String action, String mep) {
            this.name = name;
            this.action = action;
            this.mep = mep;
        }
    }

    private static final class Binding20 {
        private final QName name;
        private final QName interfaceName;
        private final SoapVersion soapVersion;
        private final String mepDefault;
        private final String defaultAction;
        private final Map<String, BindingOperation20> operations =
                new LinkedHashMap<String, BindingOperation20>();

        private Binding20(QName name, QName interfaceName, SoapVersion soapVersion,
                          String mepDefault, String defaultAction) {
            this.name = name;
            this.interfaceName = interfaceName;
            this.soapVersion = soapVersion;
            this.mepDefault = mepDefault;
            this.defaultAction = defaultAction;
        }
    }

    private static final class Endpoint20 {
        private final String name;
        private final QName binding;
        private final String address;

        private Endpoint20(String name, QName binding, String address) {
            this.name = name;
            this.binding = binding;
            this.address = address;
        }
    }

    private static final class Service20 {
        private final QName name;
        private final QName interfaceName;
        private final List<Endpoint20> endpoints = new ArrayList<Endpoint20>();

        private Service20(QName name, QName interfaceName) {
            this.name = name;
            this.interfaceName = interfaceName;
        }
    }
}
