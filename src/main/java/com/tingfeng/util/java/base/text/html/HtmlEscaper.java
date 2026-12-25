package com.tingfeng.util.java.base.text.html;

/**
 * HTML 转义实现。保留展示用转义语义：
 * 空格-&gt;&amp;nbsp;、换行-&gt;&lt;br&gt;、回车忽略、单引号-&gt;&amp;#39;、
 * &lt;-&gt;&amp;lt;、&gt;-&gt;&amp;gt;、&amp;-&gt;&amp;amp;、双引号-&gt;&amp;#34;、反斜杠-&gt;&amp;#92;。
 *
 * <p>使用 128 项字符替换表 + 有界线程本地 char[] 容量池 + 批量复制（参考 Guava/OWASP）：
 * 无特殊字符时直接返回原串；普通片段通过 {@link String#getChars} 批量复制，
 * 替换片段通过 {@link System#arraycopy} 追加；超过 16K 容量的缓冲区归还时直接丢弃，
 * 避免大文本长期占用线程内存。</p>
 */
public final class HtmlEscaper {

    private static final int POOL_INITIAL_CAPACITY = 512;
    private static final int POOL_MAX_CAPACITY = 16 * 1024;
    private static final char[][] REPLACEMENTS = new char[128][];

    static {
        REPLACEMENTS[' '] = "&nbsp;".toCharArray();
        REPLACEMENTS['\n'] = "<br>".toCharArray();
        REPLACEMENTS['\r'] = new char[0];
        REPLACEMENTS['\''] = "&#39;".toCharArray();
        REPLACEMENTS['<'] = "&lt;".toCharArray();
        REPLACEMENTS['>'] = "&gt;".toCharArray();
        REPLACEMENTS['&'] = "&amp;".toCharArray();
        REPLACEMENTS['"'] = "&#34;".toCharArray();
        REPLACEMENTS['\\'] = "&#92;".toCharArray();
    }

    private static final ThreadLocal<char[]> ESCAPE_BUFFER = new ThreadLocal<char[]>() {
        @Override
        protected char[] initialValue() {
            return new char[POOL_INITIAL_CAPACITY];
        }
    };

    private HtmlEscaper() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 展示用 HTML 转义：空格转 {@code &nbsp;}、换行转 {@code <br>}、忽略回车、
     * 单引号/双引号/尖括号/和号/反斜杠转对应实体；无特殊字符时直接返回原字符串。
     *
     * @param str 待转义字符串，可为 null
     * @return 转义结果；null 或空串原样返回
     */
    public static String escapeDisplay(String str) {
        if (str == null || str.isEmpty()) {
            return str;
        }
        int len = str.length();
        int first = 0;
        while (first < len) {
            char c = str.charAt(first);
            if (c < 128 && REPLACEMENTS[c] != null) {
                break;
            }
            first++;
        }
        if (first == len) {
            return str;
        }

        char[] dest = ESCAPE_BUFFER.get();
        int destSize = dest.length;
        int destIndex = 0;
        int lastEscape = 0;
        for (int index = first; index < len; index++) {
            char c = str.charAt(index);
            char[] replacement = c < 128 ? REPLACEMENTS[c] : null;
            if (replacement == null) {
                continue;
            }
            int charsSkipped = index - lastEscape;
            int sizeNeeded = destIndex + charsSkipped + replacement.length;
            if (destSize < sizeNeeded) {
                long newSizeLong = (long) sizeNeeded + 2L * (len - index);
                if (newSizeLong > Integer.MAX_VALUE - 8) {
                    throw new OutOfMemoryError("Escaped string too large");
                }
                char[] grown = new char[(int) newSizeLong];
                System.arraycopy(dest, 0, grown, 0, destIndex);
                dest = grown;
                destSize = grown.length;
            }
            if (charsSkipped > 0) {
                str.getChars(lastEscape, index, dest, destIndex);
                destIndex += charsSkipped;
            }
            if (replacement.length > 0) {
                System.arraycopy(replacement, 0, dest, destIndex, replacement.length);
                destIndex += replacement.length;
            }
            lastEscape = index + 1;
        }
        int charsLeft = len - lastEscape;
        if (charsLeft > 0) {
            int sizeNeeded = destIndex + charsLeft;
            if (destSize < sizeNeeded) {
                char[] grown = new char[sizeNeeded];
                System.arraycopy(dest, 0, grown, 0, destIndex);
                dest = grown;
            }
            str.getChars(lastEscape, len, dest, destIndex);
            destIndex = sizeNeeded;
        }
        String result = new String(dest, 0, destIndex);
        releaseBuffer(dest);
        return result;
    }

    private static void releaseBuffer(char[] buffer) {
        if (buffer == null || buffer.length > POOL_MAX_CAPACITY) {
            return;
        }
        if (ESCAPE_BUFFER.get() != buffer) {
            ESCAPE_BUFFER.set(buffer);
        }
    }
}
