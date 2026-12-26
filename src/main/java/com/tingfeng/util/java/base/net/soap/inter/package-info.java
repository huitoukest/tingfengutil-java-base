/**
 * SOAP 模块的可插拔 SPI：Body 载荷编解码与 WSDL 解析。
 *
 * <p>{@link com.tingfeng.util.java.base.net.soap.inter.SoapPayloadCodec} 仅操作 {@code soap:Body}
 * 内部内容（写入时不维护信封边界，读取时 reader 定位于 Body 首子元素或空 Body 的 END_ELEMENT）；
 * {@link com.tingfeng.util.java.base.net.soap.inter.WsdlParser} 解析 http/https/file/本地路径的
 * WSDL 1.1/2.0，结果交由 {@link com.tingfeng.util.java.base.net.soap.SoapClient} 缓存。</p>
 *
 * @author huitoukest
 */
package com.tingfeng.util.java.base.net.soap.inter;
