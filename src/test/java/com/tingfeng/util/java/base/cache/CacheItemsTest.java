package com.tingfeng.util.java.base.cache;

import org.junit.Assert;
import org.junit.Test;

/**
 * 缓存条目模型（BaseCacheItem / EntryCacheItem / WeightCacheItem）基础行为测试。
 */
public class CacheItemsTest {

    @Test
    public void weightCacheItemSupportsFluentConfiguration() {
        WeightCacheItem<String> item = new WeightCacheItem<>("test");
        Assert.assertEquals(0, item.getWeight());
        Assert.assertEquals("test", item.getValue());
        Assert.assertSame(item, item.setWeight(200).setValue("chained"));
        Assert.assertEquals(200, item.getWeight());
        Assert.assertEquals("chained", item.getValue());
    }

    @Test
    public void entryCacheItemExposesKeyAndBaseFields() {
        EntryCacheItem<String, Integer> item = new EntryCacheItem<>("k", 1, 5000L);
        Assert.assertEquals("k", item.getKey());
        Assert.assertEquals(Integer.valueOf(1), item.getValue());
        Assert.assertEquals(5000L, item.getExpireTime());
        item.setKey("k2").setValue(2).setExpireTime(6000L);
        Assert.assertEquals("k2", item.getKey());
        Assert.assertEquals(Integer.valueOf(2), item.getValue());
        Assert.assertEquals(6000L, item.getExpireTime());
    }

    @Test
    public void baseCacheItemDefaults() {
        BaseCacheItem<String> item = new BaseCacheItem<>();
        Assert.assertNull(item.getValue());
        Assert.assertEquals(0L, item.getExpireTime());
        item.setValue("v").setExpireTime(10L);
        Assert.assertEquals("v", item.getValue());
        Assert.assertEquals(10L, item.getExpireTime());
    }
}
