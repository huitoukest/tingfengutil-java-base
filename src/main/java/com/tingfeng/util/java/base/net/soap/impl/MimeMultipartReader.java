package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapException;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * MIME {@code multipart/related} 流式解析器（RFC 2046 / RFC 2387 常用子集，内部实现）。
 *
 * <p>按 CRLF 边界（{@code --boundary} / {@code --boundary--}）逐部件顺序解析，
 * 仅维护有界向前查看缓冲，不整体缓冲消息体：支持头部折叠、同名头合并、带引号/转义参数、
 * {@code binary}/{@code 7bit}/{@code 8bit}/{@code base64} Content-Transfer-Encoding
 * （base64 按 4 字节组流式解码，忽略行尾空白并校验填充），其余 CTE 显式拒绝。</p>
 *
 * <p>限制在读取过程中即时执行 {@link SoapAttachmentLimits}：总部件数 {@code maxParts}、
 * 每部件头字节数 {@code maxHeaderBytes}、已解码单部件 {@code maxPartBytes} 与整条消息
 * {@code maxTotalBytes}；非法边界、截断、超限或非法头名/CTE 抛 {@link SoapException}。
 * 根部件按 {@code start} 定位由上层 {@link DefaultSoapMimeCodec} 完成，根 XML 另受
 * {@code maxRootXmlBytes} 约束。</p>
 *
 * <p>回调收到的 {@code body} 流已解码且受大小限制；回调可读至 EOF，未消费字节由解析器排空
 * 以定位下一边界（排空同样计入限制）。解析器不关闭源流，不保存跨调用状态，可并发调用。</p>
 *
 * @author huitoukest
 */
public final class MimeMultipartReader {

    private MimeMultipartReader() {
    }

    /**
     * 单部件回调：回调内必须消费或从 {@code body} 读到 EOF，解析器随后排空余量并定位下一边界。
     */
    public interface PartCallback {

        /**
         * @param headers 已解析、展开折叠并合并同名头的部件头（大小写不敏感）
         * @param body    已按 Content-Transfer-Encoding 解码并施加单部件/总大小限制的内容流
         * @throws IOException 读取失败
         */
        void onPart(PartHeaders headers, InputStream body) throws IOException;
    }

    /**
     * MIME 部件头集合（名称大小写不敏感，不可变）。
     */
    public static final class PartHeaders {

        private final Map<String, String> headers;

        private PartHeaders(Map<String, String> headers) {
            this.headers = Collections.unmodifiableMap(headers);
        }

        /**
         * @param name 头名称（大小写不敏感）
         * @return 指定头的值，不存在返回 null
         */
        public String get(String name) {
            return name == null ? null : headers.get(name.toLowerCase(Locale.ROOT));
        }

        /**
         * 从 {@code Content-Disposition} 中解析 {@code filename} 参数（支持引号与反斜杠转义）。
         *
         * @return 文件名，不存在返回 null
         * @throws SoapException 含 CR/LF、未闭合引号或转义
         */
        public String getFilename() {
            String disposition = get("Content-Disposition");
            return disposition == null ? null : parseParameter(disposition, "filename");
        }

        private static String parseParameter(String header, String target) {
            int length = header.length();
            StringBuilder current = new StringBuilder();
            boolean inQuote = false;
            boolean escape = false;
            java.util.List<String> segments = new java.util.ArrayList<String>();
            for (int i = 0; i < length; i++) {
                char c = header.charAt(i);
                if (c == '\r' || c == '\n') {
                    throw new SoapException("illegal CR/LF in MIME header: " + target);
                }
                if (escape) {
                    current.append(c);
                    escape = false;
                    continue;
                }
                if (inQuote && c == '\\') {
                    escape = true;
                    continue;
                }
                if (c == '"') {
                    inQuote = !inQuote;
                    current.append(c);
                } else if (c == ';' && !inQuote) {
                    segments.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            }
            if (inQuote) {
                throw new SoapException("unterminated quoted string in MIME header: " + target);
            }
            segments.add(current.toString());
            for (String segment : segments) {
                String part = segment.trim();
                int eq = part.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = part.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                if (!target.equals(name)) {
                    continue;
                }
                String value = part.substring(eq + 1).trim();
                if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
                    String inner = value.substring(1, value.length() - 1);
                    StringBuilder unescaped = new StringBuilder(inner.length());
                    boolean esc = false;
                    for (int i = 0; i < inner.length(); i++) {
                        char c = inner.charAt(i);
                        if (esc) {
                            unescaped.append(c);
                            esc = false;
                        } else if (c == '\\') {
                            esc = true;
                        } else {
                            unescaped.append(c);
                        }
                    }
                    if (esc) {
                        throw new SoapException("unterminated escape in MIME header: " + target);
                    }
                    return unescaped.length() == 0 ? null : unescaped.toString();
                }
                return value.length() == 0 ? null : value;
            }
            return null;
        }
    }

