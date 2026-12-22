package com.tingfeng.util.java.base.net.transport;

import com.tingfeng.util.java.base.net.HttpCancelledException;
import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.HttpTimeoutException;
import com.tingfeng.util.java.base.net.HttpTlsConfig;
import com.tingfeng.util.java.base.net.RequestBody;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLConnection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基于 JDK HttpURLConnection 的默认传输实现（Java 8、零依赖）
 *
 * 职责：单跳请求、流式请求体/响应体、连接复用（成功读完/关闭后不 disconnect）、
 * 超时映射、TLS 基本配置、callTimeout watchdog。
 *
 * @author huitoukest
 */
public final class JdkHttpTransport implements HttpTransport {

    private static final ScheduledThreadPoolExecutor WATCHDOG = createWatchdog();
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger(1);

    private static ScheduledThreadPoolExecutor createWatchdog() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "tingfeng-http-watchdog-" + THREAD_SEQ.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        });
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    @Override
    public TransportResponse execute(TransportRequest request) throws IOException {
        final URL url = request.getUrl();
        final HttpConfig config = request.getConfig();
        final CancelToken cancelToken = request.getCancelToken();
        HttpURLConnection connection = null;
        ScheduledFuture<?> watchdogFuture = null;
        CancelToken.Registration cancelRegistration = null;
        final AtomicBoolean timedOut = new AtomicBoolean(false);
        try {
            if (cancelToken != null && cancelToken.isCancelled()) {
                throw new HttpCancelledException("HTTP call cancelled: " + url);
            }
            URLConnection opened = config.getProxy() == null
                    ? url.openConnection()
                    : url.openConnection(config.getProxy());
            if (!(opened instanceof HttpURLConnection)) {
                throw new IOException("url must use http or https protocol: " + url);
            }
            connection = (HttpURLConnection) opened;
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(config.getTimeouts().getConnectTimeout());
            connection.setReadTimeout(config.getTimeouts().getReadTimeout());
            if (cancelToken != null) {
                final HttpURLConnection target = connection;
                cancelRegistration = cancelToken.onCancel(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            target.disconnect();
                        } catch (Throwable ignored) {
                            // best effort abort
                        }
                    }
                });
            }

            if (connection instanceof HttpsURLConnection) {
                configureTls((HttpsURLConnection) connection, config.getTls());
            }

            applyHeaders(connection, request.getHeaders());
            connection.setRequestMethod(request.getMethod().name());

            RequestBody body = request.getBody();
            int ioBufferSize = config.getBuffer().getIoBufferSize();
            if (body != null) {
                connection.setDoOutput(true);
                long length = body.getContentLength();
                if (length >= 0) {
                    connection.setFixedLengthStreamingMode(length);
                } else {
                    connection.setChunkedStreamingMode(Math.max(1024, ioBufferSize));
                }
            }

            final long callTimeout = config.getTimeouts().getCallTimeout();
            if (callTimeout > 0) {
                final HttpURLConnection target = connection;
                watchdogFuture = WATCHDOG.schedule(new Runnable() {
                    @Override
                    public void run() {
                        timedOut.set(true);
                        try {
                            target.disconnect();
                        } catch (Throwable ignored) {
                            // best effort abort
                        }
                    }
                }, callTimeout, TimeUnit.MILLISECONDS);
            }

            if (body != null) {
                OutputStream rawOut = connection.getOutputStream();
                BufferedOutputStream buffered = new BufferedOutputStream(rawOut, ioBufferSize);
                try {
                    body.writeTo(buffered);
                    buffered.flush();
                } finally {
                    try {
                        buffered.close();
                    } catch (IOException ignored) {
                        // ignore close failure, response code read will surface errors
                    }
                }
            }

            int status;
            try {
                status = connection.getResponseCode();
            } catch (IOException e) {
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new HttpCancelledException("HTTP call cancelled: " + url, e);
                }
                if (timedOut.get()) {
                    throw new HttpTimeoutException("HTTP call timeout after " + callTimeout + " ms: " + url, e);
                }
                throw e;
            }
            if (cancelToken != null && cancelToken.isCancelled()) {
                throw new HttpCancelledException("HTTP call cancelled: " + url);
            }
            if (timedOut.get()) {
                throw new HttpTimeoutException("HTTP call timeout after " + callTimeout + " ms: " + url);
            }
            if (status < 0) {
                throw new IOException("invalid HTTP response status from " + url);
            }

            HttpHeaders headers = HttpHeaders.fromMap(connection.getHeaderFields());
            InputStream rawStream;
            try {
                rawStream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            } catch (IOException e) {
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new HttpCancelledException("HTTP call cancelled: " + url, e);
                }
                if (timedOut.get()) {
                    throw new HttpTimeoutException("HTTP call timeout after " + callTimeout + " ms: " + url, e);
                }
                throw e;
            }
            if (rawStream == null) {
                // 无响应体（如某些错误响应/204）：主动释放连接
                cancel(watchdogFuture);
                if (cancelRegistration != null) {
                    cancelRegistration.close();
                }
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                    // ignore
                }
                return new TransportResponse(status, headers, new ByteArrayInputStream(new byte[0]));
            }
            long contentLength = parseContentLength(headers.get("Content-Length"));
            ManagedInputStream managed = new ManagedInputStream(rawStream, connection, timedOut,
                    watchdogFuture, config.isKeepAlive(), contentLength, cancelToken, cancelRegistration);
            return new TransportResponse(status, headers, managed);
        } catch (IOException e) {
            cancel(watchdogFuture);
            if (cancelRegistration != null) {
                cancelRegistration.close();
            }
            disconnectQuietly(connection);
            if (cancelToken != null && cancelToken.isCancelled()) {
                throw new HttpCancelledException("HTTP call cancelled: " + url, e);
            }
            if (timedOut.get()) {
                throw new HttpTimeoutException("HTTP call timeout: " + url, e);
            }
            throw e;
        } catch (RuntimeException e) {
            cancel(watchdogFuture);
            if (cancelRegistration != null) {
                cancelRegistration.close();
            }
            disconnectQuietly(connection);
            throw e;
        }
    }

    private static void applyHeaders(HttpURLConnection connection, HttpHeaders headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : headers.asMap().entrySet()) {
            String name = entry.getKey();
            List<String> values = entry.getValue();
            if (values == null || values.isEmpty()) {
                continue;
            }
            try {
                for (int i = 0; i < values.size(); i++) {
                    if (i == 0) {
                        connection.setRequestProperty(name, values.get(i));
                    } else {
                        connection.addRequestProperty(name, values.get(i));
                    }
                }
            } catch (IllegalArgumentException restricted) {
                // JDK 限制部分请求头（如 Host/Connection 等），忽略而非中断请求
            }
        }
    }

    private static void configureTls(HttpsURLConnection connection, HttpTlsConfig tls) {
        if (tls == null) {
            return;
        }
        SSLSocketFactory factory = tls.resolveSocketFactory();
        String[] protocols = tls.getProtocols();
        String[] cipherSuites = tls.getCipherSuites();
        boolean hasProtocols = protocols != null && protocols.length > 0;
        boolean hasCipherSuites = cipherSuites != null && cipherSuites.length > 0;
        if (factory == null && (hasProtocols || hasCipherSuites)) {
            factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        }
        if (factory != null) {
            if (hasProtocols || hasCipherSuites) {
                factory = new ConfiguringSSLSocketFactory(factory, protocols, cipherSuites);
            }
            connection.setSSLSocketFactory(factory);
        }
        HostnameVerifier verifier = tls.getHostnameVerifier();
        if (verifier != null) {
            connection.setHostnameVerifier(verifier);
        }
    }

    private static void cancel(ScheduledFuture<?> future) {
        if (future != null) {
            future.cancel(false);
        }
    }

    private static long parseContentLength(String value) {
        if (value == null) {
            return -1L;
        }
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed >= 0 ? parsed : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static void disconnectQuietly(HttpURLConnection connection) {
        if (connection != null) {
            try {
                connection.disconnect();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    /**
     * 包装响应流：读完 EOF 后关闭允许 JDK keep-alive 复用；提前关闭/错误时断开连接
     */
    private static final class ManagedInputStream extends InputStream {

        private final InputStream delegate;
        private final HttpURLConnection connection;
        private final AtomicBoolean timedOut;
        private final ScheduledFuture<?> watchdogFuture;
        private final boolean keepAlive;
        private final long contentLength;
        private final CancelToken cancelToken;
        private final CancelToken.Registration cancelRegistration;
        private long bytesRead;
        private boolean eof;
        private boolean failed;
        private boolean closed;

        private ManagedInputStream(InputStream delegate, HttpURLConnection connection,
                                   AtomicBoolean timedOut, ScheduledFuture<?> watchdogFuture,
                                   boolean keepAlive, long contentLength,
                                   CancelToken cancelToken, CancelToken.Registration cancelRegistration) {
            this.delegate = delegate;
            this.connection = connection;
            this.timedOut = timedOut;
            this.watchdogFuture = watchdogFuture;
            this.keepAlive = keepAlive;
            this.contentLength = contentLength;
            this.cancelToken = cancelToken;
            this.cancelRegistration = cancelRegistration;
            this.eof = contentLength == 0L;
        }

        @Override
        public int read() throws IOException {
            checkOpen();
            if (cancelToken != null && cancelToken.isCancelled()) {
                failed = true;
                throw new IOException("HTTP call cancelled while reading response body");
            }
            try {
                int result = delegate.read();
                if (result == -1) {
                    eof = true;
                } else {
                    bytesRead++;
                    markConsumedIfComplete();
                }
                return result;
            } catch (IOException e) {
                failed = true;
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new IOException("HTTP call cancelled while reading response body", e);
                }
                if (timedOut != null && timedOut.get()) {
                    throw new IOException("HTTP call timeout while reading response body", e);
                }
                throw e;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            checkOpen();
            if (cancelToken != null && cancelToken.isCancelled()) {
                failed = true;
                throw new IOException("HTTP call cancelled while reading response body");
            }
            try {
                int result = delegate.read(b, off, len);
                if (result == -1) {
                    eof = true;
                } else {
                    bytesRead += result;
                    markConsumedIfComplete();
                }
                return result;
            } catch (IOException e) {
                failed = true;
                if (cancelToken != null && cancelToken.isCancelled()) {
                    throw new IOException("HTTP call cancelled while reading response body", e);
                }
                if (timedOut != null && timedOut.get()) {
                    throw new IOException("HTTP call timeout while reading response body", e);
                }
                throw e;
            }
        }

        private void markConsumedIfComplete() {
            if (contentLength >= 0 && bytesRead >= contentLength) {
                eof = true;
            }
        }

        @Override
        public long skip(long n) throws IOException {
            checkOpen();
            return delegate.skip(n);
        }

        @Override
        public int available() throws IOException {
            checkOpen();
            return delegate.available();
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            cancel(watchdogFuture);
            if (cancelRegistration != null) {
                cancelRegistration.close();
            }
            IOException failure = null;
            try {
                delegate.close();
            } catch (IOException e) {
                failure = e;
            } finally {
                if (connection != null && (!keepAlive || failed || !eof)) {
                    try {
                        connection.disconnect();
                    } catch (Throwable ignored) {
                        // ignore
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }

        private void checkOpen() throws IOException {
            if (closed) {
                throw new IOException("response stream already closed");
            }
        }
    }

    /**
     * 将 TLS protocols/cipherSuites 应用到 JDK 创建的 SSLSocket 上
     */
    private static final class ConfiguringSSLSocketFactory extends SSLSocketFactory {

        private final SSLSocketFactory delegate;
        private final String[] protocols;
        private final String[] cipherSuites;

        private ConfiguringSSLSocketFactory(SSLSocketFactory delegate, String[] protocols,
                                            String[] cipherSuites) {
            this.delegate = delegate;
            this.protocols = protocols == null ? null : protocols.clone();
            this.cipherSuites = cipherSuites == null ? null : cipherSuites.clone();
        }

        private Socket configure(Socket socket) {
            if (socket instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) socket;
                if (protocols != null && protocols.length > 0) {
                    ssl.setEnabledProtocols(protocols);
                }
                if (cipherSuites != null && cipherSuites.length > 0) {
                    ssl.setEnabledCipherSuites(cipherSuites);
                }
            }
            return socket;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return configure(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
                throws IOException {
            return configure(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress,
                                   int localPort) throws IOException {
            return configure(delegate.createSocket(address, port, localAddress, localPort));
        }
    }
}
