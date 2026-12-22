package com.tingfeng.util.java.base.net.transport;

import java.io.IOException;

/**
 * HTTP 传输层 SPI：只负责单跳收发、连接复用与 TLS/连接参数
 *
 * 不负责自动重定向、解压、格式转换与状态校验。
 *
 * @author huitoukest
 */
public interface HttpTransport {

    /**
     * 执行单跳 HTTP 请求
     *
     * @param request 已解析的传输请求
     * @return 传输响应（调用方负责 close）
     * @throws IOException 传输失败
     */
    TransportResponse execute(TransportRequest request) throws IOException;
}
