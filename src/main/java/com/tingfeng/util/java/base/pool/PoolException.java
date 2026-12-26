package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.support.exception.BaseException;

/**
 * 资源池异常。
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
