package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapException;

import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 线程安全的 {@link JAXBContext} 缓存，键为（ClassLoader 身份 + 去重排序后的类名集合），
 * 因此类传入顺序无关，但不同类加载器的同名类不会串用。
 *
 * <p>借助 {@link ConcurrentHashMap#computeIfAbsent} 保证同一键的上下文创建 single-flight。
 * {@code JAXBContext} 创建开销高且线程安全，可缓存复用；{@code Marshaller} 与
 * {@code Unmarshaller} 非线程安全，始终每次调用新建、不共享。</p>
 *
 * <p>本类引用 JAXB 类型，只应在 {@link JaxbSupport#requireAvailable()} 通过后加载。</p>
 *
 * @author huitoukest
 */
public final class JaxbContextCache {

    private final ConcurrentHashMap<CacheKey, JAXBContext> contexts = new ConcurrentHashMap<CacheKey, JAXBContext>();

    /**
     * 构造独立缓存；要求 JAXB 可用。
     */
    public JaxbContextCache() {
        JaxbSupport.requireAvailable();
    }

    /**
     * 返回进程级共享缓存（懒加载单例）。
     */
    public static JaxbContextCache shared() {
        return Holder.INSTANCE;
    }

    /**
     * 按一个或多个类获取（必要时创建）{@link JAXBContext}，等价于 {@link #getContext(Collection)}。
     */
    public JAXBContext getContext(Class<?>... classes) {
        if (classes == null || classes.length == 0) {
            throw new IllegalArgumentException("at least one JAXB class is required");
        }
        return getContext(Arrays.asList(classes));
    }

    /**
     * 按类集合获取 {@link JAXBContext}；集合先按类名去重排序，再以首个非空 ClassLoader 作为键的一部分。
     * 创建失败统一包装为 {@link SoapException}。
     */
    public JAXBContext getContext(Collection<Class<?>> classes) {
        if (classes == null || classes.isEmpty()) {
            throw new IllegalArgumentException("at least one JAXB class is required");
        }
        JaxbSupport.requireAvailable();
        Map<String, Class<?>> byName = new LinkedHashMap<String, Class<?>>();
        for (Class<?> type : classes) {
            if (type == null) {
                throw new IllegalArgumentException("JAXB class must not be null");
            }
            byName.put(type.getName(), type);
        }
        if (byName.isEmpty()) {
            throw new IllegalArgumentException("at least one JAXB class is required");
        }
        String[] names = byName.keySet().toArray(new String[byName.size()]);
        Arrays.sort(names);
        ClassLoader loader = firstClassLoader(byName.values());
        final CacheKey key = new CacheKey(loader, names);
        final List<Class<?>> sortedClasses = new ArrayList<Class<?>>(names.length);
        for (String name : names) {
            sortedClasses.add(byName.get(name));
        }
        try {
            return contexts.computeIfAbsent(key, new java.util.function.Function<CacheKey, JAXBContext>() {
                @Override
                public JAXBContext apply(CacheKey ignored) {
                    try {
                        return JAXBContext.newInstance(sortedClasses.toArray(new Class<?>[sortedClasses.size()]));
                    } catch (JAXBException e) {
                        throw new SoapException("Failed to create JAXBContext for " + Arrays.toString(names), e);
                    }
                }
            });
        } catch (SoapException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SoapException("Failed to create JAXBContext for " + Arrays.toString(names), e);
        }
    }

    /**
     * 当前缓存的上下文数量。
     */
    public int size() {
        return contexts.size();
    }

    /**
     * 清空缓存；不影响已取得 {@link JAXBContext} 的调用方。
     */
    public void clear() {
        contexts.clear();
    }

    /**
     * 取第一个非 {@code null} 的类加载器；全为 bootstrap 时返回 {@code null}。
     */
    private static ClassLoader firstClassLoader(Collection<Class<?>> classes) {
        for (Class<?> type : classes) {
            ClassLoader loader = type.getClassLoader();
            if (loader != null) {
                return loader;
            }
        }
        return null; // bootstrap 类加载器
    }

    /**
     * 缓存键：ClassLoader 按身份比较（{@code ==}），类名数组按内容比较，哈希预先缓存。
     */
    private static final class CacheKey {
        private final ClassLoader loader;
        private final String[] names;
        private final int hash;

        private CacheKey(ClassLoader loader, String[] names) {
            this.loader = loader;
            this.names = names;
            int h = names.length;
            for (String name : names) {
                h = 31 * h + name.hashCode();
            }
            h = 31 * h + System.identityHashCode(loader);
            this.hash = h;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof CacheKey)) {
                return false;
            }
            CacheKey other = (CacheKey) obj;
            return this.loader == other.loader && Arrays.equals(this.names, other.names);
        }
    }

    private static final class Holder {
        private static final JaxbContextCache INSTANCE = new JaxbContextCache();
    }
}
