package com.tingfeng.util.java.base.text.html;

/**
 * WAP 内容清洗实现：单遍移除指定强调标签并将其余特殊字符替换为全角字符。
 */
public final class WapContentFilter {

    private static final String[] REMOVE_LITERALS = {
            "<span class=\"keyword\">",
            "</span>",
            "<strong class=\"keyword\">",
            "<strong>",
            "</strong>"
    };

    private WapContentFilter() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 移除指定 span/strong 标签并将特殊字符替换为全角字符。
     *
     * @param str 原始文本，可为 null
     * @return 清洗后的文本；null/空串原样返回
     */
    public static String filter(String str) {
        if (str == null || str.isEmpty()) {
            return str;
        }
        int n = str.length();
        StringBuilder sb = new StringBuilder(n);
        int i = 0;
        while (i < n) {
            char c = str.charAt(i);
            if (c == '<') {
                int matched = matchRemovedTag(str, i);
                if (matched > 0) {
                    i += matched;
                    continue;
                }
            }
            if (c == '&' && str.startsWith("&amp;", i)) {
                sb.append('＆');
                i += 5;
                continue;
            }
            switch (c) {
                case '$':
                    sb.append('＄');
                    break;
                case '&':
                    sb.append('＆');
                    break;
                case '<':
                    sb.append('＜');
                    break;
                case '>':
                    sb.append('＞');
                    break;
                default:
                    sb.append(c);
            }
            i++;
        }
        return sb.toString();
    }

    private static int matchRemovedTag(String str, int index) {
        for (String literal : REMOVE_LITERALS) {
            if (str.startsWith(literal, index)) {
                return literal.length();
            }
        }
        return 0;
    }
}
