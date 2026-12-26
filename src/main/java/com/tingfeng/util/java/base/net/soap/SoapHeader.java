package com.tingfeng.util.java.base.net.soap;

import javax.xml.namespace.QName;

/**
 * 不可变的 SOAP Header block 模型。
 *
 * <p>请求 Header 携带 {@link SoapPayloadWriter}，仅写 header 元素内部内容；
 * {@code mustUnderstand} 在 SOAP 1.1 写为 {@code "1"}、SOAP 1.2 写为 {@code "true"}，
 * {@code role} 在 SOAP 1.1 映射为 {@code actor} 属性、SOAP 1.2 映射为 {@code role} 属性。
 * 响应 Header 保留完整序列化元素 XML， {@link #getWriter()} 为 null。</p>
 *
 * @author huitoukest
 */
public final class SoapHeader {

    private final QName name;
    private final boolean mustUnderstand;
    private final String role;
    private final SoapPayloadWriter writer;
    private final String xml;

    private SoapHeader(QName name, boolean mustUnderstand, String role, SoapPayloadWriter writer, String xml) {
        if (name == null) {
            throw new IllegalArgumentException("header name must not be null");
        }
        this.name = name;
        this.mustUnderstand = mustUnderstand;
        this.role = role;
        this.writer = writer;
        this.xml = xml;
    }

    /**
     * 构造请求 Header（{@code mustUnderstand=false}，无 role）。
     *
     * @throws IllegalArgumentException {@code name} 为 null
     */
    public static SoapHeader of(QName name, SoapPayloadWriter writer) {
        return new SoapHeader(name, false, null, writer, null);
    }

    /**
     * 构造纯文本请求 Header；{@code text} 为 null 时生成空元素，内容会进行 XML 字符转义。
     *
     * @throws IllegalArgumentException {@code name} 为 null
     */
    public static SoapHeader of(QName name, final String text) {
        return new SoapHeader(name, false, null, new SoapPayloadWriter() {
            @Override
            public void write(javax.xml.stream.XMLStreamWriter out) throws javax.xml.stream.XMLStreamException {
                if (text != null) {
                    out.writeCharacters(text);
                }
            }
        }, null);
    }

    /**
     * 请求 Header（带 mustUnderstand/role 配置；role 按 SOAP 1.1 actor / SOAP 1.2 role 输出）。
     *
     * @throws IllegalArgumentException {@code name} 为 null
     */
    public static SoapHeader of(QName name, SoapPayloadWriter writer, boolean mustUnderstand, String role) {
        return new SoapHeader(name, mustUnderstand, role, writer, null);
    }

    /**
     * 响应 Header（保留已序列化的完整元素 XML，含起始与结束标签）。
     *
     * @throws IllegalArgumentException {@code name} 为 null
     */
    public static SoapHeader response(QName name, String xml) {
        return new SoapHeader(name, false, null, null, xml);
    }

    /** Header block 元素 QName。 */
    public QName getName() {
        return name;
    }

    /** 是否必须被接收方理解；响应 Header 恒为 false。 */
    public boolean isMustUnderstand() {
        return mustUnderstand;
    }

    /** SOAP 1.1 actor / SOAP 1.2 role URI；未设置为 null。 */
    public String getRole() {
        return role;
    }

    /** 请求 Header 的内容 writer；响应 Header 为 null。 */
    public SoapPayloadWriter getWriter() {
        return writer;
    }

    /** 响应 Header 的完整元素 XML；请求 Header 为 null。 */
    public String getXml() {
        return xml;
    }
}
