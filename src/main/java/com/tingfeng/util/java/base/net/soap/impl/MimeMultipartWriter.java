package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.ProgressListener;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * MIME {@code multipart/related} 流式写出器（MTOM/XOP 请求体，内部实现）。
 *
 * <p>严格使用 CRLF 分隔边界与头部：{@code --boundary\r\n headers\r\n body\r\n ... --boundary--\r\n}；
 * 边界满足 RFC 2046 bchars（1..200 字符），Content-ID 以 {@code <cid>} 形式写出，
 * CTE 固定为 {@code binary}，文件名写入 {@code Content-Disposition} 并转义引号/反斜杠；
 * 头部字段拒绝 CR/LF 及控制字符以防注入。</p>
 *
 * <p>根部件（SOAP 信封 UTF-8 字节）总是第一个部件，其 Content-ID 由 {@code start} 指向；
 * 附件通过 {@link SoapAttachment#writeTo(OutputStream)} 单遍流式写出，不整体装载内存。
 * 仅当所有附件长度已知、可重复读取且总长度计算不溢出时给出精确 Content-Length 与
 * {@link #isRepeatable() true}；否则 Content-Length 为 -1、不可重放，交由传输层 chunked。</p>
 *
 * <p>进度回调按实际写出字节数单调递增触发，结束时补发最终事件（未知总长时 total 为 -1）。
 * 实例不可变、不持有输出流或共享写状态，可由多线程并发写出（回调需自行保证线程安全）。</p>
 *
 * @author huitoukest
 */
public final class MimeMultipartWriter {

    private static final byte[] CRLF = {'\r', '\n'};

    private final String boundary;
    private final String rootId;
    private final String contentType;
    private final byte[] rootXml;
    private final List<SoapAttachment> attachments;
    private final List<byte[]> partHeaders;
    private final long contentLength;
    private final boolean repeatable;

    /**
     * 构造 MIME 写出器并预计算所有部件头、Content-Length 与可重放性；附件无 Content-ID 时自动生成。
     *
     * @param boundary        MIME 边界（RFC 2046 bchars，自动生成时可使用 {@link #generateBoundary()}）
     * @param rootContentType 根部件 Content-Type（不得为空或含控制字符/CR/LF）
     * @param rootId          根部件 Content-ID（不含尖括号与控制字符）
     * @param rootXml         SOAP 信封 UTF-8 字节
     * @param attachments     附件列表（按发送顺序，可为 null）
     * @throws SoapException boundary/Content-ID/头部非法或信封过大
     */
    public MimeMultipartWriter(String boundary, String rootContentType, String rootId, byte[] rootXml,
                               List<SoapAttachment> attachments) {
        this.boundary = validateBoundary(boundary);
        this.rootId = validateContentId(rootId);
        this.contentType = "multipart/related; type=\"application/xop+xml\"; boundary=" + this.boundary
                + "; start=\"<" + this.rootId + ">\"";
        this.rootXml = rootXml == null ? new byte[0] : rootXml;
        if (this.rootXml.length > Integer.MAX_VALUE) {
            throw new SoapException("SOAP envelope is too large");
        }

        List<SoapAttachment> normalized = new ArrayList<SoapAttachment>();
        List<byte[]> headers = new ArrayList<byte[]>();
        headers.add(buildRootHeaders(rootContentType, this.rootId));
        if (attachments != null) {
            for (SoapAttachment attachment : attachments) {
                if (attachment == null) {
                    throw new SoapException("attachment must not be null");
                }
                String cid = normalizeOrGenerateId(attachment.getContentId());
                normalized.add(cid.equals(attachment.getContentId())
                        ? attachment : attachment.withContentId(cid));
                headers.add(buildPartHeaders(attachment.getContentType(), cid, attachment.getFileName()));
            }
        }
        this.attachments = Collections.unmodifiableList(normalized);
        this.partHeaders = Collections.unmodifiableList(headers);

        boolean allFixed = true;
        long total = 0;
        try {
            for (int i = 0; i < this.partHeaders.size(); i++) {
                long bodyLength = i == 0 ? this.rootXml.length : this.attachments.get(i - 1).getSize();
                if (i > 0 && (bodyLength < 0 || !this.attachments.get(i - 1).isRepeatable())) {
                    allFixed = false;
                    break;
                }
                total = addExact(total, boundaryDelimiterBytes(this.boundary.length()));
                total = addExact(total, this.partHeaders.get(i).length);
                total = addExact(total, bodyLength);
                total = addExact(total, CRLF.length);
            }
            if (allFixed) {
                total = addExact(total, closingDelimiterBytes(this.boundary.length()));
            }
        } catch (ArithmeticException overflow) {
            allFixed = false;
            total = -1L;
        }
        this.contentLength = allFixed ? total : -1L;
        this.repeatable = allFixed;
    }

    /**
     * 生成唯一 MIME 边界（RFC 2046 bchars；UUID 十六进制去除连字符）。
     */
    public static String generateBoundary() {
        return "----=SoapBoundary" + UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 生成唯一根部件 Content-ID。
     */
    public static String generateRootId() {
        return "root-" + UUID.randomUUID().toString().replace("-", "") + "@soap";
    }

    /**
     * 生成唯一附件 Content-ID。
     */
    public static String generateAttachmentId() {
        return "att-" + UUID.randomUUID().toString().replace("-", "") + "@soap";
    }

    /**
     * 完整 {@code multipart/related} Content-Type（含 type/boundary/start；不含 start-info，
     * 由编码层按 SOAP 版本补全）。
     */
    public String getContentType() {
        return contentType;
    }

    /** @return 当前消息的 MIME 边界 */
    public String getBoundary() {
        return boundary;
    }

    /** @return 根部件 Content-ID（不含尖括号） */
    public String getRootId() {
        return rootId;
    }

    /**
     * 精确 Content-Length；存在长度未知或不可重复的附件、或总长度 long 溢出时返回 -1（需 chunked）。
     */
    public long getContentLength() {
        return contentLength;
    }

    /**
     * 是否可重复写出（所有附件长度已知且可重复读取，且长度未溢出）。
     */
    public boolean isRepeatable() {
        return repeatable;
    }

    /**
     * 流式写出完整 MIME 消息，按已写字节数单调递增触发进度回调并补发最终进度事件。
     *
     * @param out      目标输出流（不由本方法关闭）
     * @param listener 进度回调，可为 null
     * @throws IOException 写出失败
     */
    public void writeTo(OutputStream out, ProgressListener listener) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("out must not be null");
        }
        CountingOutputStream counting = new CountingOutputStream(out, listener, contentLength);
        writeBytes(counting, ("--" + boundary + "\r\n").getBytes(StandardCharsets.US_ASCII));
        writePart(counting, 0, rootXml);
        for (int i = 0; i < attachments.size(); i++) {
            writeBytes(counting, ("--" + boundary + "\r\n").getBytes(StandardCharsets.US_ASCII));
            writeBytes(counting, partHeaders.get(i + 1));
            attachments.get(i).writeTo(counting);
            writeBytes(counting, CRLF);
        }
        writeBytes(counting, ("--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        counting.finish();
    }

    private void writePart(OutputStream out, int index, byte[] body) throws IOException {
        writeBytes(out, partHeaders.get(index));
        out.write(body);
        writeBytes(out, CRLF);
    }

    private static void writeBytes(OutputStream out, byte[] bytes) throws IOException {
        out.write(bytes);
    }

    private static long addExact(long a, long b) {
        long sum = a + b;
        if (((a ^ sum) & (b ^ sum)) < 0) {
            throw new ArithmeticException("MIME content length overflow");
        }
        return sum;
    }

    private static long boundaryDelimiterBytes(int boundaryLength) {
        return 2L + boundaryLength + CRLF.length;
    }

    private static long closingDelimiterBytes(int boundaryLength) {
        return 2L + boundaryLength + 2L + CRLF.length;
    }

    private static byte[] buildRootHeaders(String rootContentType, String rootId) {
        String type = rootContentType == null ? "" : rootContentType.trim();
        rejectControlChars(type, "root Content-Type");
        if (type.length() == 0) {
            throw new SoapException("root Content-Type must not be empty");
        }
        StringBuilder sb = new StringBuilder(160);
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Content-Transfer-Encoding: binary\r\n");
        sb.append("Content-ID: <").append(rootId).append(">\r\n");
        sb.append("\r\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] buildPartHeaders(String contentType, String contentId, String fileName) {
        String type = contentType == null || contentType.trim().length() == 0
                ? SoapAttachment.DEFAULT_CONTENT_TYPE : contentType.trim();
        rejectControlChars(type, "attachment Content-Type");
        StringBuilder sb = new StringBuilder(160);
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Content-Transfer-Encoding: binary\r\n");
        sb.append("Content-ID: <").append(contentId).append(">\r\n");
        if (fileName != null && fileName.length() > 0) {
            rejectControlChars(fileName, "attachment fileName");
            sb.append("Content-Disposition: attachment; filename=\"")
                    .append(escapeQuotedString(fileName)).append("\"\r\n");
        }
        sb.append("\r\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 校验 MIME 边界字符串（RFC 2046 bchars，1..200 字符，不含 CR/LF/空白结尾），
     * 同时阻止 CRLF 与非法字符导致的头部/边界注入。
     *
     * @param boundary 待校验的边界
     * @return 原边界字符串
     * @throws SoapException 边界为空、超长或含非法字符
     */
    public static String validateBoundary(String boundary) {
        if (boundary == null || boundary.length() == 0 || boundary.length() > 200) {
            throw new SoapException("invalid MIME boundary");
        }
        for (int i = 0; i < boundary.length(); i++) {
            char c = boundary.charAt(i);
            boolean valid = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || c == '\'' || c == '(' || c == ')' || c == '+' || c == '_' || c == ','
                    || c == '-' || c == '.' || c == '/' || c == ':' || c == '=' || c == '?';
            if (!valid) {
                throw new SoapException("invalid character in MIME boundary: " + (int) c);
            }
        }
        if (boundary.charAt(boundary.length() - 1) == ' ') {
            throw new SoapException("MIME boundary must not end with space");
        }
        return boundary;
    }

    private static String normalizeOrGenerateId(String contentId) {
        String normalized = SoapAttachment.normalizeContentId(contentId);
        if (normalized == null) {
            return generateAttachmentId();
        }
        return validateContentId(normalized);
    }

    private static String validateContentId(String contentId) {
        if (contentId == null || contentId.trim().length() == 0) {
            throw new SoapException("Content-ID must not be empty");
        }
        String id = contentId.trim();
        rejectControlChars(id, "Content-ID");
        if (id.indexOf('<') >= 0 || id.indexOf('>') >= 0) {
            throw new SoapException("invalid character in Content-ID: " + id);
        }
        return id;
    }

    private static void rejectControlChars(String value, String field) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c < 0x20 || c == 0x7f) {
                throw new SoapException("illegal control character in " + field);
            }
        }
    }

    private static String escapeQuotedString(String value) {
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

    /**
     * 输出流计数包装：转发写操作并按实际写出字节累加，保证进度单调递增；
     * finish 补发最终事件（total 未知为 -1 时用已传输字节数）。
     */
    private static final class CountingOutputStream extends OutputStream {

        private final OutputStream delegate;
        private final ProgressListener listener;
        private final long total;
        private long transferred;
        private boolean finished;

        private CountingOutputStream(OutputStream delegate, ProgressListener listener, long total) {
            this.delegate = delegate;
            this.listener = listener;
            this.total = total;
        }

        @Override
        public void write(int b) throws IOException {
            delegate.write(b);
            progress(1);
        }

        @Override
        public void write(byte[] b) throws IOException {
            delegate.write(b);
            progress(b.length);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            delegate.write(b, off, len);
            progress(len);
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }

        private void progress(int count) {
            transferred += count;
            if (listener != null) {
                listener.onProgress(transferred, total);
            }
        }

        private void finish() {
            if (finished) {
                return;
            }
            finished = true;
            if (listener != null) {
                listener.onProgress(total >= 0 ? total : transferred, total);
            }
        }
    }
}
