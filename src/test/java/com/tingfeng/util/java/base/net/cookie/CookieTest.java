package com.tingfeng.util.java.base.net.cookie;

import org.junit.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Cookie 解析、匹配与 InMemoryCookieJar 测试（零外网依赖）
 *
 * 覆盖：Set-Cookie 解析（Domain/Path/Expires/Max-Age 优先级/Secure/HttpOnly/SameSite/值含 =/非法输入/多 cookie）；
 * isExpired 与 creationEpochMillis；matches 的 hostOnly/子域/IP/路径边界/secure；
 * CookieJar 保存替换、过期清理、路径排序、并发访问与 clear。
 *
 * @author huitoukest
 */
public class CookieTest {

    private static final URI BASE = URI.create("http://example.com/a/b?q=1");
    private static final URI SECURE_BASE = URI.create("https://www.example.com/app/page");

    // ==================== parseSetCookie ====================

    @Test
    public void testParseBasic() {
        Cookie cookie = Cookie.parseSetCookie("sid=abc123", BASE);
        assertNotNull(cookie);
        assertEquals("sid", cookie.getName());
        assertEquals("abc123", cookie.getValue());
        assertEquals("example.com", cookie.getDomain());
        assertEquals("/a", cookie.getPath());
        assertTrue(cookie.isHostOnly());
        assertFalse(cookie.isSecure());
        assertFalse(cookie.isHttpOnly());
        assertEquals(-1L, cookie.getMaxAgeSeconds());
        assertEquals(-1L, cookie.getExpiresEpochMillis());
        assertNull(cookie.getSameSite());
        assertTrue(cookie.getCreationEpochMillis() > 0L);
        assertEquals("sid=abc123", cookie.toHeaderValue());
    }

    @Test
    public void testParseDomainPathFlagsAndSameSite() {
        Cookie cookie = Cookie.parseSetCookie(
                "  session=xyz ; Domain=.Example.COM ; Path=/app ; Secure ; HttpOnly ; SameSite=Lax ; Unknown=abc ",
                SECURE_BASE);
        assertNotNull(cookie);
        assertEquals("session", cookie.getName());
        assertEquals("xyz", cookie.getValue());
        assertEquals("example.com", cookie.getDomain());
        assertEquals("/app", cookie.getPath());
        assertFalse(cookie.isHostOnly());
        assertTrue(cookie.isSecure());
        assertTrue(cookie.isHttpOnly());
        assertEquals("Lax", cookie.getSameSite());
    }

    @Test
    public void testParseDefaultPathDerivation() {
        assertEquals("/a", pathOf("http://example.com/a/b"));
        assertEquals("/a", pathOf("http://example.com/a/"));
        assertEquals("/", pathOf("http://example.com/a"));
        assertEquals("/", pathOf("http://example.com/"));
        assertEquals("/", pathOf("http://example.com"));
        assertEquals("/", pathOf("http://example.com?x=1"));
    }

    private static String pathOf(String uri) {
        Cookie cookie = Cookie.parseSetCookie("k=v", URI.create(uri));
        assertNotNull(cookie);
        return cookie.getPath();
    }

    @Test
    public void testParseExpiresRfc1123() {
        Cookie cookie = Cookie.parseSetCookie(
                "k=v; Expires=Wed, 21 Oct 2015 07:28:00 GMT", BASE);
        assertNotNull(cookie);
        assertEquals(1445412480000L, cookie.getExpiresEpochMillis());
        assertEquals(-1L, cookie.getMaxAgeSeconds());
        assertTrue(cookie.isExpired(1445412480000L));
        assertFalse(cookie.isExpired(1445412479999L));
    }

    @Test
    public void testParseExpiresOtherFormatsAndInvalid() {
        Cookie utc = Cookie.parseSetCookie("k=v; Expires=Sun, 06 Nov 1994 08:49:37 UTC", BASE);
        assertNotNull(utc);
        assertEquals(784111777000L, utc.getExpiresEpochMillis());

        Cookie netscape = Cookie.parseSetCookie("k=v; Expires=Wednesday, 09-Jun-2021 10:18:14 GMT", BASE);
        assertNotNull(netscape);
        assertEquals(1623233894000L, netscape.getExpiresEpochMillis());

        Cookie invalid = Cookie.parseSetCookie("k=v; Expires=not-a-date; Max-Age=oops", BASE);
        assertNotNull(invalid);
        assertEquals(-1L, invalid.getExpiresEpochMillis());
        assertEquals(-1L, invalid.getMaxAgeSeconds());
        assertFalse(invalid.isExpired(System.currentTimeMillis() + 100000L));
    }

