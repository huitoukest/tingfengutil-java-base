package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.text.regex.Patterns;
import com.tingfeng.util.java.base.text.regex.RegexCache;
import com.tingfeng.util.java.base.text.regex.TextChecks;

import java.util.regex.Pattern;

/**
 * 正则表达式工具静态入口。
 *
 * <p>正则字符串常量已独立为公共类 {@link PatternStr}，预编译 Pattern 常量位于
 * {@link Patterns}；本类只负责 Pattern 缓存获取、按字符串或 Pattern 匹配，
 * 以及常见基础格式的快速校验。具体缓存和字符扫描实现位于
 * {@code com.tingfeng.util.java.base.text.regex}。</p>
 */
public final class RegExpUtils {

    private RegExpUtils() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 按 (regex, flags) 获取缓存 Pattern；regex 不能为 null。
     *
     * @param regex 正则表达式
     * @return 编译后的 Pattern
     * @throws IllegalArgumentException regex 为 null
     */
    public static Pattern getPattern(String regex) {
        return getPattern(regex, 0);
    }

    /**
     * 按 (regex, flags) 获取缓存 Pattern；regex 不能为 null。
     *
     * @param regex 正则表达式
     * @param flags {@link Pattern} 编译标志
     * @return 编译后的 Pattern
     * @throws IllegalArgumentException regex 为 null
     */
    public static Pattern getPattern(String regex, int flags) {
        if (regex == null) {
            throw new IllegalArgumentException("regex must not be null");
        }
        return RegexCache.get(regex, flags);
    }

    /**
     * 按字符串正则进行匹配。
     *
     * @param str      待匹配字符串，可为 null
     * @param regex    正则表达式，可为 null
     * @param matchAll true 表示整串匹配，false 表示部分匹配
     * @return 匹配返回 true；str 或 regex 为 null 返回 false
     */
    public static boolean isMatch(String str, String regex, boolean matchAll) {
        if (str == null || regex == null) {
            return false;
        }
        Pattern pattern = getPattern(regex);
        return matchAll ? pattern.matcher(str).matches() : pattern.matcher(str).find();
    }

    /**
     * 按字符串正则进行部分匹配。
     *
     * @param str   待匹配字符串，可为 null
     * @param regex 正则表达式，可为 null
     * @return 匹配返回 true；str 或 regex 为 null 返回 false
     */
    public static boolean isMatch(String str, String regex) {
        return isMatch(str, regex, false);
    }

    /**
     * 直接使用预编译 Pattern 匹配，跳过字符串缓存查找，适合热路径复用 {@link Patterns} 常量。
     *
     * @param str      待匹配字符串，可为 null
     * @param pattern  预编译 Pattern，可为 null
     * @param matchAll true 表示整串匹配，false 表示部分匹配
     * @return 匹配返回 true；str 或 pattern 为 null 返回 false
     */
    public static boolean matches(CharSequence str, Pattern pattern, boolean matchAll) {
        if (str == null || pattern == null) {
            return false;
        }
        return matchAll ? pattern.matcher(str).matches() : pattern.matcher(str).find();
    }

    /**
     * 直接使用预编译 Pattern 进行部分匹配。
     *
     * @param str     待匹配字符串，可为 null
     * @param pattern 预编译 Pattern，可为 null
     * @return 匹配返回 true；str 或 pattern 为 null 返回 false
     */
    public static boolean matches(CharSequence str, Pattern pattern) {
        return matches(str, pattern, false);
    }

    /**
     * 判断是否为整数格式（支持正负号、不含前导零，单独的 0 合法）。
     *
     * @param src 待校验字符串，可为 null
     * @return 是整数格式返回 true
     */
    public static boolean isIntegerNumber(String src) {
        return TextChecks.isInteger(src);
    }

    /**
     * 判断是否为浮点数格式（必须包含小数点和小数部分）。
     *
     * @param src 待校验字符串，可为 null
     * @return 是浮点数格式返回 true
     */
    public static boolean isFloatNumber(String src) {
        return TextChecks.isFloat(src);
    }

    /**
     * 判断是否为纯英文字母（ASCII）。
     *
     * @param src 待校验字符串，可为 null
     * @return 是纯字母返回 true
     */
    public static boolean isLetter(String src) {
        return TextChecks.isLetter(src);
    }
}
