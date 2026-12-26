/**
 * 函数式接口包（统一命名与参数顺序）。
 *
 * <p>命名约定：接口名后缀为参数个数，参数类型依次为 {@code T1..Tn}，结果类型 {@code R} 置于最后，
 * 与 JDK {@code Function<T,R>} / {@code BiFunction<T,U,R>} 保持一致；抽象方法名与 JDK 对齐
 * （{@code FunctionN#apply}、{@code ConsumerN#accept}）。</p>
 *
 * <ul>
 *   <li>0~2 参：直接使用 JDK {@code Supplier}/{@code Runnable}、{@code Function}/{@code Consumer}、
 *       {@code BiFunction}/{@code BiConsumer}，不重复造接口；</li>
 *   <li>3~10 参：{@link com.tingfeng.util.java.base.lang.function.Function3} ~
 *       {@link com.tingfeng.util.java.base.lang.function.Function10}（有返回值）、
 *       {@link com.tingfeng.util.java.base.lang.function.Consumer3} ~
 *       {@link com.tingfeng.util.java.base.lang.function.Consumer10}（无返回值）；</li>
 *   <li>{@link com.tingfeng.util.java.base.lang.function.PropertyFunction}：可序列化的 bean 属性读取函数
 *       （供 lambda 属性名解析使用）。</li>
 * </ul>
 */
package com.tingfeng.util.java.base.lang.function;
