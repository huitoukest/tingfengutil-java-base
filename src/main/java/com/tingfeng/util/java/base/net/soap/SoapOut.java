package com.tingfeng.util.java.base.net.soap;

/**
 * OUT / INOUT 参数持有器（替代 {@code javax.xml.ws.Holder}，避免依赖已移除的 JAX-WS API）。
 *
 * <p>用于 {@code @SoapParam(mode = OUT/INOUT)} 的 JAXB 代理方法参数；可变且非线程安全，
 * 应在单次调用内使用。调用完成后通过 {@link #get()} 读取服务端写回的值。</p>
 *
 * @param <T> 参数类型
 * @author huitoukest
 */
public final class SoapOut<T> {

    private T value;

    /** 构造空持有器（初值 null）。 */
    public SoapOut() {
    }

    /** 构造带初值的持有器（INOUT 场景下初值随请求发送）。 */
    public SoapOut(T value) {
        this.value = value;
    }

    /** 读取当前值。 */
    public T get() {
        return value;
    }

    /** 设置当前值。 */
    public void set(T value) {
        this.value = value;
    }
}
