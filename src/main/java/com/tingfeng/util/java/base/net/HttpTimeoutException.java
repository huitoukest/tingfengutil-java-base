package com.tingfeng.util.java.base.net;

/**
 * HTTP 调用超时异常（connectTimeout / readTimeout / callTimeout）
 *
 * @author huitoukest
 */
public class HttpTimeoutException extends HttpException {

    private static final long serialVersionUID = 1L;

    public HttpTimeoutException(String message) {
        super(message);
    }

    public HttpTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
