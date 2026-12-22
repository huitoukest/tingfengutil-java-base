package com.tingfeng.util.java.base.net;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * multipart/form-data 请求体（文件/字节/文本 part 流式写出，不整文件装载内存）
 *
 * 所有 part 长度在构建时已知，因此使用固定长度流式发送（性能更好、兼容性更好）。
 *
 * @author huitoukest
 */
public final class MultipartBody extends RequestBody {

    private static final int COPY_BUFFER_SIZE = 8192;

    private final String boundary;
    private final String contentType;
    private final List<Part> parts;
    private final long contentLength;

    private MultipartBody(String boundary, List<Part> parts) {
        this.boundary = boundary;
        this.contentType = "multipart/form-data; boundary=" + boundary;
        this.parts = parts;
        long length = 0;
        for (Part part : parts) {
            length += part.headerBytes().length + part.payloadLength() + 2L; // payload 后 CRLF
        }
        byte[] tail = ("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        length += tail.length;
        this.contentLength = length;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getBoundary() {
        return boundary;
    }

    @Override
    public long getContentLength() {
        return contentLength;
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
        for (Part part : parts) {
            out.write(part.headerBytes());
            part.writePayload(out);
            out.write('\r');
            out.write('\n');
        }
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    }

    public static final class Builder {

        private final List<Part> parts = new ArrayList<Part>();
        private Charset textCharset = StandardCharsets.UTF_8;

        private Builder() {
        }

        public Builder textCharset(Charset charset) {
            if (charset == null) {
                throw new IllegalArgumentException("charset must not be null");
            }
            this.textCharset = charset;
            return this;
        }

        public Builder text(String name, String value) {
            validateName(name);
            String text = value == null ? "" : value;
            byte[] data = text.getBytes(textCharset);
            String header = "--" + BOUNDARY_PLACEHOLDER + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + escape(name) + "\"\r\n"
                    + "Content-Type: text/plain; charset=" + textCharset.name() + "\r\n\r\n";
            parts.add(new BytesPart(header, data));
            return this;
        }

        public Builder bytes(String name, String fileName, String contentType, byte[] data) {
            validateName(name);
            if (data == null) {
                throw new IllegalArgumentException("data must not be null");
            }
            String header = partHeader(name, fileName, contentType);
            parts.add(new BytesPart(header, data));
            return this;
        }

        public Builder file(String name, File file) {
            return file(name, file, "application/octet-stream");
        }

        public Builder file(String name, File file, String contentType) {
            validateName(name);
            if (file == null) {
                throw new IllegalArgumentException("file must not be null");
            }
            String header = partHeader(name, file.getName(), contentType);
            parts.add(new FilePart(header, file));
            return this;
        }

        public MultipartBody build() {
            if (parts.isEmpty()) {
                throw new IllegalArgumentException("multipart body requires at least one part");
            }
            String boundary = "----TingfengHttpBoundary" + UUID.randomUUID().toString().replace("-", "");
            List<Part> resolved = new ArrayList<Part>(parts.size());
            for (Part part : parts) {
                resolved.add(part.withBoundary(boundary));
            }
            return new MultipartBody(boundary, resolved);
        }

        private static final String BOUNDARY_PLACEHOLDER = "{boundary}";

        private static String partHeader(String name, String fileName, String contentType) {
            StringBuilder sb = new StringBuilder();
            sb.append("--").append(BOUNDARY_PLACEHOLDER).append("\r\n");
            sb.append("Content-Disposition: form-data; name=\"").append(escape(name)).append('"');
            if (fileName != null) {
                sb.append("; filename=\"").append(escape(fileName)).append('"');
            }
            sb.append("\r\n");
            if (contentType != null && contentType.length() > 0) {
                sb.append("Content-Type: ").append(contentType).append("\r\n");
            }
            sb.append("\r\n");
            return sb.toString();
        }

        private static String escape(String value) {
            if (value == null) {
                return "";
            }
            return value.replace("\r", "").replace("\n", "").replace("\"", "\\\"");
        }

        private static void validateName(String name) {
            if (name == null || name.length() == 0) {
                throw new IllegalArgumentException("part name must not be null or empty");
            }
        }
    }

    private abstract static class Part {

        protected final String headerTemplate;

        protected Part(String headerTemplate) {
            this.headerTemplate = headerTemplate;
        }

        abstract long payloadLength();

        abstract void writePayload(OutputStream out) throws IOException;

        Part withBoundary(String boundary) {
            return rebuild(headerTemplate.replace(Builder.BOUNDARY_PLACEHOLDER, boundary));
        }

        abstract Part rebuild(String header);

        byte[] headerBytes() {
            return headerTemplate.getBytes(StandardCharsets.UTF_8);
        }
    }

    private static final class BytesPart extends Part {

        private final byte[] data;

        private BytesPart(String headerTemplate, byte[] data) {
            super(headerTemplate);
            this.data = data;
        }

        @Override
        long payloadLength() {
            return data.length;
        }

        @Override
        void writePayload(OutputStream out) throws IOException {
            out.write(data);
        }

        @Override
        Part rebuild(String header) {
            return new BytesPart(header, data);
        }
    }

    private static final class FilePart extends Part {

        private final File file;

        private FilePart(String headerTemplate, File file) {
            super(headerTemplate);
            this.file = file;
        }

        @Override
        long payloadLength() {
            return file.length();
        }

        @Override
        void writePayload(OutputStream out) throws IOException {
            InputStream in = new FileInputStream(file);
            try {
                byte[] buffer = new byte[COPY_BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            } finally {
                in.close();
            }
        }

        @Override
        Part rebuild(String header) {
            return new FilePart(header, file);
        }
    }
}
