package com.tingfeng.util.java.base.text.token;

/**
 * Token 编解码、校验过程中抛出的运行时异常。
 */
public class TokenException extends RuntimeException {

    /** Token 处理错误码。 */
    public enum ErrorCode {
        /** Token 为 null 或空串 */
        EMPTY_TOKEN,
        /** Token 版本、点号分隔、Base64 编码或 payload 结构非法 */
        MALFORMED_TOKEN,
        /** 密钥为 null 或空串 */
        INVALID_KEY,
        /** 字段列表非法、字段为 null、含非法 UTF-16 代理项或 Token 超长 */
        INVALID_FIELDS,
        /** 实际字段数量与期望字段数量不一致 */
        FIELD_COUNT_MISMATCH,
        /** 签名校验不匹配 */
        SIGNATURE_MISMATCH
    }

    private final ErrorCode code;

    public TokenException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public TokenException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
