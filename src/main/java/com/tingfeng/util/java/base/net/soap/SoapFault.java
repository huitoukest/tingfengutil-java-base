package com.tingfeng.util.java.base.net.soap;

/**
 * 归一化后的 SOAP Fault 模型（不可变，同时覆盖 SOAP 1.1 与 SOAP 1.2）。
 *
 * <p>由 {@link SoapFaultException#getFault()} 提供；各字段可能随协议版本或服务端实现为 null。</p>
 *
 * @author huitoukest
 */
public final class SoapFault {

    private final String code;
    private final String subcode;
    private final String reason;
    private final String node;
    private final String role;
    private final String detailXml;

    /**
     * 按归一化字段构造 Fault；所有字段均允许为 null。
     */
    public SoapFault(String code, String subcode, String reason, String node, String role, String detailXml) {
        this.code = code;
        this.subcode = subcode;
        this.reason = reason;
        this.node = node;
        this.role = role;
        this.detailXml = detailXml;
    }

    /**
     * SOAP 1.1 faultcode / SOAP 1.2 Code/Value。
     */
    public String getCode() {
        return code;
    }

    /**
     * SOAP 1.2 Subcode/Value（SOAP 1.1 为 null）。
     */
    public String getSubcode() {
        return subcode;
    }

    /**
     * SOAP 1.1 faultstring / SOAP 1.2 Reason/Text。
     */
    public String getReason() {
        return reason;
    }

    /**
     * SOAP 1.1 faultactor / SOAP 1.2 Node。
     */
    public String getNode() {
        return node;
    }

    /**
     * SOAP 1.2 Role（SOAP 1.1 通常为 null）。
     */
    public String getRole() {
        return role;
    }

    /**
     * detail 子树 XML（SOAP 1.1 {@code detail} / SOAP 1.2 {@code Detail}，可能为 null）。
     */
    public String getDetailXml() {
        return detailXml;
    }

    /** 返回便于日志输出的 Fault 摘要。 */
    @Override
    public String toString() {
        return "SoapFault{code='" + code + "', subcode='" + subcode + "', reason='" + reason
                + "', node='" + node + "', role='" + role + "', detailXml="
                + (detailXml == null ? "null" : "'" + detailXml + "'") + '}';
    }
}
