package com.tingfeng.util.java.base.net.soap;

/**
 * SOAP 协议版本（默认 {@link #SOAP_1_2}，SOAP 1.1 需显式配置）。
 *
 * <p>两者的 action 传递方式不同：SOAP 1.1 使用 {@code SOAPAction} 请求头并保持
 * {@code text/xml; charset=UTF-8}；SOAP 1.2 将 action 作为 {@code Content-Type} 的
 * {@code action="..."} 参数（{@code application/soap+xml; charset=UTF-8}）。
 * action 含 CR/LF 时抛 {@link IllegalArgumentException}。</p>
 *
 * @author huitoukest
 */
public enum SoapVersion {

    /**
     * SOAP 1.1：信封命名空间 {@code http://schemas.xmlsoap.org/soap/envelope/}，
     * 基础 Content-Type {@code text/xml; charset=UTF-8}，action 由 {@code SOAPAction} 头携带。
     */
    SOAP_1_1("http://schemas.xmlsoap.org/soap/envelope/", "text/xml; charset=UTF-8"),

    /**
     * SOAP 1.2（默认）：信封命名空间 {@code http://www.w3.org/2003/05/soap-envelope}，
     * 基础 Content-Type {@code application/soap+xml; charset=UTF-8}，action 写入 Content-Type 参数。
     */
    SOAP_1_2("http://www.w3.org/2003/05/soap-envelope", "application/soap+xml; charset=UTF-8");

    private final String namespace;
    private final String contentType;

    SoapVersion(String namespace, String contentType) {
        this.namespace = namespace;
        this.contentType = contentType;
    }

    /**
     * 信封命名空间。
     */
    public String getNamespace() {
        return namespace;
    }

    /**
     * 不含 action 参数的基础 Content-Type。
     */
    public String getContentType() {
        return contentType;
    }

    /**
     * 构造带 action 的 Content-Type：SOAP 1.2 把 action 放入 Content-Type 的 {@code action} 参数；
     * SOAP 1.1 或 action 为 null/空串时返回基础 Content-Type。
     *
     * @throws IllegalArgumentException action 含 CR/LF
     */
    public String contentTypeWithAction(String action) {
        if (this == SOAP_1_2 && action != null && action.length() > 0) {
            return contentType + "; action=\"" + escapeQuoted(action) + "\"";
        }
        return contentType;
    }

    /** 是否为 SOAP 1.1。 */
    public boolean isSoap11() {
        return this == SOAP_1_1;
    }

    /** 是否为 SOAP 1.2。 */
    public boolean isSoap12() {
        return this == SOAP_1_2;
    }

    /**
     * 根据信封命名空间识别版本；未知或 {@code null} 返回 null。
     */
    public static SoapVersion fromNamespace(String namespace) {
        if (namespace == null) {
            return null;
        }
        if (SOAP_1_1.namespace.equals(namespace)) {
            return SOAP_1_1;
        }
        if (SOAP_1_2.namespace.equals(namespace)) {
            return SOAP_1_2;
        }
        return null;
    }

    private static String escapeQuoted(String value) {
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("SOAP action must not contain CR/LF");
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '"') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
