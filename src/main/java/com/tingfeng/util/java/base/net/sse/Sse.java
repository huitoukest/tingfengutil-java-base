package com.tingfeng.util.java.base.net.sse;

import com.tingfeng.util.java.base.net.BodyMapper;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.ResponseMeta;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * SSE 应用层门面：把核心 HTTP 响应体映射为流式 SSE 事件
 *
 * 核心 net 包不依赖本类；本类仅通过核心的 {@link BodyMapper} 与 {@link HttpResponse} 衔接。
 *
 * @author huitoukest
 */
public final class Sse {

    private Sse() {
    }

    /**
     * 构造 SSE 响应体转换器
     *
     * 优先使用 {@link ResponseMeta#getCharset()} 指定字符集，未指定时默认 UTF-8；
     * 响应体流由核心负责关闭。
     *
     * @param callback 事件回调，不能为 null
     * @return BodyMapper，供 {@code HttpResponse.getBodyAs} 使用
     */
    public static BodyMapper<SseResult> mapper(final SseCallback callback) {
        if (callback == null) {
            throw new IllegalArgumentException("callback must not be null");
        }
        return new BodyMapper<SseResult>() {
            @Override
            public SseResult map(ResponseMeta meta, InputStream body) throws IOException {
                Charset charset = meta == null || meta.getCharset() == null
                        ? StandardCharsets.UTF_8 : meta.getCharset();
                return new SseParser().parse(body, charset, callback);
            }
        };
    }

    /**
     * 以 SSE 方式读取响应
     *
     * @param response HTTP 响应
     * @param callback 事件回调，不能为 null
     * @return 解析结果
     */
    public static SseResult read(HttpResponse response, SseCallback callback) {
        return response.getBodyAs(mapper(callback));
    }

    /**
     * 异步消费 SSE 响应（在工作线程中阻塞解析，返回解析结果；取消 future 会关闭响应流）
     */
    public static CompletableFuture<SseResult> subscribeAsync(HttpResponse response, SseCallback callback) {
        return response.getBodyAsAsync(mapper(callback));
    }

    /**
     * 异步消费 SSE 响应（使用指定 Executor）
     */
    public static CompletableFuture<SseResult> subscribeAsync(HttpResponse response, SseCallback callback,
                                                              Executor executor) {
        return response.getBodyAsAsync(mapper(callback), executor);
    }
}
