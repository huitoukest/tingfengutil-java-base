package com.tingfeng.util.java.base.array;


/**
 * 数组操作实现（包级私有，不对外暴露）。
 * 通过 {@link ArrayUtils} 门面统一对外提供 API。
 */
final class ArrayMathOps {

    private ArrayMathOps() {
    }

// ==================== 统计方法 ====================

    /**
     * int数组求和
     */
	public static long sum(int[] array) {
		if (array == null || array.length == 0) {
			return 0L;
		}
		long sum = 0;
		for (int i = 0; i < array.length; i++) {
			sum += array[i];
		}
		return sum;
	}

    /**
     * long数组求和
     */
	public static long sum(long[] array) {
		if (array == null || array.length == 0) {
			return 0L;
		}
		long sum = 0;
		for (int i = 0; i < array.length; i++) {
			sum += array[i];
		}
		return sum;
	}

    /**
     * double数组求和
     */
	public static double sum(double[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		double sum = 0d;
		for (int i = 0; i < array.length; i++) {
			sum += array[i];
		}
		return sum;
	}

    /**
     * float数组求和
     */
	public static double sum(float[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		double sum = 0d;
		for (int i = 0; i < array.length; i++) {
			sum += array[i];
		}
		return sum;
	}

    /**
     * int数组求平均值
     */
	public static double average(int[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		return (double) sum(array) / array.length;
	}

    /**
     * long数组求平均值
     */
	public static double average(long[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		return (double) sum(array) / array.length;
	}

    /**
     * double数组求平均值
     */
	public static double average(double[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		return sum(array) / array.length;
	}

    /**
     * float数组求平均值
     */
	public static double average(float[] array) {
		if (array == null || array.length == 0) {
			return 0d;
		}
		return sum(array) / array.length;
	}

}
