package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.LogUtils;
import com.tingfeng.util.java.base.lang.exception.PoolAcquireTimeoutException;
import com.tingfeng.util.java.base.lang.exception.PoolException;
import com.tingfeng.util.java.base.lang.exception.PoolRejectedException;
import com.tingfeng.util.java.base.lang.exception.PoolShutdownException;

import java.util.ArrayList;
import java.util.Collections;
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
 * 基于 HikariCP {@code ConcurrentBag} 高性能风格的固定容量资源池。
 *
 * <p>热路径特点：</p>
 * <ul>
 *     <li>借用优先从当前线程的 ThreadLocal LIFO 空闲缓存无锁获取；</li>
 *     <li>其次扫描共享 {@link CopyOnWriteArrayList}，通过 entry 状态 CAS 抢占空闲成员；</li>
 *     <li>无空闲且容量允许时懒创建成员，创建名额通过原子计数预留，保证不超过最大成员数；</li>
 *     <li>达到最大容量后通过公平 {@link SynchronousQueue} 交接成员给等待者，归还时先直接 offer 给等待者，
 *     无等待者才放回线程本地缓存。</li>
 * </ul>
 *
 * <p>仅支持固定/简单池配置：要求 {@code corePoolSize == maximumPoolSize}、不启用空闲淘汰
 * （{@code maxLifetimeMillis == 0} 且 {@code allowCoreMemberTimeout == false}）。
 * 完整策略与淘汰能力请使用 {@link ResourcePool}。</p>
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public final class ConcurrentBagResourcePool<T> extends AbstractPool<T> {

    private static final int RUNNING = 0;
    private static final int SHUTDOWN = 1;
    private static final int TERMINATED = 2;

    private static final int IDLE = 0;
    private static final int IN_USE = 1;
    private static final int RELEASING = 2;
    private static final int REMOVED = -1;

    private static final int THREAD_LOCAL_CACHE_LIMIT = 16;

    private static final class Entry<T> {
        final T member;
        final AtomicInteger state = new AtomicInteger(IDLE);

        Entry(T member) {
            this.member = member;
        }
    }

    private final PoolMemberFactory<T> factory;
    private final int corePoolSize;
    private final int maximumPoolSize;
    private final int waitQueueCapacity;
    private final long acquireTimeoutNanos;

    private final CopyOnWriteArrayList<Entry<T>> sharedList =
            new CopyOnWriteArrayList<Entry<T>>();
    private final ThreadLocal<ArrayList<Entry<T>>> threadLocalList =
            new ThreadLocal<ArrayList<Entry<T>>>() {
                @Override
                protected ArrayList<Entry<T>> initialValue() {
                    return new ArrayList<Entry<T>>(THREAD_LOCAL_CACHE_LIMIT);
                }
            };
    private final ThreadLocal<Entry<T>> lastBorrowed = new ThreadLocal<Entry<T>>();
    private final SynchronousQueue<Entry<T>> handoffQueue = new SynchronousQueue<Entry<T>>(true);
    private final AtomicInteger waiters = new AtomicInteger();
    private final Set<Thread> waitingThreads =
            Collections.newSetFromMap(new ConcurrentHashMap<Thread, Boolean>());
    private final AtomicInteger totalCount = new AtomicInteger();
    private final AtomicInteger pendingCreates = new AtomicInteger();
    private final AtomicInteger largestPoolSize = new AtomicInteger();
    private final AtomicLong createdCount = new AtomicLong();
    private final AtomicLong destroyedCount = new AtomicLong();

    private final ReentrantLock lifecycleLock = new ReentrantLock();
    private final Condition termination = lifecycleLock.newCondition();
    private volatile int lifecycleState = RUNNING;
    private volatile boolean stopNow = false;

    /**
     * 创建固定容量资源池
     *
     * @param config  池配置，要求 corePoolSize == maximumPoolSize 且无生命周期淘汰
     * @param factory 成员工厂
     */
    public ConcurrentBagResourcePool(PoolConfig config, PoolMemberFactory<T> factory) {
        Objects.requireNonNull(config, "config");
        this.factory = Objects.requireNonNull(factory, "factory");
        if (config.getCorePoolSize() != config.getMaximumPoolSize()) {
            throw new IllegalArgumentException(
                    "ConcurrentBagResourcePool requires corePoolSize == maximumPoolSize");
        }
        if (config.getMaxLifetimeNanos() > 0 || config.isAllowCoreMemberTimeout()) {
            throw new IllegalArgumentException(
                    "ConcurrentBagResourcePool does not support maxLifetime or core member timeout");
        }
        this.corePoolSize = config.getCorePoolSize();
        this.maximumPoolSize = config.getMaximumPoolSize();
        this.waitQueueCapacity = config.getWaitQueueCapacity();
        this.acquireTimeoutNanos = config.getAcquireTimeoutNanos();
    }

    @Override
    public T acquire() {
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        Entry<T> entry = acquireEntry(deadline);
        if (entry == null) {
            throw new PoolAcquireTimeoutException("acquire pool member timeout");
        }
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
        Entry<T> entry = acquireEntry(deadline);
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
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        Entry<T> entry = acquireEntry(deadline);
        if (entry == null) {
            throw new PoolAcquireTimeoutException("acquire pool member timeout");
        }
        try {
            return action.apply(entry.member);
        } finally {
            releaseEntry(entry);
        }
    }

    @Override
    public void accept(Consumer<? super T> action) {
        Objects.requireNonNull(action, "action");
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        Entry<T> entry = acquireEntry(deadline);
        if (entry == null) {
            throw new PoolAcquireTimeoutException("acquire pool member timeout");
        }
        try {
            action.accept(entry.member);
        } finally {
            releaseEntry(entry);
        }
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
                waiters.get(), pendingCreates.get(), largestPoolSize.get(),
                createdCount.get(), destroyedCount.get());
    }

    @Override
    public void shutdown() {
        boolean drain;
        lifecycleLock.lock();
        try {
            if (lifecycleState == TERMINATED) {
                return;
            }
            drain = lifecycleState == RUNNING;
            if (drain) {
                lifecycleState = SHUTDOWN;
            }
        } finally {
            lifecycleLock.unlock();
        }
        if (drain) {
            drainIdleEntries();
            abortUnservableWaiters();
            checkTermination();
        }
    }

    @Override
    public void shutdownNow() {
        lifecycleLock.lock();
        try {
            if (lifecycleState == TERMINATED) {
                return;
            }
            lifecycleState = SHUTDOWN;
            stopNow = true;
        } finally {
            lifecycleLock.unlock();
        }
        drainIdleEntries();
        abortUnservableWaiters();
        checkTermination();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(unit, "unit");
        long nanos = timeout <= 0 ? 0 : unit.toNanos(timeout);
        lifecycleLock.lock();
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
            lifecycleLock.unlock();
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
     * 预创建 1 个核心成员
     *
     * @return 成功创建返回 {@code true}；容量已满或池非运行状态返回 {@code false}
     */
    public boolean prestartCoreMember() {
        return prestartCoreMembers(1) > 0;
    }

    /**
     * 预创建全部核心成员
     *
     * @return 实际创建的成员数
     */
    public int prestartAllCoreMembers() {
        return prestartCoreMembers(Integer.MAX_VALUE);
    }

    // ==================== acquire / release internals ====================

    private Entry<T> acquireEntry(long deadlineNanos) {
        for (;;) {
            if (lifecycleState != RUNNING) {
                throw new PoolShutdownException("pool is shutdown");
            }
            Entry<T> entry = takeLocalIdle();
            if (entry == null) {
                entry = stealSharedIdle();
            }
            if (entry != null) {
                Entry<T> delivered = deliverReusedEntry(entry);
                if (delivered != null) {
                    return delivered;
                }
                continue;
            }
            if (reserveCreate()) {
                return createReservedAndAcquire();
            }
            Entry<T> handed = waitForEntry(deadlineNanos);
            if (handed == null) {
                return null;
            }
            Entry<T> delivered = deliverReusedEntry(handed);
            if (delivered != null) {
                return delivered;
            }
        }
    }

    private Entry<T> takeLocalIdle() {
        ArrayList<Entry<T>> list = threadLocalList.get();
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
            destroyOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        boolean accepted;
        try {
            accepted = factory.beforeAcquire(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("beforeAcquire hook failed", t);
            accepted = false;
        }
        if (!accepted) {
            destroyOwnedEntry(entry);
            return null;
        }
        if (stopNow) {
            destroyOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        try {
            factory.afterAcquire(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("afterAcquire hook failed", t);
        }
        return entry;
    }

    private boolean reserveCreate() {
        for (;;) {
            int current = totalCount.get();
            if (current >= maximumPoolSize) {
                return false;
            }
            if (totalCount.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private Entry<T> createReservedAndAcquire() {
        pendingCreates.incrementAndGet();
        T member;
        try {
            member = factory.create();
        } catch (Throwable t) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            if (lifecycleState == RUNNING && waiters.get() > 0) {
                refillForWaiters();
            }
            abortUnservableWaiters();
            checkTermination();
            throw new PoolException("create pool member failed", t);
        }
        if (member == null) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            if (lifecycleState == RUNNING && waiters.get() > 0) {
                refillForWaiters();
            }
            abortUnservableWaiters();
            checkTermination();
            throw new PoolException("create pool member returned null");
        }
        createdCount.incrementAndGet();
        if (lifecycleState != RUNNING) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            destroyedCount.incrementAndGet();
            destroyMemberSilently(member);
            abortUnservableWaiters();
            checkTermination();
            throw new PoolShutdownException("pool is shutdown");
        }
        Entry<T> entry = new Entry<T>(member);
        entry.state.set(IN_USE);
        sharedList.add(entry);
        pendingCreates.decrementAndGet();
        updateLargest();

        boolean accepted;
        Throwable failure = null;
        try {
            accepted = factory.beforeAcquire(member);
        } catch (Throwable t) {
            LogUtils.warn("beforeAcquire hook failed", t);
            accepted = false;
            failure = t;
        }
        if (!accepted) {
            destroyOwnedEntry(entry);
            throw new PoolException("new pool member rejected by beforeAcquire", failure);
        }
        if (stopNow) {
            destroyOwnedEntry(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        try {
            factory.afterAcquire(member);
        } catch (Throwable t) {
            LogUtils.warn("afterAcquire hook failed", t);
        }
        return entry;
    }

    private Entry<T> waitForEntry(long deadlineNanos) {
        Thread current = Thread.currentThread();
        for (;;) {
            int currentWaiters = waiters.get();
            if (currentWaiters >= waitQueueCapacity) {
                throw new PoolRejectedException("pool is full: max=" + maximumPoolSize
                        + ", waitQueue=" + currentWaiters);
            }
            if (waiters.compareAndSet(currentWaiters, currentWaiters + 1)) {
                break;
            }
        }
        waitingThreads.add(current);
        try {
            if (lifecycleState != RUNNING
                    || (lifecycleState == SHUTDOWN && (stopNow || isUnservableForWaiters()))) {
                throw new PoolShutdownException("pool is shutdown");
            }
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
                Entry<T> entry;
                try {
                    if (deadlineNanos == Long.MAX_VALUE) {
                        entry = handoffQueue.take();
                    } else {
                        if (remaining <= 0) {
                            return null;
                        }
                        entry = handoffQueue.poll(remaining, TimeUnit.NANOSECONDS);
                    }
                } catch (InterruptedException e) {
                    if (lifecycleState == SHUTDOWN && (stopNow || isUnservableForWaiters())) {
                        throw new PoolShutdownException("pool is shutdown");
                    }
                    Thread.currentThread().interrupt();
                    throw new PoolException("interrupted while acquiring pool member", e);
                }
                if (entry == null) {
                    return null;
                }
                if (entry.state.compareAndSet(IDLE, IN_USE)) {
                    return entry;
                }
                if (deadlineNanos != Long.MAX_VALUE) {
                    remaining = deadlineNanos - System.nanoTime();
                    if (remaining <= 0) {
                        return null;
                    }
                }
            }
        } finally {
            waitingThreads.remove(current);
            waiters.decrementAndGet();
            abortUnservableWaiters();
            checkTermination();
        }
    }

    private void releaseEntry(Entry<T> entry) {
        if (!entry.state.compareAndSet(IN_USE, RELEASING)) {
            throw new IllegalArgumentException("member is not borrowed from this pool");
        }
        boolean ok;
        try {
            ok = factory.beforeRelease(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("beforeRelease hook failed", t);
            ok = false;
        }
        if (ok) {
            int state = lifecycleState;
            if (state == RUNNING) {
                entry.state.set(IDLE);
                boolean handed = waiters.get() > 0 && handoffToWaiter(entry);
                if (!handed) {
                    if (lifecycleState == RUNNING) {
                        cacheLocalIdle(entry);
                    } else {
                        destroyIdleEntry(entry);
                    }
                }
            } else if (state == SHUTDOWN && !stopNow && waiters.get() > 0) {
                entry.state.set(IDLE);
                if (!handoffToWaiter(entry)) {
                    destroyIdleEntry(entry);
                }
            } else {
                destroyOwnedEntry(entry);
            }
        } else {
            destroyOwnedEntry(entry);
        }
        try {
            factory.afterRelease(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("afterRelease hook failed", t);
        }
    }

    private boolean handoffToWaiter(Entry<T> entry) {
        for (int i = 1, waiting = waiters.get(); waiting > 0; i++, waiting = waiters.get()) {
            if (entry.state.get() != IDLE || handoffQueue.offer(entry)) {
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

    private void cacheLocalIdle(Entry<T> entry) {
        ArrayList<Entry<T>> list = threadLocalList.get();
        if (list.size() < THREAD_LOCAL_CACHE_LIMIT) {
            list.add(entry);
        }
    }

    private void refillForWaiters() {
        if (lifecycleState != RUNNING || waiters.get() <= 0) {
            return;
        }
        if (!reserveCreate()) {
            return;
        }
        pendingCreates.incrementAndGet();
        T member;
        try {
            member = factory.create();
        } catch (Throwable t) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            LogUtils.warn("refill pool member failed", t);
            abortUnservableWaiters();
            checkTermination();
            return;
        }
        if (member == null) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            abortUnservableWaiters();
            checkTermination();
            return;
        }
        createdCount.incrementAndGet();
        if (lifecycleState != RUNNING) {
            pendingCreates.decrementAndGet();
            totalCount.decrementAndGet();
            destroyedCount.incrementAndGet();
            destroyMemberSilently(member);
            abortUnservableWaiters();
            checkTermination();
            return;
        }
        Entry<T> entry = new Entry<T>(member);
        entry.state.set(IDLE);
        sharedList.add(entry);
        pendingCreates.decrementAndGet();
        updateLargest();
        if (waiters.get() > 0) {
            handoffToWaiter(entry);
        }
    }

    // ==================== prestart ====================

    private int prestartCoreMembers(int limit) {
        int created = 0;
        while (created < limit) {
            if (lifecycleState != RUNNING) {
                return created;
            }
            if (!reserveCreate()) {
                return created;
            }
            pendingCreates.incrementAndGet();
            T member;
            try {
                member = factory.create();
            } catch (Throwable t) {
                pendingCreates.decrementAndGet();
                totalCount.decrementAndGet();
                if (lifecycleState == RUNNING && waiters.get() > 0) {
                    refillForWaiters();
                }
                abortUnservableWaiters();
                checkTermination();
                throw new PoolException("create pool member failed", t);
            }
            if (member == null) {
                pendingCreates.decrementAndGet();
                totalCount.decrementAndGet();
                if (lifecycleState == RUNNING && waiters.get() > 0) {
                    refillForWaiters();
                }
                abortUnservableWaiters();
                checkTermination();
                throw new PoolException("create pool member returned null");
            }
            createdCount.incrementAndGet();
            Entry<T> entry = new Entry<T>(member);
            entry.state.set(IDLE);
            sharedList.add(entry);
            pendingCreates.decrementAndGet();
            updateLargest();
            if (lifecycleState != RUNNING) {
                destroyIdleEntry(entry);
                abortUnservableWaiters();
                checkTermination();
                return created;
            }
            if (waiters.get() > 0) {
                handoffToWaiter(entry);
            }
            created++;
        }
        return created;
    }

    // ==================== destruction / lifecycle helpers ====================

    private void destroyOwnedEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(IN_USE, REMOVED)
                || entry.state.compareAndSet(RELEASING, REMOVED)) {
            demolish(entry);
        }
    }

    private void destroyIdleEntry(Entry<T> entry) {
        if (entry.state.compareAndSet(IDLE, REMOVED)) {
            demolish(entry);
        }
    }

    private void demolish(Entry<T> entry) {
        destroyMemberSilently(entry.member);
        sharedList.remove(entry);
        totalCount.decrementAndGet();
        destroyedCount.incrementAndGet();
        if (lifecycleState == RUNNING && waiters.get() > 0) {
            refillForWaiters();
        }
        abortUnservableWaiters();
        checkTermination();
    }

    private void destroyMemberSilently(T member) {
        try {
            factory.destroy(member);
        } catch (Throwable t) {
            LogUtils.error("destroy pool member failed", t);
        }
    }

    private void drainIdleEntries() {
        for (Entry<T> entry : sharedList) {
            destroyIdleEntry(entry);
        }
    }

    private boolean isUnservableForWaiters() {
        return !stopNow && sharedList.isEmpty() && pendingCreates.get() == 0;
    }

    private void abortUnservableWaiters() {
        if (lifecycleState != SHUTDOWN || waiters.get() <= 0) {
            return;
        }
        if (!stopNow && !(sharedList.isEmpty() && pendingCreates.get() == 0)) {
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
        lifecycleLock.lock();
        try {
            if (lifecycleState == SHUTDOWN
                    && sharedList.isEmpty()
                    && pendingCreates.get() == 0
                    && waiters.get() == 0) {
                lifecycleState = TERMINATED;
                termination.signalAll();
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    private void rememberLastBorrowed(Entry<T> entry) {
        lastBorrowed.set(entry);
    }

    private void updateLargest() {
        int size = sharedList.size();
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
