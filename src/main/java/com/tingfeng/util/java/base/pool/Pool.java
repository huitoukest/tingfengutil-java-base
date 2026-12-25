package com.tingfeng.util.java.base.pool;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 通用资源池契约。成员被借用后必须归还，池负责复用、容量控制、等待队列与生命周期管理。
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public interface Pool<T> extends AutoCloseable {

    /**
     * 借用一个成员。
     *
     * <p>使用配置的 {@code acquireTimeout}：0 表示不限时。等待超时抛
     * {@link com.tingfeng.util.java.base.lang.exception.PoolAcquireTimeoutException}；
     * 队列满且无法扩容抛 {@link com.tingfeng.util.java.base.lang.exception.PoolRejectedException}；
     * 池已关闭抛 {@link com.tingfeng.util.java.base.lang.exception.PoolShutdownException}；
     * 等待被中断时抛 {@link com.tingfeng.util.java.base.lang.exception.PoolException} 并恢复中断标记。</p>
     *
     * <p>超时仅约束在等待队列中的等待时间，不约束工厂 {@code create}、{@code beforeAcquire}
     * 钩子的执行耗时以及空闲成员被拒绝后的重试耗时。</p>
     *
     * <p>若成员交接/创建授权已经先于中断完成，借用可能成功返回成员并保留中断标记。</p>
     *
     * @return 借出的成员
     */
    T acquire();

    /**
     * 在指定超时时间内尝试借用一个成员。
     *
     * <p>超时仅约束在等待队列中的等待时间；0 表示不等待队列，但若策略允许且需要创建成员，
     * 仍可能同步执行创建；成员交接/创建授权先于中断完成时可能成功返回并保留中断标记。</p>
     *
     * @param timeout 超时时间，必须 &gt;= 0；0 表示不等待
     * @param unit    时间单位，不能为 {@code null}
     * @return 借出的成员；等待超时返回 {@code null}
     * @throws IllegalArgumentException timeout 为负
     * @throws com.tingfeng.util.java.base.lang.exception.PoolRejectedException 队列已满且达到最大成员数
     * @throws com.tingfeng.util.java.base.lang.exception.PoolShutdownException 池已关闭
     * @throws com.tingfeng.util.java.base.lang.exception.PoolException 等待被中断（恢复中断标记）
     */
    T tryAcquire(long timeout, TimeUnit unit);

    /**
     * 归还借出的成员。
     *
     * <p>成员按对象身份匹配当前借用记录；不得持有已归还成员的引用进行迟到或重复归还，
     * 否则可能错误归还同一实例的后续借用租约。非法归还（null、非本池或当前未借出）
     * 抛出 {@link IllegalArgumentException} 且不改变池状态。</p>
     *
     * @param member 要归还的成员
     */
    void release(T member);

    /**
     * 借用成员执行回调，并保证回调结束后归还成员
     *
     * @param action 回调
     * @param <R>    返回值类型
     * @return 回调返回值
     */
    <R> R run(Function<? super T, ? extends R> action);

    /**
     * 借用成员执行消费回调，并保证回调结束后归还成员
     *
     * @param action 消费回调
     */
    void accept(Consumer<? super T> action);

    /**
     * 获取当前统计快照
     *
     * @return 统计快照
     */
    PoolStats stats();

    /**
     * 优雅关闭：拒绝新借用；已排队等待者可被归还成员继续服务；空闲成员销毁；全部成员归还后终止。
     */
    void shutdown();

    /**
     * 立即关闭：终止等待者、销毁空闲成员；借出成员在归还时销毁。
     */
    void shutdownNow();

    /**
     * 等待池终止
     *
     * @param timeout 超时时间
     * @param unit    时间单位
     * @return 在超时前终止返回 {@code true}
     * @throws InterruptedException 等待被中断
     */
    boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException;

    /**
     * 是否已关闭（包括正在关闭与已终止）
     *
     * @return 已关闭返回 {@code true}
     */
    boolean isShutdown();

    /**
     * 是否已终止
     *
     * @return 已终止返回 {@code true}
     */
    boolean isTerminated();

    /**
     * 关闭池并等待终止。
     */
    @Override
    void close();
}
