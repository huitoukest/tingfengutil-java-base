package com.tingfeng.util.java.base.net;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 请求体缓存器：将任意 {@link RequestBody} 捕获到内存或临时文件，生成可多次写出的重放体。
 *
 * 捕获时仅调用一次 {@code source.writeTo}，之后的重放完全使用捕获副本，
 * 不会再次触碰原始请求体（包括其可能持有的InputStream）。
 * 返回的请求体同时实现 {@link Closeable}，调用方应在请求结束后调用 close() 删除临时文件。
 *
 * @author huitoukest
 */
public final class RequestSpooler {

    private static final int MAX_MEMORY_CHUNK = 64 * 1024;
    private static final String TEMP_FILE_PREFIX = "tingfeng-http-req-";
    private static final String TEMP_FILE_SUFFIX = ".tmp";

    private RequestSpooler() {
    }

    /**
     * 捕获请求体内容并返回可重复写出的请求体。
     *
     * 内容不超过 {@code spoolConfig.getMaxMemorySize()} 时保存在内存（0 表示始终落临时文件），
     * 超出时溢写到唯一临时文件；捕获失败时清理已创建的临时文件。
     *
     * @param source      原始请求体，不能为 null
     * @param spoolConfig 缓存配置，不能为 null
     * @param bufferConfig 缓冲配置（提供 ioBufferSize 与默认临时目录），不能为 null
     * @return 可重放的请求体，实现 {@link Closeable}，需由调用方释放
     * @throws IOException 捕获或临时文件操作失败
     */
    public static RequestBody spool(RequestBody source, RequestSpoolConfig spoolConfig,
                                    HttpBufferConfig bufferConfig) throws IOException {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        if (spoolConfig == null) {
            throw new IllegalArgumentException("spoolConfig must not be null");
        }
        if (bufferConfig == null) {
            throw new IllegalArgumentException("bufferConfig must not be null");
        }
        Path tempDirectory = spoolConfig.getTempDirectory() != null
                ? spoolConfig.getTempDirectory() : bufferConfig.getTempDirectory();
        if (tempDirectory == null) {
            String property = System.getProperty("java.io.tmpdir");
            tempDirectory = (property == null || property.trim().isEmpty())
                    ? Paths.get(".") : Paths.get(property);
        }
        if (!Files.exists(tempDirectory)) {
            Files.createDirectories(tempDirectory);
        }
        if (!Files.isDirectory(tempDirectory)) {
            throw new IOException("temp path is not a directory: " + tempDirectory);
        }
        int bufferSize = Math.max(1, bufferConfig.getIoBufferSize());
        CaptureOutputStream capture = new CaptureOutputStream(
                spoolConfig.getMaxMemorySize(), bufferSize, tempDirectory);
        boolean success = false;
        try {
            source.writeTo(capture);
            RequestBody result = capture.toRequestBody(source.getContentType());
            success = true;
            return result;
        } finally {
            if (!success) {
                capture.abort();
            }
        }
    }

    /**
     * 捕获阶段的写出流：先在内存中累积，超过阈值时创建临时文件并写入前缀与后续内容。
     */
    private static final class CaptureOutputStream extends OutputStream {

        private final long maxMemorySize;
        private final int bufferSize;
        private final Path tempDirectory;
        private ByteArrayOutputStream memory;
        private OutputStream fileOut;
        private Path tempFile;
        private long total;

        private CaptureOutputStream(long maxMemorySize, int bufferSize, Path tempDirectory) {
            this.maxMemorySize = maxMemorySize;
            this.bufferSize = bufferSize;
            this.tempDirectory = tempDirectory;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (b == null) {
                throw new NullPointerException("b");
            }
            if (off < 0 || len < 0 || off > b.length - len) {
                throw new IndexOutOfBoundsException();
            }
            if (len == 0) {
                return;
            }
            if (fileOut == null) {
                if (len <= maxMemorySize - total) {
                    if (memory == null) {
                        memory = new ByteArrayOutputStream(initialCapacity());
                    }
                    memory.write(b, off, len);
                    total += len;
                    return;
                }
                spill();
            }
            fileOut.write(b, off, len);
            total += len;
        }

        /**
         * 源请求体可能关闭传入的输出流；此处由 spool 统一关闭，避免提前关闭文件流。
         */
        @Override
        public void close() {
            // no-op
        }

        private int initialCapacity() {
            long bounded = Math.min(Math.min(maxMemorySize, MAX_MEMORY_CHUNK), Integer.MAX_VALUE - 8L);
            return (int) Math.max(0L, bounded);
        }

        private void spill() throws IOException {
            tempFile = Files.createTempFile(tempDirectory, TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX);
            fileOut = new BufferedOutputStream(Files.newOutputStream(tempFile), bufferSize);
            if (memory != null) {
                memory.writeTo(fileOut);
                memory = null;
            }
        }

        private RequestBody toRequestBody(String contentType) throws IOException {
            if (fileOut != null) {
                fileOut.close();
                fileOut = null;
            }
            if (tempFile == null) {
                byte[] data = memory == null ? new byte[0] : memory.toByteArray();
                memory = null;
                return new SpooledBody(data, null, data.length, contentType, bufferSize);
            }
            long length = Files.size(tempFile);
            return new SpooledBody(null, tempFile, length, contentType, bufferSize);
        }

        private void abort() {
            closeQuietly(fileOut);
            fileOut = null;
            memory = null;
            if (tempFile != null) {
                deleteQuietly(tempFile);
                tempFile = null;
            }
        }
    }

    /**
     * 可重放的请求体实现；close 幂等删除临时文件，关闭后不可再写出。
     */
    private static final class SpooledBody extends RequestBody implements Closeable {

        private byte[] data;
        private Path tempFile;
        private final long contentLength;
        private final String contentType;
        private final int bufferSize;
        private boolean closed;

        private SpooledBody(byte[] data, Path tempFile, long contentLength,
                            String contentType, int bufferSize) {
            this.data = data;
            this.tempFile = tempFile;
            this.contentLength = contentLength;
            this.contentType = contentType;
            this.bufferSize = bufferSize;
        }

        @Override
        public long getContentLength() {
            return contentLength;
        }

        @Override
        public boolean isRepeatable() {
            return !closed;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            if (closed) {
                throw new IOException("spooled request body is closed");
            }
            if (data != null) {
                out.write(data);
                return;
            }
            if (tempFile == null) {
                return;
            }
            InputStream in = new FileInputStream(tempFile.toFile());
            try {
                byte[] buffer = new byte[Math.max(1, bufferSize)];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            } finally {
                in.close();
            }
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            data = null;
            Path file = tempFile;
            tempFile = null;
            if (file != null) {
                deleteQuietly(file);
            }
        }

        @Override
        public String toString() {
            return "SpooledBody{contentLength=" + contentLength
                    + ", tempFile=" + tempFile
                    + ", closed=" + closed + '}';
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // 清理阶段忽略关闭失败
            }
        }
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // 清理阶段忽略删除失败
            }
        }
    }
}
