package com.tingfeng.util.java.base.collection;

import com.tingfeng.util.java.base.lang.base.Tuple2;
import com.tingfeng.util.java.base.support.exception.BaseException;
import com.tingfeng.util.java.base.lang.StringUtils;
import com.tingfeng.util.java.base.math.RandomUtils;
import java.lang.reflect.Array;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * 集合操作工具类门面。
 *
 * <p>公开 API 集中在本门面，具体实现拆分到同包的包级私有 Ops：
 * {@code CollectionQueryOps}（查询/判断/查找）、
 * {@code CollectionConvertOps}（转换/拼接/集合与数组互转/拆分/打乱）。</p>
 */
public final class CollectionUtils {

    private CollectionUtils() {
    }


    public static <T> List<T> getList(T[] array) {
        return CollectionConvertOps.getList(array);
    }

/**
     * 将一个字符串按照指定规则转换为指定的List对象
     *
     * @param sourceString
     * @param regex
     * @param convert
     * @param <T>
     * @return
     */
    public static <T> List<T> getList(String sourceString, String regex, Function<String, T> convert) {
        return CollectionConvertOps.getList(sourceString, regex, convert);
    }

/**
     * @param sourceString
     * @param regex        分隔标志
     * @return
     */
    public static List<String> getStringList(String sourceString, String regex) {
        return CollectionConvertOps.getStringList(sourceString, regex);
    }

/**
     * 默认以逗号作为分割
     *
     * @param sourceString
     * @return
     */
    public static List<String> getStringList(String sourceString) {
        return CollectionConvertOps.getStringList(sourceString);
    }

/**
     * @param sourceString
     * @param regex        分隔标志
     * @return
     */
    public static List<Integer> getIntegerList(String sourceString, String regex) {
        return CollectionConvertOps.getIntegerList(sourceString, regex);
    }


