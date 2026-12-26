package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.support.log.LogUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 高性能通用资源池，唯一默认实现。
 *
 * <p>热路径采用 HikariCP {@code ConcurrentBag} 风格：优先从线程本地 LIFO 空闲缓存无锁获取，
 * 其次扫描共享列表并通过 entry 状态 CAS 抢占空闲成员；达到容量后通过公平
 * {@link SynchronousQueue} 将归还成员直接交接给等待者。控制平面的获取配额、等待队列、
 * 生命周期、过期淘汰与关闭逻辑仅在慢路径执行，热借还路径不获取全局互斥锁。</p>
 *
 * <p>支持 {@link PoolConfig} 的完整能力：core/max 容量、{@link MemberAcquirePolicy}、
 * 有界等待队列、借用超时、keepAlive / maxLifetime 淘汰、维护线程懒启动、
 * 钩子、统计与优雅/立即关闭。</p>
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public final class ConcurrentPool<T> extends AbstractPool<T> {

    private static final int RUNNING = 0;
    private static final int SHUTDOWN = 1;
    private static final int TERMINATED = 2;

    private static final int IDLE = 0;
    private static final int IN_USE = 1;
    private static final int RELEASING = 2;
    private static final int HANDOFF = 3;
    private static final int REMOVED = -1;

    private static final int THREAD_LOCAL_CACHE_LIMIT = 16;
    private static final Object ACQUIRE_GRANT = new Object();
    private static final AtomicLong POOL_ID = new AtomicLong();

    private static final class Entry<T> {
        final T member;
        final AtomicInteger state = new AtomicInteger(IDLE);
        final long acquireNanos;
        volatile long lastIdleNanos;

        Entry(T member, long acquireNanos, long lastIdleNanos) {
            this.member = member;
            this.acquireNanos = acquireNanos;
            this.lastIdleNanos = lastIdleNanos;
        }
    }

    private static final class AdmissionResult<T> {
        static final int ENTRY = 1;
        static final int ACQUIRE = 2;
        static final int WAIT = 3;
        static final int TIMEOUT = 4;

        final int type;
        final Entry<T> entry;
        final Thread waiterThread;

        private AdmissionResult(int type, Entry<T> entry, Thread waiterThread) {
            this.type = type;
            this.entry = entry;
            this.waiterThread = waiterThread;
        }

        static <T> AdmissionResult<T> entry(Entry<T> entry) {
            return new AdmissionResult<T>(ENTRY, entry, null);
        }

        static <T> AdmissionResult<T> acquire() {
            return new AdmissionResult<T>(ACQUIRE, null, null);
        }

        static <T> AdmissionResult<T> wait(Thread thread) {
            return new AdmissionResult<T>(WAIT, null, thread);
        }

        static <T> AdmissionResult<T> timeout() {
            return new AdmissionResult<T>(TIMEOUT, null, null);
        }
    }

    private static final class WaitResult<T> {
        final Entry<T> entry;
        final boolean acquireGrant;
        final boolean timedOut;

        private WaitResult(Entry<T> entry, boolean acquireGrant, boolean timedOut) {
            this.entry = entry;
            this.acquireGrant = acquireGrant;
            this.timedOut = timedOut;
        }

        static <T> WaitResult<T> entry(Entry<T> entry) {
            return new WaitResult<T>(entry, false, false);
        }

        static <T> WaitResult<T> acquireGrant() {
            return new WaitResult<T>(null, true, false);
        }

        static <T> WaitResult<T> timedOut() {
            return new WaitResult<T>(null, false, true);
        }
    }

    private final long poolId = POOL_ID.incrementAndGet();
    private final PoolMemberSource<T> source;
    private final int corePoolSize;
    private final int maximumPoolSize;
    private final MemberAcquirePolicy acquisitionPolicy;
    private final int waitQueueCapacity;
    private final long acquireTimeoutNanos;
    private final long keepAliveNanos;
    private final long maxLifetimeNanos;
    private final long maintenanceIntervalNanos;
    private final boolean allowCoreMemberTimeout;
    private final boolean expiryEnabled;

    private final CopyOnWriteArrayList<Entry<T>> sharedList = new CopyOnWriteArrayList<Entry<T>>();
    private final ThreadLocal<ArrayList<Entry<T>>> threadLocalIdle =
            new ThreadLocal<ArrayList<Entry<T>>>() {
                @Override
                protected ArrayList<Entry<T>> initialValue() {
                    return new ArrayList<Entry<T>>(THREAD_LOCAL_CACHE_LIMIT);
                }
            };
    private final ThreadLocal<Entry<T>> lastBorrowed = new ThreadLocal<Entry<T>>();
    private final SynchronousQueue<Object> handoffQueue = new SynchronousQueue<Object>(true);
    private final AtomicInteger waiters = new AtomicInteger();
    private final Set<Thread> waitingThreads =
            Collections.newSetFromMap(new ConcurrentHashMap<Thread, Boolean>());
    private final AtomicInteger totalCount = new AtomicInteger();
    private final AtomicInteger pendingAcquires = new AtomicInteger();
    private final AtomicInteger pendingReleases = new AtomicInteger();
    private final AtomicInteger largestPoolSize = new AtomicInteger();
    private final AtomicLong acquiredCount = new AtomicLong();
    private final AtomicLong releasedCount = new AtomicLong();

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition termination = lock.newCondition();
    private final Condition maintenanceSignal = lock.newCondition();
    private volatile int lifecycleState = RUNNING;
    private volatile boolean stopNow = false;
    private Thread maintenanceThread;

    /**
     * 创建资源池。
     *
     * @param config  池配置
     * @param source 成员来源
     */
    public ConcurrentPool(PoolConfig config, PoolMemberSource<T> source) {
        Objects.requireNonNull(config, "config");
        this.source = Objects.requireNonNull(source, "source");
        this.corePoolSize = config.getCorePoolSize();
        this.maximumPoolSize = config.getMaximumPoolSize();
        this.acquisitionPolicy = config.getMemberAcquirePolicy();
        this.waitQueueCapacity = config.getWaitQueueCapacity();
        this.acquireTimeoutNanos = config.getAcquireTimeoutNanos();
        this.keepAliveNanos = config.getKeepAliveNanos();
        this.maxLifetimeNanos = config.getMaxLifetimeNanos();
        this.maintenanceIntervalNanos = config.getMaintenanceIntervalNanos();
        this.allowCoreMemberTimeout = config.isAllowCoreMemberTimeout();
        boolean keepAlivePossible = keepAliveNanos > 0
                && (maximumPoolSize > corePoolSize || allowCoreMemberTimeout);
        this.expiryEnabled = keepAlivePossible || maxLifetimeNanos > 0;
    }

    @Override
    public T acquire() {
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        Entry<T> entry = acquireEntry(deadline, true);
        rememberLastBorrowed(entry);
        return entry.member;
    }

    @Override
    public T tryAcquire(long timeout, TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        if (timeout < 0) {
            throw new IllegalArgumentException("timeout must be >= 0: " + timeout);
        }
        long deadline;
        if (timeout == 0) {
            deadline = System.nanoTime();
        } else {
            long nanos = unit.toNanos(timeout);
            deadline = nanos <= 0 ? Long.MAX_VALUE : saturatedAdd(System.nanoTime(), nanos);
        }
        Entry<T> entry = acquireEntry(deadline, false);
        if (entry == null) {
            return null;
        }
        rememberLastBorrowed(entry);
        return entry.member;
    }

    @Override
    public void release(T member) {
        if (member == null) {
            throw new IllegalArgumentException("member must not be null");
        }
        Entry<T> cached = lastBorrowed.get();
        if (cached != null && cached.member == member) {
            lastBorrowed.remove();
            releaseEntry(cached);
            return;
        }
        for (Entry<T> entry : sharedList) {
            if (entry.member == member) {
                releaseEntry(entry);
                return;
            }
        }
        throw new IllegalArgumentException("member is not borrowed from this pool");
    }

    @Override
    public <R> R run(Function<? super T, ? extends R> action) {
        Objects.requireNonNull(action, "action");
        Entry<T> entry = borrowEntry();
        try {
            return action.apply(entry.member);
        } finally {
            releaseEntry(entry);
        }
    }

    @Override
    public void accept(Consumer<? super T> action) {
        Objects.requireNonNull(action, "action");
        Entry<T> entry = borrowEntry();
        try {
            action.accept(entry.member);
        } finally {
            releaseEntry(entry);
        }
    }

    private Entry<T> borrowEntry() {
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        Entry<T> entry = acquireEntry(deadline, true);
        if (entry == null) {
            throw new PoolAcquireTimeoutException("acquire pool member timeout");
        }
        return entry;
    }

    @Override
    public PoolStats stats() {
        int poolSize = sharedList.size();
        int idleCount = 0;
        for (Entry<T> entry : sharedList) {
            if (entry.state.get() == IDLE) {
                idleCount++;
            }
        }
        int activeCount = poolSize - idleCount;
        return new PoolStats(corePoolSize, maximumPoolSize, poolSize, activeCount, idleCount,
                waiters.get(), pendingAcquires.get(), largestPoolSize.get(),
                acquiredCount.get(), releasedCount.get());
    }

    @Override
    public void shutdown() {
        List<Entry<T>> toRelease = null;
        lock.lock();
        try {
            if (lifecycleState != RUNNING) {
                return;
            }
            lifecycleState = SHUTDOWN;
            maintenanceSignal.signalAll();
            toRelease = drainIdleForReleaseLocked();
        } finally {
            lock.unlock();
        }
        releaseDetachedEntries(toRelease);
        abortUnservableWaiters();
        checkTermination();
    }

    @Override
    public void shutdownNow() {
        List<Entry<T>> toRelease;
        lock.lock();
        try {
            if (lifecycleState == TERMINATED) {
                return;
            }
            lifecycleState = SHUTDOWN;
            stopNow = true;
            maintenanceSignal.signalAll();
            toRelease = drainIdleForReleaseLocked();
        } finally {
            lock.unlock();
        }
        releaseDetachedEntries(toRelease);
        abortUnservableWaiters();
        checkTermination();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(unit, "unit");
        long nanos = timeout <= 0 ? 0 : unit.toNanos(timeout);
        lock.lock();
        try {
            if (lifecycleState == TERMINATED) {
                return true;
            }
            if (nanos <= 0) {
                return false;
            }
            long deadline = saturatedAdd(System.nanoTime(), nanos);
            for (;;) {
                if (lifecycleState == TERMINATED) {
                    return true;
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    return false;
                }
                termination.awaitNanos(remaining);
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean isShutdown() {
        return lifecycleState != RUNNING;
    }

    @Override
    public boolean isTerminated() {
        return lifecycleState == TERMINATED;
    }

    /**
     * 预先获取 1 个核心成员。
     *
     * @return 成功获取返回 {@code true}；核心已满或池非运行状态返回 {@code false}
     */
    public boolean prestartCoreMember() {
        return prestartCoreMembers(1) > 0;
    }

    /**
     * 预先获取所有核心成员。
     *
     * @return 实际获取的成员数量
     */
    public int prestartAllCoreMembers() {
        return prestartCoreMembers(Integer.MAX_VALUE);
    }

    // ==================== acquire / wait ====================

    private Entry<T> acquireEntry(long deadlineNanos, boolean throwOnTimeout) {
        for (;;) {
            if (lifecycleState != RUNNING) {
                throw new PoolShutdownException("pool is shutdown");
            }
            Entry<T> entry = takeLocalIdle();
            if (entry == null) {
                entry = stealSharedIdle();
            }
            if (entry != null) {
                if (expiryEnabled && shouldEvictIdle(entry)) {
                    evictOwnedEntry(entry);
                    continue;
                }
                Entry<T> delivered = deliverReusedEntry(entry);
                if (delivered != null) {
                    return delivered;
                }
                continue;
            }

            AdmissionResult<T> admission = admit(deadlineNanos);
            if (admission.type == AdmissionResult.ACQUIRE) {
                return acquireReservedAndAcquire();
            }
            if (admission.type == AdmissionResult.TIMEOUT) {
                if (throwOnTimeout) {
                    throw new PoolAcquireTimeoutException("acquire pool member timeout");
                }
                return null;
            }
            if (admission.type == AdmissionResult.ENTRY) {
                Entry<T> candidate = admission.entry;
                if (expiryEnabled && shouldEvictIdle(candidate)) {
                    evictOwnedEntry(candidate);
                    continue;
                }
                Entry<T> delivered = deliverReusedEntry(candidate);
                if (delivered != null) {
                    return delivered;
                }
                continue;
            }

            WaitResult<T> result = awaitWaiter(deadlineNanos, admission.waiterThread);
            if (result.timedOut) {
                if (throwOnTimeout) {
                    throw new PoolAcquireTimeoutException("acquire pool member timeout");
                }
                return null;
            }
            if (result.acquireGrant) {
                return acquireReservedAndAcquire();
            }
            if (result.entry != null) {
                Entry<T> handed = result.entry;
                if (expiryEnabled && shouldEvictIdle(handed)) {
                    evictOwnedEntry(handed);
                    continue;
                }
                Entry<T> delivered = deliverReusedEntry(handed);
                if (delivered != null) {
                    return delivered;
                }
                continue;
            }
        }
    }

    private AdmissionResult<T> admit(long deadlineNanos) {
        Thread current = Thread.currentThread();
        lock.lock();
        try {
            if (lifecycleState != RUNNING) {
                throw new PoolShutdownException("pool is shutdown");
            }
            Entry<T> entry = takeLocalIdle();
            if (entry == null) {
                entry = stealSharedIdle();
            }
            if (entry != null) {
                return AdmissionResult.entry(entry);
            }
            int total = totalCount.get();
            boolean acquire = false;
            boolean wait = false;
            if (acquisitionPolicy == MemberAcquirePolicy.QUEUE_FIRST) {
                if (total < corePoolSize || total == 0) {
                    acquire = true;
                } else if (waiters.get() < waitQueueCapacity) {
                    wait = true;
                } else if (total < maximumPoolSize) {
                    acquire = true;
                } else {
                    throw rejectedException();
                }
            } else {
                if (total < maximumPoolSize) {
                    acquire = true;
                } else if (waiters.get() < waitQueueCapacity) {
                    wait = true;
                } else {
                    throw rejectedException();
                }
            }
            if (acquire) {
                totalCount.incrementAndGet();
                pendingAcquires.incrementAndGet();
                return AdmissionResult.acquire();
            }
            if (wait) {
                if (deadlineNanos != Long.MAX_VALUE
                        && System.nanoTime() - deadlineNanos >= 0) {
                    return AdmissionResult.timeout();
                }
                waiters.incrementAndGet();
                Entry<T> raced = takeLocalIdle();
                if (raced == null) {
                    raced = stealSharedIdle();
                }
                if (raced != null) {
                    decrementWaiters();
                    return AdmissionResult.entry(raced);
                }
                waitingThreads.add(current);
                return AdmissionResult.wait(current);
            }
            throw rejectedException();
        } finally {
            lock.unlock();
        }
    }

    private PoolRejectedException rejectedException() {
        return new PoolRejectedException("pool is full: max=" + maximumPoolSize
                + ", waitQueue=" + waiters.get());
    }

    private WaitResult<T> awaitWaiter(long deadlineNanos, Thread current) {
        boolean slotConsumed = false;
        try {
            long remaining = deadlineNanos == Long.MAX_VALUE
                    ? Long.MAX_VALUE
                    : deadlineNanos - System.nanoTime();
            for (;;) {
                if (stopNow) {
                    throw new PoolShutdownException("pool is shutdown");
                }
                if (lifecycleState == SHUTDOWN && isUnservableForWaiters()) {
                    throw new PoolShutdownException("pool is shutdown");
                }
                Object token;
                try {
                    if (deadlineNanos == Long.MAX_VALUE) {
                        token = handoffQueue.take();
                    } else {
                        if (remaining <= 0) {
                            return WaitResult.timedOut();
                        }
                        token = handoffQueue.poll(remaining, TimeUnit.NANOSECONDS);
                    }
                } catch (InterruptedException e) {
                    if (lifecycleState == SHUTDOWN && (stopNow || isUnservableForWaiters())) {
                        throw new PoolShutdownException("pool is shutdown");
                    }
                    Thread.currentThread().interrupt();
                    throw new PoolException("interrupted while acquiring pool member", e);
                }
                if (token == null) {
                    return WaitResult.timedOut();
                }
                if (token == ACQUIRE_GRANT) {
                    slotConsumed = true;
                    return WaitResult.acquireGrant();
                }
                @SuppressWarnings("unchecked")
                Entry<T> entry = (Entry<T>) token;
                if (entry.state.compareAndSet(HANDOFF, IN_USE)) {
                    slotConsumed = true;
                    return WaitResult.entry(entry);
                }
                waiters.incrementAndGet();
                if (deadlineNanos != Long.MAX_VALUE) {
                    remaining = deadlineNanos - System.nanoTime();
                    if (remaining <= 0) {
                        return WaitResult.timedOut();
                    }
                }
            }
        } finally {
            waitingThreads.remove(current);
            if (!slotConsumed) {
                decrementWaiters();
            }
            abortUnservableWaiters();
            checkTermination();
        }
    }

    private Entry<T> takeLocalIdle() {
        ArrayList<Entry<T>> list = threadLocalIdle.get();
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry<T> entry = list.remove(i);
            if (entry.state.compareAndSet(IDLE, IN_USE)) {
                return entry;
            }
        }
        return null;
    }

    private Entry<T> stealSharedIdle() {
        for (Entry<T> entry : sharedList) {
            if (entry.state.compareAndSet(IDLE, IN_USE)) {
                return entry;
            }
        }
        return null;
    }

    private Entry<T> deliverReusedEntry(Entry<T> entry) {
        if (stopNow) {
            releaseOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        boolean accepted;
        try {
            accepted = source.beforeAcquire(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("beforeAcquire hook failed", t);
            accepted = false;
        }
        if (!accepted) {
            releaseOwnedEntry(entry);
            return null;
        }
        if (stopNow) {
            releaseOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        try {
            source.afterAcquire(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("afterAcquire hook failed", t);
        }
        return entry;
    }

    // ==================== creation ====================

    private Entry<T> acquireReservedAndAcquire() {
        lock.lock();
        try {
            if (lifecycleState != RUNNING) {
                pendingAcquires.decrementAndGet();
                totalCount.decrementAndGet();
                abortUnservableWaiters();
                checkTermination();
                throw new PoolShutdownException("pool is shutdown");
            }
        } finally {
            lock.unlock();
        }
        T member;
        try {
            member = source.acquire();
        } catch (Throwable t) {
            acquisitionFailed();
            throw new PoolException("acquire pool member failed", t);
        }
        if (member == null) {
            acquisitionFailed();
            throw new PoolException("acquire pool member returned null");
        }

        long now = expiryEnabled ? System.nanoTime() : 0L;
        Entry<T> entry = new Entry<T>(member, now, now);
        boolean added = false;
        lock.lock();
        try {
            pendingAcquires.decrementAndGet();
            if (lifecycleState == RUNNING) {
                entry.state.set(IN_USE);
                sharedList.add(entry);
                acquiredCount.incrementAndGet();
                updateLargest(sharedList.size());
                ensureMaintenanceStartedLocked();
                added = true;
            } else {
                totalCount.decrementAndGet();
                acquiredCount.incrementAndGet();
                releasedCount.incrementAndGet();
                pendingReleases.incrementAndGet();
            }
        } finally {
            lock.unlock();
        }
        if (!added) {
            releaseMemberSilently(member);
            pendingReleases.decrementAndGet();
            abortUnservableWaiters();
            checkTermination();
            throw new PoolShutdownException("pool is shutdown");
        }

        boolean accepted;
        Throwable failure = null;
        try {
            accepted = source.beforeAcquire(member);
        } catch (Throwable t) {
            LogUtils.warn("beforeAcquire hook failed", t);
            accepted = false;
            failure = t;
        }
        if (!accepted) {
            releaseOwnedEntry(entry);
            throw new PoolException("new pool member rejected by beforeAcquire", failure);
        }
        if (stopNow) {
            releaseOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        try {
            source.afterAcquire(member);
        } catch (Throwable t) {
            LogUtils.warn("afterAcquire hook failed", t);
        }
        return entry;
    }

    private void acquisitionFailed() {
        lock.lock();
        try {
            pendingAcquires.decrementAndGet();
            totalCount.decrementAndGet();
        } finally {
            lock.unlock();
        }
        grantAcquireToWaiterIfPossible();
        abortUnservableWaiters();
        checkTermination();
    }

    // ==================== release ====================

    private void releaseEntry(Entry<T> entry) {
        if (!entry.state.compareAndSet(IN_USE, RELEASING)) {
            throw new IllegalArgumentException("member is not borrowed from this pool");
        }
        boolean ok;
        try {
            ok = source.beforeRelease(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("beforeRelease hook failed", t);
            ok = false;
        }
        if (ok && expiryEnabled && maxLifetimeNanos > 0
                && System.nanoTime() - entry.acquireNanos >= maxLifetimeNanos) {
            ok = false;
        }

        if (ok) {
            int state = lifecycleState;
            if (state == RUNNING) {
                if (waiters.get() > 0) {
                    touchIdle(entry);
                    entry.state.set(HANDOFF);
                    if (!handoffToWaiter(entry)) {
                        if (entry.state.compareAndSet(HANDOFF, IDLE)) {
                            if (lifecycleState == RUNNING) {
                                cacheLocalIdle(entry);
                            } else {
                                releaseIdleEntry(entry);
                            }
                        }
                    }
                } else {
                    touchIdle(entry);
                    entry.state.set(IDLE);
                    if (lifecycleState == RUNNING) {
                        cacheLocalIdle(entry);
                    } else {
                        releaseIdleEntry(entry);
                    }
                }
            } else if (state == SHUTDOWN && !stopNow && waiters.get() > 0) {
                touchIdle(entry);
                entry.state.set(HANDOFF);
                if (!handoffToWaiter(entry)) {
                    if (entry.state.compareAndSet(HANDOFF, IDLE)) {
                        releaseIdleEntry(entry);
                    }
                }
            } else {
                releaseReleasingEntry(entry);
            }
        } else {
            releaseReleasingEntry(entry);
        }
        try {
            source.afterRelease(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("afterRelease hook failed", t);
        }
    }

    private void touchIdle(Entry<T> entry) {
        if (expiryEnabled) {
            entry.lastIdleNanos = System.nanoTime();
        }
    }

    private boolean handoffToWaiter(Entry<T> entry) {
        for (int i = 1, waiting = waiters.get(); waiting > 0; i++, waiting = waiters.get()) {
            if (entry.state.get() != HANDOFF) {
                return true;
            }
            if (handoffQueue.offer(entry)) {
                decrementWaiters();
                return true;
            }
            if ((i & 0x3ff) == 0x3ff || (waiting > 1 && i % waiting == 0 && i > waiting * 8)) {
                LockSupport.parkNanos(10_000L);
            } else {
                Thread.yield();
            }
        }
        return entry.state.get() != HANDOFF;
    }

    private void cacheLocalIdle(Entry<T> entry) {
        ArrayList<Entry<T>> list = threadLocalIdle.get();
        if (list.size() < THREAD_LOCAL_CACHE_LIMIT) {
            list.add(entry);
        }
    }

    private void decrementWaiters() {
        for (;;) {
            int current = waiters.get();
            if (current <= 0) {
                return;
            }
            if (waiters.compareAndSet(current, current - 1)) {
                return;
            }
        }
    }

    private boolean offerAcquireGrant() {
        for (int i = 1, waiting = waiters.get(); waiting > 0; i++, waiting = waiters.get()) {
            if (lifecycleState != RUNNING) {
                return false;
            }
            if (handoffQueue.offer(ACQUIRE_GRANT)) {
                decrementWaiters();
                return true;
            }
            if ((i & 0xff) == 0xff || (waiting > 1 && i % waiting == 0)) {
                LockSupport.parkNanos(10_000L);
            } else {
                Thread.yield();
            }
        }
        return false;
    }

    private void grantAcquireToWaiterIfPossible() {
        for (;;) {
            if (lifecycleState != RUNNING || waiters.get() <= 0) {
                return;
            }
            lock.lock();
            try {
                if (lifecycleState != RUNNING || waiters.get() <= 0) {
                    return;
                }
                if (totalCount.get() >= maximumPoolSize) {
                    return;
                }
                totalCount.incrementAndGet();
                pendingAcquires.incrementAndGet();
            } finally {
                lock.unlock();
            }
            if (offerAcquireGrant()) {
                return;
            }
            lock.lock();
            try {
                pendingAcquires.decrementAndGet();
                totalCount.decrementAndGet();
            } finally {
                lock.unlock();
            }
            if (lifecycleState != RUNNING || waiters.get() <= 0) {
                abortUnservableWaiters();
                checkTermination();
                return;
            }
        }
    }

    private boolean shouldEvictIdle(Entry<T> entry) {
        long now = System.nanoTime();
        if (maxLifetimeNanos > 0 && now - entry.acquireNanos >= maxLifetimeNanos) {
            return true;
        }
        if (keepAliveNanos > 0 && now - entry.lastIdleNanos >= keepAliveNanos) {
            return allowCoreMemberTimeout || sharedList.size() > corePoolSize;
        }
        return false;
    }

    private void evictOwnedEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(IN_USE, REMOVED)) {
            detachAndRelease(entry);
        }
    }

    private void releaseOwnedEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(IN_USE, REMOVED)) {
            detachAndRelease(entry);
        }
    }

    private void releaseReleasingEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(RELEASING, REMOVED)) {
            detachAndRelease(entry);
        }
    }

    private void releaseIdleEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(IDLE, REMOVED)) {
            detachAndRelease(entry);
        }
    }

    private void detachAndRelease(Entry<T> entry) {
        if (!sharedList.remove(entry)) {
            return;
        }
        totalCount.decrementAndGet();
        releasedCount.incrementAndGet();
        pendingReleases.incrementAndGet();
        releaseMemberSilently(entry.member);
        pendingReleases.decrementAndGet();
        if (lifecycleState == RUNNING) {
            grantAcquireToWaiterIfPossible();
        }
        abortUnservableWaiters();
        checkTermination();
    }

    private void releaseMemberSilently(T member) {
        try {
            source.release(member);
        } catch (Throwable t) {
            LogUtils.error("release pool member failed", t);
        }
    }

    private List<Entry<T>> drainIdleForReleaseLocked() {
        List<Entry<T>> toRelease = null;
        for (Entry<T> entry : sharedList) {
            if (entry.state.compareAndSet(IDLE, REMOVED)) {
                if (!sharedList.remove(entry)) {
                    continue;
                }
                totalCount.decrementAndGet();
                releasedCount.incrementAndGet();
                pendingReleases.incrementAndGet();
                if (toRelease == null) {
                    toRelease = new ArrayList<Entry<T>>(2);
                }
                toRelease.add(entry);
            }
        }
        return toRelease;
    }

    private void releaseDetachedEntries(List<Entry<T>> entries) {
        if (entries == null) {
            return;
        }
        for (Entry<T> entry : entries) {
            releaseMemberSilently(entry.member);
            pendingReleases.decrementAndGet();
        }
    }

    // ==================== prestart ====================

    private int prestartCoreMembers(int limit) {
        int started = 0;
        while (started < limit) {
            lock.lock();
            try {
                if (lifecycleState != RUNNING) {
                    return started;
                }
                if (totalCount.get() >= corePoolSize) {
                    return started;
                }
                totalCount.incrementAndGet();
                pendingAcquires.incrementAndGet();
            } finally {
                lock.unlock();
            }

            T member;
            try {
                member = source.acquire();
            } catch (Throwable t) {
                acquisitionFailed();
                throw new PoolException("acquire pool member failed", t);
            }
            if (member == null) {
                acquisitionFailed();
                throw new PoolException("acquire pool member returned null");
            }

            long now = expiryEnabled ? System.nanoTime() : 0L;
            Entry<T> entry = new Entry<T>(member, now, now);
            boolean added = false;
            lock.lock();
            try {
                pendingAcquires.decrementAndGet();
                if (lifecycleState == RUNNING) {
                    entry.state.set(IDLE);
                    sharedList.add(entry);
                    acquiredCount.incrementAndGet();
                    updateLargest(sharedList.size());
                    ensureMaintenanceStartedLocked();
                    added = true;
                } else {
                    totalCount.decrementAndGet();
                    acquiredCount.incrementAndGet();
                    releasedCount.incrementAndGet();
                    pendingReleases.incrementAndGet();
                }
            } finally {
                lock.unlock();
            }
            if (!added) {
                releaseMemberSilently(member);
                pendingReleases.decrementAndGet();
                abortUnservableWaiters();
                checkTermination();
                return started;
            }
            if (waiters.get() > 0) {
                entry.state.set(HANDOFF);
                if (!handoffToWaiter(entry)) {
                    if (entry.state.compareAndSet(HANDOFF, IDLE)) {
                        if (lifecycleState == RUNNING) {
                            cacheLocalIdle(entry);
                        } else {
                            releaseIdleEntry(entry);
                        }
                    }
                }
            }
            started++;
        }
        return started;
    }

    // ==================== maintenance ====================

    private void ensureMaintenanceStartedLocked() {
        if (maintenanceThread == null && expiryEnabled && lifecycleState == RUNNING) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    maintenanceLoop();
                }
            }, "pool-maintenance-" + poolId);
            thread.setDaemon(true);
            maintenanceThread = thread;
            thread.start();
        }
    }

    private void maintenanceLoop() {
        for (;;) {
            List<Entry<T>> expired = null;
            lock.lock();
            try {
                if (lifecycleState != RUNNING) {
                    return;
                }
                expired = collectExpiredIdleLocked();
                if (expired == null) {
                    try {
                        maintenanceSignal.awaitNanos(maintenanceIntervalNanos);
                    } catch (InterruptedException e) {
                        if (lifecycleState != RUNNING) {
                            return;
                        }
                    }
                }
            } finally {
                lock.unlock();
            }
            if (expired != null) {
                for (Entry<T> entry : expired) {
                    releaseMemberSilently(entry.member);
                    pendingReleases.decrementAndGet();
                }
                if (lifecycleState == RUNNING) {
                    grantAcquireToWaiterIfPossible();
                }
                abortUnservableWaiters();
                checkTermination();
            }
        }
    }

    private List<Entry<T>> collectExpiredIdleLocked() {
        long now = System.nanoTime();
        List<Entry<T>> expired = null;
        for (Entry<T> entry : sharedList) {
            if (entry.state.get() != IDLE) {
                continue;
            }
            boolean lifetimeExpired = maxLifetimeNanos > 0
                    && now - entry.acquireNanos >= maxLifetimeNanos;
            boolean idleExpired = keepAliveNanos > 0
                    && now - entry.lastIdleNanos >= keepAliveNanos;
            boolean evictByKeepAlive = idleExpired
                    && (allowCoreMemberTimeout || sharedList.size() > corePoolSize);
            if (lifetimeExpired || evictByKeepAlive) {
                if (entry.state.compareAndSet(IDLE, REMOVED)) {
                    if (!sharedList.remove(entry)) {
                        continue;
                    }
                    totalCount.decrementAndGet();
                    releasedCount.incrementAndGet();
                    pendingReleases.incrementAndGet();
                    if (expired == null) {
                        expired = new ArrayList<Entry<T>>(2);
                    }
                    expired.add(entry);
                }
            }
        }
        return expired;
    }

    // ==================== lifecycle helpers ====================

    private boolean isUnservableForWaiters() {
        return !stopNow && sharedList.isEmpty() && pendingAcquires.get() == 0
                && totalCount.get() == 0;
    }

    private void abortUnservableWaiters() {
        if (lifecycleState != SHUTDOWN || waiters.get() <= 0) {
            return;
        }
        if (!stopNow && !(sharedList.isEmpty() && pendingAcquires.get() == 0
                && totalCount.get() == 0)) {
            return;
        }
        for (Thread thread : waitingThreads) {
            thread.interrupt();
        }
    }

    private void checkTermination() {
        if (lifecycleState == RUNNING) {
            return;
        }
        lock.lock();
        try {
            if (lifecycleState == SHUTDOWN
                    && sharedList.isEmpty()
                    && pendingAcquires.get() == 0
                    && totalCount.get() == 0
                    && waiters.get() == 0
                    && pendingReleases.get() == 0) {
                lifecycleState = TERMINATED;
                termination.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    private void rememberLastBorrowed(Entry<T> entry) {
        lastBorrowed.set(entry);
    }

    private void updateLargest(int size) {
        for (;;) {
            int current = largestPoolSize.get();
            if (size <= current || largestPoolSize.compareAndSet(current, size)) {
                return;
            }
        }
    }

    private static long saturatedAdd(long base, long increment) {
        if (increment <= 0) {
            return base;
        }
        if (base > Long.MAX_VALUE - increment) {
            return Long.MAX_VALUE;
        }
        return base + increment;
    }
}
