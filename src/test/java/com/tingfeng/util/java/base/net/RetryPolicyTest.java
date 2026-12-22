package com.tingfeng.util.java.base.net;

import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link RetryPolicy} 与 {@link RetryEvent} 单元测试（不联网）
 */
public class RetryPolicyTest {

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
            Assert.fail("期望抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void testDefaults() {
        RetryPolicy policy = RetryPolicy.defaults();
        Assert.assertEquals(1, policy.getMaxAttempts());
        Assert.assertEquals(EnumSet.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.PUT,
                HttpMethod.DELETE, HttpMethod.OPTIONS), policy.getRetryableMethods());
        Assert.assertEquals(new LinkedHashSet<Integer>(Arrays.asList(408, 429, 500, 502, 503, 504)),
                policy.getRetryStatusCodes());
        Assert.assertTrue(policy.isRetryOnIOException());
        Assert.assertEquals(100L, policy.getInitialDelayMillis());
        Assert.assertEquals(2000L, policy.getMaxDelayMillis());
        Assert.assertEquals(2.0, policy.getMultiplier(), 0.0);
        Assert.assertEquals(0.1, policy.getJitter(), 0.0);
        Assert.assertTrue(policy.isRespectRetryAfter());
        Assert.assertEquals(0L, policy.getMaxElapsedMillis());
        Assert.assertNull(policy.getListener());
        Assert.assertFalse(policy.canRetry(1));

