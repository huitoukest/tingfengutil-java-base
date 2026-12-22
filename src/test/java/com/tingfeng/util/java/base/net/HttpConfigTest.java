package com.tingfeng.util.java.base.net;

import org.junit.Assert;
import org.junit.Test;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * HTTP 配置模块单元测试（不联网）
 */
public class HttpConfigTest {

    /**
     * 六个配置类的默认值
     */
    @Test
    public void testDefaults() {
        HttpTimeouts timeouts = HttpTimeouts.defaults();
        Assert.assertEquals(10000, timeouts.getConnectTimeout());
        Assert.assertEquals(60000, timeouts.getReadTimeout());
        Assert.assertEquals(0L, timeouts.getCallTimeout());

        HttpRedirectPolicy redirect = HttpRedirectPolicy.defaults();
        Assert.assertTrue(redirect.isFollowRedirects());
        Assert.assertEquals(10, redirect.getMaxRedirects());
        Assert.assertFalse(redirect.isAllowHttpsToHttp());
        Assert.assertTrue(redirect.isStripSensitiveHeadersOnCrossOrigin());

        HttpBufferConfig buffer = HttpBufferConfig.defaults();
        Assert.assertEquals(8192, buffer.getIoBufferSize());
        Assert.assertEquals(10L * 1024 * 1024, buffer.getDefaultMaxMemorySize());
        Assert.assertEquals(Paths.get(System.getProperty("java.io.tmpdir")), buffer.getTempDirectory());

        HttpTlsConfig tls = HttpTlsConfig.defaults();
        Assert.assertNull(tls.getSslContext());
        Assert.assertNull(tls.getSslSocketFactory());
        Assert.assertNull(tls.getProtocols());
        Assert.assertNull(tls.getCipherSuites());
        Assert.assertNull(tls.getHostnameVerifier());

        BodyReadOptions options = BodyReadOptions.defaults();
        Assert.assertFalse(options.isAsync());
        Assert.assertEquals(HttpBufferConfig.DEFAULT_MAX_MEMORY_SIZE, options.getMaxMemorySize());
        Assert.assertNull(options.getTempDirectory());

        HttpConfig config = HttpConfig.defaults();
        Assert.assertEquals(timeouts.getConnectTimeout(), config.getTimeouts().getConnectTimeout());
        Assert.assertEquals(redirect.getMaxRedirects(), config.getRedirectPolicy().getMaxRedirects());
        Assert.assertEquals(buffer.getIoBufferSize(), config.getBuffer().getIoBufferSize());
        Assert.assertNull(config.getTls().getSslContext());
        Assert.assertTrue(config.isKeepAlive());
        Assert.assertTrue(config.isAutoDecompress());
        Assert.assertFalse(config.isIgnoreStatus());
        Assert.assertNull(config.getProxy());
    }

    /**
     * 各子配置的 Builder 链式设置
     */
    @Test
    public void testSubConfigBuilderChain() {
        HttpTimeouts timeouts = HttpTimeouts.builder()
                .connectTimeout(0)
                .readTimeout(1234)
                .callTimeout(5000L)
                .build();
        Assert.assertEquals(0, timeouts.getConnectTimeout());
        Assert.assertEquals(1234, timeouts.getReadTimeout());
        Assert.assertEquals(5000L, timeouts.getCallTimeout());

        HttpRedirectPolicy redirect = HttpRedirectPolicy.builder()
                .followRedirects(false)
                .maxRedirects(0)
                .allowHttpsToHttp(true)
                .stripSensitiveHeadersOnCrossOrigin(false)
                .build();
        Assert.assertFalse(redirect.isFollowRedirects());
        Assert.assertEquals(0, redirect.getMaxRedirects());
        Assert.assertTrue(redirect.isAllowHttpsToHttp());
        Assert.assertFalse(redirect.isStripSensitiveHeadersOnCrossOrigin());

        Path temp = Paths.get("build", "http-tmp");
        HttpBufferConfig buffer = HttpBufferConfig.builder()
                .ioBufferSize(16384)
                .defaultMaxMemorySize(0L)
                .tempDirectory(temp)
                .build();
        Assert.assertEquals(16384, buffer.getIoBufferSize());
        Assert.assertEquals(0L, buffer.getDefaultMaxMemorySize());
        Assert.assertEquals(temp, buffer.getTempDirectory());

        // tempDirectory(null) 视为使用系统默认临时目录
        HttpBufferConfig defaultTemp = HttpBufferConfig.builder().tempDirectory(null).build();
        Assert.assertEquals(Paths.get(System.getProperty("java.io.tmpdir")), defaultTemp.getTempDirectory());

        BodyReadOptions options = BodyReadOptions.builder()
                .async(true)
                .maxMemorySize(512L)
                .tempDirectory(temp)
                .build();
        Assert.assertTrue(options.isAsync());
        Assert.assertEquals(512L, options.getMaxMemorySize());
        Assert.assertEquals(temp, options.getTempDirectory());
    }

