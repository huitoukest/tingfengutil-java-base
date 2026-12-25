package com.tingfeng.util.java.base.pool;

import com.tingfeng.util.java.base.LogUtils;
import com.tingfeng.util.java.base.lang.exception.PoolAcquireTimeoutException;
import com.tingfeng.util.java.base.lang.exception.PoolException;
import com.tingfeng.util.java.base.lang.exception.PoolRejectedException;
import com.tingfeng.util.java.base.lang.exception.PoolShutdownException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 通用资源池默认实现。
 *
 * <p>并发控制基于单把 {@link ReentrantLock} + {@link Condition}：
 * 空闲成员存放在 FIFO 队列中；等待借用者存放在 FIFO {@link Waiter} 队列中，
 * 归还时直接交接给队首等待者，避免轮询和惊群。成员的物理创建/销毁以及所有钩子均在池主锁外执行。</p>
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public final class ResourcePool<T> extends AbstractPool<T> {

    private static final AtomicLong POOL_ID = new AtomicLong();

    private enum State {
        RUNNING,
        SHUTDOWN,
        TERMINATED
    }

    private enum EntryState {
        IDLE,
        ACQUIRING,
        HANDED,
        BORROWED,
        RELEASING,
        EVICTED
    }

    private static final class PoolEntry<T> {
        final T member;
        final long createNanos;
        EntryState state;
        long lastIdleNanos;

        PoolEntry(T member, long createNanos) {
            this.member = member;
            this.createNanos = createNanos;
        }
    }

    private static final class Waiter<T> {
        final Condition condition;
        PoolEntry<T> handedMember;
        boolean createGrant;
        boolean aborted;

        Waiter(ReentrantLock lock) {
            this.condition = lock.newCondition();
        }
    }

    private static final class WaitOutcome<T> {
        PoolEntry<T> entry;
        PoolEntry<T> toDestroy;
        boolean createGrant;
        boolean timedOut;
        boolean aborted;
        InterruptedException interrupted;

        static <T> WaitOutcome<T> entry(PoolEntry<T> entry) {
            WaitOutcome<T> outcome = new WaitOutcome<T>();
            outcome.entry = entry;
            return outcome;
        }

        static <T> WaitOutcome<T> createGrant() {
            WaitOutcome<T> outcome = new WaitOutcome<T>();
            outcome.createGrant = true;
            return outcome;
        }

        static <T> WaitOutcome<T> timedOut() {
            WaitOutcome<T> outcome = new WaitOutcome<T>();
            outcome.timedOut = true;
            return outcome;
        }

        static <T> WaitOutcome<T> aborted(PoolEntry<T> toDestroy) {
            WaitOutcome<T> outcome = new WaitOutcome<T>();
            outcome.aborted = true;
            outcome.toDestroy = toDestroy;
            return outcome;
        }

        static <T> WaitOutcome<T> interrupted(InterruptedException error, PoolEntry<T> toDestroy) {
            WaitOutcome<T> outcome = new WaitOutcome<T>();
            outcome.interrupted = error;
            outcome.toDestroy = toDestroy;
            return outcome;
        }
    }

    private static final class AcquireResult<T> {
        final T member;
        final boolean retry;

        private AcquireResult(T member, boolean retry) {
            this.member = member;
            this.retry = retry;
        }

        static <T> AcquireResult<T> member(T member) {
            return new AcquireResult<T>(member, false);
        }

        static <T> AcquireResult<T> retry() {
            return new AcquireResult<T>(null, true);
        }
    }

    private final long poolId = POOL_ID.incrementAndGet();
    private final PoolConfig config;
    private final PoolMemberFactory<T> factory;
    private final int corePoolSize;
    private final int maximumPoolSize;
    private final MemberCreationPolicy creationPolicy;
    private final int waitQueueCapacity;
    private final long acquireTimeoutNanos;
    private final long keepAliveNanos;
    private final long maxLifetimeNanos;
    private final long maintenanceIntervalNanos;
    private final boolean allowCoreMemberTimeout;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition termination = lock.newCondition();
    private final Condition maintenanceSignal = lock.newCondition();
    private final ArrayDeque<PoolEntry<T>> idle = new ArrayDeque<>();
    private final ArrayDeque<Waiter<T>> waiters = new ArrayDeque<>();
    private final Set<PoolEntry<T>> members =
            Collections.newSetFromMap(new IdentityHashMap<PoolEntry<T>, Boolean>());
    private final IdentityHashMap<T, PoolEntry<T>> activeByMember = new IdentityHashMap<>();

    private State state = State.RUNNING;
    private boolean stopNow = false;
    private int pendingCreateCount = 0;
    private int pendingDestroyCount = 0;
    private int largestPoolSize = 0;
    private long createdCount = 0;
    private long destroyedCount = 0;
    private Thread maintenanceThread;

    /**
     * 创建资源池
     *
     * @param config  池配置
     * @param factory 成员工厂
     */
    public ResourcePool(PoolConfig config, PoolMemberFactory<T> factory) {
        this.config = Objects.requireNonNull(config, "config");
        this.factory = Objects.requireNonNull(factory, "factory");
        this.corePoolSize = config.getCorePoolSize();
        this.maximumPoolSize = config.getMaximumPoolSize();
        this.creationPolicy = config.getMemberCreationPolicy();
        this.waitQueueCapacity = config.getWaitQueueCapacity();
        this.acquireTimeoutNanos = config.getAcquireTimeoutNanos();
        this.keepAliveNanos = config.getKeepAliveNanos();
        this.maxLifetimeNanos = config.getMaxLifetimeNanos();
        this.maintenanceIntervalNanos = config.getMaintenanceIntervalNanos();
        this.allowCoreMemberTimeout = config.isAllowCoreMemberTimeout();
    }

    @Override
    public T acquire() {
        long deadline = acquireTimeoutNanos <= 0
                ? Long.MAX_VALUE
                : saturatedAdd(System.nanoTime(), acquireTimeoutNanos);
        return acquireInternal(deadline, true);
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
        return acquireInternal(deadline, false);
    }

    @Override
    public void release(T member) {
        if (member == null) {
            throw new IllegalArgumentException("member must not be null");
        }
        PoolEntry<T> entry;
        lock.lock();
        try {
            entry = activeByMember.remove(member);
            if (entry == null) {
                throw new IllegalArgumentException("member is not borrowed from this pool");
            }
            entry.state = EntryState.RELEASING;
        } finally {
            lock.unlock();
        }

        boolean ok;
        try {
            ok = factory.beforeRelease(member);
        } catch (Throwable t) {
            LogUtils.warn("beforeRelease hook failed", t);
            ok = false;
        }

        boolean destroy = false;
        lock.lock();
        try {
            long now = System.nanoTime();
            if (ok && isLifetimeExpiredLocked(entry, now)) {
                ok = false;
            }
            if (ok) {
                if (!waiters.isEmpty() && (state == State.RUNNING || (state == State.SHUTDOWN && !stopNow))) {
                    Waiter<T> waiter = waiters.pollFirst();
                    entry.state = EntryState.HANDED;
                    waiter.handedMember = entry;
                    waiter.condition.signal();
                } else if (state == State.RUNNING) {
                    entry.state = EntryState.IDLE;
                    entry.lastIdleNanos = now;
                    idle.addLast(entry);
                } else {
                    detachForDestroyLocked(entry);
                    destroy = true;
                    grantCreateToHeadWaiterLocked();
                }
            } else {
                detachForDestroyLocked(entry);
                destroy = true;
                grantCreateToHeadWaiterLocked();
            }
            failUnservableWaitersLocked();
            checkTerminationLocked();
        } finally {
            lock.unlock();
        }

        if (destroy) {
            destroyDetachedMember(entry);
        }
        try {
            factory.afterRelease(member);
        } catch (Throwable t) {
            LogUtils.warn("afterRelease hook failed", t);
        }
    }

    @Override
    public PoolStats stats() {
        lock.lock();
        try {
            int poolSize = members.size();
            int idleCount = idle.size();
            int activeCount = poolSize - idleCount;
            return new PoolStats(corePoolSize, maximumPoolSize, poolSize, activeCount, idleCount,
                    waiters.size(), pendingCreateCount, largestPoolSize, createdCount, destroyedCount);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 预创建 1 个核心成员
     *
     * @return 成功创建返回 {@code true}；已达到核心数或池非运行状态返回 {@code false}
     */
    public boolean prestartCoreMember() {
        return prestartCoreMembers(1) > 0;
    }

    /**
     * 预创建所有核心成员（直到成员数达到 corePoolSize）
     *
     * @return 实际创建的成员数量
     */
    public int prestartAllCoreMembers() {
        return prestartCoreMembers(Integer.MAX_VALUE);
    }

    @Override
    public void shutdown() {
        List<PoolEntry<T>> toDestroy = null;
        lock.lock();
        try {
            if (state == State.TERMINATED) {
                return;
            }
            if (state == State.RUNNING) {
                state = State.SHUTDOWN;
                toDestroy = drainIdleForDestroyLocked();
                maintenanceSignal.signalAll();
                failUnservableWaitersLocked();
                checkTerminationLocked();
            }
        } finally {
            lock.unlock();
        }
        if (toDestroy != null) {
            destroyEntries(toDestroy);
        }
    }

    @Override
    public void shutdownNow() {
        List<PoolEntry<T>> toDestroy;
        lock.lock();
        try {
            if (state == State.TERMINATED) {
                return;
            }
            state = State.SHUTDOWN;
            stopNow = true;
            while (!waiters.isEmpty()) {
                Waiter<T> waiter = waiters.pollFirst();
                waiter.aborted = true;
                waiter.condition.signal();
            }
            toDestroy = drainIdleForDestroyLocked();
            maintenanceSignal.signalAll();
            failUnservableWaitersLocked();
            checkTerminationLocked();
        } finally {
            lock.unlock();
        }
        if (toDestroy != null) {
            destroyEntries(toDestroy);
        }
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(unit, "unit");
        long nanos = timeout <= 0 ? 0 : unit.toNanos(timeout);
        lock.lock();
        try {
            if (state == State.TERMINATED) {
                return true;
            }
            if (nanos <= 0) {
                return false;
            }
            long deadline = saturatedAdd(System.nanoTime(), nanos);
            for (;;) {
                if (state == State.TERMINATED) {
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
        lock.lock();
        try {
            return state != State.RUNNING;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean isTerminated() {
        lock.lock();
        try {
            return state == State.TERMINATED;
        } finally {
            lock.unlock();
        }
    }

    // ==================== acquire/release internals ====================

    private T acquireInternal(long deadline, boolean throwOnTimeout) {
        for (;;) {
            PoolEntry<T> entry = null;
            boolean reservedCreate = false;
            Waiter<T> waiter = null;
            boolean immediateTimeout = false;
            List<PoolEntry<T>> expired = null;

            lock.lock();
            try {
                if (state != State.RUNNING) {
                    throw new PoolShutdownException("pool is shutdown");
                }
                while (!idle.isEmpty()) {
                    PoolEntry<T> candidate = idle.pollFirst();
                    if (isLifetimeExpiredLocked(candidate, System.nanoTime())) {
                        detachForDestroyLocked(candidate);
                        if (expired == null) {
                            expired = new ArrayList<PoolEntry<T>>(2);
                        }
                        expired.add(candidate);
                    } else {
                        candidate.state = EntryState.ACQUIRING;
                        entry = candidate;
                        break;
                    }
                }
                if (entry == null && expired == null) {
                    int total = members.size() + pendingCreateCount;
                    boolean create = false;
                    boolean wait = false;
                    if (creationPolicy == MemberCreationPolicy.QUEUE_FIRST) {
                        if (total < corePoolSize || total == 0) {
                            create = true;
                        } else if (waiters.size() < waitQueueCapacity) {
                            wait = true;
                        } else if (total < maximumPoolSize) {
                            create = true;
                        } else {
                            throw new PoolRejectedException("pool is full: max=" + maximumPoolSize
                                    + ", waitQueue=" + waiters.size());
                        }
                    } else {
                        if (total < maximumPoolSize) {
                            create = true;
                        } else if (waiters.size() < waitQueueCapacity) {
                            wait = true;
                        } else {
                            throw new PoolRejectedException("pool is full: max=" + maximumPoolSize
                                    + ", waitQueue=" + waiters.size());
                        }
                    }
                    if (create) {
                        pendingCreateCount++;
                        reservedCreate = true;
                    } else if (wait) {
                        if (deadline != Long.MAX_VALUE && System.nanoTime() - deadline >= 0) {
                            immediateTimeout = true;
                        } else {
                            waiter = new Waiter<T>(lock);
                            waiters.addLast(waiter);
                        }
                    }
                }
            } finally {
                lock.unlock();
            }

            if (expired != null) {
                destroyEntries(expired);
            }
            if (entry == null && expired != null) {
                continue;
            }
            if (entry != null) {
                AcquireResult<T> result = finishAcquireEntry(entry, false);
                if (!result.retry) {
                    return result.member;
                }
                continue;
            }
            if (reservedCreate) {
                return createReservedMember();
            }
            if (immediateTimeout) {
                if (throwOnTimeout) {
                    throw new PoolAcquireTimeoutException("acquire pool member timeout");
                }
                return null;
            }
            if (waiter != null) {
                WaitOutcome<T> outcome = awaitWaiter(waiter, deadline);
                if (outcome.toDestroy != null) {
                    destroyDetachedMember(outcome.toDestroy);
                }
                if (outcome.interrupted != null) {
                    Thread.currentThread().interrupt();
                    throw new PoolException("interrupted while acquiring pool member", outcome.interrupted);
                }
                if (outcome.aborted) {
                    throw new PoolShutdownException("pool is shutdown");
                }
                if (outcome.timedOut) {
                    if (throwOnTimeout) {
                        throw new PoolAcquireTimeoutException("acquire pool member timeout");
                    }
                    return null;
                }
                if (outcome.createGrant) {
                    return createReservedMember();
                }
                if (outcome.entry != null) {
                    AcquireResult<T> result = finishAcquireEntry(outcome.entry, false);
                    if (!result.retry) {
                        return result.member;
                    }
                    continue;
                }
            }
        }
    }

    private WaitOutcome<T> awaitWaiter(Waiter<T> waiter, long deadline) {
        lock.lock();
        try {
            for (;;) {
                if (waiter.aborted || (state == State.SHUTDOWN && stopNow)) {
                    waiters.remove(waiter);
                    PoolEntry<T> toDestroy = null;
                    if (waiter.handedMember != null) {
                        PoolEntry<T> handed = waiter.handedMember;
                        waiter.handedMember = null;
                        toDestroy = redeliverEntryLocked(handed);
                    }
                    if (waiter.createGrant) {
                        waiter.createGrant = false;
                        pendingCreateCount--;
                        grantCreateToHeadWaiterLocked();
                    }
                    checkTerminationLocked();
                    return WaitOutcome.aborted(toDestroy);
                }
                if (waiter.handedMember != null) {
                    PoolEntry<T> handed = waiter.handedMember;
                    waiter.handedMember = null;
                    handed.state = EntryState.ACQUIRING;
                    return WaitOutcome.entry(handed);
                }
                if (waiter.createGrant) {
                    waiter.createGrant = false;
                    return WaitOutcome.createGrant();
                }
                long now = System.nanoTime();
                if (deadline != Long.MAX_VALUE && now - deadline >= 0) {
                    waiters.remove(waiter);
                    checkTerminationLocked();
                    return WaitOutcome.timedOut();
                }
                try {
                    if (deadline == Long.MAX_VALUE) {
                        waiter.condition.await();
                    } else {
                        long remaining = deadline - now;
                        if (remaining > 0) {
                            waiter.condition.awaitNanos(remaining);
                        }
                    }
                } catch (InterruptedException e) {
                    waiters.remove(waiter);
                    PoolEntry<T> toDestroy = null;
                    if (waiter.handedMember != null) {
                        PoolEntry<T> handed = waiter.handedMember;
                        waiter.handedMember = null;
                        toDestroy = redeliverEntryLocked(handed);
                    }
                    if (waiter.createGrant) {
                        waiter.createGrant = false;
                        pendingCreateCount--;
                        grantCreateToHeadWaiterLocked();
                    }
                    checkTerminationLocked();
                    return WaitOutcome.interrupted(e, toDestroy);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private AcquireResult<T> finishAcquireEntry(PoolEntry<T> entry, boolean newlyCreated) {
        boolean accepted;
        Throwable hookError = null;
        try {
            accepted = factory.beforeAcquire(entry.member);
        } catch (Throwable t) {
            accepted = false;
            hookError = t;
            LogUtils.warn("beforeAcquire hook failed", t);
        }
        if (!accepted) {
            removeAndDestroyEntry(entry, true);
            if (newlyCreated) {
                throw new PoolException("new pool member rejected by beforeAcquire", hookError);
            }
            return AcquireResult.retry();
        }
        boolean destroyedForShutdown = false;
        lock.lock();
        try {
            if (stopNow) {
                detachForDestroyLocked(entry);
                grantCreateToHeadWaiterLocked();
                checkTerminationLocked();
                destroyedForShutdown = true;
            } else {
                entry.state = EntryState.BORROWED;
                activeByMember.put(entry.member, entry);
            }
        } finally {
            lock.unlock();
        }
        if (destroyedForShutdown) {
            destroyDetachedMember(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        try {
            factory.afterAcquire(entry.member);
        } catch (Throwable t) {
            LogUtils.warn("afterAcquire hook failed", t);
        }
        return AcquireResult.member(entry.member);
    }

    private T createReservedMember() {
        lock.lock();
        try {
            if (state != State.RUNNING) {
                pendingCreateCount--;
                failUnservableWaitersLocked();
                checkTerminationLocked();
                throw new PoolShutdownException("pool is shutdown");
            }
        } finally {
            lock.unlock();
        }

        T member;
        try {
            member = factory.create();
        } catch (Throwable t) {
            lock.lock();
            try {
                pendingCreateCount--;
                grantCreateToHeadWaiterLocked();
                failUnservableWaitersLocked();
                checkTerminationLocked();
            } finally {
                lock.unlock();
            }
            throw new PoolException("create pool member failed", t);
        }
        if (member == null) {
            lock.lock();
            try {
                pendingCreateCount--;
                grantCreateToHeadWaiterLocked();
                failUnservableWaitersLocked();
                checkTerminationLocked();
            } finally {
                lock.unlock();
            }
            throw new PoolException("create pool member returned null");
        }

        PoolEntry<T> entry = new PoolEntry<T>(member, System.nanoTime());
        boolean added = false;
        lock.lock();
        try {
            pendingCreateCount--;
            if (state == State.RUNNING) {
                members.add(entry);
                entry.state = EntryState.ACQUIRING;
                createdCount++;
                if (members.size() > largestPoolSize) {
                    largestPoolSize = members.size();
                }
                ensureMaintenanceStartedLocked();
                added = true;
            } else {
                createdCount++;
                destroyedCount++;
                pendingDestroyCount++;
            }
            failUnservableWaitersLocked();
            checkTerminationLocked();
        } finally {
            lock.unlock();
        }
        if (!added) {
            destroyDetachedMember(entry);
            throw new PoolShutdownException("pool is shutdown");
        }
        return finishAcquireEntry(entry, true).member;
    }

    // ==================== prestart ====================

    private int prestartCoreMembers(int limit) {
        int started = 0;
        while (started < limit) {
            lock.lock();
            try {
                if (state != State.RUNNING || members.size() + pendingCreateCount >= corePoolSize) {
                    return started;
                }
                pendingCreateCount++;
            } finally {
                lock.unlock();
            }

            T member;
            try {
                member = factory.create();
            } catch (Throwable t) {
                lock.lock();
                try {
                    pendingCreateCount--;
                    grantCreateToHeadWaiterLocked();
                    failUnservableWaitersLocked();
                    checkTerminationLocked();
                } finally {
                    lock.unlock();
                }
                throw new PoolException("create pool member failed", t);
            }
            if (member == null) {
                lock.lock();
                try {
                    pendingCreateCount--;
                    grantCreateToHeadWaiterLocked();
                    failUnservableWaitersLocked();
                    checkTerminationLocked();
                } finally {
                    lock.unlock();
                }
                throw new PoolException("create pool member returned null");
            }

            PoolEntry<T> entry = new PoolEntry<T>(member, System.nanoTime());
            boolean added = false;
            lock.lock();
            try {
                pendingCreateCount--;
                if (state == State.RUNNING) {
                    addIdleMemberLocked(entry);
                    started++;
                    added = true;
                } else {
                    createdCount++;
                    destroyedCount++;
                    pendingDestroyCount++;
                }
                failUnservableWaitersLocked();
                checkTerminationLocked();
            } finally {
                lock.unlock();
            }
            if (!added) {
                destroyDetachedMember(entry);
                return started;
            }
        }
        return started;
    }

    private void addIdleMemberLocked(PoolEntry<T> entry) {
        long now = System.nanoTime();
        members.add(entry);
        createdCount++;
        if (members.size() > largestPoolSize) {
            largestPoolSize = members.size();
        }
        if (!waiters.isEmpty()) {
            Waiter<T> waiter = waiters.pollFirst();
            entry.state = EntryState.HANDED;
            waiter.handedMember = entry;
            waiter.condition.signal();
        } else {
            entry.state = EntryState.IDLE;
            entry.lastIdleNanos = now;
            idle.addLast(entry);
        }
        ensureMaintenanceStartedLocked();
    }

    // ==================== maintenance ====================

    private boolean maintenanceNeeded() {
        return (keepAliveNanos > 0 && (maximumPoolSize > corePoolSize || allowCoreMemberTimeout))
                || maxLifetimeNanos > 0;
    }

    private void ensureMaintenanceStartedLocked() {
        if (maintenanceThread == null && maintenanceNeeded()) {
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
            List<PoolEntry<T>> expired = null;
            lock.lock();
            try {
                if (state != State.RUNNING) {
                    return;
                }
                expired = collectExpiredLocked();
                if (expired.isEmpty()) {
                    expired = null;
                    try {
                        maintenanceSignal.awaitNanos(maintenanceIntervalNanos);
                    } catch (InterruptedException e) {
                        if (state != State.RUNNING) {
                            return;
                        }
                    }
                }
            } finally {
                lock.unlock();
            }
            if (expired != null) {
                destroyEntries(expired);
            }
        }
    }

    private List<PoolEntry<T>> collectExpiredLocked() {
        List<PoolEntry<T>> expired = null;
        long now = System.nanoTime();
        Iterator<PoolEntry<T>> iterator = idle.iterator();
        while (iterator.hasNext()) {
            PoolEntry<T> entry = iterator.next();
            boolean lifetimeExpired = maxLifetimeNanos > 0
                    && now - entry.createNanos >= maxLifetimeNanos;
            boolean idleExpired = keepAliveNanos > 0
                    && now - entry.lastIdleNanos >= keepAliveNanos;
            boolean evictByKeepAlive = idleExpired
                    && (allowCoreMemberTimeout || members.size() > corePoolSize);
            if (lifetimeExpired || evictByKeepAlive) {
                iterator.remove();
                detachForDestroyLocked(entry);
                if (expired == null) {
                    expired = new ArrayList<PoolEntry<T>>(2);
                }
                expired.add(entry);
            }
        }
        return expired == null ? Collections.<PoolEntry<T>>emptyList() : expired;
    }

    // ==================== helper methods ====================

    private boolean isLifetimeExpiredLocked(PoolEntry<T> entry, long now) {
        return maxLifetimeNanos > 0 && now - entry.createNanos >= maxLifetimeNanos;
    }

    private void detachForDestroyLocked(PoolEntry<T> entry) {
        if (!members.remove(entry)) {
            return;
        }
        entry.state = EntryState.EVICTED;
        destroyedCount++;
        pendingDestroyCount++;
    }

    private void removeAndDestroyEntry(PoolEntry<T> entry, boolean grantWaiter) {
        lock.lock();
        try {
            detachForDestroyLocked(entry);
            if (grantWaiter) {
                grantCreateToHeadWaiterLocked();
            }
            failUnservableWaitersLocked();
            checkTerminationLocked();
        } finally {
            lock.unlock();
        }
        destroyDetachedMember(entry);
    }

    private void grantCreateToHeadWaiterLocked() {
        if (state != State.RUNNING || waiters.isEmpty()) {
            return;
        }
        if (members.size() + pendingCreateCount >= maximumPoolSize) {
            return;
        }
        Waiter<T> waiter = waiters.pollFirst();
        if (waiter == null) {
            return;
        }
        pendingCreateCount++;
        waiter.createGrant = true;
        waiter.condition.signal();
    }

    private PoolEntry<T> redeliverEntryLocked(PoolEntry<T> entry) {
        long now = System.nanoTime();
        if (isLifetimeExpiredLocked(entry, now)) {
            detachForDestroyLocked(entry);
            grantCreateToHeadWaiterLocked();
            failUnservableWaitersLocked();
            return entry;
        }
        if (state == State.RUNNING
                || (state == State.SHUTDOWN && !stopNow)) {
            if (!waiters.isEmpty()) {
                Waiter<T> waiter = waiters.pollFirst();
                entry.state = EntryState.HANDED;
                waiter.handedMember = entry;
                waiter.condition.signal();
                return null;
            }
            if (state == State.RUNNING) {
                entry.state = EntryState.IDLE;
                entry.lastIdleNanos = now;
                idle.addLast(entry);
                return null;
            }
        }
        detachForDestroyLocked(entry);
        failUnservableWaitersLocked();
        return entry;
    }

    private List<PoolEntry<T>> drainIdleForDestroyLocked() {
        if (idle.isEmpty()) {
            return null;
        }
        List<PoolEntry<T>> list = new ArrayList<PoolEntry<T>>(idle.size());
        while (!idle.isEmpty()) {
            PoolEntry<T> entry = idle.pollFirst();
            detachForDestroyLocked(entry);
            list.add(entry);
        }
        return list;
    }

    private void destroyEntries(List<PoolEntry<T>> entries) {
        for (PoolEntry<T> entry : entries) {
            destroyDetachedMember(entry);
        }
    }

    private void destroyDetachedMember(PoolEntry<T> entry) {
        try {
            factory.destroy(entry.member);
        } catch (Throwable t) {
            LogUtils.error("destroy pool member failed", t);
        }
        lock.lock();
        try {
            if (pendingDestroyCount > 0) {
                pendingDestroyCount--;
            }
            failUnservableWaitersLocked();
            checkTerminationLocked();
        } finally {
            lock.unlock();
        }
    }

    /**
     * 优雅关闭期间，若已无可用成员且没有待创建成员，则剩余等待者不可能再被服务，
     * 立即以关闭异常结束，避免永久挂起与终止失败。
     */
    private void failUnservableWaitersLocked() {
        if (state != State.SHUTDOWN
                || pendingCreateCount > 0
                || !members.isEmpty()
                || waiters.isEmpty()) {
            return;
        }
        while (!waiters.isEmpty()) {
            Waiter<T> waiter = waiters.pollFirst();
            waiter.aborted = true;
            waiter.condition.signal();
        }
        checkTerminationLocked();
    }

    private void checkTerminationLocked() {
        if (state == State.SHUTDOWN
                && members.isEmpty()
                && waiters.isEmpty()
                && pendingCreateCount == 0
                && pendingDestroyCount == 0) {
            state = State.TERMINATED;
            termination.signalAll();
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
