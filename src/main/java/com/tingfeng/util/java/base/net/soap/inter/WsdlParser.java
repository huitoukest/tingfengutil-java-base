package com.tingfeng.util.java.base.net.soap.inter;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;

/**
 * WSDL 解析 SPI（默认实现支持 WSDL 1.1 与 WSDL 2.0，并解析 import/include 与内嵌 XSD）。
 *
 * <p>解析结果由 {@link com.tingfeng.util.java.base.net.soap.SoapClient} 缓存；
 * 获取或解析失败时抛 {@link com.tingfeng.util.java.base.net.soap.SoapException}。</p>
 *
 * @author huitoukest
 */
public interface WsdlParser {

    /**
     * 从 {@code http}/{@code https}/{@code file} URL 或本地相对/绝对路径解析 WSDL。
     *
     * @param location WSDL 位置
     * @param httpClient 用于拉取远程 WSDL 的 HTTP 客户端
     * @return 不可变、可并发共享的 WSDL 定义
     * @throws com.tingfeng.util.java.base.net.soap.SoapException 获取或解析失败
     */
    WsdlDefinition parse(String location, HttpClient httpClient);
}
