package com.tingfeng.util.java.base.net.transport.pool;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * 池中一条已建立的 HTTP/1.1 连接。
 *
 * 输入流持久绑定在连接上（避免 BufferedInputStream 预读跨响应丢失字节）；
 * lastUsedNanos/inUse/closed 由 PooledSocketTransport 的池锁保护。
 *
 * @author huitoukest
 */
final class PooledConnection {

    final PoolKey key;
    final Socket socket;
    final InputStream rawIn;
    final OutputStream rawOut;
    final BufferedInputStream bufferedIn;
    long lastUsedNanos;
    boolean inUse;
    boolean closed;

    PooledConnection(PoolKey key, Socket socket, int ioBufferSize) throws IOException {
        this.key = key;
        this.socket = socket;
        this.rawIn = socket.getInputStream();
        this.rawOut = socket.getOutputStream();
        this.bufferedIn = new BufferedInputStream(rawIn, Math.max(1024, ioBufferSize));
        this.lastUsedNanos = System.nanoTime();
        this.inUse = true;
    }

    void setReadTimeout(int readTimeoutMillis) throws IOException {
        socket.setSoTimeout(readTimeoutMillis);
    }
}
