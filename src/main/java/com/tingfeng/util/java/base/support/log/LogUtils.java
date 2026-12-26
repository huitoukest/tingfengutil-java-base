package com.tingfeng.util.java.base.support.log;

import java.io.PrintStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 日志工具类
 * <p>
 * 统一日志门面：
 * - SLF4J 可用时：委托给 SLF4J（工程内由 slf4j-log4j12 绑定到 Log4j）
 * - SLF4J 不可用时：回退到 JDK 标准输出（DEBUG/INFO/WARN 用 System.out，ERROR 用 System.err）
 * <p>
 * 提供场景化日志方法和通用日志方法
 */
public final class LogUtils {

    private static final String SLF4J_LOGGER_CLASS = "org.slf4j.Logger";
    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private static final String PARAM_SEPARATOR = ", ";
    private static final String PARAMS_SUFFIX_PREFIX = " with params: ";
    private static final String TAG_FORMAT = "[%s] %s";

    private static final String METHOD_ENTER_PATTERN = "[ENTER] %s.%s()%s";
    private static final String METHOD_RETURN_PATTERN = "[RETURN] %s.%s() => %s";
    private static final String BIZ_PATTERN = "[BIZ] %s";
    private static final String PERF_PATTERN = "[PERF] %s took %d ms";
    private static final String PERF_SLOW_PATTERN = "[PERF] %s took %d ms (slow)";
    private static final long SLOW_OPERATION_THRESHOLD_MS = 1000L;

    private static final boolean HAS_SLF4J;
    private static final org.slf4j.Logger SLF4J_LOGGER;

    static {
        HAS_SLF4J = checkSlf4j();
        SLF4J_LOGGER = HAS_SLF4J ? org.slf4j.LoggerFactory.getLogger(LogUtils.class) : null;
    }

    private enum Level {
        DEBUG,
        INFO,
        WARN,
        ERROR;

        String tag() {
            return "[" + name() + "]";
        }

        PrintStream fallbackStream() {
            return this == ERROR ? System.err : System.out;
        }
    }

