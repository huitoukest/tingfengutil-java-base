package com.tingfeng.util.java.base.net;

import java.io.IOException;

/**
 * HTTP 拦截器（认证、签名、日志、指标、自定义业务重试等）
 *
 * 拦截器包在一次逻辑调用外层，可通过 {@link Chain#request()} 修改当前请求后调用
 * {@link Chain#proceed()} 继续；也可以多次调用 proceed 实现业务级重试/刷新令牌等。
 * 响应返回值由调用方负责关闭（重新 proceed 前应关闭前一次响应）。
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface HttpInterceptor {

    /**
     * 拦截一次 HTTP 调用
     *
     * @param chain 调用链
     * @return HTTP 响应
     * @throws IOException IO 异常，由执行器包装为 HttpException
     */
    HttpResponse intercept(Chain chain) throws IOException;

    /**
     * 拦截器调用链
     */
    interface Chain {

        /**
         * 当前请求构建器（可修改头部/配置等）
         */
        HttpRequest request();

        /**
         * 继续执行后续拦截器或最终传输/重试流程
         */
        HttpResponse proceed() throws IOException;
    }
}
