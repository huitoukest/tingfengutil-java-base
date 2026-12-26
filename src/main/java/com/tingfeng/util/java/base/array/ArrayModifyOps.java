package com.tingfeng.util.java.base.array;

import java.util.concurrent.ThreadLocalRandom;
import java.lang.reflect.Array;
import java.util.List;

/**
 * 数组操作实现（包级私有，不对外暴露）。
 * 通过 {@link ArrayUtils} 门面统一对外提供 API。
 */
final class ArrayModifyOps {

    private ArrayModifyOps() {
    }

    /**
     * 将多个源数组合并到目标数组中
     * 按照源数组的顺序依次拷贝到目标数组中
     * @param target 目标数组，必须足够大以容纳所有源数组的元素
     * @param srcArray 源数组列表
     */
	public static void concatArray(Object[] target, List<Object[]> srcArray) {
		if (target == null || srcArray == null) {
			return;
		}
		int startPosition = 0;
		for (Object[] src : srcArray) {
			if (src != null && src.length > 0) {
				System.arraycopy(src, 0, target, startPosition, src.length);
				startPosition += src.length;
			}
		}
	}

    /**
     * 反转数组 - 使用双指针法进行原地反转
     * 通用内部实现
     */
	private static void reverseInternal(Object array) {
		int length = java.lang.reflect.Array.getLength(array);
		if (length <= 1) {
			return;
		}
		int left = 0;
		int right = length - 1;
		while (left < right) {
			Object temp = java.lang.reflect.Array.get(array, left);
			java.lang.reflect.Array.set(array, left, java.lang.reflect.Array.get(array, right));
			java.lang.reflect.Array.set(array, right, temp);
			left++;
			right--;
		}
	}

    /**
     * 反转char数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
	public static void reverse(char[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			char temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 反转int数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
	public static void reverse(int[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			int temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 反转long数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
	public static void reverse(long[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			long temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 反转float数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
	public static void reverse(float[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			float temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 反转泛型数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     * @param <T> 数组元素类型
     */
	public static <T> void reverse(T[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			T temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 反转double数组
     * 使用双指针法进行原地反转
     * @param arrays 要反转的数组
     */
	public static void reverse(double[] arrays) {
		if (arrays == null || arrays.length <= 1) {
			return;
		}
		int left = 0;
		int right = arrays.length - 1;
		while (left < right) {
			double temp = arrays[left];
			arrays[left] = arrays[right];
			arrays[right] = temp;
			left++;
			right--;
		}
	}

    /**
     * 打乱int数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
	public static void shuffle(int[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			int tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱int数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
	public static void shuffle(int[] array) {
		shuffle(array, array.length);
	}

    /**
     * 打乱long数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
	public static void shuffle(long[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			long tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱long数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
	public static void shuffle(long[] array) {
		shuffle(array, array.length);
	}

    /**
     * 打乱char数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
	public static void shuffle(char[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			char tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱char数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
	public static void shuffle(char[] array) {
		shuffle(array, array.length);
	}

    /**
     * 打乱boolean数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
	public static void shuffle(boolean[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			boolean tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱boolean数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
	public static void shuffle(boolean[] array) {
		shuffle(array, array.length);
	}

    /**
     * 打乱byte数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     */
	public static void shuffle(byte[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			byte tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱byte数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     */
	public static void shuffle(byte[] array) {
		shuffle(array, array.length);
	}

    /**
     * 打乱泛型数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param shuffleCount 打乱的次数,默认为array.length
     * @param <T> 数组元素类型
     */
	public static <T> void shuffle(T[] array, int shuffleCount) {
		if (array == null || array.length <= 1) {
			return;
		}
		for (int i = 0; i < shuffleCount; i++) {
			int exchangeIndex = ThreadLocalRandom.current().nextInt(i, array.length);
			T tmp = array[i];
			array[i] = array[exchangeIndex];
			array[exchangeIndex] = tmp;
		}
	}

    /**
     * 打乱泛型数组
     * 使用洗牌算法
     * @param array 要打乱的数组
     * @param <T> 数组元素类型
     */
	public static <T> void shuffle(T[] array) {
		shuffle(array, array.length);
	}

}
