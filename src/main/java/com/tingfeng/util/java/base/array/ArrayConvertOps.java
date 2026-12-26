package com.tingfeng.util.java.base.array;

import java.util.function.Function;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * 数组操作实现（包级私有，不对外暴露）。
 * 通过 {@link ArrayUtils} 门面统一对外提供 API。
 */
final class ArrayConvertOps {

    private ArrayConvertOps() {
    }

    /**
     * 输入流缓冲区大小
     */
	private static final int BUFFER_SIZE = 1024;

    /**
     * 转换数组类型
     * 将源数组中的每个元素通过转换函数转换为目标类型
     * @param array 源数组
     * @param cls 目标数组元素类型
     * @param convertI 转换函数
     * @param <S> 源数组元素类型
     * @param <T> 目标数组元素类型
     * @return 转换后的新数组
     */
	@SuppressWarnings("unchecked")
	public static <S, T> T[] getArray(S[] array, Class<T> cls, Function<S, T> convertI) {
		if (array == null) {
			return (T[]) Array.newInstance(cls, 0);
		}
		T[] objs = (T[]) Array.newInstance(cls, array.length);
		for (int i = 0; i < array.length; i++) {
			objs[i] = convertI.apply(array[i]);
		}
		return objs;
	}

    /**
     * 将InputStream转换为byte数组
     * 使用try-with-resources确保资源正确关闭
     * @param in 输入流
     * @return 读取到的字节数组
     * @throws IOException 读取过程中发生IO异常
     */
	public static byte[] getBytesByInputStream(InputStream in) throws IOException {
		if (in == null) {
			return new byte[0];
		}
		try (ByteArrayOutputStream outStream = new ByteArrayOutputStream()) {
			byte[] data = new byte[BUFFER_SIZE];
			int count;
			while ((count = in.read(data, 0, BUFFER_SIZE)) != -1) {
				outStream.write(data, 0, count);
			}
			return outStream.toByteArray();
		}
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
		if (array == null || mapper == null) {
			return null;
		}
		T[] result = arrayFactory.apply(array.length);
		for (int i = 0; i < array.length; i++) {
			result[i] = mapper.apply(array[i]);
		}
		return result;
	}

    /**
     * 对数组元素进行映射转换（使用组件类型创建目标数组）
     * @param array 源数组
     * @param mapper 转换函数
     * @param targetComponentType 目标数组的组件类型
     * @param <S> 源数组元素类型
     * @param <T> 目标数组元素类型
     * @return 转换后的新数组，源数组为null时返回null
     */
	@SuppressWarnings("unchecked")
	public static <S, T> T[] map(S[] array, Function<? super S, ? extends T> mapper, Class<T> targetComponentType) {
		if (array == null || mapper == null) {
			return null;
		}
		T[] result = (T[]) Array.newInstance(targetComponentType, array.length);
		for (int i = 0; i < array.length; i++) {
			result[i] = mapper.apply(array[i]);
		}
		return result;
	}

