package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapCall;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapResponseMeta;
import com.tingfeng.util.java.base.net.soap.inter.SoapPayloadCodec;

import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 原始 XML 动态载荷编解码实现（核心默认路径，不依赖 JAXB，公开 SPI 位于 {@code net.soap.inter}）。
 *
 * <p>写入直接复用 {@link StaxSoapEnvelopeCodec#writeBody}（StAX 转义、xop:Include、base64 与
 * 参数类型规则一致）；读取通过 {@link SoapXmlSupport#captureRemainingBodyXml} 捕获 Body 子元素
 * 片段（保留继承命名空间声明），仅支持 {@code String.class}（片段 XML）与 {@code byte[].class}
 * （按响应字符集编码，缺省 UTF-8），其他类型抛 {@link SoapException}。</p>
 *
 * <p>无实例状态、不持有 reader/writer，可由多线程共享。</p>
 *
 * @author huitoukest
 */
public final class RawXmlCodec implements SoapPayloadCodec {

    /**
     * 按 SOAP 参数/QName 规则流式写出 Body 子元素，复用信封编解码器。
     */
    @Override
    public void writeBody(SoapCall call, XMLStreamWriter writer) throws Exception {
        StaxSoapEnvelopeCodec.writeBody(call, writer);
    }

    /**
     * 将 Body 剩余子元素序列化为 String 或按响应字符集编码的 byte[]，reader 停在 Body END_ELEMENT。
     *
     * @throws SoapException 目标类型既非 String 也非 byte[]
     */
    @Override
    public <T> T readBody(SoapResponseMeta meta, XMLStreamReader reader, Class<T> type) throws Exception {
        if (type == String.class) {
            return type.cast(SoapXmlSupport.captureRemainingBodyXml(reader, null));
        }
        if (type == byte[].class) {
            Charset charset = meta == null || meta.getCharset() == null
                    ? StandardCharsets.UTF_8 : meta.getCharset();
            return type.cast(SoapXmlSupport.captureRemainingBodyXml(reader, null).getBytes(charset));
        }
        throw new SoapException("RawXmlCodec cannot map SOAP payload to "
                + (type == null ? "null" : type.getName()));
    }
}
