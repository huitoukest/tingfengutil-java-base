package com.tingfeng.util.java.base.pool;

/**
 * 池成员获取与释放工厂。
 *
 * <p>池只关心成员资源的获取与释放，不关心资源是新建、复用还是来自底层资源池；
 * 是否创建、如何创建、如何回收均由实现方自行决定。实现类必须提供
 * {@link #acquire()} 与 {@link #release(Object)}，其余方法均为可选钩子，
 * 接口提供默认实现，实现类按需覆写即可。</p>
 *
 * <p>钩子调用约定：</p>
 * <ul>
 *     <li>{@link #beforeAcquire(Object)} 在成员交给调用方之前调用（新获取的成员和复用的成员都会调用），
 *     返回 {@code false} 或抛异常表示成员不可用：空闲成员会被释放并重试，新获取的成员会被释放并使本次借用失败。</li>
 *     <li>{@link #afterAcquire(Object)} / {@link #afterRelease(Object)} 是观察钩子，异常会被隔离记录，
 *     不影响借用/归还结果。</li>
 *     <li>{@link #beforeRelease(Object)} 在成员回池之前调用，返回 {@code false} 或抛异常表示成员应被释放，
 *     不会回收到空闲队列。</li>
 * </ul>
 *
 * <p>所有钩子在池主锁之外执行；实现必须保证线程安全，且不要在同一钩子内重入调用同一个池的
 * {@code acquire/release}。</p>
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public interface PoolMemberFactory<T> {

    /**
     * 获取一个成员资源。
     *
     * <p>实现方可以创建新资源，也可以从底层对象池/缓存中取得已有资源，由业务方自行决定。</p>
     *
     * @return 可用成员
     * @throws Exception 获取失败
     */
    T acquire() throws Exception;

    /**
     * 释放一个成员资源。
     *
     * <p>实现方可以关闭/销毁资源，也可以归还给底层对象池/缓存，由业务方自行决定。</p>
     *
     * @param member 待释放成员
     * @throws Exception 释放失败
     */
    void release(T member) throws Exception;

    /**
     * 借用前钩子：校验、激活或重置成员
     *
     * @param member 待借用成员
     * @return {@code true} 表示可用；{@code false} 表示不可用
     * @throws Exception 校验/激活失败，等价于返回 {@code false}
     */
    default boolean beforeAcquire(T member) throws Exception {
        return true;
    }

    /**
     * 借用成功后的观察钩子
     *
     * @param member 已借出的成员
     */
    default void afterAcquire(T member) {
    }

    /**
     * 归还前钩子：回滚、清理或重置成员
     *
     * @param member 待归还成员
     * @return {@code true} 表示可以回池；{@code false} 表示应释放
     * @throws Exception 清理失败，等价于返回 {@code false}
     */
    default boolean beforeRelease(T member) throws Exception {
        return true;
    }

    /**
     * 归还完成后的观察钩子
     *
     * @param member 已归还的成员
     */
    default void afterRelease(T member) {
    }
}
