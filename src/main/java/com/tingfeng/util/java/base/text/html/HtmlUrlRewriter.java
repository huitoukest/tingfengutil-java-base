package com.tingfeng.util.java.base.text.html;

import com.tingfeng.util.java.base.text.internal.TextBuffers;

/**
 * 将 HTML 属性中的相对 URL 改写为带前缀的绝对 URL。
 * 单遍扫描属性，仅处理 src/href/url，不修改标签和属性值以外的内容。
 *
 * <p>属性名和 URL 判定直接基于输入区间，不创建临时 substring。</p>
 */
public final class HtmlUrlRewriter {

    private HtmlUrlRewriter() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 将 HTML 属性中的相对 URL 改写为带前缀的绝对 URL。
     *
     * <p>只处理 src/href/url 属性；已有协议、协议相对 {@code //}、锚点/查询起始值、
     * 首尾含空白的值保持原样；无改写时返回原字符串。</p>
     *
     * @param prefix URL 前缀，如 {@code "http://example.com"}，可为 null/空
     * @param html   HTML 字符串，可为 null
     * @return 改写后的 HTML
     */
    public static String rewrite(String prefix, String html) {
        if (html == null || prefix == null || html.isEmpty() || prefix.isEmpty()) {
            return html;
        }
        int n = html.length();
        int i = 0;
        int lastCopy = 0;
        StringBuilder out = null;
        while (i < n) {
            if (html.charAt(i) != '<') {
                i++;
                continue;
            }
            if (HtmlScanner.startsWithIgnoreCase(html, i, "<!--")) {
                int end = html.indexOf("-->", i + 4);
                if (end < 0) {
                    break;
                }
                i = end + 3;
                continue;
            }
            if (i + 1 < n && (html.charAt(i + 1) == '!' || html.charAt(i + 1) == '?')) {
                int end = HtmlScanner.findTagEnd(html, i);
                if (end < 0) {
                    break;
                }
                i = end + 1;
                continue;
            }
            int tagEnd = HtmlScanner.findTagEnd(html, i);
            if (tagEnd < 0) {
                break;
            }
            boolean closing = HtmlScanner.isClosingTag(html, i);
            int tagNameStart = HtmlScanner.tagNameStart(html, i, tagEnd);
            int tagNameEnd = HtmlScanner.tagNameEnd(html, tagNameStart, tagEnd);
            if (!closing) {
                if (tagNameEnd <= tagNameStart) {
                    i = tagEnd + 1;
                    continue;
                }
                int p = tagNameEnd;
                while (p < tagEnd) {
                    while (p < tagEnd && (Character.isWhitespace(html.charAt(p)) || html.charAt(p) == '/')) {
                        p++;
                    }
                    if (p >= tagEnd) {
                        break;
                    }
                    int nameStart = p;
                    while (p < tagEnd) {
                        char c = html.charAt(p);
                        if (Character.isWhitespace(c) || c == '=' || c == '/' || c == '>') {
                            break;
                        }
                        p++;
                    }
                    int nameEnd = p;
                    int q = p;
                    while (q < tagEnd && Character.isWhitespace(html.charAt(q))) {
                        q++;
                    }
                    if (q >= tagEnd || html.charAt(q) != '=') {
                        p = Math.max(p, nameStart + 1);
                        continue;
                    }
                    q++;
                    while (q < tagEnd && Character.isWhitespace(html.charAt(q))) {
                        q++;
                    }
                    if (q >= tagEnd) {
                        break;
                    }
                    int valStart;
                    int valEnd;
                    char first = html.charAt(q);
                    if (first == '"' || first == '\'') {
                        valStart = q + 1;
                        valEnd = html.indexOf(first, valStart);
                        if (valEnd < 0 || valEnd > tagEnd) {
                            break;
                        }
                        p = valEnd + 1;
                    } else {
                        valStart = q;
                        valEnd = q;
                        while (valEnd < tagEnd) {
                            char c = html.charAt(valEnd);
                            if (Character.isWhitespace(c) || c == '>') {
                                break;
                            }
                            valEnd++;
                        }
                        p = valEnd;
                    }
                    if (isTargetAttribute(html, nameStart, nameEnd)
                            && isRelativeUrl(html, valStart, valEnd)) {
                        if (out == null) {
                            out = TextBuffers.borrowBuilder();
                            out.ensureCapacity(Math.min(n + prefix.length() * 4, 4096));
                        }
                        out.append(html, lastCopy, valStart);
                        out.append(prefix);
                        out.append(html, valStart, valEnd);
                        lastCopy = valEnd;
                    }
                }
                char firstTagChar = html.charAt(tagNameStart);
                if (firstTagChar >= 'A' && firstTagChar <= 'Z') {
                    firstTagChar = (char) (firstTagChar + 32);
                }
                boolean script = false;
                boolean style = false;
                if (firstTagChar == 's') {
                    int tagNameLength = tagNameEnd - tagNameStart;
                    if (tagNameLength == 6) {
                        script = HtmlScanner.regionEqualsIgnoreCase(html, tagNameStart, tagNameEnd, "script");
                    } else if (tagNameLength == 5) {
                        style = HtmlScanner.regionEqualsIgnoreCase(html, tagNameStart, tagNameEnd, "style");
                    }
                }
                if ((script || style) && !HtmlScanner.isSelfClosingTag(html, i, tagEnd)) {
                    int end = HtmlScanner.findRawTextClosingTagEnd(html, tagEnd + 1,
                            script ? "script" : "style");
                    i = end < 0 ? n : end + 1;
                    continue;
                }
            }
            i = tagEnd + 1;
        }
        if (out == null) {
            return html;
        }
        out.append(html, lastCopy, n);
        return TextBuffers.finishBuilder(out);
    }

    private static boolean isTargetAttribute(String html, int nameStart, int nameEnd) {
        int length = nameEnd - nameStart;
        if (length != 3 && length != 4) {
            return false;
        }
        char first = html.charAt(nameStart);
        if (first >= 'A' && first <= 'Z') {
            first = (char) (first + 32);
        }
        if (length == 3) {
            if (first == 's') {
                return HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "src");
            }
            if (first == 'u') {
                return HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "url");
            }
            return false;
        }
        return first == 'h' && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "href");
    }

    private static boolean isRelativeUrl(String value, int start, int end) {
        if (start >= end) {
            return false;
        }
        if (Character.isWhitespace(value.charAt(start))
                || Character.isWhitespace(value.charAt(end - 1))) {
            return false;
        }
        char first = value.charAt(start);
        if (first == '#' || first == '?') {
            return false;
        }
        if (first == '/') {
            return end - start == 1 || value.charAt(start + 1) != '/';
        }
        int colon = -1;
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            if (c == ':') {
                colon = i;
                break;
            }
            if (c == '/' || c == '?' || c == '#') {
                break;
            }
        }
        if (colon > start) {
            if (!isAsciiLetter(value.charAt(start))) {
                return true;
            }
            for (int i = start + 1; i < colon; i++) {
                char c = value.charAt(i);
                if (!(isAsciiLetterOrDigit(c) || c == '+' || c == '-' || c == '.')) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isAsciiLetterOrDigit(char c) {
        return isAsciiLetter(c) || (c >= '0' && c <= '9');
    }
}
