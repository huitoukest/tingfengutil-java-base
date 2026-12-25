package com.tingfeng.util.java.base.text.html;

/**
 * 极简 HTML 文本/标签扫描辅助。不是完整 HTML 解析器，仅提供所有 HTML 工具共用的
 * 标签边界、标签名、void 元素、原始文本区间等基础能力。
 *
 * <p>提供基于输入区间的标签名比较接口，避免为每个标签生成 substring / toLowerCase。</p>
 */
final class HtmlScanner {

    private HtmlScanner() {
    }

    /**
     * 从 '<' 位置查找对应 '>'，处理引号内的 '>'。
     *
     * @return '>' 下标；找不到返回 -1
     */
    static int findTagEnd(String s, int tagStart) {
        boolean singleQuoted = false;
        boolean doubleQuoted = false;
        char previousNonWhitespace = 0;
        int fallbackGreater = -1;
        int len = s.length();
        for (int i = tagStart + 1; i < len; i++) {
            char c = s.charAt(i);
            if (singleQuoted) {
                if (c == '\'') {
                    singleQuoted = false;
                } else if (c == '>' && fallbackGreater < 0) {
                    fallbackGreater = i;
                }
            } else if (doubleQuoted) {
                if (c == '"') {
                    doubleQuoted = false;
                } else if (c == '>' && fallbackGreater < 0) {
                    fallbackGreater = i;
                }
            } else if ((c == '\'' || c == '"') && previousNonWhitespace == '=') {
                // 仅在属性赋值后的引号才视为定界引号，避免把 title=it's 中的单引号误判为引号区间
                if (c == '\'') {
                    singleQuoted = true;
                } else {
                    doubleQuoted = true;
                }
            } else if (c == '>') {
                return i;
            }
            if (!Character.isWhitespace(c)) {
                previousNonWhitespace = c;
            }
        }
        // 未闭合引号时退回第一个遇到的 '>'，避免畸形输入下每个 '<' 都重扫到串尾
        return singleQuoted || doubleQuoted ? fallbackGreater : -1;
    }

    static boolean isClosingTag(String s, int tagStart) {
        return tagStart + 1 < s.length() && s.charAt(tagStart + 1) == '/';
    }

    /**
     * 标签名起始位置（跳过 '<'、可选的 '/' 和空白）。
     */
    static int tagNameStart(String s, int tagStart, int tagEnd) {
        int i = tagStart + 1;
        if (i < tagEnd && s.charAt(i) == '/') {
            i++;
        }
        while (i < tagEnd && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    /**
     * 标签名结束位置（不含空格、'/'、'>'）。
     */
    static int tagNameEnd(String s, int nameStart, int tagEnd) {
        int i = nameStart;
        while (i < tagEnd) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '/' || c == '>') {
                break;
            }
            i++;
        }
        return i;
    }

    static boolean regionEqualsIgnoreCase(String s, int start, int end, String lowerTarget) {
        int length = end - start;
        if (length != lowerTarget.length()) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char c = s.charAt(start + i);
            if (c < 128) {
                if (c >= 'A' && c <= 'Z') {
                    c = (char) (c + 32);
                }
            } else {
                c = Character.toLowerCase(c);
            }
            if (c != lowerTarget.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    static boolean regionsEqualIgnoreCase(String s, int start1, int end1, int start2, int end2) {
        int length = end1 - start1;
        if (length != end2 - start2) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char a = s.charAt(start1 + i);
            char b = s.charAt(start2 + i);
            if (a < 128) {
                if (a >= 'A' && a <= 'Z') {
                    a = (char) (a + 32);
                }
            } else {
                a = Character.toLowerCase(a);
            }
            if (b < 128) {
                if (b >= 'A' && b <= 'Z') {
                    b = (char) (b + 32);
                }
            } else {
                b = Character.toLowerCase(b);
            }
            if (a != b) {
                return false;
            }
        }
        return true;
    }

    static boolean isVoidElement(String s, int nameStart, int nameEnd) {
        switch (nameEnd - nameStart) {
            case 2:
                return regionEqualsIgnoreCase(s, nameStart, nameEnd, "br")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "hr");
            case 3:
                return regionEqualsIgnoreCase(s, nameStart, nameEnd, "col")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "img")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "wbr");
            case 4:
                return regionEqualsIgnoreCase(s, nameStart, nameEnd, "area")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "base")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "link")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "meta");
            case 5:
                return regionEqualsIgnoreCase(s, nameStart, nameEnd, "embed")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "input")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "param")
                        || regionEqualsIgnoreCase(s, nameStart, nameEnd, "track");
            case 6:
                return regionEqualsIgnoreCase(s, nameStart, nameEnd, "source");
            default:
                return false;
        }
    }

    static boolean isSelfClosingTag(String s, int tagStart, int tagEnd) {
        int i = tagEnd - 1;
        while (i > tagStart && Character.isWhitespace(s.charAt(i))) {
            i--;
        }
        return i > tagStart && s.charAt(i) == '/';
    }

    static boolean startsWithIgnoreCase(String s, int offset, String lowerCaseTarget) {
        int targetLen = lowerCaseTarget.length();
        if (offset < 0 || offset + targetLen > s.length()) {
            return false;
        }
        for (int i = 0; i < targetLen; i++) {
            char c = s.charAt(offset + i);
            if (c < 128) {
                if (c >= 'A' && c <= 'Z') {
                    c = (char) (c + ('a' - 'A'));
                }
            } else {
                c = Character.toLowerCase(c);
            }
            if (c != lowerCaseTarget.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 查找原始文本元素（script/style）对应结束标签的 '>' 下标。
     */
    static int findRawTextClosingTagEnd(String s, int from, String tagName) {
        String target = "</" + tagName;
        int len = s.length();
        int search = from;
        while (search < len) {
            int lt = s.indexOf('<', search);
            if (lt < 0) {
                return -1;
            }
            if (startsWithIgnoreCase(s, lt, target)) {
                int after = lt + target.length();
                if (after < len) {
                    char c = s.charAt(after);
                    if (Character.isWhitespace(c) || c == '>' || c == '/') {
                        return findTagEnd(s, lt);
                    }
                }
            }
            search = lt + 1;
        }
        return -1;
    }

    static int indexOfIgnoreCase(String s, String lowerTarget, int fromIndex) {
        int len = s.length();
        int targetLen = lowerTarget.length();
        if (targetLen == 0) {
            return Math.min(Math.max(fromIndex, 0), len);
        }
        int max = len - targetLen;
        for (int i = Math.max(fromIndex, 0); i <= max; i++) {
            if (startsWithIgnoreCase(s, i, lowerTarget)) {
                return i;
            }
        }
        return -1;
    }
}
