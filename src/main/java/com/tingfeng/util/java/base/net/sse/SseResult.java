package com.tingfeng.util.java.base.net.sse;

/**
 * SSE 解析结果（不可变）
 *
 * @author huitoukest
 */
public final class SseResult {

    private final long eventCount;
    private final boolean stoppedEarly;
    private final String lastEventId;

    public SseResult(long eventCount, boolean stoppedEarly, String lastEventId) {
        this.eventCount = eventCount;
        this.stoppedEarly = stoppedEarly;
        this.lastEventId = lastEventId;
    }

    /**
     * 实际派发的事件数量
     */
    public long getEventCount() {
        return eventCount;
    }

    /**
     * 是否因回调返回 false 而提前停止
     */
    public boolean isStoppedEarly() {
        return stoppedEarly;
    }

    /**
     * 最后一次派发事件对应的 ID；尚未派发过事件时为 null
     */
    public String getLastEventId() {
        return lastEventId;
    }

    @Override
    public String toString() {
        return "SseResult{eventCount=" + eventCount
                + ", stoppedEarly=" + stoppedEarly
                + ", lastEventId='" + lastEventId + '\'' + '}';
    }
}
