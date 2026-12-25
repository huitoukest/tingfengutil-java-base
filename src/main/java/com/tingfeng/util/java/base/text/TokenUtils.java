package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.text.token.TokenCodec;
import com.tingfeng.util.java.base.text.token.TokenException;

import java.util.List;

/**
 * Token 工具静态入口，默认使用 HMAC-SHA256 签名。
 *
 * <p>Token 格式为 {@code v1.<base64url(payload)>.<base64url(signature)>}；payload
 * 使用二进制长度前缀字段格式（字段数量 + 每个字段的 UTF-8 字节长度与内容），
 * 支持逗号、反斜杠、点号、空串、中文等任意字符串。签名覆盖原始 payload 字节，
 * 验签使用常量时间比较，验签通过后才解析字段。</p>
 *
 * <p>具体实现见 {@code com.tingfeng.util.java.base.text.token.TokenCodec}；如需自定义
 * 签名策略或期望字段数量，可通过 {@link #defaultCodec()} 派生新的不可变编解码器。</p>
 */
public final class TokenUtils {

    private static final TokenCodec DEFAULT_CODEC = TokenCodec.hmacSha256();

    private TokenUtils() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 返回默认编解码器（HMAC-SHA256、不限制字段数量、线程安全不可变）。
     *
     * @return 默认 TokenCodec
     */
    public static TokenCodec defaultCodec() {
        return DEFAULT_CODEC;
    }

    /**
     * 编码字段列表为签名 Token。
     *
     * @param fields 有序字段列表，不能为 null，元素不能为 null 且不能包含非法 UTF-16 代理项
     * @param key    签名密钥，不能为 null/空串
     * @return Token 字符串
     * @throws TokenException 字段非法、密钥非法或 Token 超长
     */
    public static String encode(List<String> fields, String key) {
        return DEFAULT_CODEC.encode(fields, key);
    }

    /**
     * 解码并校验签名，失败抛出 {@link TokenException}。
     *
     * @param token Token 字符串
     * @param key   签名密钥
     * @return 有序字段列表
     * @throws TokenException Token 为空/格式错误/密钥非法/签名不匹配
     */
    public static List<String> decode(String token, String key) {
        return DEFAULT_CODEC.decode(token, key);
    }

    /**
     * 仅解码不校验签名，适用于明确不需要认证的场景。
     *
     * @param token Token 字符串
     * @return 有序字段列表
     * @throws TokenException Token 为空或格式/Base64 内容非法
     */
    public static List<String> decodeUnverified(String token) {
        return DEFAULT_CODEC.decodeUnverified(token);
    }

    /**
     * 校验 Token 格式与签名是否合法，不返回内容。
     *
     * @param token Token 字符串
     * @param key   签名密钥
     * @return 合法且签名匹配返回 true；否则返回 false
     */
    public static boolean verify(String token, String key) {
        try {
            DEFAULT_CODEC.decode(token, key);
            return true;
        } catch (TokenException e) {
            return false;
        }
    }
}
