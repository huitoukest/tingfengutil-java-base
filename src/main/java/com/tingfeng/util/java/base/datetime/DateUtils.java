package com.tingfeng.util.java.base.datetime;

import com.tingfeng.util.java.base.pool.Pool;
import com.tingfeng.util.java.base.pool.Pools;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * 日期工具类门面（{@link DateFormat} 常量与公共配置字段保留在本类）。
 *
 * <p>实现位于同包包级私有的 {@code DateOps}：日期格式化池、解析与日期计算。</p>
 */
public class DateUtils implements DateFormat {

    private DateUtils() {
    }

/**
	 * 判断字符串为 null 或去空白后为空（包内日期解析复用，避免 datetime 反向依赖 lang/text）。
	 */
	static boolean isEmptyText(String value) {
		return value == null || value.trim().isEmpty();
	}

/**
	 * 判断字符串是否为十进制整数文本（与校验工具语义一致，包内复用）。
	 */
	static boolean isIntegerText(String src) {
		if (src == null) {
			return false;
		}
		int len = src.length();
		if (len == 0) {
			return false;
		}
		int i = 0;
		char c = src.charAt(0);
		if (c == '+' || c == '-') {
			i++;
			if (i == len) {
				return false;
			}
		}
		if (src.charAt(i) == '0') {
			return i + 1 == len;
		}
		for (; i < len; i++) {
			c = src.charAt(i);
			if (c < '0' || c > '9') {
				return false;
			}
		}
		return true;
	}

/**
	 * 最大的MapSize，通过此可以控制缓存的SimpleDateFormat的数量,非线程安全，从性能角度考虑
	 * 在调用此DateUtils 方法前设定此值可以生效
	 */
	public static int maxFormatMapSize = 40;

/**
	 * 记录系统定义的几种常见的日期格式
	 */
	public static final String[] BASE_DATE_FORMAT = new String[]{
			FORMAT_YYYYMMDDHHMMSSSSS,FORMAT_YYYYMMDDHHMMSS,FORMAT_YYYYMMDD,FORMAT_HHMMSS,FORMAT_YYYYMM,FORMAT_YYYY,
			FORMAT_YYYYMMDD_THROUGH_LINE,FORMAT_YYYYMM_THROUGH_LINE,FORMAT_YYYYMMDDHHMMSS_THROUGH_LINE,FORMAT_YYYYMMDDHHMMSSSSS_THROUGH_LINE,FORMAT_YYYYMMDDTHHMMSSZ_THROUGH_LINE,FORMAT_YYYYMMDDTHHMMSSSSSZ_THROUGH_LINE,
			FORMAT_YYYYMMDD_CHN,FORMAT_YYYYMM_CHN,FORMAT_YYYYMMDDHHMMSS_CHN,FORMAT_YYYYMMDDHHMMSSSSS_CHN,
			FORMAT_YYYYMMDD_OBLINE,FORMAT_YYYYMMDDHHMMSS_OBLINE,FORMAT_YYYYMMDDHHMMSSSSS_OBLINE
	};

/**
	 * 日期格式化中 缓存的(每一种format格式对应) SimpleDateFormat 数量最大对象值，在多线程并发的时候指定此值可以提高并发性能
	 * 推荐值等于 cpu核心数 的1-2倍数, 默认值为 max(8,cpu核心数);
	 * 在调用此DateUtils 方法前设定此值可以生效
	 */
	public static int DATE_EACH_FORMAT_POOL_INIT_SIZE = Math.max(8,Runtime.getRuntime().availableProcessors());

    static {
        DateOps.init();
    }

/**
	 * 根据给定的格式与时间(Date类型的)，返回时间字符串。最为通用。<br>
	 *
	 * @param date 指定的日期
	 * @param format 日期格式字符串
	 * @return String 指定格式的日期字符串
	 */
    public static String getDateString(Date date, String format) {
        return DateOps.getDateString(date, format);
    }

/**
	 * 根据给定的格式与时间(Date类型的)，返回时间字符串。最为通用。<br>
	 * @param date 指定的日期
	 * @param format 日期格式字符串
	 * @return String 指定格式的日期字符串
	 */
    public static String format(Date date,String format) {
        return DateOps.format(date, format);
    }

/**
	 * 将指定格式的日期字符串解析为Date对象
	 * @param date 日期字符串
	 * @param format 格式化的字符串，见常量
	 * @return 解析后的Date对象
	 */
    public static Date parse(String date,String format) {
        return DateOps.parse(date, format);
    }

/*************************************
	 * 时间获得与计算
	 **************************************/

