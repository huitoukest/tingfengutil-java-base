package com.tingfeng.util.java.base.net.body;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/**
 * 已完成缓冲的响应体，可能为内存缓冲或临时文件缓冲。
 *
 * <p>{@link #openStream()} 每次返回从起始位置读取的新流，由调用方负责关闭；
 * {@link #close()} 应在调用方关闭所打开的流之后调用，用于删除临时文件并释放资源，幂等且无受检异常。</p>
 *
 * @author huitoukest
 */
public interface StoredBody extends Closeable {

    /**
     * @return 响应体字节数
     */
    long getSize();

    /**
     * @return true 表示内容存放在临时文件中，false 表示存放在内存中
     */
    boolean isFileBacked();

    /**
     * 打开一个新的读取流，从起始位置读取。
     *
     * @return 新的输入流，由调用方关闭
     * @throws IOException 流打开失败，或文件实现已关闭时抛出
     */
    InputStream openStream() throws IOException;

    /**
     * 释放资源并删除临时文件；幂等，不抛受检异常。
     */
    @Override
    void close();
}
