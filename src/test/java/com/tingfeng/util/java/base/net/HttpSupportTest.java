package com.tingfeng.util.java.base.net;

import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * HttpHeaders / MediaType / ResponseMeta 等纯工具测试
 */
public class HttpSupportTest {

    @Test
    public void testHeadersCaseInsensitiveAndMultiValue() {
        HttpHeaders headers = HttpHeaders.builder()
                .set("Content-Type", "text/plain")
                .add("Set-Cookie", "a=1")
                .add("Set-Cookie", "b=2")
                .set("content-type", "application/json")
                .build();
        Assert.assertEquals(1, headers.getAll("Content-Type").size());
        Assert.assertEquals("application/json", headers.get("content-type"));
        Assert.assertEquals(2, headers.getAll("set-cookie").size());
        Assert.assertEquals("a=1", headers.getAll("SET-COOKIE").get(0));
        Assert.assertTrue(headers.contains("CONTENT-TYPE"));
        Assert.assertTrue(headers.getAll("missing").isEmpty());
        Assert.assertNull(headers.get("missing"));
    }

    @Test
    public void testHeadersFromMapIgnoresNullKeyAndImmutable() {
        Map<String, List<String>> source = new HashMap<String, List<String>>();
        source.put(null, Arrays.asList("HTTP/1.1 200 OK"));
        source.put("X-A", Arrays.asList("1", "2"));
        HttpHeaders headers = HttpHeaders.fromMap(source);
        Assert.assertEquals(1, headers.size());
        Assert.assertEquals(Arrays.asList("1", "2"), headers.getAll("x-a"));
        try {
            headers.getAll("x-a").add("3");
            Assert.fail("headers values must be immutable");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    @Test
    public void testHeadersBuilderRemove() {
        HttpHeaders headers = HttpHeaders.builder()
                .set("Authorization", "Bearer x")
                .set("X-A", "1")
                .remove("authorization")
                .build();
        Assert.assertFalse(headers.contains("Authorization"));
        Assert.assertTrue(headers.contains("x-a"));
    }

    @Test
    public void testHeadersRejectInjection() {
        try {
            HttpHeaders.builder().set("X-A", "a\r\nX-B: b");
            Assert.fail("header value with CR/LF should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HttpHeaders.builder().set("X-A\r\n", "a");
            Assert.fail("header name with CR/LF should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void testMediaTypeParse() {
        MediaType type = MediaType.parse("Application/JSON; Charset=\"UTF-8\"; foo=bar");
        Assert.assertNotNull(type);
        Assert.assertEquals("application", type.getType());
        Assert.assertEquals("json", type.getSubtype());
        Assert.assertEquals(StandardCharsets.UTF_8, type.getCharset());
        Assert.assertEquals("bar", type.getParameter("FOO"));
        Assert.assertEquals(Charset.forName("UTF-8"), type.getCharsetOrDefault(StandardCharsets.ISO_8859_1));
    }

    @Test
    public void testMediaTypeInvalidAndDefaults() {
        Assert.assertNull(MediaType.parse(null));
        Assert.assertNull(MediaType.parse("  "));
        Assert.assertNull(MediaType.parse("invalid"));
        MediaType noCharset = MediaType.parse("text/plain");
        Assert.assertNotNull(noCharset);
        Assert.assertNull(noCharset.getCharset());
        Assert.assertEquals(StandardCharsets.UTF_8, noCharset.getCharsetOrDefault(StandardCharsets.UTF_8));
        MediaType invalidCharset = MediaType.parse("text/plain; charset=not-a-charset");
        Assert.assertNotNull(invalidCharset);
        Assert.assertNull(invalidCharset.getCharset());
    }

    @Test
    public void testResponseMetaAndExceptions() {
        HttpHeaders headers = HttpHeaders.builder().set("X-A", "1").build();
        ResponseMeta meta = new ResponseMeta(200, headers, MediaType.parse("text/plain"), null, "http://x");
        Assert.assertEquals(200, meta.getStatus());
        Assert.assertEquals("1", meta.getHeader("x-a"));
        Assert.assertEquals("http://x", meta.getFinalUrl());
        HttpStatusException e = new HttpStatusException(404, headers,
                MediaType.parse("text/plain"), "http://x");
        Assert.assertEquals(404, e.getStatus());
        Assert.assertEquals("1", e.getHeaders().get("X-A"));
        Assert.assertTrue(e.getMessage().contains("404"));
    }
}
