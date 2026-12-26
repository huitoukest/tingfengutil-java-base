package com.tingfeng.util.java.base.net.soap.wsdl;

import javax.xml.namespace.QName;

/**
 * SOAP Header 消息部分（由 WSDL 1.1 binding 的 {@code soap:header} 或
 * WSDL 2.0 binding 的 {@code wsoap:header} 映射而来）。
 *
 * <p>{@code element} 决定 Header block 的元素 QName；{@code localName} 用于匹配调用参数 Map 的键；
 * {@code mustUnderstand} 映射到 Header 的 {@code mustUnderstand} 属性；{@code required} 表示
 * WSDL 2.0 中该 Header 是否必需。实例不可变。</p>
 *
 * @author huitoukest
 */
public final class WsdlHeaderPart {

    private final QName element;
    private final String localName;
    private final boolean mustUnderstand;
    private final boolean required;

    /**
     * 构造 Header 部分；{@code element} 不可为 null。
     *
     * @param element Header 元素 QName（不可为 null）
     * @param localName 匹配参数 Map 用的局部名，null 或空时取 {@code element.getLocalPart()}
     * @param mustUnderstand 是否设置 SOAP Header 的 mustUnderstand 标志
     * @param required WSDL 2.0 {@code wsoap:header/@required}，WSDL 1.1 传 false
     * @throws IllegalArgumentException element 为 null
     */
    public WsdlHeaderPart(QName element, String localName, boolean mustUnderstand, boolean required) {
        if (element == null) {
            throw new IllegalArgumentException("header element must not be null");
        }
        this.element = element;
        this.localName = localName == null || localName.length() == 0
                ? element.getLocalPart() : localName;
        this.mustUnderstand = mustUnderstand;
        this.required = required;
    }

    /**
     * 以元素局部名作为默认参数匹配名的便捷构造。
     *
     * @param element Header 元素 QName（不可为 null，否则抛出 IllegalArgumentException）
     * @param mustUnderstand 是否设置 mustUnderstand 标志
     * @param required WSDL 2.0 的 required 标志
     */
    public WsdlHeaderPart(QName element, boolean mustUnderstand, boolean required) {
        this(element, element == null ? null : element.getLocalPart(), mustUnderstand, required);
    }

    /**
     * Header 元素 QName。
     *
     * @return 非 null 的 Header 元素 QName
     */
    public QName getElement() {
        return element;
    }

    /**
     * 用于匹配调用参数 Map 的局部名（通常等于 element 的 localPart）。
     *
     * @return 非 null、非空的参数匹配局部名
     */
    public String getLocalName() {
        return localName;
    }

    /**
     * 是否要求接收方理解该 Header block（写入 SOAP 1.1/1.2 的 mustUnderstand 属性）。
     *
     * @return true 表示必须理解
     */
    public boolean isMustUnderstand() {
        return mustUnderstand;
    }

    /**
     * WSDL 2.0 {@code wsoap:header} 的 required 属性（WSDL 1.1 为 false）。
     * 仅作元数据保存，{@code WsdlClient} 不据此强制校验收件人是否提供该参数。
     *
     * @return true 表示 WSDL 声明该 Header 必需
     */
    public boolean isRequired() {
        return required;
    }
}
