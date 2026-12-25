package com.tingfeng.util.java.base.text.token;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 不可变、线程安全的 Token 编解码器。
 *
 * <p>格式：{@code v1.<base64url(payload)>.<base64url(signature)>}。
 * payload 采用二进制长度前缀字段格式：{@code count:int32 + 每个字段(len:int32 + utf8 bytes)}，
 * 因此字段内容可包含逗号、反斜杠、点号、空串等任意字符，解析不需要转义状态机。
 * 签名覆盖原始 payload 字节，校验使用常量时间比较。</p>
 *
 * <p>性能实现要点：ASCII 字段直接写入 byte[]，避免每字段 byte[]/ByteBuffer 分配；
 * 解码直接从 byte[] 区间构造 String；Base64 使用表驱动无填充编解码器；
 * 解码直接从 token 区间读取，不创建 payload/signature substring。</p>
 */
public final class TokenCodec {

    private static final String VERSION_PREFIX = "v1.";
    private static final int MAX_FIELD_COUNT = 10_000;
    private static final int MAX_TOKEN_CHARS = 1_048_576;
    /**
     * 预留版本前缀、分隔符与常见 HMAC 签名的 Base64 长度后的最大 payload 字节数。
     */
    private static final int MAX_PAYLOAD_BYTES = ((MAX_TOKEN_CHARS - 64) * 3) / 4;

    private final TokenSigner signer;
    private final int expectedFieldCount;

    private TokenCodec(TokenSigner signer, int expectedFieldCount) {
        this.signer = signer;
        this.expectedFieldCount = expectedFieldCount;
    }

    public static TokenCodec hmacSha256() {
        return new TokenCodec(TokenSigners.hmacSha256(), -1);
    }

    public static TokenCodec of(TokenSigner signer) {
        return new TokenCodec(Objects.requireNonNull(signer, "signer"), -1);
    }

    /**
     * 返回指定期望字段数量的新实例；expectedFieldCount &lt; 0 表示不限制。
     */
    public TokenCodec withExpectedFieldCount(int expectedFieldCount) {
        return new TokenCodec(signer, expectedFieldCount);
    }