    private static boolean checkSlf4j() {
        try {
            Class.forName(SLF4J_LOGGER_CLASS);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    // ==================== 基础日志方法 ====================

    public static boolean isDebugEnabled() {
        return isEnabled(Level.DEBUG);
    }

    public static boolean isInfoEnabled() {
        return isEnabled(Level.INFO);
    }

    public static boolean isWarnEnabled() {
        return isEnabled(Level.WARN);
    }

    public static boolean isErrorEnabled() {
        return isEnabled(Level.ERROR);
    }

    private static boolean isEnabled(Level level) {
        if (!HAS_SLF4J) {
            return true;
        }
        switch (level) {
            case DEBUG:
                return SLF4J_LOGGER.isDebugEnabled();
            case INFO:
                return SLF4J_LOGGER.isInfoEnabled();
            case WARN:
                return SLF4J_LOGGER.isWarnEnabled();
            case ERROR:
                return SLF4J_LOGGER.isErrorEnabled();
            default:
                return true;
        }
    }

    public static void debug(String msg) {
        logInternal(Level.DEBUG, msg, null);
    }

    public static void debug(String format, Object... args) {
        // 级别关闭时不进行 String.format 与参数 toString 求值
        if (!isDebugEnabled()) {
            return;
        }
        logInternal(Level.DEBUG, String.format(format, args), null);
    }

    public static void debug(String msg, Throwable t) {
        logInternal(Level.DEBUG, msg, t);
    }

    public static void info(String msg) {
        logInternal(Level.INFO, msg, null);
    }

    public static void info(String format, Object... args) {
        if (!isInfoEnabled()) {
            return;
        }
        logInternal(Level.INFO, String.format(format, args), null);
    }

    public static void warn(String msg) {
        logInternal(Level.WARN, msg, null);
    }

    public static void warn(String format, Object... args) {
        if (!isWarnEnabled()) {
            return;
        }
        logInternal(Level.WARN, String.format(format, args), null);
    }

    public static void warn(String msg, Throwable t) {
        logInternal(Level.WARN, msg, t);
    }

    public static void error(String msg) {
        logInternal(Level.ERROR, msg, null);
    }

    public static void error(String format, Object... args) {
        if (!isErrorEnabled()) {
            return;
        }
        logInternal(Level.ERROR, String.format(format, args), null);
    }

    public static void error(String msg, Throwable t) {
        logInternal(Level.ERROR, msg, t);
    }

    // ==================== 场景化日志方法 ====================

    /**
     * 方法入口日志
     */
    public static void methodEnter(String className, String method, Object... params) {
        if (!isDebugEnabled()) {
            return;
        }
        String paramsInfo = (params == null || params.length == 0)
                ? ""
                : PARAMS_SUFFIX_PREFIX + formatParams(params);
        debug(String.format(METHOD_ENTER_PATTERN, className, method, paramsInfo));
    }

    /**
     * 方法返回日志
     */
    public static void methodReturn(String className, String method, Object result) {
        if (!isDebugEnabled()) {
            return;
        }
        debug(String.format(METHOD_RETURN_PATTERN, className, method, result));
    }

    /**
     * 业务操作日志
     */
    public static void biz(String msg) {
        if (!isInfoEnabled()) {
            return;
        }
        info(String.format(BIZ_PATTERN, msg));
    }

    public static void biz(String format, Object... args) {
        if (!isInfoEnabled()) {
            return;
        }
        biz(String.format(format, args));
    }

    /**
     * 性能日志
     */
    public static void performance(String operation, long costMs) {
        if (costMs > SLOW_OPERATION_THRESHOLD_MS) {
            if (!isWarnEnabled()) {
                return;
            }
            warn(String.format(PERF_SLOW_PATTERN, operation, costMs));
        } else {
            if (!isDebugEnabled()) {
                return;
            }
            debug(String.format(PERF_PATTERN, operation, costMs));
        }
    }

    /**
     * 调试日志（带标签）
     */
    public static void debugWithTag(String tag, String msg) {
        if (!isDebugEnabled()) {
            return;
        }
        debug(String.format(TAG_FORMAT, tag, msg));
    }

    /**
     * 调试日志（带标签和格式化）
     */
    public static void debugWithTag(String tag, String format, Object... args) {
        if (!isDebugEnabled()) {
            return;
        }
        debug(String.format(TAG_FORMAT, tag, String.format(format, args)));
    }

    /**
     * 通用的带级别前缀的日志
     */
    public static void log(String level, String msg) {
        logInternal(parseLevel(level), msg, null);
    }

    // ==================== 私有辅助方法 ====================

    private static void logInternal(Level level, String msg, Throwable t) {
        if (!HAS_SLF4J) {
            PrintStream stream = level.fallbackStream();
            stream.println(format(level, msg));
            if (t != null) {
                t.printStackTrace(stream);
            }
            return;
        }
        if (!isEnabled(level)) {
            return;
        }
        logToSlf4j(level, msg, t);
    }

    private static void logToSlf4j(Level level, String msg, Throwable t) {
        switch (level) {
            case DEBUG:
                if (t == null) {
                    SLF4J_LOGGER.debug(msg);
                } else {
                    SLF4J_LOGGER.debug(msg, t);
                }
                break;
            case INFO:
                if (t == null) {
                    SLF4J_LOGGER.info(msg);
                } else {
                    SLF4J_LOGGER.info(msg, t);
                }
                break;
            case WARN:
                if (t == null) {
                    SLF4J_LOGGER.warn(msg);
                } else {
                    SLF4J_LOGGER.warn(msg, t);
                }
                break;
            case ERROR:
                if (t == null) {
                    SLF4J_LOGGER.error(msg);
                } else {
                    SLF4J_LOGGER.error(msg, t);
                }
                break;
            default:
                throw new IllegalArgumentException("Unsupported log level: " + level);
        }
    }

    private static Level parseLevel(String level) {
        if (level != null) {
            String normalized = level.trim().toUpperCase(Locale.ROOT);
            for (Level candidate : Level.values()) {
                if (candidate.name().equals(normalized)) {
                    return candidate;
                }
            }
        }
        return Level.INFO;
    }

    private static String format(Level level, String msg) {
        String dateTime = LocalDateTime.now().format(TIMESTAMP_FORMATTER);
        return dateTime + " " + level.tag() + " " + msg;
    }

    private static String formatParams(Object... params) {
        if (params == null || params.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < params.length; i++) {
            if (i > 0) {
                sb.append(PARAM_SEPARATOR);
            }
            sb.append(params[i]);
        }
        return sb.toString();
    }

    private LogUtils() {
        // 私有构造器，禁止实例化
    }
}
