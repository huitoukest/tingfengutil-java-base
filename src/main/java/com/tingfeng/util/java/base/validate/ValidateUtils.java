package com.tingfeng.util.java.base.validate;

import com.tingfeng.util.java.base.lang.ObjectUtils;
import com.tingfeng.util.java.base.lang.StringUtils;
import com.tingfeng.util.java.base.text.RegExpUtils;
import com.tingfeng.util.java.base.text.regex.Patterns;

import java.util.Collection;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 轻量参数与状态断言工具。
 *
 * 定位与约定：
 * - 仅提供 fail-fast 断言，校验通过时返回原值或正常返回，不修改入参；
 * - 参数不合法抛出 JDK 标准异常 {@link IllegalArgumentException}，对象状态不合法抛出
 * {@link IllegalStateException}，不新增自定义异常类型；
 * - 校验失败消息使用固定英文模板，形如 "name must not be null"，仅在失败路径拼接；
 * - 全部方法为无状态静态方法，天然线程安全；
 * - 批量判空等返回 boolean 的谓词统一由 {@link ObjectUtils} 与 {@link StringUtils} 提供，
 * 本类不重复定义。
 *
 * 使用示例：
 * {@code String name = ValidateUtils.notBlank(name, "name");}
 * {@code ValidateUtils.isTrue(amount > 0, "amount must be positive");}
 */
public final class ValidateUtils {

    /**
     * 未提供参数名称时使用的默认名称。
     */
    private static final String DEFAULT_NAME = "argument";

    private ValidateUtils() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 校验对象不为 null，为 null 时抛出 {@link IllegalArgumentException}。
     *
     * @param value 待校验对象，可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   对象类型
     * @return 原对象引用，便于链式赋值
     * @throws IllegalArgumentException 当 value 为 null 时
     */
    public static <T> T notNull(T value, String name) {
        if (null == value) {
            throw new IllegalArgumentException(displayName(name) + " must not be null");
        }
        return value;
    }

    /**
     * 校验对象不为空。
     *
     * 判空语义复用 {@link ObjectUtils#isEmpty(Object)}：null、空字符串、空集合、空 Map、
     * 空数组（含基本类型数组）以及空 Optional 都视为空。
     * 字符串首尾空白不会被忽略，仅包含空白字符的字符串需要通过
     * {@link #notBlank(CharSequence, String)} 校验。
     *
     * @param value 待校验对象，可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   对象类型
     * @return 原对象引用
     * @throws IllegalArgumentException 当 value 为 null 或为空时
     */
    public static <T> T notEmpty(T value, String name) {
        if (ObjectUtils.isEmpty(value)) {
            throw new IllegalArgumentException(displayName(name) + " must not be null or empty");
        }
        return value;
    }

    /**
     * 校验字符序列不为 null 且至少包含一个非空白字符。
     *
     * 空白判断与 {@link StringUtils#isBlank(CharSequence)} 一致，基于 Character.isWhitespace，
     * 因此空格、制表符、换行、全角空格等都被视为空白。
     * 校验通过返回原对象引用，不执行 trim 或任何内容修改。
     *
     * @param value 待校验字符序列，可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 value 为 null 或仅包含空白字符时
     */
    public static <T extends CharSequence> T notBlank(T value, String name) {
        if (StringUtils.isBlank(value)) {
            throw new IllegalArgumentException(displayName(name) + " must not be blank");
        }
        return value;
    }

    /**
     * 校验布尔表达式成立，不成立时抛出 {@link IllegalArgumentException}。
     *
     * @param expression 待校验表达式
     * @param message    失败时的异常消息，原样使用
     * @throws IllegalArgumentException 当 expression 为 false 时
     */
    public static void isTrue(boolean expression, String message) {
        if (!expression) {
            throw new IllegalArgumentException(message);
        }
    }

    /**
     * 校验布尔表达式成立，不成立时使用格式化消息抛出 {@link IllegalArgumentException}。
     *
     * 仅在表达式不成立时才执行 {@link String#format(String, Object...)}，占位符语义与
     * String.format 一致（如 %s）。当 args 为 null 或长度为 0 时，原样使用 messageFormat，
     * 避免消息中的 % 被当作格式占位符解析。
     *
     * @param expression    待校验表达式
     * @param messageFormat 失败时的消息模板；args 为空时原样作为消息
     * @param args          格式化参数，可为 null 或空数组
     * @throws IllegalArgumentException 当 expression 为 false 时
     */
    public static void isTrue(boolean expression, String messageFormat, Object... args) {
        if (!expression) {
            throw new IllegalArgumentException(formatMessage(messageFormat, args));
        }
    }

