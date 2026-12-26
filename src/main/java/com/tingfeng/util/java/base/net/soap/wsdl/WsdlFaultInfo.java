package com.tingfeng.util.java.base.net.soap.wsdl;

import javax.xml.namespace.QName;

/**
 * 操作声明的 SOAP Fault 元数据（WSDL 1.1 的 {@code wsdl:fault} 与 WSDL 2.0 的
 * {@code interface/operation fault} + {@code wsoap:fault} 统一视图）。
 *
 * <p>仅描述 Fault 的名称、ref、detail 元素与 SOAP 错误码；{@code WsdlClient} 不据此校验或
 * 反序列化 Fault 响应（SOAP Fault 由 {@code SoapClient} 统一抛出 {@code SoapFaultException}）。
 * 实例不可变。</p>
 *
 * @author huitoukest
 */
public final class WsdlFaultInfo {

    private final String name;
    private final QName ref;
    private final QName element;
    private final String soapCode;
    private final String soapSubcodes;

    /**
     * 构造 Fault 元数据；各字段均允许为 null（取决于 WSDL 版本与声明完整度）。
     *
     * @param name Fault 名称
     * @param ref WSDL 2.0 interface/operation fault 的 ref QName（1.1 为 null）
     * @param element fault detail 元素 QName
     * @param soapCode WSDL 2.0 {@code wsoap:code}
     * @param soapSubcodes WSDL 2.0 {@code wsoap:subcodes} 原样字符串（空格分隔）
     */
    public WsdlFaultInfo(String name, QName ref, QName element, String soapCode, String soapSubcodes) {
        this.name = name;
        this.ref = ref;
        this.element = element;
        this.soapCode = soapCode;
        this.soapSubcodes = soapSubcodes;
    }

    /**
     * 返回 Fault 声明名；未声明时为 null。
     *
     * @return Fault 名称，或 null
     */
    public String getName() {
        return name;
    }

    /**
     * WSDL 2.0 interface/operation fault 的 ref QName（WSDL 1.1 为 null）。
     *
     * @return fault ref QName，或 null
     */
    public QName getRef() {
        return ref;
    }

    /**
     * fault detail 元素 QName；未声明时为 null。
     *
     * @return detail 元素 QName，或 null
     */
    public QName getElement() {
        return element;
    }

    /**
     * WSDL 2.0 {@code wsoap:code}；未声明时为 null。
     *
     * @return SOAP Fault code，或 null
     */
    public String getSoapCode() {
        return soapCode;
    }

    /**
     * WSDL 2.0 {@code wsoap:subcodes}（空格分隔列表原样保存，未声明时为 null）。
     *
     * @return subcodes 字符串，或 null
     */
    public String getSoapSubcodes() {
        return soapSubcodes;
    }
}
