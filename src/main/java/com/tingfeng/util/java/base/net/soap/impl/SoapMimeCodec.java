package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;

import java.io.IOException;
import java.io.InputStream;

/**
 * MIME/MTOM 编解码内部 SPI（本包中唯一对外暴露的冻结跨泳道契约：核心客户端与附件层实现/调用）。
 *
 * <p>约定：{@code encode} 返回流式请求体与实际 {@code multipart/related} Content-Type
 * （含 SOAP 1.1/1.2 的 start-info 及 1.2 action）；{@code decode} 按 {@code start} 定位根部件、
 * 按限制流式解析附件并复用 {@code net.body} 存储，成功时把临时资源所有权交给
 * {@link MimeDecodeResult}，异常时自行清理。实现须无共享可变解析状态，可被多线程调用。</p>
 *
 * @author huitoukest
 */
public interface SoapMimeCodec {

    /**
     * 将 SOAP 信封与附件编码为 MTOM 请求体。
     *
     * @param request 信封字节、版本、action、附件、限制与进度回调
     * @return 流式请求体与 Content-Type
     * @throws SoapException 参数或限制非法
     */
    MimeEncodeResult encode(MimeEncodeRequest request);

    /**
     * 流式解码 {@code multipart/related} 响应（root XML + 附件 + 清理句柄）。
     *
     * @param meta   HTTP 响应元信息（含 multipart/related Content-Type 与 boundary）
     * @param body   响应体流（不由实现关闭）
     * @param limits 附件/MIME 限制，null 时取默认值
     * @return 解码结果，调用方负责关闭以释放临时资源
     * @throws IOException  读取或落盘失败
     * @throws SoapException Content-Type/根部件/限制非法
     */
    MimeDecodeResult decode(ResponseMeta meta, InputStream body, SoapAttachmentLimits limits) throws IOException;
}
