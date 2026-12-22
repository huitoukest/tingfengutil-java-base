package com.tingfeng.util.java.base.net;

import java.io.IOException;
import java.io.InputStream;

/**
 * 响应体格式转换器
 *
 * 核心只负责状态校验与流生命周期，格式解析（JSON/XML/自定义协议等）由调用方传入 mapper 完成。
 * 传入的 body 为已解压的实时流；mapper 返回或抛异常后核心都会关闭底层流。
 *
 * @param <T> 转换结果类型
 * @author huitoukest
 */
@FunctionalInterface
public interface BodyMapper<T> {

    /**
     * 把响应体转换为目标对象
     *
     * @param meta 响应元信息
     * @param body 响应体实时流（由核心负责关闭）
     * @return 转换结果
     * @throws IOException 读取或解析 IO 异常
     */
    T map(ResponseMeta meta, InputStream body) throws IOException;
}
