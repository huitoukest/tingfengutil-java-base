package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.text.template.StringTemplate;
import com.tingfeng.util.java.base.text.template.TemplateCache;

import java.util.Map;
import java.util.Set;

/**
 * 字符串模板工具静态入口。
 *
 * <p>默认占位符为 <code>${name}</code>，支持自定义开始/结束标记；模板编译结果
 * {@link StringTemplate} 不可变、线程安全，可重复渲染。占位符缺失或对应值为
 * {@code null} 时保留原始占位符文本，不抛异常。</p>
 *
 * <p>重复使用的模板应优先调用 {@link #compile} 并持有 {@link StringTemplate}；
 * 一次性 {@link #render(String, Map)} / {@link #render(String, String, String, Map)}
 * 走有界编译缓存（最多 256 条、单模板 16K 字符以内），避免重复解析同一模板。
 * 具体解析与渲染实现位于 {@code com.tingfeng.util.java.base.text.template}。</p>
 */
public final class StringTemplateUtils {

    private StringTemplateUtils() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * 使用默认 <code>${...}</code> 标记编译模板。
     *
     * @param content 模板内容，不能为 null
     * @return 不可变预编译模板
     */
    public static StringTemplate compile(String content) {
        return StringTemplate.compile(content);
    }

    /**
     * 使用自定义开始/结束标记编译模板。
     *
     * @param startFlag 开始标记；null 或空串使用默认 <code>${</code>
     * @param endFlag   结束标记；null 或空串使用默认 <code>}</code>
     * @param content   模板内容，不能为 null
     * @return 不可变预编译模板
     */
    public static StringTemplate compile(String startFlag, String endFlag, String content) {
        return StringTemplate.compile(startFlag, endFlag, content);
    }

    /**
     * 使用自定义标记和允许参数集合编译模板。
     *
     * <p>不在 {@code allowedParams} 中的占位符按普通文本保留；{@code allowedParams}
     * 为 null 时识别全部非空占位符。</p>
     *
     * @param startFlag     开始标记；null 或空串使用默认值
     * @param endFlag       结束标记；null 或空串使用默认值
     * @param content       模板内容，不能为 null
     * @param allowedParams 允许替换的参数名集合，可为 null
     * @return 不可变预编译模板
     */
    public static StringTemplate compile(String startFlag, String endFlag, String content,
                                         Set<String> allowedParams) {
        return StringTemplate.compile(startFlag, endFlag, content, allowedParams);
    }

    /**
     * 一次性渲染入口，默认使用 <code>${...}</code> 占位符；重复模板命中有界编译缓存。
     *
     * @param content    模板内容，paramsData 非空时不能为 null
     * @param paramsData 参数值；为 null 或空 Map 时原样返回 content
     * @return 渲染结果
     */
    public static String render(String content, Map<String, ?> paramsData) {
        if (paramsData == null || paramsData.isEmpty()) {
            return content;
        }
        return TemplateCache.getOrCompile(null, null, content).render(paramsData);
    }

    /**
     * 一次性渲染入口，使用自定义占位符标记；重复模板命中有界编译缓存。
     *
     * @param startFlag  开始标记；null 或空串使用默认值
     * @param endFlag    结束标记；null 或空串使用默认值
     * @param content    模板内容，paramsData 非空时不能为 null
     * @param paramsData 参数值；为 null 或空 Map 时原样返回 content
     * @return 渲染结果
     */
    public static String render(String startFlag, String endFlag, String content, Map<String, ?> paramsData) {
        if (paramsData == null || paramsData.isEmpty()) {
            return content;
        }
        return TemplateCache.getOrCompile(startFlag, endFlag, content).render(paramsData);
    }

    /**
     * 使用指定参数名集合渲染；不在参数集合中的占位符保持原样。
     *
     * @param startFlag  开始标记；null 或空串使用默认值
     * @param endFlag    结束标记；null 或空串使用默认值
     * @param content    模板内容
     * @param params     允许替换的参数名集合，可为 null 表示不限制
     * @param paramsData 参数值；为 null 时原样返回 content
     * @return 渲染结果
     */
    public static String replace(String startFlag, String endFlag, String content,
                                 Set<String> params, Map<String, ?> paramsData) {
        if (paramsData == null) {
            return content;
        }
        return StringTemplate.compile(startFlag, endFlag, content, params).render(paramsData);
    }

    /**
     * 使用参数 Map 的 keySet 作为允许替换参数集合的一次性替换；重复模板命中有界编译缓存。
     *
     * @param content    模板内容
     * @param paramsData 参数值；为 null 或空 Map 时原样返回 content
     * @return 渲染结果
     */
    public static String replace(String content, Map<String, ?> paramsData) {
        if (paramsData == null || paramsData.isEmpty()) {
            return content;
        }
        return TemplateCache.getOrCompile(null, null, content).render(paramsData);
    }

    /**
     * 解析模板中所有占位符名称（去重、无序）。
     *
     * @param startFlag 开始标记；null 或空串使用默认值
     * @param endFlag   结束标记；null 或空串使用默认值
     * @param content   模板内容，不能为 null
     * @return 占位符名称集合
     */
    public static Set<String> parseParams(String startFlag, String endFlag, String content) {
        return StringTemplate.compile(startFlag, endFlag, content).placeholderNames();
    }
}
