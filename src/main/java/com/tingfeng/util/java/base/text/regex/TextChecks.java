package com.tingfeng.util.java.base.text.regex;

/**
 * 高频基础格式校验，全部通过字符扫描完成，避免正则编译与 Matcher 分配。
 *
 * <p>所有方法对 null 返回 false，对空串返回 false，且不抛异常。</p>
 */
public final class TextChecks {

    private TextChecks() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 整数格式：可选正负号，不含前导零，单独 "0" 合法。
     */
    public static boolean isInteger(String src) {
        if (src == null) {
            return false;
        }
        int len = src.length();
        if (len == 0) {
            return false;
        }
        int i = 0;
        char c = src.charAt(0);
        if (c == '+' || c == '-') {
            i++;
            if (i == len) {
                return false;
            }
        }
        if (src.charAt(i) == '0') {
            return i + 1 == len;
        }
        for (; i < len; i++) {
            c = src.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 浮点数格式：可选正负号，整数部分不含前导零，且必须包含小数点与至少一位小数。
     */
    public static boolean isFloat(String src) {
        if (src == null) {
            return false;
        }
        int len = src.length();
        if (len == 0) {
            return false;
        }
        int i = 0;
        char c = src.charAt(0);
        if (c == '+' || c == '-') {
            i++;
            if (i == len) {
                return false;
            }
        }
        c = src.charAt(i);
        if (c == '0') {
            i++;
        } else if (c >= '1' && c <= '9') {
            i++;
            while (i < len) {
                c = src.charAt(i);
                if (c < '0' || c > '9') {
                    break;
                }
                i++;
            }
        } else {
            return false;
        }
        if (i >= len || src.charAt(i) != '.') {
            return false;
        }
        int fracStart = i + 1;
        if (fracStart == len) {
            return false;
        }
        for (i = fracStart; i < len; i++) {
            c = src.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 纯英文字母（ASCII）格式。
     */
    public static boolean isLetter(String src) {
        if (src == null) {
            return false;
        }
        int len = src.length();
        if (len == 0) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char c = src.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }
}
