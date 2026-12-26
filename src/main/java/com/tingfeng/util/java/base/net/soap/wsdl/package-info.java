/**
 * WSDL 1.1 / 2.0 统一不可变模型。
 *
 * <p>本包以<strong>操作与元素 QName</strong>为中心抽象 SOAP 服务元数据，屏蔽 WSDL 1.1
 * （{@code definitions / portType / binding / service / port / message / part}）与 WSDL 2.0
 * （{@code description / interface / binding / service / endpoint}）的结构差异：</p>
 * <ul>
 *   <li>{@link WsdlVersion}：按根元素命名空间识别规范版本；</li>
 *   <li>{@link WsdlDefinition}：定义入口，持有 targetNamespace 与全部 {@link WsdlPort}；</li>
 *   <li>{@link WsdlPort}：端点地址、SOAP 版本、默认绑定风格与操作索引；</li>
 *   <li>{@link WsdlOperation}：action、style/use、输入输出元素、oneWay、Header、Fault 与子元素元数据；</li>
 *   <li>{@link WsdlHeaderPart}、{@link WsdlFaultInfo}、{@link XsdElementInfo}：Header、Fault 与轻量 XSD 元素描述。</li>
 * </ul>
 *
 * <p>所有模型对象均为不可变且防御性复制，可跨线程共享；通常由解析器构造，经
 * {@link com.tingfeng.util.java.base.net.soap.SoapClient#wsdl(String)} 获取并缓存，
 * 供 {@link com.tingfeng.util.java.base.net.soap.WsdlClient} 动态生成 SOAP 请求。
 * WSDL 1.1 的 message/part 仅在解析期映射到元素 QName，不保留原始定义；模型不构建完整
 * XSD Schema，仅保存元素 QName、类型名、nillable 与直接子元素，以支持 document/literal wrapped
 * 参数映射。仅支持 SOAP {@code literal} 使用方式；RPC/encoded、XSD 校验以及响应
 * Header/Fault 反序列化均不在支持范围内。</p>
 *
 * @author huitoukest
 */
package com.tingfeng.util.java.base.net.soap.wsdl;
