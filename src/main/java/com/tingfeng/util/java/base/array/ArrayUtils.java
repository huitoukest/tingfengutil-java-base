package com.tingfeng.util.java.base.array;

import java.util.function.Function;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.function.DoublePredicate;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

/**
 * 数组操作工具类门面。
 *
 * <p>所有公开方法委托给同包的包级私有实现：{@code ArrayQueryOps}（查询/匹配）、
 * {@code ArrayModifyOps}（修改/重排）、{@code ArrayConvertOps}（转换/包装）、
 * {@code ArrayFormatOps}（拼接/格式化）、{@code ArrayMathOps}（统计）。</p>
 */
public class ArrayUtils {

    private ArrayUtils() {
    }

    /**
     * 判断数组是否包含指定元素
     * 使用循环遍历进行比较，支持null值判断
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @param <T> 数组元素类型
     * @return 如果数组包含指定元素返回true，否则返回false；数组为null时返回false
     */
    public static <T> boolean contains(T[] array, T t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（byte类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(byte[] array, byte t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（int类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(int[] array, int t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（long类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(long[] array, long t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（char类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(char[] array, char t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（short类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(short[] array, short t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（boolean类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(boolean[] array, boolean t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（double类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(double[] array, double t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 判断数组是否包含指定元素（float类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
    public static boolean contains(float[] array, float t) {
        return ArrayQueryOps.contains(array, t);
    }

    /**
     * 将InputStream转换为byte数组
     * 使用try-with-resources确保资源正确关闭
     * @param in 输入流
     * @return 读取到的字节数组
     * @throws IOException 读取过程中发生IO异常
     */
    public static byte[] getBytesByInputStream(InputStream in) throws IOException {
        return ArrayConvertOps.getBytesByInputStream(in);
    }

    /**
     * 将多个源数组合并到目标数组中
     * 按照源数组的顺序依次拷贝到目标数组中
     * @param target 目标数组，必须足够大以容纳所有源数组的元素
     * @param srcArray 源数组列表
     */
    public static void concatArray(Object[] target, List<Object[]> srcArray) {
        ArrayModifyOps.concatArray(target, srcArray);
    }

    /**
     * 反转char数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
    public static void reverse(char[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 反转int数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
    public static void reverse(int[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 反转long数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
    public static void reverse(long[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 反转float数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
    public static void reverse(float[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 反转泛型数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     * @param <T> 数组元素类型
     */
    public static <T> void reverse(T[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 反转double数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
    public static void reverse(double[] arrays) {
        ArrayModifyOps.reverse(arrays);
    }

    /**
     * 获取数组的第一个元素
     * @param array 数组
     * @param <T> 数组元素类型
     * @return 数组第一个元素，如果数组为null或空则返回null
     */
    public static <T> T getFirst(T[] array) {
        return ArrayQueryOps.getFirst(array);
    }

    /**
     * 获取数组的最后一个元素
     * @param array 数组
     * @param <T> 数组元素类型
     * @return 数组最后一个元素，如果数组为null或空则返回null
     */
    public static <T> T getLast(T[] array) {
        return ArrayQueryOps.getLast(array);
    }

    /**
     * 打乱int数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
    public static void shuffle(int[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱int数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
    public static void shuffle(int[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 打乱long数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
    public static void shuffle(long[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱long数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
    public static void shuffle(long[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 打乱char数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
    public static void shuffle(char[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱char数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
    public static void shuffle(char[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 打乱boolean数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
    public static void shuffle(boolean[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱boolean数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
    public static void shuffle(boolean[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 打乱byte数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
    public static void shuffle(byte[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱byte数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
    public static void shuffle(byte[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 打乱泛型数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     * @param <T> 数组元素类型
     */
    public static <T> void shuffle(T[] array, int shuffleCount) {
        ArrayModifyOps.shuffle(array, shuffleCount);
    }

    /**
     * 打乱泛型数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param <T> 数组元素类型
     */
    public static <T> void shuffle(T[] array) {
        ArrayModifyOps.shuffle(array);
    }

    /**
     * 使用指定分隔符连接byte数组
     * @param array byte数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(byte[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用默认分隔符（逗号）连接泛型数组
     * @param array 泛型数组
     * @param <T> 数组元素类型
     * @return 连接后的字符串，数组为null时返回null
     */
    public static <T> String join(T[] array) {
        return ArrayFormatOps.join(array);
    }

    /**
     * 使用指定分隔符连接int数组
     * @param array int数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(int[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接long数组
     * @param array long数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(long[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接boolean数组
     * @param array boolean数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(boolean[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接char数组
     * @param array char数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(char[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接double数组
     * @param array double数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(double[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接float数组
     * @param array float数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(float[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接short数组
     * @param array short数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
    public static String join(short[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用指定分隔符连接泛型数组
     * @param array 泛型数组
     * @param splitStr 分隔符
     * @param <T> 数组元素类型
     * @return 连接后的字符串，数组为null时返回null
     */
    public static <T> String join(T[] array, String splitStr) {
        return ArrayFormatOps.join(array, splitStr);
    }

    /**
     * 使用逗号连接byte数组
     * @param array byte数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static String toString(byte[] array) {
        return ArrayFormatOps.toString(array);
    }

    /**
     * 使用逗号连接int数组
     * @param array int数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static String toString(int[] array) {
        return ArrayFormatOps.toString(array);
    }

    /**
     * 使用逗号连接long数组
     * @param array long数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static String toString(long[] array) {
        return ArrayFormatOps.toString(array);
    }

    /**
     * 使用逗号连接boolean数组
     * @param array boolean数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static String toString(boolean[] array) {
        return ArrayFormatOps.toString(array);
    }

    /**
     * 使用逗号连接char数组
     * @param array char数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static String toString(char[] array) {
        return ArrayFormatOps.toString(array);
    }

    /**
     * 使用逗号连接泛型数组
     * @param array 泛型数组
     * @param <T> 数组元素类型
     * @return 逗号连接后的字符串，数组为null时返回null
     */
    public static <T> String toString(T[] array) {
        return ArrayFormatOps.toString(array);
    }

// ==================== 新增方法 ====================

    /**
     * 判断数组是否为空（null或长度为0）
     * @param array 要检查的数组
     * @param <T> 数组元素类型
     * @return 如果数组为null或长度为0返回true，否则返回false
     */
    public static <T> boolean isEmpty(T[] array) {
        return ArrayQueryOps.isEmpty(array);
    }

    /**
     * 判断数组是否非空
     * @param array 要检查的数组
     * @param <T> 数组元素类型
     * @return 如果数组不为null且长度大于0返回true，否则返回false
     */
    public static <T> boolean isNotEmpty(T[] array) {
        return ArrayQueryOps.isNotEmpty(array);
    }

    /**
     * 查找元素在数组中的索引位置
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @param <T> 数组元素类型
     * @return 元素所在索引，未找到返回-1；数组为null时返回-1
     */
    public static <T> int indexOf(T[] array, T t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @param <T> 数组元素类型
     * @return 元素所在索引，未找到返回-1；数组为null时返回-1
     */
    public static <T> int lastIndexOf(T[] array, T t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（byte类型）
     */
    public static int indexOf(byte[] array, byte t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（int类型）
     */
    public static int indexOf(int[] array, int t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（long类型）
     */
    public static int indexOf(long[] array, long t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（char类型）
     */
    public static int indexOf(char[] array, char t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（short类型）
     */
    public static int indexOf(short[] array, short t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（double类型）
     */
    public static int indexOf(double[] array, double t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 查找元素在数组中的索引位置（float类型）
     */
    public static int indexOf(float[] array, float t) {
        return ArrayQueryOps.indexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（byte类型）
     */
    public static int lastIndexOf(byte[] array, byte t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（int类型）
     */
    public static int lastIndexOf(int[] array, int t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（long类型）
     */
    public static int lastIndexOf(long[] array, long t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（char类型）
     */
    public static int lastIndexOf(char[] array, char t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（short类型）
     */
    public static int lastIndexOf(short[] array, short t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（double类型）
     */
    public static int lastIndexOf(double[] array, double t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 从后向前查找元素在数组中的索引位置（float类型）
     */
    public static int lastIndexOf(float[] array, float t) {
        return ArrayQueryOps.lastIndexOf(array, t);
    }

    /**
     * 是否有任意元素满足条件
     * @param array 源数组
     * @param predicate 条件
     * @param <T> 数组元素类型
     * @return 如果有任意元素满足条件返回true，数组为null或空时返回false
     */
    public static <T> boolean anyMatch(T[] array, Predicate<? super T> predicate) {
        return ArrayQueryOps.anyMatch(array, predicate);
    }

    /**
     * 所有元素是否都满足条件
     * @param array 源数组
     * @param predicate 条件
     * @param <T> 数组元素类型
     * @return 如果所有元素都满足条件返回true，数组为null或空时返回true
     */
    public static <T> boolean allMatch(T[] array, Predicate<? super T> predicate) {
        return ArrayQueryOps.allMatch(array, predicate);
    }

    /**
     * 是否有任意元素满足条件（int类型）
     */
    public static boolean anyMatch(int[] array, IntPredicate predicate) {
        return ArrayQueryOps.anyMatch(array, predicate);
    }

    /**
     * 所有元素是否都满足条件（int类型）
     */
    public static boolean allMatch(int[] array, IntPredicate predicate) {
        return ArrayQueryOps.allMatch(array, predicate);
    }

    /**
     * 是否有任意元素满足条件（long类型）
     */
    public static boolean anyMatch(long[] array, LongPredicate predicate) {
        return ArrayQueryOps.anyMatch(array, predicate);
    }

    /**
     * 所有元素是否都满足条件（long类型）
     */
    public static boolean allMatch(long[] array, LongPredicate predicate) {
        return ArrayQueryOps.allMatch(array, predicate);
    }

    /**
     * 是否有任意元素满足条件（double类型）
     */
    public static boolean anyMatch(double[] array, DoublePredicate predicate) {
        return ArrayQueryOps.anyMatch(array, predicate);
    }

    /**
     * 所有元素是否都满足条件（double类型）
     */
    public static boolean allMatch(double[] array, DoublePredicate predicate) {
        return ArrayQueryOps.allMatch(array, predicate);
    }

    /**
     * 对数组元素进行映射转换
     * @param array 源数组
     * @param mapper 转换函数
     * @param <S> 源数组元素类型
     * @param <T> 目标数组元素类型
     * @return 转换后的新数组，源数组为null时返回null
     */
    public static <S, T> T[] map(S[] array, Function<? super S, ? extends T> mapper, IntFunction<T[]> arrayFactory) {
        return ArrayConvertOps.map(array, mapper, arrayFactory);
    }

    /**
     * 切分子数组
     * @param array 源数组
     * @param start 起始索引（包含）
     * @param end 结束索引（不包含）
     * @param <T> 数组元素类型
     * @return 子数组，参数非法时返回null
     */
    public static <T> T[] subArray(T[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分int数组
     */
    public static int[] subArray(int[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分long数组
     */
    public static long[] subArray(long[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分byte数组
     */
    public static byte[] subArray(byte[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分char数组
     */
    public static char[] subArray(char[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分double数组
     */
    public static double[] subArray(double[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分float数组
     */
    public static float[] subArray(float[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分boolean数组
     */
    public static boolean[] subArray(boolean[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 切分short数组
     */
    public static short[] subArray(short[] array, int start, int end) {
        return ArrayConvertOps.subArray(array, start, end);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static boolean[] unwrapper(Boolean[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static char[] unwrapper(Character[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static byte[] unwrapper(Byte[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static short[] unwrapper(Short[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static int[] unwrapper(Integer[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static long[] unwrapper(Long[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static float[] unwrapper(Float[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 包装类型数组转基础类型数组
     */
    public static double[] unwrapper(Double[] array) {
        return ArrayConvertOps.unwrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Boolean[] wrapper(boolean[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Character[] wrapper(char[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Byte[] wrapper(byte[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Short[] wrapper(short[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Integer[] wrapper(int[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Long[] wrapper(long[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Float[] wrapper(float[] array) {
        return ArrayConvertOps.wrapper(array);
    }

    /**
     * 基础类型数组转包装类型数组
     */
    public static Double[] wrapper(double[] array) {
        return ArrayConvertOps.wrapper(array);
    }

// ==================== 统计方法 ====================

    /**
     * int数组求和
     */
    public static long sum(int[] array) {
        return ArrayMathOps.sum(array);
    }

    /**
     * long数组求和
     */
    public static long sum(long[] array) {
        return ArrayMathOps.sum(array);
    }

    /**
     * double数组求和
     */
    public static double sum(double[] array) {
        return ArrayMathOps.sum(array);
    }

    /**
     * float数组求和
     */
    public static double sum(float[] array) {
        return ArrayMathOps.sum(array);
    }

    /**
     * int数组求平均值
     */
    public static double average(int[] array) {
        return ArrayMathOps.average(array);
    }

    /**
     * long数组求平均值
     */
    public static double average(long[] array) {
        return ArrayMathOps.average(array);
    }

    /**
     * double数组求平均值
     */
    public static double average(double[] array) {
        return ArrayMathOps.average(array);
    }

    /**
     * float数组求平均值
     */
    public static double average(float[] array) {
        return ArrayMathOps.average(array);
    }

    /**
     * 检查数组所有元素是否都不为 null
     */
    public static <T>  boolean allNonNull(T[] array) {
        return ArrayQueryOps.allNonNull(array);
    }

// ==================== 数组转 List/Set ====================

    /**
     * 泛型数组转 List
     */
    public static <T> List<T> toList(T[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * 泛型数组转 Set
     */
    public static <T> Set<T> toSet(T[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * int 数组转 List
     */
    public static List<Integer> toList(int[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * int 数组转 Set
     */
    public static Set<Integer> toSet(int[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * long 数组转 List
     */
    public static List<Long> toList(long[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * long 数组转 Set
     */
    public static Set<Long> toSet(long[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * double 数组转 List
     */
    public static List<Double> toList(double[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * double 数组转 Set
     */
    public static Set<Double> toSet(double[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * float 数组转 List
     */
    public static List<Float> toList(float[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * float 数组转 Set
     */
    public static Set<Float> toSet(float[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * short 数组转 List
     */
    public static List<Short> toList(short[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * short 数组转 Set
     */
    public static Set<Short> toSet(short[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * byte 数组转 List
     */
    public static List<Byte> toList(byte[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * byte 数组转 Set
     */
    public static Set<Byte> toSet(byte[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * boolean 数组转 List
     */
    public static List<Boolean> toList(boolean[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * boolean 数组转 Set
     */
    public static Set<Boolean> toSet(boolean[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * char 数组转 List
     */
    public static List<Character> toList(char[] array) {
        return ArrayConvertOps.toList(array);
    }

    /**
     * char 数组转 Set
     */
    public static Set<Character> toSet(char[] array) {
        return ArrayConvertOps.toSet(array);
    }

    /**
     * 转换数组类型：将源数组中的每个元素通过转换函数转换为目标类型
     */
    public static <S, T> T[] getArray(S[] array, Class<T> cls, Function<S, T> convertI) {
        return ArrayConvertOps.getArray(array, cls, convertI);
    }

    /**
     * 对数组元素进行映射转换（使用组件类型创建目标数组）
     */
    public static <S, T> T[] map(S[] array, Function<? super S, ? extends T> mapper, Class<T> targetComponentType) {
        return ArrayConvertOps.map(array, mapper, targetComponentType);
    }

    /**
     * 按条件过滤数组元素
     */
    public static <T> T[] filter(T[] array, Predicate<? super T> predicate) {
        return ArrayQueryOps.filter(array, predicate);
    }

}
