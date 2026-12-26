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
 * 集合查询实现（包级私有）。
 * 通过 {@link CollectionUtils} 门面统一对外提供 API。
 */
final class CollectionQueryOps {

    private CollectionQueryOps() {
    }

/**
     * obj是否在objects中
     *
     * @param objects
     * @param obj
     * @return
     */
    static boolean isContain(Collection<?> objects, Object obj) {
        return objects != null && objects.contains(obj);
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
    static <A, B, T> boolean isContainAny(Collection<A> objectsA, Collection<B> objectsB, Function<A, T> aToTarget, Function<B, T> bToTarget) {
        if (objectsA == null || objectsB == null) {
            return false;
        }
        Set<T> setB = new HashSet<T>();
        for (B b : objectsB) {
            setB.add(bToTarget.apply(b));
        }
        for (A a : objectsA) {
            if (setB.contains(aToTarget.apply(a))) {
                return true;
            }
        }
        return false;
    }

/**
     * 获取容器的一个值，如果没有则返回null
     *
     * @param set
     * @param <T>
     * @return
     */
    static <T> T getOne(Set<T> set) {
        if (set == null || set.isEmpty()) {
            return null;
        }
        return set.iterator().next();
    }

/**
     * 获取容器的第一个值（如果有序），如果没有则返回null
     *
     * @param list
     * @param <T>
     * @return
     */
    static <T> T getFirst(List<T> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        return list.get(0);
    }

/**
     * 获取容器的最后一个值（如果有序），如果没有则返回null
     *
     * @param list
     * @param <T>
     * @return
     */
    static <T> T getLast(List<T> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        return list.get(list.size() - 1);
    }

/**
     * 判断两个List的内容是否相同；大小和内容;
     *
     * @param listA
     * @param listB
     * @param <T>
     * @return
     */
    static <T> boolean eq(List<T> listA, List<T> listB) {
        return eq(listA, listB, (a, b) -> a.equals(b));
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
    static <T, E> boolean eq(List<T> listA, List<E> listB, BiFunction<T, E, Boolean> eqFunc) {
        if (listA == null || listB == null) {
            return listA == listB;
        }
        int size = listA.size();
        if (size != listB.size()) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!eqFunc.apply(listA.get(i), listB.get(i))) {
                return false;
            }
        }
        return true;
    }

/**
     * 判断两个Set的内容是否相同；大小和内容;
     *
     * @param a
     * @param b
     * @param <T>
     * @return
     */
    static <T> boolean eq(Set<T> a, Set<T> b) {
        if (a == null || b == null) {
            return a == b;
        }
        int size = a.size();
        if (size != b.size()) {
            return false;
        }
        for (T t : a) {
            if (!b.contains(t)) {
                return false;
            }
        }
        return true;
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
    static <T> T findValue(Collection<T> collection, Predicate<? super T> predicate, T defaultValue, Function<Stream<T>, Optional<T>> function) {
        if (collection == null) {
            return defaultValue;
        }
        Stream<T> stream = collection.stream();
        if (predicate != null) {
            stream = stream.filter(predicate);
        }
        return function.apply(stream).orElse(defaultValue);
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
    static <T> T findFirst(Collection<T> collection, Predicate<? super T> predicate, T defaultValue) {
        return findValue(collection, predicate, defaultValue, Stream::findFirst);
    }

/**
     * 返回集合中的符合条件的第一个元素
     *
     * @param collection if null or empty , return defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or null
     */
    static <T> T findFirst(Collection<T> collection) {
        return findFirst(collection, null, null);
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
    static <T> T findAny(Collection<T> collection, Predicate<? super T> predicate, T defaultValue) {
        return findValue(collection, predicate, defaultValue, Stream::findAny);
    }

/**
     * 返回集合中的符合条件的任意一个元素
     *
     * @param collection if null or empty , return defaultValue
     * @param <T>
     * @return 集合中的第一个元素 or null
     */
    static <T> T findAny(Collection<T> collection) {
        return findAny(collection, null, null);
    }

/**
     * 集合判空
     * @param collection
     * @return
     */
    static boolean allNonNull(Collection collection) {
        if(null == collection){
            return false;
        }
        for (Object item : collection) {
            if(item == null){
                return false;
            }
        }
        return true;
    }

}