	/**
	 * 根据当前时间设定相关参数值
	 * 
	 * @param hour
	 * @param minute
	 * @param second
	 * @param milliSecond
	 * @return
	 */
    public static Calendar getInitCalendar(int hour, int minute, int second, int milliSecond) {
        return DateOps.getInitCalendar(hour, minute, second, milliSecond);
    }

/**
	 * 根据指定时间设定相关参数值
	 * HOUR是12小时制度，HOUR_OF_DAY是24小时制度
	 * @param calendar
	 * @param hour
	 * @param minute
	 * @param second
	 * @param milliSecond
	 * @return
	 */
    public static Calendar getInitCalendar(Calendar calendar, int hour, int minute, int second, int milliSecond) {
        return DateOps.getInitCalendar(calendar, hour, minute, second, milliSecond);
    }

/**
	 * 根据指定时间设定相关参数值
	 * 
	 * @param date
	 * @param hour
	 * @param minute
	 * @param second
	 * @param milliSecond
	 * @return
	 */
    public static Calendar getInitCalendar(Date date, int hour, int minute, int second, int milliSecond) {
        return DateOps.getInitCalendar(date, hour, minute, second, milliSecond);
    }

/**
	 * 得到当日凌晨
	 * @param addTime 返回结果的时候增加的毫秒数;
	 * @return
	 */
    public static Date getDayStart(Date date, int addTime) {
        return DateOps.getDayStart(date, addTime);
    }

/**
	 * 得到一天的开始时间
	 */
    public static Date getDayStart(Date date) {
        return DateOps.getDayStart(date);
    }

/**
	 * 得到一天的结束时间，精确到每天的23:59:59.999秒
	 * @param date
	 * @return
	 */
    public static Date getDayEnd(Date date) {
        return DateOps.getDayEnd(date);
    }

/**
	 * 获取指定时间周开始时间
	 * 
	 * @return
	 */
    public static Date getWeekStart(Date date) {
        return DateOps.getWeekStart(date);
    }

/**
	 * 获取指定时间周结束时间
	 * 
	 * @return
	 */
    public static Date getWeekEnd(Date date) {
        return DateOps.getWeekEnd(date);
    }

/**
	 * 得到下个月的首日凌晨
	 * 
	 * @param addTime 返回结果的时候增加的毫秒数;
	 * @return
	 */
    public static Date getNextMonthFirstTime(Date date, int addTime) {
        return DateOps.getNextMonthFirstTime(date, addTime);
    }

/**
	 * 计算两个时间相差的年份；其中不满一年的将会是0；主要用于生日等场景；精确到每一日；
	 * 该方法模拟生日计算逻辑，仅当过了生日后年份才会增加
	 * 
	 * @param dateA 第一个日期
	 * @param dateB 第二个日期
	 * @return 两个日期之间的完整年份差，如果不满一年则返回0
	 *         例如：2023-01-01 到 2024-01-01 返回 1（已过生日）
	 *              2023-01-02 到 2024-01-01 返回 0（未过生日）
	 *              2023-12-31 到 2024-01-01 返回 0（未过生日）
	 */
    public static int getYearCountBetweenTwoDate(Date dateA, Date dateB) {
        return DateOps.getYearCountBetweenTwoDate(dateA, dateB);
    }

/**
	 * 获取指定日期的年份
	 * @param date 指定的日期
	 * @return 该日期的年份，如 1991
	 */
    public static int getYear(Date date) {
        return DateOps.getYear(date);
    }

/**
	 * 返回指定日期在当前年的月份，从1开始，值为1 - 12
	 * @param date 指定的日期
	 * @return 月份编号（1-12）
	 */
    public static int getMonth(Date date) {
        return DateOps.getMonth(date);
    }

/**
	 * 获取指定日期在当前月份是第多少天，从1开始
	 * @param date 指定的日期
	 * @return 该日期在当月的第几天（1-31）
	 */
    public static int getDayOfMonth(Date date) {
        return DateOps.getDayOfMonth(date);
    }

/**
	 * 获取指定日期所在周的7天日期数组
	 * @param date 指定的日期
	 * @param handleDate 对每个日期做初始化的一些处理（已废弃，仅保持兼容无实际效果）
	 * @return 返回一个长度为7的一维数组,索引0到索引6依次保存，当前周的周一到周日的时间;
	 * @deprecated 使用 {@link #getRecentlyWeekDate(Date, boolean)} 替代，该方法无副作用
	 */
	@Deprecated
    public static Date[] getRecentlyWeekDate(Date date, Consumer<Date> handleDate) {
        return DateOps.getRecentlyWeekDate(date, handleDate);
    }

/**
	 * @param date
	 * @param setDateBeginTime 对每个日期初始化为当日的开始时间
	 * @return 返回一个长度为7的一维数组,索引0到索引6依次保存，当前周的周一到周日的时间;
	 */
    public static Date[] getRecentlyWeekDate(Date date, boolean setDateBeginTime) {
        return DateOps.getRecentlyWeekDate(date, setDateBeginTime);
    }

/**
	 * @param date
	 * @return 返回一个长度为7的一维数组,索引0到索引6依次保存，当前周的周一到周日的时间;
	 */
    public static Date[] getRecentlyWeekDate(Date date) {
        return DateOps.getRecentlyWeekDate(date);
    }

/**
	 * 根据指定的年、月、日返回当前是星期几。1表示星期天、2表示星期一、7表示星期六。
	 * 
	 * @param year 年份
	 * @param month 月份（1-12，从1开始）
	 * @param day 日期
	 * @return 返回一个代表当期日期是星期几的数字。1表示星期天、2表示星期一、7表示星期六。
	 */
    public static int getDayOfWeek(String year, String month, String day) {
        return DateOps.getDayOfWeek(year, month, day);
    }

/**
	 * 获取指定日期是星期几。1表示星期天、2表示星期一、7表示星期六。
	 * @param date 指定的日期
	 * @return 返回一个代表当期日期是星期几的数字。1表示星期天、2表示星期一、7表示星期六。
	 */
    public static int getDayOfWeek(Date date) {
        return DateOps.getDayOfWeek(date);
    }

/**
	 * 取得给定日期加上(减去)一定天数后的日期字符串.
	 * 
	 * @param date 给定的日期对象
	 * @param amount 需要添加的天数，如果是向前的天数，使用负数就可以.
	 * @param format 格式 "yyyy-MM-dd HH:mm:ss" 输出格式.
	 * @return String 加上一定天数以后的日期字符串.
	 */
    public static String getDateString(Date date, int amount, String format) {
        return DateOps.getDateString(date, amount, format);
    }

/**
	 * 取得给定日期加上(减去)一定天数后的日期对象.
	 * 
	 * @param date 给定的日期对象
	 * @param amount 需要添加的天数，如果是向前的天数，使用负数就可以.
	 * @return Date 加上(减去)指定天数后的日期对象
	 */
    public static Date getDateAdd(Date date, int amount) {
        return DateOps.getDateAdd(date, amount);
    }

/*************************************
	 * 时间获得与计算
	 **************************************/

