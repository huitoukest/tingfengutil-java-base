package com.tingfeng.util.java.base.lang;

import com.tingfeng.util.java.base.common.constant.ObjectType;
import com.tingfeng.util.java.base.lang.base.ConvertI;

import java.io.UnsupportedEncodingException;
import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * 通用对象工具门面。
 *
 * 全部方法委托至包级私有实现类，不对外暴露实现类型：
 * ObjectCompareOps（比较族）、ObjectCopyOps（拷贝族）、ObjectTypeOps（类型判断/判空/批量聚合/取值族）。
 * 判空与批量判断均为浅层语义，批量判断的空输入按空真值处理，具体规则见各方法注释。
 */
public class ObjectUtils {

    private ObjectUtils() {

    }

    /** 通过class获取对象的类型，同 {@link ObjectTypeOps#getObjectType(Class)} */
    public static ObjectType getObjectType(Class<?> cls) {
        return ObjectTypeOps.getObjectType(cls);
    }

    /** 通过className获取对象的类型，同 {@link ObjectTypeOps#getObjectType(String)} */
    public static ObjectType getObjectType(String className) {
        return ObjectTypeOps.getObjectType(className);
    }

    /** 通过属性来返回此属性的类型，同 {@link ObjectTypeOps#getObjectType(Field)} */
    public static ObjectType getObjectType(Field field) {
        return ObjectTypeOps.getObjectType(field);
    }

    /** 判断className对应的类型是否是基础数据类型，同 {@link ObjectTypeOps#isBaseTypeObject(String)} */
    public static boolean isBaseTypeObject(String clsName) {
        return ObjectTypeOps.isBaseTypeObject(clsName);
    }

    /** 判断field对应的类型是否是基础数据类型，同 {@link ObjectTypeOps#isBaseTypeObject(Field)} */
    public static boolean isBaseTypeObject(Field field) {
        return ObjectTypeOps.isBaseTypeObject(field);
    }

    /** 判断cls对应的类型是否是基础数据类型，同 {@link ObjectTypeOps#isBaseTypeObject(Class)} */
    public static boolean isBaseTypeObject(Class<?> cls) {
        return ObjectTypeOps.isBaseTypeObject(cls);
    }

    /** 把xml字符串反序列化为对象，同 {@link ObjectTypeOps#getObjectByXml(String)} */
    public static Object getObjectByXml(String xml) throws UnsupportedEncodingException {
        return ObjectTypeOps.getObjectByXml(xml);
    }

    /** 判断cls是否是布尔类型（boolean或Boolean），同 {@link ObjectTypeOps#isBoolean(Class)} */
    public static Boolean isBoolean(Class<?> cls) {
        return ObjectTypeOps.isBoolean(cls);
    }

    /** 如果cls是基础数据类型和包装类型则返回转换之后的值,否则返回原值，同 {@link ObjectTypeOps#getObject(Class, Object)} */
    public static <T> T getObject(Class<T> cls, Object obj) {
        return ObjectTypeOps.getObject(cls, obj);
    }

    /**
     * 判断参数列表中是否存在 null。
     *
     * 空输入（无参数或传入 null 数组）按空序列处理，返回 false。
     * 同 {@link ObjectTypeOps#isAnyNull(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 存在任意一个 null 返回 true，否则返回 false
     */
    public static boolean isAnyNull(Object... objs) {
        return ObjectTypeOps.isAnyNull(objs);
    }

    /**
     * 判断 Iterable 元素中是否存在 null。
     *
     * null 或空 Iterable 按空序列处理，返回 false。
     * 同 {@link ObjectTypeOps#isAnyNull(Iterable)}。
     *
     * @param values 待检查的 Iterable，可为 null
     * @return 存在任意一个 null 元素返回 true，否则返回 false
     */
    public static boolean isAnyNull(Iterable<?> values) {
        return ObjectTypeOps.isAnyNull(values);
    }

    /**
     * 判断参数列表中是否所有对象都为 null。
     *
     * 空输入（无参数或传入 null 数组）按空真值返回 true。
     * 同 {@link ObjectTypeOps#isAllNull(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 所有对象都为 null 返回 true，否则返回 false
     */
    public static boolean isAllNull(Object... objs) {
        return ObjectTypeOps.isAllNull(objs);
    }

    /**
     * 判断 Iterable 元素是否全部为 null。
     *
     * null 或空 Iterable 按空真值返回 true。
     * 同 {@link ObjectTypeOps#isAllNull(Iterable)}。
     *
     * @param values 待检查的 Iterable，可为 null
     * @return 所有元素都为 null 返回 true，否则返回 false
     */
    public static boolean isAllNull(Iterable<?> values) {
        return ObjectTypeOps.isAllNull(values);
    }

