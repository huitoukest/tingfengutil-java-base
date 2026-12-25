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
    private final int pendingCreateCount;
    private final int largestPoolSize;
    private final long createdCount;
    private final long destroyedCount;

    public PoolStats(int corePoolSize, int maximumPoolSize, int poolSize, int activeCount, int idleCount,
                     int waitQueueSize, int pendingCreateCount, int largestPoolSize,
                     long createdCount, long destroyedCount) {
        this.corePoolSize = corePoolSize;
        this.maximumPoolSize = maximumPoolSize;
        this.poolSize = poolSize;
        this.activeCount = activeCount;
        this.idleCount = idleCount;
        this.waitQueueSize = waitQueueSize;
        this.pendingCreateCount = pendingCreateCount;
        this.largestPoolSize = largestPoolSize;
        this.createdCount = createdCount;
        this.destroyedCount = destroyedCount;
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

    public int getPendingCreateCount() {
        return pendingCreateCount;
    }

    public int getLargestPoolSize() {
        return largestPoolSize;
    }

    public long getCreatedCount() {
        return createdCount;
    }

    public long getDestroyedCount() {
        return destroyedCount;
    }

    @Override
    public String toString() {
        return "PoolStats{" + "corePoolSize=" + corePoolSize
                + ", maximumPoolSize=" + maximumPoolSize
                + ", poolSize=" + poolSize
                + ", activeCount=" + activeCount
                + ", idleCount=" + idleCount
                + ", waitQueueSize=" + waitQueueSize
                + ", pendingCreateCount=" + pendingCreateCount
                + ", largestPoolSize=" + largestPoolSize
                + ", createdCount=" + createdCount
                + ", destroyedCount=" + destroyedCount + '}';
    }
}
