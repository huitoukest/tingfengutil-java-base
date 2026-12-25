package com.tingfeng.util.java.base.text.token;

import java.util.Arrays;

/**
 * 无填充、表驱动的 Base64URL 编解码器（RFC 4648 §5）。
 *
 * <p>参考 JJWT Base64 实现：编码直接写入 char[]，解码通过 int[256] 反查表
 * 校验并预分配精确 byte[]；支持从 CharSequence 指定区间解码，避免 substring。</p>
 */
public final class Base64Url {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
    private static final int[] INVERSE = new int[128];

    static {
        Arrays.fill(INVERSE, -1);
        for (int i = 0; i < ALPHABET.length; i++) {
            INVERSE[ALPHABET[i]] = i;
        }
    }

    private Base64Url() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 将字节数组编码为无填充 Base64URL 字符串；null 返回 null。
     *
     * @param data 原始字节数组
     * @return Base64URL 字符串
     */
    public static String encode(byte[] data) {
        if (data == null) {
            return null;
        }
        return new String(encodeToChars(data));
    }

    /**
     * 计算无填充 Base64URL 编码后的字符数。
     */
    public static int encodedLength(int byteLength) {
        if (byteLength < 0) {
            throw new IllegalArgumentException("Base64URL input length must not be negative");
        }
        if (byteLength == 0) {
            return 0;
        }
        int full = byteLength / 3;
        int rem = byteLength - full * 3;
        long outLenLong = (long) full * 4 + (rem == 0 ? 0 : rem + 1);
        if (outLenLong > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("Base64URL input too large");
        }
        return (int) outLenLong;
    }

    /**
     * 将 data 按无填充 Base64URL 编码直接写入 out[offset...]，不分配临时数组。
     */
    public static void encodeInto(byte[] data, char[] out, int offset) {
        if (out == null) {
            throw new IllegalArgumentException("Base64URL output buffer is null");
        }
        int len = data.length;
        int needed = encodedLength(len);
        if (offset < 0 || offset > out.length - needed) {
            throw new IllegalArgumentException("Base64URL output buffer too small");
        }
        int full = len / 3;
        int rem = len - full * 3;
        int si = 0;
        int di = offset;
        for (int i = 0; i < full; i++) {
            int b = ((data[si++] & 0xff) << 16)
                    | ((data[si++] & 0xff) << 8)
                    | (data[si++] & 0xff);
            out[di++] = ALPHABET[(b >>> 18) & 0x3f];
            out[di++] = ALPHABET[(b >>> 12) & 0x3f];
            out[di++] = ALPHABET[(b >>> 6) & 0x3f];
            out[di++] = ALPHABET[b & 0x3f];
        }
        if (rem == 1) {
            int b = (data[si] & 0xff) << 16;
            out[di++] = ALPHABET[(b >>> 18) & 0x3f];
            out[di] = ALPHABET[(b >>> 12) & 0x3f];
        } else if (rem == 2) {
            int b = ((data[si] & 0xff) << 16) | ((data[si + 1] & 0xff) << 8);
            out[di++] = ALPHABET[(b >>> 18) & 0x3f];
            out[di++] = ALPHABET[(b >>> 12) & 0x3f];
            out[di] = ALPHABET[(b >>> 6) & 0x3f];
        }
    }

    /**
     * 将字节数组编码为新的无填充 Base64URL char[]；null 返回 null。
     *
     * @param data 原始字节数组
     * @return 编码后的字符数组
     */
    public static char[] encodeToChars(byte[] data) {
        if (data == null) {
            return null;
        }
        char[] out = new char[encodedLength(data.length)];
        encodeInto(data, out, 0);
        return out;
    }

    /**
     * 解码整个 Base64URL 字符串；null 返回 null。
     *
     * @param data Base64URL 字符序列
     * @return 解码后的字节数组
     */
    public static byte[] decode(CharSequence data) {
        if (data == null) {
            return null;
        }
        return decode(data, 0, data.length());
    }

    /**
     * 解码 Base64URL 字符序列的 [start, end) 区间；严格校验字符、长度与非规范尾部位。
     *
     * @param data  Base64URL 字符序列
     * @param start 起始下标（包含）
     * @param end   结束下标（不包含）
     * @return 解码后的字节数组
     * @throws IllegalArgumentException 区间非法、字符非法、长度非法或非规范尾部编码
     */
    public static byte[] decode(CharSequence data, int start, int end) {
        if (data == null) {
            return null;
        }
        if (start < 0 || end < start || end > data.length()) {
            throw new IllegalArgumentException("Invalid Base64URL range");
        }
        int length = end - start;
        if (length == 0) {
            return new byte[0];
        }
        int rem = length & 3;
        if (rem == 1) {
            throw new IllegalArgumentException("Invalid Base64URL length");
        }
        long outLenLong = (long) (length >>> 2) * 3 + (rem == 2 ? 1 : rem == 3 ? 2 : 0);
        if (outLenLong > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("Base64URL input too large");
        }
        byte[] out = new byte[(int) outLenLong];
        int di = 0;
        int i = start;
        int groupEnd = end - rem;
        while (i < groupEnd) {
            int v0 = valueAt(data, i++);
            int v1 = valueAt(data, i++);
            int v2 = valueAt(data, i++);
            int v3 = valueAt(data, i++);
            int b = (v0 << 18) | (v1 << 12) | (v2 << 6) | v3;
            out[di++] = (byte) (b >>> 16);
            out[di++] = (byte) (b >>> 8);
            out[di++] = (byte) b;
        }
        if (rem == 2) {
            int v0 = valueAt(data, i++);
            int v1 = valueAt(data, i);
            if ((v1 & 0x0f) != 0) {
                throw new IllegalArgumentException("Non-canonical Base64URL tail");
            }
            int b = (v0 << 18) | (v1 << 12);
            out[di] = (byte) (b >>> 16);
        } else if (rem == 3) {
            int v0 = valueAt(data, i++);
            int v1 = valueAt(data, i++);
            int v2 = valueAt(data, i);
            if ((v2 & 0x03) != 0) {
                throw new IllegalArgumentException("Non-canonical Base64URL tail");
            }
            int b = (v0 << 18) | (v1 << 12) | (v2 << 6);
            out[di++] = (byte) (b >>> 16);
            out[di] = (byte) (b >>> 8);
        }
        return out;
    }

    private static int valueAt(CharSequence data, int index) {
        char c = data.charAt(index);
        if (c >= 128) {
            throw new IllegalArgumentException("Illegal Base64URL character: " + c);
        }
        int value = INVERSE[c];
        if (value < 0) {
            throw new IllegalArgumentException("Illegal Base64URL character: " + c);
        }
        return value;
    }
}
