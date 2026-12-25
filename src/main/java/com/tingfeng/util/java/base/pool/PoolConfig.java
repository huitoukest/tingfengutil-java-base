package com.tingfeng.util.java.base.pool;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * 不可变池配置，使用 {@link Builder} 构造。
 *
 * <p>默认规则对齐 JDK 线程池约定：</p>
 * <ul>
 *     <li>{@code corePoolSize} 与 {@code maximumPoolSize} 必须显式配置；</li>
 *     <li>默认创建策略为 {@link MemberCreationPolicy#QUEUE_FIRST}；</li>
 *     <li>等待队列容量默认无界；</li>
 *     <li>{@code keepAlive} 默认 60 秒，仅作用于超出核心成员数的空闲成员；</li>
 *     <li>默认不淘汰核心成员（{@code allowCoreMemberTimeout=false}）；</li>
 *     <li>{@code acquireTimeout} 默认 0 表示不限制，{@code maxLifetime} 默认 0 表示不限制。</li>
 * </ul>
 *
 * <p>时间配置内部按纳秒精度保存；{@code getXxxMillis()} 按毫秒换算（不足 1 毫秒会截断为 0），
 * 需要亚毫秒精度时请按纳秒理解行为或使用不小于 1 毫秒的配置。</p>
 *
 * @author huitoukest
 */
public final class PoolConfig {

    /** 默认空闲成员存活时间：60 秒 */
    public static final long DEFAULT_KEEP_ALIVE_MILLIS = 60_000L;
    /** 默认维护线程检查周期：1 秒 */
    public static final long DEFAULT_MAINTENANCE_INTERVAL_MILLIS = 1_000L;

    private final int corePoolSize;
    private final int maximumPoolSize;
    private final MemberCreationPolicy memberCreationPolicy;
    private final int waitQueueCapacity;
    private final long acquireTimeoutNanos;
    private final long keepAliveNanos;
    private final long maxLifetimeNanos;
    private final long maintenanceIntervalNanos;
    private final boolean allowCoreMemberTimeout;

    private PoolConfig(Builder builder) {
        this.corePoolSize = builder.corePoolSize;
        this.maximumPoolSize = builder.maximumPoolSize;
        this.memberCreationPolicy = builder.memberCreationPolicy;
        this.waitQueueCapacity = builder.waitQueueCapacity;
        this.acquireTimeoutNanos = builder.acquireTimeoutNanos;
        this.keepAliveNanos = builder.keepAliveNanos;
        this.maxLifetimeNanos = builder.maxLifetimeNanos;
        this.maintenanceIntervalNanos = builder.maintenanceIntervalNanos;
        this.allowCoreMemberTimeout = builder.allowCoreMemberTimeout;
        validate();
    }

    private void validate() {
        if (corePoolSize < 0) {
            throw new IllegalArgumentException("corePoolSize must be configured and >= 0");
        }
        if (maximumPoolSize <= 0) {
            throw new IllegalArgumentException("maximumPoolSize must be configured and >= 1");
        }
        if (corePoolSize > maximumPoolSize) {
            throw new IllegalArgumentException("corePoolSize must be <= maximumPoolSize: "
                    + corePoolSize + " > " + maximumPoolSize);
        }
        if (waitQueueCapacity < 0) {
            throw new IllegalArgumentException("waitQueueCapacity must be >= 0: " + waitQueueCapacity);
        }
        if (acquireTimeoutNanos < 0) {
            throw new IllegalArgumentException("acquireTimeout must be >= 0");
        }
        if (keepAliveNanos < 0) {
            throw new IllegalArgumentException("keepAlive must be >= 0");
        }
        if (maxLifetimeNanos < 0) {
            throw new IllegalArgumentException("maxLifetime must be >= 0");
        }
        if (maintenanceIntervalNanos <= 0) {
            throw new IllegalArgumentException("maintenanceInterval must be > 0");
        }
    }

    /**
     * 创建配置构建器
     *
     * @return Builder
     */
    public static Builder builder() {
        return new Builder();
    }

    public int getCorePoolSize() {
        return corePoolSize;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    public MemberCreationPolicy getMemberCreationPolicy() {
        return memberCreationPolicy;
    }

    public int getWaitQueueCapacity() {
        return waitQueueCapacity;
    }

    public long getAcquireTimeoutMillis() {
        return TimeUnit.NANOSECONDS.toMillis(acquireTimeoutNanos);
    }

    public long getKeepAliveMillis() {
        return TimeUnit.NANOSECONDS.toMillis(keepAliveNanos);
    }

    public long getMaxLifetimeMillis() {
        return TimeUnit.NANOSECONDS.toMillis(maxLifetimeNanos);
    }

    public long getMaintenanceIntervalMillis() {
        return TimeUnit.NANOSECONDS.toMillis(maintenanceIntervalNanos);
    }

    public boolean isAllowCoreMemberTimeout() {
        return allowCoreMemberTimeout;
    }

    long getAcquireTimeoutNanos() {
        return acquireTimeoutNanos;
    }

    long getKeepAliveNanos() {
        return keepAliveNanos;
    }

    long getMaxLifetimeNanos() {
        return maxLifetimeNanos;
    }

    long getMaintenanceIntervalNanos() {
        return maintenanceIntervalNanos;
    }

    /**
     * 配置构建器
     */
    public static final class Builder {

        private int corePoolSize = -1;
        private int maximumPoolSize = -1;
        private MemberCreationPolicy memberCreationPolicy = MemberCreationPolicy.QUEUE_FIRST;
        private int waitQueueCapacity = Integer.MAX_VALUE;
        private long acquireTimeoutNanos = 0L;
        private long keepAliveNanos = TimeUnit.MILLISECONDS.toNanos(DEFAULT_KEEP_ALIVE_MILLIS);
        private long maxLifetimeNanos = 0L;
        private long maintenanceIntervalNanos =
                TimeUnit.MILLISECONDS.toNanos(DEFAULT_MAINTENANCE_INTERVAL_MILLIS);
        private boolean allowCoreMemberTimeout = false;

        private Builder() {
        }

        public Builder corePoolSize(int corePoolSize) {
            if (corePoolSize < 0) {
                throw new IllegalArgumentException("corePoolSize must be >= 0: " + corePoolSize);
            }
            this.corePoolSize = corePoolSize;
            return this;
        }

        public Builder maximumPoolSize(int maximumPoolSize) {
            if (maximumPoolSize <= 0) {
                throw new IllegalArgumentException("maximumPoolSize must be >= 1: " + maximumPoolSize);
            }
            this.maximumPoolSize = maximumPoolSize;
            return this;
        }

        public Builder memberCreationPolicy(MemberCreationPolicy memberCreationPolicy) {
            this.memberCreationPolicy =
                    Objects.requireNonNull(memberCreationPolicy, "memberCreationPolicy");
            return this;
        }

        public Builder waitQueueCapacity(int waitQueueCapacity) {
            if (waitQueueCapacity < 0) {
                throw new IllegalArgumentException("waitQueueCapacity must be >= 0: " + waitQueueCapacity);
            }
            this.waitQueueCapacity = waitQueueCapacity;
            return this;
        }

        public Builder acquireTimeout(long timeout, TimeUnit unit) {
            this.acquireTimeoutNanos = toNanos("acquireTimeout", timeout, unit);
            return this;
        }

        public Builder keepAlive(long keepAlive, TimeUnit unit) {
            this.keepAliveNanos = toNanos("keepAlive", keepAlive, unit);
            return this;
        }

        public Builder maxLifetime(long maxLifetime, TimeUnit unit) {
            this.maxLifetimeNanos = toNanos("maxLifetime", maxLifetime, unit);
            return this;
        }

        public Builder maintenanceInterval(long interval, TimeUnit unit) {
            if (interval <= 0) {
                throw new IllegalArgumentException("maintenanceInterval must be > 0: " + interval);
            }
            long nanos = toNanos("maintenanceInterval", interval, unit);
            if (nanos <= 0) {
                throw new IllegalArgumentException("maintenanceInterval is too small");
            }
            this.maintenanceIntervalNanos = nanos;
            return this;
        }

        public Builder allowCoreMemberTimeout(boolean allowCoreMemberTimeout) {
            this.allowCoreMemberTimeout = allowCoreMemberTimeout;
            return this;
        }

        public PoolConfig build() {
            return new PoolConfig(this);
        }

        private static long toNanos(String name, long value, TimeUnit unit) {
            Objects.requireNonNull(unit, "unit for " + name);
            if (value < 0) {
                throw new IllegalArgumentException(name + " must be >= 0: " + value);
            }
            if (value == 0) {
                return 0L;
            }
            long nanos = unit.toNanos(value);
            return nanos <= 0 ? Long.MAX_VALUE : nanos;
        }
    }
}
