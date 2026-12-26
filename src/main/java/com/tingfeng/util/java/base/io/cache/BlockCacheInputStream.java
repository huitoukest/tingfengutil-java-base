package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.CacheStreamException;
import com.tingfeng.util.java.base.io.cache.exception.RangeOutOfBoundsException;
import com.tingfeng.util.java.base.io.cache.exception.UpstreamStreamException;
import com.tingfeng.util.java.base.support.log.LogUtils;
import com.tingfeng.util.java.base.io.cache.store.BlockCache;
import com.tingfeng.util.java.base.io.cache.store.CacheCleaner;
import com.tingfeng.util.java.base.io.cache.store.CleanResult;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 块缓存输入流核心实现。
 * 逐块读取并同步落盘：命中时直接读本地块；未命中时以连续 run 向上游拉取，
 * 边输出边累积完整块，上游中断时断点续传且不重复输出。
 * 子类仅负责具体缓存构造与并发差异。
 *
 * @author huitoukest
 */
public abstract class BlockCacheInputStream extends CacheInputStream {

    /** 空区间流，无状态可共享 */
    private static final InputStream EMPTY_STREAM = new ByteArrayInputStream(new byte[0]);

    protected final RangeDataSource upstream;
    protected final BlockCache cache;
    protected final CacheStreamConfig config;
    protected final CacheStreamListener listener;

    protected volatile long totalLength = -1;
    protected volatile boolean closed;
    protected volatile boolean cancelled;

    protected final Object probeLock = new Object();
    protected volatile long nextProbeAllowedAt;
    protected int probeFailCount;

    protected final Object lifecycleLock = new Object();
    protected final Object positionLock = new Object();
    protected volatile long position;
    protected RangeStream sequentialStream;
    protected boolean sequentialEof;

    /** 单流抢占状态 */
    protected volatile boolean requestAborted;
    protected final AtomicLong abortVersion = new AtomicLong();
    protected volatile RangeStream activeDataStream;

    /**
     * 构造块缓存输入流。
     *
     * @param upstream 上游范围数据源
     * @param cache 块缓存
     * @param config 缓存流配置
     */
    protected BlockCacheInputStream(RangeDataSource upstream, BlockCache cache,
            CacheStreamConfig config) {
        this.upstream = Objects.requireNonNull(upstream, "upstream");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.config = Objects.requireNonNull(config, "config");
        this.listener = config.getListener();
    }

    protected boolean isRequestAborted() {
        return requestAborted;
    }

    protected long captureAbortVersion() {
        return abortVersion.get();
    }

    protected boolean isAbortVersionChanged(long version) {
        return version != abortVersion.get();
    }

    protected void registerActiveStream(RangeStream stream) {
        activeDataStream = stream;
    }

    protected void unregisterActiveStream(RangeStream stream) {
        if (activeDataStream == stream) {
            activeDataStream = null;
        }
    }

    protected void abortActiveStreams() {
        RangeStream stream = activeDataStream;
        if (stream != null) {
            stream.abortForPreemption();
        }
    }

    public BlockCache getCache() {
        return cache;
    }

    public CacheStreamConfig getConfig() {
        return config;
    }

    protected boolean isClosedOrCancelled() {
        return closed || cancelled;
    }

    @Override
    public void beginRequest() {
        requestAborted = false;
    }

    @Override
    public void abortCurrentRequest() {
        requestAborted = true;
        abortVersion.incrementAndGet();
        abortActiveStreams();
        try {
            upstream.abortCurrentRequest();
        } catch (Exception ignored) {
            // 忽略上游取消异常
        }
    }

    @Override
    public long getTotalLength() {
        return totalLength;
    }

