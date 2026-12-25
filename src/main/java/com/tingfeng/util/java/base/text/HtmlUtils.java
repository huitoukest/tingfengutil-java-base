package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.text.html.HtmlEscaper;
import com.tingfeng.util.java.base.text.html.HtmlTagNormalizer;
import com.tingfeng.util.java.base.text.html.HtmlTextExtractor;
import com.tingfeng.util.java.base.text.html.HtmlTruncator;
import com.tingfeng.util.java.base.text.html.HtmlUrlRewriter;
import com.tingfeng.util.java.base.text.html.UrlFilter;
import com.tingfeng.util.java.base.text.html.WapContentFilter;

/**
 * HTML 处理工具静态入口，具体实现分散在 {@code com.tingfeng.util.java.base.text.html}。
 *
 * <p>所有方法对 {@code null} 输入原样返回 {@code null}，对空字符串返回原字符串；
 * HTML 扫描基于轻量状态机而非正则，不依赖第三方 HTML 解析库。</p>
 */
public final class HtmlUtils {

    private HtmlUtils() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 展示用 HTML 转义。
     *
     * <p>转换规则：空格转 {@code &nbsp;}、换行转 {@code <br>}、忽略 {@code \r}、
     * {@code '} 转 {@code &#39;}、{@code <} 转 {@code &lt;}、{@code >} 转 {@code &gt;}、
     * {@code &} 转 {@code &amp;}、{@code "} 转 {@code &#34;}、{@code \} 转 {@code &#92;}。
     * 若字符串不包含需要转义的字符，直接返回原字符串引用。</p>
     *
     * @param str 需要转义的字符串，可为 null
     * @return 转义后的字符串；null 输入返回 null
     */
    public static String escapeHtml(String str) {
        return HtmlEscaper.escapeDisplay(str);
    }

    /**
     * 移除文本中 {@code http(s)://} 或 {@code www.} 开头的 URL 片段。
     *
     * @param str 原始文本，可为 null
     * @return 移除 URL 后的文本；无 URL 时返回原字符串
     */
    public static String removeURL(String str) {
        return UrlFilter.removeUrls(str);
    }

    /**
     * WAP 页面非法字符检查与替换。
     *
     * <p>移除指定 span/strong 标签，将 {@code $}、{@code &}、{@code <}、{@code >}
     * 替换为对应全角字符，并将 {@code &amp;} 替换为全角 {@code ＆}。</p>
     *
     * @param str 原始文本，可为 null
     * @return 清洗后的文本
     */
    public static String replaceWapStr(String str) {
        return WapContentFilter.filter(str);
    }

    /**
     * 移除 HTML 标签并转换为可读纯文本。
     *
     * <p>处理规则：移除标签与 script/style 内容；{@code <br>} 转为换行；
     * 解码常见实体（{@code &nbsp; &amp; &lt; &gt; &quot; &#39;}）；
     * 压缩连续空白并去除首尾空白。</p>
     *
     * @param str HTML 字符串，可为 null
     * @return 纯文本
     */
    public static String getStringByRemoveHtmlLabel(String str) {
        return HtmlTextExtractor.toPlainText(str);
    }

    /**
     * 保留从第一个 {@code <} 到最后一个 {@code >} 之间的区间内容。
     *
     * <p>例如 {@code "Hello<div>World</div>Test"} 返回 {@code "<div>World</div>"}。
     * 若不存在成对标签范围则返回原字符串。</p>
     *
     * @param str 源字符串，可为 null
     * @return 标签区间内容
     */
    public static String getInnerHTMLLabelAndString(String str) {
        return HtmlTextExtractor.extractTaggedRange(str);
    }

    /**
     * 将指定标签的自闭合写法转换为完整标签。
     *
     * <p>例如 {@code "<div class=\"a\"/>"} 与标签名 {@code "div"} 转为
     * {@code "<div class=\"a\"></div>"}；标签名大小写不敏感。</p>
     *
     * @param str HTML 字符串，可为 null
     * @param pt  标签名，如 {@code "table"}，可为 null
     * @return 规范化后的 HTML；参数为空时返回原字符串
     */
    public static String formatToFullHtmlLabel(String str, String pt) {
        return HtmlTagNormalizer.normalizeSelfClosing(str, pt);
    }

    /**
     * 按可见文本长度截断 HTML，并尽量保持标签结构完整。
     *
     * <p>标签本身不占用可见长度；截断后按栈逆序补全未闭合标签；{@code <br>} 等
     * void 标签不入栈；实体与代理对按一个可见字符计数；超出时追加 {@code tail}。</p>
     *
     * @param str  原始 HTML，可为 null
     * @param len  允许保留的可见文本长度；&lt;= 0 时返回原字符串
     * @param tail 截断后追加的后缀，可为 null
     * @return 截断并闭合标签后的 HTML
     */
    public static String getHtmlSubString(String str, int len, String tail) {
        return HtmlTruncator.truncate(str, len, tail);
    }

    /**
     * 将 HTML 属性（src/href/url）中的相对 URL 改写为带前缀的绝对 URL。
     *
     * <p>已包含协议（如 http/https/mailto/data）、协议相对 {@code //}、
     * 锚点/查询起始值及首尾含空白的值保持原样。</p>
     *
     * @param prefix URL 前缀，如 {@code "http://example.com"}，可为 null/空
     * @param s      HTML 字符串，可为 null
     * @return 改写后的 HTML；无变更时返回原字符串
     */
    public static String transUrl(String prefix, String s) {
        return HtmlUrlRewriter.rewrite(prefix, s);
    }

    /**
     * 删除 script/style 内容及所有 HTML 标签，仅保留文本并 trim 首尾 ASCII 空白。
     *
     * @param htmlStr HTML 字符串，可为 null
     * @return 去除标签后的文本
     */
    public static String delHTMLTag(String htmlStr) {
        return HtmlTextExtractor.stripTags(htmlStr);
    }
}
