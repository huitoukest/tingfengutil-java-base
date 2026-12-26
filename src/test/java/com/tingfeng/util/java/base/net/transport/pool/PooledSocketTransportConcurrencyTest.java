package com.tingfeng.util.java.base.net.transport.pool;

import com.tingfeng.util.java.base.net.HttpCancelledException;
import com.tingfeng.util.java.base.net.HttpConfig;
import com.tingfeng.util.java.base.net.HttpMethod;
import com.tingfeng.util.java.base.net.HttpTimeoutException;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import com.tingfeng.util.java.base.net.transport.CancelToken;
import com.tingfeng.util.java.base.net.transport.TransportRequest;
import com.tingfeng.util.java.base.net.transport.TransportResponse;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * PooledSocketTransport 连接池并发热路径与等待者唤醒测试。
 *
 * @author huitoukest
 */
public class PooledSocketTransportConcurrencyTest {

    private static String drain(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static TransportRequest get(MockHttpServer server, HttpConfig config, CancelToken token)
            throws Exception {
        return new TransportRequest(HttpMethod.GET, new URL(server.getUrl("/echo")),
                null, null, config, token);
    }

    private static void spinUntil(Callable<Boolean> condition, long timeoutMillis) throws Exception {
        long deadline = System.nanoTime() + timeoutMillis * 1000000L;
        while (System.nanoTime() - deadline < 0L) {
            if (condition.call()) {
                return;
            }
            Thread.yield();
        }
        fail("condition not met within " + timeoutMillis + " ms");
    }

    private static void assertConserved(ConnectionPoolStats stats) {
        assertEquals("created == closed + totalOpen", stats.getCreatedCount(),
                stats.getClosedCount() + stats.getTotalOpenCount());
        assertTrue("idle <= totalOpen", stats.getIdleCount() <= stats.getTotalOpenCount());
        assertTrue("inUse >= 0", stats.getInUseCount() >= 0);
    }

    @Test
    public void testConcurrentRoutesRespectQuotasAndConserveStats() throws Exception {
        MockHttpServer s1 = MockHttpServer.start();
        MockHttpServer s2 = MockHttpServer.start();
        PooledSocketTransport transport = new PooledSocketTransport(
                ConnectionPoolConfig.builder().maxTotal(3).maxPerRoute(2).acquireTimeoutMillis(10000).build());
        ExecutorService workers = Executors.newFixedThreadPool(12);
        try {
            final HttpConfig config = HttpConfig.defaults();
            final AtomicInteger peakTotal = new AtomicInteger();
            List<Future<Void>> futures = new ArrayList<Future<Void>>();
            for (int i = 0; i < 12; i++) {
                final MockHttpServer server = (i % 2 == 0) ? s1 : s2;
                final int index = i;
                futures.add(workers.submit(new Callable<Void>() {
                    @Override
                    public Void call() throws Exception {
                        for (int j = 0; j < 3; j++) {
                            TransportResponse response = transport.execute(get(server, config, null));
                            try {
                                peakTotal.accumulateAndGet(transport.getPoolStats().getTotalOpenCount(),
                                        Math::max);
                                assertTrue(drain(response.getBody()).contains("method=GET"));
                            } finally {
                                response.close();
                            }
                        }
                        return null;
                    }
                }));
            }
            for (Future<Void> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
            ConnectionPoolStats stats = transport.getPoolStats();
            assertConserved(stats);
            assertTrue("peak totalOpen=" + peakTotal.get(), peakTotal.get() <= 3);
            assertTrue("totalOpen=" + stats.getTotalOpenCount(), stats.getTotalOpenCount() <= 3);
            assertTrue("created=" + stats.getCreatedCount(), stats.getCreatedCount() <= 3);
            assertEquals(0, stats.getInUseCount());
            assertTrue("reused=" + stats.getReusedCount(), stats.getReusedCount() >= 33L);
            assertTrue("per-route 1 connections=" + s1.getRemotePorts().size(),
                    s1.getRemotePorts().size() <= 2);
            assertTrue("per-route 2 connections=" + s2.getRemotePorts().size(),
                    s2.getRemotePorts().size() <= 2);

            transport.close();
            ConnectionPoolStats closed = transport.getPoolStats();
            assertConserved(closed);
            assertEquals(0, closed.getTotalOpenCount());
            assertEquals(0, closed.getIdleCount());
            assertEquals(0, closed.getInUseCount());
            assertEquals(stats.getCreatedCount(), closed.getClosedCount());
        } finally {
            workers.shutdownNow();
            transport.close();
            s1.close();
            s2.close();
        }
    }

    @Test
    public void testSaturatedSingleConnectionHandoff() throws Exception {
        MockHttpServer server = MockHttpServer.start();
        PooledSocketTransport transport = new PooledSocketTransport(
                ConnectionPoolConfig.builder().maxTotal(1).maxPerRoute(1).acquireTimeoutMillis(10000).build());
        ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            final HttpConfig config = HttpConfig.defaults();
            final AtomicInteger peakTotal = new AtomicInteger();
            List<Future<Void>> futures = new ArrayList<Future<Void>>();
            for (int i = 0; i < 8; i++) {
                futures.add(workers.submit(new Callable<Void>() {
                    @Override
                    public Void call() throws Exception {
                        for (int j = 0; j < 5; j++) {
                            TransportResponse response = transport.execute(get(server, config, null));
                            try {
                                peakTotal.accumulateAndGet(transport.getPoolStats().getTotalOpenCount(),
                                        Math::max);
                                assertTrue(drain(response.getBody()).contains("method=GET"));
                            } finally {
                                response.close();
                            }
                        }
                        return null;
                    }
                }));
            }
            for (Future<Void> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
            ConnectionPoolStats stats = transport.getPoolStats();
            assertConserved(stats);
            assertEquals(1, peakTotal.get());
            assertEquals(1L, stats.getCreatedCount());
            assertEquals(39L, stats.getReusedCount());
            assertEquals(1, stats.getIdleCount());
            assertEquals(0, stats.getInUseCount());
        } finally {
            workers.shutdownNow();
            transport.close();
            server.close();
        }
    }

    @Test
    public void testAcquireTimeoutCancelAndCloseWakeWaiters() throws Exception {
        MockHttpServer server = MockHttpServer.start();
        final PooledSocketTransport transport = new PooledSocketTransport(
                ConnectionPoolConfig.builder().maxTotal(1).maxPerRoute(1).acquireTimeoutMillis(0).build());
        final HttpConfig timedConfig = HttpConfig.builder().poolAcquireTimeout(400).build();
        final HttpConfig infiniteConfig = HttpConfig.builder().poolAcquireTimeout(0).build();
        final CountDownLatch holderEntered = new CountDownLatch(1);
        final CountDownLatch holderRelease = new CountDownLatch(1);
        final AtomicReference<Throwable> holderError = new AtomicReference<Throwable>();
        Thread holder = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    TransportResponse response = transport.execute(
                            get(server, timedConfig, null));
                    try {
                        holderEntered.countDown();
                        holderRelease.await(10, TimeUnit.SECONDS);
                    } finally {
                        response.close();
                    }
                } catch (Throwable t) {
                    holderError.set(t);
                }
            }
        }, "pool-test-holder");
        holder.setDaemon(true);
        holder.start();
        try {
            assertTrue("holder did not acquire connection", holderEntered.await(5, TimeUnit.SECONDS));
            spinUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return transport.getPoolStats().getInUseCount() == 1;
                }
            }, 5000L);

            // 1) acquire 超时及时醒来
            long start = System.nanoTime();
            try {
                transport.execute(get(server, timedConfig, null));
                fail("expected pool acquire HttpTimeoutException");
            } catch (HttpTimeoutException expected) {
                assertTrue(expected.getMessage().contains("pool acquire timeout"));
            }
            assertTrue("acquire timeout took too long",
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2500L);

            // 2) CancelToken 取消等待线程及时醒来
            final CancelToken token = new CancelToken();
            final AtomicReference<Throwable> cancelError = new AtomicReference<Throwable>();
            Thread cancelledWaiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        transport.execute(get(server, infiniteConfig, token));
                    } catch (Throwable t) {
                        cancelError.set(t);
                    }
                }
            }, "pool-test-cancelled-waiter");
            cancelledWaiter.setDaemon(true);
            cancelledWaiter.start();
            spinUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    Thread.State state = cancelledWaiter.getState();
                    return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
                }
            }, 5000L);
            token.cancel();
            cancelledWaiter.join(3000L);
            assertFalseThreadAlive(cancelledWaiter);
            assertTrue("unexpected cancel result: " + cancelError.get(),
                    cancelError.get() instanceof HttpCancelledException
                            || cancelError.get() instanceof IOException);

            // 3) close() 释放无限等待的线程
            final AtomicReference<Throwable> closeError = new AtomicReference<Throwable>();
            Thread closeWaiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        transport.execute(get(server, infiniteConfig, null));
                    } catch (Throwable t) {
                        closeError.set(t);
                    }
                }
            }, "pool-test-close-waiter");
            closeWaiter.setDaemon(true);
            closeWaiter.start();
            spinUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    Thread.State state = closeWaiter.getState();
                    return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
                }
            }, 5000L);
            transport.close();
            closeWaiter.join(3000L);
            assertFalseThreadAlive(closeWaiter);
            assertTrue("unexpected close result: " + closeError.get(),
                    closeError.get() instanceof IOException
                            && "transport closed".equals(closeError.get().getMessage()));

            holderRelease.countDown();
            holder.join(5000L);
            ConnectionPoolStats stats = transport.getPoolStats();
            assertConserved(stats);
            assertEquals(0, stats.getTotalOpenCount());
            assertEquals(0, stats.getInUseCount());
        } finally {
            holderRelease.countDown();
            holder.join(3000L);
            transport.close();
            server.close();
        }
    }

    private static void assertFalseThreadAlive(Thread thread) {
        assertTrue("waiter thread did not wake up: " + thread.getName(), !thread.isAlive());
    }
}
