package com.tingfeng.util.java.base.array;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.DoublePredicate;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

/**
 * 数组操作实现（包级私有，不对外暴露）。
 * 通过 {@link ArrayUtils} 门面统一对外提供 API。
 */
final class ArrayQueryOps {

    private ArrayQueryOps() {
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
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (Objects.equals(array[i], t)) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（byte类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(byte[] array, byte t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（int类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(int[] array, int t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（long类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(long[] array, long t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（char类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(char[] array, char t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（short类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(short[] array, short t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（boolean类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(boolean[] array, boolean t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（double类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(double[] array, double t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (Double.compare(array[i], t) == 0) {
				return true;
			}
		}
		return false;
	}

    /**
     * 判断数组是否包含指定元素（float类型）
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @return 如果数组包含指定元素返回true，否则返回false
     */
	public static boolean contains(float[] array, float t) {
		if (array == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (Float.compare(array[i], t) == 0) {
				return true;
			}
		}
		return false;
	}

    /**
     * 获取数组的第一个元素
     * @param array 数组
     * @param <T> 数组元素类型
     * @return 数组第一个元素，如果数组为null或空则返回null
     */
	public static <T> T getFirst(T[] array) {
		if (array == null || array.length < 1) {
			return null;
		}
		return array[0];
	}

    /**
     * 获取数组的最后一个元素
     * @param array 数组
     * @param <T> 数组元素类型
     * @return 数组最后一个元素，如果数组为null或空则返回null
     */
	public static <T> T getLast(T[] array) {
		if (array == null || array.length < 1) {
			return null;
		}
		return array[array.length - 1];
	}

// ==================== 新增方法 ====================

    /**
     * 判断数组是否为空（null或长度为0）
     * @param array 要检查的数组
     * @param <T> 数组元素类型
     * @return 如果数组为null或长度为0返回true，否则返回false
     */
	public static <T> boolean isEmpty(T[] array) {
		return array == null || array.length == 0;
	}

    /**
     * 判断数组是否非空
     * @param array 要检查的数组
     * @param <T> 数组元素类型
     * @return 如果数组不为null且长度大于0返回true，否则返回false
     */
	public static <T> boolean isNotEmpty(T[] array) {
		return !isEmpty(array);
	}

    /**
     * 查找元素在数组中的索引位置
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @param <T> 数组元素类型
     * @return 元素所在索引，未找到返回-1；数组为null时返回-1
     */
	public static <T> int indexOf(T[] array, T t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (Objects.equals(array[i], t)) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置
     * @param array 要搜索的数组
     * @param t 要查找的元素
     * @param <T> 数组元素类型
     * @return 元素所在索引，未找到返回-1；数组为null时返回-1
     */
	public static <T> int lastIndexOf(T[] array, T t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (Objects.equals(array[i], t)) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（byte类型）
     */
	public static int indexOf(byte[] array, byte t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（int类型）
     */
	public static int indexOf(int[] array, int t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（long类型）
     */
	public static int indexOf(long[] array, long t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（char类型）
     */
	public static int indexOf(char[] array, char t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（short类型）
     */
	public static int indexOf(short[] array, short t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（double类型）
     */
	public static int indexOf(double[] array, double t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (Double.compare(array[i], t) == 0) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 查找元素在数组中的索引位置（float类型）
     */
	public static int indexOf(float[] array, float t) {
		if (array == null) {
			return -1;
		}
		for (int i = 0; i < array.length; i++) {
			if (Float.compare(array[i], t) == 0) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（byte类型）
     */
	public static int lastIndexOf(byte[] array, byte t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（int类型）
     */
	public static int lastIndexOf(int[] array, int t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（long类型）
     */
	public static int lastIndexOf(long[] array, long t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（char类型）
     */
	public static int lastIndexOf(char[] array, char t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（short类型）
     */
	public static int lastIndexOf(short[] array, short t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (array[i] == t) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（double类型）
     */
	public static int lastIndexOf(double[] array, double t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (Double.compare(array[i], t) == 0) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 从后向前查找元素在数组中的索引位置（float类型）
     */
	public static int lastIndexOf(float[] array, float t) {
		if (array == null) {
			return -1;
		}
		for (int i = array.length - 1; i >= 0; i--) {
			if (Float.compare(array[i], t) == 0) {
				return i;
			}
		}
		return -1;
	}

    /**
     * 按条件过滤数组元素
     * @param array 源数组
     * @param predicate 过滤条件
     * @param <T> 数组元素类型
     * @return 过滤后的新数组，数组为null时返回null
     */
	@SuppressWarnings("unchecked")
	public static <T> T[] filter(T[] array, Predicate<? super T> predicate) {
		if (array == null || predicate == null) {
			return null;
		}
		Class<?> componentType = array.getClass().getComponentType();
		T[] buffer = (T[]) Array.newInstance(componentType, array.length);
		int count = 0;
		for (int i = 0; i < array.length; i++) {
			T element = array[i];
			if (predicate.test(element)) {
				buffer[count++] = element;
			}
		}
		return count == buffer.length ? buffer : Arrays.copyOf(buffer, count);
	}

    /**
     * 是否有任意元素满足条件
     * @param array 源数组
     * @param predicate 条件
     * @param <T> 数组元素类型
     * @return 如果有任意元素满足条件返回true，数组为null或空时返回false
     */
	public static <T> boolean anyMatch(T[] array, Predicate<? super T> predicate) {
		if (array == null || predicate == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (predicate.test(array[i])) {
				return true;
			}
		}
		return false;
	}

    /**
     * 所有元素是否都满足条件
     * @param array 源数组
     * @param predicate 条件
     * @param <T> 数组元素类型
     * @return 如果所有元素都满足条件返回true，数组为null或空时返回true
     */
	public static <T> boolean allMatch(T[] array, Predicate<? super T> predicate) {
		if (array == null || predicate == null) {
			return true;
		}
		for (int i = 0; i < array.length; i++) {
			if (!predicate.test(array[i])) {
				return false;
			}
		}
		return true;
	}

    /**
     * 是否有任意元素满足条件（int类型）
     */
	public static boolean anyMatch(int[] array, IntPredicate predicate) {
		if (array == null || predicate == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (predicate.test(array[i])) {
				return true;
			}
		}
		return false;
	}

    /**
     * 所有元素是否都满足条件（int类型）
     */
	public static boolean allMatch(int[] array, IntPredicate predicate) {
		if (array == null || predicate == null) {
			return true;
		}
		for (int i = 0; i < array.length; i++) {
			if (!predicate.test(array[i])) {
				return false;
			}
		}
		return true;
	}

    /**
     * 是否有任意元素满足条件（long类型）
     */
	public static boolean anyMatch(long[] array, LongPredicate predicate) {
		if (array == null || predicate == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (predicate.test(array[i])) {
				return true;
			}
		}
		return false;
	}

    /**
     * 所有元素是否都满足条件（long类型）
     */
	public static boolean allMatch(long[] array, LongPredicate predicate) {
		if (array == null || predicate == null) {
			return true;
		}
		for (int i = 0; i < array.length; i++) {
			if (!predicate.test(array[i])) {
				return false;
			}
		}
		return true;
	}

    /**
     * 是否有任意元素满足条件（double类型）
     */
	public static boolean anyMatch(double[] array, DoublePredicate predicate) {
		if (array == null || predicate == null) {
			return false;
		}
		for (int i = 0; i < array.length; i++) {
			if (predicate.test(array[i])) {
				return true;
			}
		}
		return false;
	}

    /**
     * 所有元素是否都满足条件（double类型）
     */
	public static boolean allMatch(double[] array, DoublePredicate predicate) {
		if (array == null || predicate == null) {
			return true;
		}
		for (int i = 0; i < array.length; i++) {
			if (!predicate.test(array[i])) {
				return false;
			}
		}
		return true;
	}

    /**
     * 检查数组所有元素是否都不为 null
     */
    public static  <T>  boolean allNonNull(T[] array) {
        if (array == null) return false;
        for (T t : array) {
            if (t == null) return false;
        }
        return true;
    }

}
