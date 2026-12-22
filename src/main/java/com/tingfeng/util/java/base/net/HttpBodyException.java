package com.tingfeng.util.java.base.net;

/**
 * HTTP 响应体读取/缓冲/转换失败异常
 *
 * 包装底层 IOException；原始流 {@code getBody(true)} 的读取仍按 {@code InputStream} 约定抛出 IOException。
 *
 * @author huitoukest
 */
public class HttpBodyException extends HttpException {

    private static final long serialVersionUID = 1L;

    public HttpBodyException(String message, Throwable cause) {
        super(message, cause);
    }

    public HttpBodyException(String message) {
        super(message);
    }
}
