package com.tingfeng.util.java.base.text.html;

import com.tingfeng.util.java.base.text.internal.TextBuffers;

import java.util.Locale;

/**
 * 将指定标签的 HTML 自闭合写法 &lt;tag .../&gt; 规范化为 &lt;tag ...&gt;&lt;/tag&gt;。
 */
public final class HtmlTagNormalizer {

    private HtmlTagNormalizer() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 将指定标签的自闭合写法 {@code <tag .../>} 规范化为 {@code <tag ...></tag>}。
     *
     * @param html    HTML 字符串，可为 null
     * @param tagName 目标标签名（大小写不敏感），可为 null/空
     * @return 规范化后的 HTML；无变更或参数为空时返回原字符串
     */
    public static String normalizeSelfClosing(String html, String tagName) {
        if (html == null || tagName == null || html.isEmpty() || tagName.isEmpty()) {
            return html;
        }
        String lowerTarget = tagName.toLowerCase(Locale.ROOT);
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
            int nameStart = HtmlScanner.tagNameStart(html, i, tagEnd);
            int nameEnd = HtmlScanner.tagNameEnd(html, nameStart, tagEnd);
            boolean closing = HtmlScanner.isClosingTag(html, i);
            if (!closing && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, lowerTarget)
                    && HtmlScanner.isSelfClosingTag(html, i, tagEnd)) {
                int slash = tagEnd - 1;
                while (slash > i && Character.isWhitespace(html.charAt(slash))) {
                    slash--;
                }
                if (slash > i && html.charAt(slash) == '/') {
                    if (out == null) {
                        out = TextBuffers.borrowBuilder();
                        out.ensureCapacity(Math.min(n + 16, 4096));
                    }
                    out.append(html, lastCopy, i);
                    int contentEnd = slash;
                    while (contentEnd > i && Character.isWhitespace(html.charAt(contentEnd - 1))) {
                        contentEnd--;
                    }
                    out.append(html, i, contentEnd);
                    out.append("></");
                    out.append(html, nameStart, nameEnd);
                    out.append('>');
                    lastCopy = tagEnd + 1;
                    i = tagEnd + 1;
                    continue;
                }
            }
            boolean script = !closing && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "script");
            boolean style = !closing && !script
                    && HtmlScanner.regionEqualsIgnoreCase(html, nameStart, nameEnd, "style");
            if (script || style) {
                int end = HtmlScanner.findRawTextClosingTagEnd(html, tagEnd + 1,
                        script ? "script" : "style");
                i = end < 0 ? n : end + 1;
                continue;
            }
            i = tagEnd + 1;
        }
        if (out == null) {
            return html;
        }
        out.append(html, lastCopy, n);
        return TextBuffers.finishBuilder(out);
    }
}
