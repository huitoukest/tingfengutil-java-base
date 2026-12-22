package com.tingfeng.util.java.base.io.cache;

import com.tingfeng.util.java.base.io.cache.store.FileBlockCache;

import java.util.Objects;

/**
 * 默认单流文件块缓存输入流实现。
 *
 * @author huitoukest
 */
public class FileBlockCacheInputStream extends BlockCacheInputStream {

    /**
     * 使用配置解析出的目录创建缓存。
     *
     * @param upstream 上游范围数据源
     * @param config 缓存流配置
     */
    public FileBlockCacheInputStream(RangeDataSource upstream, CacheStreamConfig config) {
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
    public FileBlockCacheInputStream(RangeDataSource upstream, FileBlockCache cache,
            CacheStreamConfig config) {
        super(upstream, cache, config);
    }
}
