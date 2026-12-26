package com.tingfeng.util.java.base.net.soap.wsdl;

/**
 * WSDL 规范版本，按根元素命名空间识别。
 *
 * <p>统一模型屏蔽 WSDL 1.1（portType / message / port）与 WSDL 2.0
 * （interface / element / endpoint）的结构差异，将消息签名统一映射到元素 QName；
 * 解析器依据根元素命名空间自动判定版本并记录在 {@link WsdlDefinition} 中。</p>
 *
 * @author huitoukest
 */
public enum WsdlVersion {

    /**
     * WSDL 1.1：{@code http://schemas.xmlsoap.org/wsdl/}
     */
    WSDL_1_1("http://schemas.xmlsoap.org/wsdl/"),

    /**
     * WSDL 2.0：{@code http://www.w3.org/ns/wsdl}
     */
    WSDL_2_0("http://www.w3.org/ns/wsdl");

    private final String namespace;

    WsdlVersion(String namespace) {
        this.namespace = namespace;
    }

    /**
     * 返回该版本对应的 WSDL 根元素命名空间 URI。
     *
     * @return WSDL 命名空间 URI
     */
    public String getNamespace() {
        return namespace;
    }

    /**
     * 按 WSDL 根命名空间识别版本；未知返回 null。
     *
     * @param namespace WSDL 根元素命名空间 URI，可为 null
     * @return 匹配的版本，或 null
     */
    public static WsdlVersion fromNamespace(String namespace) {
        if (WSDL_1_1.namespace.equals(namespace)) {
            return WSDL_1_1;
        }
        if (WSDL_2_0.namespace.equals(namespace)) {
            return WSDL_2_0;
        }
        return null;
    }
}
