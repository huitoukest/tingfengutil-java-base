package com.tingfeng.util.java.base.io.cache;

import com.tingfeng.util.java.base.io.cache.store.CacheEntry;
import com.tingfeng.util.java.base.io.cache.store.CacheStoreConfig;
import com.tingfeng.util.java.base.io.cache.store.FifoEvictionPolicy;
import com.tingfeng.util.java.base.io.cache.store.FileBlockCache;
import com.tingfeng.util.java.base.io.cache.store.LfuEvictionPolicy;
import com.tingfeng.util.java.base.io.cache.store.LruEvictionPolicy;
import com.tingfeng.util.java.base.io.cache.store.RandomEvictionPolicy;
import org.junit.Assert;
import org.junit.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * CacheStreamConfig 与 CacheStoreConfig 配置校验及淘汰策略单元测试。
 *
 * @author huitoukest
 */
public class CacheStreamConfigTest {

    private static CacheEntry entry(String key, long cachedAt, long lastAccess, long computed) {
        return new CacheEntry(Paths.get("cache", key + ".cache"), key, 0L, 100L,
                cachedAt, cachedAt, lastAccess, computed, 1L, computed,
                false, true, false);
    }

    private static CacheStreamConfig.Builder configBuilder() {
        return CacheStreamConfig.builder().cacheDir(Paths.get("target", "tmp-cache"));
    }

    /**
     * 校验存储配置默认值。
     */
    @Test
    public void testCacheStoreConfigDefaults() {
        CacheStoreConfig config = CacheStoreConfig.defaults();
        Assert.assertEquals(32L * 1024 * 1024 * 1024, config.getMaxSizeBytes());
        Assert.assertTrue(config.getEvictionPolicy() instanceof FifoEvictionPolicy);
        Assert.assertEquals(TimeUnit.HOURS.toMillis(2), config.getCacheTtlMillis());
        Assert.assertEquals(TimeUnit.MINUTES.toMillis(5), config.getTmpTtlMillis());
        Assert.assertTrue(config.isSkipActiveOnClean());
    }

