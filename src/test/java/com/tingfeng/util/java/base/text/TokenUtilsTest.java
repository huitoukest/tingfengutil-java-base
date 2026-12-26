package com.tingfeng.util.java.base.text;

import com.tingfeng.util.java.base.support.test.TestUtils;
import com.tingfeng.util.java.base.crypto.MessageDigestUtils;
import com.tingfeng.util.java.base.text.token.TokenCodec;
import com.tingfeng.util.java.base.text.token.TokenException;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * TokenUtils 单元测试。
 */
public class TokenUtilsTest {

    private static final String KEY = "testKey";

    @Test
    public void testRoundTripArbitraryFields() {
        List<String> fields = Arrays.asList(
                "", "123456", "\\,", "a,b,c", "a.b.c", "中文内容", "trailing\\");
        String token = TokenUtils.encode(fields, KEY);
        Assert.assertEquals(fields, TokenUtils.decode(token, KEY));
        Assert.assertEquals(fields, TokenUtils.decodeUnverified(token));
        Assert.assertTrue(TokenUtils.verify(token, KEY));
        Assert.assertEquals(2, countDots(token));
    }

    @Test
    public void testEmptyFieldListRoundTrip() {
        List<String> fields = new ArrayList<>();
        String token = TokenUtils.encode(fields, KEY);
        Assert.assertEquals(fields, TokenUtils.decode(token, KEY));
    }

    @Test
    public void testInvalidSurrogateRejected() {
        try {
            TokenUtils.encode(Arrays.asList("a\uD800b"), KEY);
            Assert.fail("孤立代理项应该被拒绝，避免 UTF-8 静默替换");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.INVALID_FIELDS, e.getCode());
        }
    }

    @Test
    public void testEncodeAndDecodeLengthBoundsAligned() {
        char[] large = new char[800_000];
        Arrays.fill(large, 'a');
        try {
            TokenUtils.encode(Arrays.asList(new String(large)), KEY);
            Assert.fail("超过长度上限的内容应在编码阶段拒绝");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.INVALID_FIELDS, e.getCode());
        }
    }

    @Test
    public void testWrongKeyThrowsSignatureMismatch() {
        String token = TokenUtils.encode(Arrays.asList("123", "456", "789"), KEY);
        try {
            TokenUtils.decode(token, "wrongKey");
            Assert.fail("应该抛出签名异常");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.SIGNATURE_MISMATCH, e.getCode());
        }
        Assert.assertFalse(TokenUtils.verify(token, "wrongKey"));
    }

    @Test
    public void testTamperedTokenRejected() {
        String token = TokenUtils.encode(Arrays.asList("123", "456"), KEY);
        char last = token.charAt(token.length() - 1);
        char replacement = last == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, token.length() - 1) + replacement;
        try {
            TokenUtils.decode(tampered, KEY);
            Assert.fail("被篡改的 token 应该校验失败");
        } catch (TokenException e) {
            Assert.assertTrue(e.getCode() == TokenException.ErrorCode.SIGNATURE_MISMATCH
                    || e.getCode() == TokenException.ErrorCode.MALFORMED_TOKEN);
        }
    }

    @Test
    public void testMalformedTokens() {
        assertErrorCode("", TokenException.ErrorCode.EMPTY_TOKEN);
        assertErrorCode(null, TokenException.ErrorCode.EMPTY_TOKEN);
        assertErrorCode("invalidToken", TokenException.ErrorCode.MALFORMED_TOKEN);
        assertErrorCode("v1.abc.def.extra", TokenException.ErrorCode.MALFORMED_TOKEN);
        assertErrorCode("v2.abc.def", TokenException.ErrorCode.MALFORMED_TOKEN);
        assertErrorCode("v1..def", TokenException.ErrorCode.MALFORMED_TOKEN);
    }

    @Test
    public void testInvalidKey() {
        try {
            TokenUtils.encode(Arrays.asList("a"), null);
            Assert.fail("null key 应该抛出异常");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.INVALID_KEY, e.getCode());
        }
        try {
            TokenUtils.decode("v1.abc.def", "");
            Assert.fail("empty key 应该抛出异常");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.INVALID_KEY, e.getCode());
        }
    }

    @Test
    public void testExpectedFieldCount() {
        TokenCodec codec = TokenCodec.hmacSha256().withExpectedFieldCount(3);
        String valid = codec.encode(Arrays.asList("a", "b", "c"), KEY);
        Assert.assertEquals(Arrays.asList("a", "b", "c"), codec.decode(valid, KEY));

        String invalid = codec.encode(Arrays.asList("a", "b"), KEY);
        try {
            codec.decode(invalid, KEY);
            Assert.fail("字段数量不符合预期应该抛出异常");
        } catch (TokenException e) {
            Assert.assertEquals(TokenException.ErrorCode.FIELD_COUNT_MISMATCH, e.getCode());
        }
    }

    @Test
    public void testCustomSigner() {
        TokenCodec codec = TokenCodec.of((payload, key) ->
                MessageDigestUtils.macSha(MessageDigestUtils.DigestType.SHAMAC512, payload, key));
        List<String> fields = Arrays.asList("u1", "exp", "type");
        String token = codec.encode(fields, KEY);
        Assert.assertEquals(fields, codec.decode(token, KEY));
    }

    @Test
    public void testConcurrentRoundTripUsingTestUtils() {
        final List<String> fields = Arrays.asList("user-10086", "1730000000000", "2", "\\,", "hello,world", "trailing\\");
        final String expected = String.join("|", fields);
        final String token = TokenUtils.encode(fields, KEY);
        TestUtils.runConcurrentTest(8, 1000, (threadNo, cycle) -> {
            String generated = TokenUtils.encode(fields, KEY);
            if (!generated.equals(token)) {
                throw new AssertionError("token 编码不一致");
            }
            List<String> decoded = TokenUtils.decode(generated, KEY);
            if (!expected.equals(String.join("|", decoded))) {
                throw new AssertionError("token 解码不一致");
            }
        });
    }

    private static void assertErrorCode(String token, TokenException.ErrorCode code) {
        try {
            TokenUtils.decode(token, KEY);
            Assert.fail("应该抛出异常，期望错误码=" + code);
        } catch (TokenException e) {
            Assert.assertEquals(code, e.getCode());
        }
    }

    private static int countDots(String str) {
        int count = 0;
        for (int i = 0; i < str.length(); i++) {
            if (str.charAt(i) == '.') {
                count++;
            }
        }
        return count;
    }
}