    /**
     * java.io.tmpdir 为空或空白时回退到当前目录
     */
    @Test
    public void testTempDirectoryFallback() {
        String original = System.getProperty("java.io.tmpdir");
        try {
            System.setProperty("java.io.tmpdir", "   ");
            Assert.assertEquals(Paths.get("."), HttpBufferConfig.defaults().getTempDirectory());
        } finally {
            if (original == null) {
                System.clearProperty("java.io.tmpdir");
            } else {
                System.setProperty("java.io.tmpdir", original);
            }
        }
    }

    /**
     * HttpTlsConfig 数组克隆、空数组归一化及链式设置
     */
    @Test
    public void testTlsConfigAndDefensiveCopy() throws Exception {
        SSLContext sslContext = SSLContext.getDefault();
        SSLSocketFactory socketFactory = sslContext.getSocketFactory();
        HostnameVerifier verifier = new HostnameVerifier() {
            @Override
            public boolean verify(String hostname, javax.net.ssl.SSLSession session) {
                return true;
            }
        };
        String[] protocols = new String[]{"TLSv1.2", "TLSv1.3"};
        String[] ciphers = new String[]{"TLS_AES_128_GCM_SHA256"};

        HttpTlsConfig tls = HttpTlsConfig.builder()
                .sslContext(sslContext)
                .sslSocketFactory(socketFactory)
                .protocols(protocols)
                .cipherSuites(ciphers)
                .hostnameVerifier(verifier)
                .build();
        protocols[0] = "CHANGED";
        ciphers[0] = "CHANGED";
        Assert.assertSame(sslContext, tls.getSslContext());
        Assert.assertSame(socketFactory, tls.getSslSocketFactory());
        Assert.assertSame(verifier, tls.getHostnameVerifier());
        Assert.assertArrayEquals(new String[]{"TLSv1.2", "TLSv1.3"}, tls.getProtocols());
        Assert.assertArrayEquals(new String[]{"TLS_AES_128_GCM_SHA256"}, tls.getCipherSuites());

        String[] returned = tls.getProtocols();
        returned[0] = "CHANGED";
        Assert.assertEquals("TLSv1.2", tls.getProtocols()[0]);

        HttpTlsConfig empty = HttpTlsConfig.builder()
                .protocols()
                .cipherSuites(new String[0])
                .build();
        Assert.assertNull(empty.getProtocols());
        Assert.assertNull(empty.getCipherSuites());
        Assert.assertNull(HttpTlsConfig.builder().protocols((String[]) null)
                .build().getProtocols());
    }

