package com.tingfeng.util.java.base.text.regex;

import com.tingfeng.util.java.base.text.PatternStr;

import java.util.regex.Pattern;

/**
 * 公共正则的预编译 {@link Pattern} 常量。
 *
 * <p>与 {@link PatternStr} 中的字符串常量一一对应，适合项目内外部热路径直接复用，
 * 避免每次按字符串查缓存或重复编译。Pattern 不可变且线程安全。</p>
 */
public final class Patterns {

    /** 整数（支持正负、不含前导零，允许单独的 0） */
    public static final Pattern INTEGER = Pattern.compile(PatternStr.INTEGER);
    /** 浮点数（支持正负，必须包含小数部分） */
    public static final Pattern FLOAT_VALUE = Pattern.compile(PatternStr.FLOAT_VALUE);
    /** 整数或浮点数 */
    public static final Pattern NUMBER = Pattern.compile(PatternStr.NUMBER);
    /** 自然数（0 及正整数） */
    public static final Pattern NATURAL_NUMBER = Pattern.compile(PatternStr.NATURAL_NUMBER);
    /** 中文数字 */
    public static final Pattern CHINESE_NUMBER = Pattern.compile(PatternStr.CHINESE_NUMBER);
    /** BIG_INTEGER 格式（十进制/十六进制/八进制） */
    public static final Pattern BIG_INTEGER = Pattern.compile(PatternStr.BIG_INTEGER);
    /** BIG_DECIMAL 格式（含科学计数法） */
    public static final Pattern BIG_DECIMAL = Pattern.compile(PatternStr.BIG_DECIMAL);
    /** 英文字母 */
    public static final Pattern LETTER = Pattern.compile(PatternStr.LETTER);
    /** 英文字母或数字 */
    public static final Pattern LETTER_OR_DIGIT = Pattern.compile(PatternStr.LETTER_OR_DIGIT);
    /** 变量名 */
    public static final Pattern VARIABLE_NAME = Pattern.compile(PatternStr.VARIABLE_NAME);
    /** 邮箱 */
    public static final Pattern EMAIL = Pattern.compile(PatternStr.EMAIL);
    /** 中国大陆手机号 */
    public static final Pattern PHONE_CN = Pattern.compile(PatternStr.PHONE_CN);
    /** 中国固定电话 */
    public static final Pattern TELEPHONE_CN = Pattern.compile(PatternStr.TELEPHONE_CN);
    /** 18 位身份证号 */
    public static final Pattern ID_CARD_CN_18 = Pattern.compile(PatternStr.ID_CARD_CN_18);
    /** 年龄 1-99 */
    public static final Pattern AGE = Pattern.compile(PatternStr.AGE);
    /** 日期 yyyy-MM-dd */
    public static final Pattern BIRTHDAY = Pattern.compile(PatternStr.BIRTHDAY);
    /** 时间 HH:mm:ss */
    public static final Pattern TIME = Pattern.compile(PatternStr.TIME);
    /** 日期时间 yyyy-MM-dd HH:mm:ss */
    public static final Pattern DATE_TIME = Pattern.compile(PatternStr.DATE_TIME);
    /** IPv4 地址 */
    public static final Pattern IP_V4 = Pattern.compile(PatternStr.IP_V4);
    /** IPv6 地址（简化版） */
    public static final Pattern IP_V6 = Pattern.compile(PatternStr.IP_V6);
    /** MAC 地址 */
    public static final Pattern MAC_ADDRESS = Pattern.compile(PatternStr.MAC_ADDRESS);
    /** 端口号 */
    public static final Pattern PORT = Pattern.compile(PatternStr.PORT);
    /** HTTP 状态行 */
    public static final Pattern HTTP_STATUS = Pattern.compile(PatternStr.HTTP_STATUS);
    /** 支持国际化字符的 URL（IRI） */
    public static final Pattern URL = Pattern.compile(PatternStr.URL);
    /** HTTP/HTTPS 协议头 */
    public static final Pattern HTTP = Pattern.compile(PatternStr.HTTP);
    /** 分隔符 */
    public static final Pattern SPLIT = Pattern.compile(PatternStr.SPLIT);
    /** 空白字符（兼容旧 replaceAll 用法） */
    @SuppressWarnings("deprecation")
    public static final Pattern BLANK = Pattern.compile(PatternStr.BLANK);
    /** 数字字符 */
    public static final Pattern NOT_INTEGER = Pattern.compile(PatternStr.NOT_INTEGER);
    /** 中文字符 */
    public static final Pattern CHINESE = Pattern.compile(PatternStr.CHINESE);
    /** HTML 标签 */
    public static final Pattern HTML_TAG = Pattern.compile(PatternStr.HTML_TAG);
    /** 脱敏手机号 */
    public static final Pattern MASK_PHONE_CN = Pattern.compile(PatternStr.MASK_PHONE_CN);

    private Patterns() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }
}
