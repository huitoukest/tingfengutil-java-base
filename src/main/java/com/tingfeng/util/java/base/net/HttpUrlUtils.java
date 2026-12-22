package com.tingfeng.util.java.base.net;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * URL 字符串处理工具（纯函数，Java 8，零第三方依赖）
 *
 * 提供 URL 编码/解码、查询参数追加（含 #fragment 定位及分隔符去重）、
 * 查询参数解析（O(n) 单次扫描 + StringBuilder）与 URL 前缀拼接。
 * 字符集参数为 null 时统一使用 UTF-8；非法/不支持的字符集抛 {@link IllegalArgumentException}。
 *
 * @author huitoukest
 */
public final class HttpUrlUtils {

    private HttpUrlUtils() {
        // 私有构造器，禁止实例化
    }

    /**
     * URL 编码（按 application/x-www-form-urlencoded 规则，空格编码为 +）
     *
     * @param value   待编码字符串，null 返回 null
     * @param charset 字符集，null 时使用 UTF-8
     * @return 编码后的字符串，value 为 null 时返回 null
     * @throws IllegalArgumentException 字符集非法或不被支持时抛出
     */
    public static String encode(String value, Charset charset) {
        String charsetName = resolveCharsetName(charset);
        return value == null ? null : encodeWithName(value, charsetName);
    }

    /**
     * URL 解码（按 application/x-www-form-urlencoded 规则，+ 解码为空格）
     *
     * @param value   待解码字符串，null 返回 null
     * @param charset 字符集，null 时使用 UTF-8
     * @return 解码后的字符串，value 为 null 时返回 null
     * @throws IllegalArgumentException 字符集非法/不被支持，或转义序列非法时抛出
     */
    public static String decode(String value, Charset charset) {
        String charsetName = resolveCharsetName(charset);
        if (value == null) {
            return null;
        }
        try {
            return URLDecoder.decode(value, charsetName);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalArgumentException("unsupported charset: " + charsetName, e);
        }
    }

    /**
     * 向 URL 追加查询参数（UTF-8 编码，对参数名与值进行 URL 编码）
     *
     * @param url    URL，可为 null（此时仅返回参数字符串，不带 ? 前缀）
     * @param params 参数表，null 或空时原样返回 url；值为 null 时转为空串
     * @return 追加参数后的 URL
     * @throws IllegalArgumentException 字符集非法或不被支持时抛出
     */
    public static String appendQuery(String url, Map<String, ?> params) {
        return appendQuery(url, params, StandardCharsets.UTF_8);
    }

