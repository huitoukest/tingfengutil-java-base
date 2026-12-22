package com.tingfeng.util.java.base.io.cache;

import com.tingfeng.util.java.base.io.cache.store.FileBlockCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多线程并发文件块缓存输入流实现。
 * 主顺序 read/seek 通过 positionLock 同步；并发主要支持多线程同时 open(range) 并读取各自流。
 * 上游数据源需线程安全。
 *
 * @author huitoukest
 */
public class ConcurrentFileBlockCacheInputStream extends BlockCacheInputStream {

    private final Set<RangeStream> activeStreams = Collections.newSetFromMap(
            new ConcurrentHashMap<RangeStream, Boolean>());

    /**
     * 使用配置解析出的目录创建缓存。
     *
     * @param upstream 上游范围数据源
     * @param config 缓存流配置
     */
    public ConcurrentFileBlockCacheInputStream(RangeDataSource upstream, CacheStreamConfig config) {
        this(upstream, new FileBlockCache(Objects.requireNonNull(config, "config")
                .resolveCacheDir(), config.getBlockSize(), config.getStoreConfig()), config);
    }

    /**
     * 使用指定的文件块缓存实例。
     *
     * @param upstream 上游范围数据源
     * @param cache 文件块缓存
     * @param config 缓存流配置
     */
    public ConcurrentFileBlockCacheInputStream(RangeDataSource upstream, FileBlockCache cache,
            CacheStreamConfig config) {
        super(upstream, cache, config);
    }

    @Override
    protected void registerActiveStream(RangeStream stream) {
        activeStreams.add(stream);
    }

    @Override
    protected void unregisterActiveStream(RangeStream stream) {
        activeStreams.remove(stream);
    }

    @Override
    protected void abortActiveStreams() {
        for (RangeStream stream : new ArrayList<RangeStream>(activeStreams)) {
            stream.abortForPreemption();
        }
    }

    @Override
    protected boolean isRequestAborted() {
        return false;
    }

    @Override
    protected long captureAbortVersion() {
        return 0L;
    }

    @Override
    protected boolean isAbortVersionChanged(long version) {
        return false;
    }

    @Override
    public void abortCurrentRequest() {
    }

    @Override
    public void beginRequest() {
    }
}