    /**
     * 编码字段列表为签名 Token。
     *
     * @param fields 有序字段列表，不能为 null，字段不能为 null 或含孤立 UTF-16 代理项
     * @param key    签名密钥，不能为 null/空串
     * @return Token 字符串
     * @throws TokenException 字段/密钥非法或 Token 超长
     */
    public String encode(List<String> fields, String key) {
        byte[] keyBytes = keyBytes(key);
        byte[] payload = encodePayload(fields);
        byte[] signature = signer.sign(payload, keyBytes);
        int payloadChars = Base64Url.encodedLength(payload.length);
        int signatureChars = Base64Url.encodedLength(signature.length);
        int versionLen = VERSION_PREFIX.length();
        long totalLenLong = (long) versionLen + payloadChars + 1 + signatureChars;
        if (totalLenLong > MAX_TOKEN_CHARS) {
            throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS, "token 长度超限！");
        }
        int totalLen = (int) totalLenLong;
        char[] out = new char[totalLen];
        VERSION_PREFIX.getChars(0, versionLen, out, 0);
        int pos = versionLen;
        Base64Url.encodeInto(payload, out, pos);
        pos += payloadChars;
        out[pos++] = '.';
        Base64Url.encodeInto(signature, out, pos);
        return new String(out);
    }

    /**
     * 解码并校验签名；校验使用常量时间比较，验签通过后才解析字段。
     *
     * @param token Token 字符串
     * @param key   签名密钥
     * @return 有序字段列表
     * @throws TokenException Token 格式/密钥/签名/字段数量非法
     */
    public List<String> decode(String token, String key) {
        byte[] keyBytes = keyBytes(key);
        DecodedToken decoded = decodeParts(token, true);
        if (!signer.verify(decoded.payload, keyBytes, decoded.signature)) {
            throw new TokenException(TokenException.ErrorCode.SIGNATURE_MISMATCH, "token 签名校验失败！");
        }
        return parsePayload(decoded.payload);
    }

    /**
     * 解码但不校验签名，仅用于明确不需要认证的场景；仍校验版本、格式、字段边界与长度。
     *
     * @param token Token 字符串
     * @return 有序字段列表
     * @throws TokenException Token 为空或格式/Base64/payload 非法
     */
    public List<String> decodeUnverified(String token) {
        DecodedToken decoded = decodeParts(token, false);
        return parsePayload(decoded.payload);
    }

    private static byte[] encodePayload(List<String> fields) {
        if (fields == null) {
            throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS, "token 内容不能为 null！");
        }
        int count = fields.size();
        if (count > MAX_FIELD_COUNT) {
            throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS, "token 字段数量过多！");
        }
        int[] lengths = new int[count];
        byte[][] nonAscii = null;
        long total = 4L;
        for (int i = 0; i < count; i++) {
            String field = fields.get(i);
            if (field == null) {
                throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS,
                        "token 字段不能为 null，index=" + i);
            }
            int len = field.length();
            boolean ascii = true;
            for (int j = 0; j < len; j++) {
                char ch = field.charAt(j);
                if (ch < 0x80) {
                    continue;
                }
                ascii = false;
                if (Character.isHighSurrogate(ch)) {
                    if (j + 1 < len && Character.isLowSurrogate(field.charAt(j + 1))) {
                        j++;
                    } else {
                        throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS,
                                "token 字段包含非法 UTF-16 代理项，index=" + i);
                    }
                } else if (Character.isLowSurrogate(ch)) {
                    throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS,
                            "token 字段包含非法 UTF-16 代理项，index=" + i);
                }
            }
            if (ascii) {
                lengths[i] = len;
                total += 4L + len;
            } else {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                if (nonAscii == null) {
                    nonAscii = new byte[count][];
                }
                nonAscii[i] = bytes;
                lengths[i] = bytes.length;
                total += 4L + bytes.length;
            }
        }
        if (total > MAX_PAYLOAD_BYTES) {
            throw new TokenException(TokenException.ErrorCode.INVALID_FIELDS, "token 内容过长！");
        }
        byte[] payload = new byte[(int) total];
        writeInt(payload, 0, count);
        int pos = 4;
        for (int i = 0; i < count; i++) {
            writeInt(payload, pos, lengths[i]);
            pos += 4;
            if (nonAscii != null && nonAscii[i] != null) {
                System.arraycopy(nonAscii[i], 0, payload, pos, lengths[i]);
                pos += lengths[i];
            } else {
                String field = fields.get(i);
                for (int j = 0; j < lengths[i]; j++) {
                    payload[pos++] = (byte) field.charAt(j);
                }
            }
        }
        return payload;
    }

    private List<String> parsePayload(byte[] payload) {
        if (payload.length < 4) {
            throw malformed("payload 长度不足", null);
        }
        int count = readInt(payload, 0);
        if (count < 0 || count > MAX_FIELD_COUNT) {
            throw malformed("payload 字段数量非法", null);
        }
        if (expectedFieldCount >= 0 && count != expectedFieldCount) {
            throw new TokenException(TokenException.ErrorCode.FIELD_COUNT_MISMATCH,
                    "token 内容长度错误！期望 " + expectedFieldCount + "，实际 " + count);
        }
        List<String> fields = new ArrayList<>(count);
        int pos = 4;
        for (int i = 0; i < count; i++) {
            if (payload.length - pos < 4) {
                throw malformed("payload 字段长度缺失", null);
            }
            int length = readInt(payload, pos);
            pos += 4;
            if (length < 0 || length > payload.length - pos) {
                throw malformed("payload 字段长度非法", null);
            }
            fields.add(new String(payload, pos, length, StandardCharsets.UTF_8));
            pos += length;
        }
        if (pos != payload.length) {
            throw malformed("payload 存在多余字节", null);
        }
        return fields;
    }

    private DecodedToken decodeParts(String token, boolean withSignature) {
        if (token == null || token.isEmpty()) {
            throw new TokenException(TokenException.ErrorCode.EMPTY_TOKEN, "token 不能为空！");
        }
        if (token.length() > MAX_TOKEN_CHARS) {
            throw malformed("token 长度超限", null);
        }
        if (!token.startsWith(VERSION_PREFIX)) {
            throw malformed("token 版本或格式错误", null);
        }
        int payloadStart = VERSION_PREFIX.length();
        int secondDot = token.indexOf('.', payloadStart);
        if (secondDot <= payloadStart || secondDot >= token.length() - 1) {
            throw malformed("token 格式错误", null);
        }
        if (token.indexOf('.', secondDot + 1) >= 0) {
            throw malformed("token 格式错误", null);
        }
        try {
            byte[] payload = Base64Url.decode(token, payloadStart, secondDot);
            byte[] signature = null;
            if (withSignature) {
                signature = Base64Url.decode(token, secondDot + 1, token.length());
                if (signature.length == 0) {
                    throw malformed("token 签名内容为空", null);
                }
            }
            return new DecodedToken(payload, signature);
        } catch (IllegalArgumentException e) {
            throw malformed("token base64 解码失败", e);
        }
    }

    private static void writeInt(byte[] target, int offset, int value) {
        target[offset] = (byte) (value >>> 24);
        target[offset + 1] = (byte) (value >>> 16);
        target[offset + 2] = (byte) (value >>> 8);
        target[offset + 3] = (byte) value;
    }

    private static int readInt(byte[] source, int offset) {
        return ((source[offset] & 0xff) << 24)
                | ((source[offset + 1] & 0xff) << 16)
                | ((source[offset + 2] & 0xff) << 8)
                | (source[offset + 3] & 0xff);
    }

    private static byte[] keyBytes(String key) {
        if (key == null || key.isEmpty()) {
            throw new TokenException(TokenException.ErrorCode.INVALID_KEY, "token 密钥不能为空！");
        }
        return key.getBytes(StandardCharsets.UTF_8);
    }

    private static TokenException malformed(String message, Throwable cause) {
        return new TokenException(TokenException.ErrorCode.MALFORMED_TOKEN, message, cause);
    }

    private static final class DecodedToken {
        final byte[] payload;
        final byte[] signature;

        DecodedToken(byte[] payload, byte[] signature) {
            this.payload = payload;
            this.signature = signature;
        }
    }
}
