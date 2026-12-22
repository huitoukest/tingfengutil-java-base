package com.tingfeng.util.java.base.net;

/**
 * HTTP 重定向策略，不可变对象，通过 Builder 构造。
 *
 * @author huitoukest
 */
public final class HttpRedirectPolicy {

    /** 默认是否跟随重定向 */
    public static final boolean DEFAULT_FOLLOW_REDIRECTS = true;
    /** 默认最大重定向次数 */
    public static final int DEFAULT_MAX_REDIRECTS = 10;
    /** 默认是否允许 HTTPS 跳转到 HTTP */
    public static final boolean DEFAULT_ALLOW_HTTPS_TO_HTTP = false;
    /** 默认是否在跨域重定向时剥离敏感请求头 */
    public static final boolean DEFAULT_STRIP_SENSITIVE_HEADERS_ON_CROSS_ORIGIN = true;

    private final boolean followRedirects;
    private final int maxRedirects;
    private final boolean allowHttpsToHttp;
    private final boolean stripSensitiveHeadersOnCrossOrigin;

    private HttpRedirectPolicy(Builder builder) {
        this.followRedirects = builder.followRedirects;
        this.maxRedirects = builder.maxRedirects;
        this.allowHttpsToHttp = builder.allowHttpsToHttp;
        this.stripSensitiveHeadersOnCrossOrigin = builder.stripSensitiveHeadersOnCrossOrigin;
        validate();
    }

    private void validate() {
        if (maxRedirects < 0) {
            throw new IllegalArgumentException("maxRedirects 不能为负数: " + maxRedirects);
        }
    }

    /**
     * 返回默认重定向策略。
     *
     * @return 默认重定向策略
     */
    public static HttpRedirectPolicy defaults() {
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
        return builder()
                .followRedirects(followRedirects)
                .maxRedirects(maxRedirects)
                .allowHttpsToHttp(allowHttpsToHttp)
                .stripSensitiveHeadersOnCrossOrigin(stripSensitiveHeadersOnCrossOrigin);
    }

    public boolean isFollowRedirects() {
        return followRedirects;
    }

    public int getMaxRedirects() {
        return maxRedirects;
    }

    public boolean isAllowHttpsToHttp() {
        return allowHttpsToHttp;
    }

    public boolean isStripSensitiveHeadersOnCrossOrigin() {
        return stripSensitiveHeadersOnCrossOrigin;
    }

    /**
     * HTTP 重定向策略构建器。
     */
    public static final class Builder {

        private boolean followRedirects = DEFAULT_FOLLOW_REDIRECTS;
        private int maxRedirects = DEFAULT_MAX_REDIRECTS;
        private boolean allowHttpsToHttp = DEFAULT_ALLOW_HTTPS_TO_HTTP;
        private boolean stripSensitiveHeadersOnCrossOrigin = DEFAULT_STRIP_SENSITIVE_HEADERS_ON_CROSS_ORIGIN;

        private Builder() {
        }

        public Builder followRedirects(boolean followRedirects) {
            this.followRedirects = followRedirects;
            return this;
        }

        public Builder maxRedirects(int maxRedirects) {
            this.maxRedirects = maxRedirects;
            return this;
        }

        public Builder allowHttpsToHttp(boolean allowHttpsToHttp) {
            this.allowHttpsToHttp = allowHttpsToHttp;
            return this;
        }

        public Builder stripSensitiveHeadersOnCrossOrigin(boolean stripSensitiveHeadersOnCrossOrigin) {
            this.stripSensitiveHeadersOnCrossOrigin = stripSensitiveHeadersOnCrossOrigin;
            return this;
        }

        public HttpRedirectPolicy build() {
            return new HttpRedirectPolicy(this);
        }
    }
}