    /**
     * 顺序解析 {@code multipart/related} 流（跳过前导 preamble，按 CRLF--boundary 切分部件）。
     * 每次调用创建独立的缓冲流、CTE 解码器与限流包装，不共享解析状态；不关闭 {@code source}。
     *
     * @param source    MIME 消息体输入流（不关闭）
     * @param boundary  Content-Type 中的 boundary 参数（须为合法 RFC 2046 bchars）
     * @param limits    部件数、头部、单部件与总字节数限制（不得为 null）
     * @param callback  逐部件回调
     * @throws SoapException 边界非法/截断/超限/不支持的 CTE
     * @throws IOException  底层读取失败
     */
    public static void read(InputStream source, String boundary, SoapAttachmentLimits limits,
                            PartCallback callback) throws IOException {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        if (limits == null) {
            throw new IllegalArgumentException("limits must not be null");
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback must not be null");
        }
        String validBoundary = MimeMultipartWriter.validateBoundary(boundary);
        MimeStream stream = new MimeStream(source, validBoundary);
        boolean closed = stream.findInitialBoundary(validBoundary, Math.max(256, limits.getMaxHeaderBytes()));
        long[] totalBytes = new long[1];
        byte[] drain = new byte[8192];
        int partCount = 0;
        while (!closed) {
            partCount++;
            if (partCount > limits.getMaxParts()) {
                throw new SoapException("MIME part count exceeds maxParts: " + limits.getMaxParts());
            }
            PartHeaders headers = readHeaders(stream, limits.getMaxHeaderBytes());
            String cte = headers.get("Content-Transfer-Encoding");
            cte = cte == null || cte.trim().length() == 0 ? "binary" : cte.trim().toLowerCase(Locale.ROOT);
            if (!"binary".equals(cte) && !"8bit".equals(cte) && !"7bit".equals(cte) && !"base64".equals(cte)) {
                throw new SoapException("unsupported Content-Transfer-Encoding: " + cte);
            }

            MimeStream.PartBodyInputStream partStream = stream.new PartBodyInputStream();
            InputStream decoded = "base64".equals(cte) ? new Base64InputStream(partStream) : partStream;
            LimitedInputStream limited = new LimitedInputStream(decoded, limits.getMaxPartBytes(),
                    limits.getMaxTotalBytes(), totalBytes);
            callback.onPart(headers, limited);
            while (limited.read(drain) != -1) {
                // 排空未消费内容以定位边界，并计入大小限制
            }
            closed = partStream.isFinalBoundary();
        }
    }

    private static PartHeaders readHeaders(MimeStream stream, int maxHeaderBytes) throws IOException {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        int used = 0;
        String lastName = null;
        while (true) {
            int remaining = maxHeaderBytes - used;
            if (remaining <= 0) {
                throw new SoapException("MIME part headers exceed maxHeaderBytes: " + maxHeaderBytes);
            }
            Line line = stream.readLine(remaining);
            if (line == null) {
                throw new SoapException("truncated MIME part headers");
            }
            used += line.byteCount;
            String text = line.text;
            if (text.trim().length() == 0) {
                return new PartHeaders(headers);
            }
            char first = text.charAt(0);
            if (first == ' ' || first == '\t') {
                if (lastName == null) {
                    throw new SoapException("unexpected folded MIME header line");
                }
                String previous = headers.get(lastName);
                headers.put(lastName, previous + " " + text.trim());
            } else {
                int colon = text.indexOf(':');
                if (colon <= 0) {
                    throw new SoapException("malformed MIME header line");
                }
                String name = text.substring(0, colon).trim();
                validateHeaderName(name);
                String value = text.substring(colon + 1).trim();
                lastName = name.toLowerCase(Locale.ROOT);
                if (headers.containsKey(lastName)) {
                    headers.put(lastName, headers.get(lastName) + ", " + value);
                } else {
                    headers.put(lastName, value);
                }
            }
        }
    }

