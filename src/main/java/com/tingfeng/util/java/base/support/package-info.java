/**
 * 支撑全项目工具开发的横切基础设施包。
 *
 * <p>定位：为工具实现与测试提供通用支撑能力，不承载具体业务/领域工具；只依赖 JDK（以及
 * {@code support.log} 内可选的 SLF4J 门面），不依赖项目内其他领域包，避免形成反向依赖。</p>
 *
 * <ul>
 *   <li>{@code support.log}：统一日志门面 {@code LogUtils}；</li>
 *   <li>{@code support.exception}：项目通用异常体系；</li>
 *   <li>{@code support.test}：并发测试、超时、死锁检测等测试支持工具与模型（同时面向外部使用者）；</li>
 *   <li>{@code support.stopwatch}：计时工具 {@code StopWatch}。</li>
 * </ul>
 */
package com.tingfeng.util.java.base.support;
