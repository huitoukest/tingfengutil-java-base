package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.text.token.Base64Url;
import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Base64Url 编解码器测试。
 */
public class Base64UrlTest {

    @Test
    public void testRoundTripAndJdkCompatibility() {
        for (int len = 0; len <= 64; len++) {
            byte[] data = new byte[len];
            for (int i = 0; i < len; i++) {
                data[i] = (byte) (i * 37 + len);
            }
            String expected = Base64.getUrlEncoder().withoutPadding().encodeToString(data);
            String actual = Base64Url.encode(data);
            Assert.assertEquals("len=" + len, expected, actual);
            Assert.assertArrayEquals("len=" + len, data, Base64Url.decode(actual));
        }
    }

    @Test
    public void testDecodeRange() {
        byte[] data = "hello,world".getBytes(StandardCharsets.UTF_8);
        String encoded = Base64Url.encode(data);
        String wrapped = "v1." + encoded + ".sig";
        Assert.assertArrayEquals(data, Base64Url.decode(wrapped, 3, 3 + encoded.length()));
    }

    @Test
    public void testInvalidInputRejected() {
        assertThrows(() -> Base64Url.decode("a"));
        assertThrows(() -> Base64Url.decode("****"));
        assertThrows(() -> Base64Url.decode("ab")); // 1 字节尾部低 4 位非零，非规范编码
        assertThrows(() -> Base64Url.decode("abc="));
    }

    private static void assertThrows(Runnable action) {
        try {
            action.run();
            Assert.fail("应该抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
