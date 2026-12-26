package com.tingfeng.util.java.base.net.soap.inter;

import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapResponseMeta;

import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;

/**
 * SOAP Body 载荷编解码 SPI（Raw XML / JAXB 等可插拔绑定）。
 *
 * <p>实现只负责 {@code soap:Body} 内部内容，不得写出信封或 Body 起止标签；
 * 编解码失败建议抛 {@link com.tingfeng.util.java.base.net.soap.SoapException}。</p>
 *
 * @author huitoukest
 */
public interface SoapPayloadCodec {

    /**
     * 写出 SOAP Body 的内容（不含 {@code soap:Body} 标签本身，由框架维护元素边界与 UTF-8 编码）。
     *
     * @throws Exception 序列化失败
     */
    void writeBody(SoapCall call, XMLStreamWriter writer) throws Exception;

    /**
     * 从 SOAP Body 读取并转换为目标类型；调用时 {@code reader} 定位于 Body 首个子元素的
     * {@code START_ELEMENT}，若 Body 为空则位于 Body 的 {@code END_ELEMENT}。
     *
     * @throws Exception 反序列化失败
     */
    <T> T readBody(SoapResponseMeta meta, XMLStreamReader reader, Class<T> type) throws Exception;
}
