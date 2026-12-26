package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapVersion;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * WSDL 1.1 / 2.0 统一不可变定义模型。
 *
 * <p>以操作与元素 QName 为中心，对 SOAP 版本、消息元素、Header、Fault 与 XSD 包装子元素
 * 提供统一视图；WSDL 1.1 的 message/part 仅在解析期映射为元素 QName。通常用于
 * {@link com.tingfeng.util.java.base.net.soap.SoapClient#wsdl(String)} 获取并经
 * {@code WsdlCache} 缓存后交由 {@link com.tingfeng.util.java.base.net.soap.WsdlClient}
 * 生成动态 SOAP 请求。</p>
 *
 * <p>构造时对端口列表做防御性复制，实例不可变且线程安全，可并发共享；仅保留调用所需元数据，
 * 不保留完整 XSD Schema 或原始 WSDL 文档，也不提供 schema 校验。</p>
 *
 * @author huitoukest
 */
public final class WsdlDefinition {

    private final WsdlVersion version;
    private final String targetNamespace;
    private final List<WsdlPort> ports;

    /**
     * 构造定义实例；{@code version} 不可为 null，端口列表为空或 null 时保存空列表。
     *
     * @param version WSDL 规范版本
     * @param targetNamespace WSDL 目标命名空间，null 视为空字符串
     * @param ports SOAP 端口列表（防御性复制为不可变列表）
     * @throws IllegalArgumentException version 为 null
     */
    public WsdlDefinition(WsdlVersion version, String targetNamespace, List<WsdlPort> ports) {
        if (version == null) {
            throw new IllegalArgumentException("version must not be null");
        }
        this.version = version;
        this.targetNamespace = targetNamespace == null ? "" : targetNamespace;
        this.ports = ports == null ? Collections.<WsdlPort>emptyList()
                : Collections.unmodifiableList(new ArrayList<WsdlPort>(ports));
    }

    /**
     * 返回 WSDL 规范版本（1.1 或 2.0）。
     *
     * @return 非 null 的版本枚举
     */
    public WsdlVersion getVersion() {
        return version;
    }

    /**
     * 返回 WSDL 目标命名空间；未声明时为空字符串。
     *
     * @return 目标命名空间
     */
    public String getTargetNamespace() {
        return targetNamespace;
    }

    /**
     * 全部 SOAP 端口（按声明顺序，不可变）。
     *
     * @return 不可变端口列表
     */
    public List<WsdlPort> getPorts() {
        return ports;
    }

    /**
     * 返回首个匹配指定 SOAP 版本的端口；无匹配或参数为 null 时返回 null。
     * 调用方可在仅有一个端口时自行回退到 {@link #getPorts()} 的首个元素
     * （{@code WsdlClient} 即采用此回退策略）。
     *
     * @param soapVersion 期望的 SOAP 版本
     * @return 匹配的端口，或 null
     */
    public WsdlPort findPort(SoapVersion soapVersion) {
        if (soapVersion == null) {
            return null;
        }
        for (WsdlPort port : ports) {
            if (soapVersion == port.getSoapVersion()) {
                return port;
            }
        }
        return null;
    }

    /**
     * 按 SOAP 版本、service 局部名与 port/endpoint 局部名查找首个匹配的端口；
     * 任一筛选参数为 null 时忽略该条件。
     *
     * @param soapVersion SOAP 版本，null 表示不限
     * @param serviceName service QName 的局部名，null 表示不限
     * @param portName port/endpoint QName 的局部名，null 表示不限
     * @return 匹配的端口，或 null
     */
    public WsdlPort findPort(SoapVersion soapVersion, String serviceName, String portName) {
        for (WsdlPort port : ports) {
            if (soapVersion != null && soapVersion != port.getSoapVersion()) {
                continue;
            }
            if (serviceName != null && !serviceName.equals(localPart(port.getServiceName()))) {
                continue;
            }
            if (portName != null && !portName.equals(port.getName().getLocalPart())) {
                continue;
            }
            return port;
        }
        return null;
    }

    /**
     * 按操作局部名遍历端口，返回首个匹配的操作；不存在或参数为 null 时返回 null。
     * 不区分 SOAP 版本，多端口同名操作按 {@link #getPorts()} 顺序取先者。
     *
     * @param operationName 操作局部名
     * @return 匹配的操作，或 null
     */
    public WsdlOperation findOperation(String operationName) {
        if (operationName == null) {
            return null;
        }
        for (WsdlPort port : ports) {
            WsdlOperation operation = port.getOperation(operationName);
            if (operation != null) {
                return operation;
            }
        }
        return null;
    }

    private static String localPart(QName name) {
        return name == null ? null : name.getLocalPart();
    }
}
