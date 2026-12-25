package com.tingfeng.util.java.base.text.token;

import com.tingfeng.util.java.base.crypto.MessageDigestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

/**
 * Token 签名策略工厂。
 *
 * <p>HMAC 实现使用每线程复用的 {@link Mac} 实例，避免固定 16 成员阻塞池在
 * 高并发签名/验签路径上的锁竞争；不缓存密钥，每次签名都会用传入 key 重新
 * {@link Mac#init}。</p>
 */
public final class TokenSigners {

    private static final TokenSigner HMAC_SHA256 = hmac(MessageDigestUtils.DigestType.SHAMAC256);

    private TokenSigners() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 返回默认 HMAC-SHA256 签名器（线程安全、每线程复用 Mac 实例）。
     *
     * @return HMAC-SHA256 签名器
     */
    public static TokenSigner hmacSha256() {
        return HMAC_SHA256;
    }

    /**
     * 创建指定 HMAC 算法的签名器。
     *
     * @param digestType MAC 算法类型，如 SHAMAC256/SHAMAC512，不能为 null
     * @return 对应 HMAC 签名器
     * @throws IllegalArgumentException digestType 为 null 或不是 Hmac 算法
     */
    public static TokenSigner hmac(MessageDigestUtils.DigestType digestType) {
        if (digestType == null) {
            throw new IllegalArgumentException("digestType must not be null");
        }
        String algorithm = digestType.getValue();
        if (!algorithm.startsWith("Hmac")) {
            throw new IllegalArgumentException("Not a MAC algorithm: " + algorithm);
        }
        return new ThreadLocalHmacSigner(algorithm);
    }

    private static final class ThreadLocalHmacSigner implements TokenSigner {
        private final String algorithm;
        private final ThreadLocal<Mac> macs = new ThreadLocal<Mac>() {
            @Override
            protected Mac initialValue() {
                try {
                    return Mac.getInstance(algorithm);
                } catch (NoSuchAlgorithmException e) {
                    throw new IllegalStateException("MAC algorithm not available: " + algorithm, e);
                }
            }
        };

        private ThreadLocalHmacSigner(String algorithm) {
            this.algorithm = algorithm;
        }

        @Override
        public byte[] sign(byte[] payload, byte[] key) {
            Mac mac = macs.get();
            try {
                mac.init(new SecretKeySpec(key, algorithm));
                return mac.doFinal(payload);
            } catch (InvalidKeyException e) {
                throw new IllegalArgumentException("Invalid key for MAC algorithm: " + algorithm, e);
            }
        }
    }
}
