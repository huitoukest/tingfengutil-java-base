package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlHeaderPart;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlOperation;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlPort;
import com.tingfeng.util.java.base.net.soap.wsdl.XsdElementInfo;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WSDL 驱动的动态 SOAP 调用客户端（WSDL 1.1 / 2.0 共用统一模型）。
 *
 * <p>依据 {@link WsdlDefinition} 与 {@link SoapClient} 的默认 SOAP 版本选定一个
 * {@link WsdlPort}，再按 {@link WsdlOperation} 元数据生成 {@link SoapCall} 的 Body 根元素、
 * 参数子元素、SOAP Header 与 MTOM 附件引用，并委托 {@link SoapClient#call(SoapCall)} 执行。
 * {@link #buildCall(String, Map)} 仅构造调用对象、不发送 HTTP；{@link #invoke(String, Map)}
 * 在其基础上执行一次同步调用。</p>
 *
 * <p><b>端口与端点选择</b>
 * <p>构造时按 {@link WsdlDefinition#findPort(SoapVersion)} 取首个匹配客户端默认 SOAP 版本的端口；
 * 无匹配但定义中恰好只有一个端口时回退到该端口；否则抛出 {@link SoapException}。
 * 每次构造调用时，endpoint 优先取 {@link WsdlPort#getEndpointAddress()}（去首尾空白），
 * 为空则回退 {@link SoapClient#getEndpoint()}，两者皆空抛出 {@link SoapException}。
 * SOAP 版本、namespace、action、oneWay 均取自选中的 {@link WsdlOperation}（而非端口默认值）。</p>
 *
 * <p><b>参数映射（{@link #buildCall(String, Map)}）</b>
 * <ul>
 *   <li><b>操作查找</b>：仅按操作局部名从已选端口查找，不存在则抛出 {@link SoapException}；
 *       参数 Map 可为 null 或空。</li>
 *   <li><b>Header 提取</b>：按 {@link WsdlOperation#getInputHeaders()} 顺序匹配参数键，
 *       优先级为 Header part 局部名、元素 QName 字符串（{@code {namespace}localPart}）、
 *       元素局部名；命中后从 Body 参数中移除该键，生成以 {@link WsdlHeaderPart#getElement()}
 *       为名、携带 {@code mustUnderstand} 的 Header block（role 为 null）。
 *       {@link SoapAttachment} 生成 {@code xop:Include}，{@link SoapPayloadWriter} 原样写入，
 *       其余值按标量规则序列化。</li>
 *   <li><b>Body 根元素</b>：document 风格且存在 {@link WsdlOperation#getInputElement()} 时取其 QName；
 *       否则以操作 QName 的命名空间与 {@link WsdlOperation#getOperationName()} 合成 RPC 包装元素。</li>
 *   <li><b>子元素顺序与命名</b>：Body 参数按传入 Map 的迭代顺序输出（建议 {@code LinkedHashMap}
 *       以匹配 WSDL 声明顺序）。{@code key} 以 {@code {namespace}localPart} 形式给出时解析为 QName；
 *       否则 document 风格下优先使用 {@link WsdlOperation#getInputChildren()} 中同局部名的声明 QName，
 *       未声明时继承 Body 根元素命名空间（为空则继承操作命名空间）。RPC 风格不参考 XSD 子元素元数据。</li>
 *   <li><b>值序列化</b>：null 写空元素；{@link SoapPayloadWriter} 原样写 XML；{@link SoapAttachment}
 *       写 {@code xop:Include href="cid:..."}；{@code Map} 按迭代顺序递归写子元素，子元素 QName 与
 *       嵌套元数据由当前元素的 {@link XsdElementInfo#getChildren()} 按局部名解析；{@link QName}
 *       写入 {@code xmlns:q} 与 {@code q:localPart}（无命名空间时只写局部名）；
 *       {@code byte[]} 转 Base64，{@link Enum} 取 {@code name()}，
 *       String/Number/Boolean/Character 取 {@code String.valueOf}；其他类型抛出 {@link SoapException}。</li>
 *   <li><b>附件</b>：在构造 {@link SoapCall} 前按对象身份去重预注册嵌套的 {@link SoapAttachment}，
 *       复用其 Content-ID（未声明时自动生成 {@code att-} + UUID + {@code @soap}），保证 Content-ID 与
 *       {@code xop:Include} 引用一致；未注册的附件将抛出 {@code XMLStreamException}。</li>
 * </ul>
 *
 * <p><b>缓存、生命周期与线程安全</b>
 * <p>本类为不可变且线程安全：{@link SoapClient}、{@link WsdlDefinition} 与 {@link WsdlPort} 均不可变，
 * 可并发共享同一 {@code WsdlClient}；每次 {@code buildCall} 创建独立的参数副本、附件注册表与
 * {@link SoapCall}，不修改 WSDL 模型或参数 Map。WSDL 定义通常经
 * {@link SoapClient#wsdl(String)} 的 single-flight 缓存（默认 64 条、TTL 0 即不失效，
 * 可用 {@link SoapClient#clearWsdlCache()} 清空）；本实例构造时已固定所选端口，
 * 缓存刷新不会改变既有实例的端口选择。含一次性 {@code InputStream} 附件的 {@link SoapCall}
 * 只能执行一次。</p>
 *
 * <p><b>不支持的场景与错误</b>
 * <p>不支持 RPC/encoded、完整 XSD Schema 校验与 {@code xsi:nil} 生成；不处理输出 Header、
 * Fault 元数据或响应内容的 WSDL 驱动反序列化（响应与 SOAP Fault 由 {@link SoapClient} 按
 * {@link SoapResponse} / {@code SoapFaultException} 统一处理）。操作缺失、不支持的参数类型、
 * 端口/端点缺失均抛出 {@link SoapException}；构造时 client 或 definition 为 null 抛出
 * {@link IllegalArgumentException}。</p>
 *
 * @author huitoukest
 */
public final class WsdlClient {

    private static final String XOP_NS = "http://www.w3.org/2004/08/xop/include";

    private final SoapClient client;
    private final WsdlDefinition definition;
    private final WsdlPort port;

    /**
     * 构造客户端并立即按 {@code client.getSoapVersion()} 选定 SOAP 端口。
     *
     * @param client 可复用的 SOAP 客户端（不可为 null，提供默认 SOAP 版本与 endpoint）
     * @param definition WSDL 定义模型（不可为 null，不可变且可共享）
     * @throws IllegalArgumentException client 或 definition 为 null
     * @throws SoapException 无端口匹配客户端 SOAP 版本且定义中端口数不为 1
     */
    public WsdlClient(SoapClient client, WsdlDefinition definition) {
        if (client == null || definition == null) {
            throw new IllegalArgumentException("client and definition must not be null");
        }
        this.client = client;
        this.definition = definition;
        this.port = selectPort(definition, client.getSoapVersion());
    }

    /**
     * 返回绑定的不可变 WSDL 定义模型。
     *
     * @return 非 null 的 WSDL 定义
     */
    public WsdlDefinition getDefinition() {
        return definition;
    }

    /**
     * 当前选中的 SOAP 端口（构造时按客户端默认 SOAP 版本确定并固定）。
     *
     * @return 非 null 的端口元数据
     */
    public WsdlPort getPort() {
        return port;
    }

    /**
     * 按操作局部名与参数 Map 构造 {@link SoapCall}（不执行 HTTP 请求）。
     *
     * <p>参数键匹配 {@link WsdlOperation#getInputHeaders()} 的 part 局部名、元素 QName 字符串
     * 或元素局部名时移入 SOAP Header；其余参数按 Map 迭代顺序写入 Body，document 风格下按
     * {@link XsdElementInfo} 子元素元数据解析子元素 QName（详见类注释「参数映射」）。
     * Body 附件的 Content-ID 在返回前预注册，调用方可将返回的 {@code SoapCall} 交给
     * {@link SoapClient#call(SoapCall)} 或 {@link SoapClient#callAsync(SoapCall)} 执行。</p>
     *
     * @param operationName 已选端口中的操作局部名，不可为 null 或空
     * @param params 参数 Map（键为 Header part 名或 Body 子元素名；值支持标量、byte[]、Enum、
     *               QName、Map、{@link SoapAttachment}、{@link SoapPayloadWriter}），可为 null
     * @return 不可变的 {@link SoapCall}（含一次性流附件时仅可执行一次）
     * @throws SoapException 操作不存在、端点缺失、附件未注册或参数值类型不支持
     */
    public SoapCall buildCall(String operationName, Map<String, ?> params) {
        if (operationName == null || operationName.length() == 0) {
            throw new SoapException("operationName must not be null or empty");
        }
        WsdlOperation operation = port.getOperation(operationName);
        if (operation == null) {
            throw new SoapException("operation not found in WSDL port " + port.getName()
                    + ": " + operationName);
        }

        Map<String, Object> remaining = new LinkedHashMap<String, Object>();
        if (params != null) {
            for (Map.Entry<String, ?> entry : params.entrySet()) {
                remaining.put(entry.getKey(), entry.getValue());
            }
        }

        final Map<SoapAttachment, String> attachmentIds = new IdentityHashMap<SoapAttachment, String>();
        final List<SoapAttachment> attachments = new ArrayList<SoapAttachment>();
        SoapCall.Builder builder = SoapCall.builder()
                .endpoint(resolveEndpoint(port.getEndpointAddress(), client.getEndpoint()))
                .soapVersion(operation.getSoapVersion())
                .namespace(operation.getName().getNamespaceURI())
                .operation(operation.getName())
                .action(operation.getAction())
                .oneWay(operation.isOneWay());

        // 提取 Header 参数
        List<HeaderValue> headerValues = extractHeaders(operation, remaining);
        for (HeaderValue hv : headerValues) {
            Object value = hv.value;
            if (value instanceof SoapAttachment) {
                String cid = registerAttachment((SoapAttachment) value, attachmentIds, attachments);
                String finalCid = cid;
                builder.header(SoapHeader.of(hv.part.getElement(), new SoapPayloadWriter() {
                    @Override
                    public void write(XMLStreamWriter out) throws XMLStreamException {
                        writeInclude(out, finalCid);
                    }
                }, hv.part.isMustUnderstand(), null));
            } else if (value instanceof SoapPayloadWriter) {
                builder.header(SoapHeader.of(hv.part.getElement(),
                        (SoapPayloadWriter) value, hv.part.isMustUnderstand(), null));
            } else {
                final String text = scalarText(value);
                builder.header(SoapHeader.of(hv.part.getElement(), new SoapPayloadWriter() {
                    @Override
                    public void write(XMLStreamWriter out) throws XMLStreamException {
                        if (text.length() > 0) {
                            out.writeCharacters(text);
                        }
                    }
                }, hv.part.isMustUnderstand(), null));
            }
        }

        // 预注册 Body 附件，保证构造 SoapCall 时 Content-ID 已确定
        for (Object value : remaining.values()) {
            registerNestedAttachments(value, attachmentIds, attachments);
        }
        for (SoapAttachment attachment : attachments) {
            builder.attachment(attachment);
        }

        final QName bodyRoot = bodyRoot(operation);
        final List<XsdElementInfo> rootChildren = operation.getStyle() == WsdlOperation.Style.DOCUMENT
                ? operation.getInputChildren() : Collections.<XsdElementInfo>emptyList();
        final XsdElementInfo rootInfo = new XsdElementInfo(bodyRoot, null, false, rootChildren);
        final Map<QName, Object> bodyParams = new LinkedHashMap<QName, Object>();
        for (Map.Entry<String, Object> entry : remaining.entrySet()) {
            bodyParams.put(childName(operation, entry.getKey()), entry.getValue());
        }
        final Map<String, QName> declaredChildNames = declaredChildren(operation);

        builder.payload(new SoapPayloadWriter() {
            @Override
            public void write(XMLStreamWriter out) throws XMLStreamException {
                startElement(out, bodyRoot);
                for (Map.Entry<QName, Object> entry : bodyParams.entrySet()) {
                    QName childName = entry.getKey();
                    QName declared = declaredChildNames.get(childName.getLocalPart());
                    if (declared != null) {
                        childName = declared;
                    }
                    XsdElementInfo childInfo = rootInfo.findChild(childName.getLocalPart());
                    startElement(out, childName);
                    writeValue(out, entry.getValue(), attachmentIds,
                            childInfo == null ? Collections.<XsdElementInfo>emptyList()
                                    : childInfo.getChildren(), bodyRoot.getNamespaceURI());
                    out.writeEndElement();
                }
                out.writeEndElement();
            }
        });
        return builder.build();
    }

    /**
     * 等价于 {@code client.call(buildCall(operationName, params))}，同步执行并返回物化响应。
     *
     * @param operationName 已选端口中的操作局部名，不可为 null 或空
     * @param params 参数 Map，可为 null（详见 {@link #buildCall(String, Map)}）
     * @return {@link SoapResponse}；one-way 操作返回空响应
     * @throws SoapException 参数映射失败或 SOAP 调用失败（含 SOAP Fault）
     */
    public SoapResponse invoke(String operationName, Map<String, ?> params) {
        return client.call(buildCall(operationName, params));
    }

    // ==================== 内部辅助 ====================

    // 端口选择：优先按 SOAP 版本匹配，唯一端口时允许回退，否则报错。
    private static WsdlPort selectPort(WsdlDefinition definition, SoapVersion preferred) {
        WsdlPort matched = definition.findPort(preferred);
        if (matched != null) {
            return matched;
        }
        if (definition.getPorts().size() == 1) {
            return definition.getPorts().get(0);
        }
        throw new SoapException("no WSDL port matches SOAP version " + preferred
                + ", ports=" + definition.getPorts().size());
    }

    // 端点解析：WSDL 端口地址优先，其次 SoapClient 默认 endpoint。
    private static String resolveEndpoint(String portAddress, String clientEndpoint) {
        if (portAddress != null && portAddress.trim().length() > 0) {
            return portAddress.trim();
        }
        if (clientEndpoint != null && clientEndpoint.trim().length() > 0) {
            return clientEndpoint.trim();
        }
        throw new SoapException("WSDL port has no endpoint address");
    }

    private static List<HeaderValue> extractHeaders(WsdlOperation operation, Map<String, Object> params) {
        List<HeaderValue> result = new ArrayList<HeaderValue>();
        for (WsdlHeaderPart part : operation.getInputHeaders()) {
            String key = findHeaderKey(part, params);
            if (key != null) {
                result.add(new HeaderValue(part, params.remove(key)));
            }
        }
        return result;
    }

    // Header 键匹配顺序：part 局部名 > 元素 QName 字符串 > 元素局部名。
    private static String findHeaderKey(WsdlHeaderPart part, Map<String, Object> params) {
        if (params.containsKey(part.getLocalName())) {
            return part.getLocalName();
        }
        String qnameString = part.getElement().toString();
        if (params.containsKey(qnameString)) {
            return qnameString;
        }
        for (String key : params.keySet()) {
            if (key != null && key.equals(part.getElement().getLocalPart())) {
                return key;
            }
        }
        return null;
    }

    // Body 根元素：document 风格取输入元素 QName，否则按操作 QName 命名空间 + 操作名构造。
    private static QName bodyRoot(WsdlOperation operation) {
        if (operation.getStyle() == WsdlOperation.Style.DOCUMENT && operation.getInputElement() != null) {
            return operation.getInputElement();
        }
        String namespace = operation.getName().getNamespaceURI();
        if (namespace == null || namespace.length() == 0) {
            namespace = operation.getName().getNamespaceURI();
        }
        return new QName(namespace, operation.getOperationName());
    }

    private static Map<String, QName> declaredChildren(WsdlOperation operation) {
        Map<String, QName> result = new LinkedHashMap<String, QName>();
        if (operation.getStyle() != WsdlOperation.Style.DOCUMENT) {
            return result;
        }
        for (XsdElementInfo child : operation.getInputChildren()) {
            result.put(child.getName().getLocalPart(), child.getName());
        }
        return result;
    }

    // 参数键转子元素 QName：支持 "{namespace}localPart"，否则继承 Body 根元素/操作命名空间。
    private static QName childName(WsdlOperation operation, String key) {
        if (key != null && key.startsWith("{")) {
            int end = key.indexOf('}');
            if (end > 1) {
                return new QName(key.substring(1, end), key.substring(end + 1));
            }
        }
        QName root = bodyRoot(operation);
        String ns = root.getNamespaceURI() == null ? "" : root.getNamespaceURI();
        if (ns.length() == 0) {
            ns = operation.getName().getNamespaceURI();
        }
        return new QName(ns, key);
    }

    private static String registerAttachment(SoapAttachment original,
                                             Map<SoapAttachment, String> ids,
                                             List<SoapAttachment> attachments) {
        String existing = ids.get(original);
        if (existing != null) {
            return existing;
        }
        String cid = SoapAttachment.normalizeContentId(original.getContentId());
        if (cid == null) {
            cid = "att-" + UUID.randomUUID().toString() + "@soap";
        }
        SoapAttachment normalized = cid.equals(original.getContentId())
                ? original : original.withContentId(cid);
        ids.put(original, cid);
        attachments.add(normalized);
        return cid;
    }

    private static void startElement(XMLStreamWriter out, QName name) throws XMLStreamException {
        String ns = name.getNamespaceURI() == null ? "" : name.getNamespaceURI();
        if (ns.length() == 0) {
            out.writeStartElement(name.getLocalPart());
        } else {
            out.writeStartElement("", name.getLocalPart(), ns);
        }
    }

    // 递归预注册 Map 中嵌套的附件；按对象身份去重并规范化 Content-ID。
    private static void registerNestedAttachments(Object value, Map<SoapAttachment, String> ids,
                                                  List<SoapAttachment> attachments) {
        if (value instanceof SoapAttachment) {
            registerAttachment((SoapAttachment) value, ids, attachments);
        } else if (value instanceof Map<?, ?>) {
            for (Object child : ((Map<?, ?>) value).values()) {
                registerNestedAttachments(child, ids, attachments);
            }
        }
    }

    // 值序列化：writer / 附件引用 / Map 递归 / QName / 标量文本；null 输出空元素。
    private static void writeValue(XMLStreamWriter out, Object value,
                                   Map<SoapAttachment, String> attachmentIds,
                                   List<XsdElementInfo> schemaChildren,
                                   String defaultNamespace) throws XMLStreamException {
        if (value == null) {
            return;
        }
        if (value instanceof SoapPayloadWriter) {
            ((SoapPayloadWriter) value).write(out);
            return;
        }
        if (value instanceof SoapAttachment) {
            String cid = attachmentIds.get(value);
            if (cid == null) {
                throw new XMLStreamException("unregistered SoapAttachment in WSDL payload");
            }
            writeInclude(out, cid);
            return;
        }
        if (value instanceof Map<?, ?>) {
            writeMapChildren(out, (Map<?, ?>) value, attachmentIds, schemaChildren, defaultNamespace);
            return;
        }
        if (value instanceof QName) {
            QName qname = (QName) value;
            String ns = qname.getNamespaceURI() == null ? "" : qname.getNamespaceURI();
            if (ns.length() > 0) {
                out.writeNamespace("q", ns);
                out.writeCharacters("q:" + qname.getLocalPart());
            } else {
                out.writeCharacters(qname.getLocalPart());
            }
            return;
        }
        out.writeCharacters(scalarText(value));
    }

    private static void writeMapChildren(XMLStreamWriter out, Map<?, ?> values,
                                         Map<SoapAttachment, String> attachmentIds,
                                         List<XsdElementInfo> schemaChildren,
                                         String defaultNamespace) throws XMLStreamException {
        for (Map.Entry<?, ?> entry : values.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String key = String.valueOf(entry.getKey());
            XsdElementInfo declared = findChildInfo(schemaChildren, key);
            QName name = declared == null
                    ? new QName(defaultNamespace == null ? "" : defaultNamespace, key)
                    : declared.getName();
            startElement(out, name);
            writeValue(out, entry.getValue(), attachmentIds,
                    declared == null ? Collections.<XsdElementInfo>emptyList() : declared.getChildren(),
                    name.getNamespaceURI());
            out.writeEndElement();
        }
    }

    private static XsdElementInfo findChildInfo(List<XsdElementInfo> children, String localName) {
        if (children == null) {
            return null;
        }
        for (XsdElementInfo child : children) {
            if (localName.equals(child.getName().getLocalPart())) {
                return child;
            }
        }
        return null;
    }

    private static void writeInclude(XMLStreamWriter out, String cid) throws XMLStreamException {
        out.writeStartElement("xop", "Include", XOP_NS);
        out.writeNamespace("xop", XOP_NS);
        out.writeAttribute("href", "cid:" + cid);
        out.writeEndElement();
    }

    // 标量与 Header 文本转换：byte[] -> Base64，Enum -> name()，其余仅接受基础标量类型。
    private static String scalarText(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof byte[]) {
            return Base64.getEncoder().encodeToString((byte[]) value);
        }
        if (value instanceof Enum<?>) {
            return ((Enum<?>) value).name();
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof Character) {
            return String.valueOf(value);
        }
        throw new SoapException("unsupported WSDL parameter type: " + value.getClass().getName());
    }

    private static final class HeaderValue {
        private final WsdlHeaderPart part;
        private final Object value;

        private HeaderValue(WsdlHeaderPart part, Object value) {
            this.part = part;
            this.value = value;
        }
    }
}
