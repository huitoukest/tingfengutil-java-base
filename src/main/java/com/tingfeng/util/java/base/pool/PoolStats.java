package com.tingfeng.util.java.base.pool;

/**
 * 池统计快照，不可变对象。
 *
 * @author huitoukest
 */
public final class PoolStats {

    private final int corePoolSize;
    private final int maximumPoolSize;
    private final int poolSize;
    private final int activeCount;
    private final int idleCount;
    private final int waitQueueSize;
    private final int pendingAcquireCount;
    private final int largestPoolSize;
    private final long acquiredCount;
    private final long releasedCount;

    public PoolStats(int corePoolSize, int maximumPoolSize, int poolSize, int activeCount, int idleCount,
                     int waitQueueSize, int pendingAcquireCount, int largestPoolSize,
                     long acquiredCount, long releasedCount) {
        this.corePoolSize = corePoolSize;
        this.maximumPoolSize = maximumPoolSize;
        this.poolSize = poolSize;
        this.activeCount = activeCount;
        this.idleCount = idleCount;
        this.waitQueueSize = waitQueueSize;
        this.pendingAcquireCount = pendingAcquireCount;
        this.largestPoolSize = largestPoolSize;
        this.acquiredCount = acquiredCount;
        this.releasedCount = releasedCount;
    }

    public int getCorePoolSize() {
        return corePoolSize;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    public int getPoolSize() {
        return poolSize;
    }

    public int getActiveCount() {
        return activeCount;
    }

    public int getIdleCount() {
        return idleCount;
    }

    public int getWaitQueueSize() {
        return waitQueueSize;
    }

    /**
     * 正在进行中的成员获取数量（已向来源发出获取、尚未加入池）
     *
     * @return 进行中的获取数量
     */
    public int getPendingAcquireCount() {
        return pendingAcquireCount;
    }

    public int getLargestPoolSize() {
        return largestPoolSize;
    }

    /**
     * 从来源成功获取成员并加入池的累计次数
     *
     * @return 累计获取成员数
     */
    public long getAcquiredCount() {
        return acquiredCount;
    }

    /**
     * 向来源释放成员的累计次数
     *
     * @return 累计释放成员数
     */
    public long getReleasedCount() {
        return releasedCount;
    }

    @Override
    public String toString() {
        return "PoolStats{" + "corePoolSize=" + corePoolSize
                + ", maximumPoolSize=" + maximumPoolSize
                + ", poolSize=" + poolSize
                + ", activeCount=" + activeCount
                + ", idleCount=" + idleCount
                + ", waitQueueSize=" + waitQueueSize
                + ", pendingAcquireCount=" + pendingAcquireCount
                + ", largestPoolSize=" + largestPoolSize
                + ", acquiredCount=" + acquiredCount
                + ", releasedCount=" + releasedCount + '}';
    }
}
