package com.tingfeng.util.java.base.text.template;

import com.tingfeng.util.java.base.text.internal.TextBuffers;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 预编译、不可变的字符串模板，可安全地被多线程共享与重复渲染。
 *
 * <p>编译后保存为“字面量数组 + 参数下标数组 + 唯一参数表”。渲染时：
 * 每个唯一参数只查询一次 Map、转换一次字符串；输出复用有界容量池中的
 * StringBuilder；重复占位符直接按下标取已解析字符串。</p>
 */
public final class StringTemplate {

    private final String content;
    private final String[] literals;
    private final int[] paramIndices;
    private final String[] uniqueKeys;
    private final String[] placeholders;

    StringTemplate(String content, String[] literals, int[] paramIndices,
                   String[] uniqueKeys, String[] placeholders) {
        this.content = content;
        this.literals = literals;
        this.paramIndices = paramIndices;
        this.uniqueKeys = uniqueKeys;
        this.placeholders = placeholders;
    }

    /**
     * 使用默认 <code>${...}</code> 占位符编译模板。
     *
     * @param content 模板内容，不能为 null
     * @return 不可变预编译模板
     */
    public static StringTemplate compile(String content) {
        return compile(null, null, content, null);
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
        return compile(startFlag, endFlag, content, null);
    }

    /**
     * 使用自定义标记和允许参数集合编译模板；{@code allowedParams} 为 null 时识别全部占位符。
     *
     * @param startFlag     开始标记；null 或空串使用默认值
     * @param endFlag       结束标记；null 或空串使用默认值
     * @param content       模板内容，不能为 null
     * @param allowedParams 允许替换的参数名集合，可为 null
     * @return 不可变预编译模板
     */
    public static StringTemplate compile(String startFlag, String endFlag, String content,
                                         Set<String> allowedParams) {
        return TemplateParser.parse(content, startFlag, endFlag, allowedParams);
    }

    /**
     * 渲染模板：每个唯一参数只查询/转换一次，重复占位符复用结果；输出使用有界缓冲池。
     *
     * @param paramsData 参数值，可为 null 或空 Map；缺失或值为 null 时回退原占位符文本
     * @return 渲染结果
     */
    public String render(Map<String, ?> paramsData) {
        if (paramIndices.length == 0 || paramsData == null || paramsData.isEmpty()) {
            return content;
        }
        String[] resolved = new String[uniqueKeys.length];
        for (int i = 0; i < uniqueKeys.length; i++) {
            Object value = paramsData.get(uniqueKeys[i]);
            resolved[i] = value != null ? String.valueOf(value) : placeholders[i];
        }
        StringBuilder sb = TextBuffers.borrowBuilder();
        sb.ensureCapacity(content.length() + 32);
        for (int i = 0; i < paramIndices.length; i++) {
            sb.append(literals[i]).append(resolved[paramIndices[i]]);
        }
        sb.append(literals[paramIndices.length]);
        return TextBuffers.finishBuilder(sb);
    }

    /**
     * 返回编译时使用的原始模板内容。
     *
     * @return 原始模板字符串
     */
    public String source() {
        return content;
    }

    /**
     * 模板是否包含被识别的占位符。
     *
     * @return 存在占位符返回 true
     */
    public boolean hasPlaceholders() {
        return paramIndices.length > 0;
    }

    /**
     * 返回模板中所有被识别的占位符名称（去重后的不可变集合）。
     *
     * @return 占位符名称集合
     */
    public Set<String> placeholderNames() {
        if (uniqueKeys.length == 0) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>(uniqueKeys.length * 2);
        Collections.addAll(result, uniqueKeys);
        return Collections.unmodifiableSet(result);
    }
}
