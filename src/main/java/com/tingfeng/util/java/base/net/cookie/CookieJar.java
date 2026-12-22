package com.tingfeng.util.java.base.net.cookie;

import java.net.URI;
import java.util.List;

/**
 * HTTP Cookie 存储接口
 *
 * 负责保存响应中的 cookie 并按请求 URI 取出适用 cookie；
 * 线程安全性由具体实现负责，调用方可自定义实现以接入持久化存储（如磁盘、数据库）。
 *
 * @author huitoukest
 */
public interface CookieJar {

    /**
     * 查询适用于目标 URI 的未过期 cookie
     *
     * @param uri 请求 URI，为 null 时返回空列表
     * @return 适用的 cookie 列表（建议按路径长度降序，长路径优先）
     */
    List<Cookie> getCookies(URI uri);

    /**
     * 保存响应携带的 cookie，按 cookie 身份替换已有条目并清理过期条目
     *
     * @param uri     产生 cookie 的响应请求 URI
     * @param cookies 待保存 cookie 列表，null 或空时忽略
     */
    void saveCookies(URI uri, List<Cookie> cookies);
}
