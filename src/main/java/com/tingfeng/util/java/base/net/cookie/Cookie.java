package com.tingfeng.util.java.base.net.cookie;

import com.tingfeng.util.java.base.datetime.DateFormat;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;

/**
 * HTTP Cookie 不可变模型与 {@code Set-Cookie} 解析（Java 8，零第三方依赖）
 *
 * 字段遵循 RFC 6265 常用语义：domain 统一规范化为小写（主机精确 cookie 也用请求主机存储），
 * path 缺省时由请求 URI 路径推导，maxAgeSeconds/expiresEpochMillis 未指定时为 -1，
 * creationEpochMillis 用于按 Max-Age 精确判定过期。
 *
 * 解析方法 {@link #parseSetCookie(String, URI)} 对非法输入返回 null，不抛异常。
 *
 * @author huitoukest
 */
public final class Cookie {

    private static final DateTimeFormatter RFC_1123 = DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.US);
    private static final DateTimeFormatter NETSCAPE =
            DateTimeFormatter.ofPattern("EEEE, dd-MMM-yy HH:mm:ss zzz", Locale.US);
    private static final DateTimeFormatter NETSCAPE_LONG_YEAR =
            DateTimeFormatter.ofPattern("EEEE, dd-MMM-yyyy HH:mm:ss zzz", Locale.US);
    private static final DateTimeFormatter JAVA_DATE =
            DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy", Locale.US);
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern(DateFormat.FORMAT_YYYYMMDDTHHMMSSZ_THROUGH_LINE, Locale.US)
                    .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter SIMPLE_UTC =
            DateTimeFormatter.ofPattern(DateFormat.FORMAT_YYYYMMDDHHMMSS_THROUGH_LINE, Locale.US)
                    .withZone(ZoneOffset.UTC);

    private final String name;
    private final String value;
    private final String domain;
    private final String path;
    private final boolean hostOnly;
    private final boolean secure;
    private final boolean httpOnly;
    private final long maxAgeSeconds;
    private final long expiresEpochMillis;
    private final String sameSite;
    private final long creationEpochMillis;

    /**
     * 常用构造器：创建主机精确、默认路径为 "/" 的会话 cookie
     *
     * @param name   cookie 名称，非空
     * @param value  cookie 值，非 null
     * @param domain 域名（将规范化为小写）
     * @throws IllegalArgumentException name 为空或 value/domain 为 null 时抛出
     */
    public Cookie(String name, String value, String domain) {
        this(builder(name, value).domain(domain).hostOnly(true));
    }

    private Cookie(Builder builder) {
        this.name = builder.name;
        this.value = builder.value;
        this.domain = normalizeDomain(builder.domain);
        this.path = builder.path == null || builder.path.isEmpty() ? "/" : builder.path;
        this.hostOnly = builder.hostOnly;
        this.secure = builder.secure;
        this.httpOnly = builder.httpOnly;
        this.maxAgeSeconds = builder.maxAgeSeconds;
        this.expiresEpochMillis = builder.expiresEpochMillis;
        this.sameSite = builder.sameSite;
        this.creationEpochMillis = builder.creationEpochMillis;
    }

    /**
     * 解析单条 {@code Set-Cookie} 响应头
     *
     * 支持 {@code name=value; Domain=...; Path=...; Expires=...; Max-Age=...; Secure; HttpOnly; SameSite=...}；
     * name/value 去除首尾空白，value 允许包含 {@code =}；Domain 去除前导点并转小写；
     * Max-Age 优先于 Expires；Max-Age&lt;=0 视为已过期；未知属性忽略。
     *
     * @param setCookieHeader 单条 Set-Cookie 头，null/空/格式非法时返回 null
     * @param requestUri      产生该头的请求 URI，为 null 时返回 null
     * @return 解析出的 Cookie，失败返回 null（不抛异常）
     */
    public static Cookie parseSetCookie(String setCookieHeader, URI requestUri) {
        if (setCookieHeader == null || requestUri == null) {
            return null;
        }
        String header = setCookieHeader.trim();
        if (header.isEmpty()) {
            return null;
        }
        String[] parts = header.split(";", -1);
        String first = parts[0].trim();
        int eq = first.indexOf('=');
        if (eq <= 0) {
            return null;
        }
        String name = first.substring(0, eq).trim();
        String value = first.substring(eq + 1).trim();
        if (name.isEmpty() || containsInvalidNameChar(name)) {
            return null;
        }

        String host = requestUri.getHost();
        String domain = host == null ? "" : host;
        boolean hostOnly = true;
        String path = defaultPath(requestUri.getRawPath());
        long maxAgeSeconds = -1L;
        long expiresEpochMillis = -1L;
        boolean secure = false;
        boolean httpOnly = false;
        String sameSite = null;

        for (int i = 1; i < parts.length; i++) {
            String segment = parts[i].trim();
            if (segment.isEmpty()) {
                continue;
            }
            int sep = segment.indexOf('=');
            String attrName = (sep >= 0 ? segment.substring(0, sep) : segment).trim().toLowerCase(Locale.ROOT);
            String attrValue = sep >= 0 ? segment.substring(sep + 1).trim() : "";
            if ("domain".equals(attrName)) {
                String normalized = normalizeDomain(attrValue);
                if (!normalized.isEmpty()) {
                    domain = normalized;
                    hostOnly = false;
                }
            } else if ("path".equals(attrName)) {
                if (!attrValue.isEmpty() && attrValue.charAt(0) == '/') {
                    path = attrValue;
                }
            } else if ("max-age".equals(attrName)) {
                Long parsed = parseLongOrNull(attrValue);
                if (parsed != null) {
                    maxAgeSeconds = parsed;
                }
            } else if ("expires".equals(attrName)) {
                Long parsed = parseExpires(attrValue);
                if (parsed != null) {
                    expiresEpochMillis = parsed;
                }
            } else if ("secure".equals(attrName)) {
                secure = true;
            } else if ("httponly".equals(attrName)) {
                httpOnly = true;
            } else if ("samesite".equals(attrName)) {
                if (!attrValue.isEmpty()) {
                    sameSite = attrValue;
                }
            }
        }

        return new Builder(name, value)
                .domain(domain)
                .path(path)
                .hostOnly(hostOnly)
                .secure(secure)
                .httpOnly(httpOnly)
                .maxAgeSeconds(maxAgeSeconds)
                .expiresEpochMillis(expiresEpochMillis)
                .sameSite(sameSite)
                .creationEpochMillis(System.currentTimeMillis())
                .build();
    }

    /**
     * 创建 Builder
     *
     * @param name  cookie 名称
     * @param value cookie 值
     * @return 新 Builder 实例
     */
    public static Builder builder(String name, String value) {
        return new Builder(name, value);
    }

    /**
     * 创建空 Builder，名称与值需通过 {@link Builder#name(String)} / {@link Builder#value(String)} 设置
     *
     * @return 新 Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    public String getName() {
        return name;
    }

    public String getValue() {
        return value;
    }

    public String getDomain() {
        return domain;
    }

    public String getPath() {
        return path;
    }

    public boolean isHostOnly() {
        return hostOnly;
    }

    public boolean isSecure() {
        return secure;
    }

    public boolean isHttpOnly() {
        return httpOnly;
    }

    /**
     * @return 最大存活秒数，未指定为 -1；小于等于 0 表示已过期
     */
    public long getMaxAgeSeconds() {
        return maxAgeSeconds;
    }

    /**
     * @return 过期时间（epoch 毫秒），未指定或由 Max-Age 覆盖时为 -1
     */
    public long getExpiresEpochMillis() {
        return expiresEpochMillis;
    }

    /**
     * @return SameSite 属性值（原样保留首尾去空白后的值），未指定为 null
     */
    public String getSameSite() {
        return sameSite;
    }

    /**
     * @return 构造/解析时间（epoch 毫秒），用于按 Max-Age 计算过期
     */
    public long getCreationEpochMillis() {
        return creationEpochMillis;
    }

    /**
     * 判断是否已过期：Max-Age 优先于 Expires
     *
     * @param nowEpochMillis 当前时间（epoch 毫秒）
     * @return 已过期返回 true
     */
    public boolean isExpired(long nowEpochMillis) {
        if (maxAgeSeconds == 0L) {
            return true;
        }
        if (maxAgeSeconds > 0L) {
            // 防止极大 maxAgeSeconds 乘法溢出
            if (maxAgeSeconds > (Long.MAX_VALUE - creationEpochMillis) / 1000L) {
                return false;
            }
            return nowEpochMillis - creationEpochMillis >= maxAgeSeconds * 1000L;
        }
        return expiresEpochMillis >= 0L && nowEpochMillis >= expiresEpochMillis;
    }

    /**
     * 判断 cookie 是否适用于目标 URI（仅检查 scheme/secure、域与路径，不检查过期）
     *
     * @param uri 目标 URI，null 或非 http/https 返回 false
     * @return 匹配返回 true
     */
    public boolean matches(URI uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
            return false;
        }
        if (secure && !"https".equals(lowerScheme)) {
            return false;
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty() || domain.isEmpty()) {
            return false;
        }
        String hostLower = host.toLowerCase(Locale.ROOT);
        if (hostOnly) {
            if (!hostLower.equals(domain)) {
                return false;
            }
        } else if (!hostLower.equals(domain)) {
            if (isIpLiteral(hostLower) || !hostLower.endsWith("." + domain)) {
                return false;
            }
        }

        String requestPath = uri.getRawPath();
        if (requestPath == null || requestPath.isEmpty()) {
            requestPath = "/";
        }
        String cookiePath = path;
        if ("/".equals(cookiePath)) {
            return true;
        }
        if (requestPath.equals(cookiePath)) {
            return true;
        }
        return requestPath.startsWith(cookiePath)
                && (cookiePath.endsWith("/") || requestPath.charAt(cookiePath.length()) == '/');
    }

    /**
     * @return {@code Cookie} 请求头可用的 {@code name=value}
     */
    public String toHeaderValue() {
        return name + "=" + value;
    }

    /**
     * 身份由 name + domain + path + hostOnly 决定；不包含敏感值
     */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Cookie)) {
            return false;
        }
        Cookie other = (Cookie) obj;
        return hostOnly == other.hostOnly
                && Objects.equals(name, other.name)
                && Objects.equals(domain, other.domain)
                && Objects.equals(path, other.path);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, domain, path, hostOnly);
    }

    @Override
    public String toString() {
        return "Cookie{"
                + "name='" + name + '\''
                + ", domain='" + domain + '\''
                + ", path='" + path + '\''
                + ", hostOnly=" + hostOnly
                + ", secure=" + secure
                + ", httpOnly=" + httpOnly
                + ", maxAgeSeconds=" + maxAgeSeconds
                + ", expiresEpochMillis=" + expiresEpochMillis
                + ", sameSite=" + sameSite
                + ", creationEpochMillis=" + creationEpochMillis
                + '}';
    }

    /**
     * 按 RFC 6265 从请求路径推导默认 cookie path
     */
    private static String defaultPath(String rawPath) {
        if (rawPath == null || !rawPath.startsWith("/")) {
            return "/";
        }
        int lastSlash = rawPath.lastIndexOf('/');
        return lastSlash <= 0 ? "/" : rawPath.substring(0, lastSlash);
    }

    private static String normalizeDomain(String domain) {
        if (domain == null) {
            return "";
        }
        String value = domain.trim();
        while (value.startsWith(".")) {
            value = value.substring(1);
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static boolean containsInvalidNameChar(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == '=' || c == ';' || c == ',' || c == '"' || c == '\\') {
                return true;
            }
        }
        return false;
    }

    private static Long parseLongOrNull(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 尽力解析 Expires 日期，失败返回 null
     */
    private static Long parseExpires(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        String text = value.trim();
        String normalized = text.toUpperCase(Locale.ROOT).endsWith("UTC")
                ? text.substring(0, text.length() - 3) + "GMT" : text;
        DateTimeFormatter[] formatters = {RFC_1123, NETSCAPE, NETSCAPE_LONG_YEAR, JAVA_DATE, ISO_UTC, SIMPLE_UTC};
        for (DateTimeFormatter formatter : formatters) {
            try {
                ZonedDateTime zdt = ZonedDateTime.parse(normalized, formatter);
                return Long.valueOf(zdt.toInstant().toEpochMilli());
            } catch (DateTimeParseException e) {
                // 尝试下一种格式
            } catch (IllegalArgumentException e) {
                // 非法时区或字段，尝试下一种格式
            }
        }
        try {
            return Long.valueOf(Instant.parse(text).toEpochMilli());
        } catch (DateTimeParseException e) {
            return null;
        }
        catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 简单 IP 字面量判断（含 : 或仅由数字和点组成）
     */
    private static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        boolean hasDigit = false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c >= '0' && c <= '9') {
                hasDigit = true;
            } else if (c != '.') {
                return false;
            }
        }
        return hasDigit;
    }

    /**
     * {@link Cookie} 构建器
     */
    public static final class Builder {

        private String name;
        private String value;
        private String domain = "";
        private String path = "/";
        private boolean hostOnly;
        private boolean secure;
        private boolean httpOnly;
        private long maxAgeSeconds = -1L;
        private long expiresEpochMillis = -1L;
        private String sameSite;
        private long creationEpochMillis = System.currentTimeMillis();

        private Builder() {
        }

        private Builder(String name, String value) {
            this.name = name;
            this.value = value;
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder value(String value) {
            this.value = value;
            return this;
        }

        /** 设置域名，构建时规范化为小写并去除前导点 */
        public Builder domain(String domain) {
            this.domain = domain;
            return this;
        }

        public Builder path(String path) {
            this.path = path;
            return this;
        }

        /** 依据请求 URI 填充缺省的域名与默认路径（已显式设置的值不被覆盖） */
        public Builder requestUri(URI requestUri) {
            if (requestUri == null) {
                return this;
            }
            if ((domain == null || domain.isEmpty()) && requestUri.getHost() != null) {
                domain = requestUri.getHost();
                hostOnly = true;
            }
            if (path == null || path.isEmpty()) {
                path = defaultPath(requestUri.getRawPath());
            }
            return this;
        }

        public Builder hostOnly(boolean hostOnly) {
            this.hostOnly = hostOnly;
            return this;
        }

        public Builder secure(boolean secure) {
            this.secure = secure;
            return this;
        }

        public Builder httpOnly(boolean httpOnly) {
            this.httpOnly = httpOnly;
            return this;
        }

        public Builder maxAgeSeconds(long maxAgeSeconds) {
            this.maxAgeSeconds = maxAgeSeconds;
            return this;
        }

        public Builder expiresEpochMillis(long expiresEpochMillis) {
            this.expiresEpochMillis = expiresEpochMillis;
            return this;
        }

        public Builder sameSite(String sameSite) {
            this.sameSite = sameSite;
            return this;
        }

        public Builder creationEpochMillis(long creationEpochMillis) {
            this.creationEpochMillis = creationEpochMillis;
            return this;
        }

        /**
         * 构建不可变 Cookie
         *
         * @return 新 Cookie 实例
         * @throws IllegalArgumentException name 为空或含非法字符、value 为 null 时抛出
         */
        public Cookie build() {
            if (name == null || name.trim().isEmpty() || containsInvalidNameChar(name.trim())) {
                throw new IllegalArgumentException("cookie name must be a valid non-empty token");
            }
            if (value == null) {
                throw new IllegalArgumentException("cookie value must not be null");
            }
            this.name = name.trim();
            return new Cookie(this);
        }
    }
}
