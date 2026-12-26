package com.tingfeng.util.java.base.net.transport.pool;

/**
 * 连接池统计快照（不可变）。
 *
 * 累计计数（created/reused/closed/evicted）为 {@code long}，
 * 瞬时数量（idle/inUse/totalOpen）为 {@code int}。
 * 其中 createdCount == closedCount + totalOpenCount（关闭中的连接不重复计数），
 * evictedCount 为 idleTimeoutMillis 淘汰的空闲连接数（同时计入 closedCount）。
 *
 * @author huitoukest
 */
public final class ConnectionPoolStats {

    private final long createdCount;
    private final long reusedCount;
    private final long closedCount;
    private final long evictedCount;
    private final int idleCount;
    private final int inUseCount;
    private final int totalOpenCount;

    public ConnectionPoolStats(long createdCount, long reusedCount, long closedCount, long evictedCount,
                     int idleCount, int inUseCount, int totalOpenCount) {
        this.createdCount = createdCount;
        this.reusedCount = reusedCount;
        this.closedCount = closedCount;
        this.evictedCount = evictedCount;
        this.idleCount = idleCount;
        this.inUseCount = inUseCount;
        this.totalOpenCount = totalOpenCount;
    }

    /** 累计新建连接数 */
    public long getCreatedCount() {
        return createdCount;
    }

    /** 累计复用空闲连接数 */
    public long getReusedCount() {
        return reusedCount;
    }

    /** 累计关闭连接数（含空闲淘汰与 transport.close） */
    public long getClosedCount() {
        return closedCount;
    }

    /** 累计空闲超时淘汰连接数 */
    public long getEvictedCount() {
        return evictedCount;
    }

    /** 当前空闲连接数 */
    public int getIdleCount() {
        return idleCount;
    }

    /** 当前在用连接数 */
    public int getInUseCount() {
        return inUseCount;
    }

    /** 当前打开的连接总数（空闲 + 在用） */
    public int getTotalOpenCount() {
        return totalOpenCount;
    }

    @Override
    public String toString() {
        return "ConnectionPoolStats{created=" + createdCount
                + ", reused=" + reusedCount
                + ", closed=" + closedCount
                + ", evicted=" + evictedCount
                + ", idle=" + idleCount
                + ", inUse=" + inUseCount
                + ", totalOpen=" + totalOpenCount + '}';
    }
}
