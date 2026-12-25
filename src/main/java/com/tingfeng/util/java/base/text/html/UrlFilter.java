package com.tingfeng.util.java.base.text.html;

/**
 * 移除用户文本中 http(s):// 或 www. 开头的 URL 片段。
 */
public final class UrlFilter {

    private UrlFilter() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 移除文本中 http(s):// 或 www. 开头的 URL 片段。
     *
     * @param str 原始文本，可为 null
     * @return 处理后的文本；无 URL 时返回原字符串
     */
    public static String removeUrls(String str) {
        if (str == null || str.isEmpty()) {
            return str;
        }
        int n = str.length();
        int i = 0;
        int last = 0;
        StringBuilder sb = null;
        while (i < n) {
            int httpIndex = HtmlScanner.indexOfIgnoreCase(str, "http://", i);
            int httpsIndex = HtmlScanner.indexOfIgnoreCase(str, "https://", i);
            int wwwIndex = HtmlScanner.indexOfIgnoreCase(str, "www.", i);
            int start = minPositive(httpIndex, httpsIndex, wwwIndex);
            if (start < 0) {
                break;
            }
            if (start == wwwIndex && start > 0 && isWordChar(str.charAt(start - 1))) {
                i = start + 4;
                continue;
            }
            if (sb == null) {
                sb = new StringBuilder(n);
            }
            sb.append(str, last, start);
            int end = start + (start == httpsIndex ? 8 : start == httpIndex ? 7 : 4);
            while (end < n) {
                char c = str.charAt(end);
                if (Character.isWhitespace(c) || c == '<' || c == '>' || c == '"' || c == '\'') {
                    break;
                }
                end++;
            }
            last = end;
            i = end;
        }
        if (sb == null) {
            return str;
        }
        sb.append(str, last, n);
        return sb.toString();
    }

    private static int minPositive(int a, int b, int c) {
        int min = -1;
        if (a >= 0) {
            min = a;
        }
        if (b >= 0 && (min < 0 || b < min)) {
            min = b;
        }
        if (c >= 0 && (min < 0 || c < min)) {
            min = c;
        }
        return min;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
