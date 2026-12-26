package com.tingfeng.util.java.base.lang.function;

import java.util.Objects;
import java.util.function.Function;

/**
 * 十参数函数式接口：{@code (T1, T2, T3, T4, T5, T6, T7, T8, T9, T10) -> R}。
 *
 * <p>0~2 参数请直接使用 JDK 的 {@link java.util.function.Supplier}/
 * {@link java.util.function.Function}/{@link java.util.function.BiFunction}。</p>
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
 * @param <R> 返回结果类型
 */
@FunctionalInterface
public interface Function10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, R> {

    /**
     * 应用参数并返回结果
     *
     * @return 结果
     */
    R apply(T1 t1, T2 t2, T3 t3, T4 t4, T5 t5, T6 t6, T7 t7, T8 t8, T9 t9, T10 t10);

    /**
     * 先执行当前函数，再对结果执行 {@code after}
     *
     * @param after 后续函数
     * @param <V> 最终结果类型
     * @return 组合后的函数
     */
    default <V> Function10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, V> andThen(Function<? super R, ? extends V> after) {
        Objects.requireNonNull(after);
        return (t1, t2, t3, t4, t5, t6, t7, t8, t9, t10) -> after.apply(apply(t1, t2, t3, t4, t5, t6, t7, t8, t9, t10));
    }
}
