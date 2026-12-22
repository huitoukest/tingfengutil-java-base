package com.tingfeng.util.java.base.net;

/**
 * 重试事件监听器，在每次决定重试前回调。
 *
 * 回调发生在等待退避延迟之前，可用于日志、指标采集或取消策略。
 * 监听器不应修改传入的事件对象（事件为不可变对象）。
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface RetryListener {

    /**
     * 一次重试即将发生时触发。
     *
     * @param event 重试事件，包含失败尝试序号、延迟、状态码、异常、方法和 URL
     */
    void onRetry(RetryEvent event);
}
