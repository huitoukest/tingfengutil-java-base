package com.tingfeng.util.java.base.net;

import java.io.IOException;

/**
 * 按行流式消费回调
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface LineConsumer {

    /**
     * 处理一行文本（不含行结束符）
     *
     * @param lineNumber 行号，从 1 开始
     * @param line       行内容
     * @return true 继续读取，false 停止读取
     * @throws IOException 回调 IO 异常
     */
    boolean onLine(long lineNumber, String line) throws IOException;
}
