package com.tingfeng.util.java.base.text;

/**
 * 公共正则表达式字符串常量。
 *
 * <p>这些正则覆盖常见数字、标识符、日期时间、网络协议、联系方式与文本清洗场景，
 * 既可供项目内部模块复用，也可供外部项目直接引用。需要热路径复用时，优先使用
 * {@code com.tingfeng.util.java.base.text.regex.Patterns} 中的预编译 {@code Pattern} 常量，
 * 避免每次按字符串查找/编译。</p>
 *
 * <p>说明：{@link #BLANK} 为兼容历史 {@code replaceAll} 用法保留了可匹配空串的写法；
 * 做格式判断时请使用更精确的正则或 {@link com.tingfeng.util.java.base.text.regex.TextChecks}。</p>
 */
public final class PatternStr {

    private PatternStr() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    // ==================== 基础类型 ====================

    /** 整数（支持正负、不含前导零，允许单独的 0），如：0, 123, -123, +123 */
    public static final String INTEGER = "^[\\-\\+]{0,1}(0|[1-9][0-9]*)$";

    /** 浮点数（支持正负，整数部分不含前导零，必须含小数部分），如：123.45, -0.45, +0.45 */
    public static final String FLOAT_VALUE = "^[\\-\\+]{0,1}([1-9][0-9]*\\.[0-9]+|0\\.[0-9]+)$";

    /** 整数或浮点数，如：123, 123.45, -123, +123.45 */
    public static final String NUMBER = "^[+\\-]?(\\d+\\.\\d+|\\d+)$";

    /** 自然数（0 及正整数），如：0, 1, 123 */
    public static final String NATURAL_NUMBER = "^\\d+$";

    /** 中文数字，如：零一二三四五六七八九十百千万 */
    public static final String CHINESE_NUMBER = "^[零一二三四五六七八九十百千万]+$";

    // ==================== BigNumber 相关 ====================

    /** BIG_INTEGER 格式：整数（支持正负）、十六进制（0x/0X）、八进制（0） */
    public static final String BIG_INTEGER = "^[\\-\\+]?(0[xX][0-9a-fA-F]+|0[0-7]+|[0-9]+)$";

    /** BIG_DECIMAL 格式：整数、浮点数（含正负）、科学计数法 */
    public static final String BIG_DECIMAL = "^[\\-\\+]?(0[xX][0-9a-fA-F]+|0[0-7]+|[0-9]+\\.?[0-9]*|[0-9]*\\.?[0-9]+)([eE][\\-\\+]?[0-9]+)?$";

    // ==================== 标识符 ====================

    /** 英文字母，如：abc, ABC */
    public static final String LETTER = "^[a-zA-Z]+$";

    /** 英文字母或数字，如：abc123 */
    public static final String LETTER_OR_DIGIT = "^[a-zA-Z0-9]+$";

    /** 变量名（字母、数字、下划线，不能以数字开头），如：name, _private */
    public static final String VARIABLE_NAME = "^[a-zA-Z_][a-zA-Z0-9_]*$";

    // ==================== 分隔符与空白 ====================

    /** 分隔符（逗号、顿号、分号、句号、连字符、下划线、括号、斜杠、空白、引号等） */
    public static final String SPLIT = ",|，|;|；|、|\\.|。|-|_|\\(|\\)|\\[|\\]|\\{|\\}|\\\\|/| |　|\"";

    /**
     * 空白字符匹配串（兼容旧 {@code replaceAll} 用法，可匹配空串）。
     *
     * @deprecated 仅用于兼容旧调用方；格式校验请使用 {@code TextChecks} 或具体正则，避免
     * {@code find()} 恒为 true。
     */
    @Deprecated
    public static final String BLANK = "\\s*|\t|\r|\n";

    // ==================== 网络相关 ====================