    public static List<Integer> getIntegerList(String souceString) {
        return CollectionConvertOps.getIntegerList(souceString);
    }

/**
     * @param sourceString 源字符串
     * @param regex        正则表达式 分隔标志
     * @return
     */
    public static List<Long> getLongList(String sourceString, String regex) {
        return CollectionConvertOps.getLongList(sourceString, regex);
    }

/**
     * 默认以逗号作为分隔符
     *
     * @param sourceString
     * @return
     */
    public static List<Long> getLongList(String sourceString) {
        return CollectionConvertOps.getLongList(sourceString);
    }

/**
     * 泛型方法(通用)，把list转换成以“,”相隔的字符串 调用时注意类型初始化（申明类型）
     * 如：List&lt;Integer&gt; intList = new ArrayList&lt;Integer&gt;();
     * 调用方法：StringUtils.listTtoString(intList); 效率：list中4条信息，1000000次调用时间为850ms左右
     *
     * @param collection
     * @param symbol 分隔标识符号
     * @return 以symbol分隔的字符串
     */
    public static String join(Collection collection, String symbol) {
        return CollectionConvertOps.join(collection, symbol);
    }

/**
     * 默认返回以,分隔的字符串
     *
     * @param collection
     * @return
     */
    public static String join(Collection collection) {
        return CollectionConvertOps.join(collection);
    }

/**
     * 将集合用指定分隔符拼接成字符串
     *
     * @param collection 数据源
     * @param separator  分隔符，如果为 null 则使用空字符串
     * @param distinct   是否去重
     * @return 拼接后的字符串
     */
    public static String join(Collection collection, String separator, boolean distinct) {
        return CollectionConvertOps.join(collection, separator, distinct);
    }

/**
     * obj是否在objects中
     *
     * @param objects
     * @param obj
     * @return
     */
    public static boolean isContain(Collection<?> objects, Object obj) {
        return CollectionQueryOps.isContain(objects, obj);
    }

/**
     * objectsA 中 是否 存在 objectsB 中指定条件的一个数据(可以理解为有某一个自动的交集);
     * 最终比较targetValue 是否有相同的
     *
     * @param objectsA
     * @param objectsB
     * @param aToTarget function to from A to targetValue
     * @param bToTarget function to from B to targetValue
     * @return
     */
    public static <A, B, T> boolean isContainAny(Collection<A> objectsA, Collection<B> objectsB, Function<A, T> aToTarget, Function<B, T> bToTarget) {
        return CollectionQueryOps.isContainAny(objectsA, objectsB, aToTarget, bToTarget);
    }

/**
     * 获取容器的一个值，如果没有则返回null
     *
     * @param set
     * @param <T>
     * @return
     */
    public static <T> T getOne(Set<T> set) {
        return CollectionQueryOps.getOne(set);
    }

/**
     * 获取容器的第一个值（如果有序），如果没有则返回null
     *
     * @param list
     * @param <T>
     * @return
     */
    public static <T> T getFirst(List<T> list) {
        return CollectionQueryOps.getFirst(list);
    }

/**
     * 获取容器的最后一个值（如果有序），如果没有则返回null
     *
     * @param list
     * @param <T>
     * @return
     */
    public static <T> T getLast(List<T> list) {
        return CollectionQueryOps.getLast(list);
    }

/**
     * 判断两个List的内容是否相同；大小和内容;
     *
     * @param listA
     * @param listB
     * @param <T>
     * @return
     */
    public static <T> boolean eq(List<T> listA, List<T> listB) {
        return CollectionQueryOps.eq(listA, listB);
    }

/**
     * 判断两个List的内容是否相同；大小和内容;
     *
     * @param listA
     * @param listB
     * @param eqFunc 判断相等的方法
     * @param <T>
     * @return
     */
    public static <T, E> boolean eq(List<T> listA, List<E> listB, BiFunction<T, E, Boolean> eqFunc) {
        return CollectionQueryOps.eq(listA, listB, eqFunc);
    }

/**
     * 判断两个Set的内容是否相同；大小和内容;
     *
     * @param a
     * @param b
     * @param <T>
     * @return
     */
    public static <T> boolean eq(Set<T> a, Set<T> b) {
        return CollectionQueryOps.eq(a, b);
    }

/**
     * 通过数组创建Set
     *
     * @param data
     * @param <T>
     * @return
     */
    public static <T> Set<T> createSet(T... data) {
        return CollectionConvertOps.createSet(data);
    }

/**
     * 将list 按照 groupSize 拆分并返回
     *
     * @param list      来源list
     * @param groupSize 分组拆分后的子List中的最大长度值
     * @param <T>
     * @return
     */
    public static <T> List<List<T>> split(List<T> list, int groupSize) {
        return CollectionConvertOps.split(list, groupSize);
    }

/**
     * 创建一个List,并加入所有集合中的元素
     *
     * @param <T>
     * @return
     */
    public static <T> List<T> mergeToList(Collection<T>... collections) {
        return CollectionConvertOps.mergeToList(collections);
    }

/**
     * 返回集合中的特定元素
     *
     * @param collection   if null or empty , return defaultValue
     * @param predicate    if null , not use
     * @param defaultValue
     * @param function     通过stream 查找特定值
     * @param <T>
     * @return 集合中的第一个元素 or defaultValue
     */
    public static <T> T findValue(Collection<T> collection, Predicate<? super T> predicate, T defaultValue, Function<Stream<T>, Optional<T>> function) {
        return CollectionQueryOps.findValue(collection, predicate, defaultValue, function);
    }

/**
     * 返回集合中的符合条件的第一个元素
     *
     * @param collection   if null or empty , return defaultValue
     * @param predicate    if null , not use
     * @param defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or defaultValue
     */
    public static <T> T findFirst(Collection<T> collection, Predicate<? super T> predicate, T defaultValue) {
        return CollectionQueryOps.findFirst(collection, predicate, defaultValue);
    }

/**
     * 返回集合中的符合条件的第一个元素
     *
     * @param collection if null or empty , return defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or null
     */
    public static <T> T findFirst(Collection<T> collection) {
        return CollectionQueryOps.findFirst(collection);
    }

/**
     * 返回集合中的符合条件的任意一个元素
     *
     * @param collection   if null or empty , return defaultValue
     * @param predicate    if null , not use
     * @param defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or defaultValue
     */
    public static <T> T findAny(Collection<T> collection, Predicate<? super T> predicate, T defaultValue) {
        return CollectionQueryOps.findAny(collection, predicate, defaultValue);
    }

/**
     * 返回集合中的符合条件的任意一个元素
     *
     * @param collection if null or empty , return defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or null
     */
    public static <T> T findAny(Collection<T> collection) {
        return CollectionQueryOps.findAny(collection);
    }

/**
     * 将一个集合中的数据变为String.
     * @param collection 集合数据 ; if null or empty , return empty String
     * @param open 字符串开始符号 ; if null or empty , not use
     * @param close 字符串结尾符号 ; if null or empty , not use
     * @param separator  拼接集合中元素的分隔符 if null or empty , not use
     * @param itemToStrF 将集合中元素转为String.  BiFunction[(当前遍历的元素: T, 索引Index : Integer) -> String]
     * @param <T>
     * @return
     */
    public static <T> String toString(Collection<T> collection, String open, String close, String separator, BiFunction<T, Integer, String> itemToStrF) {
        return CollectionConvertOps.toString(collection, open, close, separator, itemToStrF);
    }

/**
     * 将一个集合中的数据变为String.
     * @param collection 集合数据 ; if null or empty , return empty String
     * @param open 字符串开始符号 ; if null or empty , not use
     * @param close 字符串结尾符号 ; if null or empty , not use
     * @param separator  拼接集合中元素的分隔符 if null or empty , not use
     * @param itemToStrF 将集合中元素转为String.  Function[当前遍历的元素: T, 返回类型: String]
     * @param <T>
     * @return
     */
    public static <T> String toString(Collection<T> collection, String open, String close, String separator, Function<T, String> itemToStrF) {
        return CollectionConvertOps.toString(collection, open, close, separator, itemToStrF);
    }

/**
     * 通过指定映射规则 将两个Collection 做Join操作并以Map链接，数据关联在一起, 会忽略所有 keyMapper 与 valueMapper 函数执行后结果是 null 的数据
     * @param keyList
     * @param valueList
     * @param keyMapper
     * @param valueMapper
     * @return Map&lt;K,V&gt; key = keyList中的元素,value= valueList 中的元素的Map;
     * @param <K> 返回结果Map中key的类型
     * @param <V> 返回结果Map中value的类型
     * @param <J> 两个collection 在join操作时关联的对象的类型
     */
    public static <K,V,J> Map<K,V> join(Collection<K> keyList,Collection<V> valueList,Function<K,J> keyMapper,Function<V,J> valueMapper) {
        return CollectionConvertOps.join(keyList, valueList, keyMapper, valueMapper);
    }

/**
     * 讲一个Collection转换为指定类型的List
     * @param collection 输入的指定类型
     * @param mapper 映射函数，将输入类型转换为目标类型
     * @return List&lt;T&gt;
     * @param <S> 容器中输入类型，来源类型
     * @param <T> 容器中返回类型
     */
    public static <S,T> List<T> getList(Collection<S> collection,Function<S,T> mapper) {
        return CollectionConvertOps.getList(collection, mapper);
    }

/**
     * 讲一个Collection转换为指定类型的Map
     * @param collection 输入的指定类型
     * @param keyMapper 映射函数，将输入类型转换为返回map中的key类型数据
     * @return Map&lt;K,V&gt;
     * @param <K> 返回的Map中key的类型
     * @param <V> 返回的Map中value的类型
     */
    public static <K,V> Map<K,V> toMap(Collection<V> collection,Function<V,K> keyMapper) {
        return CollectionConvertOps.toMap(collection, keyMapper);
    }

/**
     * 创建一个List,并加入传入的所有元素; 默认对传入对象平铺展开，如果是集合或者数组则递归展开，如果是对象则直接加入
     * @param distinct 返回的结果是否去重
     * @param objs 传入的对象，支持普通对象与  Collection平铺展开、Array平铺展开
     * @param <T>
     * @return list 包含传入的所有对象
     */
    public static <T> List<T> mergeToList(boolean distinct,Object... objs) {
        return CollectionConvertOps.mergeToList(distinct, objs);
    }

/**
     * 给定一个Collection,加入传入的所有元素; 默认对传入对象平铺展开，如果是集合或者数组则递归展开，如果是对象则直接加入
     * @param distinct 是否对加入的元素去重
     * @param objs 传入的对象，支持普通对象与  Collection平铺展开、Array 平铺展开
     */
    public static void mergeToCollection(Collection targetCollection,boolean distinct,Object... objs) {
        CollectionConvertOps.mergeToCollection(targetCollection, distinct, objs);
    }

/**
     * 打乱一个List,为了保证线程安全,这里会生成新的 List对象返回
     * @param list 来源数据
     * @param shuffleCount 打乱的次数,默认为  list.size
     * @return 打乱顺序的新List
     */
    public static <T> List<T> shuffle(List<T> list,int shuffleCount) {
        return CollectionConvertOps.shuffle(list, shuffleCount);
    }

/**
     * 打乱一个List,为了保证线程安全,这里会生成新的 List对象返回
     * @param list 来源数据
     * @return 打乱顺序的新List
     */
    public static <T> List<T> shuffle(List<T> list) {
        return CollectionConvertOps.shuffle(list);
    }

/**
     * 集合判空
     * @param collection
     * @return
     */
    public static boolean allNonNull(Collection collection) {
        return CollectionQueryOps.allNonNull(collection);
    }

// ==================== 集合转基础类型数组 ====================

