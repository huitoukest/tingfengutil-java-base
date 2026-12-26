/**
 * 基于 JDK 8+ JAXP/StAX 的 SOAP 核心 API（默认 SOAP 1.2、UTF-8，核心路径不依赖 JAXB/JAX-WS/javax.activation）。
 *
 * <p>入口：{@link com.tingfeng.util.java.base.net.soap.SoapClient}（不可变、线程安全，默认单例见
 * {@link com.tingfeng.util.java.base.net.soap.WebServiceUtils}）配合不可变且可复用的
 * {@link com.tingfeng.util.java.base.net.soap.SoapCall}（含一次性流附件时仅可执行一次）。
 * 普通调用返回一次性 {@link com.tingfeng.util.java.base.net.soap.SoapResponse}，含 MTOM 附件时必须
 * {@code close()}；流式场景使用 {@link com.tingfeng.util.java.base.net.soap.SoapPayloadMapper}，
 * 附件仅在 mapper 回调期间有效。</p>
 *
 * <p>异常约定：SOAP Fault 抛 {@link com.tingfeng.util.java.base.net.soap.SoapFaultException}（优先于 HTTP 状态码）；
 * 无 Fault 的 HTTP 非 2xx 抛 {@link com.tingfeng.util.java.base.net.HttpStatusException}；
 * 协议/编解码/附件限制/WSDL/JAXB 缺失等抛 {@link com.tingfeng.util.java.base.net.soap.SoapException}
 * （非受检）。JDK 9+ 使用 JAXB 代理或 JAXB 编解码时需自行添加 {@code javax.xml.bind:jaxb-api}
 * 与 JAXB 运行时，否则抛出附带依赖提示的 {@code SoapException}。</p>
 *
 * <p>附件由 {@link com.tingfeng.util.java.base.net.soap.SoapAttachment} 表示，请求/响应 MIME 大小受
 * {@link com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits} 约束；
 * SOAP 1.1 的 action 走 {@code SOAPAction} 头，SOAP 1.2 走 {@code Content-Type} 的 action 参数。</p>
 *
 * @author huitoukest
 */
package com.tingfeng.util.java.base.net.soap;
