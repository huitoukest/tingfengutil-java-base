package com.tingfeng.util.java.base.pool;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 常用池预设工厂。对应 {@code java.util.concurrent.Executors} 的静态工厂风格。
 *
 * <p>固定容量池与延迟初始化固定容量池使用唯一的 {@link ConcurrentPool} 实现：
 * {@link #newFixedPool(int, PoolMemberFactory)} 在构造时预先获取全部成员；
 * {@link #newLazyFixedPool(int, PoolMemberFactory)} 在首次借用时才获取成员。</p>
 *
 * @author huitoukest
 */
public final class Pools {

    private Pools() {
    }

    /**
     * 创建固定容量资源池预设：core == max，构造时预先获取全部核心成员。
     *
     * @param maxSize 固定成员数
     * @param factory 成员工厂
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newFixedPool(int maxSize, PoolMemberFactory<T> factory) {
        Objects.requireNonNull(factory, "factory");
        PoolConfig config = fixedConfig(maxSize);
        ConcurrentPool<T> pool = new ConcurrentPool<T>(config, factory);
        try {
            pool.prestartAllCoreMembers();
        } catch (Throwable t) {
            pool.shutdownNow();
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            if (t instanceof Error) {
                throw (Error) t;
            }
            throw new IllegalStateException("prestart pool members failed", t);
        }
        return pool;
    }

    /**
     * 创建固定容量资源池预设（延迟获取）：core == max，首次借用时才从工厂获取成员。
     *
     * @param maxSize 固定成员数
     * @param factory 成员工厂
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newLazyFixedPool(int maxSize, PoolMemberFactory<T> factory) {
        Objects.requireNonNull(factory, "factory");
        return new ConcurrentPool<T>(fixedConfig(maxSize), factory);
    }

    /**
     * 创建固定容量资源池预设（预先获取全部成员，成员工厂仅需提供获取逻辑）。
     *
     * @param maxSize 固定成员数
     * @param acquire 获取成员的逻辑（可自行创建或从底层资源池获取）
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newFixedPool(int maxSize, Callable<T> acquire) {
        return newFixedPool(maxSize, factoryOf(acquire, null));
    }

    /**
     * 创建固定容量资源池预设（预先获取全部成员，并支持每次借用前重置）。
     *
     * @param maxSize 固定成员数
     * @param acquire 获取成员的逻辑（可自行创建或从底层资源池获取）
     * @param reset   每次借用前的重置逻辑，可为 null
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newFixedPool(int maxSize, Callable<T> acquire, Consumer<T> reset) {
        return newFixedPool(maxSize, factoryOf(acquire, reset));
    }

    /**
     * 创建固定容量资源池预设（延迟获取，成员工厂仅需提供获取逻辑）。
     *
     * @param maxSize 固定成员数
     * @param acquire 获取成员的逻辑（可自行创建或从底层资源池获取）
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newLazyFixedPool(int maxSize, Callable<T> acquire) {
        return newLazyFixedPool(maxSize, factoryOf(acquire, null));
    }

    /**
     * 创建固定容量资源池预设（延迟获取，并支持每次借用前重置）。
     *
     * @param maxSize 固定成员数
     * @param acquire 获取成员的逻辑（可自行创建或从底层资源池获取）
     * @param reset   每次借用前的重置逻辑，可为 null
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newLazyFixedPool(int maxSize, Callable<T> acquire, Consumer<T> reset) {
        return newLazyFixedPool(maxSize, factoryOf(acquire, reset));
    }

    private static PoolConfig fixedConfig(int maxSize) {
        return PoolConfig.builder()
                .corePoolSize(maxSize)
                .maximumPoolSize(maxSize)
                .build();
    }

    private static <T> PoolMemberFactory<T> factoryOf(final Callable<T> acquire,
                                                      final Consumer<T> reset) {
        Objects.requireNonNull(acquire, "acquire");
        return new PoolMemberFactory<T>() {
            @Override
            public T acquire() throws Exception {
                return acquire.call();
            }

            @Override
            public void release(T member) {
            }

            @Override
            public boolean beforeAcquire(T member) {
                if (reset != null) {
                    reset.accept(member);
                }
                return true;
            }
        };
    }
}
