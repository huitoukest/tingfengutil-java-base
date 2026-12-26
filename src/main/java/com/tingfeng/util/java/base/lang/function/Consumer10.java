package com.tingfeng.util.java.base.lang.function;

import java.util.Objects;

/**
 * 十参数消费者接口：{@code (T1, T2, T3, T4, T5, T6, T7, T8, T9, T10) -> void}。
 *
 * <p>0~2 参数请直接使用 JDK 的 {@link java.lang.Runnable}/
 * {@link java.util.function.Consumer}/{@link java.util.function.BiConsumer}。</p>
 *
 * @param T1  第 1 个参数类型
 * @param T2  第 2 个参数类型
 * @param T3  第 3 个参数类型
 * @param T4  第 4 个参数类型
 * @param T5  第 5 个参数类型
 * @param T6  第 6 个参数类型
 * @param T7  第 7 个参数类型
 * @param T8  第 8 个参数类型
 * @param T9  第 9 个参数类型
 * @param T10 第 10 个参数类型
 */
@FunctionalInterface
public interface Consumer10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10> {

    /**
     * 消费参数
     */
    void accept(T1 t1, T2 t2, T3 t3, T4 t4, T5 t5, T6 t6, T7 t7, T8 t8, T9 t9, T10 t10);

    /**
     * 先执行当前消费者，再执行 {@code after}
     *
     * @param after 后续消费者
     * @return 组合后的消费者
     */
    default Consumer10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10> andThen(Consumer10<? super T1, ? super T2, ? super T3, ? super T4, ? super T5, ? super T6, ? super T7, ? super T8, ? super T9, ? super T10> after) {
        Objects.requireNonNull(after);
        return (t1, t2, t3, t4, t5, t6, t7, t8, t9, t10) -> {
            accept(t1, t2, t3, t4, t5, t6, t7, t8, t9, t10);
            after.accept(t1, t2, t3, t4, t5, t6, t7, t8, t9, t10);
        };
    }
}
