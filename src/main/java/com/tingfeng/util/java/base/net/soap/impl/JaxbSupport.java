package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapException;

/**
 * 探测可选的 {@code javax.xml.bind} API 是否可用，且不会在默认（JDK 9+）核心路径上加载任何 JAXB 类型。
 *
 * <p>JDK 8 内置 JAXB；JDK 9+ 移除了 Java EE 模块，需要使用 JAXB 绑定/代理的应用须自行加入
 * {@code javax.xml.bind:jaxb-api} 及 JAXB 2.3 运行时（如 {@code org.glassfish.jaxb:jaxb-runtime}）。</p>
 *
 * <p>JAXB 可选加载边界：本类仅以类名字符串探测，字段、描述符与方法签名中均不出现
 * {@code javax.xml.bind} 或 {@code javax.activation} 类型；探测使用
 * {@link Class#forName(String, boolean, ClassLoader)} 且不初始化类，捕获包括 {@link LinkageError}
 * 在内的所有加载失败。</p>
 *
 * @author huitoukest
 */
public final class JaxbSupport {

    /**
     * JAXB 缺失时的可操作依赖提示（JDK 9+ 需补齐 API 与运行时）。
     */
    public static final String MISSING_MESSAGE =
            "JAXB is not available. On JDK 9+ add javax.xml.bind:jaxb-api and a JAXB runtime "
                    + "(e.g. org.glassfish.jaxb:jaxb-runtime) to the classpath.";

    private static final String JAXB_CONTEXT_CLASS = "javax.xml.bind.JAXBContext";

    private JaxbSupport() {
    }

    /**
     * 使用调用方线程上下文类加载器探测 {@code javax.xml.bind.JAXBContext} 是否可加载。
     *
     * @return 可加载返回 {@code true}；包括 {@link LinkageError} 在内的任何加载失败返回 {@code false}
     */
    public static boolean isAvailable() {
        return isAvailable(null);
    }

    /**
     * 同 {@link #isAvailable()}，但使用显式类加载器探测（{@code null} 时回退到上下文类加载器）。
     */
    public static boolean isAvailable(ClassLoader loader) {
        try {
            ClassLoader effective = loader != null ? loader : contextClassLoader();
            Class.forName(JAXB_CONTEXT_CLASS, false, effective);
            return true;
        } catch (Throwable ignored) {
            // 吞掉 NoClassDefFoundError、LinkageError、ClassNotFoundException、SecurityException 等，仅以 false 表示不可用
            return false;
        }
    }

    /**
     * JAXB 不可用时抛出带依赖补齐提示的 {@link SoapException}。
     */
    public static void requireAvailable() {
        requireAvailable(null);
    }

    /**
     * 同 {@link #requireAvailable()}，但按指定类加载器探测；是进入 JAXB 相关实现类的前置守卫。
     */
    public static void requireAvailable(ClassLoader loader) {
        if (!isAvailable(loader)) {
            throw new SoapException(MISSING_MESSAGE);
        }
    }

    private static ClassLoader contextClassLoader() {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        return cl != null ? cl : JaxbSupport.class.getClassLoader();
    }
}
