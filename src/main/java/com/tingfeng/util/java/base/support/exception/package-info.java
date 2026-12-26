/**
 * 项目通用异常体系（所有工具模块共享的非受检异常基类 {@code BaseException} 及常用子类）。
 *
 * <p>本包为最底层支撑包，只依赖 JDK，不依赖任何领域包；领域异常（如网络、SOAP、重试）
 * 继承 {@link com.tingfeng.util.java.base.support.exception.BaseException} 并留在各自领域包内。</p>
 */
package com.tingfeng.util.java.base.support.exception;
