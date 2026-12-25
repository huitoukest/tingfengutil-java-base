package com.tingfeng.util.java.base.pool;

import java.util.Objects;

/**
 * 常用池预设工厂。
 *
 * <p>简单池与固定池使用 {@link ConcurrentBagResourcePool}（HikariCP ConcurrentBag 风格）
 * 提供线程本地空闲缓存与 CAS 交接的高性能热路径；完整队列策略、淘汰与超时能力请直接使用
 * {@link ResourcePool}。</p>
 *
 * @author huitoukest
 */
public final class Pools {

    private Pools() {
    }

    /**
     * 创建简单池预设：核心数等于最大数，懒创建，不启用空闲淘汰，等待不超时且队列无界。
     *
     * @param maxSize 最大成员数
     * @param factory 成员工厂
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> ConcurrentBagResourcePool<T> newSimplePool(int maxSize, PoolMemberFactory<T> factory) {
        Objects.requireNonNull(factory, "factory");
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(maxSize)
                .maximumPoolSize(maxSize)
                .build();
        return new ConcurrentBagResourcePool<T>(config, factory);
    }

    /**
     * 创建固定池预设：核心数等于最大数，构造时预创建全部核心成员。
     *
     * @param maxSize 固定成员数
     * @param factory 成员工厂
     * @param <T>     成员类型
     * @return 资源池
     */
    public static <T> ConcurrentBagResourcePool<T> newFixedPool(int maxSize, PoolMemberFactory<T> factory) {
        Objects.requireNonNull(factory, "factory");
        PoolConfig config = PoolConfig.builder()
                .corePoolSize(maxSize)
                .maximumPoolSize(maxSize)
                .build();
        ConcurrentBagResourcePool<T> pool = new ConcurrentBagResourcePool<T>(config, factory);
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
}