    @Test
    public void testParseMaxAgePriorityOverExpires() {
        Cookie futureByMaxAge = Cookie.parseSetCookie(
                "k=v; Max-Age=3600; Expires=Wed, 21 Oct 2015 07:28:00 GMT", BASE);
        assertNotNull(futureByMaxAge);
        assertEquals(3600L, futureByMaxAge.getMaxAgeSeconds());
        assertFalse(futureByMaxAge.isExpired(System.currentTimeMillis()));

        Cookie expiredByMaxAge = Cookie.parseSetCookie(
                "k=v; Max-Age=0; Expires=Wed, 21 Oct 2099 07:28:00 GMT", BASE);
        assertNotNull(expiredByMaxAge);
        assertEquals(0L, expiredByMaxAge.getMaxAgeSeconds());
        assertTrue(expiredByMaxAge.isExpired(System.currentTimeMillis()));
    }

    @Test
    public void testIsExpiredWithCreationTime() {
        Cookie c = Cookie.builder("k", "v")
                .domain("example.com")
                .maxAgeSeconds(10L)
                .creationEpochMillis(1000L)
                .build();
        assertFalse(c.isExpired(10999L));
        assertTrue(c.isExpired(11000L));

        Cookie byExpires = Cookie.builder("k", "v")
                .domain("example.com")
                .expiresEpochMillis(2000L)
                .creationEpochMillis(1000L)
                .build();
        assertFalse(byExpires.isExpired(1999L));
        assertTrue(byExpires.isExpired(2000L));

        Cookie zero = Cookie.builder("k", "v").domain("example.com").maxAgeSeconds(0L).build();
        assertTrue(zero.isExpired(0L));
    }

    @Test
    public void testParseValueContainsEqualsAndEmptyValue() {
        Cookie cookie = Cookie.parseSetCookie("token=a=b=c==", BASE);
        assertNotNull(cookie);
        assertEquals("token", cookie.getName());
        assertEquals("a=b=c==", cookie.getValue());
        assertEquals("token=a=b=c==", cookie.toHeaderValue());

        Cookie empty = Cookie.parseSetCookie("empty=", BASE);
        assertNotNull(empty);
        assertEquals("", empty.getValue());
    }

    @Test
    public void testParseInvalidInputs() {
        assertNull(Cookie.parseSetCookie(null, BASE));
        assertNull(Cookie.parseSetCookie("k=v", null));
        assertNull(Cookie.parseSetCookie("", BASE));
        assertNull(Cookie.parseSetCookie("   ", BASE));
        assertNull(Cookie.parseSetCookie("noequals", BASE));
        assertNull(Cookie.parseSetCookie("=value", BASE));
        assertNull(Cookie.parseSetCookie("bad name=value", BASE));
        assertNull(Cookie.parseSetCookie("; Domain=example.com", BASE));
    }

    @Test
    public void testParseMultipleCookies() {
        String[] headers = {
                "a=1; Path=/; HttpOnly",
                "b=2; Domain=.example.com; Path=/a/b; Secure; Max-Age=600"
        };
        List<Cookie> parsed = new ArrayList<Cookie>();
        for (String header : headers) {
            Cookie c = Cookie.parseSetCookie(header, BASE);
            assertNotNull(c);
            parsed.add(c);
        }
        assertEquals(2, parsed.size());
        assertEquals("a", parsed.get(0).getName());
        assertEquals("1", parsed.get(0).getValue());
        assertTrue(parsed.get(0).isHostOnly());
        assertTrue(parsed.get(0).isHttpOnly());
        assertEquals("b", parsed.get(1).getName());
        assertEquals("2", parsed.get(1).getValue());
        assertFalse(parsed.get(1).isHostOnly());
        assertTrue(parsed.get(1).isSecure());
        assertEquals(600L, parsed.get(1).getMaxAgeSeconds());
    }

