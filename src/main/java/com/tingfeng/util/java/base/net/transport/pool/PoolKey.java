package com.tingfeng.util.java.base.net.transport.pool;

import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpTlsConfig;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 连接池路由键：协议 + 主机 + 端口 + 代理 + TLS 身份。
 *
 * TLS 身份按 sslContext/sslSocketFactory/hostnameVerifier 的对象引用，
 * 以及 protocols/cipherSuites 的内容区分；Proxy 按类型与地址区分。
 *
 * @author huitoukest
 */
final class PoolKey {

    private final String scheme;
    private final String host;
    private final int port;
    private final Proxy.Type proxyType;
    private final String proxyHost;
    private final int proxyPort;
    private final SSLContext sslContext;
    private final SSLSocketFactory sslSocketFactory;
    private final HostnameVerifier hostnameVerifier;
    private final List<String> protocols;
    private final List<String> cipherSuites;
    private final int hash;

    private PoolKey(String scheme, String host, int port, Proxy.Type proxyType,
                    String proxyHost, int proxyPort, SSLContext sslContext,
                    SSLSocketFactory sslSocketFactory, HostnameVerifier hostnameVerifier,
                    String[] protocols, String[] cipherSuites) {
        this.scheme = scheme;
        this.host = host;
        this.port = port;
        this.proxyType = proxyType;
        this.proxyHost = proxyHost;
        this.proxyPort = proxyPort;
        this.sslContext = sslContext;
        this.sslSocketFactory = sslSocketFactory;
        this.hostnameVerifier = hostnameVerifier;
        this.protocols = copy(protocols);
        this.cipherSuites = copy(cipherSuites);

        int h = 17;
        h = 31 * h + this.scheme.hashCode();
        h = 31 * h + this.host.hashCode();
        h = 31 * h + this.port;
        h = 31 * h + (this.proxyType == null ? 0 : this.proxyType.hashCode());
        h = 31 * h + (this.proxyHost == null ? 0 : this.proxyHost.hashCode());
        h = 31 * h + this.proxyPort;
        h = 31 * h + identityHash(this.sslContext);
        h = 31 * h + identityHash(this.sslSocketFactory);
        h = 31 * h + identityHash(this.hostnameVerifier);
        h = 31 * h + this.protocols.hashCode();
        h = 31 * h + this.cipherSuites.hashCode();
        this.hash = h;
    }

    static PoolKey of(URL url, HttpConfig config) {
        String scheme = url.getProtocol().toLowerCase(Locale.ROOT);
        String host = stripBrackets(url.getHost()).toLowerCase(Locale.ROOT);
        int port = url.getPort() != -1 ? url.getPort() : url.getDefaultPort();

        Proxy proxy = config.getProxy();
        Proxy.Type proxyType = null;
        String proxyHost = null;
        int proxyPort = -1;
        if (proxy != null && proxy.type() != Proxy.Type.DIRECT && proxy.address() instanceof InetSocketAddress) {
            proxyType = proxy.type();
            InetSocketAddress address = (InetSocketAddress) proxy.address();
            proxyHost = stripBrackets(address.getHostString()).toLowerCase(Locale.ROOT);
            proxyPort = address.getPort();
        }

        HttpTlsConfig tls = config.getTls();
        return new PoolKey(scheme, host, port, proxyType, proxyHost, proxyPort,
                tls == null ? null : tls.getSslContext(),
                tls == null ? null : tls.getSslSocketFactory(),
                tls == null ? null : tls.getHostnameVerifier(),
                tls == null ? null : tls.getProtocols(),
                tls == null ? null : tls.getCipherSuites());
    }

    /**
     * 去掉 IPv6 字面量主机外的方括号（URL#getHost 在 Java 8 中保留方括号）。
     */
    static String stripBrackets(String host) {
        if (host == null) {
            return "";
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    /**
     * 返回可用于 Host 头/CONNECT 的主机形式（IPv6 字面量带方括号）。
     */
    static String headerHost(String rawHost) {
        String host = stripBrackets(rawHost);
        return host.indexOf(':') >= 0 ? "[" + host + "]" : host;
    }

    private static List<String> copy(String[] source) {
        if (source == null || source.length == 0) {
            return java.util.Collections.emptyList();
        }
        return java.util.Collections.unmodifiableList(new ArrayList<String>(Arrays.asList(source)));
    }

    private static int identityHash(Object object) {
        return object == null ? 0 : System.identityHashCode(object);
    }

    String getScheme() {
        return scheme;
    }

    String getHost() {
        return host;
    }

    int getPort() {
        return port;
    }

    Proxy.Type getProxyType() {
        return proxyType;
    }

    String getProxyHost() {
        return proxyHost;
    }

    int getProxyPort() {
        return proxyPort;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PoolKey)) {
            return false;
        }
        PoolKey other = (PoolKey) o;
        return hash == other.hash
                && scheme.equals(other.scheme)
                && host.equals(other.host)
                && port == other.port
                && proxyType == other.proxyType
                && eqNullable(proxyHost, other.proxyHost)
                && proxyPort == other.proxyPort
                && sslContext == other.sslContext
                && sslSocketFactory == other.sslSocketFactory
                && hostnameVerifier == other.hostnameVerifier
                && protocols.equals(other.protocols)
                && cipherSuites.equals(other.cipherSuites);
    }

    private static boolean eqNullable(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return scheme + "://" + host + ":" + port
                + (proxyType == null ? "" : " via " + proxyType + "@" + proxyHost + ":" + proxyPort);
    }
}
