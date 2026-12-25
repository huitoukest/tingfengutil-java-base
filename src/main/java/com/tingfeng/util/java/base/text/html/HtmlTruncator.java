package com.tingfeng.util.java.base.text.html;

import com.tingfeng.util.java.base.text.internal.TextBuffers;

import java.util.Arrays;

/**
 * HTML 截断实现：按可见文本长度线性扫描，保留并自动闭合未关闭标签。
 *
 * <p>标签栈保存输入区间而不是 String，标签名比较无 substring/toLowerCase 分配；
 * 纯文本输入走 substring 快速路径。</p>
 */
public final class HtmlTruncator {

    private HtmlTruncator() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 按可见文本长度截断 HTML，并自动闭合未关闭标签。
     *
     * <p>标签不计入可见长度；实体与代理对按一个可见字符计数；截断后按栈逆序补全闭合标签，
     * 追加 {@code tail}；纯文本走 substring 快速路径。</p>
     *
     * @param str  原始 HTML，可为 null
     * @param len  可见文本长度上限；&lt;= 0 返回原字符串
     * @param tail 截断后缀，可为 null
     * @return 截断后的 HTML；未发生截断时返回原字符串
     */
    public static String truncate(String str, int len, String tail) {
        if (str == null) {
            return null;
        }
        if (str.isEmpty() || len <= 0) {
            return str;
        }
        int n = str.length();
        if (n <= len) {
            return str;
        }
        if (str.indexOf('<') < 0 && str.indexOf('&') < 0) {
            int cut = len;
            if (cut < n && Character.isHighSurrogate(str.charAt(cut - 1))
                    && Character.isLowSurrogate(str.charAt(cut))) {
                cut++;
            }
            if (cut >= n) {
                return str;
            }
            return tail == null ? str.substring(0, cut) : str.substring(0, cut) + tail;
        }

        StringBuilder out = TextBuffers.borrowBuilder();
        out.ensureCapacity(Math.min(Math.min(n, len + 64), 4096));
        int[] stackStarts = new int[16];
        int[] stackEnds = new int[16];
        int depth = 0;
        int remaining = len;
        boolean truncated = false;
        boolean noMoreTags = false;
        int i = 0;
        while (i < n) {
            char c = str.charAt(i);
            if (c == '<' && !noMoreTags) {
                if (HtmlScanner.startsWithIgnoreCase(str, i, "<!--")) {
                    int end = str.indexOf("-->", i + 4);
                    if (end < 0) {
                        truncated = true;
                        break;
                    }
                    i = end + 3;
                    continue;
                }
                if (i + 1 < n && (str.charAt(i + 1) == '!' || str.charAt(i + 1) == '?')) {
                    int end = HtmlScanner.findTagEnd(str, i);
                    if (end < 0) {
                        truncated = true;
                        break;
                    }
                    i = end + 1;
                    continue;
                }
                int tagEnd = HtmlScanner.findTagEnd(str, i);
                if (tagEnd < 0) {
                    noMoreTags = true;
                } else {
                    int nameStart = HtmlScanner.tagNameStart(str, i, tagEnd);
                    int nameEnd = HtmlScanner.tagNameEnd(str, nameStart, tagEnd);
                    if (nameStart >= nameEnd) {
                        out.append(str, i, tagEnd + 1);
                        i = tagEnd + 1;
                        continue;
                    }
                    if (HtmlScanner.isClosingTag(str, i)) {
                        if (depth > 0) {
                            int match = depth - 1;
                            while (match >= 0
                                    && !HtmlScanner.regionsEqualIgnoreCase(str,
                                    stackStarts[match], stackEnds[match], nameStart, nameEnd)) {
                                match--;
                            }
                            if (match >= 0) {
                                while (depth - 1 > match) {
                                    depth--;
                                    out.append("</").append(str, stackStarts[depth], stackEnds[depth]).append('>');
                                }
                                depth--;
                            }
                        }
                        out.append(str, i, tagEnd + 1);
                        i = tagEnd + 1;
                        continue;
                    }
                    boolean script = HtmlScanner.regionEqualsIgnoreCase(str, nameStart, nameEnd, "script");
                    boolean style = !script && HtmlScanner.regionEqualsIgnoreCase(str, nameStart, nameEnd, "style");
                    if (script || style) {
                        int end = HtmlScanner.findRawTextClosingTagEnd(str, tagEnd + 1,
                                script ? "script" : "style");
                        i = end < 0 ? n : end + 1;
                        continue;
                    }
                    out.append(str, i, tagEnd + 1);
                    if (!HtmlScanner.isSelfClosingTag(str, i, tagEnd)
                            && !HtmlScanner.isVoidElement(str, nameStart, nameEnd)) {
                        if (depth == stackStarts.length) {
                            stackStarts = Arrays.copyOf(stackStarts, depth * 2);
                            stackEnds = Arrays.copyOf(stackEnds, depth * 2);
                        }
                        stackStarts[depth] = nameStart;
                        stackEnds[depth] = nameEnd;
                        depth++;
                    }
                    i = tagEnd + 1;
                    continue;
                }
            }
            if (remaining <= 0) {
                truncated = true;
                break;
            }
            int runStart = i;
            int limit = i + Math.min(remaining, n - i);
            while (i < limit) {
                char ch = str.charAt(i);
                if ((ch == '<' && !noMoreTags) || ch == '&'
                        || Character.isHighSurrogate(ch) || Character.isLowSurrogate(ch)) {
                    break;
                }
                i++;
            }
            if (i > runStart) {
                out.append(str, runStart, i);
                remaining -= (i - runStart);
                continue;
            }
            if (c == '&') {
                int entityEnd = findEntityEnd(str, i);
                if (entityEnd > i + 1) {
                    out.append(str, i, entityEnd + 1);
                    i = entityEnd + 1;
                    remaining--;
                    continue;
                }
            }
            if (Character.isHighSurrogate(c) && i + 1 < n && Character.isLowSurrogate(str.charAt(i + 1))) {
                out.append(c).append(str.charAt(i + 1));
                i += 2;
            } else {
                out.append(c);
                i++;
            }
            remaining--;
        }
        if (!truncated) {
            TextBuffers.releaseBuilder(out);
            return str;
        }
        while (depth > 0) {
            depth--;
            out.append("</").append(str, stackStarts[depth], stackEnds[depth]).append('>');
        }
        if (tail != null) {
            out.append(tail);
        }
        return TextBuffers.finishBuilder(out);
    }

    private static int findEntityEnd(String s, int ampersandIndex) {
        int max = Math.min(s.length(), ampersandIndex + 10);
        for (int i = ampersandIndex + 1; i < max; i++) {
            char c = s.charAt(i);
            if (c == ';') {
                return i;
            }
            if (!(Character.isLetterOrDigit(c) || c == '#')) {
                return -1;
            }
        }
        return -1;
    }
}