    /** 判断对象是否不为null，同 {@link ObjectTypeOps#isNotNull(Object)} */
    public static boolean isNotNull(Object obj) {
        return ObjectTypeOps.isNotNull(obj);
    }

    /**
     * 判断参数列表中是否所有对象都不为 null。
     *
     * 与 {@link #isAnyNull(Object...)} 严格互补；空输入返回 true。
     * 同 {@link ObjectTypeOps#isAllNotNull(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 所有对象都不为 null 返回 true，否则返回 false
     */
    public static boolean isAllNotNull(Object... objs) {
        return ObjectTypeOps.isAllNotNull(objs);
    }

    /**
     * 判断参数列表中是否存在不为 null 的对象。
     *
     * 与 {@link #isAllNull(Object...)} 严格互补；空输入返回 false。
     * 同 {@link ObjectTypeOps#isAnyNotNull(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 存在任意一个不为 null 的对象返回 true，否则返回 false
     */
    public static boolean isAnyNotNull(Object... objs) {
        return ObjectTypeOps.isAnyNotNull(objs);
    }

    /** 判断对象是否为null，同 {@link ObjectTypeOps#isNull(Object)} */
    public static boolean isNull(Object obj) {
        return ObjectTypeOps.isNull(obj);
    }

    /**
     * 判断参数列表中是否所有对象都为空（浅层、不 trim）。
     *
     * 判空语义同 {@link #isEmpty(Object)}；空输入返回 true。
     * 仅包含空白字符的字符串不为空，需按空白判断请使用 {@code StringUtils.isAllBlank(CharSequence...)}。
     * 同 {@link ObjectTypeOps#isAllEmpty(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 所有对象都为空返回 true，否则返回 false
     */
    public static boolean isAllEmpty(Object... objs) {
        return ObjectTypeOps.isAllEmpty(objs);
    }

    /**
     * 判断 Iterable 中是否所有元素都为空（浅层、不 trim）。
     *
     * null 或空 Iterable 返回 true；判空语义同 {@link #isEmpty(Object)}。
     * 同 {@link ObjectTypeOps#isAllEmpty(Iterable)}。
     *
     * @param values 待检查的 Iterable，可为 null
     * @return 所有元素都为空返回 true，否则返回 false
     */
    public static boolean isAllEmpty(Iterable<?> values) {
        return ObjectTypeOps.isAllEmpty(values);
    }

    /**
     * 判断参数列表中是否存在空对象（浅层、不 trim）。
     *
     * 空输入返回 false；判空语义同 {@link #isEmpty(Object)}。
     * 仅包含空白字符的字符串不为空，需按空白判断请使用 {@code StringUtils.isAnyBlank(CharSequence...)}。
     * 同 {@link ObjectTypeOps#isAnyEmpty(Object...)}。
     *
     * @param objs 待检查的对象数组
     * @return 存在任意一个空对象返回 true，否则返回 false
     */
    public static boolean isAnyEmpty(Object... objs) {
        return ObjectTypeOps.isAnyEmpty(objs);
    }

    /**
     * 判断 Iterable 中是否存在空元素（浅层、不 trim）。
     *
     * null 或空 Iterable 返回 false；判空语义同 {@link #isEmpty(Object)}。
     * 同 {@link ObjectTypeOps#isAnyEmpty(Iterable)}。
     *
     * @param values 待检查的 Iterable，可为 null
     * @return 存在任意一个空元素返回 true，否则返回 false
     */
    public static boolean isAnyEmpty(Iterable<?> values) {
        return ObjectTypeOps.isAnyEmpty(values);
    }

    /**
     * 判断对象是否为空（浅层）：null、空 CharSequence、空 Collection、空 Map、空数组、空 Optional。
     *
     * isTrim 仅影响 CharSequence，true 时按 String.trim() 语义忽略首尾空白。
     * 同 {@link ObjectTypeOps#isEmpty(Object, boolean)}。
     *
     * @param obj    待检查的对象
     * @param isTrim 是否按 String.trim() 语义判断 CharSequence 为空
     * @return 对象为空返回 true，否则返回 false
     */
    public static boolean isEmpty(Object obj, boolean isTrim) {
        return ObjectTypeOps.isEmpty(obj, isTrim);
    }

    /**
     * 判断对象是否为空（浅层、不 trim）：null、空 CharSequence、空 Collection、空 Map、空数组、空 Optional。
     * 同 {@link ObjectTypeOps#isEmpty(Object)}。
     *
     * @param obj 待检查的对象
     * @return 对象为空返回 true，否则返回 false
     */
    public static boolean isEmpty(Object obj) {
        return ObjectTypeOps.isEmpty(obj);
    }

