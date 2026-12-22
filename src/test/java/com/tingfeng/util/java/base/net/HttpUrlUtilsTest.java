package com.tingfeng.util.java.base.net;

import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * HttpUrlUtils 工具类测试（纯函数边界 + O(n) 性能断言，零外网依赖）
 *
 * 覆盖：encode/decode 中英文、空格(+)、中文、null、非法 charset；
 * appendQuery/appendQueryRaw 的 ?、&amp;、#fragment、null url/params/value、编码；
 * parseQuery 单次扫描解析、= 在值中、重复 key、顺序、解码与 50000 对性能断言；
 * concat 各分支与斜杠规范化。
 *
 * @author huitoukest
 */
public class HttpUrlUtilsTest {

    // ==================== encode / decode ====================

    @Test
    public void testEncodeNullValue() {
        assertNull(HttpUrlUtils.encode(null, null));
        assertNull(HttpUrlUtils.encode(null, StandardCharsets.ISO_8859_1));
    }

    @Test
    public void testEncodeDefaultCharsetAndSpace() {
        // null charset 默认 UTF-8，空格按 URLEncoder 规则编码为 +
        assertEquals("hello+world", HttpUrlUtils.encode("hello world", null));
        assertEquals("a%2Bb%3Dc%26d", HttpUrlUtils.encode("a+b=c&d", StandardCharsets.UTF_8));
    }

    @Test
    public void testEncodeChinese() {
        String expected = "%E4%B8%AD%E6%96%87+%E5%80%BC";
        assertEquals(expected, HttpUrlUtils.encode("中文 值", null));
        assertEquals(expected, HttpUrlUtils.encode("中文 值", StandardCharsets.UTF_8));
    }

    @Test
    public void testEncodeCustomCharset() {
        Charset gbk = Charset.forName("GBK");
        String encoded = HttpUrlUtils.encode("中文", gbk);
        assertEquals("%D6%D0%CE%C4", encoded);
        assertEquals("中文", HttpUrlUtils.decode(encoded, gbk));
    }

    @Test
    public void testDecodeNullValue() {
        assertNull(HttpUrlUtils.decode(null, null));
        assertNull(HttpUrlUtils.decode(null, StandardCharsets.UTF_8));
    }

    @Test
    public void testDecodeChineseAndPlus() {
        assertEquals("中文 值", HttpUrlUtils.decode("%E4%B8%AD%E6%96%87+%E5%80%BC", null));
        assertEquals("中文 值", HttpUrlUtils.decode("%E4%B8%AD%E6%96%87+%E5%80%BC", StandardCharsets.UTF_8));
        assertEquals("a+b=c&d", HttpUrlUtils.decode("a%2Bb%3Dc%26d", StandardCharsets.UTF_8));
    }

    @Test
    public void testDecodeInvalidEscape() {
        try {
            HttpUrlUtils.decode("%ZZ", null);
            fail("expected IllegalArgumentException for malformed escape");
        } catch (IllegalArgumentException expected) {
            // URLDecoder 对非法转义序列抛 IllegalArgumentException
        }
    }

    @Test
    public void testIllegalCharset() {
        Charset unsupported = new UnsupportedTestCharset();
        try {
            HttpUrlUtils.encode("a", unsupported);
            fail("expected IllegalArgumentException for unsupported charset in encode");
        } catch (IllegalArgumentException expected) {
            // 快速失败
        }
        try {
            HttpUrlUtils.decode("a", unsupported);
            fail("expected IllegalArgumentException for unsupported charset in decode");
        } catch (IllegalArgumentException expected) {
            // 快速失败
        }
        try {
            HttpUrlUtils.appendQuery("http://x.com/p", singleParam("a", "1"), unsupported);
            fail("expected IllegalArgumentException for unsupported charset in appendQuery");
        } catch (IllegalArgumentException expected) {
            // 快速失败
        }
        try {
            HttpUrlUtils.parseQuery("a=1", true, unsupported);
            fail("expected IllegalArgumentException for unsupported charset in parseQuery");
        } catch (IllegalArgumentException expected) {
            // 快速失败
        }
        // 由调用方 Charset.forName 传入非法名称时同样是 IllegalArgumentException
        try {
            Charset.forName("not-a-charset");
            fail("expected IllegalArgumentException for illegal charset name");
        } catch (IllegalArgumentException expected) {
            // java.nio.charset 契约
        }
    }

