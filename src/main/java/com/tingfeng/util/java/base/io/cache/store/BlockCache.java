package com.tingfeng.util.java.base.io.cache.store;

import java.io.IOException;
import java.io.InputStream;

/**
 * 分块缓存存储抽象。
 *
 * @author huitoukest
 */
public interface BlockCache extends CacheStore {

    /**
     * 返回块大小（字节）。
     *
     * @return 块大小
     */
    long getBlockSize();

    /**
     * 按源数据总长度初始化缓存。
     *
     * @param totalLength 源数据总长度，小于等于 0 表示未知或不缓存
     */
    void initialize(long totalLength);

    /**
     * 判断指定块是否已缓存。
     *
     * @param blockIndex 块索引
     * @return 是否已缓存
     */
    boolean isCached(long blockIndex);

    /**
     * 打开指定块从 offsetInBlock 开始的读取流。
     *
     * @param blockIndex 块索引
     * @param offsetInBlock 块内偏移
     * @return 读取流，不可用或缓存读失败时返回 null
     * @throws IOException 打开流时的 IO 异常
     */
    InputStream openBlock(long blockIndex, int offsetInBlock) throws IOException;

    /**
     * 写入指定块的数据。
     *
     * @param blockIndex 块索引
     * @param data 数据数组
     * @param length 有效数据长度
     */
    void writeBlock(long blockIndex, byte[] data, int length);

    /**
     * 失效指定块。
     *
     * @param blockIndex 块索引
     */
    void invalidateBlock(long blockIndex);

    /**
     * 失效与字节范围重叠的所有缓存块，按整块粒度删除。
     *
     * @param start 起始字节位置（含）
     * @param endExclusive 结束字节位置（不含），null 表示到末尾
     * @return 清理结果
     */
    CleanResult invalidateRange(long start, Long endExclusive);
}
