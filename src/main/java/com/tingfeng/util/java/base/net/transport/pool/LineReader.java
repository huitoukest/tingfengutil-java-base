package com.tingfeng.util.java.base.net.transport.pool;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * HTTP 行读取器：按 ISO-8859-1 读取一行，支持 CRLF 与裸 LF，限制单行长度。
 *
 * @author huitoukest
 */
final class LineReader {

    /** 单行最大字节数：64KB */
    static final int MAX_LINE_BYTES = 64 * 1024;

    private final InputStream in;
    private final int maxLineBytes;
    /** 已从底层流读取的字节数，用于判断响应头阶段是否收到过响应字节 */
    long bytesRead;

    LineReader(InputStream in) {
        this(in, MAX_LINE_BYTES);
    }

    LineReader(InputStream in, int maxLineBytes) {
        this.in = in;
        this.maxLineBytes = maxLineBytes;
    }

    /**
     * 读取一行（不含行尾 CRLF/LF）；流已结束且未读到任何字节时返回 null。
     *
     * @return 行内容或 null
     * @throws IOException 读取失败或行过长
     */
    String readLine() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(128);
        boolean any = false;
        while (true) {
            int b = in.read();
            if (b == -1) {
                break;
            }
            any = true;
            bytesRead++;
            if (b == '\n') {
                break;
            }
            if (b == '\r') {
                int next = in.read();
                if (next != -1) {
                    bytesRead++;
                }
                if (next == '\n') {
                    break;
                }
                append(buffer, '\r');
                if (next != -1) {
                    append(buffer, next);
                }
                continue;
            }
            append(buffer, b);
        }
        return any ? new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1) : null;
    }

    private void append(ByteArrayOutputStream buffer, int b) throws IOException {
        if (buffer.size() >= maxLineBytes) {
            throw new IOException("HTTP line exceeds " + maxLineBytes + " bytes");
        }
        buffer.write(b);
    }
}
