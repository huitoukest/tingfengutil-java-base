package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.CacheStorageException;
import com.tingfeng.util.java.base.io.cache.exception.RangeOutOfBoundsException;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * 基于本地普通文件的范围数据源。
 *
 * @author huitoukest
 */
public class FileRangeDataSource implements RangeDataSource {

    private final Path file;
    private final long length;

    /**
     * 创建文件数据源。
     *
     * @param file 本地普通文件路径
     * @throws IOException 文件不存在、不是普通文件或读取长度失败
     */
    public FileRangeDataSource(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        Path absolute = file.toAbsolutePath().normalize();
        if (!Files.exists(absolute) || !Files.isRegularFile(absolute)) {
            throw new FileNotFoundException("文件不存在或不是普通文件: " + absolute);
        }
        this.file = absolute;
        this.length = Files.size(absolute);
    }

    @Override
    public long getTotalLength() {
        return length;
    }

    @Override
    public boolean ensureTotalLength() {
        return true;
    }

    @Override
    public InputStream open(long start, Long endExclusive) throws IOException {
        if (start < 0) {
            throw new IllegalArgumentException("start 不能为负数: " + start);
        }
        if (endExclusive != null && endExclusive < start) {
            throw new IllegalArgumentException("endExclusive 不能小于 start: ["
                    + start + ", " + endExclusive + ")");
        }
        if (length == 0 && start == 0 && endExclusive == null) {
            return new ByteArrayInputStream(new byte[0]);
        }
        if (start >= length) {
            throw new RangeOutOfBoundsException("请求起点越界: start=" + start
                    + ", totalLength=" + length, null, null, start, endExclusive, null, null);
        }
        long effectiveEnd = endExclusive == null ? length : Math.min(endExclusive, length);
        if (effectiveEnd <= start) {
            return new ByteArrayInputStream(new byte[0]);
        }
        RandomAccessFile raf;
        try {
            raf = new RandomAccessFile(file.toFile(), "r");
            raf.seek(start);
        } catch (IOException e) {
            throw new CacheStorageException("打开文件范围失败: " + file + ", ["
                    + start + ", " + effectiveEnd + ")", e, null, start, effectiveEnd, null, null);
        }
        return new BoundedFileStream(raf, start, effectiveEnd);
    }

    @Override
    public void cancel() {
    }

    @Override
    public void abortCurrentRequest() {
    }

    @Override
    public void beginRequest() {
    }

    @Override
    public void close() {
    }

    /**
     * 限定到 [start, endExclusive) 的 RandomAccessFile 读取流。
     */
    private static final class BoundedFileStream extends InputStream {

        private final RandomAccessFile raf;
        private final long end;
        private long pos;
        private boolean closed;

        private BoundedFileStream(RandomAccessFile raf, long start, long end) {
            this.raf = raf;
            this.pos = start;
            this.end = end;
        }

        @Override
        public int read() throws IOException {
            if (closed) {
                throw new IOException("流已关闭");
            }
            if (pos >= end) {
                return -1;
            }
            int value = raf.read();
            if (value >= 0) {
                pos++;
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Objects.requireNonNull(b, "b");
            if (off < 0 || len < 0 || len > b.length - off) {
                throw new IndexOutOfBoundsException();
            }
            if (closed) {
                throw new IOException("流已关闭");
            }
            if (len == 0) {
                return 0;
            }
            if (pos >= end) {
                return -1;
            }
            int want = (int) Math.min(len, end - pos);
            int n = raf.read(b, off, want);
            if (n > 0) {
                pos += n;
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0) {
                return 0;
            }
            if (closed) {
                throw new IOException("流已关闭");
            }
            long skipped = Math.min(n, end - pos);
            if (skipped <= 0) {
                return 0;
            }
            raf.seek(pos + skipped);
            pos += skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            if (closed) {
                throw new IOException("流已关闭");
            }
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, end - pos));
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            raf.close();
        }
    }
}