    // ==================== appendQuery ====================

    @Test
    public void testAppendQueryNullAndEmptyParams() {
        String url = "http://x.com/p";
        assertEquals(url, HttpUrlUtils.appendQuery(url, null));
        assertEquals(url, HttpUrlUtils.appendQuery(url, Collections.<String, Object>emptyMap()));
        assertNull(HttpUrlUtils.appendQuery(null, null));
        assertNull(HttpUrlUtils.appendQuery(null, Collections.<String, Object>emptyMap()));
        // charset 为 null 时默认 UTF-8
        assertEquals("http://x.com/p?k=%E4%B8%AD%E6%96%87",
                HttpUrlUtils.appendQuery(url, singleParam("k", "中文"), null));
    }

    @Test
    public void testAppendQueryFirstParam() {
        assertEquals("http://x.com/p?a=1", HttpUrlUtils.appendQuery("http://x.com/p", singleParam("a", "1")));
        assertEquals("http://x.com/p?a=1&b=2",
                HttpUrlUtils.appendQuery("http://x.com/p", paramsOf("a", "1", "b", "2")));
    }

    @Test
    public void testAppendQueryExistingQuestionMark() {
        assertEquals("http://x.com/p?a=1&b=2",
                HttpUrlUtils.appendQuery("http://x.com/p?a=1", singleParam("b", "2")));
    }

    @Test
    public void testAppendQueryQuestionMarkAtIndexZero() {
        assertEquals("?a=1&b=2", HttpUrlUtils.appendQuery("?a=1", singleParam("b", "2")));
        assertEquals("?b=2", HttpUrlUtils.appendQuery("?", singleParam("b", "2")));
        assertEquals("?&b=2", HttpUrlUtils.appendQuery("?&", singleParam("b", "2")));
    }

    @Test
    public void testAppendQueryTrailingSeparators() {
        assertEquals("http://x.com/p?b=2", HttpUrlUtils.appendQuery("http://x.com/p?", singleParam("b", "2")));
        assertEquals("http://x.com/p?a=1&b=2",
                HttpUrlUtils.appendQuery("http://x.com/p?a=1&", singleParam("b", "2")));
    }

    @Test
    public void testAppendQueryFragment() {
        // 查询参数必须插入 # 之前，fragment 原样保留在末尾
        assertEquals("http://x.com/p?b=2#section",
                HttpUrlUtils.appendQuery("http://x.com/p#section", singleParam("b", "2")));
        assertEquals("http://x.com/p?a=1&b=2#section",
                HttpUrlUtils.appendQuery("http://x.com/p?a=1#section", singleParam("b", "2")));
        assertEquals("http://x.com/p?b=2#section",
                HttpUrlUtils.appendQuery("http://x.com/p?#section", singleParam("b", "2")));
        assertEquals("http://x.com/p?a=1&b=2#section",
                HttpUrlUtils.appendQuery("http://x.com/p?a=1&#section", singleParam("b", "2")));
        assertEquals("b=2#section",
                HttpUrlUtils.appendQuery("#section", singleParam("b", "2")));
        // fragment 中的 ? 不应被误认为已有查询参数
        assertEquals("http://x.com/p?b=2#sec?x=1",
                HttpUrlUtils.appendQuery("http://x.com/p#sec?x=1", singleParam("b", "2")));
    }

    @Test
    public void testAppendQueryNullUrl() {
        // url 为 null 返回仅参数字符串，不带 ? 前缀
        assertEquals("a=1&b=2", HttpUrlUtils.appendQuery(null, paramsOf("a", "1", "b", "2")));
    }