    @Test
    public void testEqualsAndHashCodeByIdentity() {
        Cookie c1 = Cookie.builder("k", "v1").domain("EXAMPLE.COM").path("/a").hostOnly(true).build();
        Cookie c2 = Cookie.builder("k", "v2").domain("example.com").path("/a").hostOnly(true).build();
        Cookie c3 = Cookie.builder("k", "v1").domain("example.com").path("/a").hostOnly(false).build();
        Cookie c4 = Cookie.builder("k", "v1").domain("example.com").path("/b").hostOnly(true).build();
        assertEquals(c1, c2);
        assertEquals(c1.hashCode(), c2.hashCode());
        assertFalse(c1.equals(c3));
        assertFalse(c1.equals(c4));
        assertFalse(c1.toString().contains("v1"));
    }

    // ==================== matches ====================

    @Test
    public void testMatchesHostOnlyAndDomain() {
        Cookie hostOnly = Cookie.parseSetCookie("k=v", BASE);
        assertTrue(hostOnly.matches(URI.create("http://example.com/a/b")));
        assertTrue(hostOnly.matches(URI.create("https://example.com/a/b")));
        assertFalse(hostOnly.matches(URI.create("http://sub.example.com/a/b")));
        assertFalse(hostOnly.matches(URI.create("ftp://example.com/")));
        assertFalse(hostOnly.matches(null));

        Cookie domain = Cookie.parseSetCookie("k=v; Domain=example.com", BASE);
        assertTrue(domain.matches(URI.create("http://example.com/a/b")));
        assertTrue(domain.matches(URI.create("http://sub.example.com/a/b")));
        assertTrue(domain.matches(URI.create("http://a.b.example.com/a/b")));
        assertFalse(domain.matches(URI.create("http://notexample.com/a/b")));
        assertFalse(domain.matches(URI.create("http://example.com.evil.com/a/b")));
    }

    @Test
    public void testMatchesIpLiteralNotSubdomain() {
        Cookie ip = Cookie.builder("k", "v").domain("0.0.1").hostOnly(false).build();
        assertFalse(ip.matches(URI.create("http://127.0.0.1/")));
        Cookie ipv6 = Cookie.builder("k", "v").domain("::1").hostOnly(false).build();
        assertFalse(ipv6.matches(URI.create("http://[::1]/")));
        Cookie exactIp = Cookie.builder("k", "v").domain("127.0.0.1").hostOnly(true).build();
        assertTrue(exactIp.matches(URI.create("http://127.0.0.1/")));
    }

    @Test
    public void testMatchesPathBoundaries() {
        Cookie c = Cookie.builder("k", "v").domain("example.com").path("/a").build();
        assertTrue(c.matches(URI.create("http://example.com/a")));
        assertTrue(c.matches(URI.create("http://example.com/a/")));
        assertTrue(c.matches(URI.create("http://example.com/a/b?x=1")));
        assertFalse(c.matches(URI.create("http://example.com/ab")));
        assertFalse(c.matches(URI.create("http://example.com/")));

        Cookie dir = Cookie.builder("k", "v").domain("example.com").path("/a/").build();
        assertTrue(dir.matches(URI.create("http://example.com/a/b")));
        assertFalse(dir.matches(URI.create("http://example.com/a")));
        assertFalse(dir.matches(URI.create("http://example.com/a2/b")));

        Cookie root = Cookie.builder("k", "v").domain("example.com").path("/").build();
        assertTrue(root.matches(URI.create("http://example.com/anything")));
        assertTrue(root.matches(URI.create("http://example.com")));
    }

    @Test
    public void testMatchesSecure() {
        Cookie secure = Cookie.builder("k", "v").domain("example.com").secure(true).build();
        assertTrue(secure.matches(URI.create("https://example.com/")));
        assertFalse(secure.matches(URI.create("http://example.com/")));
        Cookie plain = Cookie.builder("k", "v").domain("example.com").secure(false).build();
        assertTrue(plain.matches(URI.create("http://example.com/")));
        assertTrue(plain.matches(URI.create("https://example.com/")));
    }

    // ==================== InMemoryCookieJar ====================

