package com.tingfeng.util.java.base.net;

import java.time.DateTimeException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * HTTP 请求重试策略，不可变对象，通过 Builder 构造。
 *
 * 支持按请求方法、响应状态码与 IO 异常判定是否重试，
 * 退避延迟采用指数退避 + 抖动，并可选择遵循服务端的 Retry-After 响应头。
 *
 * @author huitoukest
 */
public final class RetryPolicy {

    /** 默认最大尝试次数（含首次请求，即不重试） */
    public static final int DEFAULT_MAX_ATTEMPTS = 1;
    /** 默认可重试方法：GET、HEAD、PUT、DELETE、OPTIONS */
    public static final Set<HttpMethod> DEFAULT_RETRYABLE_METHODS = Collections.unmodifiableSet(
            EnumSet.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.PUT, HttpMethod.DELETE, HttpMethod.OPTIONS));
    /** 默认可重试状态码 */
    public static final Set<Integer> DEFAULT_RETRY_STATUS_CODES = Collections.unmodifiableSet(
            new LinkedHashSet<Integer>(Arrays.asList(408, 429, 500, 502, 503, 504)));
    /** 默认是否在 IO 异常时重试 */
    public static final boolean DEFAULT_RETRY_ON_IO_EXCEPTION = true;
    /** 默认初始退避延迟（毫秒） */
    public static final long DEFAULT_INITIAL_DELAY_MILLIS = 100L;
    /** 默认最大退避延迟（毫秒） */
    public static final long DEFAULT_MAX_DELAY_MILLIS = 2000L;
    /** 默认退避倍数 */
    public static final double DEFAULT_MULTIPLIER = 2.0;
    /** 默认抖动幅度（0..1） */
    public static final double DEFAULT_JITTER = 0.1;
    /** 默认是否遵循 Retry-After 响应头 */
    public static final boolean DEFAULT_RESPECT_RETRY_AFTER = true;
    /** 默认总耗时上限（毫秒，0 表示不限） */
    public static final long DEFAULT_MAX_ELAPSED_MILLIS = 0L;

    private static final int MILLIS_PER_SECOND = 1000;

    private final int maxAttempts;
    private final Set<HttpMethod> retryableMethods;
    private final Set<Integer> retryStatusCodes;
    private final boolean retryOnIOException;
    private final long initialDelayMillis;
    private final long maxDelayMillis;
    private final double multiplier;
    private final double jitter;
    private final boolean respectRetryAfter;
    private final long maxElapsedMillis;
    private final RetryListener listener;

    private RetryPolicy(Builder builder) {
        this.maxAttempts = builder.maxAttempts;
        this.retryableMethods = Collections.unmodifiableSet(EnumSet.copyOf(builder.retryableMethods));
        this.retryStatusCodes = Collections.unmodifiableSet(new LinkedHashSet<Integer>(builder.retryStatusCodes));
        this.retryOnIOException = builder.retryOnIOException;
        this.initialDelayMillis = builder.initialDelayMillis;
        this.maxDelayMillis = builder.maxDelayMillis;
        this.multiplier = builder.multiplier;
        this.jitter = builder.jitter;
        this.respectRetryAfter = builder.respectRetryAfter;
        this.maxElapsedMillis = builder.maxElapsedMillis;
        this.listener = builder.listener;
        validate();
    }

    private void validate() {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts 必须 >= 1: " + maxAttempts);
        }
        if (initialDelayMillis < 0) {
            throw new IllegalArgumentException("initialDelayMillis 不能为负数: " + initialDelayMillis);
        }
        if (maxDelayMillis < initialDelayMillis) {
            throw new IllegalArgumentException("maxDelayMillis 不能小于 initialDelayMillis: "
                    + maxDelayMillis + " < " + initialDelayMillis);
        }
        if (Double.isNaN(multiplier) || Double.isInfinite(multiplier) || multiplier < 1.0) {
            throw new IllegalArgumentException("multiplier 必须 >= 1.0 且有限: " + multiplier);
        }
        if (Double.isNaN(jitter) || jitter < 0.0 || jitter > 1.0) {
            throw new IllegalArgumentException("jitter 必须在 [0, 1] 范围内: " + jitter);
        }
        if (maxElapsedMillis < 0) {
            throw new IllegalArgumentException("maxElapsedMillis 不能为负数: " + maxElapsedMillis);
        }
    }

    /**
     * 返回全部使用默认值的重试策略（最大尝试次数 1，即不重试）。
     *
     * @return 默认重试策略
     */
    public static RetryPolicy defaults() {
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
     * 基于当前策略创建 Builder。
     *
     * @return 预填当前值的 Builder
     */
    public Builder toBuilder() {
        return builder()
                .maxAttempts(maxAttempts)
                .retryableMethods(retryableMethods.toArray(new HttpMethod[0]))
                .retryStatusCodes(toIntArray(retryStatusCodes))
                .retryOnIOException(retryOnIOException)
                .initialDelayMillis(initialDelayMillis)
                .maxDelayMillis(maxDelayMillis)
                .multiplier(multiplier)
                .jitter(jitter)
                .respectRetryAfter(respectRetryAfter)
                .maxElapsedMillis(maxElapsedMillis)
                .listener(listener);
    }

    private static int[] toIntArray(Set<Integer> values) {
        int[] result = new int[values.size()];
        int i = 0;
        for (Integer value : values) {
            result[i++] = value;
        }
        return result;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public Set<HttpMethod> getRetryableMethods() {
        return retryableMethods;
    }

    public Set<Integer> getRetryStatusCodes() {
        return retryStatusCodes;
    }

    public boolean isRetryOnIOException() {
        return retryOnIOException;
    }

    public long getInitialDelayMillis() {
        return initialDelayMillis;
    }

    public long getMaxDelayMillis() {
        return maxDelayMillis;
    }

    public double getMultiplier() {
        return multiplier;
    }

    public double getJitter() {
        return jitter;
    }

    public boolean isRespectRetryAfter() {
        return respectRetryAfter;
    }

    public long getMaxElapsedMillis() {
        return maxElapsedMillis;
    }

    public RetryListener getListener() {
        return listener;
    }

    /**
     * 判断请求方法是否允许重试。
     *
     * @param method 请求方法，null 返回 false
     * @return 是否允许重试
     */
    public boolean isRetryableMethod(HttpMethod method) {
        return method != null && retryableMethods.contains(method);
    }

    /**
     * 判断响应状态码是否允许重试。
     *
     * @param status 响应状态码
     * @return 是否允许重试
     */
    public boolean isRetryableStatus(int status) {
        return retryStatusCodes.contains(status);
    }

    /**
     * 判断是否还能继续重试。
     *
     * @param failedAttempt 刚失败的尝试序号，从 1 开始
     * @return 未达到最大尝试次数时返回 true
     */
    public boolean canRetry(int failedAttempt) {
        return failedAttempt < maxAttempts;
    }

    /**
     * 计算下一次重试前的等待毫秒数。
     *
     * 若 {@code respectRetryAfter} 为 true 且 {@code retryAfterHeader} 为合法的
     * 纯数字秒数或 RFC1123 日期，优先使用 Retry-After 值并限制到 {@code maxDelayMillis}；
     * 否则使用指数退避并应用抖动，结果限制在 [0, maxDelayMillis]。
     *
     * @param failedAttempt     刚失败的尝试序号，从 1 开始
     * @param statusCode        响应状态码，0 表示无响应/异常（预留给扩展策略）
     * @param retryAfterHeader  Retry-After 响应头原值，可为 null
     * @return 等待毫秒数，0 表示不等待
     */
    public long delayMillis(int failedAttempt, int statusCode, String retryAfterHeader) {
        if (maxDelayMillis == 0L) {
            return 0L;
        }
        if (respectRetryAfter) {
            long retryAfter = parseRetryAfter(retryAfterHeader);
            if (retryAfter >= 0L) {
                return Math.min(retryAfter, maxDelayMillis);
            }
        }
        int exponent = failedAttempt - 1;
        if (exponent < 0) {
            exponent = 0;
        }
        double raw = initialDelayMillis * Math.pow(multiplier, exponent);
        double base = Math.min((double) maxDelayMillis, raw);
        double factor = jitter == 0.0
                ? 1.0
                : 1.0 + jitter * (2.0 * ThreadLocalRandom.current().nextDouble() - 1.0);
        long delayed = Math.round(base * factor);
        if (delayed <= 0L) {
            return 0L;
        }
        return Math.min(delayed, maxDelayMillis);
    }

    /**
     * 按指数退避计算等待毫秒数，等效于 {@code delayMillis(failedAttempt, 0, null)}。
     *
     * @param failedAttempt 刚失败的尝试序号，从 1 开始
     * @return 等待毫秒数
     */
    public long delayMillis(int failedAttempt) {
        return delayMillis(failedAttempt, 0, null);
    }

    /**
     * 解析 Retry-After 响应头（纯数字秒或 RFC1123 HTTP 日期）。
     *
     * @param header 响应头原值
     * @return 等待毫秒数；无效时返回 -1
     */
    private long parseRetryAfter(String header) {
        if (header == null) {
            return -1L;
        }
        String text = header.trim();
        if (text.isEmpty()) {
            return -1L;
        }
        boolean digits = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                digits = false;
                break;
            }
        }
        if (digits) {
            long seconds;
            try {
                seconds = Long.parseLong(text);
            } catch (NumberFormatException e) {
                return maxDelayMillis;
            }
            long maxSeconds = maxDelayMillis / MILLIS_PER_SECOND
                    + (maxDelayMillis % MILLIS_PER_SECOND == 0L ? 0L : 1L);
            if (seconds >= maxSeconds) {
                return maxDelayMillis;
            }
            return seconds * MILLIS_PER_SECOND;
        }
        try {
            ZonedDateTime date = ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME);
            long target = date.toInstant().toEpochMilli();
            long now = System.currentTimeMillis();
            if (target <= now) {
                return 0L;
            }
            return target - now;
        } catch (DateTimeException | ArithmeticException e) {
            return -1L;
        }
    }

    @Override
    public String toString() {
        return "RetryPolicy{"
                + "maxAttempts=" + maxAttempts
                + ", retryableMethods=" + retryableMethods
                + ", retryStatusCodes=" + retryStatusCodes
                + ", retryOnIOException=" + retryOnIOException
                + ", initialDelayMillis=" + initialDelayMillis
                + ", maxDelayMillis=" + maxDelayMillis
                + ", multiplier=" + multiplier
                + ", jitter=" + jitter
                + ", respectRetryAfter=" + respectRetryAfter
                + ", maxElapsedMillis=" + maxElapsedMillis
                + ", listener=" + (listener == null ? "null" : listener.getClass().getName())
                + '}';
    }

    /**
     * 重试策略构建器。
     */
    public static final class Builder {

        private int maxAttempts = DEFAULT_MAX_ATTEMPTS;
        private EnumSet<HttpMethod> retryableMethods = EnumSet.copyOf(DEFAULT_RETRYABLE_METHODS);
        private Set<Integer> retryStatusCodes = new LinkedHashSet<Integer>(DEFAULT_RETRY_STATUS_CODES);
        private boolean retryOnIOException = DEFAULT_RETRY_ON_IO_EXCEPTION;
        private long initialDelayMillis = DEFAULT_INITIAL_DELAY_MILLIS;
        private long maxDelayMillis = DEFAULT_MAX_DELAY_MILLIS;
        private double multiplier = DEFAULT_MULTIPLIER;
        private double jitter = DEFAULT_JITTER;
        private boolean respectRetryAfter = DEFAULT_RESPECT_RETRY_AFTER;
        private long maxElapsedMillis = DEFAULT_MAX_ELAPSED_MILLIS;
        private RetryListener listener;

        private Builder() {
        }

        /**
         * 设置最大尝试次数（含首次请求），1 表示不重试。
         *
         * @param maxAttempts 最大尝试次数，必须 >= 1
         * @return 当前 Builder
         */
        public Builder maxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
            return this;
        }

        /**
         * 设置允许重试的请求方法（替换当前集合）。
         *
         * @param methods 请求方法列表，不能为 null 或包含 null
         * @return 当前 Builder
         */
        public Builder retryableMethods(HttpMethod... methods) {
            if (methods == null) {
                throw new IllegalArgumentException("retryableMethods must not be null");
            }
            EnumSet<HttpMethod> set = EnumSet.noneOf(HttpMethod.class);
            for (HttpMethod method : methods) {
                if (method == null) {
                    throw new IllegalArgumentException("retryableMethods must not contain null");
                }
                set.add(method);
            }
            this.retryableMethods = set;
            return this;
        }

        /**
         * 添加或移除 POST 到可重试方法集合。
         *
         * @param retryPost true 添加 POST，false 移除 POST
         * @return 当前 Builder
         */
        public Builder retryPost(boolean retryPost) {
            if (retryPost) {
                retryableMethods.add(HttpMethod.POST);
            } else {
                retryableMethods.remove(HttpMethod.POST);
            }
            return this;
        }

        /**
         * 设置允许重试的响应状态码（替换当前集合）。
         *
         * @param statusCodes 状态码列表，不能为 null
         * @return 当前 Builder
         */
        public Builder retryStatusCodes(int... statusCodes) {
            if (statusCodes == null) {
                throw new IllegalArgumentException("retryStatusCodes must not be null");
            }
            Set<Integer> set = new LinkedHashSet<Integer>();
            for (int status : statusCodes) {
                set.add(status);
            }
            this.retryStatusCodes = set;
            return this;
        }

        public Builder retryOnIOException(boolean retryOnIOException) {
            this.retryOnIOException = retryOnIOException;
            return this;
        }

        public Builder initialDelayMillis(long initialDelayMillis) {
            this.initialDelayMillis = initialDelayMillis;
            return this;
        }

        public Builder maxDelayMillis(long maxDelayMillis) {
            this.maxDelayMillis = maxDelayMillis;
            return this;
        }

        public Builder multiplier(double multiplier) {
            this.multiplier = multiplier;
            return this;
        }

        public Builder jitter(double jitter) {
            this.jitter = jitter;
            return this;
        }

        public Builder respectRetryAfter(boolean respectRetryAfter) {
            this.respectRetryAfter = respectRetryAfter;
            return this;
        }

        public Builder maxElapsedMillis(long maxElapsedMillis) {
            this.maxElapsedMillis = maxElapsedMillis;
            return this;
        }

        public Builder listener(RetryListener listener) {
            this.listener = listener;
            return this;
        }

        public RetryPolicy build() {
            return new RetryPolicy(this);
        }
    }
}
