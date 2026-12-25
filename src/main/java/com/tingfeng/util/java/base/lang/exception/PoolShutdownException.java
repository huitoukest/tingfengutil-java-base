package com.tingfeng.util.java.base.lang.exception;

/**
 * 池已关闭或正在关闭时继续借用成员抛出的异常
 *
 * @author huitoukest
 */
public class PoolShutdownException extends PoolException {

    private static final long serialVersionUID = 1L;

    public PoolShutdownException() {
        super();
    }

    public PoolShutdownException(String message) {
        super(message);
    }

    public PoolShutdownException(String message, Throwable cause) {
        super(message, cause);
    }

    public PoolShutdownException(Throwable cause) {
        super(cause);
    }
}
