package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapClient;
import com.tingfeng.util.java.base.net.soap.SoapException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 创建 JAXB 注解驱动 SOAP 代理的入口，在默认（JDK 9+ 无 JAXB）核心路径上不链接任何 JAXB 类。
 *
 * <p>JAXB 可选加载边界：先用 {@link JaxbSupport#requireAvailable()} 以纯类名字符串探测
 * {@code javax.xml.bind.JAXBContext}，仅在可用时反射加载 {@code JaxbProxySupport}；
 * 本类与 {@link JaxbSupport} 的字段、方法签名中均无 JAXB 类型。若加载期出现
 * {@link LinkageError}（或反射调用原因链中的 {@link LinkageError}），转换为带
 * {@link JaxbSupport#MISSING_MESSAGE} 依赖补齐指引的 {@link SoapException}。</p>
 *
 * @author huitoukest
 */
public final class ProxyFactory {

    private static final String PROXY_SUPPORT_CLASS =
            "com.tingfeng.util.java.base.net.soap.impl.JaxbProxySupport";

    private ProxyFactory() {
    }

    /**
     * 创建服务接口代理；{@code endpoint} 为可选的显式端点覆盖（{@code null} 时按注解/客户端解析）。
     * 要求 {@code client} 非空且 {@code serviceInterface} 为接口。
     */
    public static <T> T create(SoapClient client, Class<T> serviceInterface, String endpoint) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (serviceInterface == null || !serviceInterface.isInterface()) {
            throw new IllegalArgumentException("serviceInterface must be an interface");
        }
        JaxbSupport.requireAvailable();
        try {
            Class<?> support = Class.forName(PROXY_SUPPORT_CLASS, true, ProxyFactory.class.getClassLoader());
            Method create = support.getMethod("create", SoapClient.class, Class.class, String.class);
            Object proxy = create.invoke(null, client, serviceInterface, endpoint);
            return serviceInterface.cast(proxy);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SoapException) {
                throw (SoapException) cause;
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new SoapException("Failed to create SOAP proxy for " + serviceInterface.getName(), cause);
        } catch (LinkageError e) {
            throw new SoapException(JaxbSupport.MISSING_MESSAGE, e);
        } catch (ReflectiveOperationException e) {
            Throwable cause = e.getCause();
            if (cause instanceof LinkageError) {
                throw new SoapException(JaxbSupport.MISSING_MESSAGE, cause);
            }
            throw new SoapException("Failed to create SOAP proxy for " + serviceInterface.getName(), e);
        }
    }
}
