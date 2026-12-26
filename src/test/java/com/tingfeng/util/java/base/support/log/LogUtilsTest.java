package com.tingfeng.util.java.base.support.log;

import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.junit.Assert;
import org.junit.Test;

/**
 * LogUtils 惰性格式化与级别开关行为测试。
 */
public class LogUtilsTest {

    /**
     * 若被格式化会抛错的参数对象，用于验证级别关闭时不触发 toString。
     */
    private static final class ExplodingArg {
        @Override
        public String toString() {
            throw new AssertionError("参数不应在日志级别关闭时被格式化");
        }
    }

    @Test
    public void formatOverloadsSkipFormattingWhenLevelDisabled() {
        Logger logger = Logger.getLogger(LogUtils.class);
        Level original = logger.getLevel();
        try {
            logger.setLevel(Level.INFO);
            Assert.assertFalse(LogUtils.isDebugEnabled());
            Assert.assertTrue(LogUtils.isInfoEnabled());
            Assert.assertTrue(LogUtils.isWarnEnabled());
            Assert.assertTrue(LogUtils.isErrorEnabled());

            ExplodingArg arg = new ExplodingArg();
            LogUtils.debug("debug %s", arg);
            LogUtils.methodEnter("C", "m", arg);
            LogUtils.methodReturn("C", "m", arg);
            LogUtils.performance("op", 10L);
            LogUtils.debugWithTag("tag", "msg %s", arg);

            logger.setLevel(Level.ERROR);
            Assert.assertFalse(LogUtils.isInfoEnabled());
            Assert.assertFalse(LogUtils.isWarnEnabled());
            Assert.assertTrue(LogUtils.isErrorEnabled());
            LogUtils.warn("warn %s", arg);
            LogUtils.biz("biz %s", arg);
            LogUtils.performance("slow-op", 5000L);
        } finally {
            logger.setLevel(original);
        }
    }

    @Test
    public void enabledLevelsStillFormatAndLog() {
        Logger logger = Logger.getLogger(LogUtils.class);
        Level original = logger.getLevel();
        try {
            logger.setLevel(Level.DEBUG);
            Assert.assertTrue(LogUtils.isDebugEnabled());
            LogUtils.debug("debug %s", "ok");
            LogUtils.debugWithTag("tag", "msg %s", "ok");
            LogUtils.methodEnter("C", "m", "p1", "p2");
            LogUtils.methodReturn("C", "m", "result");
            LogUtils.performance("op", 5L);
            LogUtils.biz("biz %s", "ok");
            LogUtils.info("info %s", "ok");
            LogUtils.warn("warn %s", "ok");
            LogUtils.error("error %s", "ok");
        } finally {
            logger.setLevel(original);
        }
    }
}
