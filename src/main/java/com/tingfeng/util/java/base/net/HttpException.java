package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.support.exception.BaseException;

/**
 * HTTP 模块统一运行时异常
 *
 * 表示传输层失败（连接拒绝、DNS、超时等未拿到 HTTP 响应）、配置/协议错误或 body 处理失败。
 * HTTP 4xx/5xx 等正常响应不会抛出本异常，它们通过 {@link HttpResponse#getStatus()} 表达。
 *
 * @author huitoukest
 */
public class HttpException extends BaseException {

    private static final long serialVersionUID = 1L;

    public HttpException() {
        super();
    }

    public HttpException(String message) {
        super(message);
    }

    public HttpException(String message, Throwable cause) {
        super(message, cause);
    }

    public HttpException(Throwable cause) {
        super(cause);
    }
}
