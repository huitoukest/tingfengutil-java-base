package com.tingfeng.util.java.base.lang;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 对象判空的包级私有实现。
 *
 * 判空规则：
 * - null 视为空；
 * - CharSequence 长度为 0 视为空，开启 isTrim 时所有字符都小于等于空格（即 String.trim() 后为空）视为空；
 * - Collection 无元素视为空；
 * - Map 无键值对视为空；
 * - 数组长度为 0 视为空（包括全部基本类型数组）；
 * - Optional 不含值视为空；
 * - 其他非 null 对象视为非空。
 *
 * 递归模式用于判断容器内所有元素是否都为空：Collection 与数组检查元素，
 * Map 按历史行为仅检查 key；基本类型数组元素不可能是空对象，因此只有长度为 0 时为空。
 */
final class EmptyOps {

    private EmptyOps() {

    }

    /**
     * 判断对象是否为空。
     *
     * @param obj       待检查对象
     * @param recursive 是否递归检查容器内的元素
     * @param isTrim    判断 CharSequence 时是否按 String.trim() 语义忽略空白
     * @return 对象为空返回 true，否则返回 false
     */
    static boolean isEmpty(Object obj, boolean recursive, boolean isTrim) {
        if (null == obj) {
            return true;
        }
        if (obj instanceof CharSequence) {
            return isCharSequenceEmpty((CharSequence) obj, isTrim);
        }
        if (obj instanceof Collection) {
            return isCollectionEmpty((Collection<?>) obj, recursive, isTrim);
        }
        if (obj instanceof Map) {
            return isMapEmpty((Map<?, ?>) obj, recursive, isTrim);
        }
        if (obj instanceof Optional) {
            return isOptionalEmpty((Optional<?>) obj, recursive, isTrim);
        }
        if (obj.getClass().isArray()) {
            return isArrayEmpty(obj, recursive, isTrim);
        }
        return false;
    }

    /**
     * 判断 CharSequence 是否为空。
     * 开启 isTrim 时与 String.trim() 语义保持一致：所有字符都小于等于空格时视为空。
     */
    private static boolean isCharSequenceEmpty(CharSequence value, boolean isTrim) {
        int length = value.length();
        if (!isTrim) {
            return length == 0;
        }
        for (int i = 0; i < length; i++) {
            if (value.charAt(i) > ' ') {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断 Collection 是否为空。
     */
    private static boolean isCollectionEmpty(Collection<?> value, boolean recursive, boolean isTrim) {
        if (value.isEmpty()) {
            return true;
        }
        if (!recursive) {
            return false;
        }
        for (Object element : value) {
            if (!isEmpty(element, recursive, isTrim)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断 Map 是否为空。
     * 历史行为：递归模式下仅检查 key，不检查 value。
     */
    private static boolean isMapEmpty(Map<?, ?> value, boolean recursive, boolean isTrim) {
        if (value.isEmpty()) {
            return true;
        }
        if (!recursive) {
            return false;
        }
        for (Object key : value.keySet()) {
            if (!isEmpty(key, recursive, isTrim)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断 Optional 是否为空。
     */
    private static boolean isOptionalEmpty(Optional<?> value, boolean recursive, boolean isTrim) {
        if (!value.isPresent()) {
            return true;
        }
        return recursive && isEmpty(value.get(), recursive, isTrim);
    }

    /**
     * 判断数组是否为空。
     * 基本类型数组只有长度为 0 时才为空，递归模式不需要装箱遍历元素。
     */
    private static boolean isArrayEmpty(Object array, boolean recursive, boolean isTrim) {
        if (array instanceof Object[]) {
            Object[] objects = (Object[]) array;
            if (objects.length == 0) {
                return true;
            }
            if (!recursive) {
                return false;
            }
            for (Object element : objects) {
                if (!isEmpty(element, recursive, isTrim)) {
                    return false;
                }
            }
            return true;
        }
        if (array instanceof int[]) {
            return ((int[]) array).length == 0;
        }
        if (array instanceof long[]) {
            return ((long[]) array).length == 0;
        }
        if (array instanceof double[]) {
            return ((double[]) array).length == 0;
        }
        if (array instanceof float[]) {
            return ((float[]) array).length == 0;
        }
        if (array instanceof short[]) {
            return ((short[]) array).length == 0;
        }
        if (array instanceof byte[]) {
            return ((byte[]) array).length == 0;
        }
        if (array instanceof char[]) {
            return ((char[]) array).length == 0;
        }
        if (array instanceof boolean[]) {
            return ((boolean[]) array).length == 0;
        }
        return false;
    }
}
