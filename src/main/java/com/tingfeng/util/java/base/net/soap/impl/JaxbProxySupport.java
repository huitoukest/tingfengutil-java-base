package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapFaultException;
import com.tingfeng.util.java.base.net.soap.SoapHeader;
import com.tingfeng.util.java.base.net.soap.SoapOut;
import com.tingfeng.util.java.base.net.soap.SoapPayloadWriter;
import com.tingfeng.util.java.base.net.soap.SoapResponse;
import com.tingfeng.util.java.base.net.soap.annotation.SoapParam;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 基于注解的 JAXB SOAP 服务接口动态代理实现。
 *
 * <p>注解元数据由 {@link SoapProxyMetadata} 按接口以 {@link ClassValue} 缓存；代理实例仅持有
 * {@link SoapClient}、不可变元数据与可选端点覆盖的不可变引用，单个代理可跨线程共享。</p>
 *
 * <p>本类只在 {@link JaxbSupport#requireAvailable()} 通过后由 {@link ProxyFactory} 反射加载，
 * 因此 JDK 9+ 默认核心路径不会链接本类中的 JAXB 类型。</p>
 *
 * <p>请求映射：端点优先级为显式覆盖 &gt; {@code @SoapService.endpoint} &gt; {@code SoapClient.endpoint}；
 * 以 {@code @SoapMethod.name}（默认方法名）+ 服务 targetNamespace 组成操作/包装元素 QName；
 * {@code @SoapParam(header=true)} 写 SOAP Header，其余写 Body 包装元素；
 * {@code Mode.OUT} 跳过请求序列化，{@code Mode.INOUT} 从 {@link SoapOut} 取值写入；
 * {@code oneWay} 或 void 返回类型不读取响应体。</p>
 *
 * <p>响应解析：定位 Body 首个元素的直接子节点，先按 QName 回填 OUT/INOUT 的 {@link SoapOut}
 * 持有者，再按 {@code @SoapResult}（或 {@code *Result}/{@code return}/{@code result}/首个未消费子元素）
 * 解析返回值，并按 {@code @SoapFault} 映射声明异常。{@link SoapResponse} 由代理在 {@code finally}
 * 中关闭，调用方无需也不应重复关闭。</p>
 *
 * @author huitoukest
 */
public final class JaxbProxySupport {

    private JaxbProxySupport() {
    }

    /**
     * 为给定接口创建动态代理；先执行 JAXB 可用性守卫。
     */
    public static <T> T create(SoapClient client, Class<T> serviceInterface, String endpointOverride) {
        JaxbSupport.requireAvailable();
        SoapProxyMetadata metadata = SoapProxyMetadata.of(serviceInterface);
        InvocationHandler handler = new ProxyInvocationHandler(client, metadata, endpointOverride);
        return serviceInterface.cast(Proxy.newProxyInstance(serviceInterface.getClassLoader(),
                new Class<?>[]{serviceInterface}, handler));
    }

    /**
     * 为注解方法调用构造不可变 {@link SoapCall}：解析端点，写包装元素、Header 与 Body 参数，
     * 并收集 JAXB/MTOM 附件；公开此方法便于不发起 HTTP 请求即可验证请求 XML。
     */
    public static SoapCall buildCall(SoapClient client, SoapProxyMetadata service,
                                     SoapProxyMetadata.MethodMetadata operation,
                                     Object[] args, String endpointOverride) {
        String endpoint = resolveEndpoint(endpointOverride, service.getEndpoint(),
                client == null ? null : client.getEndpoint());
        if (endpoint == null || endpoint.isEmpty()) {
            throw new SoapException("SOAP endpoint is not configured. Provide client.endpoint(), "
                    + "@SoapService.endpoint or an explicit proxy endpoint.");
        }
        JaxbCodec.AttachmentCollector collector = new JaxbCodec.AttachmentCollector();
        JaxbFragment body = new JaxbFragment();
        XMLStreamWriter bodyWriter = body.writer();
        List<HeaderFragment> headers = new ArrayList<HeaderFragment>();
        try {
            JaxbCodec.writeStartElement(bodyWriter, operation.getOperationQName());
            for (SoapProxyMetadata.ParamMetadata param : operation.getParams()) {
                Object arg = args == null ? null : args[param.getIndex()];
                if (param.getMode() == SoapParam.Mode.OUT) {
                    if (arg != null && !param.isOutHolder()) {
                        throw new SoapException("OUT parameter '" + param.getName()
                                + "' must be a SoapOut<T> holder");
                    }
                    continue;
                }
                Object value = arg;
                if (param.isOutHolder()) {
                    if (arg == null) {
                        throw new SoapException("INOUT parameter '" + param.getName()
                                + "' must not be null (use SoapOut<T>)");
                    }
                    value = ((SoapOut<?>) arg).get();
                }
                if (param.isHeader()) {
                    JaxbFragment header = new JaxbFragment();
                    JaxbCodec.writeElement(param.getElementQName(), value, header.writer(), collector);
                    headers.add(new HeaderFragment(param.getElementQName(), header));
                } else {
                    JaxbCodec.writeElement(param.getElementQName(), value, bodyWriter, collector);
                }
            }
            bodyWriter.writeEndElement();
            bodyWriter.flush();
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to serialize SOAP request body for "
                    + operation.getOperationQName(), e);
        }

        SoapCall.Builder builder = SoapCall.builder()
                .endpoint(endpoint)
                .namespace(service.getTargetNamespace())
                .operation(operation.getOperationQName())
                .action(operation.getAction())
                .oneWay(operation.isOneWay())
                .payload(new ReplayWriter(body, false));
        for (HeaderFragment header : headers) {
            builder.header(SoapHeader.of(header.name, new ReplayWriter(header.fragment, true)));
        }
        for (SoapAttachment attachment : collector.getAttachments()) {
            builder.attachment(attachment);
        }
        return builder.build();
    }

    /**
     * 按「显式覆盖 &gt; 接口注解 &gt; 客户端默认」的优先级确定端点，全部缺失返回空串（由 buildCall 报错）。
     */
    private static String resolveEndpoint(String override, String annotated, String clientEndpoint) {
        if (override != null && !override.trim().isEmpty()) {
            return override.trim();
        }
        if (annotated != null && !annotated.trim().isEmpty()) {
            return annotated.trim();
        }
        return clientEndpoint == null ? "" : clientEndpoint.trim();
    }

    private static final class ProxyInvocationHandler implements InvocationHandler {
        private final SoapClient client;
        private final SoapProxyMetadata service;
        private final String endpointOverride;

        private ProxyInvocationHandler(SoapClient client, SoapProxyMetadata service, String endpointOverride) {
            this.client = client;
            this.service = service;
            this.endpointOverride = endpointOverride;
        }

        /**
         * 处理 {@code Object} 基础方法；其余调用转为 {@link SoapCall}、执行请求、
         * 按 SOAP Fault 映射异常，并在 {@code finally} 中独占关闭 {@link SoapResponse}。
         */
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                String name = method.getName();
                if ("toString".equals(name) && method.getParameterTypes().length == 0) {
                    return "SoapProxy[" + service.getServiceInterface().getName() + "@"
                            + Integer.toHexString(System.identityHashCode(proxy)) + "]";
                }
                if ("hashCode".equals(name) && method.getParameterTypes().length == 0) {
                    return System.identityHashCode(proxy);
                }
                if ("equals".equals(name) && method.getParameterTypes().length == 1) {
                    return proxy == args[0];
                }
                return method.invoke(proxy, args);
            }
            if (client == null) {
                throw new IllegalArgumentException("SoapClient must not be null");
            }
            SoapProxyMetadata.MethodMetadata operation = service.getMethod(method);
            SoapCall call = buildCall(client, service, operation, args, endpointOverride);
            SoapResponse response = null;
            try {
                response = client.call(call);
                if (operation.isOneWay() || isVoid(method.getReturnType())) {
                    return JaxbCodec.defaultReturnValue(method.getReturnType());
                }
                return readResponse(operation, args, response);
            } catch (SoapFaultException e) {
                throw mapFault(operation, e);
            } finally {
                if (response != null) {
                    response.close();
                }
            }
        }

        /**
         * 依次尝试方法声明的 {@link com.tingfeng.util.java.base.net.soap.annotation.SoapFault}
         * 异常构造器映射；映射失败或未命中则原样抛出 {@link SoapFaultException}。
         */
        private Throwable mapFault(SoapProxyMetadata.MethodMetadata operation, SoapFaultException exception) {
            for (SoapProxyMetadata.FaultMapping mapping : operation.getFaultMappings()) {
                try {
                    Throwable mapped = mapping.create(exception.getFault(), exception);
                    if (mapped != null) {
                        return mapped;
                    }
                } catch (RuntimeException ignored) {
                    // 映射失败时回退为原始 SoapFaultException
                }
            }
            return exception;
        }
    }

    /**
     * 解析响应负载：优先回填 OUT/INOUT 持有者，再选取返回值子元素并按返回类型反序列化；
     * 空负载时直接为 OUT/INOUT 设置默认值并返回目标类型的默认值。
     */
    private static Object readResponse(SoapProxyMetadata.MethodMetadata operation,
                                       Object[] args, SoapResponse response) {
        Class<?> returnType = operation.getMethod().getReturnType();
        String payloadXml = response.getPayloadXml();
        if (payloadXml == null || payloadXml.trim().isEmpty()) {
            setUnresolvedOutParams(operation, args, Collections.<ChildElement>emptyList(),
                    JaxbCodec.attachmentMap(response.getAttachments()));
            return JaxbCodec.defaultReturnValue(returnType);
        }
        Map<String, SoapAttachment> attachments = JaxbCodec.attachmentMap(response.getAttachments());
        XMLStreamReader reader = JaxbXmlSupport.createPayloadReader(payloadXml);
        try {
            List<ChildElement> children = readWrapperChildren(reader);
            setOutParams(operation, args, children, attachments);
            ChildElement result = findResult(children, operation);
            if (result == null) {
                return JaxbCodec.defaultReturnValue(returnType);
            }
            return unmarshalChild(result, returnType, attachments);
        } finally {
            try {
                reader.close();
            } catch (XMLStreamException ignored) {
                // 尽力关闭，忽略关闭异常
            }
        }
    }

    /**
     * 空响应负载分支：仍为 OUT/INOUT 持有者写入默认值，保持调用方持有者非空且已解析。
     */
    private static void setUnresolvedOutParams(SoapProxyMetadata.MethodMetadata operation,
                                               Object[] args, List<ChildElement> children,
                                               Map<String, SoapAttachment> attachments) {
        setOutParams(operation, args, children, attachments);
    }

    /**
     * 按参数元素 QName（优先精确匹配，其次仅 localName）将 OUT/INOUT 子元素反序列化回填到 {@link SoapOut}。
     */
    private static void setOutParams(SoapProxyMetadata.MethodMetadata operation, Object[] args,
                                     List<ChildElement> children,
                                     Map<String, SoapAttachment> attachments) {
        if (args == null || children.isEmpty()) {
            return;
        }
        Set<Integer> used = new HashSet<Integer>();
        for (SoapProxyMetadata.ParamMetadata param : operation.getParams()) {
            if (param.getMode() == SoapParam.Mode.IN || !param.isOutHolder()) {
                continue;
            }
            Object arg = args[param.getIndex()];
            if (!(arg instanceof SoapOut)) {
                continue;
            }
            ChildElement match = findByName(children, param.getElementQName(), used);
            if (match != null) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                SoapOut holder = (SoapOut) arg;
                holder.set(unmarshalChild(match, param.getOutValueType(), attachments));
            }
        }
    }

    /**
     * 先排除已消费的 OUT/INOUT 子节点，再按 {@code @SoapResult} 名称、
     * {@code <op>Result/return/result} 及首个未消费子节点依次挑选返回值元素。
     */
    private static ChildElement findResult(List<ChildElement> children,
                                           SoapProxyMetadata.MethodMetadata operation) {
        if (children.isEmpty()) {
            return null;
        }
        Set<Integer> used = new HashSet<Integer>();
        // 已作为 OUT / INOUT 回填的子元素不能再被当作方法返回值
        for (SoapProxyMetadata.ParamMetadata param : operation.getParams()) {
            if (param.getMode() != SoapParam.Mode.IN && param.isOutHolder()) {
                findByName(children, param.getElementQName(), used);
            }
        }
        String ns = operation.getResultNamespace();
        if (operation.isExplicitResult()) {
            ChildElement exact = findByLocal(children, operation.getResultLocalName(), ns, used);
            if (exact != null) {
                return exact;
            }
            ChildElement loose = findByLocal(children, operation.getResultLocalName(), null, used);
            return loose;
        }
        String[] candidates = new String[]{operation.getResultLocalName(), "return", "result"};
        for (String candidate : candidates) {
            ChildElement exact = findByLocal(children, candidate, ns, used);
            if (exact != null) {
                return exact;
            }
        }
        for (String candidate : candidates) {
            ChildElement loose = findByLocal(children, candidate, null, used);
            if (loose != null) {
                return loose;
            }
        }
        for (int i = 0; i < children.size(); i++) {
            if (!used.contains(i)) {
                used.add(i);
                return children.get(i);
            }
        }
        return null;
    }

    /**
     * 在未消费子节点中按完整 QName 查找，未命中时退化为仅按 localName 匹配并标记已消费。
     */
    private static ChildElement findByName(List<ChildElement> children, QName target, Set<Integer> used) {
        for (int i = 0; i < children.size(); i++) {
            if (used.contains(i)) {
                continue;
            }
            QName name = children.get(i).name;
            if (name.getLocalPart().equals(target.getLocalPart())
                    && name.getNamespaceURI().equals(target.getNamespaceURI())) {
                used.add(i);
                return children.get(i);
            }
        }
        for (int i = 0; i < children.size(); i++) {
            if (!used.contains(i) && children.get(i).name.getLocalPart().equals(target.getLocalPart())) {
                used.add(i);
                return children.get(i);
            }
        }
        return null;
    }

    /**
     * 按 localName（可选限定命名空间或允许空命名空间）查找未消费子节点并标记已消费。
     */
    private static ChildElement findByLocal(List<ChildElement> children, String local,
                                            String namespace, Set<Integer> used) {
        for (int i = 0; i < children.size(); i++) {
            if (used.contains(i)) {
                continue;
            }
            QName name = children.get(i).name;
            if (!name.getLocalPart().equals(local)) {
                continue;
            }
            if (namespace == null || name.getNamespaceURI().equals(namespace)
                    || name.getNamespaceURI().isEmpty()) {
                used.add(i);
                return children.get(i);
            }
        }
        return null;
    }

    /**
     * 将已录制的子元素片段按目标类型反序列化，附件表用于解析 {@code xop:Include}。
     */
    private static Object unmarshalChild(ChildElement child, Class<?> type,
                                         Map<String, SoapAttachment> attachments) {
        XMLStreamReader reader = null;
        try {
            reader = JaxbXmlSupport.createReader(child.fragment.toXml());
            while (reader.hasNext() && reader.next() != XMLStreamConstants.START_ELEMENT) {
                // 跳过 START_DOCUMENT / 注释等事件
            }
            if (!reader.hasNext()) {
                return JaxbCodec.defaultReturnValue(type);
            }
            return JaxbCodec.unmarshalElement(reader, type, attachments);
        } catch (XMLStreamException e) {
            throw new SoapException("Failed to parse SOAP response element " + child.name, e);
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

    /**
     * 从位于合成根元素的 payload reader 下钻至 Body 首个子元素（响应包装元素），
     * 返回其直接子元素；若无该元素则返回空列表。
     */
    private static List<ChildElement> readWrapperChildren(XMLStreamReader reader) {
        try {
            // reader 起始于合成根的 START_ELEMENT（深度 1）
            int depth = 1;
            while (reader.hasNext() && reader.next() != XMLStreamConstants.END_DOCUMENT) {
                int event = reader.getEventType();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    if (depth == 2) {
                        return readElementChildren(reader);
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                    if (depth == 0) {
                        return Collections.emptyList();
                    }
                }
            }
            return Collections.emptyList();
        } catch (XMLStreamException e) {
            throw new SoapException("Invalid SOAP response payload XML", e);
        }
    }

    /**
     * 录制响应包装元素的直接子节点为独立 XML 片段，并继承包装元素上的命名空间声明。
     */
    private static List<ChildElement> readElementChildren(XMLStreamReader reader) throws XMLStreamException {
        Map<String, String> inherited = JaxbFragment.collectNamespaces(reader);
        List<ChildElement> result = new ArrayList<ChildElement>();
        int depth = 1;
        while (reader.hasNext() && reader.next() != XMLStreamConstants.END_DOCUMENT) {
            int event = reader.getEventType();
            if (event == XMLStreamConstants.START_ELEMENT) {
                if (depth == 1) {
                    QName name = JaxbFragment.currentName(reader);
                    JaxbFragment fragment = new JaxbFragment();
                    JaxbFragment.copySubtree(reader, fragment.writer(), inherited);
                    result.add(new ChildElement(name, fragment));
                } else {
                    depth++;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                if (--depth == 0) {
                    break;
                }
            }
        }
        return result;
    }

    private static boolean isVoid(Class<?> type) {
        return type == void.class || type == Void.class;
    }

    private static final class HeaderFragment {
        private final QName name;
        private final JaxbFragment fragment;

        private HeaderFragment(QName name, JaxbFragment fragment) {
            this.name = name;
            this.fragment = fragment;
        }
    }

    private static final class ChildElement {
        private final QName name;
        private final JaxbFragment fragment;

        private ChildElement(QName name, JaxbFragment fragment) {
            this.name = name;
            this.fragment = fragment;
        }
    }

    /**
     * 将录制片段作为 {@link SoapPayloadWriter} 回放；{@code inner=true} 时跳过最外层元素。
     */
    private static final class ReplayWriter implements SoapPayloadWriter {
        private final JaxbFragment fragment;
        private final boolean inner;

        private ReplayWriter(JaxbFragment fragment, boolean inner) {
            this.fragment = fragment;
            this.inner = inner;
        }

        @Override
        public void write(XMLStreamWriter writer) throws XMLStreamException {
            if (inner) {
                fragment.replayInner(writer);
            } else {
                fragment.replay(writer);
            }
        }
    }
}
