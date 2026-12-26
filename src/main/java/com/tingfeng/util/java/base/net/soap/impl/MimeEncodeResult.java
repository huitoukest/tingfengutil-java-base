package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.RequestBody;

/**
 * MTOM 编码结果（内部跨泳道 DTO，由 {@link SoapMimeCodec#encode} 返回）。
 *
 * <p>不可变：{@code body} 为流式 {@code RequestBody}（持有 MIME 写出器，长度/可重放性见
 * {@link SoapMultipartBody}），{@code contentType} 为含 {@code start-info} 的完整
 * {@code multipart/related} 类型；附件源流的所有权未转移给本对象，由调用方管理。</p>
 *
 * @author huitoukest
 */
public final class MimeEncodeResult {

    private final RequestBody body;
    private final String contentType;

    /**
     * @param body        流式请求体
     * @param contentType 完整 multipart/related Content-Type
     */
    public MimeEncodeResult(RequestBody body, String contentType) {
        this.body = body;
        this.contentType = contentType;
    }

    /** @return 供 HTTP 传输层写出的请求体 */
    public RequestBody getBody() {
        return body;
    }

    /** @return 完整 multipart/related Content-Type（含 boundary、start、start-info） */
    public String getContentType() {
        return contentType;
    }
}
