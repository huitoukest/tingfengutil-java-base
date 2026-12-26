/**
 * 统一日志支撑包。
 *
 * <p>{@link com.tingfeng.util.java.base.support.log.LogUtils} 是全项目唯一日志入口：
 * 有 SLF4J 时委托 SLF4J，无 SLF4J 时回退到标准输出；时间戳格式化自带，不依赖项目其他包，
 * 保持为零依赖叶子，避免与业务工具形成循环依赖。</p>
 */
package com.tingfeng.util.java.base.support.log;
