package com.tingfeng.util.java.base.text.template;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 模板解析器：唯一的一套占位符解析规则，按从左到右匹配开始/结束标记。
 *
 * <p>编译期同时完成唯一参数去重：重复出现的同名占位符只对应一个参数下标，
 * 渲染时每个唯一参数只做一次 Map 查找和字符串转换。</p>
 */
final class TemplateParser {

    static final String DEFAULT_START_FLAG = "${";
    static final String DEFAULT_END_FLAG = "}";

    private TemplateParser() {
    }

    static String normalizeStartFlag(String startFlag) {
        return startFlag == null || startFlag.isEmpty() ? DEFAULT_START_FLAG : startFlag;
    }

    static String normalizeEndFlag(String endFlag) {
        return endFlag == null || endFlag.isEmpty() ? DEFAULT_END_FLAG : endFlag;
    }

    /**
     * 解析模板为不可变编译结构；同一模板只使用这一套解析规则。
     *
     * @param content       模板内容，不能为 null
     * @param startFlag     开始标记；null/空串使用默认值
     * @param endFlag       结束标记；null/空串使用默认值
     * @param allowedParams 允许参数集合，null 表示全部非空占位符
     * @return 编译后的 StringTemplate
     */
    static StringTemplate parse(String content, String startFlag, String endFlag, Set<String> allowedParams) {
        Objects.requireNonNull(content, "content");
        String start = normalizeStartFlag(startFlag);
        String end = normalizeEndFlag(endFlag);

        List<String> literals = new ArrayList<>();
        List<String> uniqueKeys = new ArrayList<>();
        List<String> placeholders = new ArrayList<>();
        List<Integer> paramIndices = new ArrayList<>();
        Map<String, Integer> keyIndexMap = new HashMap<>();

        int len = content.length();
        int cursor = 0;
        int literalStart = 0;
        while (cursor < len) {
            int startIndex = content.indexOf(start, cursor);
            if (startIndex < 0) {
                break;
            }
            int keyStart = startIndex + start.length();
            int endIndex = content.indexOf(end, keyStart);
            if (endIndex < 0) {
                break;
            }
            String key = content.substring(keyStart, endIndex);
            boolean recognized = key.length() > 0 && (allowedParams == null || allowedParams.contains(key));
            if (!recognized) {
                cursor = endIndex + end.length();
                continue;
            }
            literals.add(content.substring(literalStart, startIndex));
            Integer index = keyIndexMap.get(key);
            if (index == null) {
                index = uniqueKeys.size();
                keyIndexMap.put(key, index);
                uniqueKeys.add(key);
                placeholders.add(content.substring(startIndex, endIndex + end.length()));
            }
            paramIndices.add(index);
            literalStart = endIndex + end.length();
            cursor = literalStart;
        }
        literals.add(content.substring(literalStart));
        int[] indices = new int[paramIndices.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = paramIndices.get(i);
        }
        return new StringTemplate(content,
                literals.toArray(new String[0]),
                indices,
                uniqueKeys.toArray(new String[0]),
                placeholders.toArray(new String[0]));
    }
}
