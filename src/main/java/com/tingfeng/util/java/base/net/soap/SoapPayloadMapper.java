package com.tingfeng.util.java.base.net.soap;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;

/**
 * 流式提取 SOAP Body 内容的回调（函数式接口）。
 *
 * <p>{@code payload} 定位：成功响应时位于 Body 首个子元素的 {@code START_ELEMENT}；
 * 若 Body 为空则位于 Body 的 {@code END_ELEMENT}。mapper 只应消费该子元素及其后续同级内容，
 * 不得关闭 reader 或越过 Body 结束边界。响应含 SOAP Fault 时不会调用 mapper，
 * 而是抛 {@link SoapFaultException}。</p>
 *
 * <p>{@link SoapResponseMeta#getAttachments()} 仅在 {@link #map} 执行期间有效；
 * mapper 返回后客户端自动关闭 MTOM 附件及底层临时文件资源，故不应在结果中保留附件引用。
 * 默认 {@code call(call)} 不走 mapper，而是物化为 {@link SoapResponse} 并由调用方关闭。</p>
 *
 * @param <T> 提取结果类型
 * @author huitoukest
 */
@FunctionalInterface
public interface SoapPayloadMapper<T> {

    /**
     * 从当前 reader 位置流式读取 Body 内容。
     *
     * @param meta 响应元信息（含 HTTP 状态/头、字符集、SOAP 版本与 MTOM 附件）
     * @param payload 定位于 Body 首子元素 START_ELEMENT 或空 Body 的 END_ELEMENT
     * @return 提取结果
     * @throws IOException 读取失败
     * @throws XMLStreamException XML 解析失败
     * @throws SoapFaultException 响应含 SOAP Fault（由客户端先行抛出）
     */
    T map(SoapResponseMeta meta, XMLStreamReader payload) throws IOException, XMLStreamException;
}
