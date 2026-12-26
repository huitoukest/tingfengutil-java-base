package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.ProgressListener;
import com.tingfeng.util.java.base.net.RequestBody;

import java.io.IOException;
import java.io.OutputStream;

/**
 * {@code multipart/related} SOAP/MTOM 请求体（{@link RequestBody} 子类，内部实现）。
 *
 * <p>将 MIME 写出、Content-Length、可重放性与进度回调适配到 {@code net} HTTP 传输层：
 * 长度与可重放性完全委托 {@link MimeMultipartWriter}（仅当所有附件长度已知、可重复读取且
 * 总长不溢出时为精确值且可重放，否则 -1 / false，由传输层使用 chunked 且不可重试）。
 * 不缓存整个附件内容，附件字节由 {@link com.tingfeng.util.java.base.net.soap.SoapAttachment}
 * 逐次写出；多次写出仅适用于可重复附件。</p>
 *
 * <p>不可变且无共享写状态；进度回调若被多次写出复用，需自行保证线程安全。</p>
 *
 * @author huitoukest
 */
public final class SoapMultipartBody extends RequestBody {

    private final MimeMultipartWriter writer;
    private final String contentType;
    private final ProgressListener progressListener;

    /**
     * 构造流式 MIME 请求体。
     *
     * @param writer           MIME 写出器
     * @param contentType      完整 {@code multipart/related} Content-Type（含 start-info）
     * @param progressListener 上传进度回调，可为 null
     */
    public SoapMultipartBody(MimeMultipartWriter writer, String contentType, ProgressListener progressListener) {
        if (writer == null) {
            throw new IllegalArgumentException("writer must not be null");
        }
        this.writer = writer;
        this.contentType = contentType;
        this.progressListener = progressListener;
    }

    /** @return 底层 MIME 写出器（含 boundary、start、根部件与附件） */
    public MimeMultipartWriter getWriter() {
        return writer;
    }

    /** @return 精确 Content-Length，未知/不可重复时为 -1（chunked） */
    @Override
    public long getContentLength() {
        return writer.getContentLength();
    }

    /** @return 所有附件长度已知且可重复读取时才为 true */
    @Override
    public boolean isRepeatable() {
        return writer.isRepeatable();
    }

    /** @return 完整 multipart/related Content-Type（含 start-info） */
    @Override
    public String getContentType() {
        return contentType;
    }

    /** 流式写出 MIME 消息并按写出字节触发进度回调；不关闭 out */
    @Override
    public void writeTo(OutputStream out) throws IOException {
        writer.writeTo(out, progressListener);
    }
}
