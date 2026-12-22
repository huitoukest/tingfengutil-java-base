package com.tingfeng.util.java.base.net;

/**
 * 重试事件，描述一次即将发生的重试，不可变对象。
 *
 * 不包含任何请求头或响应头（避免输出 Authorization 等敏感信息）。
 *
 * @author huitoukest
 */
public final class RetryEvent {

    private final int failedAttempt;
    private final int maxAttempts;
    private final long delayMillis;
    private final int statusCode;
    private final Throwable error;
    private final HttpMethod method;
    private final String url;

    /**
     * 构造重试事件。
     *
     * @param failedAttempt 刚失败的尝试序号，从 1 开始
     * @param maxAttempts   最大尝试次数（含首次请求）
     * @param delayMillis   本次重试前的等待毫秒数
     * @param statusCode    响应状态码，0 表示无响应/网络异常
     * @param error         导致失败的异常，可为 null
     * @param method        请求方法
     * @param url           请求 URL
     */
    public RetryEvent(int failedAttempt, int maxAttempts, long delayMillis, int statusCode,
                      Throwable error, HttpMethod method, String url) {
        this.failedAttempt = failedAttempt;
        this.maxAttempts = maxAttempts;
        this.delayMillis = delayMillis;
        this.statusCode = statusCode;
        this.error = error;
        this.method = method;
        this.url = url;
    }

    public int getFailedAttempt() {
        return failedAttempt;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public long getDelayMillis() {
        return delayMillis;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public Throwable getError() {
        return error;
    }

    public HttpMethod getMethod() {
        return method;
    }

    public String getUrl() {
        return url;
    }

    @Override
    public String toString() {
        return "RetryEvent{"
                + "failedAttempt=" + failedAttempt
                + ", maxAttempts=" + maxAttempts
                + ", delayMillis=" + delayMillis
                + ", statusCode=" + statusCode
                + ", error=" + (error == null ? "null" : error.toString())
                + ", method=" + method
                + ", url='" + url + '\''
                + '}';
    }
}
