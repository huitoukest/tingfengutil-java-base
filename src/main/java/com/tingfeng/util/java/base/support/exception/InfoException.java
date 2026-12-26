package com.tingfeng.util.java.base.support.exception;

/**
 * 此异常用于传递信息
 */
public class InfoException extends BaseException {
    private static final long serialVersionUID = 7737146872131649279L;

    public InfoException() {
    }

    public InfoException(String message) {
        super(message);
    }

    public InfoException(String message, Throwable cause) {
        super(message, cause);
    }

    public InfoException(Throwable cause) {
        super(cause);
    }

    public InfoException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }
}
