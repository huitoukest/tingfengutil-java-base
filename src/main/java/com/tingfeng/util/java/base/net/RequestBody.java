package com.tingfeng.util.java.base.net;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * HTTP 请求体抽象
 *
 * 统一封装请求体的长度、可重放性、默认 Content-Type 与写出逻辑，支持 byte[]/String/File/InputStream/form。
 *
 * @author huitoukest
 */
public abstract class RequestBody {

    private static final int COPY_BUFFER_SIZE = 8192;

    /**
     * 请求体字节长度，未知返回 -1
     */
    public abstract long getContentLength();

    /**
     * 是否可重复写出（重定向/重试重放需要）
     */
    public abstract boolean isRepeatable();

    /**
     * 默认 Content-Type，null 表示不设置（请求头显式设置优先）
     */
    public abstract String getContentType();

    /**
     * 写出请求体内容；实现负责自身的输入资源关闭
     */
    public abstract void writeTo(OutputStream out) throws IOException;

    public static RequestBody bytes(byte[] data, String contentType) {
        if (data == null) {
            throw new IllegalArgumentException("data must not be null");
        }
        return new BytesBody(data, contentType);
    }

    public static RequestBody text(String text, Charset charset, String contentType) {
        Charset cs = charset == null ? StandardCharsets.UTF_8 : charset;
        byte[] data = (text == null ? "" : text).getBytes(cs);
        return new BytesBody(data, contentType);
    }

    public static RequestBody file(File file, String contentType) {
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        return new FileBody(file, contentType);
    }

    public static RequestBody file(Path path, String contentType) {
        if (path == null) {
            throw new IllegalArgumentException("path must not be null");
        }
        return new FileBody(path.toFile(), contentType);
    }

    /**
     * 创建流式请求体（不可重放，写完后关闭传入流）
     *
     * @param in            输入流
     * @param contentLength 已知长度，未知传 -1 或负数使用 chunked
     * @param contentType   默认 Content-Type
     */
    public static RequestBody stream(InputStream in, long contentLength, String contentType) {
        if (in == null) {
            throw new IllegalArgumentException("input stream must not be null");
        }
        return new StreamBody(in, contentLength, contentType);
    }

    /**
     * 表单请求体：application/x-www-form-urlencoded
     */
    public static RequestBody form(Map<String, ?> params, Charset charset) {
        Charset cs = charset == null ? StandardCharsets.UTF_8 : charset;
        String encoded = HttpUrlUtils.appendQuery(null, params, cs);
        byte[] data = encoded.getBytes(StandardCharsets.UTF_8);
        return new BytesBody(data, "application/x-www-form-urlencoded; charset=" + cs.name());
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_SIZE];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }

    private static final class BytesBody extends RequestBody {

        private final byte[] data;
        private final String contentType;

        private BytesBody(byte[] data, String contentType) {
            this.data = data;
            this.contentType = contentType;
        }

        @Override
        public long getContentLength() {
            return data.length;
        }

        @Override
        public boolean isRepeatable() {
            return true;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            out.write(data);
        }
    }

    private static final class FileBody extends RequestBody {

        private final File file;
        private final String contentType;

        private FileBody(File file, String contentType) {
            this.file = file;
            this.contentType = contentType;
        }

        @Override
        public long getContentLength() {
            return file.length();
        }

        @Override
        public boolean isRepeatable() {
            return true;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            InputStream in = new FileInputStream(file);
            try {
                copyStream(in, out);
            } finally {
                in.close();
            }
        }
    }

    private static final class StreamBody extends RequestBody {

        private final InputStream in;
        private final long contentLength;
        private final String contentType;
        private boolean written;

        private StreamBody(InputStream in, long contentLength, String contentType) {
            this.in = in;
            this.contentLength = contentLength >= 0 ? contentLength : -1L;
            this.contentType = contentType;
        }

        @Override
        public long getContentLength() {
            return contentLength;
        }

        @Override
        public boolean isRepeatable() {
            return false;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            if (written) {
                throw new IOException("non-repeatable request body has already been written");
            }
            written = true;
            try {
                copyStream(in, out);
            } finally {
                in.close();
            }
        }
    }
}
