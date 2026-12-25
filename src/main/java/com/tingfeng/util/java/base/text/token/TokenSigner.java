package com.tingfeng.util.java.base.text.token;

import java.security.MessageDigest;

/**
 * Token 签名策略。实现类必须线程安全，且自定义实现的
 * {@link #verify(byte[], byte[], byte[])} 必须使用常量时间比较。
 */
@FunctionalInterface
public interface TokenSigner {

    /**
     * 对 payload 计算签名。
     *
     * @param payload 原始内容字节
     * @param key     密钥字节
     * @return 签名字节
     */
    byte[] sign(byte[] payload, byte[] key);

    /**
     * 常量时间校验签名，默认实现使用 {@link MessageDigest#isEqual(byte[], byte[])}。
     */
    default boolean verify(byte[] payload, byte[] key, byte[] signature) {
        if (signature == null) {
            return false;
        }
        return MessageDigest.isEqual(sign(payload, key), signature);
    }
}