    @Test
    public void testJarSaveReplaceExpiryAndClear() {
        InMemoryCookieJar jar = new InMemoryCookieJar();
        jar.saveCookies(BASE, null);
        jar.saveCookies(BASE, Collections.<Cookie>emptyList());
        assertEquals(0, jar.size());

        Cookie first = Cookie.builder("sid", "1").domain("example.com").path("/").hostOnly(true).build();
        jar.saveCookies(BASE, Collections.singletonList(first));
        assertEquals(1, jar.size());
        assertEquals("1", jar.getCookies(BASE).get(0).getValue());

        Cookie replacement = Cookie.builder("sid", "2").domain("example.com").path("/").hostOnly(true).build();
        jar.saveCookies(BASE, Arrays.asList(replacement, null));
        assertEquals(1, jar.size());
        assertEquals("2", jar.getCookies(BASE).get(0).getValue());

        // 不同身份（path 不同）独立存储
        Cookie otherPath = Cookie.builder("sid", "3").domain("example.com").path("/a").hostOnly(true).build();
        jar.saveCookies(BASE, Collections.singletonList(otherPath));
        assertEquals(2, jar.size());

        // 新 cookie 已过期时移除旧条目
        Cookie expired = Cookie.builder("sid", "4").domain("example.com").path("/a")
                .hostOnly(true).maxAgeSeconds(0L).build();
        jar.saveCookies(BASE, Collections.singletonList(expired));
        assertEquals(1, jar.size());

        jar.clear();
        assertEquals(0, jar.size());
        assertTrue(jar.getCookies(BASE).isEmpty());
    }

    @Test
    public void testJarGetMatchesSortsByPathLengthAndReturnsImmutable() {
        InMemoryCookieJar jar = new InMemoryCookieJar();
        Cookie root = Cookie.builder("a", "1").domain("example.com").path("/").hostOnly(false).build();
        Cookie mid = Cookie.builder("b", "2").domain("example.com").path("/a").hostOnly(false).build();
        Cookie deep = Cookie.builder("c", "3").domain("example.com").path("/a/b/c").hostOnly(false).build();
        Cookie secure = Cookie.builder("d", "4").domain("example.com").path("/a/b")
                .hostOnly(false).secure(true).build();
        Cookie otherDomain = Cookie.builder("e", "5").domain("other.com").path("/a").hostOnly(false).build();
        jar.saveCookies(BASE, Arrays.asList(root, mid, deep, secure, otherDomain));

        List<Cookie> http = jar.getCookies(URI.create("http://sub.example.com/a/b/c/page"));
        assertEquals(3, http.size());
        assertEquals("c", http.get(0).getName());
        assertEquals("b", http.get(1).getName());
        assertEquals("a", http.get(2).getName());

        List<Cookie> https = jar.getCookies(URI.create("https://sub.example.com/a/b/c/page"));
        assertEquals(4, https.size());
        assertEquals("c", https.get(0).getName());
        assertEquals("d", https.get(1).getName());
        assertEquals("b", https.get(2).getName());
        assertEquals("a", https.get(3).getName());

        try {
            http.add(root);
            fail("expected immutable result");
        } catch (UnsupportedOperationException expected) {
            // 返回不可变副本
        }

        assertTrue(jar.getCookies(null).isEmpty());
    }

    @Test
    public void testJarRemovesExpiredOnRead() {
        InMemoryCookieJar jar = new InMemoryCookieJar();
        Cookie shortLived = Cookie.builder("tmp", "v").domain("example.com").path("/")
                .maxAgeSeconds(1L).creationEpochMillis(System.currentTimeMillis() - 10000L).build();
        Cookie session = Cookie.builder("perm", "v").domain("example.com").path("/").build();
        jar.saveCookies(BASE, Arrays.asList(shortLived, session));
        assertEquals(1, jar.getCookies(BASE).size());
        assertEquals("perm", jar.getCookies(BASE).get(0).getName());
        assertEquals(1, jar.size());
    }

    @Test
    public void testJarConcurrentAccess() throws Exception {
        final InMemoryCookieJar jar = new InMemoryCookieJar();
        final int identities = 40;
        final int threads = 4;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();

        for (int t = 0; t < threads; t++) {
            final int offset = t;
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        start.await();
                        for (int i = 0; i < 100; i++) {
                            int index = (offset * 10 + i) % identities;
                            Cookie c = Cookie.builder("k" + index, "v" + i)
                                    .domain("example.com").path("/").build();
                            jar.saveCookies(BASE, Collections.singletonList(c));
                            jar.getCookies(BASE);
                        }
                    } catch (Throwable e) {
                        error.compareAndSet(null, e);
                    } finally {
                        done.countDown();
                    }
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdownNow();
        assertNull("concurrent error: " + error.get(), error.get());
        assertEquals(identities, jar.size());
        assertEquals(identities, jar.getCookies(BASE).size());
    }
}
