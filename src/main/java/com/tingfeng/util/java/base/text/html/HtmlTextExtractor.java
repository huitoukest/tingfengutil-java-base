package com.tingfeng.util.java.base.text.html;

import com.tingfeng.util.java.base.text.internal.TextBuffers;

/**
 * HTML 纯文本提取实现。单遍扫描标签/文本，共享 HtmlScanner 的标签边界与原始文本处理。
 */
public final class HtmlTextExtractor {

    private HtmlTextExtractor() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 去除 HTML 标签并转换为可读纯文本：支持 &lt;br&gt; 换行、常见实体解码、空白压缩与 trim。
     *
     * @param html HTML 字符串，可为 null
     * @return 纯文本；null/空串原样返回
     */
    public static String toPlainText(String html) {
        if (html == null || html.isEmpty()) {
            return html;
        }
        if (html.indexOf('<') < 0 && html.indexOf('&') < 0) {
            return normalizePlainText(html);
        }
        int len = html.length();
        StringBuilder out = TextBuffers.borrowBuilder();
        out.ensureCapacity(Math.min(len, 4096));
        boolean pendingSpace = false;
        boolean noMoreTags = false;
        int i = 0;
        while (i < len) {
            char c = html.charAt(i);
            if (c == '<' && !noMoreTags) {
                if (HtmlScanner.startsWithIgnoreCase(html, i, "<!--")) {
                    int end = html.indexOf("-->", i + 4);
                    if (end < 0) {
                        i += 4;
                        continue;
                    }
                    i = end + 3;
                    continue;
                }
                if (i + 1 < len && (html.charAt(i + 1) == '!' || html.charAt(i + 1) == '?')) {
                    int end = HtmlScanner.findTagEnd(html, i);
                    if (end < 0) {
                        break;
                    }
                    i = end + 1;
                    continue;
                }
                int tagEnd = HtmlScanner.findTagEnd(html, i);
                if (tagEnd < 0) {
                    // 后面已无 '>'，剩余内容按普通文本一次扫描处理，避免每个 '<' 重扫 O(n^2)
                    noMoreTags = true;
                } else {
                    if (!HtmlScanner.isClosingTag(html, i)) {
                        int nameStart = HtmlScanner.tagNameStart(html, i, tagEnd);
                        int nameEnd = HtmlScanner.tagNameEnd(html, nameStart, tagEnd);
                        if (HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "br")) {
                            appendBreak(out);
                            pendingSpace = false;
                            i = tagEnd + 1;
                            continue;
                        }
                        boolean script = HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "script");
                        boolean style = !script && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "style");
                        if (script || style) {
                            int end = HtmlScanner.findRawTextClosingTagEnd(html, tagEnd + 1,
                                    script ? "script" : "style");
                            i = end < 0 ? len : end + 1;
                            continue;
                        }
                    }
                    i = tagEnd + 1;
                    continue;
                }
            }
            if (c == '&') {
                int packed = decodeEntity(html, i);
                if (packed >= 0) {
                    char decoded = (char) (packed & 0xffff);
                    int consumed = packed >>> 16;
                    if (Character.isWhitespace(decoded)) {
                        if (out.length() > 0) {
                            pendingSpace = true;
                        }
                    } else {
                        if (pendingSpace) {
                            appendPendingSpace(out);
                            pendingSpace = false;
                        }
                        out.append(decoded);
                    }
                    i += consumed;
                    continue;
                }
            }
            if (c == '\n') {
                appendBreak(out);
                pendingSpace = false;
                i++;
            } else if (Character.isWhitespace(c)) {
                if (out.length() > 0) {
                    pendingSpace = true;
                }
                i++;
            } else {
                int runEnd = i + 1;
                while (runEnd < len) {
                    char ch = html.charAt(runEnd);
                    if (ch == '<' || ch == '&' || Character.isWhitespace(ch)) {
                        break;
                    }
                    runEnd++;
                }
                if (pendingSpace) {
                    appendPendingSpace(out);
                    pendingSpace = false;
                }
                out.append(html, i, runEnd);
                i = runEnd;
            }
        }
        return TextBuffers.finishBuilder(out);
    }

    /**
     * 删除 script/style 内容及所有 HTML 标签，仅保留文本并 trim 首尾 ASCII 空白。
     *
     * @param html HTML 字符串，可为 null
     * @return 去标签文本；null/空串原样返回
     */
    public static String stripTags(String html) {
        if (html == null || html.isEmpty()) {
            return html;
        }
        if (html.indexOf('<') < 0) {
            return trimAscii(html);
        }
        int len = html.length();
        StringBuilder out = TextBuffers.borrowBuilder();
        out.ensureCapacity(Math.min(len, 4096));
        boolean noMoreTags = false;
        int i = 0;
        while (i < len) {
            char c = html.charAt(i);
            if (c == '<' && !noMoreTags) {
                if (HtmlScanner.startsWithIgnoreCase(html, i, "<!--")) {
                    int end = html.indexOf("-->", i + 4);
                    if (end < 0) {
                        i += 4;
                        continue;
                    }
                    i = end + 3;
                    continue;
                }
                if (i + 1 < len && (html.charAt(i + 1) == '!' || html.charAt(i + 1) == '?')) {
                    int end = HtmlScanner.findTagEnd(html, i);
                    if (end < 0) {
                        break;
                    }
                    i = end + 1;
                    continue;
                }
                int tagEnd = HtmlScanner.findTagEnd(html, i);
                if (tagEnd < 0) {
                    noMoreTags = true;
                } else {
                    if (!HtmlScanner.isClosingTag(html, i)) {
                        int nameStart = HtmlScanner.tagNameStart(html, i, tagEnd);
                        int nameEnd = HtmlScanner.tagNameEnd(html, nameStart, tagEnd);
                        boolean script = HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "script");
                        boolean style = !script && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "style");
                        if (script || style) {
                            int end = HtmlScanner.findRawTextClosingTagEnd(html, tagEnd + 1,
                                    script ? "script" : "style");
                            i = end < 0 ? len : end + 1;
                            continue;
                        }
                    }
                    i = tagEnd + 1;
                    continue;
                }
            }
            if (c == '<') {
                out.append('<');
                i++;
                continue;
            }
            int next = html.indexOf('<', i);
            if (next < 0) {
                next = len;
            }
            out.append(html, i, next);
            i = next;
        }
        int start = 0;
        int end = out.length();
        while (start < end && out.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && out.charAt(end - 1) <= ' ') {
            end--;
        }
        String result;
        if (start == 0 && end == out.length()) {
            result = TextBuffers.finishBuilder(out);
        } else {
            result = out.substring(start, end);
            TextBuffers.releaseBuilder(out);
        }
        return result;
    }

    /**
     * 保留从第一个 '&lt;' 到最后一个 '&gt;' 的区间（文档语义为标签及内部内容）。
     *
     * @param html 源字符串，可为 null
     * @return 标签区间；无标签范围时返回原字符串
     */
    public static String extractTaggedRange(String html) {
        if (html == null || html.isEmpty()) {
            return html;
        }
        int first = html.indexOf('<');
        int last = html.lastIndexOf('>');
        if (first < 0 || last < first) {
            return html;
        }
        if (first == 0 && last == html.length() - 1) {
            return html;
        }
        return html.substring(first, last + 1);
    }

    private static String normalizePlainText(String str) {
        if (isAlreadyNormalizedPlainText(str)) {
            return str;
        }
        int len = str.length();
        StringBuilder out = TextBuffers.borrowBuilder();
        out.ensureCapacity(Math.min(len, 4096));
        boolean pendingSpace = false;
        for (int i = 0; i < len; i++) {
            char c = str.charAt(i);
            if (c == '\n') {
                appendBreak(out);
                pendingSpace = false;
            } else if (Character.isWhitespace(c)) {
                if (out.length() > 0) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    appendPendingSpace(out);
                    pendingSpace = false;
                }
                out.append(c);
            }
        }
        return TextBuffers.finishBuilder(out);
    }

    private static boolean isAlreadyNormalizedPlainText(String str) {
        int len = str.length();
        if (Character.isWhitespace(str.charAt(0)) || Character.isWhitespace(str.charAt(len - 1))) {
            return false;
        }
        boolean previousWhitespace = false;
        for (int i = 0; i < len; i++) {
            char c = str.charAt(i);
            if (Character.isWhitespace(c)) {
                if (c != ' ' && c != '\n') {
                    return false;
                }
                if (previousWhitespace) {
                    return false;
                }
                previousWhitespace = true;
            } else {
                previousWhitespace = false;
            }
        }
        return true;
    }

    private static void appendBreak(StringBuilder out) {
        while (out.length() > 0 && out.charAt(out.length() - 1) == ' ') {
            out.setLength(out.length() - 1);
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
            out.append('\n');
        }
    }

    private static void appendPendingSpace(StringBuilder out) {
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
            out.append(' ');
        }
    }

    private static String trimAscii(String str) {
        int start = 0;
        int end = str.length();
        while (start < end && str.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && str.charAt(end - 1) <= ' ') {
            end--;
        }
        if (start == 0 && end == str.length()) {
            return str;
        }
        return str.substring(start, end);
    }

    /**
     * 返回 (consumed &lt;&lt; 16) | decodedChar；无法识别返回 -1。
     */
    private static int decodeEntity(String html, int index) {
        int next = index + 1;
        if (next >= html.length()) {
            return -1;
        }
        switch (html.charAt(next)) {
            case 'n':
                if (html.startsWith("&nbsp;", index)) {
                    return (6 << 16) | ' ';
                }
                break;
            case 'a':
                if (html.startsWith("&amp;", index)) {
                    return (5 << 16) | '&';
                }
                break;
            case 'l':
                if (html.startsWith("&lt;", index)) {
                    return (4 << 16) | '<';
                }
                break;
            case 'g':
                if (html.startsWith("&gt;", index)) {
                    return (4 << 16) | '>';
                }
                break;
            case 'q':
                if (html.startsWith("&quot;", index)) {
                    return (6 << 16) | '"';
                }
                break;
            case '#':
                if (html.startsWith("&#39;", index)) {
                    return (5 << 16) | '\'';
                }
                break;
            default:
                break;
        }
        return -1;
    }
}
