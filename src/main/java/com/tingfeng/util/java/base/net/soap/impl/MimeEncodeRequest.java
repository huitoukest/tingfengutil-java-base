package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.ProgressListener;
import com.tingfeng.util.java.base.net.RequestBody;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapVersion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * MTOM 编码请求（内部跨泳道 DTO，供核心/JAXB 层调用 {@link SoapMimeCodec#encode}）。
 *
 * <p>不可变：附件列表做防御性拷贝后设为只读；envelopeXml 为已编码的 SOAP 信封 UTF-8 字节，
 * version 缺省 SOAP 1.2，limits 缺省 {@link SoapAttachmentLimits#defaults()}，
 * action 仅在 SOAP 1.2 根部件 Content-Type 中转义输出。无共享可变状态。</p>
 *
 * @author huitoukest
 */
public final class MimeEncodeRequest {

    private final byte[] envelopeXml;
    private final SoapVersion version;
    private final String action;
    private final List<SoapAttachment> attachments;
    private final SoapAttachmentLimits limits;
    private final ProgressListener progressListener;

    /**
     * @param envelopeXml      SOAP 信封 UTF-8 字节，null 按空字节处理
     * @param version          SOAP 版本，null 默认 SOAP 1.2
     * @param action           SOAP 1.2 action（写入根部件 Content-Type）
     * @param attachments      请求附件（防御性拷贝，可为 null）
     * @param limits           附件/MIME 限制，null 取默认值
     * @param progressListener 上传进度回调，可为 null
     */
    public MimeEncodeRequest(byte[] envelopeXml, SoapVersion version, String action,
                             List<SoapAttachment> attachments, SoapAttachmentLimits limits,
                             ProgressListener progressListener) {
        this.envelopeXml = envelopeXml == null ? new byte[0] : envelopeXml;
        this.version = version == null ? SoapVersion.SOAP_1_2 : version;
        this.action = action;
        this.attachments = attachments == null
                ? Collections.<SoapAttachment>emptyList()
                : Collections.unmodifiableList(new ArrayList<SoapAttachment>(attachments));
        this.limits = limits == null ? SoapAttachmentLimits.defaults() : limits;
        this.progressListener = progressListener;
    }

    /** @return 根部件 SOAP 信封 UTF-8 字节 */
    public byte[] getEnvelopeXml() {
        return envelopeXml;
    }

    /** @return SOAP 版本（默认 SOAP 1.2） */
    public SoapVersion getVersion() {
        return version;
    }

    /** @return SOAP 1.2 action，可为 null */
    public String getAction() {
        return action;
    }

    /** @return 只读附件列表 */
    public List<SoapAttachment> getAttachments() {
        return attachments;
    }

    /** @return 编码侧限制配置 */
    public SoapAttachmentLimits getLimits() {
        return limits;
    }

    /** @return 上传进度回调，可为 null */
    public ProgressListener getProgressListener() {
        return progressListener;
    }
}
