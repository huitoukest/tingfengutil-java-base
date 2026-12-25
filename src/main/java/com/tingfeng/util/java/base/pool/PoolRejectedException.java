package com.tingfeng.util.java.base.pool;

/**
 * 达到最大成员数且等待队列已满时的拒绝异常。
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
