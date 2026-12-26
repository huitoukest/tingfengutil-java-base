package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.inter.WsdlParser;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/**
 * 线程安全的 WSDL 缓存（single-flight、可选 TTL、最大条目数上限）。
 *
 * <p>同一 location 的并发首次请求通过 {@link ConcurrentHashMap#putIfAbsent} 与
 * {@link java.util.concurrent.CompletableFuture} 只触发一次 {@link WsdlParser#parse(String, HttpClient)}，
 * 其余线程等待同一 future。解析失败立即移除条目并唤醒等待者，不缓存负面结果；
 * TTL 到期（{@code ttlMillis > 0}）时按 CAS 移除后重解析，{@code 0} 表示永不过期。
 * 超出 {@code maxEntries} 时淘汰最早完成的成功条目。返回的 {@link WsdlDefinition} 不可变，可并发共享。</p>
 *
 * @author huitoukest
 */
public final class WsdlCache {

    private final HttpClient httpClient;
    private final WsdlParser parser;
    private final int maxEntries;
    private final long ttlMillis;
    private final ConcurrentHashMap<String, CacheEntry> entries =
            new ConcurrentHashMap<String, CacheEntry>();

    /**
     * 使用默认 {@link StaxWsdlParser} 构造缓存；要求 {@code maxEntries >= 1}、{@code ttlMillis >= 0}。
     */
    public WsdlCache(HttpClient httpClient, int maxEntries, long ttlMillis) {
        this(httpClient, new StaxWsdlParser(httpClient), maxEntries, ttlMillis);
    }

    /**
     * 使用自定义 {@link WsdlParser} 构造缓存；参数均非空/合法。
     */
    public WsdlCache(HttpClient httpClient, WsdlParser parser, int maxEntries, long ttlMillis) {
        if (httpClient == null) {
            throw new IllegalArgumentException("httpClient must not be null");
        }
        if (parser == null) {
            throw new IllegalArgumentException("parser must not be null");
        }
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be >= 1");
        }
        if (ttlMillis < 0) {
            throw new IllegalArgumentException("ttlMillis must be >= 0");
        }
        this.httpClient = httpClient;
        this.parser = parser;
        this.maxEntries = maxEntries;
        this.ttlMillis = ttlMillis;
    }

    /**
     * 获取（必要时解析）指定位置的 WSDL 定义；并发同键 single-flight，
     * 等待被打断时恢复中断标志并抛 {@link SoapException}，解析异常统一包装为 {@link SoapException}。
     */
    public WsdlDefinition get(String location) {
        if (location == null || location.trim().length() == 0) {
            throw new IllegalArgumentException("wsdl location must not be null or empty");
        }
        String key = location.trim();
        while (true) {
            CacheEntry existing = entries.get(key);
            if (existing != null) {
                if (isExpired(existing)) {
                    if (entries.remove(key, existing)) {
                        continue;
                    }
                }
                try {
                    return existing.future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SoapException("interrupted while waiting for WSDL parse: " + key, e);
                } catch (ExecutionException e) {
                    entries.remove(key, existing);
                    throw wrap(key, e.getCause());
                }
            }

            CacheEntry created = new CacheEntry();
            CacheEntry previous = entries.putIfAbsent(key, created);
            if (previous != null) {
                continue;
            }
            try {
                WsdlDefinition definition = parser.parse(key, httpClient);
                evictIfNeeded();
                created.future.complete(definition);
                return definition;
            } catch (Throwable t) {
                entries.remove(key, created);
                created.future.completeExceptionally(t);
                throw wrap(key, t);
            }
        }
    }

    /**
     * 清空缓存（不影响正在进行中的解析 future 的既有持有者）。
     */
    public void clear() {
        entries.clear();
    }

    /**
     * 判断是否超过 TTL（{@code ttlMillis <= 0} 视为不过期）。
     */
    private boolean isExpired(CacheEntry entry) {
        return ttlMillis > 0L
                && System.currentTimeMillis() - entry.createdAtMillis >= ttlMillis;
    }

    /**
     * 超过 {@code maxEntries} 时淘汰创建时间最早且已成功完成的条目（跳过进行中的解析）。
     */
    private void evictIfNeeded() {
        if (entries.size() <= maxEntries) {
            return;
        }
        String oldestKey = null;
        CacheEntry oldest = null;
        for (Map.Entry<String, CacheEntry> item : entries.entrySet()) {
            CacheEntry entry = item.getValue();
            if (!entry.future.isDone() || entry.future.isCompletedExceptionally()) {
                continue;
            }
            if (oldest == null || entry.createdAtMillis < oldest.createdAtMillis) {
                oldest = entry;
                oldestKey = item.getKey();
            }
        }
        if (oldestKey != null) {
            entries.remove(oldestKey, oldest);
        }
    }

    private static SoapException wrap(String key, Throwable cause) {
        if (cause instanceof SoapException) {
            return (SoapException) cause;
        }
        return new SoapException("failed to parse WSDL: " + key, cause);
    }

    private static final class CacheEntry {
        private final CompletableFuture<WsdlDefinition> future = new CompletableFuture<WsdlDefinition>();
        private final long createdAtMillis = System.currentTimeMillis();
    }
}
