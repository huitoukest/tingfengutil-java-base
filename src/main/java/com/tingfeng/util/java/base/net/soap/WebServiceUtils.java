package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * SOAP 快捷静态门面（无静态可变配置，全部方法委托给共享的 {@link SoapClient#defaultClient()}）。
 *
 * <p>默认 SOAP 1.2、UTF-8；需要自定义版本、端点、HTTP 客户端、附件限制或 WSDL 缓存时，
 * 请自行构建 {@link SoapClient} 与 {@link SoapCall}。异常语义见 {@link SoapClient}；
 * 返回的 {@link SoapResponse} 为一次性对象，含 MTOM 附件时必须调用 {@link SoapResponse#close()}。</p>
 *
 * @author huitoukest
 */
public final class WebServiceUtils {

    private WebServiceUtils() {
    }

    /**
     * 返回共享的默认客户端（不可变、线程安全；SOAP 1.2、net 默认 HttpClient 与默认附件限制）。
     */
    public static SoapClient defaultClient() {
        return SoapClient.defaultClient();
    }

    /**
     * 同步调用并物化为一次性 {@link SoapResponse}，语义同 {@link SoapClient#call(SoapCall)}。
     */
    public static SoapResponse call(SoapCall call) {
        return SoapClient.defaultClient().call(call);
    }

    /**
     * 同步调用并流式提取 Body，语义同 {@link SoapClient#call(SoapCall, SoapPayloadMapper)}。
     */
    public static <T> T call(SoapCall call, SoapPayloadMapper<T> mapper) {
        return SoapClient.defaultClient().call(call, mapper);
    }

    /**
     * 异步调用并物化响应，语义同 {@link SoapClient#callAsync(SoapCall)}。
     */
    public static CompletableFuture<SoapResponse> callAsync(SoapCall call) {
        return SoapClient.defaultClient().callAsync(call);
    }

    /**
     * 异步调用并流式提取 Body，语义同 {@link SoapClient#callAsync(SoapCall, SoapPayloadMapper)}。
     */
    public static <T> CompletableFuture<T> callAsync(SoapCall call, SoapPayloadMapper<T> mapper) {
        return SoapClient.defaultClient().callAsync(call, mapper);
    }

    /**
     * SOAP 1.2 动态调用快捷入口；{@code params} 中值为 null 的条目在序列化时跳过。
     *
     * @throws SoapException 信封/MIME 编解码或配置错误
     */
    public static SoapResponse post(String endpoint, String namespace, String operation,
                                    Map<String, ?> params) {
        return post(SoapVersion.SOAP_1_2, endpoint, namespace, operation, params);
    }

    /**
     * 指定 SOAP 版本的动态调用快捷入口；参数值支持类型及 null 跳过规则见 {@link SoapCall.Param}。
     *
     * @throws SoapException 信封/MIME 编解码或配置错误
     */
    public static SoapResponse post(SoapVersion version, String endpoint, String namespace,
                                    String operation, Map<String, ?> params) {
        SoapCall.Builder builder = SoapCall.builder()
                .soapVersion(version)
                .endpoint(endpoint)
                .namespace(namespace)
                .operation(operation);
        if (params != null) {
            for (Map.Entry<String, ?> entry : params.entrySet()) {
                builder.param(entry.getKey(), entry.getValue());
            }
        }
        return SoapClient.defaultClient().call(builder.build());
    }

    /**
     * 获取（带缓存）WSDL 定义（自动识别 WSDL 1.1 / 2.0），语义同 {@link SoapClient#wsdl(String)}。
     */
    public static WsdlDefinition wsdl(String location) {
        return SoapClient.defaultClient().wsdl(location);
    }

    /**
     * 基于共享默认客户端创建 WSDL 驱动客户端。
     */
    public static WsdlClient wsdlClient(String location) {
        return SoapClient.defaultClient().wsdlClient(location);
    }

    /**
     * 创建 JAXB 注解接口代理（endpoint 取 {@code @SoapService.endpoint} 或默认客户端配置）。
     *
     * @throws SoapException JAXB 不可用（JDK 9+ 需补齐 JAXB API 与运行时）或代理创建失败
     */
    public static <T> T proxy(Class<T> serviceInterface) {
        return SoapClient.defaultClient().proxy(serviceInterface);
    }

    /**
     * 创建 JAXB 注解接口代理并指定 endpoint；JAXB 缺失语义同 {@link #proxy(Class)}。
     */
    public static <T> T proxy(Class<T> serviceInterface, String endpoint) {
        return SoapClient.defaultClient().proxy(serviceInterface, endpoint);
    }
}
