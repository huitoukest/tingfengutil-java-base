package com.tingfeng.util.java.base.net.cookie;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * 线程安全的内存 CookieJar（Java 8，零第三方依赖）
 *
 * 使用 synchronized 保护内部 cookie 列表；保存与查询时均按当前时间清理过期 cookie；
 * 按 (name, domain, path, hostOnly) 身份替换旧条目；查询返回按 path 长度降序排列的不可变副本。
 *
 * @author huitoukest
 */
public class InMemoryCookieJar implements CookieJar {

    private final List<Cookie> cookies = new ArrayList<Cookie>();

    @Override
    public synchronized List<Cookie> getCookies(URI uri) {
        if (uri == null) {
            return Collections.emptyList();
        }
        long now = System.currentTimeMillis();
        removeExpired(now);
        List<Cookie> matched = new ArrayList<Cookie>();
        for (Cookie cookie : cookies) {
            if (cookie.matches(uri)) {
                matched.add(cookie);
            }
        }
        Collections.sort(matched, new Comparator<Cookie>() {
            @Override
            public int compare(Cookie left, Cookie right) {
                return right.getPath().length() - left.getPath().length();
            }
        });
        return Collections.unmodifiableList(matched);
    }

    @Override
    public synchronized void saveCookies(URI uri, List<Cookie> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        removeExpired(now);
        for (Cookie cookie : incoming) {
            if (cookie == null) {
                continue;
            }
            removeByIdentity(cookie);
            if (!cookie.isExpired(now)) {
                cookies.add(cookie);
            }
        }
    }

    /**
     * 清空全部 cookie
     */
    public synchronized void clear() {
        cookies.clear();
    }

    /**
     * @return 当前存储的 cookie 数量（调用瞬间未过期的数量）
     */
    public synchronized int size() {
        removeExpired(System.currentTimeMillis());
        return cookies.size();
    }

    private void removeExpired(long now) {
        Iterator<Cookie> iterator = cookies.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().isExpired(now)) {
                iterator.remove();
            }
        }
    }

    private void removeByIdentity(Cookie target) {
        Iterator<Cookie> iterator = cookies.iterator();
        while (iterator.hasNext()) {
            if (target.equals(iterator.next())) {
                iterator.remove();
            }
        }
    }
}
