/**
 * 通用缓存包。
 *
 * <p>包含：内存缓存 {@link com.tingfeng.util.java.base.cache.SimpleCacheHelper}、
 * 缓存条目模型与延迟缓存 Supplier；以及通用块缓存抽象
 * {@link com.tingfeng.util.java.base.cache.CacheReader}/{@link com.tingfeng.util.java.base.cache.CacheWriter}
 * 与文件实现 {@link com.tingfeng.util.java.base.cache.FileRangeCache}
 * （供 {@code io.RangeCachingInputStream} 等流式读取使用，缓存本身不依赖 io 包）。</p>
 */
package com.tingfeng.util.java.base.cache;
