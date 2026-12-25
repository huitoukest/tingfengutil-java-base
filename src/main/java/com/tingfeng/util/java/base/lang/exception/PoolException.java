package com.tingfeng.util.java.base.lang.exception;

/**
 * 池操作基础异常
 *
 * @author huitoukest
 */
public class PoolException extends BaseException {

    private static final long serialVersionUID = 1L;

    public PoolException() {
        super();
    }

    public PoolException(String message) {
        super(message);
    }

    public PoolException(String message, Throwable cause) {
        super(message, cause);
    }

    public PoolException(Throwable cause) {
        super(cause);
    }
}
