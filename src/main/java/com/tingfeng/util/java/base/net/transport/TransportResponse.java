package com.tingfeng.util.java.base.net.transport;

import com.tingfeng.util.java.base.net.HttpHeaders;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/**
 * 单跳传输响应（状态行/响应头 + 原始响应流，不做解压与格式解析）
 *
 * @author huitoukest
 */
public final class TransportResponse implements Closeable {

    private final int status;
    private final HttpHeaders headers;
    private final InputStream body;

    public TransportResponse(int status, HttpHeaders headers, InputStream body) {
        this.status = status;
        this.headers = headers == null ? HttpHeaders.empty() : headers;
        this.body = body;
    }

    public int getStatus() {
        return status;
    }

    public HttpHeaders getHeaders() {
        return headers;
    }

    public InputStream getBody() {
        return body;
    }

    @Override
    public void close() {
        if (body != null) {
            try {
                body.close();
            } catch (IOException ignored) {
                // 关闭阶段静默，释放连接优先
            }
        }
    }
}
