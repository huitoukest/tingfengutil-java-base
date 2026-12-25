package com.tingfeng.util.java.base.pool;

/**
 * 池成员获取策略。
 *
 * <p>控制当前无空闲成员时，是先进入等待队列还是先继续从 {@link PoolMemberSource#acquire()} 获取成员。</p>
 *
 * <p>{@link #QUEUE_FIRST} 对齐 JDK {@code ThreadPoolExecutor} 默认调度规则：
 * 核心成员满后先进入等待队列，队列也满时才继续获取成员到最大成员数。</p>
 *
 * <p>{@link #MAX_MEMBER_FIRST} 对齐经典资源池/连接池借用规则：
 * 核心成员满后先继续获取成员到最大成员数，最大成员满后才进入等待队列。</p>
 *
 * @author huitoukest
 */
public enum MemberAcquirePolicy {

    /**
     * 核心满 -> 等待队列 -> 队列满继续获取到最大 -> 拒绝
     */
    QUEUE_FIRST,

    /**
     * 核心满 -> 继续获取到最大 -> 最大满后进入等待队列 -> 队列满拒绝
     */
    MAX_MEMBER_FIRST
}
