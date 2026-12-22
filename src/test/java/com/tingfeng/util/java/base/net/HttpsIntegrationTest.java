package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.support.MockHttpServer;
import com.tingfeng.util.java.base.net.support.TlsTestSupport;
import org.junit.Test;

import javax.net.ssl.SSLSession;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * HTTPS/TLS 端到端测试（测试证书位于 src/test/resources/http-tls）
 */
public class HttpsIntegrationTest {

    @Test
    public void testTrustedCertificateAndGzipOverHttps() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            HttpClient client = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientTrustingServer())
                                    .build())
                            .build())
                    .build();
            HttpResponse echo = client.get(server.getHttpsBaseUrl() + "/echo").execute();
            assertEquals(200, echo.getStatus());
            assertTrue(echo.getBodyAsString().contains("method=GET"));
            HttpResponse gzip = client.get(server.getHttpsBaseUrl() + "/gzip").execute();
            assertEquals("gzip-response-content", gzip.getBodyAsString());
        } finally {
            server.close();
        }
    }

    @Test
    public void testUntrustedCertificateFails() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            try {
                HttpRequest.get(server.getHttpsBaseUrl() + "/echo").execute();
                fail("expected HttpException for untrusted certificate");
            } catch (HttpException expected) {
                // expected
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void testHostnameVerifierRejected() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            final java.util.concurrent.atomic.AtomicInteger verifyCalls =
                    new java.util.concurrent.atomic.AtomicInteger();
            HttpClient client = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientTrustingServer())
                                    .hostnameVerifier(new javax.net.ssl.HostnameVerifier() {
                                        @Override
                                        public boolean verify(String hostname, SSLSession session) {
                                            verifyCalls.incrementAndGet();
                                            return false;
                                        }
                                    })
                                    .build())
                            .build())
                    .build();
            org.junit.Assert.assertNotNull(client.getConfig().getTls().getHostnameVerifier());
            try {
                // 证书仅签发给 localhost；以 127.0.0.1 访问触发主机名校验失败并调用自定义 verifier
                HttpResponse response = client.get("https://127.0.0.1:" + server.getPort() + "/echo").execute();
                fail("expected HttpException when hostname verification fails, status=" + response.getStatus()
                        + ", verifyCalls=" + verifyCalls.get());
            } catch (HttpException expected) {
                assertTrue("custom HostnameVerifier should be invoked", verifyCalls.get() >= 1);
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void testTlsProtocolRestriction() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            HttpClient client = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientTrustingServer())
                                    .protocols("TLSv1.2")
                                    .build())
                            .build())
                    .build();
            HttpResponse response = client.get(server.getHttpsBaseUrl() + "/echo").execute();
            assertEquals(200, response.getStatus());
            assertTrue(response.getBodyAsString().contains("method=GET"));
        } finally {
            server.close();
        }
    }

    @Test
    public void testMutualTls() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(true), true);
        try {
            // 无客户端证书失败
            HttpClient withoutKey = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientTrustingServer())
                                    .build())
                            .build())
                    .build();
            try {
                withoutKey.get(server.getHttpsBaseUrl() + "/echo").execute();
                fail("expected HttpException without client certificate");
            } catch (HttpException expected) {
                // expected
            }

            // 携带客户端证书成功
            HttpClient withKey = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientWithKeyAndTrust())
                                    .build())
                            .build())
                    .build();
            HttpResponse response = withKey.get(server.getHttpsBaseUrl() + "/echo").execute();
            assertEquals(200, response.getStatus());
            assertTrue(response.getBodyAsString().contains("method=GET"));
        } finally {
            server.close();
        }
    }

    @Test
    public void testKeepAliveReuseOverHttps() throws Exception {
        MockHttpServer server = MockHttpServer.startHttps(TlsTestSupport.serverContext(false), false);
        try {
            server.resetRemotePorts();
            HttpClient client = HttpClient.builder()
                    .config(HttpConfig.builder()
                            .tls(HttpTlsConfig.builder()
                                    .sslContext(TlsTestSupport.clientTrustingServer())
                                    .build())
                            .build())
                    .build();
            for (int i = 0; i < 2; i++) {
                HttpResponse response = client.get(server.getHttpsBaseUrl() + "/echo").execute();
                assertEquals(200, response.getStatus());
                assertTrue(response.getBodyAsString().contains("method=GET"));
                response.close();
            }
            Set<Integer> ports = server.getRemotePorts();
            assertEquals("expected HTTPS connection reuse, ports=" + ports, 1, ports.size());
        } finally {
            server.close();
        }
    }
}
