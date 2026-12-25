package com.tingfeng.util.java.base.validate;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * ValidateUtils 单元测试。
 */
public class ValidateUtilsTest {

    @Test
    public void notNullTest() {
        String value = "x";
        Assert.assertSame(value, ValidateUtils.notNull(value, "name"));
        assertIllegalArgument(() -> ValidateUtils.notNull(null, "name"), "name must not be null");
        assertIllegalArgument(() -> ValidateUtils.notNull(null, null), "argument must not be null");
    }

    @Test
    public void notEmptyTest() {
        String blank = "   ";
        Assert.assertSame(blank, ValidateUtils.notEmpty(blank, "text"));

        List<String> list = Collections.singletonList("a");
        Assert.assertSame(list, ValidateUtils.notEmpty(list, "items"));

        assertIllegalArgument(() -> ValidateUtils.notEmpty(null, "value"), "value must not be null or empty");
        assertIllegalArgument(() -> ValidateUtils.notEmpty("", "value"), "value must not be null or empty");
        assertIllegalArgument(() -> ValidateUtils.notEmpty(Collections.emptyList(), "items"),
                "items must not be null or empty");
        assertIllegalArgument(() -> ValidateUtils.notEmpty(Collections.emptyMap(), "attrs"),
                "attrs must not be null or empty");
        assertIllegalArgument(() -> ValidateUtils.notEmpty(new int[]{}, "nums"),
                "nums must not be null or empty");
        assertIllegalArgument(() -> ValidateUtils.notEmpty(Optional.empty(), "opt"),
                "opt must not be null or empty");
    }

    @Test
    public void notBlankTest() {
        String original = "  x  ";
        Assert.assertSame(original, ValidateUtils.notBlank(original, "text"));

        StringBuilder builder = new StringBuilder(" y ");
        Assert.assertSame(builder, ValidateUtils.notBlank(builder, "builder"));

        assertIllegalArgument(() -> ValidateUtils.notBlank(null, "text"), "text must not be blank");
        assertIllegalArgument(() -> ValidateUtils.notBlank("", "text"), "text must not be blank");
        assertIllegalArgument(() -> ValidateUtils.notBlank("   ", "text"), "text must not be blank");
        assertIllegalArgument(() -> ValidateUtils.notBlank("\t\r\n", "text"), "text must not be blank");
        assertIllegalArgument(() -> ValidateUtils.notBlank("\u3000\u3000", "text"), "text must not be blank");
    }

    @Test
    public void isTrueTest() {
        ValidateUtils.isTrue(true, "must be true");
        ValidateUtils.isTrue(true, "ignored %s");

        assertIllegalArgument(() -> ValidateUtils.isTrue(false, "must be true"), "must be true");
        assertIllegalArgument(() -> ValidateUtils.isTrue(false, "count must be %s but was %s", 1, 2),
                "count must be 1 but was 2");
        // args 为空时不做 String.format，消息中的 % 原样保留
        assertIllegalArgument(() -> ValidateUtils.isTrue(false, "progress 100%"), "progress 100%");
        Object[] emptyArgs = new Object[0];
        assertIllegalArgument(() -> ValidateUtils.isTrue(false, "progress 100%", emptyArgs), "progress 100%");
    }

    @Test
    public void stateTest() {
        ValidateUtils.state(true, "state is ok");
        try {
            ValidateUtils.state(false, "bad state");
            Assert.fail("expected IllegalStateException");
        } catch (IllegalStateException e) {
            Assert.assertEquals("bad state", e.getMessage());
        }
    }

    @Test
    public void inRangeIntTest() {
        Assert.assertEquals(5, ValidateUtils.inRange(5, 1, 10, "count"));
        Assert.assertEquals(1, ValidateUtils.inRange(1, 1, 1, "count"));

        assertIllegalArgument(() -> ValidateUtils.inRange(0, 1, 10, "count"), "count must be in [1, 10]");
        assertIllegalArgument(() -> ValidateUtils.inRange(11, 1, 10, "count"), "count must be in [1, 10]");
        assertIllegalArgument(() -> ValidateUtils.inRange(1, 10, 1, "count"), "min must not be greater than max");
    }

    @Test
    public void inRangeLongTest() {
        Assert.assertEquals(10L, ValidateUtils.inRange(10L, 1L, 10L, "count"));
        assertIllegalArgument(() -> ValidateUtils.inRange(0L, 1L, 10L, "count"), "count must be in [1, 10]");
        assertIllegalArgument(() -> ValidateUtils.inRange(1L, 10L, 1L, "count"), "min must not be greater than max");
    }

    @Test
    public void inRangeDoubleTest() {
        Assert.assertEquals(1.5d, ValidateUtils.inRange(1.5d, -1.0d, 2.0d, "ratio"), 0.0d);
        Assert.assertEquals(2.0d, ValidateUtils.inRange(2.0d, 2.0d, 2.0d, "ratio"), 0.0d);

        assertIllegalArgument(() -> ValidateUtils.inRange(-1.1d, -1.0d, 2.0d, "ratio"),
                "ratio must be in [-1.0, 2.0]");
        assertIllegalArgument(() -> ValidateUtils.inRange(1.0d, 2.0d, 1.0d, "ratio"),
                "min must not be greater than max");
        assertIllegalArgument(() -> ValidateUtils.inRange(Double.NaN, 0.0d, 1.0d, "ratio"), "ratio must be in");
        assertIllegalArgument(() -> ValidateUtils.inRange(0.5d, Double.NaN, 1.0d, "ratio"),
                "min must not be greater than max");
    }

