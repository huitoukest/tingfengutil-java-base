package com.tingfeng.util.java.base.net.sse;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * SSE 文本协议增量解析器（按 WHATWG EventSource 规范处理字段与分发规则）
 *
 * 支持 {@code \r\n}、{@code \n}、{@code \r} 行结束符（含跨读取块边界）、UTF-8 BOM 跳过、
 * 多行 data 拼接、event/id/retry/comment 字段、空行分发、未知字段忽略；
 * 可复用于多次解析，解析状态仅存在于单次调用中。传入的 Reader/InputStream 由调用方负责关闭。
 *
 * @author huitoukest
 */
public class SseParser {

    private static final int BUFFER_SIZE = 4096;
    private static final char BOM = '\uFEFF';

    public SseParser() {
    }

    /**
     * 从字符流增量解析 SSE 事件
     *
     * @param reader   输入字符流（不主动关闭）
     * @param callback 事件回调
     * @return 解析结果
     * @throws IOException 读取或回调抛出 IO 异常时直接向上传播
     */
    public SseResult parse(Reader reader, SseCallback callback) throws IOException {
        if (reader == null) {
            throw new IllegalArgumentException("reader must not be null");
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback must not be null");
        }
        CharSource source = new CharSource(reader);
        State state = new State();
        StringBuilder line = new StringBuilder();
        boolean firstChar = true;

        while (true) {
            int ch = source.next();
            if (ch == -1) {
                if (line.length() > 0 && !handleLine(line.toString(), state, callback)) {
                    return state.result();
                }
                // EOF 时若仍有未分发的非空 data，按空行相同的规则派发一次
                dispatch(state, callback);
                if (!state.stoppedEarly) {
                    callback.onComplete();
                }
                return state.result();
            }
            if (firstChar) {
                firstChar = false;
                if (ch == BOM) {
                    continue;
                }
            }
            if (ch == '\r' || ch == '\n') {
                if (ch == '\r') {
                    int next = source.next();
                    if (next != '\n' && next != -1) {
                        source.pushBack(next);
                    }
                }
                if (!handleLine(line.toString(), state, callback)) {
                    return state.result();
                }
                line.setLength(0);
            } else {
                line.append((char) ch);
            }
        }
    }

    /**
     * 从字节流增量解析 SSE 事件
     *
     * @param in       输入字节流（不主动关闭）
     * @param charset  字符集，为 null 时使用 UTF-8
     * @param callback 事件回调
     * @return 解析结果
     * @throws IOException 读取或回调抛出 IO 异常时直接向上传播
     */
    public SseResult parse(InputStream in, Charset charset, SseCallback callback) throws IOException {
        if (in == null) {
            throw new IllegalArgumentException("in must not be null");
        }
        Charset cs = charset == null ? StandardCharsets.UTF_8 : charset;
        return parse(new InputStreamReader(in, cs), callback);
    }

    /**
     * 处理一行文本，返回是否继续解析
     */
    private boolean handleLine(String line, State state, SseCallback callback) throws IOException {
        if (line.isEmpty()) {
            return dispatch(state, callback);
        }
        if (line.charAt(0) == ':') {
            callback.onComment(stripOneLeadingSpace(line.substring(1)));
            return true;
        }
        int colon = line.indexOf(':');
        String field = colon < 0 ? line : line.substring(0, colon);
        String value = colon < 0 ? "" : stripOneLeadingSpace(line.substring(colon + 1));
        if ("event".equals(field)) {
            state.eventType = value;
        } else if ("data".equals(field)) {
            state.data.append(value).append('\n');
        } else if ("id".equals(field)) {
            if (value.indexOf('\0') < 0) {
                state.id = value;
            }
        } else if ("retry".equals(field)) {
            Long retry = parseRetry(value);
            if (retry != null) {
                state.retry = retry;
            }
        }
        return true;
    }

    /**
     * 空行或 EOF 时按累积字段分发事件；返回 false 表示回调要求停止
     */
    private boolean dispatch(State state, SseCallback callback) throws IOException {
        if (state.data.length() == 0) {
            state.eventType = null;
            return true;
        }
        // 每行 data 后追加了 '\n'，去掉末尾分隔符即为多行 data 用 '\n' 拼接的结果
        String data = state.data.substring(0, state.data.length() - 1);
        state.data.setLength(0);
        String eventType = state.eventType;
        state.eventType = null;
        if (data.isEmpty()) {
            return true;
        }
        SseEvent event = new SseEvent(eventType, data, state.id, state.retry);
        state.lastEventId = state.id;
        state.eventCount++;
        if (!callback.onEvent(event)) {
            state.stoppedEarly = true;
            return false;
        }
        return true;
    }

    /**
     * 仅全 ASCII 数字才视为合法重连时间；超大数字钳制到 Long.MAX_VALUE
     */
    private static Long parseRetry(String value) {
        if (value.isEmpty()) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return Long.valueOf(Long.MAX_VALUE);
        }
    }

    private static String stripOneLeadingSpace(String value) {
        return value.startsWith(" ") ? value.substring(1) : value;
    }

    /**
     * 单次解析的可变状态
     */
    private static final class State {
        final StringBuilder data = new StringBuilder();
        String eventType;
        String id;
        Long retry;
        long eventCount;
        String lastEventId;
        boolean stoppedEarly;

        SseResult result() {
            return new SseResult(eventCount, stoppedEarly, lastEventId);
        }
    }

    /**
     * 带单字符回退的缓冲字符源，保证 \r\n 跨读取块边界时仍识别为单个换行
     */
    private static final class CharSource {
        private final Reader reader;
        private final char[] buffer = new char[BUFFER_SIZE];
        private int pos;
        private int len;
        private int pushed = -1;

        CharSource(Reader reader) {
            this.reader = reader;
        }

        int next() throws IOException {
            if (pushed != -1) {
                int ch = pushed;
                pushed = -1;
                return ch;
            }
            while (pos >= len) {
                len = reader.read(buffer);
                pos = 0;
                if (len == -1) {
                    return -1;
                }
            }
            return buffer[pos++];
        }

        void pushBack(int ch) {
            this.pushed = ch;
        }
    }
}
