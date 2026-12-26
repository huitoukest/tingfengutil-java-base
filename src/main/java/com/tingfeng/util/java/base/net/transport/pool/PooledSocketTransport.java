package com.tingfeng.util.java.base.net.transport.pool;

import com.tingfeng.util.java.base.net.HttpCancelledException;
import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.HttpMethod;
import com.tingfeng.util.java.base.net.HttpTimeoutException;
import com.tingfeng.util.java.base.net.HttpTlsConfig;
import com.tingfeng.util.java.base.net.RequestBody;
import com.tingfeng.util.java.base.net.transport.CancelToken;
import com.tingfeng.util.java.base.net.transport.HttpTransport;
import com.tingfeng.util.java.base.net.transport.TransportRequest;
import com.tingfeng.util.java.base.net.transport.TransportResponse;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 纯 Java 8 Socket/SSLSocket HTTP/1.1 连接池传输实现（零第三方依赖）。
 *
 * 特性：
 * <ul>
 *   <li>按协议/主机/端口/代理/TLS 身份分路由复用连接，支持 maxTotal 与 maxPerRoute 限额与等待超时；</li>
 *   <li>支持直连、HTTP 代理（含 HTTPS CONNECT 隧道）与 SOCKS 代理；</li>
 *   <li>支持 TLS 参数、主机名校验与握手超时；</li>
 *   <li>支持固定长度/chunked/close-delimited 响应体与精确回收；</li>
 *   <li>支持 callTimeout / writeTimeout / readTimeout / acquireTimeout / CancelToken；
 *       复用连接在无响应字节前失败时可重放一次；</li>
 *   <li>不做解压、重定向、Cookie 与状态校验（由核心层负责）。</li>
 * </ul>
 *
 * @author huitoukest
 */
public final class PooledSocketTransport implements HttpTransport, Closeable {

    private static final int MAX_HEADER_COUNT = 1000;
    private static final int MAX_HEADER_BYTES = 256 * 1024;
    private static final int MAX_TRAILER_COUNT = 100;
    private static final int DEFAULT_PORTS_HTTP = 80;
    private static final int DEFAULT_PORTS_HTTPS = 443;

    private static final ScheduledThreadPoolExecutor WATCHDOG = createWatchdog();
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger(1);

