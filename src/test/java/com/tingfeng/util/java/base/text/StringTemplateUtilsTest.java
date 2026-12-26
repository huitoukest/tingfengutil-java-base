package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.support.test.TestUtils;
import com.tingfeng.util.java.base.text.template.StringTemplate;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * StringTemplateUtils 单元测试。
 */
public class StringTemplateUtilsTest {

    @Test
    public void testBasicRender() {
        StringTemplate template = StringTemplateUtils.compile("Hello ${name}, your age is ${age}");
        Map<String, Object> params = new HashMap<>();
        params.put("name", "John");
        params.put("age", 30);
        Assert.assertEquals("Hello John, your age is 30", template.render(params));
    }

    @Test
    public void testExplicitAllowedParams() {
        String content = "${a},${b},${c},${d}";
        Set<String> allowed = new HashSet<>(Arrays.asList("a", "b", "c"));
        Map<String, Object> params = new HashMap<>();
        params.put("a", "A");
        params.put("b", "B");
        params.put("c", "C");
        params.put("d", "D");
        String result = StringTemplateUtils.compile(null, null, content, allowed).render(params);
        Assert.assertEquals("A,B,C,${d}", result);
    }

    @Test
    public void testCustomMarkers() {
        StringTemplate template = StringTemplateUtils.compile("{{", "}}", "Hello {{name}}, age {{age}}");
        Map<String, Object> params = new HashMap<>();
        params.put("name", "John");
        params.put("age", 30);
        Assert.assertEquals("Hello John, age 30", template.render(params));
    }

    @Test
    public void testMissingAndNullValueKeepsPlaceholder() {
        StringTemplate template = StringTemplateUtils.compile("Hello ${name}, age ${age}");
        Map<String, Object> params = new HashMap<>();
        params.put("name", "John");
        params.put("age", null);
        Assert.assertEquals("Hello John, age ${age}", template.render(params));
    }

    @Test
    public void testEmptyAndNullParams() {
        StringTemplate template = StringTemplateUtils.compile("Hello ${name}");
        Assert.assertEquals("Hello ${name}", template.render(null));
        Assert.assertEquals("Hello ${name}", template.render(Collections.<String, Object>emptyMap()));
        Assert.assertEquals("Hello World", StringTemplateUtils.render("Hello ${name}",
                Collections.<String, Object>singletonMap("name", "World")));
    }

    @Test
    public void testNullParamsPassThroughReplace() {
        String content = "Hello ${name}";
        Assert.assertEquals(content, StringTemplateUtils.replace(null, null, content, null, null));
        Assert.assertEquals(content, StringTemplateUtils.replace(content, null));
    }

    @Test
    public void testParseParams() {
        Set<String> params = StringTemplateUtils.parseParams(null, null, "${a},${b},${a}");
        Assert.assertEquals(new HashSet<>(Arrays.asList("a", "b")), params);
        Assert.assertTrue(StringTemplateUtils.parseParams(null, null, "no placeholder").isEmpty());
    }

    @Test
    public void testEmptyContent() {
        StringTemplate template = StringTemplateUtils.compile("");
        Assert.assertFalse(template.hasPlaceholders());
        Assert.assertEquals("", template.render(Collections.<String, Object>singletonMap("a", "1")));
    }

    @Test
    public void testTemplateCacheBoundedUnderConcurrency() {
        com.tingfeng.util.java.base.text.template.TemplateCache.clear();
        TestUtils.runConcurrentTest(16, 64, (threadNo, cycle) -> {
            String content = "tpl-" + threadNo + "-" + cycle + " ${x}";
            String result = StringTemplateUtils.render(content,
                    Collections.<String, Object>singletonMap("x", "v"));
            if (!result.startsWith("tpl-" + threadNo + "-" + cycle + " ")) {
                throw new AssertionError("unexpected result: " + result);
            }
        });
        Assert.assertTrue("缓存条目应严格有界，实际=" + com.tingfeng.util.java.base.text.template.TemplateCache.size(),
                com.tingfeng.util.java.base.text.template.TemplateCache.size() <= 256);
        com.tingfeng.util.java.base.text.template.TemplateCache.clear();
    }

    @Test
    public void testConcurrentRenderUsingTestUtils() {
        final StringTemplate template = StringTemplateUtils.compile("Hello ${name}, order ${id}, item ${item}");
        final Map<String, Object> params = new HashMap<>();
        params.put("name", "John");
        params.put("id", "ORDER-1");
        params.put("item", "Widget");
        final String expected = "Hello John, order ORDER-1, item Widget";
        TestUtils.runConcurrentTest(8, 2000, (threadNo, cycle) -> {
            String result = template.render(params);
            if (!expected.equals(result)) {
                throw new AssertionError("unexpected render result: " + result);
            }
        });
    }
}