    @Test
    public void testAppendQueryNullValueAndEncoding() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("a", null);
        params.put("中文 键", "中文 值");
        assertEquals("http://x.com/p?a=&%E4%B8%AD%E6%96%87+%E9%94%AE=%E4%B8%AD%E6%96%87+%E5%80%BC",
                HttpUrlUtils.appendQuery("http://x.com/p", params));
    }

    @Test
    public void testAppendQueryCustomCharset() {
        Charset gbk = Charset.forName("GBK");
        String result = HttpUrlUtils.appendQuery("http://x.com/p", singleParam("中文", "值"), gbk);
        assertEquals("http://x.com/p?%D6%D0%CE%C4=%D6%B5", result);
        assertEquals("http://x.com/p?" + HttpUrlUtils.encode("中文", gbk) + "=" + HttpUrlUtils.encode("值", gbk),
                result);
    }

    // ==================== appendQueryRaw ====================

    @Test
    public void testAppendQueryRawNullOrEmpty() {
        assertEquals("http://x.com/p", HttpUrlUtils.appendQueryRaw("http://x.com/p", null));
        assertEquals("http://x.com/p", HttpUrlUtils.appendQueryRaw("http://x.com/p", ""));
        assertNull(HttpUrlUtils.appendQueryRaw(null, ""));
    }

    @Test
    public void testAppendQueryRawCases() {
        // 原样保留百分号编码，不二次编码
        assertEquals("http://x.com/p?a=%E4%B8%AD&b=2",
                HttpUrlUtils.appendQueryRaw("http://x.com/p", "a=%E4%B8%AD&b=2"));
        assertEquals("http://x.com/p?a=1&b=2",
                HttpUrlUtils.appendQueryRaw("http://x.com/p?a=1", "b=2"));
        assertEquals("?a=1&b=2", HttpUrlUtils.appendQueryRaw("?a=1", "b=2"));
        assertEquals("http://x.com/p?b=2", HttpUrlUtils.appendQueryRaw("http://x.com/p?", "b=2"));
        assertEquals("http://x.com/p?a=1&b=2", HttpUrlUtils.appendQueryRaw("http://x.com/p?a=1&", "b=2"));
        assertEquals("http://x.com/p?b=2#top", HttpUrlUtils.appendQueryRaw("http://x.com/p#top", "b=2"));
        assertEquals("http://x.com/p?a=1&b=2#top",
                HttpUrlUtils.appendQueryRaw("http://x.com/p?a=1#top", "b=2"));
        assertEquals("b=2", HttpUrlUtils.appendQueryRaw(null, "b=2"));
        assertEquals("b=2#top", HttpUrlUtils.appendQueryRaw("#top", "b=2"));
    }

    // ==================== parseQuery ====================

    @Test
    public void testParseQueryBasicAndOrder() {
        Map<String, String> result = HttpUrlUtils.parseQuery("a=1&b=2");
        assertEquals(2, result.size());
        assertEquals("1", result.get("a"));
        assertEquals("2", result.get("b"));
        assertEquals("a", result.keySet().iterator().next());
        assertTrue(result instanceof LinkedHashMap);
    }

    @Test
    public void testParseQueryNullOrEmpty() {
        assertTrue(HttpUrlUtils.parseQuery(null).isEmpty());
        assertTrue(HttpUrlUtils.parseQuery("").isEmpty());
        assertTrue(HttpUrlUtils.parseQuery("   ").isEmpty());
    }

    @Test
    public void testParseQueryNoEqualsAndEmptyName() {
        assertTrue(HttpUrlUtils.parseQuery("abc&def").isEmpty());
        assertTrue(HttpUrlUtils.parseQuery("=x=1").isEmpty());
        Map<String, String> result = HttpUrlUtils.parseQuery("=1&b=2&a");
        assertEquals(1, result.size());
        assertEquals("2", result.get("b"));
        assertNull(result.get("a"));
    }

    @Test
    public void testParseQueryValueContainsEquals() {
        Map<String, String> result = HttpUrlUtils.parseQuery("a=1=2=3&b=x=y");
        assertEquals("1=2=3", result.get("a"));
        assertEquals("x=y", result.get("b"));
    }

    @Test
    public void testParseQueryMultipleAmpersands() {
        Map<String, String> result = HttpUrlUtils.parseQuery("&&a=1&&b=2&&");
        assertEquals(2, result.size());
        assertEquals("1", result.get("a"));
        assertEquals("2", result.get("b"));
    }

    @Test
    public void testParseQueryDuplicateKey() {
        Map<String, String> result = HttpUrlUtils.parseQuery("a=1&b=2&a=3");
        assertEquals(2, result.size());
        assertEquals("3", result.get("a"));
        assertEquals("2", result.get("b"));
    }

    @Test
    public void testParseQueryNoDecode() {
        // decode=false 保留百分号与 +，不二次解码
        Map<String, String> result = HttpUrlUtils.parseQuery("a=%E4%B8%AD&b=1+2",
                false, StandardCharsets.UTF_8);
        assertEquals("%E4%B8%AD", result.get("a"));
        assertEquals("1+2", result.get("b"));
        assertEquals("%E4%B8%AD", HttpUrlUtils.parseQuery("a=%E4%B8%AD").get("a"));
    }

    @Test
    public void testParseQueryDecodeChineseAndPlus() {
        Map<String, String> result = HttpUrlUtils.parseQuery(
                "%E4%B8%AD%E6%96%87+%E9%94%AE=%E4%B8%AD%E6%96%87+%E5%80%BC&n=1+2", true, null);
        assertEquals(2, result.size());
        assertEquals("中文 值", result.get("中文 键"));
        assertEquals("1 2", result.get("n"));
    }

    @Test
    public void testParseQueryDecodeCustomCharset() {
        Charset gbk = Charset.forName("GBK");
        Map<String, String> result = HttpUrlUtils.parseQuery("%D6%D0%CE%C4=%D6%B5", true, gbk);
        assertEquals("值", result.get("中文"));
    }

    @Test
    public void testParseQueryPerformanceLargeInput() {
        // 50000 对约 1MB 输入，O(n) 单次扫描 + StringBuilder，断言 < 1000ms
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < 50000; i++) {
            input.append("key").append(i).append('=').append("value").append(i).append('&');
        }
        long start = System.nanoTime();
        Map<String, String> result = HttpUrlUtils.parseQuery(input.toString());
        long costMs = (System.nanoTime() - start) / 1000000;
        assertEquals(50000, result.size());
        assertEquals("value0", result.get("key0"));
        assertEquals("value49999", result.get("key49999"));
        assertTrue("parseQuery cost " + costMs + "ms, expected < 1000ms", costMs < 1000);
    }

    // ==================== concat ====================

    @Test
    public void testConcatNullAndBlankRelative() {
        assertEquals("", HttpUrlUtils.concat("http://cdn.com/", null));
        assertEquals("", HttpUrlUtils.concat("http://cdn.com/", ""));
        assertEquals("", HttpUrlUtils.concat("http://cdn.com/", "   "));
        assertEquals("", HttpUrlUtils.concat(null, "  "));
    }

    @Test
    public void testConcatEmptyPrefix() {
        assertEquals("a.png", HttpUrlUtils.concat(null, "a.png"));
        assertEquals("a.png", HttpUrlUtils.concat("", "a.png"));
        assertEquals("a.png", HttpUrlUtils.concat("", "  a.png  "));
    }

    @Test
    public void testConcatAbsoluteRelative() {
        assertEquals("http://other.com/a.png",
                HttpUrlUtils.concat("http://cdn.com/", "http://other.com/a.png"));
        assertEquals("https://other.com/a.png",
                HttpUrlUtils.concat("http://cdn.com/", "https://other.com/a.png"));
        assertEquals("HTTPS://other.com/a.png",
                HttpUrlUtils.concat("http://cdn.com/", "  HTTPS://other.com/a.png  "));
    }

    @Test
    public void testConcatSlashNormalization() {
        assertEquals("http://cdn.com/a.png",
                HttpUrlUtils.concat("http://cdn.com/", "a.png"));
        assertEquals("http://cdn.com/a.png",
                HttpUrlUtils.concat("http://cdn.com", "/a.png"));
        assertEquals("http://cdn.com/a.png",
                HttpUrlUtils.concat("http://cdn.com/", "/a.png"));
        assertEquals("http://cdn.com/",
                HttpUrlUtils.concat("http://cdn.com/", "/"));
        assertEquals("http://cdn.com/dir/a.png",
                HttpUrlUtils.concat("http://cdn.com/dir/", "  /a.png  "));
        assertFalse(HttpUrlUtils.concat("http://cdn.com/", "/a.png").contains("//a.png"));
    }

    // ==================== helpers ====================

    private static Map<String, Object> singleParam(String key, Object value) {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put(key, value);
        return params;
    }

    private static Map<String, Object> paramsOf(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put(k1, v1);
        params.put(k2, v2);
        return params;
    }

    /** 合法名称但 JDK 未安装的实现，用于测试不支持字符集快速失败 */
    private static final class UnsupportedTestCharset extends Charset {
        UnsupportedTestCharset() {
            super("X-TEST-UNSUPPORTED-CHARSET", null);
        }

        @Override
        public boolean contains(Charset cs) {
            return false;
        }

        @Override
        public CharsetDecoder newDecoder() {
            throw new UnsupportedOperationException();
        }

        @Override
        public CharsetEncoder newEncoder() {
            throw new UnsupportedOperationException();
        }
    }
}
