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
 * 集合转换/拼接/数组实现（包级私有）。
 * 通过 {@link CollectionUtils} 门面统一对外提供 API。
 */
final class CollectionConvertOps {

    private CollectionConvertOps() {
    }

static <T> List<T> getList(T[] array) {
        if (array == null) {
            return null;
        }
        return Arrays.asList(array);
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
    static <T> List<T> getList(String sourceString, String regex, Function<String, T> convert) {
        if (StringUtils.isEmpty(sourceString)) {
            return Collections.emptyList();
        }
        try {
            String[] parts = sourceString.trim().split(regex);
            List<T> result = new ArrayList<T>(parts.length);
            for (String s : parts) {
                try {
                    result.add(convert.apply(s));
                } catch (FormatFlagsConversionMismatchException e) {
                    result.add(null);
                }
            }
            return result;
        } catch (Exception e) {
            throw new BaseException(e);
        }
    }

/**
     * @param sourceString
     * @param regex        分隔标志
     * @return
     */
    static List<String> getStringList(String sourceString, String regex) {
        return getList(sourceString, regex, it -> it);
    }

/**
     * 默认以逗号作为分割
     *
     * @param sourceString
     * @return
     */
    static List<String> getStringList(String sourceString) {
        return getStringList(sourceString, ",");
    }

/**
     * @param sourceString
     * @param regex        分隔标志
     * @return
     */
    static List<Integer> getIntegerList(String sourceString, String regex) {
        return getList(sourceString, regex, it -> Integer.parseInt(it));
    }

static List<Integer> getIntegerList(String souceString) {
        return getIntegerList(souceString, ",");
    }

/**
     * @param sourceString 源字符串
     * @param regex        正则表达式 分隔标志
     * @return
     */
    static List<Long> getLongList(String sourceString, String regex) {
        return getList(sourceString, regex, it -> Long.parseLong(it));
    }

/**
     * 默认以逗号作为分隔符
     *
     * @param sourceString
     * @return
     */
    static List<Long> getLongList(String sourceString) {
        return getLongList(sourceString, ",");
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
    static  String join(Collection collection, String symbol) {
        if (collection == null || collection.size() < 1) {
            return "";
        }
        Iterator i = collection.iterator();
        if (!i.hasNext()) {
            return "";
        }
        boolean isAppend = symbol.length() > 0 ? true : false;
        return StringUtils.doAppend(sb -> {
            for (; ; ) {
                Object e = i.next();
                sb.append(e);
                if (!i.hasNext()) {
                    return sb.toString();
                }
                if (isAppend) {
                    sb.append(symbol);
                }
            }
        });
    }

/**
     * 默认返回以,分隔的字符串
     *
     * @param collection
     * @return
     */
    static String join(Collection collection) {
        return join(collection, ",");
    }

/**
     * 将集合用指定分隔符拼接成字符串
     *
     * @param collection 数据源
     * @param separator  分隔符，如果为 null 则使用空字符串
     * @param distinct   是否去重
     * @return 拼接后的字符串
     */
    static String join(Collection collection, String separator, boolean distinct) {
        if (collection == null || collection.size() < 1) {
            return "";
        }
        String symbol = separator == null ? "" : separator;
        Collection targetCollection = collection;
        if (distinct) {
            targetCollection = new ArrayList<>(new LinkedHashSet(collection));
        }
        Iterator i = targetCollection.iterator();
        if (!i.hasNext()) {
            return "";
        }
        boolean isAppend = symbol.length() > 0;
        return StringUtils.doAppend(sb -> {
            for (; ; ) {
                Object e = i.next();
                sb.append(e);
                if (!i.hasNext()) {
                    return sb.toString();
                }
                if (isAppend) {
                    sb.append(symbol);
                }
            }
        });
    }

/**
     * 通过数组创建Set
     *
     * @param data
     * @param <T>
     * @return
     */
    static <T> Set<T> createSet(T... data) {
        return new HashSet<T>(Arrays.asList(data));
    }

/**
     * 将list 按照 groupSize 拆分并返回
     *
     * @param list      来源list
     * @param groupSize 分组拆分后的子List中的最大长度值
     * @param <T>
     * @return
     */
    static <T> List<List<T>> split(List<T> list, int groupSize) {
        if (list == null) {
            return Collections.emptyList();
        }
        List<List<T>> reList = new ArrayList<>();
        int listSize = list.size();
        int i = 0;
        while (i < listSize) {
            int start = i;
            i = i + groupSize;
            int end = Math.min(listSize, i);
            reList.add(list.subList(start, end));
        }
        return reList;
    }

/**
     * 创建一个List,并加入所有集合中的元素
     *
     * @param <T>
     * @return
     */
    static <T> List<T> mergeToList(Collection<T>... collections) {
        List<T> list = new ArrayList<>();
        if (collections != null) {
            Arrays.stream(collections)
                  .filter(Objects::nonNull)
                  .forEach(list::addAll);
        }
        return list;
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
    static <T> String toString(Collection<T> collection, String open, String close, String separator, BiFunction<T, Integer, String> itemToStrF) {
        if (collection == null || collection.isEmpty()) {
            return "";
        }
        Iterator<T> i = collection.iterator();
        if (!i.hasNext()) {
            return "";
        }
        boolean isAppend = StringUtils.isNotEmpty(separator);
        return StringUtils.doAppend(sb -> {
            if(StringUtils.isNotEmpty(open)){
                sb.append(open);
            }
            for (int index = 0; ; index++) {
                T e = i.next();
                sb.append(itemToStrF.apply(e, index));
                if (!i.hasNext()) {
                    break;
                }
                if (isAppend) {
                    sb.append(separator);
                }
            }
            if(StringUtils.isNotEmpty(close)){
                sb.append(close);
            }
            return sb.toString();
        });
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
    static <T> String toString(Collection<T> collection, String open, String close, String separator, Function<T, String> itemToStrF) {
        return toString(collection, open, close, separator, (item , index) -> itemToStrF.apply(item));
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
    static <K,V,J> Map<K,V> join(Collection<K> keyList,Collection<V> valueList,Function<K,J> keyMapper,Function<V,J> valueMapper){
        Map<J, List<K>> jkMap = keyList.stream()
                .filter(it -> it != null && keyMapper.apply(it) != null)
                .collect(Collectors.groupingBy(keyMapper));
        Map<J, V> jvMap = valueList.stream()
                .filter(it -> it != null && valueMapper.apply(it) != null)
                .collect(Collectors.toMap(valueMapper,Function.identity(),(a,b) -> b));
        return jkMap.entrySet()
                .stream()
                .flatMap(it -> it.getValue().stream().map(k -> new Tuple2<>(k,jvMap.get(it.getKey()))))
                .filter(it -> it.get_2() != null)
                .collect(Collectors.toMap(Tuple2::get_1,Tuple2::get_2));
    }

/**
     * 讲一个Collection转换为指定类型的List
     * @param collection 输入的指定类型
     * @param mapper 映射函数，将输入类型转换为目标类型
     * @return List&lt;T&gt;
     * @param <S> 容器中输入类型，来源类型
     * @param <T> 容器中返回类型
     */
    static <S,T> List<T> getList(Collection<S> collection,Function<S,T> mapper){
        if (collection == null) {
            return Collections.emptyList();
        }
        return collection.stream()
                .map(mapper)
                .collect(Collectors.toList());
    }

/**
     * 讲一个Collection转换为指定类型的Map
     * @param collection 输入的指定类型
     * @param keyMapper 映射函数，将输入类型转换为返回map中的key类型数据
     * @return Map&lt;K,V&gt;
     * @param <K> 返回的Map中key的类型
     * @param <V> 返回的Map中value的类型
     */
    static <K,V> Map<K,V> toMap(Collection<V> collection,Function<V,K> keyMapper){
        if (collection == null) {
            return Collections.emptyMap();
        }
        return collection.stream().collect(Collectors.toMap(keyMapper, Function.identity(),(a,b) -> b));
    }

/**
     * 创建一个List,并加入传入的所有元素; 默认对传入对象平铺展开，如果是集合或者数组则递归展开，如果是对象则直接加入
     * @param distinct 返回的结果是否去重
     * @param objs 传入的对象，支持普通对象与  Collection平铺展开、Array平铺展开
     * @param <T>
     * @return list 包含传入的所有对象
     */
    static <T> List<T> mergeToList(boolean distinct,Object... objs) {
        if(null == objs){
            return null;
        }
        List<T> list = new ArrayList<>();
        mergeToCollection(list,distinct,objs);
        return list;
    }

/**
     * 给定一个Collection,加入传入的所有元素; 默认对传入对象平铺展开，如果是集合或者数组则递归展开，如果是对象则直接加入
     * @param distinct 是否对加入的元素去重
     * @param objs 传入的对象，支持普通对象与  Collection平铺展开、Array 平铺展开
     */
    static void mergeToCollection(Collection targetCollection,boolean distinct,Object... objs) {
        if(null == objs){
            return;
        }
        for (int i = 0; i < objs.length; i++) {
            Object obj = objs[i];
            if(obj instanceof Collection){
                Collection<?> collection = (Collection<?>) obj;
                collection.forEach(item -> mergeToCollection(targetCollection,distinct,item));
            }else if(obj.getClass().isArray()){
                int length = Array.getLength(obj);
                for (int j = 0; j < length; j++) {
                    mergeToCollection(targetCollection, distinct, Array.get(obj, j));
                }
            }else {
                if(!distinct || !targetCollection.contains(obj)) {
                    targetCollection.add(obj);
                }
            }
        }
    }

/**
     * 打乱一个List,为了保证线程安全,这里会生成新的 List对象返回
     * @param list 来源数据
     * @param shuffleCount 打乱的次数,默认为  list.size
     * @return 打乱顺序的新List
     */
    static  <T> List<T> shuffle(List<T> list,int shuffleCount) {
        if (list == null) {
            return Collections.emptyList();
        }
        int size = list.size();
        int[] newIndexes = new int[size];
        for (int i = 0; i < newIndexes.length; i++) {
            newIndexes[i] = i;
        }
        for (int i = 0; i < shuffleCount; i++) {
            int exchangeIndex = RandomUtils.randomInt(i, size);
            int tmp = newIndexes[i];
            newIndexes[i] = newIndexes[exchangeIndex];
            newIndexes[exchangeIndex] = tmp;
        }
        return IntStream.of(newIndexes)
                .mapToObj(list::get)
                .collect(Collectors.toList());
    }

/**
     * 打乱一个List,为了保证线程安全,这里会生成新的 List对象返回
     * @param list 来源数据
     * @return 打乱顺序的新List
     */
    static  <T> List<T> shuffle(List<T> list) {
        return shuffle(list, list.size());
    }

// ==================== 集合转基础类型数组 ====================

    /**
     * List(Integer) 转 int[]
     */
    static int[] toIntArray(List<Integer> list) {
        if (list == null) {
            return null;
        }
        int[] result = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Long) 转 long[]
     */
    static long[] toLongArray(List<Long> list) {
        if (list == null) {
            return null;
        }
        long[] result = new long[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Double) 转 double[]
     */
    static double[] toDoubleArray(List<Double> list) {
        if (list == null) {
            return null;
        }
        double[] result = new double[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Float) 转 float[]
     */
    static float[] toFloatArray(List<Float> list) {
        if (list == null) {
            return null;
        }
        float[] result = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Short) 转 short[]
     */
    static short[] toShortArray(List<Short> list) {
        if (list == null) {
            return null;
        }
        short[] result = new short[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Byte) 转 byte[]
     */
    static byte[] toByteArray(List<Byte> list) {
        if (list == null) {
            return null;
        }
        byte[] result = new byte[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Boolean) 转 boolean[]
     */
    static boolean[] toBooleanArray(List<Boolean> list) {
        if (list == null) {
            return null;
        }
        boolean[] result = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

/**
     * List(Character) 转 char[]
     */
    static char[] toCharArray(List<Character> list) {
        if (list == null) {
            return null;
        }
        char[] result = new char[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

}
