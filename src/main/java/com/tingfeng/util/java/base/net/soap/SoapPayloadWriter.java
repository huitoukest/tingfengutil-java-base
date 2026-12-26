package com.tingfeng.util.java.base.net.soap;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * 将 XML 片段内容写入 StAX 输出流的回调（函数式接口）。
 *
 * <p>只负责写入外层元素「内部」内容，不得写 XML 声明、关闭 writer 或闭合外层元素，
 * 外层开始/结束标签由框架维护。具体边界取决于使用场景：</p>
 * <ul>
 *   <li>{@link SoapCall.Builder#payload(SoapPayloadWriter)}：位于 {@code soap:Body} 内部；</li>
 *   <li>{@link SoapCall.Builder#param(String, SoapPayloadWriter)}：位于参数元素内部；</li>
 *   <li>{@link SoapHeader#of(QName, SoapPayloadWriter)}：位于 Header block 元素内部。</li>
 * </ul>
 *
 * <p>正常 SOAP 信封编码固定为 UTF-8；writer 抛出 {@link XMLStreamException} 时由客户端包装为
 * {@link SoapException}。</p>
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface SoapPayloadWriter {

    /**
     * 在已打开的外层元素内写入 XML 内容。
     *
     * @throws XMLStreamException 写入失败
     */
    void write(XMLStreamWriter writer) throws XMLStreamException;
}
