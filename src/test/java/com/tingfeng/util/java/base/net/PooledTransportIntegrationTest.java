package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.cookie.InMemoryCookieJar;
import com.tingfeng.util.java.base.net.sse.Sse;
import com.tingfeng.util.java.base.net.sse.SseCallback;
import com.tingfeng.util.java.base.net.sse.SseEvent;
import com.tingfeng.util.java.base.net.sse.SseResult;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import com.tingfeng.util.java.base.net.support.TlsTestSupport;
import com.tingfeng.util.java.base.net.transport.pool.ConnectionPoolConfig;
import com.tingfeng.util.java.base.net.transport.pool.ConnectionPoolStats;
import com.tingfeng.util.java.base.net.transport.pool.PooledSocketTransport;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * PooledSocketTransport 与核心功能/HTTPS 集成测试
 */
public class PooledTransportIntegrationTest {

    private static HttpClient pooledClient(ConnectionPoolConfig poolConfig, HttpConfig httpConfig, InMemoryCookieJar jar) {
        return HttpClient.builder()
                .transport(new PooledSocketTransport(poolConfig))
                .config(httpConfig == null ? HttpConfig.defaults() : httpConfig)
                .cookieJar(jar)
                .build();
    }

    @Test
    public void testBasicReuseChunkedAndSse() throws Exception {
        MockHttpServer server = MockHttpServer.start();
        try {
            server.resetRemotePorts();
            HttpClient client = pooledClient(ConnectionPoolConfig.defaults(), null, null);
            HttpResponse first = client.get(server.getUrl("/echo")).execute();
            assertTrue(first.getBodyAsString().contains("method=GET"));
            first.close();
            HttpResponse second = client.get(server.getUrl("/echo")).execute();
            assertTrue(second.getBodyAsString().contains("method=GET"));
            second.close();
            Set<Integer> ports = server.getRemotePorts();
            assertEquals("expected pooled connection reuse, ports=" + ports, 1, ports.size());
            PooledSocketTransport transport = (PooledSocketTransport) client.getTransport();
            ConnectionPoolStats stats = transport.getPoolStats();
            assertTrue(stats.getReusedCount() >= 1);

            // chunked SSE 响应
            final List<String> data = new ArrayList<String>();
            HttpResponse sse = client.get(server.getUrl("/sse?count=2&delay=5")).execute();
            SseResult sseResult = Sse.read(sse, new SseCallback() {
                @Override
                public boolean onEvent(SseEvent event) {
                    data.add(event.getData());
                    return true;
                }
            });
            assertEquals(3, sseResult.getEventCount());
            assertEquals("[DONE]", data.get(2));
            client.close();
        } finally {
            server.close();
        }
    }

    @Test
    public void testCookieRetryAsyncWithPooledTransport() throws Exception {
        MockHttpServer server = MockHttpServer.start();
        try {
            MockHttpServer.resetRetryCounters();
            InMemoryCookieJar jar = new InMemoryCookieJar();
            HttpConfig config = HttpConfig.builder()
                    .retryPolicy(RetryPolicy.builder()
                            .maxAttempts(2)
                            .initialDelayMillis(0)
                            .maxDelayMillis(0)
                            .jitter(0)
                            .build())
                    .build();
            HttpClient client = pooledClient(ConnectionPoolConfig.defaults(), config, jar);
            assertEquals("cookie-set", client.get(server.getUrl("/cookie/set")).execute().getBodyAsString());
            assertTrue(client.get(server.getUrl("/echo")).execute().getBodyAsString().contains("sid=abc"));

            HttpResponse retried = client.get(server.getUrl("/retry?key=poolretry&fail=1&code=503"))
                    .execute();
            assertEquals(200, retried.getStatus());
            assertTrue(retried.getBodyAsString().contains("retry-ok-2"));

            HttpResponse async = client.get(server.getUrl("/echo")).executeAsync().get(5, TimeUnit.SECONDS);
            assertTrue(async.getBodyAsStringAsync().get(5, TimeUnit.SECONDS).contains("method=GET"));
            async.close();
            client.close();
        } finally {
            server.close();
        }
    }

    @Test
    public void testPooledHttpsTrustedHostnameAndMtls() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            HttpClient trusted = pooledClient(ConnectionPoolConfig.defaults(), HttpConfig.builder()
                    .tls(HttpTlsConfig.builder()
                            .sslContext(TlsTestSupport.clientTrustingServer())
                            .protocols("TLSv1.2")
                            .build())
                    .build(), null);
            HttpResponse response = trusted.get(server.getHttpsBaseUrl() + "/echo").execute();
            assertEquals(200, response.getStatus());
            assertTrue(response.getBodyAsString().contains("method=GET"));
            assertEquals("gzip-response-content",
                    trusted.get(server.getHttpsBaseUrl() + "/gzip").execute().getBodyAsString());

            HttpClient untrusted = pooledClient(ConnectionPoolConfig.defaults(), HttpConfig.defaults(), null);
            try {
                untrusted.get(server.getHttpsBaseUrl() + "/echo").execute();
                fail("expected HttpException for untrusted certificate");
            } catch (HttpException expected) {
                // expected
            }

            HttpClient badHost = pooledClient(ConnectionPoolConfig.defaults(), HttpConfig.builder()
                    .tls(HttpTlsConfig.builder()
                            .sslContext(TlsTestSupport.clientTrustingServer())
                            .hostnameVerifier(new javax.net.ssl.HostnameVerifier() {
                                @Override
                                public boolean verify(String hostname, javax.net.ssl.SSLSession session) {
                                    return false;
                                }
                            })
                            .build())
                    .build(), null);
            try {
                badHost.get(server.getHttpsBaseUrl() + "/echo").execute();
                fail("expected hostname verification failure");
            } catch (HttpException expected) {
                // expected
            }
            trusted.close();
            untrusted.close();
            badHost.close();
        } finally {
            server.close();
        }

        MockHttpServer mtlsServer = MockHttpServer.startHttps(TlsTestSupport.serverContext(true), true);
        try {
            HttpClient withoutKey = pooledClient(ConnectionPoolConfig.defaults(), HttpConfig.builder()
                    .tls(HttpTlsConfig.builder()
                            .sslContext(TlsTestSupport.clientTrustingServer())
                            .build())
                    .build(), null);
            try {
                withoutKey.get(mtlsServer.getHttpsBaseUrl() + "/echo").execute();
                fail("expected mTLS failure without client certificate");
            } catch (HttpException expected) {
                // expected
            }
            HttpClient withKey = pooledClient(ConnectionPoolConfig.defaults(), HttpConfig.builder()
                    .tls(HttpTlsConfig.builder()
                            .sslContext(TlsTestSupport.clientWithKeyAndTrust())
                            .build())
                    .build(), null);
            HttpResponse ok = withKey.get(mtlsServer.getHttpsBaseUrl() + "/echo").execute();
            assertEquals(200, ok.getStatus());
            assertTrue(ok.getBodyAsString().contains("method=GET"));
            withoutKey.close();
            withKey.close();
        } finally {
            mtlsServer.close();
        }
    }

    @Test
    public void testPooledAsyncCancel() throws Exception {
        MockHttpServer server = MockHttpServer.start();
        try {
            HttpClient client = pooledClient(ConnectionPoolConfig.defaults(), null, null);
            CompletableFuture<HttpResponse> future = client.get(server.getUrl("/slow?delay=1500"))
                    .executeAsync();
            Thread.sleep(80);
            assertTrue(future.cancel(true));
            assertTrue(future.isCancelled());
            client.close();
        } finally {
            server.close();
        }
    }
}
