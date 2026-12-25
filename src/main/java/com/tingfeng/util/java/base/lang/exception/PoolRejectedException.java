package com.tingfeng.util.java.base.lang.exception;

/**
 * 池容量和等待队列均已满时的拒绝异常
 *
 * @author huitoukest
 */
public class PoolRejectedException extends PoolException {

    private static final long serialVersionUID = 1L;

    public PoolRejectedException() {
        super();
    }

    public PoolRejectedException(String message) {
        super(message);
    }

    public PoolRejectedException(String message, Throwable cause) {
        super(message, cause);
    }

    public PoolRejectedException(Throwable cause) {
        super(cause);
    }
}
