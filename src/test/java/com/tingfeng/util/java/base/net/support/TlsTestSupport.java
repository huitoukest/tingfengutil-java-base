package com.tingfeng.util.java.base.net.support;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.security.KeyStore;

/**
 * HTTPS 测试证书/SSLContext 辅助（测试资源位于 src/test/resources/http-tls）
 */
public final class TlsTestSupport {

    private static final char[] PASSWORD = "changeit".toCharArray();

    private TlsTestSupport() {
    }

    public static SSLContext serverContext(boolean trustClient) throws Exception {
        return create("server.p12", trustClient ? "trust-client.p12" : null);
    }

    public static SSLContext clientTrustingServer() throws Exception {
        return create(null, "trust-server.p12");
    }

    public static SSLContext clientWithKeyAndTrust() throws Exception {
        return create("client.p12", "trust-server.p12");
    }

    private static SSLContext create(String keyStoreResource, String trustStoreResource) throws Exception {
        KeyManagerFactory kmf = null;
        if (keyStoreResource != null) {
            KeyStore ks = load(keyStoreResource);
            kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, PASSWORD);
        }
        TrustManagerFactory tmf = null;
        if (trustStoreResource != null) {
            KeyStore ts = load(trustStoreResource);
            tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ts);
        }
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf == null ? null : kmf.getKeyManagers(),
                tmf == null ? null : tmf.getTrustManagers(), null);
        return context;
    }

    private static KeyStore load(String resourceName) throws Exception {
        InputStream in = TlsTestSupport.class.getResourceAsStream("/http-tls/" + resourceName);
        if (in == null) {
            throw new IllegalStateException("missing test keystore resource: /http-tls/" + resourceName);
        }
        try {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(in, PASSWORD);
            return keyStore;
        } finally {
            in.close();
        }
    }
}