    /**
     * 校验对象状态表达式成立，不成立时抛出 {@link IllegalStateException}。
     *
     * @param expression 待校验状态表达式
     * @param message    失败时的异常消息，原样使用
     * @throws IllegalStateException 当 expression 为 false 时
     */
    public static void state(boolean expression, String message) {
        if (!expression) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * 校验 int 值位于闭区间 [min, max] 内。
     *
     * @param value 待校验数值
     * @param min   区间下界（包含）
     * @param max   区间上界（包含）
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @return 原数值
     * @throws IllegalArgumentException 当 min 大于 max，或 value 不在区间内时
     */
    public static int inRange(int value, int min, int max, String name) {
        checkIntBounds(min, max);
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    displayName(name) + " must be in [" + min + ", " + max + "], but was " + value);
        }
        return value;
    }

    /**
     * 校验 long 值位于闭区间 [min, max] 内。
     *
     * @param value 待校验数值
     * @param min   区间下界（包含）
     * @param max   区间上界（包含）
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @return 原数值
     * @throws IllegalArgumentException 当 min 大于 max，或 value 不在区间内时
     */
    public static long inRange(long value, long min, long max, String name) {
        checkLongBounds(min, max);
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    displayName(name) + " must be in [" + min + ", " + max + "], but was " + value);
        }
        return value;
    }

    /**
     * 校验 double 值位于闭区间 [min, max] 内。
     *
     * NaN 不满足任何区间条件，会抛出异常；min 或 max 为 NaN 也会因边界非法抛出异常。
     *
     * @param value 待校验数值
     * @param min   区间下界（包含）
     * @param max   区间上界（包含）
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @return 原数值
     * @throws IllegalArgumentException 当边界非法（min 大于 max 或为 NaN），或 value 不在区间内时
     */
    public static double inRange(double value, double min, double max, String name) {
        if (!(min <= max)) {
            throw new IllegalArgumentException("min must not be greater than max");
        }
        if (!(value >= min && value <= max)) {
            throw new IllegalArgumentException(
                    displayName(name) + " must be in [" + min + ", " + max + "], but was " + value);
        }
        return value;
    }

    /**
     * 校验字符序列长度位于闭区间 [min, max] 内。
     *
     * @param value 待校验字符序列，不可为 null
     * @param min   最小长度（包含），必须大于等于 0
     * @param max   最大长度（包含），必须大于等于 min
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当长度边界非法、value 为 null 或长度不在区间内时
     */
    public static <T extends CharSequence> T length(T value, int min, int max, String name) {
        if (min < 0 || max < min) {
            throw new IllegalArgumentException("min must be >= 0 and max must be >= min");
        }
        if (null == value) {
            throw new IllegalArgumentException(displayName(name) + " must not be null");
        }
        int length = value.length();
        if (length < min || length > max) {
            throw new IllegalArgumentException(
                    displayName(name) + " length must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * 校验 Collection 大小位于闭区间 [min, max] 内。
     *
     * @param value 待校验集合，不可为 null
     * @param min   最小大小（包含），必须大于等于 0
     * @param max   最大大小（包含），必须大于等于 min
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   集合类型
     * @return 原集合引用
     * @throws IllegalArgumentException 当大小边界非法、value 为 null 或大小不在区间内时
     */
    public static <T extends Collection<?>> T size(T value, int min, int max, String name) {
        if (min < 0 || max < min) {
            throw new IllegalArgumentException("min must be >= 0 and max must be >= min");
        }
        if (null == value) {
            throw new IllegalArgumentException(displayName(name) + " must not be null");
        }
        int size = value.size();
        if (size < min || size > max) {
            throw new IllegalArgumentException(
                    displayName(name) + " size must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * 校验 Map 大小位于闭区间 [min, max] 内。
     *
     * @param value 待校验 Map，不可为 null
     * @param min   最小大小（包含），必须大于等于 0
     * @param max   最大大小（包含），必须大于等于 min
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   Map 类型
     * @return 原 Map 引用
     * @throws IllegalArgumentException 当大小边界非法、value 为 null 或大小不在区间内时
     */
    public static <T extends Map<?, ?>> T size(T value, int min, int max, String name) {
        if (min < 0 || max < min) {
            throw new IllegalArgumentException("min must be >= 0 and max must be >= min");
        }
        if (null == value) {
            throw new IllegalArgumentException(displayName(name) + " must not be null");
        }
        int size = value.size();
        if (size < min || size > max) {
            throw new IllegalArgumentException(
                    displayName(name) + " size must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * 校验字符序列完整匹配指定预编译正则表达式。
     *
     * 只接受预编译 Pattern，避免每次调用重复编译；常见格式优先使用 {@link Patterns} 中的常量。
     * 匹配基于整串匹配（matches），不做部分匹配。
     *
     * @param value   待校验字符序列，不可为 null
     * @param pattern 预编译正则表达式，不可为 null
     * @param name    参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>     字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 pattern 为 null、value 为 null 或匹配失败时
     */
    public static <T extends CharSequence> T matches(T value, Pattern pattern, String name) {
        if (null == pattern) {
            throw new IllegalArgumentException("pattern must not be null");
        }
        return requireMatch(value, pattern, name, "a string matching pattern " + pattern.pattern());
    }

    /**
     * 校验字符序列是否为合法邮箱格式。
     *
     * 使用 {@link Patterns#EMAIL} 整串匹配，仅做格式校验，不验证邮箱是否存在或可用。
     *
     * @param value 待校验字符序列，不可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 value 为 null 或邮箱格式不合法时
     */
    public static <T extends CharSequence> T matchesEmail(T value, String name) {
        return requireMatch(value, Patterns.EMAIL, name, "a valid email address");
    }

    /**
     * 校验字符序列是否为合法中国大陆手机号格式。
     *
     * 使用 {@link Patterns#PHONE_CN} 整串匹配，仅做格式校验。
     *
     * @param value 待校验字符序列，不可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 value 为 null 或手机号格式不合法时
     */
    public static <T extends CharSequence> T matchesPhoneCn(T value, String name) {
        return requireMatch(value, Patterns.PHONE_CN, name, "a valid Chinese mainland mobile phone number");
    }

    /**
     * 校验字符序列是否为合法 18 位身份证号格式。
     *
     * 使用 {@link Patterns#ID_CARD_CN_18} 整串匹配，仅做格式校验，不校验校验码与户籍信息。
     *
     * @param value 待校验字符序列，不可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 value 为 null 或身份证号格式不合法时
     */
    public static <T extends CharSequence> T matchesIdCardCn18(T value, String name) {
        return requireMatch(value, Patterns.ID_CARD_CN_18, name, "a valid 18-digit Chinese ID card number");
    }

    /**
     * 校验字符序列是否为合法 URL 格式。
     *
     * 使用 {@link Patterns#URL} 整串匹配，支持 http、https、ftp、file 协议与国际化的域名、路径、查询串。
     *
     * @param value 待校验字符序列，不可为 null
     * @param name  参数名称，用于拼接异常消息；为 null 时使用 "argument"
     * @param <T>   字符序列类型
     * @return 原字符序列引用
     * @throws IllegalArgumentException 当 value 为 null 或 URL 格式不合法时
     */
    public static <T extends CharSequence> T matchesUrl(T value, String name) {
        return requireMatch(value, Patterns.URL, name, "a valid URL");
    }

    /**
     * 获取用于消息拼接的参数名称。
     */
    private static String displayName(String name) {
        return null == name ? DEFAULT_NAME : name;
    }

    /**
     * 失败时格式化消息；无格式化参数时原样返回消息模板。
     */
    private static String formatMessage(String messageFormat, Object... args) {
        if (null == args || args.length == 0) {
            return messageFormat;
        }
        return String.format(messageFormat, args);
    }

    /**
     * 校验 int 区间边界是否合法。
     */
    private static void checkIntBounds(int min, int max) {
        if (min > max) {
            throw new IllegalArgumentException("min must not be greater than max");
        }
    }

    /**
     * 校验 long 区间边界是否合法。
     */
    private static void checkLongBounds(long min, long max) {
        if (min > max) {
            throw new IllegalArgumentException("min must not be greater than max");
        }
    }

    /**
     * 校验字符序列完整匹配正则，匹配失败时拼接期望格式描述并抛出异常。
     */
    private static <T extends CharSequence> T requireMatch(T value, Pattern pattern, String name, String expected) {
        if (null == value || !RegExpUtils.matches(value, pattern, true)) {
            throw new IllegalArgumentException(displayName(name) + " must be " + expected);
        }
        return value;
    }
}
