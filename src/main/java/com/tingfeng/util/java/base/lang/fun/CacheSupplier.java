package com.tingfeng.util.java.base.lang.fun;

import java.util.function.Supplier;

/**
 * 带有缓存功能的 Supplier
 * @param <T>
 */
public class CacheSupplier<T> implements Supplier<T> {
    private volatile T value;
    private final Supplier<T> supplier;

    public CacheSupplier(Supplier<T> supplier){
        this.supplier = supplier;
    }

    public T get() {
        T result = value;
        if (result == null) {
            synchronized (this) {
                result = value;
                if (result == null) {
                    result = supplier.get();
                    value = result;
                }
            }
        }
        return result;
    }

    public static <T> CacheSupplier<T> build(Supplier<T> supplier){
        return new CacheSupplier<>(supplier);
    }
}
