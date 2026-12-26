package com.tingfeng.util.java.base.array;

import com.tingfeng.util.java.base.common.constant.Constants;
import com.tingfeng.util.java.base.lang.StringUtils;

/**
 * 数组操作实现（包级私有，不对外暴露）。
 * 通过 {@link ArrayUtils} 门面统一对外提供 API。
 */
final class ArrayFormatOps {

    private ArrayFormatOps() {
    }

    /**
     * 使用指定分隔符连接byte数组
     * @param array byte数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(byte[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用默认分隔符（逗号）连接泛型数组
     * @param array 泛型数组
     * @param <T> 数组元素类型
     * @return 连接后的字符串，数组为null时返回null
     */
	public static <T> String join(T[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用指定分隔符连接int数组
     * @param array int数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(int[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接long数组
     * @param array long数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(long[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接boolean数组
     * @param array boolean数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(boolean[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接char数组
     * @param array char数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(char[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接double数组
     * @param array double数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(double[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接float数组
     * @param array float数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(float[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接short数组
     * @param array short数组
     * @param splitStr 分隔符
     * @return 连接后的字符串，数组为null时返回null
     */
	public static String join(short[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用指定分隔符连接泛型数组
     * @param array 泛型数组
     * @param splitStr 分隔符
     * @param <T> 数组元素类型
     * @return 连接后的字符串，数组为null时返回null
     */
	public static <T> String join(T[] array, String splitStr) {
		if (array == null) {
			return null;
		}
		return StringUtils.doAppend(sb -> {
			for (int i = 0; i < array.length; i++) {
				if (i > 0) {
					sb.append(splitStr);
				}
				sb.append(array[i]);
			}
			return sb.toString();
		});
	}

    /**
     * 使用逗号连接byte数组
     * @param array byte数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static String toString(byte[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用逗号连接int数组
     * @param array int数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static String toString(int[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用逗号连接long数组
     * @param array long数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static String toString(long[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用逗号连接boolean数组
     * @param array boolean数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static String toString(boolean[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用逗号连接char数组
     * @param array char数组
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static String toString(char[] array) {
		return join(array, Constants.Symbol.comma);
	}

    /**
     * 使用逗号连接泛型数组
     * @param array 泛型数组
     * @param <T> 数组元素类型
     * @return 逗号连接后的字符串，数组为null时返回null
     */
	public static <T> String toString(T[] array) {
		return join(array, Constants.Symbol.comma);
	}

}