    /**
     * 支持国际化字符的 URL（IRI）正则表达式。
     * 支持 http/https/ftp/file 协议、IPv4 地址、国际化域名、端口、路径、查询字符串与片段标识符。
     */
    public static final String URL = "^(https?|ftp|file)://" +
            "(" +
                "((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}" +
                "(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)" +
            "|" +
                "([\\p{L}\\p{N}]([\\p{L}\\p{N}-]{0,61}[\\p{L}\\p{N}])?\\.)*" +
                "[\\p{L}\\p{N}]([\\p{L}\\p{N}-]{0,61}[\\p{L}\\p{N}])?" +
            ")" +
            "(:\\d{1,5})?" +
            "(/[\\p{L}\\p{N}\\-._~!$&'()*+,;=:@%]*)*" +
            "(\\?[\\p{L}\\p{N}\\-._~!$&'()*+,;=:@%/?]*)*" +
            "(#.*)?$";

    /** HTTP/HTTPS 协议头，如：http://example.com, https://example.com */
    public static final String HTTP = "^((http)s?)://.*";

    /** 邮箱，如：user@example.com */
    public static final String EMAIL = "^[a-zA-Z0-9_.-]+@[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)*\\.[a-zA-Z0-9]{2,6}$";

    /** 手机号（中国大陆），如：13812345678 */
    public static final String PHONE_CN = "^(13\\d|14[57]|15[012356789]|18\\d|17[01678]|19[89]|166)\\d{8}$";

    /** 固定电话（中国），如：010-12345678 */
    public static final String TELEPHONE_CN = "^\\d{3,4}-?\\d{7,8}$";

    // ==================== 身份与标识 ====================

    /** 身份证号（18 位），如：11010119900101123X */
    public static final String ID_CARD_CN_18 = "^[1-9]\\d{5}(19|20)\\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])\\d{3}[\\dXx]$";

    /** 年龄（1-99），如：18, 99 */
    public static final String AGE = "^[1-9][0-9]{0,1}$";

    // ==================== 日期与时间 ====================

    /** 日期（yyyy-MM-dd），如：2024-01-01 */
    public static final String BIRTHDAY = "^[0-9]{4}-[0-9]{2}-[0-9]{2}$";

    /** 时间（HH:mm:ss），如：12:30:45 */
    public static final String TIME = "^([01]\\d|2[0-3]):([0-5]\\d):([0-5]\\d)$";

    /** 日期时间（yyyy-MM-dd HH:mm:ss），如：2024-01-01 12:30:45 */
    public static final String DATE_TIME = "^\\d{4}-\\d{2}-\\d{2} ([01]\\d|2[0-3]):[0-5]\\d:[0-5]\\d$";

    // ==================== 网络协议 ====================

    /** IPv4 地址，如：192.168.1.1 */
    public static final String IP_V4 = "^(?:(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)$";

    /** IPv6 地址（简化版），如：2001:0db8:85a3:0000:0000:8a2e:0370:7334 */
    public static final String IP_V6 = "^([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}$";

    /** MAC 地址，如：00:1A:2B:3C:4D:5E */
    public static final String MAC_ADDRESS = "^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$";

    /** 端口号，如：80, 8080, 65535 */
    public static final String PORT = "^([0-9]{1,4}|[1-5][0-9]{4}|6[0-4]\\d{3}|65[0-4]\\d{2}|655[0-2]\\d|6553[0-5])$";

    // ==================== HTTP 相关 ====================

    /** HTTP 状态行，如：HTTP/1.1 200 OK */
    public static final String HTTP_STATUS = "HTTPS?/[\\d\\.]+\\s(\\d+)\\s\\S+";

    // ==================== 其他 ====================

    /** 匹配所有数字字符，用于 {@code replaceAll} 去除数字 */
    public static final String NOT_INTEGER = "\\d";

    /** 中文字符 */
    public static final String CHINESE = "[\\u4e00-\\u9fff]";

    /** HTML 标签，如：&lt;div&gt;, &lt;p&gt; */
    public static final String HTML_TAG = "<[^>]+>";

    /** 脱敏手机号（保留前 3 后 4），如：138****5678 */
    public static final String MASK_PHONE_CN = "^1[3-9]\\d{4}\\d{4}$";
}
