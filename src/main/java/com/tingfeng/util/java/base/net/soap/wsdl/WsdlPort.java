package com.tingfeng.util.java.base.net.soap.wsdl;

import com.tingfeng.util.java.base.net.soap.SoapVersion;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一 SOAP 端口/端点元数据（WSDL 1.1 的 {@code service/port}，WSDL 2.0 的 {@code service/endpoint}）。
 *
 * <p>聚合绑定名称、端点地址、SOAP 版本、默认绑定风格及按操作局部名索引的操作集合。
 * {@code name} 对应 1.1 的 port QName 或 2.0 的 endpoint QName；
 * {@code bindingName} 对应 {@code binding} QName，{@code serviceName} 对应所属 {@code service} QName；
 * {@code endpointAddress} 取自 {@code soap:address/@location} 或 {@code wsoap:address/@location}。</p>
 *
 * <p>构造时对操作 Map 做防御性复制（忽略 null 键/值），实例不可变且线程安全。</p>
 *
 * @author huitoukest
 */
public final class WsdlPort {

    private final QName name;
    private final QName bindingName;
    private final QName serviceName;
    private final String endpointAddress;
    private final SoapVersion soapVersion;
    private final WsdlOperation.Style style;
    private final Map<String, WsdlOperation> operations;

    /**
     * 构造不可变端口；{@code name} 与 {@code soapVersion} 不可为 null。
     *
     * @param name port/endpoint 的 QName（不可为 null）
     * @param bindingName 关联 binding 的 QName，可为 null
     * @param serviceName 所属 service 的 QName，可为 null
     * @param endpointAddress SOAP 端点地址，可为 null（此时由调用方回退到客户端默认 endpoint）
     * @param soapVersion 端口绑定的 SOAP 版本（不可为 null）
     * @param style 端口默认绑定风格，null 时按 {@link WsdlOperation.Style#DOCUMENT} 处理
     * @param operations 操作映射（键为操作局部名，防御性复制；null 键/值被忽略）
     * @throws IllegalArgumentException name 或 soapVersion 为 null
     */
    public WsdlPort(QName name, QName bindingName, QName serviceName, String endpointAddress,
                    SoapVersion soapVersion, WsdlOperation.Style style,
                    Map<String, WsdlOperation> operations) {
        if (name == null) {
            throw new IllegalArgumentException("port name must not be null");
        }
        if (soapVersion == null) {
            throw new IllegalArgumentException("soapVersion must not be null");
        }
        this.name = name;
        this.bindingName = bindingName;
        this.serviceName = serviceName;
        this.endpointAddress = endpointAddress;
        this.soapVersion = soapVersion;
        this.style = style == null ? WsdlOperation.Style.DOCUMENT : style;
        Map<String, WsdlOperation> copy = new LinkedHashMap<String, WsdlOperation>();
        if (operations != null) {
            for (Map.Entry<String, WsdlOperation> entry : operations.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        this.operations = Collections.unmodifiableMap(copy);
    }

    /**
     * 返回 port/endpoint 的 QName（WSDL 1.1 port 或 WSDL 2.0 endpoint）。
     *
     * @return 非 null 的端口 QName
     */
    public QName getName() {
        return name;
    }

    /**
     * 返回关联 binding 的 QName；未声明时为 null。
     *
     * @return binding QName，或 null
     */
    public QName getBindingName() {
        return bindingName;
    }

    /**
     * 返回所属 service 的 QName；未声明时为 null。
     *
     * @return service QName，或 null
     */
    public QName getServiceName() {
        return serviceName;
    }

    /**
     * 返回端点地址（soap:address 或 wsoap:address 的 location）；未声明时为 null。
     * {@code WsdlClient} 在地址为空时回退到 {@link com.tingfeng.util.java.base.net.soap.SoapClient}
     * 的默认 endpoint，两者皆空则抛出 {@link com.tingfeng.util.java.base.net.soap.SoapException}。
     *
     * @return 端点地址，或 null
     */
    public String getEndpointAddress() {
        return endpointAddress;
    }

    /**
     * 返回端口绑定的 SOAP 版本，用于 {@code WsdlClient} 端口选择。
     *
     * @return 非 null 的 SOAP 版本
     */
    public SoapVersion getSoapVersion() {
        return soapVersion;
    }

    /**
     * 返回端口默认绑定风格；操作自身声明的 style 优先。
     *
     * @return DOCUMENT 或 RPC（默认 DOCUMENT）
     */
    public WsdlOperation.Style getStyle() {
        return style;
    }

    /**
     * 按操作局部名查找操作；不存在或参数为 null 时返回 null。
     *
     * @param localName 操作局部名
     * @return 匹配的操作，或 null
     */
    public WsdlOperation getOperation(String localName) {
        return localName == null ? null : operations.get(localName);
    }

    /**
     * 端口上的全部操作（按操作局部名索引，保持声明顺序，不可变）。
     *
     * @return 不可变操作映射
     */
    public Map<String, WsdlOperation> getOperations() {
        return operations;
    }

    /**
     * 操作列表（保持声明顺序，返回新列表）。
     *
     * @return 操作列表
     */
    public List<WsdlOperation> getOperationList() {
        return new ArrayList<WsdlOperation>(operations.values());
    }
}
