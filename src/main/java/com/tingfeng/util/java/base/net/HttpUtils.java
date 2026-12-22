package com.tingfeng.util.java.base.net;

import java.util.Map;

/**
 * HTTP 静态快捷门面
 *
 * 提供最常用的一行式入口；复杂能力请使用 {@link HttpRequest} 构建器 / {@link HttpClient}。
 * 所有请求对任何 HTTP 状态都正常返回 {@link HttpResponse}，使用 body 数据时的默认状态校验见 HttpResponse。
 *
 * @author huitoukest
 */
public final class HttpUtils {

    private HttpUtils() {
    }

    public static HttpResponse get(String url) {
        return HttpRequest.get(url).execute();
    }

    public static HttpResponse get(String url, Map<String, ?> params) {
        return HttpRequest.get(url).query(params).execute();
    }

    public static HttpResponse post(String url, String body, String contentType) {
        HttpRequest request = HttpRequest.post(url).body(body);
        if (contentType != null) {
            request.contentType(contentType);
        }
        return request.execute();
    }

    public static HttpResponse post(String url, byte[] body, String contentType) {
        HttpRequest request = HttpRequest.post(url).body(body);
        if (contentType != null) {
            request.contentType(contentType);
        }
        return request.execute();
    }

    public static HttpResponse postForm(String url, Map<String, ?> formParams) {
        return HttpRequest.post(url).form(formParams).execute();
    }
}
