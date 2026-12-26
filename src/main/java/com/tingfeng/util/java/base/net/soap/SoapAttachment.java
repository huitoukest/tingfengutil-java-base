package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.body.StoredBody;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 附件模型（请求 MTOM 附件与响应附件共用，字段不可变）。
 *
 * <p>核心不依赖 {@code javax.activation}；内容来源可为 {@code byte[]}、{@link File}、{@link Path}、
 * 一次性 {@link InputStream} 或可重复读取的 {@code StoredBody}。构造本身不校验大小，
 * 实际编解码时由 {@link SoapAttachmentLimits} 约束部件数量与字节数（超限抛 {@link SoapException}）。</p>
 *
 * <p>所有权与关闭：请求附件由调用方持有；一次性流由调用方负责关闭，{@link #close()} 不会关闭它。
 * 响应附件可能绑定内部清理资源（{@code StoredBody}/临时文件），由 {@link SoapResponse#close()} 统一释放。</p>
 *
 * <p>{@code contentType} 为 null 或空串时归一化为 {@link #DEFAULT_CONTENT_TYPE}；
 * {@code contentId} 可在构建 {@link SoapCall} 时自动补全并按 {@link #normalizeContentId(String)} 归一化。</p>
 *
 * @author huitoukest
 */
public final class SoapAttachment implements Closeable {

    /**
     * 未指定 Content-Type 时的默认值。
     */
    public static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    private final String contentId;
    private final String contentType;
    private final String fileName;
    private final byte[] bytes;
    private final File file;
    private final Path path;
    private final InputStream stream;
    private final StoredBody storedBody;
    private final long size;
    private final Closeable cleanup;

    private SoapAttachment(String contentId, String contentType, String fileName, byte[] bytes, File file,
                           Path path, InputStream stream, StoredBody storedBody, long size, Closeable cleanup) {
        this.contentId = contentId;
        this.contentType = contentType == null || contentType.length() == 0
                ? DEFAULT_CONTENT_TYPE : contentType;
        this.fileName = fileName;
        this.bytes = bytes;
        this.file = file;
        this.path = path;
        this.stream = stream;
        this.storedBody = storedBody;
        this.size = size;
        this.cleanup = cleanup;
    }

    /**
     * 以 {@code byte[]} 构造可重复读取的附件，Content-Type 取 {@link #DEFAULT_CONTENT_TYPE}。
     *
     * @throws IllegalArgumentException {@code data} 为 null
     */
    public static SoapAttachment fromBytes(byte[] data) {
        return fromBytes(data, DEFAULT_CONTENT_TYPE);
    }

    /**
     * 以 {@code byte[]} 构造可重复读取的附件，大小取数组长度。
     *
     * @param contentType 为 null 或空串时使用 {@link #DEFAULT_CONTENT_TYPE}
     * @throws IllegalArgumentException {@code data} 为 null
     */
    public static SoapAttachment fromBytes(byte[] data, String contentType) {
        if (data == null) {
            throw new IllegalArgumentException("data must not be null");
        }
        return new SoapAttachment(null, contentType, null, data, null, null, null, null, data.length, null);
    }

    /**
     * 以 {@code byte[]} 构造带 Content-ID 的附件；{@code contentId} 可带尖括号或 {@code cid:} 前缀。
     */
    public static SoapAttachment fromBytes(String contentId, String contentType, byte[] data) {
        return fromBytes(data, contentType).withContentId(contentId);
    }

    /**
     * 以文件构造可重复读取的附件，Content-Type 取 {@link #DEFAULT_CONTENT_TYPE}。
     *
     * @throws IllegalArgumentException {@code file} 为 null
     */
    public static SoapAttachment fromFile(File file) {
        return fromFile(file, DEFAULT_CONTENT_TYPE);
    }

    /**
     * 以文件构造可重复读取的附件，文件名取 {@link File#getName()}，大小取 {@link File#length()}。
     *
     * @param contentType 为 null 或空串时使用 {@link #DEFAULT_CONTENT_TYPE}
     * @throws IllegalArgumentException {@code file} 为 null
     */
    public static SoapAttachment fromFile(File file, String contentType) {
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        return new SoapAttachment(null, contentType, file.getName(), null, file, null, null, null,
                file.length(), null);
    }

    /**
     * 以文件构造带 Content-ID 的附件；{@code contentId} 可带尖括号或 {@code cid:} 前缀。
     */
    public static SoapAttachment fromFile(String contentId, String contentType, File file) {
        return fromFile(file, contentType).withContentId(contentId);
    }

    /**
     * 以路径构造可重复读取的附件，Content-Type 取 {@link #DEFAULT_CONTENT_TYPE}。
     *
     * @throws IllegalArgumentException {@code path} 为 null
     */
    public static SoapAttachment fromPath(Path path) {
        return fromPath(path, DEFAULT_CONTENT_TYPE);
    }

    /**
     * 以路径构造可重复读取的附件；文件名取末段路径，大小无法获取时按 {@code -1} 处理。
     *
     * @param contentType 为 null 或空串时使用 {@link #DEFAULT_CONTENT_TYPE}
     * @throws IllegalArgumentException {@code path} 为 null
     */
    public static SoapAttachment fromPath(Path path, String contentType) {
        if (path == null) {
            throw new IllegalArgumentException("path must not be null");
        }
        long length = -1L;
        try {
            length = Files.size(path);
        } catch (IOException ignored) {
            // 长度未知时按 -1 处理，流式写出会自动适配合适的传输方式
        }
        String name = path.getFileName() == null ? null : path.getFileName().toString();
        return new SoapAttachment(null, contentType, name, null, null, path, null, null, length, null);
    }

    /**
     * 以一次性流构造不可重复读取的附件，Content-Type 取 {@link #DEFAULT_CONTENT_TYPE}。
     *
     * <p>调用方持有该流的所有权；{@code contentLength} 未知时可传 {@code -1}。</p>
     *
     * @throws IllegalArgumentException {@code in} 为 null
     */
    public static SoapAttachment fromStream(InputStream in, long contentLength) {
        return fromStream(in, contentLength, DEFAULT_CONTENT_TYPE);
    }

    /**
     * 以一次性流构造不可重复读取的附件，含 {@code SoapCall} 时仅能执行一次。
     *
     * <p>调用方负责关闭 {@code in}，{@link #close()} 不会关闭它；{@code contentLength} 未知时可传 {@code -1}。</p>
     *
     * @param contentType 为 null 或空串时使用 {@link #DEFAULT_CONTENT_TYPE}
     * @throws IllegalArgumentException {@code in} 为 null
     */
    public static SoapAttachment fromStream(InputStream in, long contentLength, String contentType) {
        if (in == null) {
            throw new IllegalArgumentException("in must not be null");
        }
        return new SoapAttachment(null, contentType, null, null, null, null, in, null, contentLength, null);
    }

    /**
     * 从可重复读取的 {@code StoredBody} 构造附件（响应 MTOM 解析复用 net.body 内存/临时文件存储）。
     *
     * <p>附件持有 {@code body} 的所有权，{@link #close()} 会释放其临时文件。</p>
     */
    public static SoapAttachment fromStoredBody(String contentId, String contentType, String fileName,
                                                StoredBody body) {
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        return new SoapAttachment(contentId, contentType, fileName, null, null, null, null, body,
                body.getSize(), body);
    }

    /**
     * 归一化 Content-ID：去掉尖括号与不区分大小写的 {@code cid:} 前缀，并 trim；null/空返回 null。
     */
    public static String normalizeContentId(String contentId) {
        if (contentId == null) {
            return null;
        }
        String id = contentId.trim();
        if (id.startsWith("<") && id.endsWith(">") && id.length() >= 2) {
            id = id.substring(1, id.length() - 1).trim();
        }
        if (id.length() >= 4 && id.substring(0, 4).equalsIgnoreCase("cid:")) {
            id = id.substring(4).trim();
        }
        return id.length() == 0 ? null : id;
    }

    /**
     * 返回带新 contentId 的浅副本（不复制底层数据，共享内容来源与清理资源）。
     *
     * <p>contentId 原样保存；构建 {@link SoapCall} 时会由 {@link #normalizeContentId(String)} 归一化并补全。</p>
     */
    public SoapAttachment withContentId(String contentId) {
        return new SoapAttachment(contentId, contentType, fileName, bytes, file, path, stream, storedBody, size,
                cleanup);
    }

    /**
     * 返回带新 contentType 的浅副本；null/空串归一化为 {@link #DEFAULT_CONTENT_TYPE}。
     */
    public SoapAttachment withContentType(String contentType) {
        return new SoapAttachment(contentId, contentType, fileName, bytes, file, path, stream, storedBody, size,
                cleanup);
    }

    /**
     * 返回带新 fileName 的浅副本（不复制底层数据）。
     */
    public SoapAttachment withFileName(String fileName) {
        return new SoapAttachment(contentId, contentType, fileName, bytes, file, path, stream, storedBody, size,
                cleanup);
    }

    /**
     * 绑定内部清理资源（如临时文件清理）并返回浅副本；由拥有者（响应对象）在 {@link SoapResponse#close()} 时关闭。
     */
    public SoapAttachment withCleanup(Closeable cleanup) {
        return new SoapAttachment(contentId, contentType, fileName, bytes, file, path, stream, storedBody, size,
                cleanup);
    }

    /**
     * Content-ID（可能为 null，构建 {@link SoapCall} 时自动生成；原始值可能含尖括号或 {@code cid:}）。
     */
    public String getContentId() {
        return contentId;
    }

    /**
     * 附件 Content-Type；永不为 null 或空串，缺省为 {@link #DEFAULT_CONTENT_TYPE}。
     */
    public String getContentType() {
        return contentType;
    }

    /**
     * 文件名；仅 {@code fromFile}/{@code fromPath} 或显式设置时非 null。
     */
    public String getFileName() {
        return fileName;
    }

    /**
     * 已知字节数；未知返回 {@code -1}。
     */
    public long getSize() {
        return size;
    }

    /**
     * 字节数组内容；非 {@code fromBytes} 构造时为 null。
     */
    public byte[] getBytes() {
        return bytes;
    }

    /**
     * 文件内容；非 {@code fromFile} 构造时为 null。
     */
    public File getFile() {
        return file;
    }

    /**
     * 路径内容；非 {@code fromPath} 构造时为 null。
     */
    public Path getPath() {
        return path;
    }

    /**
     * 一次性输入流；非 {@code fromStream} 构造时为 null，调用方负责关闭。
     */
    public InputStream getStream() {
        return stream;
    }

    /**
     * 是否可重复读取（{@code byte[]}/{@code File}/{@code Path}/{@code StoredBody} 为 true；一次性流为 false）。
     */
    public boolean isRepeatable() {
        return bytes != null || file != null || path != null || storedBody != null;
    }

    /**
     * 打开附件输入流；调用方负责关闭返回的流。一次性流来源会直接返回原流实例（仅可读取一次）。
     *
     * @throws IOException 无内容或打开失败
     */
    public InputStream openStream() throws IOException {
        if (bytes != null) {
            return new java.io.ByteArrayInputStream(bytes);
        }
        if (file != null) {
            return new FileInputStream(file);
        }
        if (path != null) {
            return Files.newInputStream(path);
        }
        if (storedBody != null) {
            return storedBody.openStream();
        }
        if (stream != null) {
            return stream;
        }
        throw new IOException("attachment has no content");
    }

    /**
     * 将附件内容写入 {@code out}（不关闭 {@code out}）；内部打开的可重复流会关闭，调用方提供的一次性流不关闭。
     */
    public void writeTo(OutputStream out) throws IOException {
        InputStream in = openStream();
        try {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } finally {
            if (bytes != null || file != null || path != null || storedBody != null) {
                in.close();
            }
        }
    }

    /**
     * 释放底层资源（StoredBody/内部 cleanup）；不关闭调用方提供的一次性流。
     */
    @Override
    public void close() {
        if (storedBody != null) {
            storedBody.close();
        }
        if (cleanup != null) {
            try {
                cleanup.close();
            } catch (IOException ignored) {
                // best effort
            }
        }
    }
}
