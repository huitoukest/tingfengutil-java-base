package com.tingfeng.util.java.base.lang.exception;

/**
 * 借用池成员等待超时异常
 *
 * @author huitoukest
 */
public class PoolAcquireTimeoutException extends PoolException {

    private static final long serialVersionUID = 1L;

    public PoolAcquireTimeoutException() {
        super();
    }

    public PoolAcquireTimeoutException(String message) {
        super(message);
    }

    public PoolAcquireTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }

    public PoolAcquireTimeoutException(Throwable cause) {
        super(cause);
    }
}
