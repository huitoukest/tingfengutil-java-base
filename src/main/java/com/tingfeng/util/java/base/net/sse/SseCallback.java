package com.tingfeng.util.java.base.net.sse;

import java.io.IOException;

/**
 * SSE 流式事件回调
 *
 * @author huitoukest
 */
public interface SseCallback {

    /**
     * 收到一条可派发的事件
     *
     * @param event 事件对象（data 保证非空）
     * @return true 继续读取，false 立即停止（不再触发后续回调及 {@link #onComplete()}）
     * @throws IOException 回调处理 IO 异常，将直接向上传播
     */
    boolean onEvent(SseEvent event) throws IOException;

    /**
     * 收到一行注释（以 {@code :} 开头的行，已去掉冒号及可选的一个前导空格）
     *
     * @param comment 注释内容
     * @throws IOException 回调处理 IO 异常，将直接向上传播
     */
    default void onComment(String comment) throws IOException {
    }

    /**
     * 流正常结束（未提前停止、且回调未抛异常）时调用一次
     */
    default void onComplete() {
    }
}