        // 返回集合不可变
        try {
            policy.getRetryableMethods().add(HttpMethod.POST);
            Assert.fail("retryableMethods 应为不可变集合");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
        try {
            policy.getRetryStatusCodes().add(418);
            Assert.fail("retryStatusCodes 应为不可变集合");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    @Test
    public void testValidation() {
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().maxAttempts(0).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().maxAttempts(-3).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().initialDelayMillis(-1).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().initialDelayMillis(3000).maxDelayMillis(2000).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().multiplier(0.9).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().multiplier(Double.NaN).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().jitter(-0.01).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().jitter(1.01).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().jitter(Double.NaN).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().maxElapsedMillis(-1).build();
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().retryableMethods((HttpMethod[]) null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().retryableMethods(HttpMethod.GET, null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RetryPolicy.builder().retryStatusCodes((int[]) null);
            }
        });
    }

    @Test
    public void testRetryableMethods() {
        RetryPolicy defaults = RetryPolicy.defaults();
        Assert.assertFalse(defaults.isRetryableMethod(HttpMethod.POST));
        Assert.assertFalse(defaults.isRetryableMethod(null));
        Assert.assertTrue(defaults.isRetryableMethod(HttpMethod.GET));
        Assert.assertTrue(defaults.isRetryableMethod(HttpMethod.HEAD));
        Assert.assertTrue(defaults.isRetryableMethod(HttpMethod.OPTIONS));

        RetryPolicy withPost = RetryPolicy.builder().retryPost(true).build();
        Assert.assertTrue(withPost.isRetryableMethod(HttpMethod.POST));
        Assert.assertTrue(withPost.isRetryableMethod(HttpMethod.GET));
        Assert.assertFalse(defaults.isRetryableMethod(HttpMethod.POST));

        RetryPolicy removed = withPost.toBuilder().retryPost(false).build();
        Assert.assertFalse(removed.isRetryableMethod(HttpMethod.POST));
        Assert.assertTrue(withPost.isRetryableMethod(HttpMethod.POST));

        RetryPolicy custom = RetryPolicy.builder().retryableMethods(HttpMethod.POST).build();
        Assert.assertEquals(EnumSet.of(HttpMethod.POST), custom.getRetryableMethods());
        Assert.assertFalse(custom.isRetryableMethod(HttpMethod.GET));

        RetryPolicy none = RetryPolicy.builder().retryableMethods().build();
        Assert.assertTrue(none.getRetryableMethods().isEmpty());
    }

    @Test
    public void testRetryableStatusAndCanRetry() {
        RetryPolicy defaults = RetryPolicy.defaults();
        Assert.assertTrue(defaults.isRetryableStatus(408));
        Assert.assertTrue(defaults.isRetryableStatus(429));
        Assert.assertTrue(defaults.isRetryableStatus(500));
        Assert.assertTrue(defaults.isRetryableStatus(502));
        Assert.assertTrue(defaults.isRetryableStatus(503));
        Assert.assertTrue(defaults.isRetryableStatus(504));
        Assert.assertFalse(defaults.isRetryableStatus(400));
        Assert.assertFalse(defaults.isRetryableStatus(401));
        Assert.assertFalse(defaults.isRetryableStatus(200));

        RetryPolicy custom = RetryPolicy.builder().retryStatusCodes(502, 503).maxAttempts(3).build();
        Assert.assertEquals(new LinkedHashSet<Integer>(Arrays.asList(502, 503)), custom.getRetryStatusCodes());
        Assert.assertFalse(custom.isRetryableStatus(500));
        Assert.assertTrue(custom.canRetry(1));
        Assert.assertTrue(custom.canRetry(2));
        Assert.assertFalse(custom.canRetry(3));
        Assert.assertFalse(custom.canRetry(4));
    }

    @Test
    public void testExponentialBackoffAndCap() {
        RetryPolicy policy = RetryPolicy.builder()
                .initialDelayMillis(100)
                .maxDelayMillis(2000)
                .multiplier(2.0)
                .jitter(0)
                .build();
        Assert.assertEquals(100L, policy.delayMillis(1));
        Assert.assertEquals(200L, policy.delayMillis(2));
        Assert.assertEquals(400L, policy.delayMillis(3));
        Assert.assertEquals(800L, policy.delayMillis(4));
        Assert.assertEquals(1600L, policy.delayMillis(5));
        Assert.assertEquals(2000L, policy.delayMillis(6));
        Assert.assertEquals(2000L, policy.delayMillis(10));
        Assert.assertEquals(100L, policy.delayMillis(0));
        Assert.assertEquals(400L, policy.delayMillis(3, 503, null));

        RetryPolicy zeroDelay = RetryPolicy.builder()
                .initialDelayMillis(0).maxDelayMillis(0).jitter(0).build();
        Assert.assertEquals(0L, zeroDelay.delayMillis(1));
        Assert.assertEquals(0L, zeroDelay.delayMillis(1, 503, "10"));

        RetryPolicy capped = RetryPolicy.builder()
                .initialDelayMillis(500).maxDelayMillis(500).multiplier(3.0).jitter(0).build();
        Assert.assertEquals(500L, capped.delayMillis(1));
        Assert.assertEquals(500L, capped.delayMillis(2));
    }

    @Test
    public void testRetryAfterSeconds() {
        RetryPolicy policy = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(5000).jitter(0).build();
        Assert.assertEquals(2000L, policy.delayMillis(1, 429, "2"));
        Assert.assertEquals(3000L, policy.delayMillis(2, 503, " 3 "));
        Assert.assertEquals(0L, policy.delayMillis(1, 503, "0"));
        Assert.assertEquals(5000L, policy.delayMillis(1, 503, "99999999999999999999"));
        Assert.assertEquals(200L, policy.delayMillis(2, 503, "invalid"));
        Assert.assertEquals(200L, policy.delayMillis(2, 503, null));

        RetryPolicy smallCap = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(1500).jitter(0).build();
        Assert.assertEquals(1500L, smallCap.delayMillis(1, 429, "10"));
    }

    @Test
    public void testRetryAfterDate() {
        RetryPolicy policy = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(60000).jitter(0).build();
        String future = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(9)
                .format(DateTimeFormatter.RFC_1123_DATE_TIME);
        long delay = policy.delayMillis(1, 503, future);
        Assert.assertTrue("Retry-After 日期延迟应在合理范围: " + delay, delay >= 6000L && delay <= 10000L);

        String past = ZonedDateTime.now(ZoneOffset.UTC).minusSeconds(60)
                .format(DateTimeFormatter.RFC_1123_DATE_TIME);
        Assert.assertEquals(0L, policy.delayMillis(1, 503, past));

        RetryPolicy capped = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(1000).jitter(0).build();
        Assert.assertEquals(1000L, capped.delayMillis(1, 503, future));

        Assert.assertEquals(100L, policy.delayMillis(1, 503, "not-a-date"));
    }

    @Test
    public void testRespectRetryAfterFalse() {
        RetryPolicy policy = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(5000).jitter(0)
                .respectRetryAfter(false).build();
        Assert.assertEquals(200L, policy.delayMillis(2, 429, "99"));
        Assert.assertEquals(100L, policy.delayMillis(1, 503,
                ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30)
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME)));
    }

    @Test
    public void testJitterRange() {
        RetryPolicy fullJitter = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(2000).multiplier(2.0).jitter(1.0).build();
        for (int i = 0; i < 100; i++) {
            long delay = fullJitter.delayMillis(3);
            Assert.assertTrue("抖动延迟应 >= 0: " + delay, delay >= 0L);
            Assert.assertTrue("抖动延迟应 <= 800: " + delay, delay <= 800L);
        }

        RetryPolicy halfJitter = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(2000).multiplier(2.0).jitter(0.5).build();
        for (int i = 0; i < 100; i++) {
            long delay = halfJitter.delayMillis(3);
            Assert.assertTrue("抖动延迟应 >= 200: " + delay, delay >= 200L);
            Assert.assertTrue("抖动延迟应 <= 600: " + delay, delay <= 600L);
        }

        RetryPolicy cappedJitter = RetryPolicy.builder()
                .initialDelayMillis(100).maxDelayMillis(500).multiplier(2.0).jitter(1.0).build();
        for (int i = 0; i < 100; i++) {
            long delay = cappedJitter.delayMillis(10);
            Assert.assertTrue("抖动延迟应 <= maxDelay: " + delay, delay >= 0L && delay <= 500L);
        }
    }

    @Test
    public void testListenerAndToBuilder() {
        final AtomicReference<RetryEvent> captured = new AtomicReference<RetryEvent>();
        RetryListener listener = new RetryListener() {
            @Override
            public void onRetry(RetryEvent event) {
                captured.set(event);
            }
        };
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(4)
                .retryPost(true)
                .retryStatusCodes(500, 503)
                .retryOnIOException(false)
                .initialDelayMillis(50)
                .maxDelayMillis(1000)
                .multiplier(3.0)
                .jitter(0)
                .respectRetryAfter(false)
                .maxElapsedMillis(9000)
                .listener(listener)
                .build();
        Assert.assertSame(listener, policy.getListener());
        Assert.assertEquals(4, policy.getMaxAttempts());
        Assert.assertFalse(policy.isRetryOnIOException());
        Assert.assertFalse(policy.isRespectRetryAfter());
        Assert.assertEquals(9000L, policy.getMaxElapsedMillis());

        RetryEvent event = new RetryEvent(2, 4, 150L, 503,
                new IOException("boom"), HttpMethod.POST, "https://example.com/api");
        Assert.assertEquals(2, event.getFailedAttempt());
        Assert.assertEquals(4, event.getMaxAttempts());
        Assert.assertEquals(150L, event.getDelayMillis());
        Assert.assertEquals(503, event.getStatusCode());
        Assert.assertEquals("boom", event.getError().getMessage());
        Assert.assertEquals(HttpMethod.POST, event.getMethod());
        Assert.assertEquals("https://example.com/api", event.getUrl());
        String text = event.toString();
        Assert.assertTrue(text.contains("failedAttempt=2"));
        Assert.assertTrue(text.contains("error=java.io.IOException: boom"));
        Assert.assertFalse(text.contains("Authorization"));
        listener.onRetry(event);
        Assert.assertSame(event, captured.get());

        RetryPolicy copy = policy.toBuilder().build();
        Assert.assertEquals(policy.getMaxAttempts(), copy.getMaxAttempts());
        Assert.assertEquals(policy.getRetryableMethods(), copy.getRetryableMethods());
        Assert.assertEquals(policy.getRetryStatusCodes(), copy.getRetryStatusCodes());
        Assert.assertEquals(policy.isRetryOnIOException(), copy.isRetryOnIOException());
        Assert.assertEquals(policy.getInitialDelayMillis(), copy.getInitialDelayMillis());
        Assert.assertEquals(policy.getMaxDelayMillis(), copy.getMaxDelayMillis());
        Assert.assertEquals(policy.getMultiplier(), copy.getMultiplier(), 0.0);
        Assert.assertEquals(policy.getJitter(), copy.getJitter(), 0.0);
        Assert.assertEquals(policy.isRespectRetryAfter(), copy.isRespectRetryAfter());
        Assert.assertEquals(policy.getMaxElapsedMillis(), copy.getMaxElapsedMillis());
        Assert.assertSame(listener, copy.getListener());

        RetryPolicy modified = policy.toBuilder().retryPost(false).maxAttempts(2).build();
        Assert.assertFalse(modified.isRetryableMethod(HttpMethod.POST));
        Assert.assertTrue(policy.isRetryableMethod(HttpMethod.POST));
        Assert.assertEquals(4, policy.getMaxAttempts());
        Assert.assertTrue(policy.toString().contains("maxAttempts=4"));
    }

    @Test
    public void testDelayMillisWithStatusAndHeaderOverloads() {
        RetryPolicy policy = RetryPolicy.builder().jitter(0).build();
        Assert.assertEquals(policy.delayMillis(1), policy.delayMillis(1, 0, null));
        Set<Integer> statuses = policy.getRetryStatusCodes();
        Assert.assertTrue(statuses.contains(503));
    }
}