    /**
     * 向 URL 追加查询参数（对参数名与值进行 URL 编码）
     *
     * 参数插入到 #fragment 之前，fragment 原样保留在末尾；
     * URL 已含 ? 时以 &amp; 追加，URL 以 ? 或 &amp; 结尾时不重复添加分隔符；
     * ? 位于第 0 位等边界按已带参数处理。
     *
     * @param url     URL，可为 null（此时仅返回参数字符串，不带 ? 前缀）
     * @param params  参数表，null 或空时原样返回 url；值为 null 时转为空串
     * @param charset 字符集，null 时使用 UTF-8
     * @return 追加参数后的 URL
     * @throws IllegalArgumentException 字符集非法或不被支持时抛出
     */
    public static String appendQuery(String url, Map<String, ?> params, Charset charset) {
        String charsetName = resolveCharsetName(charset);
        if (params == null || params.isEmpty()) {
            return url;
        }
        StringBuilder query = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, ?> entry : params.entrySet()) {
            if (!first) {
                query.append('&');
            }
            first = false;
            String key = entry.getKey();
            Object value = entry.getValue();
            query.append(encodeWithName(key == null ? "" : key, charsetName));
            query.append('=');
            if (value != null) {
                query.append(encodeWithName(String.valueOf(value), charsetName));
            }
        }
        return appendQueryRaw(url, query.toString());
    }

    /**
     * 向 URL 原样追加已编码的查询字符串（不做 URL 编码）
     *
     * 与 {@link #appendQuery(String, Map)} 遵循相同的 ?、&amp;、#fragment 及空值规则。
     *
     * @param url      URL，可为 null（此时直接返回 rawQuery）
     * @param rawQuery 已编码的查询串，null 或空串时原样返回 url
     * @return 追加后的 URL
     */
    public static String appendQueryRaw(String url, String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return url;
        }
        String base = url == null ? "" : url;
        int hashIndex = base.indexOf('#');
        String beforeFragment = hashIndex >= 0 ? base.substring(0, hashIndex) : base;
        String fragment = hashIndex >= 0 ? base.substring(hashIndex) : "";
        String separator = "";
        if (!beforeFragment.isEmpty()) {
            if (beforeFragment.indexOf('?') < 0) {
                if (!rawQuery.startsWith("?")) {
                    separator = "?";
                }
            } else {
                char last = beforeFragment.charAt(beforeFragment.length() - 1);
                if (last != '?' && last != '&' && !rawQuery.startsWith("&")) {
                    separator = "&";
                }
            }
        }
        return beforeFragment + separator + rawQuery + fragment;
    }

    /**
     * 解析查询字符串（不解码，保持百分号与 + 原样）
     *
     * 单次扫描 + StringBuilder，时间复杂度 O(n)。返回 {@link LinkedHashMap} 保持出现顺序；
     * 忽略空 name 或不含 = 的段，值中可含 =（保留首个 = 之后的全部内容），
     * 连续 &amp; 跳过，重复 key 后者覆盖。
     *
     * @param query 查询字符串（如 a=1&amp;b=2），null/空返回空 Map
     * @return 解析后的参数表
     */
    public static Map<String, String> parseQuery(String query) {
        return parseQuery(query, false, null);
    }

    /**
     * 解析查询字符串，可选对 name/value 做 URL 解码
     *
     * @param query  查询字符串（如 a=1&amp;b=2），null/空返回空 Map
     * @param decode true 时对 name/value 做 URL 解码（+ 解码为空格）
     * @param charset 解码字符集，null 时使用 UTF-8；仅 decode=true 时校验
     * @return 解析后的参数表（保持出现顺序）
     * @throws IllegalArgumentException decode=true 且字符集非法/不支持，或转义序列非法时抛出
     */
    public static Map<String, String> parseQuery(String query, boolean decode, Charset charset) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        if (query == null || query.isEmpty()) {
            return result;
        }
        String charsetName = decode ? resolveCharsetName(charset) : null;
        StringBuilder token = new StringBuilder();
        String name = null;
        boolean inValue = false;
        int length = query.length();
        for (int i = 0; i <= length; i++) {
            char c = i < length ? query.charAt(i) : '&';
            if (c == '&') {
                if (name != null) {
                    String rawValue = token.toString();
                    String value = decode ? decodeWithName(rawValue, charsetName) : rawValue;
                    result.put(decode ? decodeWithName(name, charsetName) : name, value);
                }
                name = null;
                token.setLength(0);
                inValue = false;
            } else if (c == '=' && !inValue) {
                if (token.length() > 0) {
                    name = token.toString();
                }
                token.setLength(0);
                inValue = true;
            } else {
                token.append(c);
            }
        }
        return result;
    }

    /**
     * URL 前缀拼接
     *
     * relative 为 null 或 trim 后为空串时返回 ""；prefix 为 null/空串时返回 trim 后的 relative；
     * relative 以 http:// 或 https:// 开头（忽略大小写）时直接返回 trim 后的 relative；
     * 否则拼接 prefix + trimmed relative，两侧相邻斜杠只保留一个。
     *
     * @param prefix   URL 前缀
     * @param relative 相对地址
     * @return 拼接后的 URL
     */
    public static String concat(String prefix, String relative) {
        if (relative == null) {
            return "";
        }
        String rel = relative.trim();
        if (rel.isEmpty()) {
            return "";
        }
        if (prefix == null || prefix.isEmpty()) {
            return rel;
        }
        String lower = rel.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return rel;
        }
        if (prefix.charAt(prefix.length() - 1) == '/' && rel.charAt(0) == '/') {
            return prefix.substring(0, prefix.length() - 1) + rel;
        }
        return prefix + rel;
    }

    /**
     * 校验并获取字符集名称（null 默认 UTF-8；非法或不支持时快速失败）
     */
    private static String resolveCharsetName(Charset charset) {
        Charset effective = charset == null ? StandardCharsets.UTF_8 : charset;
        String name = effective.name();
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("charset name must not be empty");
        }
        // Charset.forName 对非法名称/不支持字符集抛 IllegalArgumentException 的子类
        Charset.forName(name);
        return name;
    }

    /**
     * 使用已校验的字符集名称编码（Java 8 无 URLEncoder.encode(String, Charset) 重载）
     */
    private static String encodeWithName(String value, String charsetName) {
        try {
            return URLEncoder.encode(value, charsetName);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalArgumentException("unsupported charset: " + charsetName, e);
        }
    }

    /**
     * 使用已校验的字符集名称解码
     */
    private static String decodeWithName(String value, String charsetName) {
        try {
            return URLDecoder.decode(value, charsetName);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalArgumentException("unsupported charset: " + charsetName, e);
        }
    }
}