    /**
     * 检查一个对象是否为空，支持容器递归检查。
     *
     * Map 递归模式按历史行为仅检查 key；基本类型数组只有长度为 0 时才为空。
     * 同 {@link ObjectTypeOps#isEmpty(Object, boolean, boolean)}。
     *
     * @param obj       待检查的对象
     * @param recursive 是否递归检查容器中的元素是否为空
     * @param isTrim    字符串是否按 String.trim() 语义去除首尾空白
     * @return 对象为空返回 true，否则返回 false
     */
    public static boolean isEmpty(Object obj, boolean recursive, final boolean isTrim) {
        return ObjectTypeOps.isEmpty(obj, recursive, isTrim);
    }

    /** 两者都是null时表示相等，传入的两个String对象是否相等，同 {@link ObjectCompareOps#equals(String, String)} */
    public static boolean equals(String str1, String str2) {
        return ObjectCompareOps.equals(str1, str2);
    }

    /** 返回values中第一个非null的值，如果所有值都为null则返回默认值，同 {@link ObjectTypeOps#getValue(Object, Object...)} */
    public static <T> T getValue(T defaultValue, Object... values) {
        return ObjectTypeOps.getValue(defaultValue, values);
    }

    /** 将source通过convert转换后返回，转换失败时返回默认值，同 {@link ObjectTypeOps#getValue(Object, Object, ConvertI)} */
    public static <T, S> T getValue(T defaultValue, S source, ConvertI<S, T> convert) {
        return ObjectTypeOps.getValue(defaultValue, source, convert);
    }

    /** 通过Callable获取值，调用异常时返回默认值，同 {@link ObjectTypeOps#getValue(Object, Callable)} */
    public static <T> T getValue(T defaultValue, Callable<T> call) {
        return ObjectTypeOps.getValue(defaultValue, call);
    }

    /** 判断对象是否不为空，严格等于 {@code !isEmpty(obj)}，同 {@link ObjectTypeOps#isNotEmpty(Object)} */
    public static boolean isNotEmpty(Object obj) {
        return ObjectTypeOps.isNotEmpty(obj);
    }

    /** 深度拷贝数组对象（浅拷贝，只拷贝引用），同 {@link ObjectCopyOps#cloneArray(Object[], Object[])} */
    public static <T> void cloneArray(T[] src, T[] dest) {
        ObjectCopyOps.cloneArray(src, dest);
    }

    /** 深度拷贝对象（通过序列化方式），同 {@link ObjectCopyOps#clone(Object)} */
    public static <T> T clone(T src) {
        return ObjectCopyOps.clone(src);
    }

    /** 判断对象是否是Java基础类型或常见类型，同 {@link ObjectTypeOps#isBaseJavaType(Object)} */
    public static boolean isBaseJavaType(Object obj) {
        return ObjectTypeOps.isBaseJavaType(obj);
    }

    /** 判断两个对象是否相等（支持null），同 {@link ObjectCompareOps#equals(Object, Object)} */
    public static boolean equals(Object a, Object b) {
        return ObjectCompareOps.equals(a, b);
    }

    /** 判断两个对象是否深度相等（支持数组深度比较），同 {@link ObjectCompareOps#deepEquals(Object, Object)} */
    public static boolean deepEquals(Object a, Object b) {
        return ObjectCompareOps.deepEquals(a, b);
    }

    /** 判断两个值是否相等（支持数值类型跨精度比较），同 {@link ObjectCompareOps#valueEquals(Object, Object)} */
    public static boolean valueEquals(Object a, Object b) {
        return ObjectCompareOps.valueEquals(a, b);
    }

    /** 判断对象是否是整数类型（Byte、Short、Integer、Long），同 {@link ObjectCompareOps#isInteger(Object)} */
    public static boolean isInteger(Object a) {
        return ObjectCompareOps.isInteger(a);
    }

    /** 判断对象是否是浮点数类型（Float、Double），同 {@link ObjectCompareOps#isFloat(Object)} */
    public static boolean isFloat(Object a) {
        return ObjectCompareOps.isFloat(a);
    }

    /** 判断两个数组的值是否相等，同 {@link ObjectCompareOps#arrayEquals(Object[], Object[])} */
    public static boolean arrayEquals(Object[] arrayA, Object[] arrayB) {
        return ObjectCompareOps.arrayEquals(arrayA, arrayB);
    }

    /** 判断两个数组的值是否相等（可启用值相等判断），同 {@link ObjectCompareOps#arrayEquals(Object[], Object[], boolean)} */
    public static boolean arrayEquals(Object[] arrayA, Object[] arrayB, boolean valueEq) {
        return ObjectCompareOps.arrayEquals(arrayA, arrayB, valueEq);
    }

    /** 尝试运行功能，异常返回null，同 {@link ObjectTypeOps#tryDo(Supplier)} */
    public static <T> T tryDo(Supplier<T> supplier) {
        return ObjectTypeOps.tryDo(supplier);
    }
}
