package com.tingfeng.util.java.base.net.body;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 默认响应体存储实现：边读边累计，未超过内存阈值时存入内存，超过阈值时溢写唯一临时文件。
 *
 * <p>与 HttpResponse 原有的缓冲算法一致；不关闭传入的源流；读写失败时清理已创建的临时文件并重新抛出异常。</p>
 *
 * @author huitoukest
 */
public final class DefaultBodyStore implements BodyStore {

    /** 单例实例，无状态可共享 */
    public static final DefaultBodyStore INSTANCE = new DefaultBodyStore();

    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final long MAX_INITIAL_MEMORY_CAPACITY = 64L * 1024L;

    private DefaultBodyStore() {
    }

    @Override
    public StoredBody store(InputStream source, BodyStoreContext context) throws IOException {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        long maxMemorySize = context.getMaxMemorySize();
        int ioBufferSize = Math.max(1, context.getIoBufferSize());
        byte[] buffer = new byte[ioBufferSize];

        ByteArrayOutputStream memory = null;
        OutputStream fileOut = null;
        Path tempFile = null;
        long total = 0;
        boolean success = false;
        try {
            int read;
            while ((read = source.read(buffer)) != -1) {
                if (read == 0) {
                    continue;
                }
                if (fileOut == null) {
                    if (read <= maxMemorySize - total) {
                        if (memory == null) {
                            int initial = (int) Math.min(Math.min(maxMemorySize,
                                    MAX_INITIAL_MEMORY_CAPACITY), Integer.MAX_VALUE - 8L);
                            memory = new ByteArrayOutputStream(Math.max(0, initial));
                        }
                        memory.write(buffer, 0, read);
                    } else {
                        tempFile = createTempFile(context.getTempDirectory());
                        fileOut = new BufferedOutputStream(Files.newOutputStream(tempFile), ioBufferSize);
                        if (memory != null) {
                            memory.writeTo(fileOut);
                            memory = null;
                        }
                        fileOut.write(buffer, 0, read);
                    }
                } else {
                    fileOut.write(buffer, 0, read);
                }
                total += read;
            }
            if (fileOut != null) {
                fileOut.close();
                fileOut = null;
            }
            if (tempFile == null) {
                byte[] bytes = memory == null ? EMPTY_BYTES : memory.toByteArray();
                success = true;
                return new MemoryStoredBody(bytes);
            }
            success = true;
            return new FileStoredBody(tempFile, total, ioBufferSize);
        } finally {
            if (!success) {
                closeQuietly(fileOut);
                deleteIfExistsQuietly(tempFile);
            }
        }
    }

    /**
     * 创建唯一临时文件；目录不存在时自动创建，路径已存在但不是目录时抛 IOException。
     *
     * @param dir 临时目录
     * @return 新建的临时文件路径
     * @throws IOException 目录创建或临时文件创建失败
     */
    private static Path createTempFile(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
        }
        if (!Files.isDirectory(dir)) {
            throw new IOException("temp path is not a directory: " + dir);
        }
        return Files.createTempFile(dir, "tingfeng-http-", ".tmp");
    }

    private static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // 异常清理阶段不覆盖原始异常
            }
        }
    }

    private static void deleteIfExistsQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // best effort cleanup
            }
        }
    }

    /**
     * 内存响应体实现，可重复打开读取流。
     */
    private static final class MemoryStoredBody implements StoredBody {

        private final byte[] bytes;

        private MemoryStoredBody(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public boolean isFileBacked() {
            return false;
        }

        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void close() {
            // 内存实现无需释放资源
        }
    }

    /**
     * 临时文件响应体实现，可重复打开读取流直到 {@link #close()}。
     */
    private static final class FileStoredBody implements StoredBody {

        private final Path file;
        private final long size;
        private final int ioBufferSize;
        private boolean closed;

        private FileStoredBody(Path file, long size, int ioBufferSize) {
            this.file = file;
            this.size = size;
            this.ioBufferSize = ioBufferSize;
        }

        @Override
        public long getSize() {
            return size;
        }

        @Override
        public boolean isFileBacked() {
            return true;
        }

        @Override
        public synchronized InputStream openStream() throws IOException {
            if (closed) {
                throw new IOException("stored body is closed");
            }
            return new BufferedInputStream(new FileInputStream(file.toFile()), ioBufferSize);
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            deleteIfExistsQuietly(file);
        }
    }
}
