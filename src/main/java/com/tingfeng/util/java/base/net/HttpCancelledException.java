package com.tingfeng.util.java.base.net;

/**
 * HTTP 调用被取消异常
 *
 * @author huitoukest
 */
public class HttpCancelledException extends HttpException {

    private static final long serialVersionUID = 1L;

    public HttpCancelledException(String message) {
        super(message);
    }

    public HttpCancelledException(String message, Throwable cause) {
        super(message, cause);
    }
}