    /**
     * 幂等探测总长，失败按指数退避冷却，不向外抛异常。
     *
     * @return 总长已知且大于 0 时返回 true
     */
    @Override
    public boolean ensureTotalLength() {
        if (totalLength > 0) {
            return true;
        }
        if (isClosedOrCancelled() || isRequestAborted()) {
            return false;
        }
        if (System.currentTimeMillis() < nextProbeAllowedAt) {
            return false;
        }
        synchronized (probeLock) {
            if (totalLength > 0) {
                return true;
            }
            if (isClosedOrCancelled() || isRequestAborted()) {
                return false;
            }
            long now = System.currentTimeMillis();
            if (now < nextProbeAllowedAt) {
                return false;
            }
            long version = captureAbortVersion();
            try {
                upstream.ensureTotalLength();
            } catch (RuntimeException e) {
                LogUtils.warn("探测总长异常: cacheKey=%s, message=%s",
                        config.getCacheKey(), e.getMessage());
            }
            long length = upstream.getTotalLength();
            if (length > 0) {
                try {
                    cache.initialize(length);
                } catch (RuntimeException e) {
                    LogUtils.warn("初始化缓存失败: cacheKey=%s, totalLength=%d, message=%s",
                            config.getCacheKey(), length, e.getMessage());
                }
                totalLength = length;
                probeFailCount = 0;
                nextProbeAllowedAt = 0;
                notifyTotalLengthProbed(length);
                return true;
            }
            if (isAbortVersionChanged(version) || isClosedOrCancelled() || isRequestAborted()) {
                return false;
            }
            markProbeFailed(now);
            return false;
        }
    }

    private void markProbeFailed(long now) {
        probeFailCount = Math.min(probeFailCount + 1, 5);
        int shift = Math.min(probeFailCount - 1, 4);
        long base = config.getProbeCooldownMillis();
        long max = config.getProbeMaxCooldownMillis();
        long cooldown = max;
        if (base > 0 && base <= max / (1L << shift)) {
            cooldown = base << shift;
        }
        nextProbeAllowedAt = now + cooldown;
        LogUtils.debug(String.format(
                "总长探测未就绪: cacheKey=%s, failCount=%d, cooldown=%d",
                config.getCacheKey(), probeFailCount, cooldown));
    }

    private void notifyTotalLengthProbed(long length) {
        try {
            listener.onTotalLengthProbed(length);
        } catch (RuntimeException ignored) {
            // 监听器异常不影响主路径
        }
    }

    @Override
    public InputStream open(long start, Long endExclusive) throws IOException {
        return open(start, endExclusive, true);
    }

    @Override
    public InputStream open(long start, Long endExclusive, boolean useCache) throws IOException {
        if (start < 0) {
            throw new IllegalArgumentException("start 不能为负数: " + start);
        }
        if (endExclusive != null && endExclusive < start) {
            throw new RangeOutOfBoundsException("区间终点小于起点: [" + start + ", " + endExclusive
                    + ")", null, config.getCacheKey(), start, endExclusive, null, null);
        }
        if (endExclusive != null && endExclusive.longValue() == start) {
            checkOpen();
            return EMPTY_STREAM;
        }
        checkOpen();
        long version = captureAbortVersion();
        ensureTotalLength();
        checkOpen();
        if (isAbortVersionChanged(version)) {
            throw abortedException("打开区间期间请求被抢占", start, endExclusive, null);
        }
        Long effectiveEnd = endExclusive;
        long total = totalLength;
        if (total > 0) {
            if (start >= total) {
                throw new RangeOutOfBoundsException("请求起点越界: start=" + start
                        + ", totalLength=" + total, null, config.getCacheKey(),
                        start, endExclusive, null, null);
            }
            long capped = endExclusive == null ? total : Math.min(endExclusive, total);
            if (capped <= start) {
                return EMPTY_STREAM;
            }
            effectiveEnd = capped;
        }
        RangeStream stream = new RangeStream(start, effectiveEnd, useCache);
        registerActiveStream(stream);
        if (isClosedOrCancelled() || isRequestAborted() || isAbortVersionChanged(version)) {
            stream.abortForPreemption();
            try {
                stream.close();
            } catch (Exception ignored) {
                // 忽略关闭异常
            }
            throw abortedException("打开区间期间请求被抢占", start, effectiveEnd, null);
        }
        return stream;
    }

    @Override
    public long getPosition() {
        return position;
    }