    @Test
    public void lengthTest() {
        String code = "abc";
        Assert.assertSame(code, ValidateUtils.length(code, 3, 3, "code"));
        Assert.assertSame(code, ValidateUtils.length(code, 1, 5, "code"));

        assertIllegalArgument(() -> ValidateUtils.length(null, 1, 5, "code"), "code must not be null");
        assertIllegalArgument(() -> ValidateUtils.length("ab", 3, 5, "code"), "code length must be between 3 and 5");
        assertIllegalArgument(() -> ValidateUtils.length("abcdef", 1, 5, "code"),
                "code length must be between 1 and 5");
        assertIllegalArgument(() -> ValidateUtils.length("abc", -1, 5, "code"),
                "min must be >= 0 and max must be >= min");
        assertIllegalArgument(() -> ValidateUtils.length("abc", 5, 1, "code"),
                "min must be >= 0 and max must be >= min");
    }

    @Test
    public void sizeCollectionTest() {
        List<String> list = Arrays.asList("a", "b");
        Assert.assertSame(list, ValidateUtils.size(list, 2, 2, "items"));
        Assert.assertSame(list, ValidateUtils.size(list, 0, 5, "items"));

        assertIllegalArgument(() -> ValidateUtils.size((Collection<String>) null, 1, 2, "items"),
                "items must not be null");
        List<String> empty = Collections.emptyList();
        assertIllegalArgument(() -> ValidateUtils.size(empty, 1, 2, "items"), "items size must be between 1 and 2");
        List<String> three = Arrays.asList("a", "b", "c");
        assertIllegalArgument(() -> ValidateUtils.size(three, 1, 2, "items"), "items size must be between 1 and 2");
        assertIllegalArgument(() -> ValidateUtils.size(list, -1, 2, "items"),
                "min must be >= 0 and max must be >= min");
    }

    @Test
    public void sizeMapTest() {
        Map<String, String> map = Collections.singletonMap("k", "v");
        Assert.assertSame(map, ValidateUtils.size(map, 1, 1, "attrs"));

        assertIllegalArgument(() -> ValidateUtils.size((Map<String, String>) null, 1, 2, "attrs"),
                "attrs must not be null");
        Map<String, String> empty = Collections.emptyMap();
        assertIllegalArgument(() -> ValidateUtils.size(empty, 1, 2, "attrs"), "attrs size must be between 1 and 2");
        assertIllegalArgument(() -> ValidateUtils.size(map, 2, 1, "attrs"),
                "min must be >= 0 and max must be >= min");
    }

    @Test
    public void matchesTest() {
        Pattern digits = Pattern.compile("\\d+");
        String code = "12345";
        Assert.assertSame(code, ValidateUtils.matches(code, digits, "code"));

        assertIllegalArgument(() -> ValidateUtils.matches("12a", digits, "code"),
                "code must be a string matching pattern");
        assertIllegalArgument(() -> ValidateUtils.matches("123a", digits, "code"),
                "code must be a string matching pattern");
        assertIllegalArgument(() -> ValidateUtils.matches(null, digits, "code"),
                "code must be a string matching pattern");
        assertIllegalArgument(() -> ValidateUtils.matches("123", null, "code"), "pattern must not be null");
    }

    @Test
    public void matchesEmailTest() {
        String email = "user@example.com";
        Assert.assertSame(email, ValidateUtils.matchesEmail(email, "email"));

        assertIllegalArgument(() -> ValidateUtils.matchesEmail("not-an-email", "email"),
                "email must be a valid email address");
        assertIllegalArgument(() -> ValidateUtils.matchesEmail(null, "email"),
                "email must be a valid email address");
    }

    @Test
    public void matchesPhoneCnTest() {
        String phone = "13800138000";
        Assert.assertSame(phone, ValidateUtils.matchesPhoneCn(phone, "phone"));
        StringBuilder builder = new StringBuilder("13800138000");
        Assert.assertSame(builder, ValidateUtils.matchesPhoneCn(builder, "phone"));

        assertIllegalArgument(() -> ValidateUtils.matchesPhoneCn("12345", "phone"),
                "phone must be a valid Chinese mainland mobile phone number");
        assertIllegalArgument(() -> ValidateUtils.matchesPhoneCn(null, "phone"),
                "phone must be a valid Chinese mainland mobile phone number");
    }

    @Test
    public void matchesIdCardCn18Test() {
        String idCard = "11010119900101123X";
        Assert.assertSame(idCard, ValidateUtils.matchesIdCardCn18(idCard, "idCard"));

        assertIllegalArgument(() -> ValidateUtils.matchesIdCardCn18("123", "idCard"),
                "idCard must be a valid 18-digit Chinese ID card number");
        assertIllegalArgument(() -> ValidateUtils.matchesIdCardCn18(null, "idCard"),
                "idCard must be a valid 18-digit Chinese ID card number");
    }

    @Test
    public void matchesUrlTest() {
        String url = "https://example.com/path?q=1";
        Assert.assertSame(url, ValidateUtils.matchesUrl(url, "url"));

        assertIllegalArgument(() -> ValidateUtils.matchesUrl("not-a-url", "url"), "url must be a valid URL");
        assertIllegalArgument(() -> ValidateUtils.matchesUrl(null, "url"), "url must be a valid URL");
    }

    private static void assertIllegalArgument(Runnable action, String expectedMessagePart) {
        try {
            action.run();
            Assert.fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            Assert.assertNotNull(e.getMessage());
            Assert.assertTrue(
                    "message should contain [" + expectedMessagePart + "], but was [" + e.getMessage() + "]",
                    e.getMessage().contains(expectedMessagePart));
        }
    }
}