    /**
     * 规范化子数组边界
     * @param length 数组长度
     * @param start 起始索引（包含）
     * @param end 结束索引（不包含）
     * @return int[]{规范化后的start, 规范化后的end}，如果start>=end则返回null
     */
	private static int[] normalizeSubArrayRange(int length, int start, int end) {
		if (start < 0) {
			start = 0;
		}
		if (end > length) {
			end = length;
		}
		if (start >= end) {
			return null;
		}
		return new int[]{start, end};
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
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return (T[]) Array.newInstance(array.getClass().getComponentType(), 0);
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分int数组
     */
	public static int[] subArray(int[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new int[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分long数组
     */
	public static long[] subArray(long[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new long[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分byte数组
     */
	public static byte[] subArray(byte[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new byte[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分char数组
     */
	public static char[] subArray(char[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new char[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分double数组
     */
	public static double[] subArray(double[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new double[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分float数组
     */
	public static float[] subArray(float[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new float[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分boolean数组
     */
	public static boolean[] subArray(boolean[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new boolean[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 切分short数组
     */
	public static short[] subArray(short[] array, int start, int end) {
		if (array == null) {
			return null;
		}
		int[] range = normalizeSubArrayRange(array.length, start, end);
		if (range == null) {
			return new short[0];
		}
		return Arrays.copyOfRange(array, range[0], range[1]);
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static boolean[] unwrapper(Boolean[] array) {
		if (array == null) {
			return null;
		}
		boolean[] result = new boolean[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : false;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static char[] unwrapper(Character[] array) {
		if (array == null) {
			return null;
		}
		char[] result = new char[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : '\0';
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static byte[] unwrapper(Byte[] array) {
		if (array == null) {
			return null;
		}
		byte[] result = new byte[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static short[] unwrapper(Short[] array) {
		if (array == null) {
			return null;
		}
		short[] result = new short[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static int[] unwrapper(Integer[] array) {
		if (array == null) {
			return null;
		}
		int[] result = new int[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static long[] unwrapper(Long[] array) {
		if (array == null) {
			return null;
		}
		long[] result = new long[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0L;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static float[] unwrapper(Float[] array) {
		if (array == null) {
			return null;
		}
		float[] result = new float[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0f;
		}
		return result;
	}

    /**
     * 包装类型数组转基础类型数组
     */
	public static double[] unwrapper(Double[] array) {
		if (array == null) {
			return null;
		}
		double[] result = new double[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i] != null ? array[i] : 0d;
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Boolean[] wrapper(boolean[] array) {
		if (array == null) {
			return null;
		}
		Boolean[] result = new Boolean[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Character[] wrapper(char[] array) {
		if (array == null) {
			return null;
		}
		Character[] result = new Character[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Byte[] wrapper(byte[] array) {
		if (array == null) {
			return null;
		}
		Byte[] result = new Byte[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Short[] wrapper(short[] array) {
		if (array == null) {
			return null;
		}
		Short[] result = new Short[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Integer[] wrapper(int[] array) {
		if (array == null) {
			return null;
		}
		Integer[] result = new Integer[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Long[] wrapper(long[] array) {
		if (array == null) {
			return null;
		}
		Long[] result = new Long[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Float[] wrapper(float[] array) {
		if (array == null) {
			return null;
		}
		Float[] result = new Float[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

    /**
     * 基础类型数组转包装类型数组
     */
	public static Double[] wrapper(double[] array) {
		if (array == null) {
			return null;
		}
		Double[] result = new Double[array.length];
		for (int i = 0; i < array.length; i++) {
			result[i] = array[i];
		}
		return result;
	}

// ==================== 数组转 List/Set ====================

    /**
     * 泛型数组转 List
     */
    public static <T> List<T> toList(T[] array) {
        if (array == null) {
            return null;
        }
        List<T> list = new java.util.ArrayList<>(array.length);
        for (T t : array) {
            list.add(t);
        }
        return list;
    }

    /**
     * 泛型数组转 Set
     */
    public static <T> Set<T> toSet(T[] array) {
        if (array == null) {
            return null;
        }
        Set<T> set = new HashSet<>(array.length);
        for (T t : array) {
            set.add(t);
        }
        return set;
    }

    /**
     * int 数组转 List
     */
    public static List<Integer> toList(int[] array) {
        if (array == null) {
            return null;
        }
        List<Integer> list = new java.util.ArrayList<>(array.length);
        for (int v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * int 数组转 Set
     */
    public static Set<Integer> toSet(int[] array) {
        if (array == null) {
            return null;
        }
        Set<Integer> set = new HashSet<>(array.length);
        for (int v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * long 数组转 List
     */
    public static List<Long> toList(long[] array) {
        if (array == null) {
            return null;
        }
        List<Long> list = new java.util.ArrayList<>(array.length);
        for (long v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * long 数组转 Set
     */
    public static Set<Long> toSet(long[] array) {
        if (array == null) {
            return null;
        }
        Set<Long> set = new HashSet<>(array.length);
        for (long v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * double 数组转 List
     */
    public static List<Double> toList(double[] array) {
        if (array == null) {
            return null;
        }
        List<Double> list = new java.util.ArrayList<>(array.length);
        for (double v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * double 数组转 Set
     */
    public static Set<Double> toSet(double[] array) {
        if (array == null) {
            return null;
        }
        Set<Double> set = new HashSet<>(array.length);
        for (double v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * float 数组转 List
     */
    public static List<Float> toList(float[] array) {
        if (array == null) {
            return null;
        }
        List<Float> list = new java.util.ArrayList<>(array.length);
        for (float v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * float 数组转 Set
     */
    public static Set<Float> toSet(float[] array) {
        if (array == null) {
            return null;
        }
        Set<Float> set = new HashSet<>(array.length);
        for (float v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * short 数组转 List
     */
    public static List<Short> toList(short[] array) {
        if (array == null) {
            return null;
        }
        List<Short> list = new java.util.ArrayList<>(array.length);
        for (short v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * short 数组转 Set
     */
    public static Set<Short> toSet(short[] array) {
        if (array == null) {
            return null;
        }
        Set<Short> set = new HashSet<>(array.length);
        for (short v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * byte 数组转 List
     */
    public static List<Byte> toList(byte[] array) {
        if (array == null) {
            return null;
        }
        List<Byte> list = new java.util.ArrayList<>(array.length);
        for (byte v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * byte 数组转 Set
     */
    public static Set<Byte> toSet(byte[] array) {
        if (array == null) {
            return null;
        }
        Set<Byte> set = new HashSet<>(array.length);
        for (byte v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * boolean 数组转 List
     */
    public static List<Boolean> toList(boolean[] array) {
        if (array == null) {
            return null;
        }
        List<Boolean> list = new java.util.ArrayList<>(array.length);
        for (boolean v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * boolean 数组转 Set
     */
    public static Set<Boolean> toSet(boolean[] array) {
        if (array == null) {
            return null;
        }
        Set<Boolean> set = new HashSet<>(array.length);
        for (boolean v : array) {
            set.add(v);
        }
        return set;
    }

    /**
     * char 数组转 List
     */
    public static List<Character> toList(char[] array) {
        if (array == null) {
            return null;
        }
        List<Character> list = new java.util.ArrayList<>(array.length);
        for (char v : array) {
            list.add(v);
        }
        return list;
    }

    /**
     * char 数组转 Set
     */
    public static Set<Character> toSet(char[] array) {
        if (array == null) {
            return null;
        }
        Set<Character> set = new HashSet<>(array.length);
        for (char v : array) {
            set.add(v);
        }
        return set;
    }

}