    private static void validateHeaderName(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == ':' || c == '(' || c == ')' || c == '<' || c == '>'
                    || c == '@' || c == ',' || c == ';' || c == '\\' || c == '"' || c == '/'
                    || c == '[' || c == ']' || c == '?' || c == '=' || c == '{' || c == '}') {
                throw new SoapException("invalid MIME header name: " + name);
            }
        }
    }

    private static final class Line {
        private final String text;
        private final int byteCount;

        private Line(String text, int byteCount) {
            this.text = text;
            this.byteCount = byteCount;
        }
    }

    /**
     * 具备有限向前查看能力的缓冲流，用于在不越界的情况下识别 CRLF 起始的边界行；
     * 缓冲区大小为 delimiter*4+256 与 8KB 的较大者，保证边界匹配与行读取有界。
     */
    private static final class MimeStream {

        private final InputStream in;
        private final byte[] delimiter;
        private final byte[] buffer;
        private int pos;
        private int limit;
        private boolean sourceEof;

        private MimeStream(InputStream in, String boundary) {
            this.in = in;
            this.delimiter = ("\r\n--" + boundary).getBytes(StandardCharsets.US_ASCII);
            this.buffer = new byte[Math.max(8192, delimiter.length * 4 + 256)];
        }

        private void compact() {
            if (pos > 0) {
                System.arraycopy(buffer, pos, buffer, 0, limit - pos);
                limit -= pos;
                pos = 0;
            }
        }

        private int fill() throws IOException {
            if (sourceEof) {
                return 0;
            }
            compact();
            if (limit == buffer.length) {
                return 0;
            }
            int read = in.read(buffer, limit, buffer.length - limit);
            if (read < 0) {
                sourceEof = true;
                return 0;
            }
            if (read > 0) {
                limit += read;
            }
            return read;
        }

        private void ensure(int needed) throws IOException {
            while (limit - pos < needed && !sourceEof) {
                if (fill() == 0 && limit == buffer.length) {
                    break;
                }
            }
        }

        private int peek(int offset) throws IOException {
            ensure(offset + 1);
            return offset < limit - pos ? (buffer[pos + offset] & 0xFF) : -1;
        }

        private int readByte() throws IOException {
            ensure(1);
            return limit - pos > 0 ? (buffer[pos++] & 0xFF) : -1;
        }

        private Line readLine(int maxBytes) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(Math.min(maxBytes, 256));
            int count = 0;
            while (true) {
                int b = readByte();
                if (b == -1) {
                    if (count == 0) {
                        return null;
                    }
                    throw new SoapException("truncated MIME header line");
                }
                count++;
                if (count > maxBytes) {
                    throw new SoapException("MIME header line exceeds maxHeaderBytes: " + maxBytes);
                }
                if (b == '\r') {
                    int next = readByte();
                    if (next != '\n') {
                        throw new SoapException("invalid CR in MIME header line");
                    }
                    count++;
                    if (count > maxBytes) {
                        throw new SoapException("MIME header line exceeds maxHeaderBytes: " + maxBytes);
                    }
                    break;
                }
                if (b == '\n') {
                    break;
                }
                bytes.write(b);
            }
            return new Line(new String(bytes.toByteArray(), StandardCharsets.UTF_8), count);
        }

        /**
         * 跳过前导 preamble 并定位起始边界。
         *
         * @return true 表示起始边界即为结束边界（空 multipart）
         */
        private boolean findInitialBoundary(String boundary, int maxLineBytes) throws IOException {
            String open = "--" + boundary;
            String close = open + "--";
            while (true) {
                Line line = readLine(maxLineBytes);
                if (line == null) {
                    throw new SoapException("MIME start boundary not found");
                }
                String text = trimTrailingLinearWhitespace(line.text);
                if (open.equals(text)) {
                    return false;
                }
                if (close.equals(text)) {
                    return true;
                }
            }
        }

        private static String trimTrailingLinearWhitespace(String text) {
            int end = text.length();
            while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t')) {
                end--;
            }
            return text.substring(0, end);
        }

        private boolean matchesDelimiter(int rel) {
            for (int i = 0; i < delimiter.length; i++) {
                if (buffer[pos + rel + i] != delimiter[i]) {
                    return false;
                }
            }
            return true;
        }

        /**
         * 检查边界后缀，返回 1（下一个部件）或 2（结束边界）；不匹配返回 -1。
         */
        private int boundaryKind(int rel) throws IOException {
            int k = skipPadding(rel);
            int b1 = peek(k);
            int b2 = peek(k + 1);
            if (b1 == '-' && b2 == '-') {
                return 2;
            }
            if (b1 == '\r' && b2 == '\n') {
                return 1;
            }
            if (b1 == -1) {
                return 2;
            }
            return -1;
        }

        private int boundaryLineEnd(int rel, boolean isClose) throws IOException {
            int k = skipPadding(rel);
            if (isClose) {
                if (peek(k) == '-' && peek(k + 1) == '-') {
                    k = skipPadding(k + 2);
                    int b = peek(k);
                    if (b == -1) {
                        return k;
                    }
                    if (b == '\r' && peek(k + 1) == '\n') {
                        return k + 2;
                    }
                    throw new SoapException("invalid closing MIME boundary");
                }
                if (peek(k) == -1) {
                    return k;
                }
                throw new SoapException("invalid closing MIME boundary");
            }
            if (peek(k) == '\r' && peek(k + 1) == '\n') {
                return k + 2;
            }
            throw new SoapException("invalid MIME boundary line ending");
        }

        private int skipPadding(int rel) throws IOException {
            int k = rel;
            int count = 0;
            while (count < 64) {
                int b = peek(k);
                if (b == ' ' || b == '\t') {
                    k++;
                    count++;
                } else {
                    break;
                }
            }
            return k;
        }

        /**
         * 单一 MIME 部件内容流：读取到 CRLF--boundary 行时终止并消费该边界行，不读取后续内容；
         * 仅保留 delimiter 长度-1 字节的安全余量，避免越过潜在边界返回数据。
         */
        private final class PartBodyInputStream extends InputStream {

            private boolean ended;
            private boolean finalBoundary;

            private boolean isFinalBoundary() {
                return finalBoundary;
            }

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                int count = read(one, 0, 1);
                return count == -1 ? -1 : (one[0] & 0xFF);
            }

            @Override
            public int read(byte[] dst, int off, int len) throws IOException {
                if (dst == null) {
                    throw new NullPointerException("dst");
                }
                if (off < 0 || len < 0 || len > dst.length - off) {
                    throw new IndexOutOfBoundsException();
                }
                if (len == 0) {
                    return 0;
                }
                if (ended) {
                    return -1;
                }
                int needed = delimiter.length + 4;
                while (true) {
                    ensure(Math.min(needed, buffer.length));
                    int available = limit - pos;
                    if (available < delimiter.length + 2 && !sourceEof) {
                        fill();
                        continue;
                    }
                    int maxIndex = available - delimiter.length;
                    for (int rel = 0; rel <= maxIndex; rel++) {
                        if (!matchesDelimiter(rel)) {
                            continue;
                        }
                        int suffix = rel + delimiter.length;
                        int kind = boundaryKind(suffix);
                        if (kind < 0) {
                            continue;
                        }
                        if (rel > 0) {
                            int count = Math.min(len, rel);
                            System.arraycopy(buffer, pos, dst, off, count);
                            pos += count;
                            return count;
                        }
                        int end = boundaryLineEnd(suffix, kind == 2);
                        pos += end;
                        ended = true;
                        finalBoundary = (kind == 2);
                        return -1;
                    }
                    if (sourceEof) {
                        throw new SoapException("truncated MIME message: missing closing boundary");
                    }
                    int safe = available - (delimiter.length - 1);
                    if (safe <= 0) {
                        fill();
                        continue;
                    }
                    int count = Math.min(len, safe);
                    System.arraycopy(buffer, pos, dst, off, count);
                    pos += count;
                    return count;
                }
            }
        }
    }

    /**
     * 流式 base64 解码，忽略 MIME 行尾空白与空格，校验非法字符、截断与填充位置；
     * 按 4 字符量子解码为 1..3 字节，恒定小缓冲。
     */
    private static final class Base64InputStream extends InputStream {

        private static final int[] DECODE = new int[128];

        static {
            Arrays.fill(DECODE, -1);
            for (int i = 'A'; i <= 'Z'; i++) {
                DECODE[i] = i - 'A';
            }
            for (int i = 'a'; i <= 'z'; i++) {
                DECODE[i] = i - 'a' + 26;
            }
            for (int i = '0'; i <= '9'; i++) {
                DECODE[i] = i - '0' + 52;
            }
            DECODE['+'] = 62;
            DECODE['/'] = 63;
        }

        private final InputStream in;
        private final byte[] decoded = new byte[3];
        private final int[] quad = new int[4];
        private int decodedPos;
        private int decodedLen;
        private int quadLen;
        private boolean padding;
        private boolean finished;

        private Base64InputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count == -1 ? -1 : (one[0] & 0xFF);
        }

        @Override
        public int read(byte[] dst, int off, int len) throws IOException {
            if (dst == null) {
                throw new NullPointerException("dst");
            }
            if (off < 0 || len < 0 || len > dst.length - off) {
                throw new IndexOutOfBoundsException();
            }
            if (len == 0) {
                return 0;
            }
            int written = 0;
            while (written < len) {
                if (decodedPos < decodedLen) {
                    dst[off + written++] = decoded[decodedPos++];
                    continue;
                }
                if (finished || !decodeNextQuantum()) {
                    return written == 0 ? -1 : written;
                }
            }
            return written;
        }

        private boolean decodeNextQuantum() throws IOException {
            while (quadLen < 4) {
                int b = in.read();
                if (b == -1) {
                    if (padding) {
                        finished = true;
                        return false;
                    }
                    if (quadLen != 0) {
                        throw new SoapException("truncated base64 content");
                    }
                    finished = true;
                    return false;
                }
                if (b == ' ' || b == '\t' || b == '\r' || b == '\n') {
                    continue;
                }
                if (padding) {
                    if (b == '=' && quadLen == 3) {
                        quad[quadLen++] = -1;
                        continue;
                    }
                    throw new SoapException("unexpected data after base64 padding");
                }
                if (b == '=') {
                    if (quadLen < 2) {
                        throw new SoapException("invalid base64 padding");
                    }
                    quad[quadLen++] = -1;
                    padding = true;
                    continue;
                }
                int value = b < 128 ? DECODE[b] : -1;
                if (value < 0) {
                    throw new SoapException("invalid base64 character: " + b);
                }
                quad[quadLen++] = value;
            }
            decoded[0] = (byte) ((quad[0] << 2) | (quad[1] >> 4));
            decodedLen = 1;
            if (quad[2] != -1) {
                decoded[1] = (byte) (((quad[1] & 0x0F) << 4) | (quad[2] >> 2));
                decodedLen = 2;
                if (quad[3] != -1) {
                    decoded[2] = (byte) (((quad[2] & 0x03) << 6) | quad[3]);
                    decodedLen = 3;
                }
            }
            decodedPos = 0;
            quadLen = 0;
            padding = false;
            return true;
        }
    }

    /**
     * 按已解码字节数强制单部件与整条消息大小上限；超限抛出 {@link SoapException}；
     * totalBytes 由整条消息所有部件共享计数，故回调未读完时解析器排空仍会计入。
     */
    private static final class LimitedInputStream extends FilterInputStream {

        private final long maxPartBytes;
        private final long maxTotalBytes;
        private final long[] totalBytes;
        private long partBytes;

        private LimitedInputStream(InputStream in, long maxPartBytes, long maxTotalBytes, long[] totalBytes) {
            super(in);
            this.maxPartBytes = maxPartBytes;
            this.maxTotalBytes = maxTotalBytes;
            this.totalBytes = totalBytes;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int read = super.read(b, off, len);
            if (read > 0) {
                count(read);
            }
            return read;
        }

        private void count(int bytes) {
            partBytes += bytes;
            totalBytes[0] += bytes;
            if (partBytes > maxPartBytes) {
                throw new SoapException("MIME part exceeds maxPartBytes: " + maxPartBytes);
            }
            if (totalBytes[0] > maxTotalBytes) {
                throw new SoapException("MIME message exceeds maxTotalBytes: " + maxTotalBytes);
            }
        }
    }
}