    @Override
    public void seek(long target) throws IOException {
        if (target < 0) {
            throw new IllegalArgumentException("target 不能为负数: " + target);
        }
        checkOpen();
        long total = totalLength;
        if (total > 0 && target > total) {
            throw new RangeOutOfBoundsException("定位越界: target=" + target
                    + ", totalLength=" + total, null, config.getCacheKey(),
                    null, null, target, null);
        }
        synchronized (positionLock) {
            checkOpen();
            if (totalLength > 0 && target > totalLength) {
                throw new RangeOutOfBoundsException("定位越界: target=" + target
                        + ", totalLength=" + totalLength, null, config.getCacheKey(),
                        null, null, target, null);
            }
            closeSequentialStream();
            sequentialEof = false;
            position = target;
        }
    }

    @Override
    public int read(byte[] b, int off, int len, boolean useCache) throws IOException {
        Objects.requireNonNull(b, "b");
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return 0;
        }
        synchronized (positionLock) {
            checkOpen();
            long total = totalLength;
            if (total > 0 && position >= total) {
                return -1;
            }
            if (total <= 0 && sequentialEof) {
                return -1;
            }
            RangeStream stream = sequentialStream;
            if (stream == null || stream.isUseCache() != useCache
                    || stream.isClosed() || stream.isEof()) {
                closeSequentialStream();
                stream = new RangeStream(position, total > 0 ? total : null, useCache);
                registerActiveStream(stream);
                sequentialStream = stream;
                sequentialEof = false;
            }
            int n = stream.read(b, off, len);
            if (n > 0) {
                position += n;
                sequentialEof = false;
                return n;
            }
            sequentialEof = true;
            closeSequentialStream();
            return -1;
        }
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        return read(b, off, len, true);
    }

    private void closeSequentialStream() {
        RangeStream stream = sequentialStream;
        sequentialStream = null;
        if (stream != null) {
            try {
                stream.close();
            } catch (Exception ignored) {
                // 忽略关闭异常
            }
        }
    }

    @Override
    public int available() throws IOException {
        checkOpen();
        long total = totalLength;
        if (total > 0 && position >= total) {
            return 0;
        }
        if (!config.isCacheEnabled() || total <= 0) {
            return 0;
        }
        long blockSize = config.getBlockSize();
        long idx = position / blockSize;
        if (!cache.isCached(idx)) {
            return 0;
        }
        long blockStart = idx * blockSize;
        long blockEnd = blockStart > total - blockSize ? total : blockStart + blockSize;
        long remaining = blockEnd - position;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, remaining));
    }

    @Override
    public CleanResult cleanRange(long start, Long endExclusive) {
        if (start < 0) {
            throw new IllegalArgumentException("start 不能为负数: " + start);
        }
        if (endExclusive != null && endExclusive < start) {
            throw new IllegalArgumentException("endExclusive 不能小于 start: ["
                    + start + ", " + endExclusive + ")");
        }
        return cache.invalidateRange(start, endExclusive);
    }

    @Override
    public CleanResult cleanAll() {
        return CacheCleaner.cleanAll(cache);
    }

    @Override
    public void cancel() {
        synchronized (lifecycleLock) {
            if (cancelled) {
                return;
            }
            cancelled = true;
            abortActiveStreams();
            closeSequentialStream();
            try {
                upstream.cancel();
            } catch (Exception e) {
                LogUtils.warn("取消上游数据源异常: cacheKey=%s, message=%s",
                        config.getCacheKey(), e.getMessage());
            }
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            abortActiveStreams();
            closeSequentialStream();
            try {
                upstream.cancel();
            } catch (Exception ignored) {
                // 忽略取消异常
            }
            try {
                upstream.close();
            } catch (Exception ignored) {
                // 忽略上游关闭异常
            }
            try {
                cache.close();
            } catch (Exception ignored) {
                // 忽略缓存关闭异常
            }
        }
    }

    /**
     * 检查流是否可继续操作。
     *
     * @throws CacheStreamException 已关闭、已取消或请求被抢占
     */
    protected void checkOpen() throws CacheStreamException {
        if (isClosedOrCancelled()) {
            throw new CacheStreamException("流已关闭或取消", null,
                    config.getCacheKey(), null, null, position, null);
        }
        if (isRequestAborted()) {
            throw abortedException("请求已取消（数据源关闭或被新请求抢占）",
                    null, null, position);
        }
    }

    private CacheStreamException abortedException(String message, Long rangeStart,
            Long rangeEndExclusive, Long pos) {
        return new CacheStreamException(message, null, config.getCacheKey(),
                rangeStart, rangeEndExclusive, pos, null);
    }

    /**
     * 单区间读取流：支持块缓存模式与直通模式。
     * 单流与并发子类共用此实现。
     */
    protected final class RangeStream extends InputStream {

        private final long requestStart;
        private final Long requestEndExclusive;
        private final boolean useCache;
        private final boolean cacheMode;
        private final long cachedEnd;

        private volatile boolean closed;
        private volatile boolean aborted;
        private volatile boolean eof;
        private long position;

        private volatile InputStream cachedFile;
        private long cachedFileBlockIdx = -1;

        private volatile InputStream upstreamStream;
        private long upstreamPos = -1;
        private long runEnd = -1;
        private int resumeCount;
        private int zeroProgressCount;
        private long lastInterruptPos = -1;

        private byte[] blockBuf;
        private long accumBlockIdx = -1;
        private int blockFill;
        private boolean blockCacheable = true;

        private final byte[] readTmp = new byte[config.getNetworkBufferSize()];

        /**
         * 构造单区间读取流。
         *
         * @param start 起点（含）
         * @param endExclusive 终点（不含），null 表示到 EOF
         * @param useCache 是否使用块缓存
         */
        RangeStream(long start, Long endExclusive, boolean useCache) {
            this.requestStart = start;
            this.requestEndExclusive = endExclusive;
            this.useCache = useCache;
            this.position = start;
            long total = BlockCacheInputStream.this.totalLength;
            this.cacheMode = useCache && config.isCacheEnabled() && total > 0;
            if (cacheMode) {
                this.cachedEnd = endExclusive == null ? total : Math.min(endExclusive, total);
            } else {
                this.cachedEnd = -1;
            }
            LogUtils.debug(String.format(
                    "打开区间流: cacheKey=%s, range=[%s, %s), cacheMode=%s",
                    config.getCacheKey(), start, endExclusive, cacheMode));
        }

        boolean isUseCache() {
            return useCache;
        }

        boolean isClosed() {
            return closed;
        }

        boolean isEof() {
            return eof;
        }

        @Override
        public int read() throws IOException {
            byte[] b = new byte[1];
            int n = read(b, 0, 1);
            return n < 0 ? -1 : (b[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Objects.requireNonNull(b, "b");
            if (off < 0 || len < 0 || len > b.length - off) {
                throw new IndexOutOfBoundsException();
            }
            if (len == 0) {
                return 0;
            }
            if (closed) {
                throw new CacheStreamException("流已关闭", null, config.getCacheKey(),
                        requestStart, requestEndExclusive, position, null);
            }
            checkCancelled();
            if (cacheMode) {
                return readCached(b, off, len);
            }
            return readPassthrough(b, off, len);
        }

        private int readCached(byte[] b, int off, int len) throws IOException {
            int produced = 0;
            long total = BlockCacheInputStream.this.totalLength;
            long blockSize = config.getBlockSize();
            int zeroCachedReads = 0;
            while (produced < len && position < cachedEnd) {
                checkCancelled();
                long blockStart = (position / blockSize) * blockSize;
                long blockIdx = blockStart / blockSize;
                long blockEnd = Math.min(blockStart + blockSize, total);

                if (cachedFile == null && upstreamStream == null && cache.isCached(blockIdx)) {
                    InputStream in = null;
                    Throwable failure = null;
                    try {
                        in = cache.openBlock(blockIdx, (int) (position - blockStart));
                    } catch (IOException e) {
                        failure = e;
                        LogUtils.warn("打开缓存块失败, 降级上游: cacheKey=%s, blockIndex=%d",
                                config.getCacheKey(), blockIdx);
                    }
                    if (in == null) {
                        notifyCacheFallback(blockIdx, failure);
                    } else {
                        cachedFile = in;
                        cachedFileBlockIdx = blockIdx;
                        zeroCachedReads = 0;
                        notifyCacheHit(blockIdx);
                    }
                }
                if (cachedFile != null) {
                    long cap = Math.min(blockEnd, cachedEnd) - position;
                    if (cap <= 0) {
                        closeCachedFile();
                        continue;
                    }
                    int want = (int) Math.min(len - produced, cap);
                    int n;
                    try {
                        n = cachedFile.read(b, off + produced, want);
                    } catch (IOException e) {
                        invalidateCachedBlock(cachedFileBlockIdx, e);
                        closeCachedFile();
                        zeroCachedReads = 0;
                        continue;
                    }
                    if (n < 0) {
                        invalidateCachedBlock(cachedFileBlockIdx, null);
                        closeCachedFile();
                        zeroCachedReads = 0;
                        continue;
                    }
                    if (n == 0) {
                        if (++zeroCachedReads >= 16) {
                            invalidateCachedBlock(cachedFileBlockIdx, null);
                            closeCachedFile();
                            zeroCachedReads = 0;
                        }
                        continue;
                    }
                    zeroCachedReads = 0;
                    position += n;
                    produced += n;
                    if (position >= blockEnd) {
                        closeCachedFile();
                    }
                    continue;
                }

                if (upstreamStream == null) {
                    startRun(blockIdx, blockStart, blockEnd);
                } else if (accumBlockIdx != blockIdx && blockFill == 0
                        && upstreamPos >= blockStart) {
                    accumBlockIdx = blockIdx;
                    blockCacheable = true;
                }

                if (upstreamPos < position) {
                    long prefixEnd = Math.min(position, Math.min(blockEnd, runEnd));
                    int want = (int) Math.min(config.getNetworkBufferSize(),
                            prefixEnd - upstreamPos);
                    if (want <= 0) {
                        closeUpstream();
                        continue;
                    }
                    int n = readFromUpstream(readTmp, want);
                    appendBlockBuf(readTmp, n, upstreamPos, blockStart);
                    upstreamPos += n;
                    onUpstreamAdvanced(blockIdx, blockStart, blockEnd);
                    continue;
                }

                long effectiveEnd = Math.min(Math.min(blockEnd, runEnd), cachedEnd);
                long avail = effectiveEnd - upstreamPos;
                if (avail <= 0) {
                    closeUpstream();
                    continue;
                }
                int want = (int) Math.min(config.getNetworkBufferSize(),
                        Math.min(len - produced, avail));
                int n = readFromUpstream(readTmp, want);
                appendBlockBuf(readTmp, n, upstreamPos, blockStart);
                System.arraycopy(readTmp, 0, b, off + produced, n);
                upstreamPos += n;
                position += n;
                produced += n;
                onUpstreamAdvanced(blockIdx, blockStart, blockEnd);
            }
            if (produced > 0) {
                return produced;
            }
            if (position >= cachedEnd) {
                eof = true;
                return -1;
            }
            return 0;
        }

        private int readPassthrough(byte[] b, int off, int len) throws IOException {
            int produced = 0;
            int zeroUpstreamReads = 0;
            while (produced < len) {
                checkCancelled();
                if (requestEndExclusive != null && position >= requestEndExclusive) {
                    eof = true;
                    return produced > 0 ? produced : -1;
                }
                if (upstreamStream == null) {
                    upstreamPos = position;
                    upstreamStream = openUpstreamWithRetry(position, requestEndExclusive);
                    zeroUpstreamReads = 0;
                }
                int want = len - produced;
                if (requestEndExclusive != null) {
                    want = (int) Math.min(want,
                            Math.min(Integer.MAX_VALUE, requestEndExclusive - position));
                }
                if (want <= 0) {
                    break;
                }
                int n;
                try {
                    n = upstreamStream.read(b, off + produced, want);
                } catch (IOException e) {
                    closeUpstream();
                    checkCancelled();
                    if (e instanceof RangeOutOfBoundsException) {
                        throw e;
                    }
                    handlePassthroughInterrupt(e);
                    zeroUpstreamReads = 0;
                    continue;
                }
                if (n < 0) {
                    closeUpstream();
                    if (requestEndExclusive != null) {
                        handlePassthroughInterrupt(new UpstreamStreamException(
                                "上游流提前结束: position=" + position
                                        + ", rangeEnd=" + requestEndExclusive,
                                null, config.getCacheKey(), requestStart,
                                requestEndExclusive, position, null));
                        zeroUpstreamReads = 0;
                        continue;
                    }
                    eof = true;
                    return produced > 0 ? produced : -1;
                }
                if (n == 0) {
                    if (++zeroUpstreamReads >= 16) {
                        closeUpstream();
                        handlePassthroughInterrupt(new UpstreamStreamException(
                                "上游连续返回 0 字节: position=" + position,
                                null, config.getCacheKey(), requestStart,
                                requestEndExclusive, position, null));
                        zeroUpstreamReads = 0;
                    }
                    continue;
                }
                zeroUpstreamReads = 0;
                position += n;
                upstreamPos = position;
                produced += n;
                if (requestEndExclusive != null && position >= requestEndExclusive) {
                    closeUpstream();
                    eof = true;
                    return produced;
                }
            }
            return produced > 0 ? produced : -1;
        }

        private void handlePassthroughInterrupt(Throwable cause) throws IOException {
            long stalledAt = position;
            upstreamPos = position;
            if (stalledAt == lastInterruptPos) {
                zeroProgressCount++;
            } else {
                zeroProgressCount = 0;
                lastInterruptPos = stalledAt;
            }
            if (zeroProgressCount >= config.getMaxZeroProgressRetries()) {
                throw new UpstreamStreamException("上游连续无进展中断: position=" + stalledAt,
                        cause, config.getCacheKey(), requestStart, requestEndExclusive,
                        position, null);
            }
            resumeCount++;
            if (resumeCount > config.getMaxResumesPerRun()) {
                throw new UpstreamStreamException("上游中断续传超限("
                        + config.getMaxResumesPerRun() + "): position=" + stalledAt,
                        cause, config.getCacheKey(), requestStart, requestEndExclusive,
                        position, null);
            }
            LogUtils.warn("上游读取中断, 断点续传: cacheKey=%s, position=%d, resumeCount=%d",
                    config.getCacheKey(), stalledAt, resumeCount);
            notifyUpstreamResume(stalledAt, resumeCount, cause);
            upstreamStream = openUpstreamWithRetry(stalledAt, requestEndExclusive);
        }

        /**
         * 为当前缺失块启动连续缺失 run。
         */
        private void startRun(long blockIdx, long blockStart, long blockEnd) throws IOException {
            long total = BlockCacheInputStream.this.totalLength;
            long limit = Math.min(cachedEnd, total);
            long blockSize = config.getBlockSize();
            long maxRunBytes = config.getMaxRunBytes();
            boolean cacheCurrentBlock = limit >= blockEnd;
            long fetchStart = cacheCurrentBlock ? blockStart : position;
            long maxRunEnd = fetchStart > Long.MAX_VALUE - maxRunBytes
                    ? limit : Math.min(limit, fetchStart + maxRunBytes);
            long end = Math.min(blockEnd, limit);
            if (cacheCurrentBlock) {
                while (end < maxRunEnd && end % blockSize == 0) {
                    long nextIdx = end / blockSize;
                    if (cache.isCached(nextIdx)) {
                        break;
                    }
                    long nextEnd = Math.min(Math.min(end + blockSize, total), limit);
                    if (nextEnd - fetchStart > maxRunBytes) {
                        break;
                    }
                    end = nextEnd;
                    if (nextEnd - nextIdx * blockSize < blockSize) {
                        break;
                    }
                }
            }
            upstreamPos = fetchStart;
            runEnd = end;
            accumBlockIdx = cacheCurrentBlock ? blockIdx : -1;
            blockFill = 0;
            blockCacheable = cacheCurrentBlock;
            resumeCount = 0;
            zeroProgressCount = 0;
            lastInterruptPos = -1;
            LogUtils.debug(String.format(
                    "启动上游 run: cacheKey=%s, range=[%d, %d), cacheBlock=%s",
                    config.getCacheKey(), fetchStart, runEnd, cacheCurrentBlock));
            notifyCacheMiss(blockIdx);
            upstreamStream = openUpstreamWithRetry(fetchStart, runEnd);
        }

        private InputStream openUpstreamWithRetry(long start, Long endExclusive)
                throws IOException {
            Throwable last = null;
            int attempts = config.getMaxOpenAttempts();
            for (int attempt = 0; attempt < attempts; attempt++) {
                checkCancelled();
                try {
                    return BlockCacheInputStream.this.upstream.open(start, endExclusive);
                } catch (RangeOutOfBoundsException e) {
                    throw e;
                } catch (IOException e) {
                    last = e;
                }
                checkCancelled();
                notifyUpstreamRetry(start, endExclusive == null ? -1 : endExclusive,
                        attempt + 1, last);
                if (attempt < attempts - 1 && config.getRetryDelayMillis() > 0) {
                    try {
                        Thread.sleep(config.getRetryDelayMillis());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new CacheStreamException("打开上游段被中断", e,
                                config.getCacheKey(), start, endExclusive, position, null);
                    }
                }
            }
            throw new UpstreamStreamException("打开上游段失败: [" + start + ", "
                    + endExclusive + ")", last, config.getCacheKey(),
                    start, endExclusive, position, null);
        }

        private int readFromUpstream(byte[] dst, int len) throws IOException {
            while (true) {
                InputStream in = upstreamStream;
                if (in == null) {
                    throw new UpstreamStreamException("上游流未打开: upstreamPos=" + upstreamPos,
                            null, config.getCacheKey(), requestStart, requestEndExclusive,
                            position, null);
                }
                try {
                    int n = in.read(dst, 0, len);
                    if (n < 0) {
                        throw new UpstreamStreamException("上游流提前结束: upstreamPos="
                                + upstreamPos + ", runEnd=" + runEnd, null,
                                config.getCacheKey(), requestStart, requestEndExclusive,
                                position, null);
                    }
                    if (n == 0) {
                        continue;
                    }
                    return n;
                } catch (IOException e) {
                    closeUpstream();
                    checkCancelled();
                    if (e instanceof RangeOutOfBoundsException) {
                        throw e;
                    }
                    long stalledAt = upstreamPos;
                    if (stalledAt == lastInterruptPos) {
                        zeroProgressCount++;
                    } else {
                        zeroProgressCount = 0;
                        lastInterruptPos = stalledAt;
                    }
                    if (zeroProgressCount >= config.getMaxZeroProgressRetries()) {
                        throw new UpstreamStreamException("上游连续无进展中断: pos=" + stalledAt,
                                e, config.getCacheKey(), requestStart, requestEndExclusive,
                                position, null);
                    }
                    resumeCount++;
                    if (resumeCount > config.getMaxResumesPerRun()) {
                        throw new UpstreamStreamException("上游中断续传超限("
                                + config.getMaxResumesPerRun() + "): pos=" + stalledAt
                                + ", runEnd=" + runEnd, e, config.getCacheKey(),
                                requestStart, requestEndExclusive, position, null);
                    }
                    LogUtils.warn("上游读取中断, 断点续传: cacheKey=%s, position=%d, resumeCount=%d",
                            config.getCacheKey(), stalledAt, resumeCount);
                    notifyUpstreamResume(stalledAt, resumeCount, e);
                    upstreamStream = openUpstreamWithRetry(stalledAt, runEnd);
                }
            }
        }

        private void onUpstreamAdvanced(long blockIdx, long blockStart, long blockEnd) {
            if (upstreamPos >= blockEnd) {
                finishBlock(blockIdx, blockStart, blockEnd);
            }
            if (upstreamStream != null && upstreamPos >= runEnd) {
                closeUpstream();
            }
        }

        private void appendBlockBuf(byte[] src, int n, long chunkStartAbs, long blockStart) {
            if (!blockCacheable || n <= 0) {
                return;
            }
            int offset = (int) (chunkStartAbs - blockStart);
            if (offset != blockFill || offset < 0
                    || (long) offset + n > config.getBlockSize()) {
                blockCacheable = false;
                return;
            }
            if (blockBuf == null) {
                blockBuf = new byte[(int) config.getBlockSize()];
            }
            System.arraycopy(src, 0, blockBuf, offset, n);
            blockFill += n;
        }

        private void finishBlock(long blockIdx, long blockStart, long blockEnd) {
            if (blockCacheable && accumBlockIdx == blockIdx && blockBuf != null) {
                long expected = blockEnd - blockStart;
                if (expected > 0 && blockFill == expected) {
                    try {
                        cache.writeBlock(blockIdx, blockBuf, (int) expected);
                        notifyBlockCached(blockIdx, (int) expected);
                    } catch (RuntimeException e) {
                        LogUtils.warn("写入缓存块失败: cacheKey=%s, blockIndex=%d, message=%s",
                                config.getCacheKey(), blockIdx, e.getMessage());
                    }
                }
            }
            blockFill = 0;
            accumBlockIdx = -1;
            blockCacheable = true;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            closeCachedFile();
            closeUpstream();
            BlockCacheInputStream.this.unregisterActiveStream(this);
        }

        /**
         * 被新请求抢占时取消在途上游读取，唤醒阻塞读。
         */
        void abortForPreemption() {
            aborted = true;
            closeUpstream();
            closeCachedFile();
        }

        private void checkCancelled() throws CacheStreamException {
            if (closed || aborted || BlockCacheInputStream.this.isClosedOrCancelled()
                    || BlockCacheInputStream.this.isRequestAborted()) {
                throw new CacheStreamException("请求已取消（数据源关闭或被新请求抢占）", null,
                        config.getCacheKey(), requestStart, requestEndExclusive, position, null);
            }
        }

        private void invalidateCachedBlock(long blockIdx, Throwable cause) {
            LogUtils.warn("读取缓存块失败, 失效降级上游: cacheKey=%s, blockIndex=%d",
                    config.getCacheKey(), blockIdx);
            try {
                cache.invalidateBlock(blockIdx);
            } catch (RuntimeException ignored) {
                // 忽略失效异常
            }
            notifyBlockInvalidated(blockIdx, cause);
        }

        private void closeCachedFile() {
            InputStream in = cachedFile;
            cachedFile = null;
            cachedFileBlockIdx = -1;
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                    // 忽略关闭异常
                }
            }
        }

        private void closeUpstream() {
            InputStream in = upstreamStream;
            upstreamStream = null;
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                    // 忽略关闭异常
                }
            }
        }

        private void notifyCacheHit(long blockIdx) {
            try {
                listener.onCacheHit(blockIdx);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyCacheMiss(long blockIdx) {
            try {
                listener.onCacheMiss(blockIdx);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyCacheFallback(long blockIdx, Throwable cause) {
            try {
                listener.onCacheFallback(blockIdx, cause);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyBlockCached(long blockIdx, int length) {
            try {
                listener.onBlockCached(blockIdx, length);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyBlockInvalidated(long blockIdx, Throwable cause) {
            try {
                listener.onBlockInvalidated(blockIdx, cause);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyUpstreamRetry(long start, long endExclusive, int attempt,
                Throwable cause) {
            try {
                listener.onUpstreamRetry(start, endExclusive, attempt, cause);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }

        private void notifyUpstreamResume(long pos, int count, Throwable cause) {
            try {
                listener.onUpstreamResume(pos, count, cause);
            } catch (RuntimeException ignored) {
                // 忽略监听器异常
            }
        }
    }
}
