package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.HttpStatusException;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapFault;
import com.tingfeng.util.java.base.net.soap.SoapFaultException;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapPayloadWriter;
import com.tingfeng.util.java.base.net.soap.SoapVersion;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SOAP 1.1/1.2 信封、Header、Body 与 Fault 的 StAX 编解码（核心默认实现，内部实现细节）。
 *
 * <p>编码按 {@link SoapVersion} 选择信封命名空间并写出 XML 声明与 UTF-8 字节流；
 * SOAP 1.1/1.2 的 action/Content-Type 差异由 HTTP 层通过
 * {@link SoapVersion#contentTypeWithAction(String)} 处理（1.2 将 action 放入
 * {@code application/soap+xml} 的 action 参数，1.1 保持 {@code text/xml} 并使用 SOAPAction 头），
 * 信封内不额外写入 action 属性。Header 属性亦按版本区分：{@code mustUnderstand} 取
 * {@code 1}/{@code true}，角色属性取 {@code actor}/{@code role}。</p>
 *
 * <p>解码通过 {@link SoapXmlSupport} 创建的硬化 StAX reader 流式解析，依据实际 Envelope 命名空间
 * 识别 1.1/1.2（不依赖响应 Content-Type），将 Header 捕获为独立 XML 片段，并将
 * 1.1 {@code faultcode/faultstring/faultactor/detail} 与 1.2
 * {@code Code/Subcode/Reason/Node/Role/Detail} 归一化为 {@link SoapFault}；
 * 非 2xx 且非 Fault 时转换为 {@code HttpStatusException}。文本与属性转义由 StAX writer 保证，
 * 不拼接 XML 字符串。</p>
 *
 * <p>工厂按线程缓存（ThreadLocal），reader/writer 每次调用独立创建并关闭，无共享可变解析状态，
 * 工具类本身不可实例化且线程安全。</p>
 *
 * @author huitoukest
 */
public final class StaxSoapEnvelopeCodec {

    private static final String ENVELOPE_PREFIX = "soap";
    private static final String XOP_PREFIX = "xop";

    private StaxSoapEnvelopeCodec() {
    }

    /**
     * 消费 Body 内容的回调：调用时 {@code reader} 已定位在 Body 首个子元素 START_ELEMENT，
     * 或空 Body 的 Body END_ELEMENT；回调负责消费/跳过剩余 Body 节点。
     * reader 为本调用独占，不存在跨线程共享的解析器状态。
     *
     * @param <T> 消费结果类型
     */
    public interface EnvelopeConsumer<T> {

        /**
         * @param reader  当前调用独占的 StAX reader
         * @param version 按实际 Envelope 命名空间识别的 SOAP 版本
         * @param headers 已捕获的响应 Header 片段列表
         * @return 载荷映射结果
         * @throws Exception 映射或读取失败
         */
        T onBody(XMLStreamReader reader, SoapVersion version, List<SoapHeader> headers) throws Exception;
    }

    /**
     * 将调用编码为完整 SOAP 信封 UTF-8 字节数组（含 XML 声明），供非 MIME 直发与 MTOM 根部件复用；
     * 内部新建 writer 并在写完后 flush，无共享 writer。
     *
     * @throws SoapException StAX 写失败时抛出
     */
    public static byte[] encodeEnvelope(SoapCall call, SoapVersion version) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
        XMLStreamWriter writer = SoapXmlSupport.createWriter(out, "UTF-8");
        try {
            writeEnvelope(call, version, writer);
            writer.flush();
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to encode SOAP envelope", e);
        }
        return out.toByteArray();
    }

    /**
     * 写出完整 SOAP 信封（XML 声明、Envelope、可选 Header、Body）；
     * 命名空间、mustUnderstand 与 actor/role 均按 SOAP 1.1/1.2 版本选择，
     * writer 由调用方提供但不得在多线程间共享。
     *
     * @throws IllegalArgumentException 必要参数为空
     * @throws XMLStreamException       写 XML 失败
     */
    public static void writeEnvelope(SoapCall call, SoapVersion version, XMLStreamWriter writer)
            throws XMLStreamException {
        if (call == null || version == null || writer == null) {
            throw new IllegalArgumentException("call, version and writer must not be null");
        }
        writer.writeStartDocument("UTF-8", "1.0");
        writer.writeStartElement(ENVELOPE_PREFIX, "Envelope", version.getNamespace());
        writeHeaders(call, version, writer);
        writer.writeStartElement(ENVELOPE_PREFIX, "Body", version.getNamespace());
        writeBody(call, writer);
        writer.writeEndElement();
        writer.writeEndElement();
        writer.writeEndDocument();
    }

    /**
     * 写出 SOAP Body 的子元素内容（不含 Body 标签），同时供 {@link RawXmlCodec} 复用。
     *
     * <p>{@code payloadWriter} 存在时优先独占写出；否则以 operation 为外层元素，按参数顺序写子元素。
     * 文本内容由 StAX writer 自动转义；{@link SoapAttachment} 参数写为 {@code xop:Include href="cid:..."}，
     * {@code byte[]} 写为 base64，QName 写为带命名空间声明的限定名，标量/枚举写为文本，
     * null 值跳过，不支持的类型抛 {@link SoapException}。</p>
     *
     * @throws XMLStreamException 写 XML 失败
     * @throws SoapException      附件缺 Content-ID 或参数类型不支持
     */
    public static void writeBody(SoapCall call, XMLStreamWriter writer) throws XMLStreamException {
        if (call == null || writer == null) {
            throw new IllegalArgumentException("call and writer must not be null");
        }
        SoapPayloadWriter payloadWriter = call.getPayloadWriter();
        if (payloadWriter != null) {
            payloadWriter.write(writer);
            return;
        }
        QName operation = call.getOperation();
        if (operation == null) {
            return;
        }
        SoapXmlSupport.startElement(writer, operation);
        for (SoapCall.Param param : call.getParams()) {
            if (param.isXml()) {
                SoapXmlSupport.startElement(writer, param.getName());
                param.getWriter().write(writer);
                writer.writeEndElement();
                continue;
            }
            Object value = param.getValue();
            if (value == null) {
                continue;
            }
            SoapXmlSupport.startElement(writer, param.getName());
            writeParamValue(writer, param.getName(), value);
            writer.writeEndElement();
        }
        writer.writeEndElement();
    }

    // Header 不存在时不写空 Header 元素；mustUnderstand/actor 与 role 随版本变化
    private static void writeHeaders(SoapCall call, SoapVersion version, XMLStreamWriter writer)
            throws XMLStreamException {
        List<SoapHeader> headers = call.getHeaders();
        if (headers.isEmpty()) {
            return;
        }
        writer.writeStartElement(ENVELOPE_PREFIX, "Header", version.getNamespace());
        for (SoapHeader header : headers) {
            SoapXmlSupport.startElement(writer, header.getName());
            if (header.isMustUnderstand()) {
                writer.writeAttribute(ENVELOPE_PREFIX, version.getNamespace(), "mustUnderstand",
                        version.isSoap11() ? "1" : "true");
            }
            if (header.getRole() != null && header.getRole().length() > 0) {
                String roleAttr = version.isSoap11() ? "actor" : "role";
                writer.writeAttribute(ENVELOPE_PREFIX, version.getNamespace(), roleAttr, header.getRole());
            }
            if (header.getWriter() != null) {
                header.getWriter().write(writer);
            }
            writer.writeEndElement();
        }
        writer.writeEndElement();
    }

    // 参数值序列化规则：xop:Include(cid) / base64 / QName / 标量文本；其余类型显式拒绝
    private static void writeParamValue(XMLStreamWriter writer, QName name, Object value)
            throws XMLStreamException {
        if (value instanceof SoapAttachment) {
            String contentId = SoapAttachment.normalizeContentId(((SoapAttachment) value).getContentId());
            if (contentId == null) {
                throw new SoapException("Attachment contentId must not be empty for xop:Include: " + name);
            }
            writer.writeStartElement(XOP_PREFIX, "Include", SoapXmlSupport.XOP_NAMESPACE);
            writer.writeAttribute("href", "cid:" + contentId);
            writer.writeEndElement();
            return;
        }
        if (value instanceof byte[]) {
            writer.writeCharacters(Base64.getEncoder().encodeToString((byte[]) value));
            return;
        }
        if (value instanceof QName) {
            SoapXmlSupport.writeQNameValue(writer, (QName) value);
            return;
        }
        if (value instanceof String || value instanceof Character || value instanceof Number
                || value instanceof Boolean || value instanceof Enum<?>) {
            writer.writeCharacters(value instanceof Enum<?> ? ((Enum<?>) value).name() : String.valueOf(value));
            return;
        }
        throw new SoapException("Unsupported SOAP parameter value type "
                + value.getClass().getName() + " for " + name
                + "; expected String/Number/Boolean/Enum/QName/byte[]/SoapAttachment/SoapPayloadWriter");
    }

    /**
     * 从响应流流式解析 SOAP 信封：校验 Envelope 命名空间并识别 SOAP 1.1/1.2、捕获响应 Header、
     * 归一化 Fault 或交给 consumer 消费 Body；reader 在 finally 中尽力关闭，不共享解析器状态。
     *
     * @throws SoapFaultException  响应为 SOAP Fault 时抛出，携带归一化 Fault 与 HTTP 元信息
     * @throws HttpStatusException 非 2xx 且非 Fault 时抛出
     * @throws SoapException       XML 非法或信封结构错误时抛出
     * @throws IOException         底层流读取失败
     */
    public static <T> T parseEnvelope(InputStream body, Charset charset, ResponseMeta meta,
                                      EnvelopeConsumer<T> consumer) throws IOException {
        XMLStreamReader reader = SoapXmlSupport.createReader(body, charset);
        try {
            return parse(reader, meta, consumer);
        } finally {
            try {
                reader.close();
            } catch (XMLStreamException ignored) {
                // best effort
            }
        }
    }

    /**
     * 从 MTOM 根部件（或已读取的信封）字节数组解析 SOAP 信封，语义同流式入口。
     *
     * @throws IOException 解析或读取失败
     */
    public static <T> T parseEnvelope(byte[] rootXml, Charset charset, ResponseMeta meta,
                                      EnvelopeConsumer<T> consumer) throws IOException {
        return parseEnvelope(new java.io.ByteArrayInputStream(rootXml), charset, meta, consumer);
    }

    // 以实际 Envelope 命名空间判定版本；NamespaceScope 仅在本调用栈内跟踪继承命名空间用于片段捕获
    private static <T> T parse(XMLStreamReader reader, ResponseMeta meta, EnvelopeConsumer<T> consumer)
            throws IOException {
        if (meta == null || consumer == null) {
            throw new IllegalArgumentException("meta and consumer must not be null");
        }
        SoapXmlSupport.NamespaceScope scope = new SoapXmlSupport.NamespaceScope();
        try {
            while (reader.hasNext() && reader.next() != XMLStreamConstants.START_ELEMENT) {
                // 跳过 XML 声明前的空白/注释/PI
            }
            if (reader.getEventType() != XMLStreamConstants.START_ELEMENT) {
                throw new SoapException("Empty SOAP response body");
            }
            String envelopeNs = nullToEmpty(reader.getNamespaceURI());
            SoapVersion version = SoapVersion.fromNamespace(envelopeNs);
            if (!"Envelope".equals(reader.getLocalName()) || version == null) {
                throw new SoapException("Invalid SOAP Envelope: {" + envelopeNs + "}" + reader.getLocalName());
            }
            scope.push(reader);
            List<SoapHeader> soapHeaders = new ArrayList<SoapHeader>();
            boolean bodySeen = false;
            T result = null;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    scope.push(reader);
                    String local = reader.getLocalName();
                    String ns = nullToEmpty(reader.getNamespaceURI());
                    if ("Header".equals(local) && envelopeNs.equals(ns)) {
                        parseHeaders(reader, scope, soapHeaders);
                    } else if ("Body".equals(local) && envelopeNs.equals(ns)) {
                        result = parseBody(reader, version, scope, soapHeaders, meta, consumer);
                        bodySeen = true;
                        break;
                    } else {
                        SoapXmlSupport.skipElement(reader);
                    }
                    scope.pop();
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    scope.pop();
                    if (isEndElement(reader, "Envelope", envelopeNs)) {
                        break;
                    }
                }
            }
            if (!bodySeen) {
                throw new SoapException("SOAP Envelope is missing a Body element");
            }
            return result;
        } catch (SoapFaultException e) {
            throw e;
        } catch (SoapException e) {
            if (!isSuccess(meta)) {
                throw statusException(meta);
            }
            throw e;
        } catch (XMLStreamException e) {
            if (!isSuccess(meta)) {
                throw statusException(meta);
            }
            throw SoapXmlSupport.parseException("parse SOAP response envelope", e);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            if (!isSuccess(meta)) {
                throw statusException(meta);
            }
            throw new SoapException("SOAP response mapping failed", e);
        }
    }

    private static void parseHeaders(XMLStreamReader reader, SoapXmlSupport.NamespaceScope scope,
                                     List<SoapHeader> headers) throws XMLStreamException {
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                QName name = new QName(nullToEmpty(reader.getNamespaceURI()), reader.getLocalName());
                String xml = SoapXmlSupport.captureElementXml(reader, scope.snapshot());
                headers.add(SoapHeader.response(name, xml));
                scope.pop();
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
    }

    private static <T> T parseBody(XMLStreamReader reader, SoapVersion version,
                                   SoapXmlSupport.NamespaceScope scope, List<SoapHeader> headers,
                                   ResponseMeta meta, EnvelopeConsumer<T> consumer) throws Exception {
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                String ns = nullToEmpty(reader.getNamespaceURI());
                if ("Fault".equals(reader.getLocalName()) && version.getNamespace().equals(ns)) {
                    try {
                        SoapFault fault = parseFault(reader, version, scope);
                        throw new SoapFaultException(fault, meta.getStatus(), meta.getHeaders());
                    } finally {
                        scope.pop();
                    }
                }
                if (!isSuccess(meta)) {
                    throw statusException(meta);
                }
                return consumer.onBody(reader, version, headers);
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                if (isEndElement(reader, "Body", version.getNamespace())) {
                    if (!isSuccess(meta)) {
                        throw statusException(meta);
                    }
                    return consumer.onBody(reader, version, headers);
                }
            }
        }
        throw new SoapException("Truncated SOAP Body");
    }

    // 1.1 faultcode/faultstring/faultactor/detail 与 1.2 Code/Subcode/Reason/Node/Role/Detail 统一映射；
    // 1.2 Reason 优先取 xml:lang 以 en 开头的 Text，detail 以片段 XML 保留
    private static SoapFault parseFault(XMLStreamReader reader, SoapVersion version,
                                        SoapXmlSupport.NamespaceScope scope) throws XMLStreamException {
        String code = null;
        String subcode = null;
        String reason = null;
        String node = null;
        String role = null;
        String detailXml = null;
        boolean reasonPreferredLang = false;

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                String ns = nullToEmpty(reader.getNamespaceURI());
                String local = reader.getLocalName();
                if (ns.length() > 0 && !version.getNamespace().equals(ns)) {
                    SoapXmlSupport.skipElement(reader);
                    scope.pop();
                    continue;
                }
                if (version.isSoap11()) {
                    if ("faultcode".equals(local)) {
                        code = SoapXmlSupport.readText(reader);
                    } else if ("faultstring".equals(local)) {
                        reason = SoapXmlSupport.readText(reader);
                    } else if ("faultactor".equals(local)) {
                        node = SoapXmlSupport.readText(reader);
                    } else if ("detail".equals(local) || "Detail".equals(local)) {
                        detailXml = SoapXmlSupport.captureChildrenXml(reader, scope.snapshot());
                    } else {
                        SoapXmlSupport.skipElement(reader);
                    }
                } else {
                    if ("Code".equals(local)) {
                        CodeParts parts = parseFaultCode(reader, scope);
                        code = parts.code;
                        subcode = parts.subcode;
                    } else if ("Reason".equals(local)) {
                        ReasonParts parts = parseFaultReason(reader, scope);
                        if (parts.text != null && (reason == null || (parts.preferredLang && !reasonPreferredLang))) {
                            reason = parts.text;
                            reasonPreferredLang = parts.preferredLang;
                        }
                    } else if ("Node".equals(local)) {
                        node = SoapXmlSupport.readText(reader);
                    } else if ("Role".equals(local)) {
                        role = SoapXmlSupport.readText(reader);
                    } else if ("Detail".equals(local) || "detail".equals(local)) {
                        detailXml = SoapXmlSupport.captureChildrenXml(reader, scope.snapshot());
                    } else {
                        SoapXmlSupport.skipElement(reader);
                    }
                }
                scope.pop();
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return new SoapFault(code, subcode, reason, node, role, detailXml);
    }

    private static CodeParts parseFaultCode(XMLStreamReader reader, SoapXmlSupport.NamespaceScope scope)
            throws XMLStreamException {
        CodeParts parts = new CodeParts();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                String local = reader.getLocalName();
                if ("Value".equals(local)) {
                    if (parts.code == null) {
                        parts.code = SoapXmlSupport.readText(reader);
                    } else {
                        SoapXmlSupport.skipElement(reader);
                    }
                } else if ("Subcode".equals(local)) {
                    if (parts.subcode == null) {
                        parts.subcode = parseSubcodeValue(reader, scope);
                    } else {
                        SoapXmlSupport.skipElement(reader);
                    }
                } else {
                    SoapXmlSupport.skipElement(reader);
                }
                scope.pop();
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return parts;
    }

    private static String parseSubcodeValue(XMLStreamReader reader, SoapXmlSupport.NamespaceScope scope)
            throws XMLStreamException {
        String value = null;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                if ("Value".equals(reader.getLocalName()) && value == null) {
                    value = SoapXmlSupport.readText(reader);
                } else {
                    SoapXmlSupport.skipElement(reader);
                }
                scope.pop();
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return value;
    }

    private static ReasonParts parseFaultReason(XMLStreamReader reader, SoapXmlSupport.NamespaceScope scope)
            throws XMLStreamException {
        ReasonParts parts = new ReasonParts();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                scope.push(reader);
                if ("Text".equals(reader.getLocalName())) {
                    String lang = reader.getAttributeValue(SoapXmlSupport.XML_NAMESPACE, "lang");
                    boolean preferred = lang != null && lang.toLowerCase(Locale.ROOT).startsWith("en");
                    String text = SoapXmlSupport.readText(reader);
                    if (parts.text == null || (preferred && !parts.preferredLang)) {
                        parts.text = text;
                        parts.preferredLang = preferred;
                    }
                } else {
                    SoapXmlSupport.skipElement(reader);
                }
                scope.pop();
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return parts;
    }

    private static boolean isSuccess(ResponseMeta meta) {
        int status = meta.getStatus();
        return status >= 200 && status < 300;
    }

    private static HttpStatusException statusException(ResponseMeta meta) {
        return new HttpStatusException(meta.getStatus(), meta.getHeaders(),
                meta.getMediaType(), meta.getFinalUrl());
    }

    private static boolean isEndElement(XMLStreamReader reader, String local, String ns) {
        return local.equals(reader.getLocalName()) && ns.equals(nullToEmpty(reader.getNamespaceURI()));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static final class CodeParts {
        private String code;
        private String subcode;
    }

    private static final class ReasonParts {
        private String text;
        private boolean preferredLang;
    }
}