	/*************************************
	 * 时间转为字符串
	 ***************************************/
	/**
	 * 得到年月日字符串
	 * 
	 * @param date 指定的日期
	 * @param needDay 是否需要日字符串
	 * @return 如20170816
	 */
    public static String getDateString(Date date, boolean needDay) {
        return DateOps.getDateString(date, needDay);
    }

/**
	 * 默认格式化 yyyy-MM-dd HH:mm:ss
	 * 
	 * @param date
	 * @return
	 */
    public static String getDateString(Date date) {
        return DateOps.getDateString(date);
    }

/*************************************
	 * 时间转为字符串
	 ***************************************/

	/*************************************
	 * 字符串转为时间
	 **************************************/

	/**
	 * 将字符串转换为日期对象，支持指定格式
	 * 
	 * @param value 日期字符串
	 * @param formatString "yyyy-MM-dd HH:mm:ss"等支持的格式
	 * @param defaultValue 异常或者value是null时返回默认值
	 * @return 默认先用Long来获取毫秒数,失败后再用时间格式来获取相应的时间;
	 */
    public static Date getDate(String value, String formatString, Date defaultValue) {
        return DateOps.getDate(value, formatString, defaultValue);
    }

/**
	 * "yyyy-MM-dd HH:mm:ss"支持的格式
	 * 
	 * @param value
	 * @param defaultValue
	 * @return
	 */
    public static Date getDate(String value, Date defaultValue) {
        return DateOps.getDate(value, defaultValue);
    }

/**
	 * 将字符串转换为日期对象，支持指定格式，转换失败时返回null
	 * 
	 * @param value 日期字符串
	 * @param formatString "yyyy-MM-dd HH:mm:ss"等支持的格式
	 * @return 转换后的日期对象，转换失败时返回null
	 */
    public static Date getDate(String value, String formatString) {
        return DateOps.getDate(value, formatString);
    }

/**
	 * 将字符串转换为日期对象，支持自动格式识别或指定格式
	 * @param value 日期字符串
	 * @param isAutoConvert 是否根据输入的值,自动猜测时间格式并转换 ,支持:DateFormat中所列出的常量格式类型的自动猜测转换
	 * @return 转换后的日期对象
	 */
    public static Date getDate(String value,boolean isAutoConvert) {
        return DateOps.getDate(value, isAutoConvert);
    }

/** 默认转换自动转换日期格式支持的格式
	 * @param value
	 * @return
	 */
    public static Date getDate(String value) {
        return DateOps.getDate(value);
    }

/*************************************
	 * 字符串转为时间
	 **************************************/
    public static String formatToDateString(Date date) {
        return DateOps.formatToDateString(date);
    }

/**
	 *
	 * formatString "yyyy-MM-dd HH:mm:ss"
	 * @return
	 */
    public static String formatToDateTimeString(Date date) {
        return DateOps.formatToDateTimeString(date);
    }

/**
	 * 获取两个日期之间的日期(并且将每天的时间格式化为0点)
	 * @param beginDate
	 * @param endDate
	 * @param isContainsBeginDate 是否包含开始时间
	 * @param isContainsEndDate 是否包含结束时间
	 * @return
	 */
    public static List<Date> getRangeItems(Date beginDate, Date endDate,boolean isContainsBeginDate,boolean isContainsEndDate) {
        return DateOps.getRangeItems(beginDate, endDate, isContainsBeginDate, isContainsEndDate);
    }

/**
	 * 1. 获取两个日期之间的日期(并且将每天的时间格式化为0点),默认包含开始和结束时间
	 * 2. 结束时间可以大于等于或者小于开始时间，返回的时间不重复
	 * @param beginDate
	 * @param endDate
	 * @return
	 */
    public static List<Date> getRangeItems(Date beginDate, Date endDate) {
        return DateOps.getRangeItems(beginDate, endDate);
    }

/**
	 * 获取日期对应的数值 如 20200101 , 8位数字
	 * @param date
	 * @return
	 */
    public static int getDateNumber(Date date) {
        return DateOps.getDateNumber(date);
    }

/**
	 * 解析数值类型的日期 , 如 20200101 , 8位数字
	 * @param dateNumber
	 * @return
	 */
    public static Date getDate(int dateNumber) {
        return DateOps.getDate(dateNumber);
    }

/**
	 * 转换日期
	 * @param date
	 * @return
	 */
    public static LocalDate toLocalDate(Date date) {
        return DateOps.toLocalDate(date);
    }

/**
	 * 转换日期+时间
	 * @param date
	 * @return
	 */
    public static LocalDateTime toLocalDateTime(Date date) {
        return DateOps.toLocalDateTime(date);
    }

/**
	 * 将 LocalDate 转换为 Date
	 * @param localDate LocalDate对象
	 * @return 转换后的Date对象，如果输入为null则返回null
	 */
    public static Date toDate(LocalDate localDate) {
        return DateOps.toDate(localDate);
    }

/**
	 * 将 LocalDateTime 转换为 Date
	 * @param localDateTime LocalDateTime对象
	 * @return 转换后的Date对象，如果输入为null则返回null
	 */
    public static Date toDate(LocalDateTime localDateTime) {
        return DateOps.toDate(localDateTime);
    }

/**
	 * 计算两个日期之间的天数差
	 * @param date1 第一个日期
	 * @param date2 第二个日期
	 * @return 天数差，正数表示 date1 在 date2 之后，负数表示 date1 在 date2 之前
	 */
    public static int getDaysBetween(Date date1, Date date2) {
        return DateOps.getDaysBetween(date1, date2);
    }

/**
	 * 获取指定月份的天数
	 * @param year 年份
	 * @param month 月份（1-12）
	 * @return 指定年月的天数
	 */
    public static int getDaysInMonth(int year, int month) {
        return DateOps.getDaysInMonth(year, month);
    }

/**
	 * 判断是否为闰年
	 * @param year 年份
	 * @return 是否为闰年
	 */
    public static boolean isLeapYear(int year) {
        return DateOps.isLeapYear(year);
    }

/**
	 * 获取指定日期所在的季度
	 * @param date 指定的日期
	 * @return 季度（1-4）
	 */
    public static int getQuarter(Date date) {
        return DateOps.getQuarter(date);
    }

/**
	 * 获取指定日期所在月份的第一天
	 * @param date 指定的日期
	 * @return 月份第一天的Date对象
	 */
    public static Date getMonthStart(Date date) {
        return DateOps.getMonthStart(date);
    }

/**
	 * 获取指定日期所在月份的最后一天
	 * @param date 指定的日期
	 * @return 月份最后一天的Date对象
	 */
    public static Date getMonthEnd(Date date) {
        return DateOps.getMonthEnd(date);
    }

/**
	 * 将Date转换为Calendar
	 * @param date 输入的日期
	 * @return 转换后的Calendar对象，如果输入为null则返回null
	 */
    public static Calendar toCalendar(Date date) {
        return DateOps.toCalendar(date);
    }

/**
	 * 将Date转换为秒数（从纪元开始）
	 * @param date 输入的日期
	 * @return 秒数，如果输入为null则返回null
	 */
    public static Integer toSeconds(Date date) {
        return DateOps.toSeconds(date);
    }

/**
	 * 将Date转换为毫秒数（从纪元开始）
	 * @param date 输入的日期
	 * @return 毫秒数，如果输入为null则返回null
	 */
    public static long getMills(Date date) {
        return DateOps.getMills(date);
    }

}
