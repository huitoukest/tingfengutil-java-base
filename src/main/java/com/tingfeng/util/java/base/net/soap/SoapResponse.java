package com.tingfeng.util.java.base.net.soap;

import java.io.Closeable;

/**
 * 一次性物化的 SOAP 响应（{@link Closeable}，由 {@link SoapClient#call(SoapCall)} 返回）。
 *
 * <p>HTTP 响应流已在返回前关闭，Body 内部 XML 已保存为字符串；如需流式读取请使用
 * {@link SoapClient#call(SoapCall, SoapPayloadMapper)}。本对象持有 MTOM 附件及内部资源
 * （可能占用临时文件），使用完毕必须调用 {@link #close()} 释放；{@code close()} 幂等，
 * 关闭后附件输入流将失效。Header/附件列表不可变。</p>
 *
 * @author huitoukest
 */
public final class SoapResponse implements Closeable {

    private final int httpStatus;
    private final com.tingfeng.util.java.base.net.HttpHeaders httpHeaders;
    private final SoapVersion version;
    private final java.util.List<SoapHeader> soapHeaders;
    private final String payloadXml;
    private final java.util.List<SoapAttachment> attachments;
    private final java.util.List<Closeable> resources;
    private volatile boolean closed;

    /**
     * 构造响应并接管附件与内部资源的释放责任；{@code null} 集合按空集合处理。
     */
    public SoapResponse(int httpStatus, com.tingfeng.util.java.base.net.HttpHeaders httpHeaders,
                        SoapVersion version, java.util.List<SoapHeader> soapHeaders, String payloadXml,
                        java.util.List<SoapAttachment> attachments, java.util.List<Closeable> resources) {
        this.httpStatus = httpStatus;
        this.httpHeaders = httpHeaders == null
                ? com.tingfeng.util.java.base.net.HttpHeaders.empty() : httpHeaders;
        this.version = version;
        this.soapHeaders = soapHeaders == null
                ? java.util.Collections.<SoapHeader>emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<SoapHeader>(soapHeaders));
        this.payloadXml = payloadXml == null ? "" : payloadXml;
        this.attachments = attachments == null
                ? java.util.Collections.<SoapAttachment>emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<SoapAttachment>(attachments));
        this.resources = resources == null
                ? java.util.Collections.<Closeable>emptyList()
                : new java.util.ArrayList<Closeable>(resources);
    }

    /** HTTP 响应状态码。 */
    public int getHttpStatus() {
        return httpStatus;
    }

    /** HTTP 响应头；永不为 null。 */
    public com.tingfeng.util.java.base.net.HttpHeaders getHttpHeaders() {
        return httpHeaders;
    }

    /** 从 SOAP 信封命名空间识别出的协议版本；未知信封时为 null。 */
    public SoapVersion getVersion() {
        return version;
    }

    /** 不可变 SOAP Header 列表（响应 Header 保存完整元素 XML）。 */
    public java.util.List<SoapHeader> getSoapHeaders() {
        return soapHeaders;
    }

    /**
     * SOAP Body 内容（不含 {@code soap:Body} 标签；多个 Body 子元素按顺序拼接；空 Body 为空串）。
     */
    public String getPayloadXml() {
        return payloadXml;
    }

    /** 不可变 MTOM 附件列表；附件底层资源在 {@link #close()} 时释放。 */
    public java.util.List<SoapAttachment> getAttachments() {
        return attachments;
    }

    /**
     * 按归一化 Content-ID 查找附件（兼容带/不带尖括号与 {@code cid:} 前缀）；未找到返回 null。
     */
    public SoapAttachment getAttachment(String contentId) {
        String target = SoapAttachment.normalizeContentId(contentId);
        if (target == null) {
            return null;
        }
        for (SoapAttachment attachment : attachments) {
            String id = SoapAttachment.normalizeContentId(attachment.getContentId());
            if (target.equals(id)) {
                return attachment;
            }
        }
        return null;
    }

    /**
     * 释放所有附件与内部资源（如临时文件）；重复调用无副作用，异常按 best-effort 忽略。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (SoapAttachment attachment : attachments) {
            attachment.close();
        }
        for (int i = resources.size() - 1; i >= 0; i--) {
            try {
                resources.get(i).close();
            } catch (Exception ignored) {
                // best effort
            }
        }
        resources.clear();
    }
}
