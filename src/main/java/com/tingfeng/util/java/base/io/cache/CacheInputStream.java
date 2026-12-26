package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.CacheStreamException;
import com.tingfeng.util.java.base.io.cache.store.CleanResult;

import java.io.IOException;
import java.io.InputStream;

/**
 * 支持随机定位、范围打开与缓存清理的缓存输入流抽象基类。
 *
 * @author huitoukest
 */
public abstract class CacheInputStream extends InputStream {

    private long markedPosition = -1;

    /**
     * 获取总长度，未知返回 -1。
     *
     * @return 总长度或 -1
     */
    public abstract long getTotalLength();

    /**
     * 尝试探测总长度。
     *
     * @return 总长度已知且大于 0 时返回 true
     */
    public abstract boolean ensureTotalLength();

    /**
     * 获取当前读取位置。
     *
     * @return 绝对偏移
     */
    public abstract long getPosition();

    /**
     * 定位到绝对偏移。
     *
     * @param position 目标绝对偏移
     * @throws IOException 定位失败
     */
    public abstract void seek(long position) throws IOException;

    /**
     * 打开指定区间（使用默认缓存策略）。
     *
     * @param start 起点（含）
     * @param endExclusive 终点（不含），null 到 EOF
     * @return 区间输入流
     * @throws IOException 打开失败
     */
    public abstract InputStream open(long start, Long endExclusive) throws IOException;

    /**
     * 打开指定区间。
     *
     * @param start 起点（含）
     * @param endExclusive 终点（不含），null 到 EOF
     * @param useCache 是否使用块缓存
     * @return 区间输入流
     * @throws IOException 打开失败
     */
    public abstract InputStream open(long start, Long endExclusive, boolean useCache)
            throws IOException;

    /**
     * 取消全部在途请求，唤醒阻塞读。
     */
    public abstract void cancel();

    /**
     * 取消当前在途请求（单流抢占场景）。
     */
    public void abortCurrentRequest() {
    }

    /**
     * 开始一次新请求（单流抢占场景）。
     */
    public void beginRequest() {
    }

    /**
     * 清理指定区间缓存。
     *
     * @param start 起点（含）
     * @param endExclusive 终点（不含），null 到末尾
     * @return 清理结果
     */
    public abstract CleanResult cleanRange(long start, Long endExclusive);

    /**
     * 清理全部缓存。
     *
     * @return 清理结果
     */
    public abstract CleanResult cleanAll();

    /**
     * 按指定缓存策略读取数据。
     *
     * @param b 目标数组
     * @param off 起始偏移
     * @param len 读取长度
     * @param useCache 是否使用块缓存
     * @return 实际读取字节数，-1 表示 EOF
     * @throws IOException 读取失败
     */
    public abstract int read(byte[] b, int off, int len, boolean useCache) throws IOException;

    @Override
    public abstract int read(byte[] b, int off, int len) throws IOException;

    @Override
    public int read() throws IOException {
        byte[] b = new byte[1];
        int n = read(b, 0, 1);
        return n < 0 ? -1 : (b[0] & 0xFF);
    }

    /**
     * 读取单字节并按指定缓存策略执行。
     *
     * @param useCache 是否使用块缓存
     * @return 字节值 0 到 255，-1 表示 EOF
     * @throws IOException 读取失败
     */
    public int read(boolean useCache) throws IOException {
        byte[] b = new byte[1];
        int n = read(b, 0, 1, useCache);
        return n < 0 ? -1 : (b[0] & 0xFF);
    }

    @Override
    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    /**
     * 按指定缓存策略读取数据。
     *
     * @param b 目标数组
     * @param useCache 是否使用块缓存
     * @return 实际读取字节数，-1 表示 EOF
     * @throws IOException 读取失败
     */
    public int read(byte[] b, boolean useCache) throws IOException {
        return read(b, 0, b.length, useCache);
    }

    @Override
    public long skip(long n) throws IOException {
        if (n <= 0) {
            return 0;
        }
        long pos = getPosition();
        long target = n > Long.MAX_VALUE - pos ? Long.MAX_VALUE : pos + n;
        long total = getTotalLength();
        if (total >= 0) {
            target = Math.min(target, total);
        }
        if (target <= pos) {
            return 0;
        }
        seek(target);
        return target - pos;
    }

    @Override
    public int available() throws IOException {
        return 0;
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    @Override
    public synchronized void mark(int readlimit) {
        markedPosition = getPosition();
    }

    @Override
    public synchronized void reset() throws IOException {
        if (markedPosition < 0) {
            throw new CacheStreamException("mark not set");
        }
        seek(markedPosition);
    }
}
