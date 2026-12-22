package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.body.BodyStore;
import com.tingfeng.util.java.base.net.body.BodyStoreContext;
import com.tingfeng.util.java.base.net.body.DefaultBodyStore;
import com.tingfeng.util.java.base.net.body.StoredBody;
import com.tingfeng.util.java.base.net.cookie.InMemoryCookieJar;
import com.tingfeng.util.java.base.net.sse.Sse;
import com.tingfeng.util.java.base.net.sse.SseCallback;
import com.tingfeng.util.java.base.net.sse.SseEvent;
import com.tingfeng.util.java.base.net.sse.SseResult;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 扩展必须能力集成测试：Interceptor / CookieJar / Retry+Spool / Async / BodyStore / 配置扩展
 */
public class HttpMustFeaturesTest {

    private MockHttpServer server;

    @Before
    public void setUp() throws Exception {
        server = MockHttpServer.start();
        MockHttpServer.resetRetryCounters();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    // ==================== Interceptor ====================

    @Test
    public void testInterceptorAddsHeader() {
        HttpClient client = HttpClient.builder()
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) throws IOException {
                        chain.request().header("X-Intercept", "yes");
                        return chain.proceed();
                    }
                })
                .build();
        HttpResponse response = client.get(server.getUrl("/echo")).execute();
        String body = response.getBodyAsString();
        assertTrue(body.toLowerCase().contains("x-intercept=[yes]"));
    }

    @Test
    public void testInterceptorOrderAndShortCircuit() {
        final List<String> order = new ArrayList<String>();
        HttpClient client = HttpClient.builder()
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) throws IOException {
                        order.add("outer-before");
                        HttpResponse response = chain.proceed();
                        order.add("outer-after");
                        return response;
                    }
                })
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) throws IOException {
                        order.add("inner-before");
                        chain.request().header("X-Inner", "1");
                        HttpResponse response = chain.proceed();
                        order.add("inner-after");
                        return response;
                    }
                })
                .build();
        HttpResponse response = client.get(server.getUrl("/echo")).execute();
        assertTrue(response.getBodyAsString().toLowerCase().contains("x-inner=[1]"));
        assertEquals(4, order.size());
        assertEquals("outer-before", order.get(0));
        assertEquals("inner-before", order.get(1));
        assertEquals("inner-after", order.get(2));
        assertEquals("outer-after", order.get(3));

        final AtomicBoolean proceedCalled = new AtomicBoolean(false);
        HttpClient shortCircuit = HttpClient.builder()
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) {
                        proceedCalled.set(true);
                        return HttpResponse.of(200,
                                HttpHeaders.builder().set("Content-Type", "text/plain; charset=UTF-8").build(),
                                new ByteArrayInputStream("short-circuit".getBytes(StandardCharsets.UTF_8)),
                                "memory://short");
                    }
                })
                .build();
        HttpResponse cached = shortCircuit.get(server.getUrl("/echo")).execute();
        assertTrue(proceedCalled.get());
        assertEquals("short-circuit", cached.getBodyAsString());
        assertEquals("memory://short", cached.getFinalUrl());
    }

    @Test
    public void testInterceptorCustomRetryWithMultipleProceed() {
        HttpClient client = HttpClient.builder()
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) throws IOException {
                        HttpResponse response = chain.proceed();
                        if (response.getStatus() == 500) {
                            response.close();
                            return chain.proceed();
                        }
                        return response;
                    }
                })
                .build();
        HttpResponse response = client.get(server.getUrl("/retry?key=interceptor&fail=1&code=500"))
                .execute();
        assertEquals(200, response.getStatus());
        assertTrue(response.getBodyAsString().contains("retry-ok-2"));
    }

    @Test
    public void testInterceptorIOExceptionWrapped() {
        HttpClient client = HttpClient.builder()
                .interceptor(new HttpInterceptor() {
                    @Override
                    public HttpResponse intercept(Chain chain) throws IOException {
                        throw new IOException("interceptor-boom");
                    }
                })
                .build();
        try {
            client.get(server.getUrl("/echo")).execute();
            fail("expected HttpException");
        } catch (HttpException expected) {
            assertTrue(expected.getCause() instanceof IOException);
        }
    }

    // ==================== CookieJar ====================

    @Test
    public void testCookieJarSaveAndSend() {
        InMemoryCookieJar jar = new InMemoryCookieJar();
        HttpClient client = HttpClient.builder().cookieJar(jar).build();
        HttpResponse set = client.get(server.getUrl("/cookie/set")).execute();
        assertEquals("cookie-set", set.getBodyAsString());
        assertEquals(1, jar.size());

        HttpResponse echo = client.get(server.getUrl("/echo")).execute();
        String body = echo.getBodyAsString();
        assertTrue(body.toLowerCase().contains("cookie"));
        assertTrue(body.contains("sid=abc"));

        HttpResponse merged = client.get(server.getUrl("/echo"))
                .header("Cookie", "manual=1")
                .execute();
        String mergedBody = merged.getBodyAsString();
        assertTrue(mergedBody.contains("manual=1"));
        assertTrue(mergedBody.contains("sid=abc"));
    }

    @Test
    public void testCookieJarRedirectPropagation() {
        InMemoryCookieJar jar = new InMemoryCookieJar();
        HttpClient client = HttpClient.builder().cookieJar(jar).build();
        HttpResponse response = client.get(server.getUrl("/cookie/redirect")).execute();
        assertEquals(200, response.getStatus());
        String body = response.getBodyAsString();
        assertTrue(body.contains("from=cookie"));
        assertTrue(body.contains("r=fromredirect"));
    }

    @Test
    public void testNoCookieJarDoesNotPersist() {
        HttpResponse set = HttpRequest.get(server.getUrl("/cookie/set")).execute();
        assertEquals("cookie-set", set.getBodyAsString());
        HttpResponse echo = HttpRequest.get(server.getUrl("/echo")).execute();
        assertFalse(echo.getBodyAsString().contains("sid=abc"));
    }

    // ==================== RetryPolicy + Spool ====================

    @Test
    public void testRetryStatusUntilSuccess() {
        final List<RetryEvent> events = new ArrayList<RetryEvent>();
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(3)
                .initialDelayMillis(10)
                .maxDelayMillis(20)
                .jitter(0)
                .listener(new RetryListener() {
                    @Override
                    public void onRetry(RetryEvent event) {
                        events.add(event);
                    }
                })
                .build();
        HttpResponse response = HttpRequest.get(server.getUrl("/retry?key=status&fail=2&code=503"))
                .retryPolicy(policy)
                .execute();
        assertEquals(200, response.getStatus());
        assertTrue(response.getBodyAsString().contains("retry-ok-3"));
        assertEquals(2, events.size());
        assertEquals(1, events.get(0).getFailedAttempt());
        assertEquals(503, events.get(0).getStatusCode());
        assertEquals(10, events.get(0).getDelayMillis());
        assertEquals(2, events.get(1).getFailedAttempt());
        assertEquals(20, events.get(1).getDelayMillis());
    }

    @Test
    public void testRetryPostDisabledByDefaultAndEnabledExplicitly() {
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(2)
                .initialDelayMillis(0)
                .maxDelayMillis(0)
                .jitter(0)
                .build();
        HttpResponse notRetried = HttpRequest.post(server.getUrl("/retry?key=post1&fail=1&code=503"))
                .body("p")
                .retryPolicy(policy)
                .ignoreStatus(true)
                .execute();
        assertEquals(503, notRetried.getStatus());
        assertEquals("retry-fail-1", notRetried.getBodyAsString());

        RetryPolicy postPolicy = policy.toBuilder().retryPost(true).build();
        HttpResponse retried = HttpRequest.post(server.getUrl("/retry?key=post2&fail=1&code=503"))
                .body("p")
                .retryPolicy(postPolicy)
                .execute();
        assertEquals(200, retried.getStatus());
        String body = retried.getBodyAsString();
        assertTrue(body.contains("retry-ok-2"));
        assertTrue(body.contains("method=POST"));
    }

    @Test
    public void testRetryWithSpooledNonRepeatableBody() throws Exception {
        Path tempDir = Files.createTempDirectory("http-spool-");
        try {
            RetryPolicy policy = RetryPolicy.builder()
                    .maxAttempts(3)
                    .initialDelayMillis(0)
                    .maxDelayMillis(0)
                    .jitter(0)
                    .build();
            // 未开启 spool：不可重放 body 不重试，直接返回 503
            HttpResponse noRetry = HttpRequest.post(server.getUrl("/retry?key=no-spool&fail=1&code=503"))
                    .body(new ByteArrayInputStream("stream-body".getBytes(StandardCharsets.UTF_8)))
                    .retryPolicy(policy)
                    .ignoreStatus(true)
                    .execute();
            assertEquals(503, noRetry.getStatus());
            assertEquals("retry-fail-1", noRetry.getBodyAsString());

            // 开启 spool：捕获为可重放 body，重试成功且第二次 body 一致
            RequestSpoolConfig spoolConfig = RequestSpoolConfig.builder()
                    .enabled(true)
                    .maxMemorySize(0)
                    .tempDirectory(tempDir)
                    .build();
            RetryPolicy postRetryPolicy = policy.toBuilder().retryPost(true).build();
            HttpResponse retried = HttpRequest.post(server.getUrl("/retry?key=with-spool&fail=1&code=503"))
                    .body(new ByteArrayInputStream("stream-body".getBytes(StandardCharsets.UTF_8)))
                    .retryPolicy(postRetryPolicy)
                    .requestSpoolConfig(spoolConfig)
                    .execute();
            assertEquals(200, retried.getStatus());
            String body = retried.getBodyAsString();
            assertTrue(body.contains("retry-ok-2"));
            assertTrue(body.contains("body=stream-body"));
            boolean empty = true;
            java.util.stream.Stream<Path> list = Files.list(tempDir);
            try {
                empty = list.count() == 0;
            } finally {
                list.close();
            }
            assertTrue(empty);
        } finally {
            deleteRecursively(tempDir);
        }
    }

    @Test
    public void testRetryTimeoutThenFail() {
        final List<RetryEvent> events = new ArrayList<RetryEvent>();
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(2)
                .initialDelayMillis(5)
                .maxDelayMillis(10)
                .jitter(0)
                .listener(new RetryListener() {
                    @Override
                    public void onRetry(RetryEvent event) {
                        events.add(event);
                    }
                })
                .build();
        try {
            HttpRequest.get(server.getUrl("/slow?delay=200"))
                    .readTimeout(40)
                    .retryPolicy(policy)
                    .execute();
            fail("expected HttpTimeoutException");
        } catch (HttpTimeoutException expected) {
            // expected
        }
        assertEquals(1, events.size());
        assertEquals(0, events.get(0).getStatusCode());
        assertNotNull(events.get(0).getError());
    }

    @Test
    public void testRetryAfterHeaderHandled() {
        final List<RetryEvent> events = new ArrayList<RetryEvent>();
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(2)
                .initialDelayMillis(100)
                .maxDelayMillis(200)
                .jitter(0)
                .listener(new RetryListener() {
                    @Override
                    public void onRetry(RetryEvent event) {
                        events.add(event);
                    }
                })
                .build();
        HttpResponse response = HttpRequest.get(server.getUrl(
                        "/retry?key=after&fail=1&code=429&retryAfter=0"))
                .retryPolicy(policy)
                .execute();
        assertEquals(200, response.getStatus());
        assertEquals(1, events.size());
        assertEquals(0, events.get(0).getDelayMillis());
    }

    // ==================== Async + cancellation ====================

    @Test
    public void testExecuteAsyncAndBodyAsync() throws Exception {
        CompletableFuture<HttpResponse> future = HttpRequest.get(server.getUrl("/echo")).executeAsync();
        HttpResponse response = future.get(5, TimeUnit.SECONDS);
        assertEquals(200, response.getStatus());
        String body = response.getBodyAsStringAsync().get(5, TimeUnit.SECONDS);
        assertTrue(body.contains("method=GET"));
        response.close();
    }

    @Test
    public void testExecuteAsyncCancelSlowRequest() throws Exception {
        CompletableFuture<HttpResponse> future = HttpRequest.get(server.getUrl("/slow?delay=2000"))
                .executeAsync();
        Thread.sleep(80);
        assertTrue(future.cancel(true));
        assertTrue(future.isCancelled());
        try {
            future.get(1, TimeUnit.SECONDS);
            fail("expected cancellation");
        } catch (CancellationException expected) {
            // expected
        } catch (ExecutionException e) {
            throw new AssertionError("unexpected", e);
        }
    }

    @Test
    public void testBodyAsyncCancelClosesResponse() throws Exception {
        HttpResponse response = HttpRequest.get(server.getUrl("/slow-body?size=1048576&delay=20"))
                .execute();
        CompletableFuture<String> bodyFuture = response.getBodyAsStringAsync();
        Thread.sleep(100);
        assertTrue(bodyFuture.cancel(true));
        assertTrue(bodyFuture.isCancelled());
        response.close();
    }

    @Test
    public void testSseSubscribeAsync() throws Exception {
        final List<String> data = new ArrayList<String>();
        HttpResponse response = HttpRequest.get(server.getUrl("/sse?count=2&delay=5")).execute();
        CompletableFuture<SseResult> future = Sse.subscribeAsync(response, new SseCallback() {
            @Override
            public boolean onEvent(SseEvent event) {
                data.add(event.getData());
                return true;
            }
        });
        SseResult result = future.get(5, TimeUnit.SECONDS);
        assertEquals(3, result.getEventCount());
        assertEquals(3, data.size());
        assertEquals("[DONE]", data.get(2));
    }

    // ==================== BodyStore SPI ====================

    @Test
    public void testCustomBodyStoreInjected() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final BodyStore delegate = DefaultBodyStore.INSTANCE;
        BodyStore custom = new BodyStore() {
            @Override
            public StoredBody store(InputStream source, BodyStoreContext context) throws IOException {
                calls.incrementAndGet();
                return delegate.store(source, context);
            }
        };
        Path tempDir = Files.createTempDirectory("http-store-");
        try {
            HttpClient client = HttpClient.builder()
                    .config(HttpConfig.builder().bodyStore(custom).build())
                    .build();
            HttpResponse response = client.get(server.getUrl("/large?size=200")).execute();
            InputStream in = response.getBody(16, tempDir);
            try {
                byte[] bytes = readAll(in);
                assertEquals(200, bytes.length);
            } finally {
                in.close();
            }
            assertEquals(1, calls.get());
            response.close();
        } finally {
            deleteRecursively(tempDir);
        }
    }

    // ==================== 配置扩展 ====================

    @Test
    public void testExtendedConfigDefaultsAndBuilders() {
        HttpTimeouts defaults = HttpTimeouts.defaults();
        assertEquals(0, defaults.getTlsHandshakeTimeout());
        assertEquals(0, defaults.getWriteTimeout());
        assertEquals(0L, defaults.getPoolAcquireTimeout());
        HttpConfig config = HttpConfig.defaults();
        assertEquals(1, config.getRetryPolicy().getMaxAttempts());
        assertFalse(config.getRequestSpoolConfig().isEnabled());
        assertNotNull(config.getBuffer().getBodyStore());

        HttpConfig customized = HttpConfig.builder()
                .maxAttempts(3)
                .requestSpoolEnabled(true)
                .tlsHandshakeTimeout(100)
                .writeTimeout(200)
                .poolAcquireTimeout(300)
                .build();
        assertEquals(3, customized.getRetryPolicy().getMaxAttempts());
        assertTrue(customized.getRequestSpoolConfig().isEnabled());
        assertEquals(100, customized.getTimeouts().getTlsHandshakeTimeout());
        assertEquals(200, customized.getTimeouts().getWriteTimeout());
        assertEquals(300L, customized.getTimeouts().getPoolAcquireTimeout());
        assertEquals(3, customized.toBuilder().build().getRetryPolicy().getMaxAttempts());
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        if (Files.isDirectory(dir)) {
            java.util.stream.Stream<Path> stream = Files.list(dir);
            try {
                java.util.Iterator<Path> iterator = stream.iterator();
                while (iterator.hasNext()) {
                    deleteRecursively(iterator.next());
                }
            } finally {
                stream.close();
            }
        }
        Files.deleteIfExists(dir);
    }
}
