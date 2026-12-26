/**
 * SOAP 协议与 MIME/MTOM 的内部实现包（Java 8、零第三方运行时依赖）。
 *
 * <p>本包承载 {@code net.soap} 公开 API 的具体实现，属于跨泳道/跨包的内部实现细节，
 * 而非对外的稳定公共契约；除下述明确标注的内部 SPI 外，应用代码不应直接依赖本包类型，
 * 请通过 {@code com.tingfeng.util.java.base.net.soap} 下的入口类使用功能：</p>
 *
 * <ul>
 *   <li>XML/信封层：{@code SoapXmlSupport}（加固 StAX 工厂 ThreadLocal 缓存）、
 *       {@code StaxSoapEnvelopeCodec}（SOAP 1.1/1.2 信封编解码）、
 *       {@code RawXmlCodec}（原始 XML 载荷）。</li>
 *   <li>MIME/MTOM 层：{@code MimeMultipartWriter}、{@code MimeMultipartReader}、
 *       {@code SoapAttachmentStore}、{@code SoapMultipartBody}、
 *       {@code DefaultSoapMimeCodec}，以及内部 DTO {@code MimeEncodeRequest} /
 *       {@code MimeEncodeResult} / {@code MimeDecodeResult}。</li>
 *   <li>例外：{@code SoapMimeCodec} 是冻结的内部跨泳道 SPI（核心客户端与 JAXB/附件实现之间的契约），
 *       {@code SoapPayloadCodec} / {@code WsdlParser} 的公开 SPI 位于 {@code net.soap.inter}。</li>
 * </ul>
 *
 * <p>线程安全约定：XML 工厂按线程缓存，reader/writer 每次调用独立创建；解析器与编解码器不共享可变
 * 解析状态、不复用 reader/writer；MIME 编解码为逐部件流式处理且不缓存整个消息体，附件存储复用
 * {@code net.body.BodyStore} 的内存阈值与临时文件机制，临时资源所有权随结果对象或错误路径清理转移。</p>
 *
 * @author huitoukest
 */
package com.tingfeng.util.java.base.net.soap.impl;
