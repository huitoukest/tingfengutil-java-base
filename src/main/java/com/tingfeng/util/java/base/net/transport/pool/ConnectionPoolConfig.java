package com.tingfeng.util.java.base.net.transport.pool;

/**
 * Socket HTTP/1.1 连接池不可变配置，通过 Builder 构造。
 *
 * 时间单位均为毫秒；0 表示不限制（idleTimeoutMillis 不淘汰空闲连接，
 * acquireTimeoutMillis 无限等待）。
 *
 * @author huitoukest
 */
public final class ConnectionPoolConfig {

    /** 默认最大打开连接总数：64 */
    public static final int DEFAULT_MAX_TOTAL = 64;
    /** 默认单路由最大打开连接数：8 */
    public static final int DEFAULT_MAX_PER_ROUTE = 8;
    /** 默认空闲连接存活时间：60 秒 */
    public static final long DEFAULT_IDLE_TIMEOUT_MILLIS = 60000L;
    /** 默认获取连接等待超时：5 秒 */
    public static final long DEFAULT_ACQUIRE_TIMEOUT_MILLIS = 5000L;

    private final int maxTotal;
    private final int maxPerRoute;
    private final long idleTimeoutMillis;
    private final long acquireTimeoutMillis;

    private ConnectionPoolConfig(Builder builder) {
        this.maxTotal = builder.maxTotal;
        this.maxPerRoute = builder.maxPerRoute;
        this.idleTimeoutMillis = builder.idleTimeoutMillis;
        this.acquireTimeoutMillis = builder.acquireTimeoutMillis;
        validate();
    }

    private void validate() {
        if (maxTotal < 1) {
            throw new IllegalArgumentException("maxTotal must be >= 1: " + maxTotal);
        }
        if (maxPerRoute < 1) {
            throw new IllegalArgumentException("maxPerRoute must be >= 1: " + maxPerRoute);
        }
        if (idleTimeoutMillis < 0) {
            throw new IllegalArgumentException("idleTimeoutMillis must be >= 0: " + idleTimeoutMillis);
        }
        if (acquireTimeoutMillis < 0) {
            throw new IllegalArgumentException("acquireTimeoutMillis must be >= 0: " + acquireTimeoutMillis);
        }
    }

    /**
     * 返回全部使用默认值的连接池配置。
     *
     * @return 默认连接池配置
     */
    public static ConnectionPoolConfig defaults() {
        return builder().build();
    }

    /**
     * 创建 Builder。
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 基于当前配置创建 Builder。
     *
     * @return 预填当前值的 Builder
     */
    public Builder toBuilder() {
        return new Builder()
                .maxTotal(maxTotal)
                .maxPerRoute(maxPerRoute)
                .idleTimeoutMillis(idleTimeoutMillis)
                .acquireTimeoutMillis(acquireTimeoutMillis);
    }

    public int getMaxTotal() {
        return maxTotal;
    }

    public int getMaxPerRoute() {
        return maxPerRoute;
    }

    public long getIdleTimeoutMillis() {
        return idleTimeoutMillis;
    }

    public long getAcquireTimeoutMillis() {
        return acquireTimeoutMillis;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ConnectionPoolConfig)) {
            return false;
        }
        ConnectionPoolConfig other = (ConnectionPoolConfig) o;
        return maxTotal == other.maxTotal
                && maxPerRoute == other.maxPerRoute
                && idleTimeoutMillis == other.idleTimeoutMillis
                && acquireTimeoutMillis == other.acquireTimeoutMillis;
    }

    @Override
    public int hashCode() {
        int result = maxTotal;
        result = 31 * result + maxPerRoute;
        result = 31 * result + (int) (idleTimeoutMillis ^ (idleTimeoutMillis >>> 32));
        result = 31 * result + (int) (acquireTimeoutMillis ^ (acquireTimeoutMillis >>> 32));
        return result;
    }

    @Override
    public String toString() {
        return "ConnectionPoolConfig{maxTotal=" + maxTotal
                + ", maxPerRoute=" + maxPerRoute
                + ", idleTimeoutMillis=" + idleTimeoutMillis
                + ", acquireTimeoutMillis=" + acquireTimeoutMillis + '}';
    }

    /**
     * 连接池配置构建器。
     */
    public static final class Builder {

        private int maxTotal = DEFAULT_MAX_TOTAL;
        private int maxPerRoute = DEFAULT_MAX_PER_ROUTE;
        private long idleTimeoutMillis = DEFAULT_IDLE_TIMEOUT_MILLIS;
        private long acquireTimeoutMillis = DEFAULT_ACQUIRE_TIMEOUT_MILLIS;

        private Builder() {
        }

        public Builder maxTotal(int maxTotal) {
            if (maxTotal < 1) {
                throw new IllegalArgumentException("maxTotal must be >= 1: " + maxTotal);
            }
            this.maxTotal = maxTotal;
            return this;
        }

        public Builder maxPerRoute(int maxPerRoute) {
            if (maxPerRoute < 1) {
                throw new IllegalArgumentException("maxPerRoute must be >= 1: " + maxPerRoute);
            }
            this.maxPerRoute = maxPerRoute;
            return this;
        }

        public Builder idleTimeoutMillis(long idleTimeoutMillis) {
            if (idleTimeoutMillis < 0) {
                throw new IllegalArgumentException("idleTimeoutMillis must be >= 0: " + idleTimeoutMillis);
            }
            this.idleTimeoutMillis = idleTimeoutMillis;
            return this;
        }

        public Builder acquireTimeoutMillis(long acquireTimeoutMillis) {
            if (acquireTimeoutMillis < 0) {
                throw new IllegalArgumentException("acquireTimeoutMillis must be >= 0: " + acquireTimeoutMillis);
            }
            this.acquireTimeoutMillis = acquireTimeoutMillis;
            return this;
        }

        public ConnectionPoolConfig build() {
            return new ConnectionPoolConfig(this);
        }
    }
}
