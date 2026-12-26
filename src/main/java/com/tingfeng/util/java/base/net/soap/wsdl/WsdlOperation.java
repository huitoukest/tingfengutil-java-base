package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapVersion;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 统一 SOAP 操作元数据（WSDL 1.1 与 2.0 共用）。
 *
 * <p>消息签名以 XML Schema element QName 为中心；WSDL 1.1 的 message/part 在解析期映射到
 * 输入/输出元素与 Header 元素，WSDL 2.0 直接使用 interface 操作的 {@code input/output element}。
 * 同时记录 SOAP 版本、action、绑定风格/使用方式、one-way、Header、Fault 以及输入输出包装元素的
 * 直接子元素元数据，供 {@link com.tingfeng.util.java.base.net.soap.WsdlClient} 生成请求。</p>
 *
 * <p>仅支持 {@link Use#LITERAL}；RPC/encoded 在解析期拒绝。所有列表均防御性复制且不可变，
 * 实例线程安全。</p>
 *
 * @author huitoukest
 */
public final class WsdlOperation {

    /**
     * SOAP 绑定风格：DOCUMENT 使用 XSD 元素包装消息体，RPC 使用操作名包装参数。
     */
    public enum Style {
        /** document/style：Body 根元素取输入元素 QName，子元素按 XSD 元数据映射。 */
        DOCUMENT,
        /** rpc/style：Body 根元素为操作名 QName，不按 XSD 子元素元数据映射。 */
        RPC
    }

    /**
     * SOAP 绑定使用方式（仅支持 LITERAL；RPC/encoded 明确拒绝）。
     */
    public enum Use {
        /** literal：直接按 XSD 元素定义序列化，不支持 SOAP encoding。 */
        LITERAL
    }

    private final QName name;
    private final String operationName;
    private final String action;
    private final SoapVersion soapVersion;
    private final Style style;
    private final Use use;
    private final QName inputElement;
    private final QName outputElement;
    private final boolean oneWay;
    private final List<WsdlHeaderPart> inputHeaders;
    private final List<WsdlHeaderPart> outputHeaders;
    private final List<WsdlFaultInfo> faults;
    private final List<XsdElementInfo> inputChildren;
    private final List<XsdElementInfo> outputChildren;

    /**
     * 构造不可变操作元数据；{@code name}、{@code soapVersion}、{@code style} 不可为 null。
     *
     * @param name 操作 QName（1.1 为 portType 操作，2.0 为 interface 操作，不可为 null）
     * @param operationName 操作局部名，null 或空时取 {@code name.getLocalPart()}
     * @param action SOAPAction（1.1）或 action（2.0 / SOAP 1.2），可为 null
     * @param soapVersion 操作级 SOAP 版本（不可为 null）
     * @param style 绑定风格（不可为 null）
     * @param use 使用方式，null 时按 {@link Use#LITERAL} 处理
     * @param inputElement 请求 Body 根元素 QName，可为 null（RPC/裸消息）
     * @param outputElement 响应 Body 根元素 QName，可为 null（one-way）
     * @param oneWay 是否为单向操作（无响应）
     * @param inputHeaders 输入 Header 部分列表，可为 null
     * @param outputHeaders 输出 Header 部分列表，可为 null
     * @param faults 声明的 Fault 列表，可为 null
     * @param inputChildren 请求包装元素的直接子元素元数据，可为 null
     * @param outputChildren 响应包装元素的直接子元素元数据，可为 null
     * @throws IllegalArgumentException name、soapVersion 或 style 为 null
     */
    public WsdlOperation(QName name, String operationName, String action, SoapVersion soapVersion,
                         Style style, Use use, QName inputElement, QName outputElement, boolean oneWay,
                         List<WsdlHeaderPart> inputHeaders, List<WsdlHeaderPart> outputHeaders,
                         List<WsdlFaultInfo> faults, List<XsdElementInfo> inputChildren,
                         List<XsdElementInfo> outputChildren) {
        if (name == null) {
            throw new IllegalArgumentException("operation name must not be null");
        }
        if (soapVersion == null) {
            throw new IllegalArgumentException("soapVersion must not be null");
        }
        if (style == null) {
            throw new IllegalArgumentException("style must not be null");
        }
        this.name = name;
        this.operationName = operationName == null || operationName.length() == 0
                ? name.getLocalPart() : operationName;
        this.action = action;
        this.soapVersion = soapVersion;
        this.style = style;
        this.use = use == null ? Use.LITERAL : use;
        this.inputElement = inputElement;
        this.outputElement = outputElement;
        this.oneWay = oneWay;
        this.inputHeaders = copy(inputHeaders);
        this.outputHeaders = copy(outputHeaders);
        this.faults = copy(faults);
        this.inputChildren = copy(inputChildren);
        this.outputChildren = copy(outputChildren);
    }

    private static <T> List<T> copy(List<T> source) {
        return source == null ? Collections.<T>emptyList()
                : Collections.unmodifiableList(new ArrayList<T>(source));
    }

    /**
     * 操作 QName（WSDL 1.1 为 portType 操作名与 portType targetNamespace；
     * WSDL 2.0 为 interface 操作名与 interface targetNamespace）。
     *
     * @return 非 null 的操作 QName
     */
    public QName getName() {
        return name;
    }

    /**
     * 返回操作局部名（构造时未指定则取 {@link #getName()} 的 localPart），用于 Body 包装与端口索引。
     *
     * @return 非 null、非空的操作局部名
     */
    public String getOperationName() {
        return operationName;
    }

    /**
     * SOAPAction（1.1）或 action（2.0 / SOAP 1.2）；未声明时为 null。
     * SOAP 1.2 下由 {@code SoapCall} 写入 Content-Type 的 {@code action} 参数。
     *
     * @return action 字符串，或 null
     */
    public String getAction() {
        return action;
    }

    /**
     * 返回操作绑定的 SOAP 版本，优先于端口默认版本用于生成 {@code SoapCall}。
     *
     * @return 非 null 的 SOAP 版本
     */
    public SoapVersion getSoapVersion() {
        return soapVersion;
    }

    /**
     * 返回绑定风格（DOCUMENT 或 RPC），决定 Body 根元素与子元素元数据的使用方式。
     *
     * @return 非 null 的绑定风格
     */
    public Style getStyle() {
        return style;
    }

    /**
     * 返回绑定使用方式；本模型仅支持 LITERAL。
     *
     * @return {@link Use#LITERAL}
     */
    public Use getUse() {
        return use;
    }

    /**
     * 请求 Body 根元素 QName；WSDL 1.1 rpc 或未指定 element 的裸消息时为 null。
     * 为 null 时 {@code WsdlClient} 按操作名与命名空间合成 RPC 包装元素。
     *
     * @return 输入元素 QName，或 null
     */
    public QName getInputElement() {
        return inputElement;
    }

    /**
     * 响应 Body 根元素 QName；one-way 操作或未声明时为 null。
     *
     * @return 输出元素 QName，或 null
     */
    public QName getOutputElement() {
        return outputElement;
    }

    /**
     * 是否为 one-way 操作（无 SOAP 响应）；{@code WsdlClient} 会将其传递到 {@code SoapCall.isOneWay()}。
     *
     * @return true 表示单向操作
     */
    public boolean isOneWay() {
        return oneWay;
    }

    /**
     * 请求 Header 部分（不可变）；{@code WsdlClient.buildCall} 据此从参数 Map 提取 Header。
     *
     * @return 不可变输入 Header 列表
     */
    public List<WsdlHeaderPart> getInputHeaders() {
        return inputHeaders;
    }

    /**
     * 响应 Header 部分（不可变，仅作元数据；{@code WsdlClient} 不解析响应 Header）。
     *
     * @return 不可变输出 Header 列表
     */
    public List<WsdlHeaderPart> getOutputHeaders() {
        return outputHeaders;
    }

    /**
     * 操作声明的 SOAP Fault 元数据（不可变，仅作元数据；{@code WsdlClient} 不据此反序列化 Fault）。
     *
     * @return 不可变 Fault 列表
     */
    public List<WsdlFaultInfo> getFaults() {
        return faults;
    }

    /**
     * 请求包装元素的直接子元素 XSD 元数据（按声明顺序、不可变），用于 document/literal wrapped
     * 下按局部名解析子元素 QName 与嵌套 Map 的子元素元数据。
     *
     * @return 不可变子元素列表，未声明时为空列表
     */
    public List<XsdElementInfo> getInputChildren() {
        return inputChildren;
    }

    /**
     * 响应包装元素的直接子元素 XSD 元数据（按声明顺序、不可变）。
     *
     * @return 不可变子元素列表
     */
    public List<XsdElementInfo> getOutputChildren() {
        return outputChildren;
    }
}
