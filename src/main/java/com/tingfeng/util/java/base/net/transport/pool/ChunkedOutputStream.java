package com.tingfeng.util.java.base.net.transport.pool;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * HTTP/1.1 chunked 请求体输出流，不关闭底层输出流。
 *
 * @author huitoukest
 */
final class ChunkedOutputStream extends OutputStream {

    private static final int CHUNK_SIZE = 8192;

    private final OutputStream out;
    private final byte[] buffer = new byte[CHUNK_SIZE];
    private int count;
    private boolean closed;

    ChunkedOutputStream(OutputStream out) {
        this.out = out;
    }

    @Override
    public void write(int b) throws IOException {
        ensureOpen();
        buffer[count++] = (byte) b;
        if (count == buffer.length) {
            flushChunk();
        }
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        ensureOpen();
        if (b == null) {
            throw new NullPointerException();
        }
        if (off < 0 || len < 0 || off + len > b.length) {
            throw new IndexOutOfBoundsException();
        }
        while (len > 0) {
            int space = buffer.length - count;
            int take = Math.min(space, len);
            System.arraycopy(b, off, buffer, count, take);
            count += take;
            off += take;
            len -= take;
            if (count == buffer.length) {
                flushChunk();
            }
        }
    }

    @Override
    public void flush() throws IOException {
        ensureOpen();
        flushChunk();
        out.flush();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        flushChunk();
        out.write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("chunked output stream already closed");
        }
    }

    private void flushChunk() throws IOException {
        if (count == 0) {
            return;
        }
        byte[] header = (Integer.toHexString(count) + "\r\n").getBytes(StandardCharsets.ISO_8859_1);
        out.write(header);
        out.write(buffer, 0, count);
        out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
        count = 0;
    }
}
