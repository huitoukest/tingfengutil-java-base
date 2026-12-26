package com.tingfeng.util.java.base.lang.function;

import java.util.Objects;

/**
 * 三参数消费者接口：{@code (T1, T2, T3) -> void}。
 *
 * <p>0~2 参数请直接使用 JDK 的 {@link java.lang.Runnable}/
 * {@link java.util.function.Consumer}/{@link java.util.function.BiConsumer}。</p>
 *
 * @param T1  第 1 个参数类型
 * @param T2  第 2 个参数类型
 * @param T3  第 3 个参数类型
 */
@FunctionalInterface
public interface Consumer3<T1, T2, T3> {

    /**
     * 消费参数
     */
    void accept(T1 t1, T2 t2, T3 t3);

    /**
     * 先执行当前消费者，再执行 {@code after}
     *
     * @param after 后续消费者
     * @return 组合后的消费者
     */
    default Consumer3<T1, T2, T3> andThen(Consumer3<? super T1, ? super T2, ? super T3> after) {
        Objects.requireNonNull(after);
        return (t1, t2, t3) -> {
            accept(t1, t2, t3);
            after.accept(t1, t2, t3);
        };
    }
}
