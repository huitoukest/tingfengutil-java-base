package com.tingfeng.util.java.base.io.cache;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/**
 * 可范围读取的数据源接口。
 * 上游实现需保证 open(start, endExclusive) 返回的数据从绝对偏移 start 对齐，
 * 允许提前 EOF（缓存流层会检测并断点续传）。
 *
 * @author huitoukest
 */
public interface RangeDataSource extends Closeable {

    /**
     * 获取数据总长度，未知时返回 -1。
     *
     * @return 总长度或 -1
     */
    long getTotalLength();

    /**
     * 尝试探测并确认总长度。
     *
     * @return 总长度已知且大于 0 时返回 true
     */
    default boolean ensureTotalLength() {
        return getTotalLength() > 0;
    }

    /**
     * 打开半开区间 [start, endExclusive) 的读取流。
     *
     * @param start 起点（含）
     * @param endExclusive 终点（不含），null 表示读到 EOF
     * @return 从 start 对齐的输入流
     * @throws IOException 打开失败
     */
    InputStream open(long start, Long endExclusive) throws IOException;

    /**
     * 打开从 start 到 EOF 的读取流。
     *
     * @param start 起点（含）
     * @return 从 start 对齐的输入流
     * @throws IOException 打开失败
     */
    default InputStream open(long start) throws IOException {
        return open(start, null);
    }

    /**
     * 取消全部在途请求，唤醒阻塞读。
     */
    void cancel();

    /**
     * 取消当前在途请求（单流抢占场景）。
     */
    default void abortCurrentRequest() {
    }

    /**
     * 开始一次新请求（单流抢占场景）。
     */
    default void beginRequest() {
    }

    @Override
    void close() throws IOException;
}
