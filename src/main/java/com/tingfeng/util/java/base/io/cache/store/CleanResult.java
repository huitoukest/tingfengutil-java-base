package com.tingfeng.util.java.base.io.cache.store;

/**
 * 缓存清理结果，不可变对象。
 *
 * @author huitoukest
 */
public final class CleanResult {

    private final int deletedCount;
    private final long freedBytes;
    private final int skippedCount;

    public CleanResult(int deletedCount, long freedBytes, int skippedCount) {
        this.deletedCount = deletedCount;
        this.freedBytes = freedBytes;
        this.skippedCount = skippedCount;
    }

    /**
     * 返回空清理结果。
     *
     * @return 空结果
     */
    public static CleanResult empty() {
        return new CleanResult(0, 0L, 0);
    }

    public int getDeletedCount() {
        return deletedCount;
    }

    public long getFreedBytes() {
        return freedBytes;
    }

    public int getSkippedCount() {
        return skippedCount;
    }
}