    /**
     * HttpConfig.Builder 链式设置及便捷委托方法
     */
    @Test
    public void testHttpConfigBuilderChain() {
        Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 8080));
        Path temp = Paths.get("custom-tmp");
        SSLContext sslContext;
        try {
            sslContext = SSLContext.getDefault();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        SSLSocketFactory socketFactory = sslContext.getSocketFactory();
        HostnameVerifier verifier = new HostnameVerifier() {
            @Override
            public boolean verify(String hostname, javax.net.ssl.SSLSession session) {
                return false;
            }
        };

        HttpConfig config = HttpConfig.builder()
                .connectTimeout(2000)
                .readTimeout(3000)
                .callTimeout(4000L)
                .followRedirects(false)
                .maxRedirects(3)
                .allowHttpsToHttp(true)
                .stripSensitiveHeadersOnCrossOrigin(false)
                .ioBufferSize(4096)
                .defaultMaxMemorySize(2048L)
                .tempDirectory(temp)
                .sslContext(sslContext)
                .sslSocketFactory(socketFactory)
                .protocols("TLSv1.2")
                .cipherSuites("TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256")
                .hostnameVerifier(verifier)
                .keepAlive(false)
                .autoDecompress(false)
                .ignoreStatus(true)
                .proxy(proxy)
                .build();

        Assert.assertEquals(2000, config.getTimeouts().getConnectTimeout());
        Assert.assertEquals(3000, config.getTimeouts().getReadTimeout());
        Assert.assertEquals(4000L, config.getTimeouts().getCallTimeout());
        Assert.assertFalse(config.getRedirectPolicy().isFollowRedirects());
        Assert.assertEquals(3, config.getRedirectPolicy().getMaxRedirects());
        Assert.assertTrue(config.getRedirectPolicy().isAllowHttpsToHttp());
        Assert.assertFalse(config.getRedirectPolicy().isStripSensitiveHeadersOnCrossOrigin());
        Assert.assertEquals(4096, config.getBuffer().getIoBufferSize());
        Assert.assertEquals(2048L, config.getBuffer().getDefaultMaxMemorySize());
        Assert.assertEquals(temp, config.getBuffer().getTempDirectory());
        Assert.assertSame(sslContext, config.getTls().getSslContext());
        Assert.assertSame(socketFactory, config.getTls().getSslSocketFactory());
        Assert.assertArrayEquals(new String[]{"TLSv1.2"}, config.getTls().getProtocols());
        Assert.assertArrayEquals(new String[]{"TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256"},
                config.getTls().getCipherSuites());
        Assert.assertSame(verifier, config.getTls().getHostnameVerifier());
        Assert.assertFalse(config.isKeepAlive());
        Assert.assertFalse(config.isAutoDecompress());
        Assert.assertTrue(config.isIgnoreStatus());
        Assert.assertSame(proxy, config.getProxy());
    }

    /**
     * HttpConfig 直接设置子配置对象
     */
    @Test
    public void testHttpConfigSubConfigSetters() {
        HttpTimeouts timeouts = HttpTimeouts.builder().connectTimeout(111).build();
        HttpRedirectPolicy redirect = HttpRedirectPolicy.builder().maxRedirects(2).build();
        HttpTlsConfig tls = HttpTlsConfig.builder().protocols("TLSv1.2").build();
        HttpBufferConfig buffer = HttpBufferConfig.builder().ioBufferSize(1024).build();

        HttpConfig config = HttpConfig.builder()
                .timeouts(timeouts)
                .redirectPolicy(redirect)
                .tls(tls)
                .buffer(buffer)
                .build();
        Assert.assertEquals(111, config.getTimeouts().getConnectTimeout());
        Assert.assertEquals(2, config.getRedirectPolicy().getMaxRedirects());
        Assert.assertArrayEquals(new String[]{"TLSv1.2"}, config.getTls().getProtocols());
        Assert.assertEquals(1024, config.getBuffer().getIoBufferSize());
    }

    /**
     * toBuilder 保留原值且修改副本不影响原对象
     */
    @Test
    public void testToBuilder() {
        HttpTimeouts timeouts = HttpTimeouts.builder().connectTimeout(1).readTimeout(2).callTimeout(3L).build();
        HttpTimeouts timeoutsCopy = timeouts.toBuilder().connectTimeout(99).build();
        Assert.assertEquals(1, timeouts.getConnectTimeout());
        Assert.assertEquals(99, timeoutsCopy.getConnectTimeout());

        HttpRedirectPolicy redirect = HttpRedirectPolicy.builder()
                .followRedirects(false).maxRedirects(4).allowHttpsToHttp(true)
                .stripSensitiveHeadersOnCrossOrigin(false).build();
        HttpRedirectPolicy redirectCopy = redirect.toBuilder().maxRedirects(5).build();
        Assert.assertEquals(4, redirect.getMaxRedirects());
        Assert.assertEquals(5, redirectCopy.getMaxRedirects());
        Assert.assertFalse(redirectCopy.isFollowRedirects());
        Assert.assertTrue(redirectCopy.isAllowHttpsToHttp());
        Assert.assertFalse(redirectCopy.isStripSensitiveHeadersOnCrossOrigin());

        Path temp = Paths.get("to-builder-tmp");
        HttpBufferConfig buffer = HttpBufferConfig.builder()
                .ioBufferSize(1000).defaultMaxMemorySize(2000L).tempDirectory(temp).build();
        HttpBufferConfig bufferCopy = buffer.toBuilder().ioBufferSize(3000).build();
        Assert.assertEquals(1000, buffer.getIoBufferSize());
        Assert.assertEquals(3000, bufferCopy.getIoBufferSize());
        Assert.assertEquals(2000L, bufferCopy.getDefaultMaxMemorySize());
        Assert.assertEquals(temp, bufferCopy.getTempDirectory());

        HttpTlsConfig tls = HttpTlsConfig.builder().protocols("TLSv1.2").cipherSuites("CIPHER").build();
        HttpTlsConfig tlsCopy = tls.toBuilder().protocols("TLSv1.3").build();
        Assert.assertArrayEquals(new String[]{"TLSv1.2"}, tls.getProtocols());
        Assert.assertArrayEquals(new String[]{"TLSv1.3"}, tlsCopy.getProtocols());
        Assert.assertArrayEquals(new String[]{"CIPHER"}, tlsCopy.getCipherSuites());

        BodyReadOptions options = BodyReadOptions.builder()
                .async(true).maxMemorySize(256L).tempDirectory(temp).build();
        BodyReadOptions optionsCopy = options.toBuilder().async(false).build();
        Assert.assertTrue(options.isAsync());
        Assert.assertFalse(optionsCopy.isAsync());
        Assert.assertEquals(256L, optionsCopy.getMaxMemorySize());
        Assert.assertEquals(temp, optionsCopy.getTempDirectory());

        HttpConfig config = HttpConfig.builder()
                .connectTimeout(333).maxRedirects(6).ioBufferSize(777)
                .protocols("TLSv1.2").keepAlive(false).build();
        HttpConfig configCopy = config.toBuilder().connectTimeout(444).build();
        Assert.assertEquals(333, config.getTimeouts().getConnectTimeout());
        Assert.assertEquals(444, configCopy.getTimeouts().getConnectTimeout());
        Assert.assertEquals(6, configCopy.getRedirectPolicy().getMaxRedirects());
        Assert.assertEquals(777, configCopy.getBuffer().getIoBufferSize());
        Assert.assertArrayEquals(new String[]{"TLSv1.2"}, configCopy.getTls().getProtocols());
        Assert.assertFalse(configCopy.isKeepAlive());
    }

    /**
     * 非法参数在 build 时抛 IllegalArgumentException
     */
    @Test
    public void testInvalidArguments() {
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpTimeouts.builder().connectTimeout(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpTimeouts.builder().readTimeout(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpTimeouts.builder().callTimeout(-1L).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpRedirectPolicy.builder().maxRedirects(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpBufferConfig.builder().ioBufferSize(0).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpBufferConfig.builder().ioBufferSize(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpBufferConfig.builder().defaultMaxMemorySize(-1L).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                BodyReadOptions.builder().maxMemorySize(-1L).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().connectTimeout(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().maxRedirects(-1).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().ioBufferSize(0).build();
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().defaultMaxMemorySize(-1L).build();
            }
        });
        // null 子配置拒绝
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().timeouts(null);
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().redirectPolicy(null);
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().tls(null);
            }
        });
        assertIllegal(new Runnable() {
            @Override
            public void run() {
                HttpConfig.builder().buffer(null);
            }
        });
    }

    /**
     * HttpHeaders 与配置模块相互独立
     */
    @Test
    public void testHttpHeadersIndependentFromConfig() {
        HttpHeaders headers = HttpHeaders.builder()
                .add("Authorization", "Bearer token")
                .add("X-Trace-Id", "abc")
                .build();
        HttpConfig config = HttpConfig.defaults();
        HttpConfig custom = HttpConfig.builder().stripSensitiveHeadersOnCrossOrigin(true).build();

        Assert.assertEquals("Bearer token", headers.get("Authorization"));
        Assert.assertEquals("abc", headers.get("X-Trace-Id"));
        Assert.assertEquals(2, headers.size());
        Assert.assertTrue(custom.getRedirectPolicy().isStripSensitiveHeadersOnCrossOrigin());
        Assert.assertNotNull(config.getRedirectPolicy());
    }

    private static void assertIllegal(Runnable runnable) {
        try {
            runnable.run();
            Assert.fail("期望抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
