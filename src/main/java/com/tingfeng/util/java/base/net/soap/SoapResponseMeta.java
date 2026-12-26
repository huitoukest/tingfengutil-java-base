package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ResponseMeta;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/**
 * 传给 {@link SoapPayloadMapper} 的 SOAP 响应元信息（字段只读）。
 *
 * <p>{@code charset} 缺省为 UTF-8；{@link #getAttachments()} 中的 MTOM 附件仅在 mapper 调用期间有效，
 * 返回后客户端会释放附件与临时文件资源。</p>
 *
 * @author huitoukest
 */
public final class SoapResponseMeta {

    private final int status;
    private final com.tingfeng.util.java.base.net.HttpHeaders headers;
    private final MediaType mediaType;
    private final Charset charset;
    private final String finalUrl;
    private final SoapVersion version;
    private final List<SoapAttachment> attachments;

    /**
     * 构造响应元信息；{@code headers} 为 null 时取空头，{@code charset} 为 null 时取 UTF-8，
     * {@code attachments} 为 null 时取空列表（原列表引用不复制）。
     */
    public SoapResponseMeta(int status, com.tingfeng.util.java.base.net.HttpHeaders headers, MediaType mediaType,
                            Charset charset, String finalUrl, SoapVersion version,
                            List<SoapAttachment> attachments) {
        this.status = status;
        this.headers = headers == null ? com.tingfeng.util.java.base.net.HttpHeaders.empty() : headers;
        this.mediaType = mediaType;
        this.charset = charset == null ? StandardCharsets.UTF_8 : charset;
        this.finalUrl = finalUrl;
        this.version = version;
        this.attachments = attachments == null
                ? Collections.<SoapAttachment>emptyList() : attachments;
    }

    /**
     * 由底层 HTTP {@link ResponseMeta}、检测到的 SOAP 版本与 MTOM 附件构造元信息。
     *
     * @throws NullPointerException {@code meta} 为 null
     */
    public static SoapResponseMeta from(ResponseMeta meta, SoapVersion version, List<SoapAttachment> attachments) {
        return new SoapResponseMeta(meta.getStatus(), meta.getHeaders(), meta.getMediaType(),
                meta.getCharset(), meta.getFinalUrl(), version, attachments);
    }

    /** HTTP 响应状态码。 */
    public int getStatus() {
        return status;
    }

    /** HTTP 响应头；永不为 null。 */
    public com.tingfeng.util.java.base.net.HttpHeaders getHeaders() {
        return headers;
    }

    /** 获取同名 HTTP 响应头的第一个值（名称大小写不敏感）；不存在返回 null。 */
    public String getHeader(String name) {
        return headers.get(name);
    }

    /** 解析后的响应 MediaType；无法解析时为 null。 */
    public MediaType getMediaType() {
        return mediaType;
    }

    /** 响应字符集；缺省 UTF-8。 */
    public Charset getCharset() {
        return charset;
    }

    /** 重定向后的最终 URL；可为 null。 */
    public String getFinalUrl() {
        return finalUrl;
    }

    /** 从信封命名空间识别的 SOAP 版本；未知返回 null。 */
    public SoapVersion getVersion() {
        return version;
    }

    /** 响应 MTOM 附件列表（仅在 mapper 执行期间有效）。 */
    public List<SoapAttachment> getAttachments() {
        return attachments;
    }
}