    /**
     * 校验存储配置构建器非法参数。
     */
    @Test
    public void testCacheStoreConfigValidation() {
        try {
            CacheStoreConfig.builder().maxSizeBytes(-1L);
            Assert.fail("maxSizeBytes < 0 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
        try {
            CacheStoreConfig.builder().evictionPolicy(null);
            Assert.fail("evictionPolicy 为 null 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
        try {
            CacheStoreConfig.builder().cacheTtlMillis(-1L);
            Assert.fail("cacheTtlMillis < 0 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
        try {
            CacheStoreConfig.builder().tmpTtlMillis(-1L);
            Assert.fail("tmpTtlMillis < 0 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
    }

    /**
     * 校验缓存流配置默认值与构建器可覆盖项。
     */
    @Test
    public void testCacheStreamConfigDefaultsAndBuilder() {
        CacheStreamConfig defaults = CacheStreamConfig.defaults();
        Assert.assertEquals(512L * 1024, defaults.getBlockSize());
        Assert.assertEquals(64 * 1024, defaults.getNetworkBufferSize());
        Assert.assertEquals(8L * 1024 * 1024, defaults.getMaxRunBytes());
        Assert.assertEquals(2, defaults.getMaxOpenAttempts());
        Assert.assertEquals(500L, defaults.getRetryDelayMillis());
        Assert.assertEquals(32, defaults.getMaxResumesPerRun());
        Assert.assertEquals(2, defaults.getMaxZeroProgressRetries());
        Assert.assertEquals(3000L, defaults.getProbeCooldownMillis());
        Assert.assertEquals(30000L, defaults.getProbeMaxCooldownMillis());
        Assert.assertTrue(defaults.isCacheEnabled());
        Assert.assertSame(CacheStreamListener.NOOP, defaults.getListener());
        Assert.assertTrue(defaults.getCacheDir().toString().contains("tingfeng-cache"));

        CacheStreamConfig custom = configBuilder()
                .cacheKey("custom")
                .blockSize(128L)
                .networkBufferSize(16)
                .maxRunBytes(1024L)
                .maxOpenAttempts(3)
                .retryDelayMillis(10L)
                .maxResumesPerRun(8)
                .maxZeroProgressRetries(4)
                .probeCooldownMillis(100L)
                .probeMaxCooldownMillis(1000L)
                .cacheEnabled(false)
                .listener(new CacheStreamListener() {
                })
                .build();
        Assert.assertEquals(128L, custom.getBlockSize());
        Assert.assertEquals(16, custom.getNetworkBufferSize());
        Assert.assertEquals(1024L, custom.getMaxRunBytes());
        Assert.assertEquals(3, custom.getMaxOpenAttempts());
        Assert.assertEquals(10L, custom.getRetryDelayMillis());
        Assert.assertEquals(8, custom.getMaxResumesPerRun());
        Assert.assertEquals(4, custom.getMaxZeroProgressRetries());
        Assert.assertEquals(100L, custom.getProbeCooldownMillis());
        Assert.assertEquals(1000L, custom.getProbeMaxCooldownMillis());
        Assert.assertFalse(custom.isCacheEnabled());
        Assert.assertNotSame(CacheStreamListener.NOOP, custom.getListener());
    }

    /**
     * 校验缓存流配置非法参数。
     */
    @Test
    public void testCacheStreamConfigValidation() {
        assertInvalid(configBuilder().blockSize(0L));
        assertInvalid(configBuilder().blockSize(-1L));
        assertInvalid(configBuilder().blockSize((long) Integer.MAX_VALUE + 1L));
        assertInvalid(configBuilder().networkBufferSize(0));
        assertInvalid(configBuilder().networkBufferSize(-8));
        assertInvalid(configBuilder().maxRunBytes(0L));
        assertInvalid(configBuilder().maxOpenAttempts(0));
        assertInvalid(configBuilder().retryDelayMillis(-1L));
        assertInvalid(configBuilder().maxResumesPerRun(-1));
        assertInvalid(configBuilder().maxZeroProgressRetries(0));
        assertInvalid(configBuilder().probeCooldownMillis(-1L));
        assertInvalid(configBuilder().probeMaxCooldownMillis(1000L).probeCooldownMillis(2000L));
        assertInvalid(configBuilder().blockSize(64L).storeConfig(
                CacheStoreConfig.builder().maxSizeBytes(64L + FileBlockCache.HEADER_SIZE - 1L)
                        .build()));
        try {
            CacheStreamConfig.builder().build();
            Assert.fail("cacheDir 为 null 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
    }

    private static void assertInvalid(CacheStreamConfig.Builder builder) {
        try {
            builder.build();
            Assert.fail("非法配置应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 预期异常
        }
    }

    /**
     * 校验缓存目录解析规则。
     */
    @Test
    public void testResolveCacheDir() {
        Path root = Paths.get("target", "cache-root");
        Assert.assertEquals(root, configBuilder().cacheDir(root).build().resolveCacheDir());
        Assert.assertEquals(root, configBuilder().cacheDir(root).cacheKey("").build()
                .resolveCacheDir());
        Assert.assertEquals(root.resolve("file1"), configBuilder().cacheDir(root)
                .cacheKey("file1").build().resolveCacheDir());
    }

    /**
     * 校验四种淘汰策略的选择逻辑。
     */
    @Test
    public void testEvictionPolicies() {
        CacheEntry oldCached = entry("a", 100L, 900L, 10L);
        CacheEntry newCached = entry("b", 200L, 800L, 10L);
        CacheEntry oldAccess = entry("c", 300L, 10L, 10L);
        CacheEntry lowComputed = entry("d", 400L, 700L, 1L);
        List<CacheEntry> candidates = Arrays.asList(oldCached, newCached, oldAccess, lowComputed);

        Assert.assertSame(oldCached, new FifoEvictionPolicy().selectVictim(candidates));
        Assert.assertSame(oldAccess, new LruEvictionPolicy().selectVictim(candidates));
        Assert.assertSame(lowComputed, new LfuEvictionPolicy().selectVictim(candidates));

        CacheEntry olderTie = entry("a", 50L, 100L, 5L);
        CacheEntry newerTie = entry("b", 60L, 100L, 5L);
        Assert.assertSame(olderTie, new LfuEvictionPolicy().selectVictim(
                Arrays.asList(newerTie, olderTie)));

        CacheEntry picked = new RandomEvictionPolicy().selectVictim(candidates);
        Assert.assertTrue(candidates.contains(picked));

        List<CacheEntry> randomCandidates = new ArrayList<CacheEntry>(candidates);
        Collections.shuffle(randomCandidates);
        Assert.assertTrue(candidates.contains(new RandomEvictionPolicy()
                .selectVictim(randomCandidates)));

        Assert.assertNull(FifoEvictionPolicy.INSTANCE.selectVictim(
                Collections.<CacheEntry>emptyList()));
        Assert.assertNull(LruEvictionPolicy.INSTANCE.selectVictim(null));
        Assert.assertNull(LfuEvictionPolicy.INSTANCE.selectVictim(
                Collections.<CacheEntry>emptyList()));
        Assert.assertNull(RandomEvictionPolicy.INSTANCE.selectVictim(
                Collections.<CacheEntry>emptyList()));
    }
}
