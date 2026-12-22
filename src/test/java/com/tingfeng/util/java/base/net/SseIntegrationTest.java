package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.sse.Sse;
import com.tingfeng.util.java.base.net.sse.SseCallback;
import com.tingfeng.util.java.base.net.sse.SseEvent;
import com.tingfeng.util.java.base.net.sse.SseResult;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * SSE 模块与核心 HttpResponse 集成测试
 */
public class SseIntegrationTest {

    private MockHttpServer server;

    @Before
    public void setUp() throws Exception {
        server = MockHttpServer.start();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void testSseStreamingEvents() {
        final List<String> data = new ArrayList<String>();
        final List<String> ids = new ArrayList<String>();
        final List<String> eventNames = new ArrayList<String>();
        final List<String> comments = new ArrayList<String>();
        final AtomicBoolean completed = new AtomicBoolean(false);

        SseResult result = Sse.read(
                HttpRequest.get(server.getUrl("/sse?count=3&delay=5"))
                        .header("Accept", "text/event-stream")
                        .execute(),
                new SseCallback() {
                    @Override
                    public boolean onEvent(SseEvent event) {
                        data.add(event.getData());
                        ids.add(event.getId());
                        eventNames.add(event.getEvent());
                        return true;
                    }

                    @Override
                    public void onComment(String comment) {
                        comments.add(comment);
                    }

                    @Override
                    public void onComplete() {
                        completed.set(true);
                    }
                });

        assertEquals(Arrays.asList("chunk-0", "chunk-1", "chunk-2", "[DONE]"), data);
        assertEquals(Arrays.asList("0", "1", "2", "2"), ids);
        assertEquals(Arrays.asList("message", "message", "message", "message"), eventNames);
        assertEquals(Arrays.asList("keepalive"), comments);
        assertEquals(4, result.getEventCount());
        assertFalse(result.isStoppedEarly());
        assertEquals("2", result.getLastEventId());
        assertTrue(completed.get());
    }

    @Test
    public void testSseStopEarly() {
        final List<String> data = new ArrayList<String>();
        final AtomicBoolean completed = new AtomicBoolean(false);
        SseResult result = Sse.read(
                HttpRequest.get(server.getUrl("/sse?count=5&delay=5")).execute(),
                new SseCallback() {
                    @Override
                    public boolean onEvent(SseEvent event) {
                        data.add(event.getData());
                        return false;
                    }

                    @Override
                    public void onComplete() {
                        completed.set(true);
                    }
                });
        assertEquals(Arrays.asList("chunk-0"), data);
        assertTrue(result.isStoppedEarly());
        assertEquals(1, result.getEventCount());
        assertFalse(completed.get());
    }

    @Test
    public void testSseNon2xxStatusCheck() {
        try {
            Sse.read(HttpRequest.get(server.getUrl("/status/500")).execute(), new SseCallback() {
                @Override
                public boolean onEvent(SseEvent event) {
                    return true;
                }
            });
            fail("expected HttpStatusException");
        } catch (HttpStatusException e) {
            assertEquals(500, e.getStatus());
        }
    }

    @Test
    public void testSseCallbackIOExceptionWrapped() {
        try {
            Sse.read(HttpRequest.get(server.getUrl("/sse?count=1&delay=0")).execute(),
                    new SseCallback() {
                        @Override
                        public boolean onEvent(SseEvent event) throws IOException {
                            throw new IOException("callback-fail");
                        }
                    });
            fail("expected HttpBodyException");
        } catch (HttpBodyException e) {
            assertTrue(e.getCause() instanceof IOException);
        }
    }
}
