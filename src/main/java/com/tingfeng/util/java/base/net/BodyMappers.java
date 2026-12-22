package com.tingfeng.util.java.base.net;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 常用 BodyMapper 快捷实现（JSON 等业务格式不内置，由使用方自行传入 mapper）
 *
 * @author huitoukest
 */
public final class BodyMappers {

    private static final int BUFFER_SIZE = 8192;

    private BodyMappers() {
    }

    public static BodyMapper<byte[]> bytes() {
        return new BodyMapper<byte[]>() {
            @Override
            public byte[] map(ResponseMeta meta, InputStream body) throws IOException {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = body.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                return out.toByteArray();
            }
        };
    }

    public static BodyMapper<String> string() {
        return new BodyMapper<String>() {
            @Override
            public String map(ResponseMeta meta, InputStream body) throws IOException {
                Charset charset = meta.getCharset() == null ? StandardCharsets.UTF_8 : meta.getCharset();
                return readString(body, charset);
            }
        };
    }

    public static BodyMapper<String> string(final Charset charset) {
        if (charset == null) {
            throw new IllegalArgumentException("charset must not be null");
        }
        return new BodyMapper<String>() {
            @Override
            public String map(ResponseMeta meta, InputStream body) throws IOException {
                return readString(body, charset);
            }
        };
    }

    /**
     * 流式写入目标文件（覆盖已有文件），返回目标路径
     */
    public static BodyMapper<Path> toFile(final Path target) {
        return toFile(target, null);
    }

    public static BodyMapper<Path> toFile(final Path target, final ProgressListener listener) {
        if (target == null) {
            throw new IllegalArgumentException("target must not be null");
        }
        return new BodyMapper<Path>() {
            @Override
            public Path map(ResponseMeta meta, InputStream body) throws IOException {
                Path parent = target.toAbsolutePath().getParent();
                if (parent != null && !Files.exists(parent)) {
                    Files.createDirectories(parent);
                }
                long total = -1;
                String contentLength = meta.getHeader("Content-Length");
                if (contentLength != null) {
                    try {
                        total = Long.parseLong(contentLength.trim());
                    } catch (NumberFormatException ignored) {
                        total = -1;
                    }
                }
                long transferred = 0;
                InputStream in = body;
                OutputStream out = new FileOutputStream(target.toFile());
                try {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        transferred += read;
                        if (listener != null) {
                            listener.onProgress(transferred, total);
                        }
                    }
                    out.flush();
                } finally {
                    try {
                        out.close();
                    } catch (IOException ignored) {
                        // ignore
                    }
                }
                return target;
            }
        };
    }

    private static String readString(InputStream body, Charset charset) throws IOException {
        Reader reader = new InputStreamReader(body, charset);
        try {
            StringBuilder sb = new StringBuilder();
            char[] buffer = new char[BUFFER_SIZE];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                sb.append(buffer, 0, read);
            }
            return sb.toString();
        } finally {
            // 核心外层会关闭 InputStream，这里关闭 Reader 以释放解码器
            try {
                reader.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }
}