    /**
     * List(Integer) 转 int[]
     */
    public static int[] toIntArray(List<Integer> list) {
        return CollectionConvertOps.toIntArray(list);
    }

/**
     * List(Long) 转 long[]
     */
    public static long[] toLongArray(List<Long> list) {
        return CollectionConvertOps.toLongArray(list);
    }

/**
     * List(Double) 转 double[]
     */
    public static double[] toDoubleArray(List<Double> list) {
        return CollectionConvertOps.toDoubleArray(list);
    }

/**
     * List(Float) 转 float[]
     */
    public static float[] toFloatArray(List<Float> list) {
        return CollectionConvertOps.toFloatArray(list);
    }

/**
     * List(Short) 转 short[]
     */
    public static short[] toShortArray(List<Short> list) {
        return CollectionConvertOps.toShortArray(list);
    }

/**
     * List(Byte) 转 byte[]
     */
    public static byte[] toByteArray(List<Byte> list) {
        return CollectionConvertOps.toByteArray(list);
    }

/**
     * List(Boolean) 转 boolean[]
     */
    public static boolean[] toBooleanArray(List<Boolean> list) {
        return CollectionConvertOps.toBooleanArray(list);
    }

/**
     * List(Character) 转 char[]
     */
    public static char[] toCharArray(List<Character> list) {
        return CollectionConvertOps.toCharArray(list);
    }

}
