package com.tingfeng.util.java.base.net.sse;

/**
 * 一条 SSE（Server-Sent Events）事件
 *
 * 字段均不可变；{@code event} 未指定时按 SSE 规范默认为 {@code "message"}，
 * {@code data} 多行内容以 {@code \n} 连接且保证非 null，
 * {@code id} 与 {@code retry} 未指定时为 null。
 *
 * @author huitoukest
 */
public final class SseEvent {

    private final String event;
    private final String data;
    private final String id;
    private final Long retry;

    /**
     * 构造一条事件（事件类型默认为 {@code "message"}，id/retry 为 null）
     *
     * @param data 事件数据，非 null
     */
    public SseEvent(String data) {
        this("message", data, null, null);
    }

    /**
     * 构造一条事件
     *
     * @param event 事件类型，null 或空串时按 {@code "message"} 处理
     * @param data  事件数据，多行用 {@code \n} 连接；null 时按空串处理
     * @param id    事件 ID，可为 null
     * @param retry 重连时间（毫秒），可为 null
     */
    public SseEvent(String event, String data, String id, Long retry) {
        this.event = event == null || event.isEmpty() ? "message" : event;
        this.data = data == null ? "" : data;
        this.id = id;
        this.retry = retry;
    }

    public String getEvent() {
        return event;
    }

    public String getData() {
        return data;
    }

    public String getId() {
        return id;
    }

    public Long getRetry() {
        return retry;
    }

    @Override
    public String toString() {
        return "SseEvent{event='" + event + '\''
                + ", data='" + data + '\''
                + ", id='" + id + '\''
                + ", retry=" + retry + '}';
    }
}