    private static ScheduledThreadPoolExecutor createWatchdog() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(2, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "tingfeng-pool-watchdog-" + THREAD_SEQ.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        });
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    private final ConnectionPoolConfig poolConfig;
    /** 路由表并发化，避免 acquire/release 竞争全局锁 */
    private final ConcurrentHashMap<PoolKey, RoutePool> pools =
            new ConcurrentHashMap<PoolKey, RoutePool>();
    /** Socket 为引用语义，ConcurrentHashMap 提供与 IdentityHashMap 等价的键身份 */
    private final ConcurrentHashMap<Socket, PooledConnection> allConnections =
            new ConcurrentHashMap<Socket, PooledConnection>();
    private final Set<RoutePool> routesWithWaiters = ConcurrentHashMap.newKeySet();
    /** 全局配额：空闲 + 在用 + 新建预占，严格不超过 maxTotal */
    private final AtomicInteger globalPermits = new AtomicInteger();
    /** 仅串行化新连接登记与 close()，不参与 acquire/release 热路径 */
    private final ReentrantLock closeLock = new ReentrantLock();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private final AtomicLong createdCount = new AtomicLong();
    private final AtomicLong reusedCount = new AtomicLong();
    private final AtomicLong closedCount = new AtomicLong();
    private final AtomicLong evictedCount = new AtomicLong();

    public PooledSocketTransport() {
        this(ConnectionPoolConfig.defaults());
    }

    public PooledSocketTransport(ConnectionPoolConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.poolConfig = config;
    }

    public ConnectionPoolConfig getPoolConfig() {
        return poolConfig;
    }

    /**
     * 返回连接池当前统计快照。
     *
     * @return 不可变统计快照
     */
    public ConnectionPoolStats getPoolStats() {
        int idle = 0;
        int inUse = 0;
        for (RoutePool route : pools.values()) {
            route.lock.lock();
            try {
                idle += route.idle.size();
                inUse += route.inUse;
            } finally {
                route.lock.unlock();
            }
        }
        int totalOpen = allConnections.size();
        int active = totalOpen - idle;
        return new ConnectionPoolStats(createdCount.get(), reusedCount.get(), closedCount.get(), evictedCount.get(),
                idle, Math.max(0, active), totalOpen);
    }

    /**
     * 关闭池中所有空闲与在用连接并禁止后续 execute；幂等。
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        List<PooledConnection> toClose = new ArrayList<PooledConnection>();
        closeLock.lock();
        try {
            for (RoutePool route : pools.values()) {
                route.lock.lock();
                try {
                    Iterator<PooledConnection> it = route.idle.iterator();
                    while (it.hasNext()) {
                        PooledConnection conn = it.next();
                        it.remove();
                        route.idleCount--;
                        if (retirePoppedIdle(conn, false)) {
                            toClose.add(conn);
                        }
                    }
                    route.cancelAllWaitersLocked();
                } finally {
                    route.lock.unlock();
                }
            }
            for (Map.Entry<Socket, PooledConnection> entry : allConnections.entrySet()) {
                if (retireInUse(entry.getValue())) {
                    toClose.add(entry.getValue());
                }
            }
        } finally {
            closeLock.unlock();
        }
        wakeRoutes();
        for (PooledConnection conn : toClose) {
            closeQuietly(conn.socket);
        }
    }

    @Override
    public TransportResponse execute(TransportRequest request) throws IOException {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        final URL url = request.getUrl();
        final String protocol = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.ROOT);
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            throw new IOException("url must use http or https protocol: " + url);
        }
        final HttpConfig config = request.getConfig();
        final PoolKey key = PoolKey.of(url, config);
        final RequestContext ctx = new RequestContext(request.getCancelToken());
        boolean success = false;
        try {
            checkCancelled(ctx, url);
            checkOpen();
            ctx.registerCancel();
            scheduleCallTimeout(ctx, config, url);

            long acquireTimeout = config.getTimeouts().getPoolAcquireTimeout() > 0
                    ? config.getTimeouts().getPoolAcquireTimeout()
                    : poolConfig.getAcquireTimeoutMillis();

            for (int attempt = 0; attempt < 2; attempt++) {
                checkCancelled(ctx, url);
                checkOpen();
                PooledConnection reused = acquireOrReserve(key, acquireTimeout, ctx, url);
                PooledConnection conn;
                boolean isReused = reused != null;
                if (isReused) {
                    conn = reused;
                } else {
                    conn = createConnection(key, request, ctx);
                }
                ctx.attach(conn);
                long[] headBytes = new long[1];
                try {
                    conn.setReadTimeout(config.getTimeouts().getReadTimeout());
                    HeadResult head = exchangeHead(conn, request, key, ctx, headBytes);
                    ResponseInputStream body = new ResponseInputStream(this, conn, ctx, head,
                            config.getTimeouts().getCallTimeout(), url);
                    success = true;
                    return new TransportResponse(head.status, head.headers, body);
                } catch (IOException e) {
                    boolean retry = attempt == 0
                            && isReused
                            && headBytes[0] == 0L
                            && (request.getBody() == null || request.getBody().isRepeatable())
                            && !ctx.cancelled.get()
                            && !ctx.timedOut.get()
                            && !ctx.writeTimedOut.get()
                            && !isClosed();
                    ctx.release(conn, false);
                    if (retry) {
                        continue;
                    }
                    throw translateFailure(e, ctx, config, url);
                } catch (RuntimeException e) {
                    ctx.release(conn, false);
                    throw e;
                }
            }
            throw new IOException("failed to execute request after retry: " + url);
        } finally {
            if (!success) {
                cancelFuture(ctx.callFuture);
                cancelFuture(ctx.writeFuture);
                ctx.unregisterCancel();
            }
        }
    }

    // ==================== 池管理 ====================

    private boolean isClosed() {
        return closed.get();
    }

    private void checkOpen() throws IOException {
        if (isClosed()) {
            throw new IOException("transport closed");
        }
    }

    private static void checkCancelled(RequestContext ctx, URL url) {
        if (ctx.cancelled.get()) {
            throw new HttpCancelledException("HTTP request cancelled: " + url);
        }
    }

    private void checkAcquireState(RequestContext ctx, URL url, PoolKey key) throws IOException {
        if (closed.get()) {
            throw new IOException("transport closed");
        }
        if (ctx.cancelled.get()) {
            throw new HttpCancelledException("HTTP request cancelled: " + url);
        }
        if (ctx.timedOut.get()) {
            throw new HttpTimeoutException("HTTP call timeout: " + url);
        }
    }

    private RoutePool getOrCreateRoute(PoolKey key) {
        RoutePool route = pools.get(key);
        if (route == null) {
            RoutePool created = new RoutePool();
            route = pools.putIfAbsent(key, created);
            if (route == null) {
                route = created;
            }
        }
        return route;
    }

    private boolean incrementGlobalPermit() {
        int maxTotal = poolConfig.getMaxTotal();
        for (;;) {
            int current = globalPermits.get();
            if (current >= maxTotal) {
                return false;
            }
            if (globalPermits.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void wakeRoutes() {
        for (RoutePool route : routesWithWaiters) {
            route.lock.lock();
            try {
                route.wakeWaitersLocked();
            } finally {
                route.lock.unlock();
            }
        }
    }

    /**
     * 获取空闲连接或等待归还交接；无可用空闲连接且配额允许时预占配额并返回 null。
     * 所有连接状态变更仅在路由级锁内完成，不参与全局锁竞争。
     */
    private PooledConnection acquireOrReserve(PoolKey key, long acquireTimeout,
                                              RequestContext ctx, URL url) throws IOException {
        long deadline = acquireTimeout > 0 ? System.nanoTime() + acquireTimeout * 1000000L : 0L;
        List<PooledConnection> evicted = new ArrayList<PooledConnection>();
        RoutePool route = getOrCreateRoute(key);
        Waiter waiter = new Waiter();
        boolean registered = false;
        PooledConnection abortedHandoff = null;
        try {
            route.lock.lock();
            try {
                for (;;) {
                    checkAcquireState(ctx, url, key);
                    PooledConnection conn = pollIdleLocked(route, evicted);
                    if (conn != null) {
                        return conn;
                    }
                    // 先检查路由配额再 CAS 全局配额：两者均原子预占，绝不超限
                    if (route.inUse + route.idleCount < poolConfig.getMaxPerRoute()
                            && incrementGlobalPermit()) {
                        route.inUse++;
                        return null;
                    }
                    if (ctx.cancelled.get() || ctx.timedOut.get() || closed.get()) {
                        continue;
                    }
                    // 在释放路由锁前登记等待者，避免与配额释放的唤醒竞争丢失
                    if (!registered) {
                        ctx.setWaiter(route, waiter);
                        route.waiters.addLast(waiter);
                        if (route.waiters.size() == 1) {
                            routesWithWaiters.add(route);
                        }
                        registered = true;
                    }
                    if (waiter.cancelled) {
                        continue; // 取消/超时/关闭已唤醒，下一轮 checkAcquireState 抛出
                    }
                    if (acquireTimeout == 0L) {
                        route.changed.await();
                    } else {
                        long remainingNanos = deadline - System.nanoTime();
                        if (remainingNanos <= 0L) {
                            throw new HttpTimeoutException(
                                    "pool acquire timeout after " + acquireTimeout + " ms for " + key);
                        }
                        route.changed.await(remainingNanos, TimeUnit.NANOSECONDS);
                    }
                    if (waiter.handedOff != null) {
                        PooledConnection hand = waiter.handedOff;
                        waiter.handedOff = null;
                        if (closed.get() || ctx.cancelled.get() || ctx.timedOut.get()) {
                            abortedHandoff = hand;
                            continue;
                        }
                        reusedCount.incrementAndGet();
                        hand.lastUsedNanos = System.nanoTime();
                        return hand;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (ctx.cancelled.get()) {
                    throw new HttpCancelledException("HTTP request cancelled: " + url, e);
                }
                throw new IOException("interrupted while acquiring pooled connection for " + key, e);
            } finally {
                route.lock.unlock();
                if (registered) {
                    if (waiter.handedOff != null) {
                        abortedHandoff = waiter.handedOff;
                        waiter.handedOff = null;
                    }
                    if (route.waiters.remove(waiter) && route.waiters.isEmpty()) {
                        routesWithWaiters.remove(route);
                    }
                }
                ctx.setWaiter(null, null);
            }
        } finally {
            if (!evicted.isEmpty()) {
                for (PooledConnection old : evicted) {
                    closeQuietly(old.socket);
                }
                wakeRoutes();
            }
            if (abortedHandoff != null) {
                closeConnection(abortedHandoff);
            }
        }
    }

    private PooledConnection createConnection(PoolKey key, TransportRequest request,
                                              RequestContext ctx) throws IOException {
        Socket socket = null;
        boolean registered = false;
        try {
            socket = openSocket(key, request, ctx);
            if (ctx.cancelled.get()) {
                throw new HttpCancelledException("HTTP request cancelled: " + request.getUrl());
            }
            if (ctx.timedOut.get()) {
                throw new HttpTimeoutException("HTTP call timeout: " + request.getUrl());
            }
            PooledConnection conn = registerNewConnection(key, socket,
                    request.getConfig().getBuffer().getIoBufferSize());
            registered = true;
            socket = null;
            return conn;
        } catch (IOException e) {
            releaseReservation(key);
            throw translateFailure(e, ctx, request.getConfig(), request.getUrl());
        } catch (RuntimeException e) {
            releaseReservation(key);
            throw e;
        } finally {
            if (!registered) {
                // openSocket 可能在 TLS 握手/主机名校验失败时抛出：关闭 ctx 中记录的活动 socket，避免泄漏连接
                Socket active = ctx.takeActiveSocket();
                if (active != null && active != socket) {
                    closeQuietly(active);
                }
            } else {
                // 连接已交由连接池管理，清空 ctx 的临时活动 socket 引用（由 PooledConnection 负责关闭）
                ctx.setActiveSocket(null);
            }
            if (socket != null) {
                closeQuietly(socket);
            }
        }
    }

    private PooledConnection registerNewConnection(PoolKey key, Socket socket, int ioBufferSize)
            throws IOException {
        closeLock.lock();
        try {
            if (closed.get()) {
                throw new IOException("transport closed");
            }
            PooledConnection conn = new PooledConnection(key, socket, ioBufferSize);
            allConnections.put(socket, conn);
            createdCount.incrementAndGet();
            return conn;
        } finally {
            closeLock.unlock();
        }
    }

    private void releaseReservation(PoolKey key) {
        RoutePool route = pools.get(key);
        if (route == null) {
            return;
        }
        boolean released = false;
        route.lock.lock();
        try {
            if (route.inUse > 0) {
                route.inUse--;
                released = true;
            }
        } finally {
            route.lock.unlock();
        }
        if (released) {
            globalPermits.decrementAndGet();
            wakeRoutes();
        }
    }

    private void releaseConnection(PooledConnection conn, boolean reusable) {
        RoutePool route = pools.get(conn.key);
        if (route == null) {
            closeConnection(conn);
            return;
        }
        List<PooledConnection> evicted = new ArrayList<PooledConnection>();
        boolean retired = false;
        boolean handedOff = false;
        route.lock.lock();
        try {
            if (conn.closed || closed.get() || !reusable) {
                retired = retireInUseLocked(conn, route);
            } else {
                Waiter waiter = route.waiters.pollFirst();
                while (waiter != null && waiter.cancelled) {
                    waiter = route.waiters.pollFirst();
                }
                if (waiter != null) {
                    if (route.waiters.isEmpty()) {
                        routesWithWaiters.remove(route);
                    }
                    // 直接交接：复用配额从归还者转移给等待者，不进入 idle
                    waiter.handedOff = conn;
                    waiter.cancelled = true;
                    route.changed.signalAll();
                    handedOff = true;
                } else {
                    conn.inUse = false;
                    conn.lastUsedNanos = System.nanoTime();
                    route.idle.addLast(conn);
                    route.idleCount++;
                    evictExpiredIdleLocked(route, evicted);
                }
            }
        } finally {
            route.lock.unlock();
        }
        if (!evicted.isEmpty()) {
            for (PooledConnection old : evicted) {
                closeQuietly(old.socket);
            }
            wakeRoutes();
        }
        if (retired) {
            wakeRoutes();
            closeQuietly(conn.socket);
        } else if (handedOff) {
            // 交接完成，无需唤醒其他等待者
        }
    }

    private void closeConnection(PooledConnection conn) {
        if (retireInUse(conn)) {
            closeQuietly(conn.socket);
        }
    }

    /**
     * 摘除并计数一条在用连接；allConnections.remove(key, conn) 为唯一计数与释放配额的闸门。
     */
    private boolean retireInUse(PooledConnection conn) {
        RoutePool route = pools.get(conn.key);
        if (route == null) {
            if (!allConnections.remove(conn.socket, conn)) {
                conn.closed = true;
                conn.inUse = false;
                return false;
            }
            conn.closed = true;
            conn.inUse = false;
            closedCount.incrementAndGet();
            globalPermits.decrementAndGet();
            wakeRoutes();
            return true;
        }
        boolean retired;
        route.lock.lock();
        try {
            retired = retireInUseLocked(conn, route);
        } finally {
            route.lock.unlock();
        }
        if (retired) {
            wakeRoutes();
        }
        return retired;
    }

    private boolean retireInUseLocked(PooledConnection conn, RoutePool route) {
        if (!allConnections.remove(conn.socket, conn)) {
            conn.closed = true;
            conn.inUse = false;
            return false;
        }
        conn.closed = true;
        conn.inUse = false;
        if (route.inUse > 0) {
            route.inUse--;
        }
        closedCount.incrementAndGet();
        globalPermits.decrementAndGet();
        return true;
    }

    /**
     * 摘除并计数一条已从 route.idle 弹出且已扣减 idleCount 的空闲连接。
     */
    private boolean retirePoppedIdle(PooledConnection conn, boolean evicted) {
        if (!allConnections.remove(conn.socket, conn)) {
            return false;
        }
        conn.closed = true;
        conn.inUse = false;
        closedCount.incrementAndGet();
        if (evicted) {
            evictedCount.incrementAndGet();
        }
        globalPermits.decrementAndGet();
        return true;
    }

    private boolean idleExpired(PooledConnection conn) {
        long timeout = poolConfig.getIdleTimeoutMillis();
        return timeout > 0 && System.nanoTime() - conn.lastUsedNanos >= timeout * 1000000L;
    }

    private PooledConnection pollIdleLocked(RoutePool route, List<PooledConnection> evicted) {
        evictExpiredIdleLocked(route, evicted);
        while (!route.idle.isEmpty()) {
            PooledConnection conn = route.idle.pollLast();
            route.idleCount--;
            if (conn.closed) {
                // 理论上已由路由锁内摘除；防御性回收其配额与计数
                if (retirePoppedIdle(conn, false)) {
                    evicted.add(conn);
                }
                continue;
            }
            conn.inUse = true;
            conn.lastUsedNanos = System.nanoTime();
            reusedCount.incrementAndGet();
            return conn;
        }
        return null;
    }

    private void evictExpiredIdleLocked(RoutePool route, List<PooledConnection> evicted) {
        if (poolConfig.getIdleTimeoutMillis() <= 0 || route.idle.isEmpty()) {
            return;
        }
        Iterator<PooledConnection> it = route.idle.iterator();
        while (it.hasNext()) {
            PooledConnection conn = it.next();
            if (idleExpired(conn)) {
                it.remove();
                route.idleCount--;
                if (retirePoppedIdle(conn, true)) {
                    evicted.add(conn);
                }
            }
        }
    }

    // ==================== 连接建立 ====================

    private Socket openSocket(PoolKey key, TransportRequest request, RequestContext ctx)
            throws IOException {
        HttpConfig config = request.getConfig();
        int connectTimeout = config.getTimeouts().getConnectTimeout();
        Proxy proxy = config.getProxy();

        Socket socket;
        boolean httpProxyConnect = false;
        if (proxy == null || proxy.type() == Proxy.Type.DIRECT) {
            socket = new Socket();
            ctx.setActiveSocket(socket);
            socket.connect(new InetSocketAddress(key.getHost(), key.getPort()), connectTimeout);
        } else if (proxy.type() == Proxy.Type.SOCKS) {
            socket = new Socket(proxy);
            ctx.setActiveSocket(socket);
            socket.connect(new InetSocketAddress(key.getHost(), key.getPort()), connectTimeout);
        } else if (proxy.type() == Proxy.Type.HTTP) {
            if (!(proxy.address() instanceof InetSocketAddress)) {
                throw new IOException("HTTP proxy requires an InetSocketAddress: " + proxy);
            }
            InetSocketAddress proxyAddress = (InetSocketAddress) proxy.address();
            socket = new Socket();
            ctx.setActiveSocket(socket);
            socket.connect(proxyAddress, connectTimeout);
            if ("https".equals(key.getScheme())) {
                establishProxyTunnel(socket, key, request, ctx);
                httpProxyConnect = true;
            }
        } else {
            throw new IOException("unsupported proxy type: " + proxy.type());
        }

        socket.setTcpNoDelay(true);
        socket.setSoTimeout(config.getTimeouts().getReadTimeout());

        if ("https".equals(key.getScheme())) {
            socket = wrapTls(socket, key, config, ctx);
        } else if (httpProxyConnect) {
            // 不会出现：HTTPS 经 CONNECT 后已执行 TLS 分层
            throw new IllegalStateException("unexpected proxy tunnel state");
        }
        return socket;
    }

    /**
     * 向 HTTP 代理发送 CONNECT host:port 隧道请求，仅 200 视为成功。
     */
    private void establishProxyTunnel(Socket socket, PoolKey key, TransportRequest request,
                                      RequestContext ctx) throws IOException {
        String authority = PoolKey.headerHost(key.getHost()) + ":" + key.getPort();
        StringBuilder connect = new StringBuilder();
        connect.append("CONNECT ").append(authority).append(" HTTP/1.1\r\n");
        connect.append("Host: ").append(authority).append("\r\n");
        List<String> proxyAuth = request.getHeaders().getAll("Proxy-Authorization");
        for (String value : proxyAuth) {
            writeHeaderLine(socket.getOutputStream(), "Proxy-Authorization", value);
        }
        connect.append("\r\n");
        socket.getOutputStream().write(connect.toString().getBytes(StandardCharsets.ISO_8859_1));
        socket.getOutputStream().flush();

        // 直接读底层InputStream（无缓冲预读），避免吞掉 TLS ServerHello 字节
        LineReader reader = new LineReader(socket.getInputStream(), LineReader.MAX_LINE_BYTES);
        String statusLine = reader.readLine();
        if (statusLine == null) {
            throw new IOException("empty CONNECT response from proxy");
        }
        int code = parseStatusCode(statusLine);
        if (code != 200) {
            throw new IOException("proxy CONNECT failed: " + statusLine);
        }
        int headerCount = 0;
        int headerBytes = 0;
        while (true) {
            String line = reader.readLine();
            if (line == null) {
                throw new IOException("unexpected EOF in CONNECT response headers");
            }
            headerBytes += line.length() + 2;
            if (headerBytes > MAX_HEADER_BYTES) {
                throw new IOException("CONNECT response headers too large");
            }
            if (line.length() == 0) {
                break;
            }
            if (++headerCount > MAX_HEADER_COUNT) {
                throw new IOException("too many CONNECT response headers");
            }
        }
    }

    private Socket wrapTls(Socket plain, PoolKey key, HttpConfig config, RequestContext ctx)
            throws IOException {
        HttpTlsConfig tls = config.getTls();
        SSLSocketFactory factory = null;
        if (tls != null) {
            factory = tls.getSslSocketFactory();
            if (factory == null && tls.getSslContext() != null) {
                factory = tls.getSslContext().getSocketFactory();
            }
        }
        if (factory == null) {
            factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        }
        final SSLSocket ssl = (SSLSocket) factory.createSocket(plain, key.getHost(), key.getPort(), true);
        ctx.setActiveSocket(ssl);

        String[] protocols = tls == null ? null : tls.getProtocols();
        String[] cipherSuites = tls == null ? null : tls.getCipherSuites();
        if (protocols != null && protocols.length > 0) {
            ssl.setEnabledProtocols(protocols);
        }
        if (cipherSuites != null && cipherSuites.length > 0) {
            ssl.setEnabledCipherSuites(cipherSuites);
        }
        HostnameVerifier verifier = tls == null ? null : tls.getHostnameVerifier();
        SSLParameters params = ssl.getSSLParameters();
        if (verifier == null) {
            params.setEndpointIdentificationAlgorithm("HTTPS");
        } else {
            params.setEndpointIdentificationAlgorithm(null);
        }
        ssl.setSSLParameters(params);

        int handshakeTimeout = config.getTimeouts().getTlsHandshakeTimeout() > 0
                ? config.getTimeouts().getTlsHandshakeTimeout()
                : config.getTimeouts().getReadTimeout();
        ssl.setSoTimeout(handshakeTimeout);
        try {
            ssl.startHandshake();
        } catch (SocketTimeoutException e) {
            throw new HttpTimeoutException("TLS handshake timeout after " + handshakeTimeout
                    + " ms: " + key, e);
        }
        if (verifier != null) {
            SSLSession session = ssl.getSession();
            if (!verifier.verify(key.getHost(), session)) {
                throw new IOException("hostname verification failed");
            }
        }
        ssl.setSoTimeout(config.getTimeouts().getReadTimeout());
        ssl.setTcpNoDelay(true);
        return ssl;
    }

    // ==================== 请求写入与响应头读取 ====================

    private HeadResult exchangeHead(PooledConnection conn, TransportRequest request, PoolKey key,
                                    RequestContext ctx, long[] headBytes) throws IOException {
        HttpConfig config = request.getConfig();
        int bufferSize = Math.max(1024, config.getBuffer().getIoBufferSize());
        OutputStream out = new BufferedOutputStream(conn.rawOut, bufferSize);
        scheduleWriteTimeout(ctx, config, request.getUrl());
        try {
            writeRequest(out, request, key, config);
            out.flush();
            if (ctx.writeTimedOut.get()) {
                throw new HttpTimeoutException("HTTP write timeout: " + request.getUrl());
            }
            cancelFuture(ctx.writeFuture);
            ctx.writeFuture = null;
        } catch (IOException e) {
            cancelFuture(ctx.writeFuture);
            ctx.writeFuture = null;
            throw e;
        } catch (RuntimeException e) {
            cancelFuture(ctx.writeFuture);
            ctx.writeFuture = null;
            throw e;
        }

        LineReader reader = new LineReader(conn.bufferedIn, LineReader.MAX_LINE_BYTES);
        try {
            String statusLine = reader.readLine();
            if (statusLine == null) {
                throw new IOException("empty HTTP response from " + request.getUrl());
            }
            String version = parseHttpVersion(statusLine);
            int status = parseStatusCode(statusLine);
            while (status >= 100 && status < 200 && status != 101) {
                readHeaderLines(reader);
                statusLine = reader.readLine();
                if (statusLine == null) {
                    throw new IOException("unexpected EOF after interim response: " + request.getUrl());
                }
                version = parseHttpVersion(statusLine);
                status = parseStatusCode(statusLine);
            }
            HttpHeaders headers = HttpHeaders.fromMap(readHeaderLines(reader));
            return HeadResult.create(version, status, headers, request.getMethod(), config);
        } finally {
            headBytes[0] = reader.bytesRead;
        }
    }

    private void writeRequest(OutputStream out, TransportRequest request, PoolKey key,
                              HttpConfig config) throws IOException {
        URL url = request.getUrl();
        String target = key.getProxyType() == Proxy.Type.HTTP && "http".equals(key.getScheme())
                ? url.toExternalForm()
                : originForm(url);
        String requestLine = request.getMethod().name() + " " + target + " HTTP/1.1\r\n";
        out.write(requestLine.getBytes(StandardCharsets.ISO_8859_1));

        boolean hostWritten = false;
        boolean connectionWritten = false;
        HttpHeaders headers = request.getHeaders();
        for (Map.Entry<String, List<String>> entry : headers.asMap().entrySet()) {
            String lower = entry.getKey().toLowerCase(Locale.ROOT);
            if ("content-length".equals(lower) || "transfer-encoding".equals(lower)) {
                continue;
            }
            for (String value : entry.getValue()) {
                if ("host".equals(lower)) {
                    if (!hostWritten) {
                        writeHeaderLine(out, entry.getKey(), value);
                        hostWritten = true;
                    }
                    continue;
                }
                if ("connection".equals(lower)) {
                    connectionWritten = true;
                }
                writeHeaderLine(out, entry.getKey(), value);
            }
        }
        if (!hostWritten) {
            writeHeaderLine(out, "Host", defaultHostHeader(url, key));
        }
        if (!config.isKeepAlive() && !connectionWritten) {
            writeHeaderLine(out, "Connection", "close");
        }

        RequestBody body = request.getBody();
        long contentLength = body == null ? -1L : body.getContentLength();
        boolean chunkedBody = body != null && contentLength < 0;
        if (body != null) {
            if (chunkedBody) {
                writeHeaderLine(out, "Transfer-Encoding", "chunked");
            } else {
                writeHeaderLine(out, "Content-Length", Long.toString(contentLength));
            }
        }
        out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));

        if (body != null) {
            if (chunkedBody) {
                ChunkedOutputStream chunked = new ChunkedOutputStream(out);
                body.writeTo(chunked);
                chunked.close();
            } else {
                CountingOutputStream counting = new CountingOutputStream(out);
                body.writeTo(counting);
                if (counting.getCount() != contentLength) {
                    throw new IOException("request body length mismatch: declared " + contentLength
                            + ", written " + counting.getCount());
                }
            }
        }
    }

    private static String originForm(URL url) {
        String path = url.getPath();
        if (path == null || path.length() == 0) {
            path = "/";
        }
        String query = url.getQuery();
        return query == null ? path : path + "?" + query;
    }

    private static String defaultHostHeader(URL url, PoolKey key) {
        String host = PoolKey.headerHost(key.getHost());
        int defaultPort = "https".equals(key.getScheme()) ? DEFAULT_PORTS_HTTPS : DEFAULT_PORTS_HTTP;
        return key.getPort() == defaultPort ? host : host + ":" + key.getPort();
    }

    private static void writeHeaderLine(OutputStream out, String name, String value) throws IOException {
        if (name == null || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0) {
            throw new IOException("illegal HTTP header name");
        }
        String safe = value == null ? "" : value;
        if (safe.indexOf('\r') >= 0 || safe.indexOf('\n') >= 0) {
            throw new IOException("illegal HTTP header value for " + name);
        }
        out.write((name + ": " + safe + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
    }

    private static Map<String, List<String>> readHeaderLines(LineReader reader) throws IOException {
        Map<String, List<String>> headers = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        int count = 0;
        int totalBytes = 0;
        while (true) {
            String line = reader.readLine();
            if (line == null) {
                throw new IOException("unexpected EOF while reading HTTP headers");
            }
            totalBytes += line.length() + 2;
            if (totalBytes > MAX_HEADER_BYTES) {
                throw new IOException("HTTP headers too large");
            }
            if (line.length() == 0) {
                return headers;
            }
            if (line.charAt(0) == ' ' || line.charAt(0) == '\t') {
                // obs-fold：忽略续行
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("malformed HTTP header: " + line);
            }
            String name = line.substring(0, colon).trim();
            if (name.length() == 0 || name.indexOf(' ') >= 0 || name.indexOf('\t') >= 0) {
                throw new IOException("malformed HTTP header name: " + name);
            }
            String value = line.substring(colon + 1).trim();
            if (++count > MAX_HEADER_COUNT) {
                throw new IOException("too many HTTP headers");
            }
            List<String> values = headers.get(name);
            if (values == null) {
                values = new ArrayList<String>(1);
                headers.put(name, values);
            }
            values.add(value);
        }
    }

    private static String parseHttpVersion(String statusLine) throws IOException {
        int space = statusLine.indexOf(' ');
        if (space < 0) {
            throw new IOException("invalid HTTP status line: " + statusLine);
        }
        String version = statusLine.substring(0, space);
        if (version.length() != 8 || !version.startsWith("HTTP/")
                || version.charAt(6) != '.'
                || !isDigit(version.charAt(5)) || !isDigit(version.charAt(7))) {
            throw new IOException("invalid HTTP version: " + version);
        }
        return version;
    }

    private static int parseStatusCode(String statusLine) throws IOException {
        int pos = statusLine.indexOf(' ');
        if (pos < 0) {
            throw new IOException("invalid HTTP status line: " + statusLine);
        }
        while (pos < statusLine.length() && statusLine.charAt(pos) == ' ') {
            pos++;
        }
        if (pos + 3 > statusLine.length()
                || !isDigit(statusLine.charAt(pos))
                || !isDigit(statusLine.charAt(pos + 1))
                || !isDigit(statusLine.charAt(pos + 2))) {
            throw new IOException("invalid HTTP status code: " + statusLine);
        }
        if (pos + 3 < statusLine.length() && statusLine.charAt(pos + 3) != ' ') {
            throw new IOException("invalid HTTP status code: " + statusLine);
        }
        int code = (statusLine.charAt(pos) - '0') * 100
                + (statusLine.charAt(pos + 1) - '0') * 10
                + (statusLine.charAt(pos + 2) - '0');
        if (code < 100 || code > 999) {
            throw new IOException("invalid HTTP status code: " + code);
        }
        return code;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    // ==================== 超时与取消 ====================

    private void scheduleCallTimeout(final RequestContext ctx, HttpConfig config, final URL url) {
        final long callTimeout = config.getTimeouts().getCallTimeout();
        if (callTimeout <= 0) {
            return;
        }
        ctx.callFuture = WATCHDOG.schedule(new Runnable() {
            @Override
            public void run() {
                ctx.timedOut.set(true);
                ctx.wakeWaiter();
                ctx.abort();
            }
        }, callTimeout, TimeUnit.MILLISECONDS);
    }

    private void scheduleWriteTimeout(final RequestContext ctx, HttpConfig config, final URL url) {
        final int writeTimeout = config.getTimeouts().getWriteTimeout();
        if (writeTimeout <= 0) {
            return;
        }
        ctx.writeFuture = WATCHDOG.schedule(new Runnable() {
            @Override
            public void run() {
                ctx.writeTimedOut.set(true);
                ctx.abort();
            }
        }, writeTimeout, TimeUnit.MILLISECONDS);
    }

    private static void cancelFuture(ScheduledFuture<?> future) {
        if (future != null) {
            future.cancel(false);
        }
    }

    /**
     * 将底层传输异常映射为语义异常；HttpTimeoutException/HttpCancelledException 为运行时异常，直接抛出。
     */
    private IOException translateFailure(IOException e, RequestContext ctx,
                                         HttpConfig config, URL url) {
        if (ctx.cancelled.get()) {
            throw new HttpCancelledException("HTTP request cancelled: " + url, e);
        }
        if (ctx.timedOut.get()) {
            long callTimeout = config.getTimeouts().getCallTimeout();
            throw new HttpTimeoutException("HTTP call timeout after " + callTimeout + " ms: " + url, e);
        }
        if (ctx.writeTimedOut.get()) {
            throw new HttpTimeoutException("HTTP write timeout after "
                    + config.getTimeouts().getWriteTimeout() + " ms: " + url, e);
        }
        if (isClosed()) {
            return new IOException("transport closed", e);
        }
        if (e instanceof SocketTimeoutException) {
            throw new HttpTimeoutException("HTTP read timeout after "
                    + config.getTimeouts().getReadTimeout() + " ms: " + url, e);
        }
        return e;
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (Throwable ignored) {
                // best effort
            }
        }
    }

    /**
     * per-route 等待者；handedOff/cancelled 由所属 RoutePool.lock 保护。
     */
    private static final class Waiter {
        PooledConnection handedOff;
        boolean cancelled;
    }

    /**
     * 单路由池：空闲栈、借用/预占计数与等待交接均仅受本路由锁保护，
     * 不同路由完全无锁竞争，复用与归还路径也不触碰全局锁。
     */
    private final class RoutePool {
        final ReentrantLock lock = new ReentrantLock();
        final Condition changed = lock.newCondition();
        final ArrayDeque<PooledConnection> idle = new ArrayDeque<PooledConnection>();
        final ArrayDeque<Waiter> waiters = new ArrayDeque<Waiter>();
        /** 借用中 + 新建预占（等价原 route.inUse） */
        int inUse;
        /** 空闲连接占用的路由配额 */
        int idleCount;

        void wakeWaitersLocked() {
            if (!waiters.isEmpty()) {
                changed.signalAll();
            }
        }

        void cancelAllWaitersLocked() {
            for (Waiter waiter : waiters) {
                waiter.cancelled = true;
            }
            waiters.clear();
            routesWithWaiters.remove(this);
            changed.signalAll();
        }

        void cancelWaiter(Waiter waiter) {
            lock.lock();
            try {
                if (waiter.cancelled) {
                    return;
                }
                waiter.cancelled = true;
                waiters.remove(waiter);
                if (waiters.isEmpty()) {
                    routesWithWaiters.remove(this);
                }
                changed.signalAll();
            } finally {
                lock.unlock();
            }
        }
    }

    /**
     * 单次 execute 的取消/超时上下文，负责在资源释放前原子化摘除连接。
     */
    private final class RequestContext {
        final CancelToken token;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean timedOut = new AtomicBoolean(false);
        final AtomicBoolean writeTimedOut = new AtomicBoolean(false);
        final Object abortLock = new Object();
        volatile ScheduledFuture<?> callFuture;
        volatile ScheduledFuture<?> writeFuture;
        volatile RoutePool waiterRoute;
        volatile Waiter waiter;
        private PooledConnection connection;
        private Socket activeSocket;
        private CancelToken.Registration registration;

        RequestContext(CancelToken token) {
            this.token = token;
        }

        void setWaiter(RoutePool route, Waiter waiter) {
            this.waiterRoute = route;
            this.waiter = waiter;
        }

        /** 取消/超时时唤醒正在等待连接获取的线程 */
        void wakeWaiter() {
            Waiter w = waiter;
            RoutePool route = waiterRoute;
            if (w != null && route != null) {
                route.cancelWaiter(w);
            }
        }

        void registerCancel() {
            if (token == null) {
                return;
            }
            registration = token.onCancel(new Runnable() {
                @Override
                public void run() {
                    cancelled.set(true);
                    wakeWaiter();
                    abort();
                }
            });
        }

        void unregisterCancel() {
            if (registration != null) {
                registration.close();
                registration = null;
            }
        }

        void setActiveSocket(Socket socket) {
            synchronized (abortLock) {
                activeSocket = socket;
            }
        }

        Socket takeActiveSocket() {
            synchronized (abortLock) {
                Socket socket = activeSocket;
                activeSocket = null;
                return socket;
            }
        }

        void attach(PooledConnection conn) {
            synchronized (abortLock) {
                connection = conn;
                activeSocket = conn.socket;
            }
        }

        /**
         * 取消/超时时中断底层 socket 并立即释放配额。
         */
        void abort() {
            PooledConnection conn;
            Socket socket;
            synchronized (abortLock) {
                conn = connection;
                connection = null;
                socket = activeSocket;
                activeSocket = null;
            }
            if (conn != null) {
                closeConnection(conn);
            } else if (socket != null) {
                closeQuietly(socket);
            }
        }

        /**
         * 归还或关闭连接；若已被 abort 则不再操作（避免归还后被取消误杀）。
         */
        void release(PooledConnection conn, boolean reusable) {
            synchronized (abortLock) {
                if (connection != conn) {
                    return;
                }
                connection = null;
                activeSocket = null;
                if (reusable) {
                    releaseConnection(conn, true);
                } else {
                    closeConnection(conn);
                }
            }
        }
    }

    // ==================== 响应体输入流 ====================

    private enum BodyMode {
        EMPTY, FIXED, CHUNKED, CLOSE_DELIMITED
    }

    private static final class HeadResult {
        final int status;
        final String version;
        final HttpHeaders headers;
        final BodyMode mode;
        final long contentLength;
        final boolean reuse;

        private HeadResult(int status, String version, HttpHeaders headers, BodyMode mode,
                           long contentLength, boolean reuse) {
            this.status = status;
            this.version = version;
            this.headers = headers;
            this.mode = mode;
            this.contentLength = contentLength;
            this.reuse = reuse;
        }

        static HeadResult create(String version, int status, HttpHeaders headers,
                                 HttpMethod method, HttpConfig config) throws IOException {
            List<String> connectionTokens = splitTokens(headers.getAll("Connection"));
            boolean closeHeader = connectionTokens.contains("close");
            boolean keepAliveHeader = connectionTokens.contains("keep-alive");

            BodyMode mode;
            long contentLength = -1L;
            boolean noBody = method == HttpMethod.HEAD || status == 204 || status == 304
                    || (status >= 100 && status < 200);
            if (noBody) {
                mode = BodyMode.EMPTY;
            } else {
                List<String> transferEncodings = splitTokens(headers.getAll("Transfer-Encoding"));
                if (!transferEncodings.isEmpty()) {
                    String last = transferEncodings.get(transferEncodings.size() - 1);
                    mode = "chunked".equals(last) ? BodyMode.CHUNKED : BodyMode.CLOSE_DELIMITED;
                } else {
                    List<String> lengths = headers.getAll("Content-Length");
                    if (lengths.isEmpty()) {
                        mode = BodyMode.CLOSE_DELIMITED;
                    } else {
                        contentLength = parseContentLength(lengths);
                        mode = BodyMode.FIXED;
                    }
                }
            }

            boolean reusable = !closeHeader
                    && config.isKeepAlive()
                    && mode != BodyMode.CLOSE_DELIMITED
                    && status != 101
                    && ("HTTP/1.0".equals(version) ? keepAliveHeader : true);
            return new HeadResult(status, version, headers, mode, contentLength, reusable);
        }

        private static List<String> splitTokens(List<String> values) {
            List<String> tokens = new ArrayList<String>();
            for (String value : values) {
                if (value == null) {
                    continue;
                }
                for (String part : value.split(",")) {
                    String token = part.trim().toLowerCase(Locale.ROOT);
                    if (token.length() > 0) {
                        tokens.add(token);
                    }
                }
            }
            return tokens;
        }

        private static long parseContentLength(List<String> values) throws IOException {
            String first = null;
            for (String value : values) {
                String trimmed = value == null ? "" : value.trim();
                if (trimmed.length() == 0) {
                    throw new IOException("invalid Content-Length: " + values);
                }
                for (int i = 0; i < trimmed.length(); i++) {
                    if (!isDigit(trimmed.charAt(i))) {
                        throw new IOException("invalid Content-Length: " + trimmed);
                    }
                }
                if (first != null && !first.equals(trimmed)) {
                    throw new IOException("conflicting Content-Length headers: " + values);
                }
                first = trimmed;
            }
            try {
                return Long.parseLong(first);
            } catch (NumberFormatException e) {
                throw new IOException("invalid Content-Length: " + first, e);
            }
        }
    }

    /**
     * 帧感知响应体流：读完正文归还连接，异常/提前关闭则关闭连接。
     */
    private static final class ResponseInputStream extends InputStream {

        private final PooledSocketTransport pool;
        private final PooledConnection conn;
        private final RequestContext ctx;
        private final HeadResult head;
        private final ScheduledFuture<?> callFuture;
        private final URL url;
        private final LineReader reader;
        private final byte[] single = new byte[1];
        private final byte[] skipBuffer = new byte[8192];
        private long remaining;
        private long chunkRemaining;
        private boolean chunkedDone;
        private boolean eof;
        private boolean closed;
        private boolean finished;
        private boolean failed;

        ResponseInputStream(PooledSocketTransport pool, PooledConnection conn, RequestContext ctx,
                            HeadResult head, long callTimeout, URL url) {
            this.pool = pool;
            this.conn = conn;
            this.ctx = ctx;
            this.head = head;
            this.callFuture = ctx.callFuture;
            this.url = url;
            this.reader = new LineReader(conn.bufferedIn, LineReader.MAX_LINE_BYTES);
            this.remaining = head.contentLength;
            this.eof = head.mode == BodyMode.EMPTY;
        }

        @Override
        public int read() throws IOException {
            int n = read(single, 0, 1);
            return n == -1 ? -1 : single[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (b == null) {
                throw new NullPointerException();
            }
            if (off < 0 || len < 0 || off + len > b.length) {
                throw new IndexOutOfBoundsException();
            }
            if (closed) {
                throw new IOException("response stream already closed");
            }
            if (finished || eof || len == 0) {
                return eof || finished ? -1 : 0;
            }
            if (ctx.cancelled.get()) {
                failed = true;
                finish(false);
                throw new HttpCancelledException("HTTP request cancelled: " + url);
            }
            if (ctx.timedOut.get()) {
                failed = true;
                finish(false);
                throw new IOException("HTTP call timeout: " + url);
            }
            try {
                int n;
                switch (head.mode) {
                    case EMPTY:
                        eof = true;
                        finish(head.reuse);
                        return -1;
                    case FIXED:
                        if (remaining == 0L) {
                            eof = true;
                            finish(head.reuse);
                            return -1;
                        }
                        n = conn.bufferedIn.read(b, off, (int) Math.min(len, remaining));
                        if (n == -1) {
                            throw new IOException("unexpected EOF before Content-Length bytes read");
                        }
                        remaining -= n;
                        if (remaining == 0L) {
                            eof = true;
                            finish(head.reuse);
                        }
                        return n;
                    case CHUNKED:
                        n = readChunked(b, off, len);
                        return n;
                    case CLOSE_DELIMITED:
                        n = conn.bufferedIn.read(b, off, len);
                        if (n == -1) {
                            eof = true;
                            finish(false);
                        }
                        return n;
                    default:
                        throw new IllegalStateException("unknown body mode: " + head.mode);
                }
            } catch (IOException e) {
                failed = true;
                finish(false);
                if (ctx.cancelled.get()) {
                    throw new HttpCancelledException("HTTP request cancelled: " + url, e);
                }
                if (ctx.timedOut.get()) {
                    throw new IOException("HTTP call timeout: " + url, e);
                }
                if (e instanceof SocketTimeoutException) {
                    throw new HttpTimeoutException("HTTP read timeout: " + url, e);
                }
                throw e;
            }
        }

        private int readChunked(byte[] b, int off, int len) throws IOException {
            if (chunkedDone) {
                eof = true;
                finish(head.reuse);
                return -1;
            }
            if (chunkRemaining == 0L) {
                String sizeLine = reader.readLine();
                if (sizeLine == null) {
                    throw new IOException("unexpected EOF while reading chunk size");
                }
                int semicolon = sizeLine.indexOf(';');
                String hex = (semicolon >= 0 ? sizeLine.substring(0, semicolon) : sizeLine).trim();
                if (hex.length() == 0) {
                    throw new IOException("malformed chunk size: " + sizeLine);
                }
                long size = 0L;
                for (int i = 0; i < hex.length(); i++) {
                    int digit = Character.digit(hex.charAt(i), 16);
                    if (digit < 0) {
                        throw new IOException("malformed chunk size: " + sizeLine);
                    }
                    if (size > (Long.MAX_VALUE - digit) / 16L) {
                        throw new IOException("chunk size overflow: " + sizeLine);
                    }
                    size = size * 16L + digit;
                }
                if (size == 0L) {
                    readTrailers();
                    chunkedDone = true;
                    eof = true;
                    finish(head.reuse);
                    return -1;
                }
                chunkRemaining = size;
            }
            int n = conn.bufferedIn.read(b, off, (int) Math.min(len, chunkRemaining));
            if (n == -1) {
                throw new IOException("unexpected EOF inside chunked body");
            }
            chunkRemaining -= n;
            if (chunkRemaining == 0L) {
                expectChunkCrlf();
            }
            return n;
        }

        private void expectChunkCrlf() throws IOException {
            int first = conn.bufferedIn.read();
            if (first == '\r') {
                int second = conn.bufferedIn.read();
                if (second != '\n') {
                    throw new IOException("malformed chunk terminator");
                }
            } else if (first != '\n') {
                throw new IOException("malformed chunk terminator");
            }
        }

        private void readTrailers() throws IOException {
            int count = 0;
            while (true) {
                String line = reader.readLine();
                if (line == null) {
                    throw new IOException("unexpected EOF while reading chunk trailers");
                }
                if (line.length() == 0) {
                    return;
                }
                if (++count > MAX_TRAILER_COUNT) {
                    throw new IOException("too many chunk trailers");
                }
            }
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0 || closed || finished || eof) {
                return 0;
            }
            long skipped = 0;
            while (skipped < n) {
                int read = read(skipBuffer, 0, (int) Math.min(skipBuffer.length, n - skipped));
                if (read == -1) {
                    break;
                }
                skipped += read;
            }
            return skipped;
        }

        @Override
        public int available() throws IOException {
            if (closed || finished || eof) {
                return 0;
            }
            int available = conn.bufferedIn.available();
            return head.mode == BodyMode.FIXED
                    ? (int) Math.min(available, remaining) : available;
        }

        @Override
        public void close() throws IOException {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
            }
            if (!finished) {
                if (head.mode == BodyMode.EMPTY) {
                    finish(head.reuse);
                } else {
                    failed = true;
                    finish(false);
                }
            }
        }

        private void finish(boolean reusable) {
            synchronized (this) {
                if (finished) {
                    return;
                }
                finished = true;
            }
            cancelFuture(callFuture);
            ctx.release(conn, reusable && !failed);
            ctx.unregisterCancel();
        }
    }

    private static final class CountingOutputStream extends OutputStream {
        private final OutputStream out;
        private long count;

        CountingOutputStream(OutputStream out) {
            this.out = out;
        }

        long getCount() {
            return count;
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            count += len;
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }
    }
}
