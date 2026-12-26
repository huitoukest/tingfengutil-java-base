package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapPayloadWriter;
import com.tingfeng.util.java.base.net.soap.SoapResponseMeta;
import com.tingfeng.util.java.base.net.soap.inter.SoapPayloadCodec;

import javax.activation.DataHandler;
import javax.activation.DataSource;
import javax.xml.bind.JAXBElement;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Marshaller;
import javax.xml.bind.Unmarshaller;
import javax.xml.bind.attachment.AttachmentMarshaller;
import javax.xml.bind.attachment.AttachmentUnmarshaller;
import javax.xml.namespace.NamespaceContext;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 可选的 JAXB 绑定适配器，直接将 StAX 流与 JAXB 2.x 桥接（无 DOM 中转）：
 * JDK 8 使用内置 JAXB，JDK 9+ 需 {@code javax.xml.bind:jaxb-api} 及运行时。
 *
 * <p>默认核心路径不加载本类，调用方须先通过 {@link JaxbSupport#requireAvailable()} 守卫。
 * {@link JAXBContext} 由 {@link JaxbContextCache} 按 ClassLoader + 类集缓存复用；
 * {@code Marshaller}/{@code Unmarshaller} 非线程安全，每次编解码现场创建。</p>
 *
 * <p>支持标量（含枚举、{@code byte[]} Base64、{@link QName}）、{@link SoapAttachment} 的
 * MTOM/XOP {@code cid:} 引用、{@link SoapPayloadWriter} 原始 XML 及复杂 JAXB 对象；
 * 命名空间前缀在编写时显式声明，不依赖 repairing XMLStreamWriter。</p>
 *
 * @author huitoukest
 */
public final class JaxbCodec implements SoapPayloadCodec {

    /** MTOM/XOP {@code xop:Include} 元素所在命名空间。 */
    public static final String XOP_NAMESPACE = "http://www.w3.org/2004/08/xop/include";

    private static final AtomicInteger PREFIX_SEQ = new AtomicInteger();

    /**
     * 构造编解码器；JAXB 不可用立即抛出带依赖提示的 {@link com.tingfeng.util.java.base.net.soap.SoapException}。
     */
    public JaxbCodec() {
        JaxbSupport.requireAvailable();
    }

    // ------------------------------------------------------------------
    // 标量辅助：直接写入 StAX 文本 / 从文本解析，无需 JAXB 上下文
    // ------------------------------------------------------------------

    /**
     * 判断类型是否作为标量（基本类型、枚举、String/Character/Boolean、Number、QName、{@code byte[]}）处理。
     */
    public static boolean isScalar(Class<?> type) {
        if (type == null) {
            return false;
        }
        if (type.isPrimitive() || type.isEnum()) {
            return true;
        }
        return type == String.class || type == Character.class || type == Boolean.class
                || Number.class.isAssignableFrom(type) || QName.class.isAssignableFrom(type)
                || type == byte[].class;
    }

    /**
     * 将标量值写为当前元素文本：{@code byte[]} 经 Base64 编码，枚举取 {@code name()}，
     * {@link QName} 按写入器命名空间上下文输出前缀限定词；{@code null} 不写内容。
     */
    public static void writeScalar(XMLStreamWriter writer, Object value) throws XMLStreamException {
        if (value == null) {
            return;
        }
        if (value instanceof byte[]) {
            writer.writeCharacters(Base64.getEncoder().encodeToString((byte[]) value));
            return;
        }
        if (value instanceof Enum<?>) {
            writer.writeCharacters(((Enum<?>) value).name());
            return;
        }
        if (value instanceof QName) {
            writeQNameValue(writer, (QName) value);
            return;
        }
        if (value instanceof String || value instanceof Character || value instanceof Boolean
                || value instanceof Number) {
            writer.writeCharacters(String.valueOf(value));
            return;
        }
        throw new SoapException("Unsupported scalar value type: " + value.getClass().getName());
    }

    /**
     * 写入 QName 的词法形式；缺少前缀绑定时生成 {@code qnN} 前缀并声明命名空间。
     */
    private static void writeQNameValue(XMLStreamWriter writer, QName qname) throws XMLStreamException {
        String ns = qname.getNamespaceURI() == null ? "" : qname.getNamespaceURI();
        if (ns.isEmpty()) {
            writer.writeCharacters(qname.getLocalPart());
            return;
        }
        NamespaceContext nc = writer.getNamespaceContext();
        String prefix = nc == null ? null : nc.getPrefix(ns);
        if (prefix == null) {
            prefix = nextPrefix("qn");
            writer.writeNamespace(prefix, ns);
        }
        if (prefix.isEmpty()) {
            writer.writeCharacters(qname.getLocalPart());
        } else {
            writer.writeCharacters(prefix + ":" + qname.getLocalPart());
        }
    }

    /**
     * 将元素文本解析为标量目标类型（无 QName 前缀上下文）。
     */
    public static <T> T parseScalar(String text, Class<T> type) {
        return parseScalar(text, type, null);
    }

    /**
     * 将文本解析为标量：布尔支持 {@code true/false/1/0}，{@code byte[]} 按 Base64 解码，
     * {@link QName} 按 {@code namespaceContext} 解析前缀；{@code null} 对基本类型返回默认值。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T parseScalar(String text, Class<T> type, NamespaceContext namespaceContext) {
        if (type == null) {
            throw new IllegalArgumentException("target type must not be null");
        }
        if (text == null) {
            if (!type.isPrimitive()) {
                return null;
            }
            return (T) defaultPrimitive(type);
        }
        if (type == String.class || type == CharSequence.class || type == Object.class) {
            return (T) text;
        }
        String trimmed = text.trim();
        if (type == Character.class || type == char.class) {
            if (trimmed.length() != 1) {
                throw new SoapException("Cannot parse '" + text + "' as Character");
            }
            return (T) Character.valueOf(trimmed.charAt(0));
        }
        if (type == Boolean.class || type == boolean.class) {
            if ("true".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
                return (T) Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
                return (T) Boolean.FALSE;
            }
            throw new SoapException("Cannot parse '" + text + "' as Boolean");
        }
        if (type == Byte.class || type == byte.class) {
            return (T) Byte.valueOf(trimmed);
        }
        if (type == Short.class || type == short.class) {
            return (T) Short.valueOf(trimmed);
        }
        if (type == Integer.class || type == int.class) {
            return (T) Integer.valueOf(trimmed);
        }
        if (type == Long.class || type == long.class) {
            return (T) Long.valueOf(trimmed);
        }
        if (type == Float.class || type == float.class) {
            return (T) Float.valueOf(trimmed);
        }
        if (type == Double.class || type == double.class) {
            return (T) Double.valueOf(trimmed);
        }
        if (type == BigInteger.class) {
            return (T) new BigInteger(trimmed);
        }
        if (type == BigDecimal.class) {
            return (T) new BigDecimal(trimmed);
        }
        if (type == byte[].class) {
            try {
                return (T) Base64.getMimeDecoder().decode(trimmed);
            } catch (IllegalArgumentException e) {
                throw new SoapException("Invalid base64 content", e);
            }
        }
        if (type == QName.class) {
            return (T) parseQName(trimmed, namespaceContext);
        }
        if (type.isEnum()) {
            return (T) Enum.valueOf((Class<Enum>) type, trimmed);
        }
        if (Number.class.isAssignableFrom(type)) {
            try {
                java.lang.reflect.Constructor<T> ctor = type.getConstructor(String.class);
                return ctor.newInstance(trimmed);
            } catch (Exception e) {
                throw new SoapException("Cannot parse '" + text + "' as " + type.getName(), e);
            }
        }
        throw new SoapException("Unsupported scalar target type: " + type.getName());
    }

    /**
     * 按命名空间上下文解析 QName 词法值；无前缀时使用默认命名空间，前缀未绑定则报错。
     */
    private static QName parseQName(String lexical, NamespaceContext nc) {
        int colon = lexical.indexOf(':');
        if (colon < 0) {
            String defaultNs = nc == null ? "" : nvl(nc.getNamespaceURI(""));
            return new QName(defaultNs, lexical);
        }
        String prefix = lexical.substring(0, colon);
        String local = lexical.substring(colon + 1);
        String uri = nc == null ? null : nc.getNamespaceURI(prefix);
        if (uri == null || uri.isEmpty()) {
            throw new SoapException("Unbound namespace prefix in QName: " + prefix);
        }
        return new QName(uri, local, prefix);
    }

    private static Object defaultPrimitive(Class<?> type) {
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        return null;
    }

    /**
     * 返回方法签名的默认值：{@code void}/{@code Void}/引用类型返回 {@code null}，基本类型返回零值。
     */
    public static Object defaultReturnValue(Class<?> returnType) {
        if (returnType == null || returnType == void.class || returnType == Void.class) {
            return null;
        }
        if (returnType.isPrimitive()) {
            return defaultPrimitive(returnType);
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 命名空间感知的 StAX 元素直写
    // ------------------------------------------------------------------

    private static String nextPrefix(String base) {
        return base + PREFIX_SEQ.incrementAndGet();
    }

    /**
     * 按 QName 开始元素，必要时生成 {@code jaxbN} 前缀并显式声明命名空间，
     * 使非 repairing XMLStreamWriter 也能输出合法 XML。
     */
    public static void writeStartElement(XMLStreamWriter writer, QName name) throws XMLStreamException {
        if (name == null) {
            throw new IllegalArgumentException("element name must not be null");
        }
        String ns = nvl(name.getNamespaceURI());
        String local = name.getLocalPart();
        if (ns.isEmpty()) {
            writer.writeStartElement(local);
            NamespaceContext nc = writer.getNamespaceContext();
            if (nc != null && !nvl(nc.getNamespaceURI("")).isEmpty()) {
                writer.writeDefaultNamespace("");
            }
            return;
        }
        NamespaceContext nc = writer.getNamespaceContext();
        String prefix = nc == null ? null : nc.getPrefix(ns);
        if (prefix != null) {
            if (prefix.isEmpty()) {
                writer.writeStartElement(local, ns);
            } else {
                writer.writeStartElement(prefix, local, ns);
            }
            return;
        }
        prefix = nextPrefix("jaxb");
        writer.writeStartElement(prefix, local, ns);
        writer.writeNamespace(prefix, ns);
    }

    /**
     * 写出完整子元素：标量文本、{@link SoapAttachment} 的 {@code xop:Include}、
     * {@link SoapPayloadWriter} 原始 XML，或复杂 JAXB 对象（每次调用新建 Marshaller 直写 writer）。
     * {@code collector} 非空时收集 JAXB 产生的 MTOM/SWA 附件。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void writeElement(QName name, Object value, XMLStreamWriter writer,
                                    AttachmentCollector collector) throws XMLStreamException {
        if (value == null) {
            writeStartElement(writer, name);
            writer.writeEndElement();
            return;
        }
        if (isScalar(value.getClass())) {
            writeStartElement(writer, name);
            writeScalar(writer, value);
            writer.writeEndElement();
            return;
        }
        if (value instanceof SoapPayloadWriter) {
            writeStartElement(writer, name);
            ((SoapPayloadWriter) value).write(writer);
            writer.writeEndElement();
            return;
        }
        if (value instanceof SoapAttachment) {
            writeAttachmentElement(name, (SoapAttachment) value, writer, collector);
            return;
        }
        JaxbSupport.requireAvailable();
        JAXBElement<Object> element = new JAXBElement<Object>(name, (Class<Object>) value.getClass(), value);
        try {
            JaxbContextCache cache = JaxbContextCache.shared();
            javax.xml.bind.JAXBContext context = cache.getContext(value.getClass());
            Marshaller marshaller = context.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_FRAGMENT, Boolean.TRUE);
            if (collector != null) {
                marshaller.setAttachmentMarshaller(collector);
            }
            marshaller.marshal(element, writer);
        } catch (JAXBException e) {
            throw new SoapException("Failed to marshal JAXB element " + name + " (" + value.getClass().getName()
                    + ")", e);
        }
    }

    /**
     * 为附件分配（或复用规范化后的）{@code cid}，登记到 collector，并写出
     * {@code xop:Include/@href="cid:..."} 引用。
     */
    private static void writeAttachmentElement(QName name, SoapAttachment attachment,
                                               XMLStreamWriter writer, AttachmentCollector collector)
            throws XMLStreamException {
        String cid = SoapAttachment.normalizeContentId(attachment.getContentId());
        if (cid == null) {
            cid = nextAttachmentId();
            attachment = attachment.withContentId(cid);
        }
        if (collector != null) {
            collector.add(attachment);
        }
        writeStartElement(writer, name);
        String xopPrefix = resolvePrefix(writer, XOP_NAMESPACE, "xop");
        writer.writeStartElement(xopPrefix, "Include", XOP_NAMESPACE);
        writer.writeAttribute("href", "cid:" + cid);
        writer.writeEndElement();
        writer.writeEndElement();
    }

    /**
     * 解析或声明 XOP 命名空间前缀；冲突时生成唯一前缀，默认命名空间绑定时返回空前缀。
     */
    private static String resolvePrefix(XMLStreamWriter writer, String namespace, String preferred)
            throws XMLStreamException {
        NamespaceContext nc = writer.getNamespaceContext();
        if (nc != null) {
            String existing = nc.getPrefix(namespace);
            if (existing != null && !existing.isEmpty()) {
                return existing;
            }
            if ("".equals(existing)) {
                return ""; // 默认命名空间已绑定到 XOP，输出无前缀 Include
            }
            String bound = nc.getNamespaceURI(preferred);
            if (bound == null || bound.isEmpty() || namespace.equals(bound)) {
                writer.writeNamespace(preferred, namespace);
                return preferred;
            }
        }
        String fresh = nextPrefix(preferred);
        writer.writeNamespace(fresh, namespace);
        return fresh;
    }

    /**
     * 仅写出复杂 JAXB 值的内部内容（子节点/属性/文本），不输出其根元素；
     * 先经 {@link JaxbFragment} 录制再回放，供调用方已打开根元素的 SOAP Header 块使用。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void writeComplexContent(Object value, XMLStreamWriter writer,
                                           AttachmentCollector collector) throws XMLStreamException {
        if (value == null) {
            return;
        }
        if (isScalar(value.getClass())) {
            writeScalar(writer, value);
            return;
        }
        if (value instanceof SoapPayloadWriter) {
            ((SoapPayloadWriter) value).write(writer);
            return;
        }
        JaxbSupport.requireAvailable();
        JaxbFragment fragment = new JaxbFragment();
        JAXBElement<Object> element = new JAXBElement<Object>(new QName("", "__jaxbContent"),
                (Class<Object>) value.getClass(), value);
        try {
            javax.xml.bind.JAXBContext context = JaxbContextCache.shared().getContext(value.getClass());
            Marshaller marshaller = context.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_FRAGMENT, Boolean.TRUE);
            if (collector != null) {
                marshaller.setAttachmentMarshaller(collector);
            }
            marshaller.marshal(element, fragment.writer());
        } catch (JAXBException e) {
            throw new SoapException("Failed to marshal JAXB header content (" + value.getClass().getName() + ")", e);
        }
        fragment.replayInner(writer);
    }

    // ------------------------------------------------------------------
    // 元素读取：StAX 直接反序列化
    // ------------------------------------------------------------------

    /**
     * 从 reader 当前 START_ELEMENT 位置读取元素并在匹配的 END_ELEMENT 处停下。
     * 支持 {@link SoapAttachment}（{@code xop:Include} 或内联 Base64）、标量及 JAXB 复杂类型；
     * 附件表非空时为 Unmarshaller 装配 {@link JaxbAttachmentUnmarshaller}。
     */
    public static <T> T unmarshalElement(XMLStreamReader reader, Class<T> type,
                                         Map<String, SoapAttachment> attachments) {
        if (type == null) {
            throw new IllegalArgumentException("target type must not be null");
        }
        if (type == SoapAttachment.class) {
            return (T) readAttachmentElement(reader, attachments);
        }
        if (isScalar(type)) {
            NamespaceContext namespaceContext = reader.getNamespaceContext();
            String text = readElementText(reader);
            return parseScalar(text, type, namespaceContext);
        }
        JaxbSupport.requireAvailable();
        try {
            javax.xml.bind.JAXBContext context = JaxbContextCache.shared().getContext(type);
            Unmarshaller unmarshaller = context.createUnmarshaller();
            if (attachments != null && !attachments.isEmpty()) {
                unmarshaller.setAttachmentUnmarshaller(new JaxbAttachmentUnmarshaller(attachments));
            }
            JAXBElement<T> element = unmarshaller.unmarshal(reader, type);
            return element == null ? null : element.getValue();
        } catch (JAXBException e) {
            throw new SoapException("Failed to unmarshal JAXB element as " + type.getName(), e);
        }
    }

    /**
     * 读取当前元素内的全部文本/CDATA（按深度匹配结束标签），不消费匹配的 END_ELEMENT 之外的事件。
     */
    public static String readElementText(XMLStreamReader reader) {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        try {
            while (reader.hasNext() && reader.next() != XMLStreamConstants.END_DOCUMENT) {
                int event = reader.getEventType();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if (--depth == 0) {
                        return sb.toString();
                    }
                } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA
                        || event == XMLStreamConstants.SPACE || event == XMLStreamConstants.ENTITY_REFERENCE) {
                    sb.append(reader.getText());
                }
            }
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to read XML element text", e);
        }
        throw new SoapException("Unexpected end of XML while reading element text");
    }

    /**
     * 读取附件元素：优先按 {@code xop:Include/@href} 的 {@code cid} 查找附件表，
     * 否则回退为内联 Base64；引用缺失则抛 {@link SoapException}。
     */
    private static SoapAttachment readAttachmentElement(XMLStreamReader reader,
                                                        Map<String, SoapAttachment> attachments) {
        try {
            String href = null;
            StringBuilder inlineBase64 = new StringBuilder();
            int depth = 1;
            while (reader.hasNext() && reader.next() != XMLStreamConstants.END_DOCUMENT) {
                int event = reader.getEventType();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    if (XOP_NAMESPACE.equals(nvl(reader.getNamespaceURI())) && "Include".equals(reader.getLocalName())) {
                        href = reader.getAttributeValue(null, "href");
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if (--depth == 0) {
                        break;
                    }
                } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA
                        || event == XMLStreamConstants.SPACE) {
                    inlineBase64.append(reader.getText());
                }
            }
            if (href != null) {
                String cid = SoapAttachment.normalizeContentId(href);
                SoapAttachment found = cid == null || attachments == null ? null : attachments.get(cid);
                if (found == null) {
                    throw new SoapException("Referenced attachment not found: " + href);
                }
                return found;
            }
            // 回退：按内联 base64 解析
            return SoapAttachment.fromBytes(Base64.getMimeDecoder().decode(inlineBase64.toString().trim()));
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to read attachment element", e);
        }
    }

    /**
     * 按规范化后的 Content-ID 建立附件查找表，供 {@code cid:} 引用解析。
     */
    public static Map<String, SoapAttachment> attachmentMap(Collection<SoapAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, SoapAttachment> map = new LinkedHashMap<String, SoapAttachment>();
        for (SoapAttachment attachment : attachments) {
            String id = SoapAttachment.normalizeContentId(attachment.getContentId());
            if (id != null) {
                map.put(id, attachment);
            }
        }
        return map;
    }

    /**
     * 生成唯一的 {@code att-<uuid>@soap} Content-ID。
     */
    public static String nextAttachmentId() {
        return "att-" + UUID.randomUUID().toString() + "@soap";
    }

    // ------------------------------------------------------------------
    // SoapPayloadCodec SPI：请求体/响应体 StAX 直写直读
    // ------------------------------------------------------------------

    /**
     * 优先回放自定义 payloadWriter；否则写出操作包装元素及各参数子元素（IN/OUT 由调用方过滤）。
     */
    @Override
    public void writeBody(SoapCall call, XMLStreamWriter writer) throws Exception {
        if (call.getPayloadWriter() != null) {
            call.getPayloadWriter().write(writer);
            return;
        }
        if (call.getOperation() == null) {
            return;
        }
        writeStartElement(writer, call.getOperation());
        for (SoapCall.Param param : call.getParams()) {
            if (param.isXml()) {
                writeStartElement(writer, param.getName());
                param.getWriter().write(writer);
                writer.writeEndElement();
            } else {
                writeElement(param.getName(), param.getValue(), writer, null);
            }
        }
        writer.writeEndElement();
    }

    /**
     * 从响应 reader 读取目标类型；{@code void}/{@code Void} 返回 {@code null}，
     * 附件由 {@code meta.getAttachments()} 按 {@code cid} 提供给 Unmarshaller。
     */
    @Override
    public <T> T readBody(SoapResponseMeta meta, XMLStreamReader reader, Class<T> type) throws Exception {
        if (type == null || type == Void.class || type == void.class) {
            return null;
        }
        return unmarshalElement(reader, type,
                attachmentMap(meta == null ? null : meta.getAttachments()));
    }

    // ------------------------------------------------------------------
    // MTOM / XOP 附件集成
    // ------------------------------------------------------------------

    /**
     * 实现 JAXB {@link AttachmentMarshaller}：编组对象图时收集 MTOM/SWA 附件，
     * 并返回 {@code cid:<contentId>} 供 JAXB 写入 {@code xop:Include/@href}；
     * 调用方将 {@link #getAttachments()} 转交 {@code SoapCall.Builder#attachment(SoapAttachment)}。
     * {@link DataHandler} 分支读取其 {@link DataSource} 文件名并消费输入流。
     */
    public static final class AttachmentCollector extends AttachmentMarshaller {

        private final List<SoapAttachment> attachments = new ArrayList<SoapAttachment>();
        private final Map<String, SoapAttachment> byId = new LinkedHashMap<String, SoapAttachment>();

        /**
         * 声明 XOP 打包已启用，使 JAXB RI 对二进制属性调用附件回调。
         */
        @Override
        public boolean isXOPPackage() {
            return true;
        }

        /**
         * 从 {@link DataHandler} 读取附件内容（文件名取自底层 {@link DataSource}），生成 cid。
         */
        @Override
        public String addMtomAttachment(DataHandler data, String elementNamespace, String elementLocalName) {
            if (data == null) {
                return null;
            }
            String contentType = data.getContentType();
            if (contentType == null || contentType.isEmpty()) {
                contentType = SoapAttachment.DEFAULT_CONTENT_TYPE;
            }
            String name = null;
            try {
                DataSource ds = data.getDataSource();
                if (ds != null) {
                    name = ds.getName();
                }
            } catch (Exception ignored) {
                // 文件名可选，读取失败不影响附件内容
            }
            try {
                SoapAttachment attachment = SoapAttachment.fromStream(data.getInputStream(),
                        -1L, contentType).withFileName(name);
                return add(attachment);
            } catch (IOException e) {
                throw new SoapException("Failed to read DataHandler content for MTOM attachment", e);
            }
        }

        /**
         * 从字节切片复制出 MTOM 附件并按给定 MIME 类型登记，返回 cid 引用。
         */
        @Override
        public String addMtomAttachment(byte[] data, int offset, int length, String mimeType,
                                        String elementNamespace, String elementLocalName) {
            if (data == null || offset < 0 || length < 0 || offset + length > data.length) {
                throw new IllegalArgumentException("Invalid MTOM byte range");
            }
            byte[] copy = new byte[length];
            System.arraycopy(data, offset, copy, 0, length);
            String contentType = mimeType == null || mimeType.isEmpty()
                    ? SoapAttachment.DEFAULT_CONTENT_TYPE : mimeType;
            return add(SoapAttachment.fromBytes(copy, contentType));
        }

        /**
         * SwA 引用复用 MTOM 的 {@link DataHandler} 收集逻辑。
         */
        @Override
        public String addSwaRefAttachment(DataHandler data) {
            return addMtomAttachment(data, "", "");
        }

        /**
         * 为附件分配规范化 cid（缺失时生成）并登记，返回 {@code cid:...} 形式的 href。
         */
        public String add(SoapAttachment attachment) {
            if (attachment == null) {
                return null;
            }
            String cid = SoapAttachment.normalizeContentId(attachment.getContentId());
            if (cid == null) {
                cid = nextAttachmentId();
                attachment = attachment.withContentId(cid);
            }
            byId.put(cid, attachment);
            attachments.add(attachment);
            // JAXB RI 会将返回字符串直接写入 xop:Include/@href
            return "cid:" + cid;
        }

        /**
         * 按登记顺序返回不可变附件列表。
         */
        public List<SoapAttachment> getAttachments() {
            return Collections.unmodifiableList(attachments);
        }

        /**
         * 按 Content-ID（含或不含 {@code cid:} 前缀）查找已登记附件。
         */
        public SoapAttachment get(String contentId) {
            return byId.get(SoapAttachment.normalizeContentId(contentId));
        }
    }

    /**
     * 实现 JAXB {@link AttachmentUnmarshaller}：将 {@code xop:Include} 的 {@code cid:} 引用
     * 解析为 {@link SoapAttachment}，向 JAXB 暴露为 {@link DataHandler}（只读 {@link DataSource}）
     * 或 {@code byte[]}；无附件时关闭 XOP 模式。
     */
    public static final class JaxbAttachmentUnmarshaller extends AttachmentUnmarshaller {

        private final Map<String, SoapAttachment> byId;

        /**
         * 构造时复制规范化 cid 到附件的映射，隔离外部集合变更。
         */
        public JaxbAttachmentUnmarshaller(Map<String, SoapAttachment> attachments) {
            this.byId = attachments == null ? Collections.<String, SoapAttachment>emptyMap()
                    : new LinkedHashMap<String, SoapAttachment>(attachments);
        }

        /**
         * 有 MTOM 附件时启用 XOP 处理。
         */
        @Override
        public boolean isXOPPackage() {
            return !byId.isEmpty();
        }

        /**
         * 按 cid 返回 {@link DataHandler}；其 {@link DataSource} 只读，输出流会抛 {@link IOException}。
         */
        @Override
        public DataHandler getAttachmentAsDataHandler(String cid) {
            final SoapAttachment attachment = byId.get(SoapAttachment.normalizeContentId(cid));
            if (attachment == null) {
                return null;
            }
            DataSource ds = new DataSource() {
                @Override
                public InputStream getInputStream() throws IOException {
                    return attachment.openStream();
                }

                @Override
                public OutputStream getOutputStream() throws IOException {
                    throw new IOException("SOAP attachment is read-only");
                }

                @Override
                public String getContentType() {
                    return attachment.getContentType();
                }

                @Override
                public String getName() {
                    String name = attachment.getFileName();
                    return name == null ? "attachment" : name;
                }
            };
            return new DataHandler(ds);
        }

        /**
         * 按 cid 将附件完整读入字节数组；仅重复可读附件关闭流，避免消费一次性流。
         */
        @Override
        public byte[] getAttachmentAsByteArray(String cid) {
            SoapAttachment attachment = byId.get(SoapAttachment.normalizeContentId(cid));
            if (attachment == null) {
                return null;
            }
            try {
                InputStream in = attachment.openStream();
                try {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                    return out.toByteArray();
                } finally {
                    if (attachment.isRepeatable()) {
                        in.close();
                    }
                }
            } catch (IOException e) {
                throw new SoapException("Failed to read SOAP attachment " + cid, e);
            }
        }
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}
