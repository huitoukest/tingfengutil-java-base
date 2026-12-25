package com.tingfeng.util.java.base.pool;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 常用池预设工厂。对应 {@code java.util.concurrent.Executors} 的静态工厂风格。
 *
 * <p>固定容量池与延迟初始化固定容量池使用唯一的 {@link ConcurrentPool} 实现：
 * {@link #newFixedPool(int, PoolMemberFactory)} 在创建时预创建全部成员；
 * {@link #newLazyFixedPool(int, PoolMemberFactory)} 在首次借用时才创建成员。</p>
 *
 * @author huitoukest
 */
public final class Pools {

    private Pools() {
    }

    /**
     * 创建固定容量资源池预设：core == max，构造时预创建全部核心成员。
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
     * 创建固定容量资源池预设（延迟创建）：core == max，首次借用时才创建成员。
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
     * 创建固定容量资源池预设（预创建全部成员，成员工厂仅需提供创建逻辑）。
     *
     * @param maxSize 固定成员数
     * @param create  创建逻辑
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newFixedPool(int maxSize, Callable<T> create) {
        return newFixedPool(maxSize, factoryOf(create, null));
    }

    /**
     * 创建固定容量资源池预设（预创建全部成员，并支持每次借用前重置）。
     *
     * @param maxSize 固定成员数
     * @param create  创建逻辑
     * @param reset   每次借用前的重置逻辑，可为 null
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newFixedPool(int maxSize, Callable<T> create, Consumer<T> reset) {
        return newFixedPool(maxSize, factoryOf(create, reset));
    }

    /**
     * 创建固定容量资源池预设（延迟创建，成员工厂仅需提供创建逻辑）。
     *
     * @param maxSize 固定成员数
     * @param create  创建逻辑
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newLazyFixedPool(int maxSize, Callable<T> create) {
        return newLazyFixedPool(maxSize, factoryOf(create, null));
    }

    /**
     * 创建固定容量资源池预设（延迟创建，并支持每次借用前重置）。
     *
     * @param maxSize 固定成员数
     * @param create  创建逻辑
     * @param reset   每次借用前的重置逻辑，可为 null
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> Pool<T> newLazyFixedPool(int maxSize, Callable<T> create, Consumer<T> reset) {
        return newLazyFixedPool(maxSize, factoryOf(create, reset));
    }

    private static PoolConfig fixedConfig(int maxSize) {
        return PoolConfig.builder()
                .corePoolSize(maxSize)
                .maximumPoolSize(maxSize)
                .build();
    }

    private static <T> PoolMemberFactory<T> factoryOf(final Callable<T> create,
                                                      final Consumer<T> reset) {
        Objects.requireNonNull(create, "create");
        return new PoolMemberFactory<T>() {
            @Override
            public T create() throws Exception {
                return create.call();
            }

            @Override
            public void destroy(T member) {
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
