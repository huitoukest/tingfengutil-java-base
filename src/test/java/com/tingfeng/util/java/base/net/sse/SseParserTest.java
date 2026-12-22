package com.tingfeng.util.java.base.net.sse;

import org.junit.Test;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * SseParser 纯解析器测试（零网络、零核心依赖）
 *
 * 覆盖：单事件、多行 data、event/id/retry、注释、空行分发、混合换行、CRLF 跨 chunk、
 * UTF-8 中文跨字节、未知字段、空 data 不派发、无冒号字段、提前停止、EOF 尾事件、
 * 回调异常传播与 onComplete 调用。
 *
 * @author huitoukest
 */
public class SseParserTest {

    private final SseParser parser = new SseParser();

    @Test
    public void testSingleEvent() throws Exception {
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader("data: hello\n\n"), cb);

        assertEquals(1, result.getEventCount());
        assertFalse(result.isStoppedEarly());
        assertNull(result.getLastEventId());
        assertEquals(1, cb.events.size());
        SseEvent event = cb.events.get(0);
        assertEquals("message", event.getEvent());
        assertEquals("hello", event.getData());
        assertNull(event.getId());
        assertNull(event.getRetry());
        assertEquals(1, cb.completeCount);
        assertTrue(event.toString().contains("hello"));
        assertTrue(result.toString().contains("eventCount=1"));
    }

    @Test
    public void testMultiLineDataAndOneLeadingSpace() throws Exception {
        String text = "data: line1\ndata: line2\ndata:\ndata:  spaced\ndata:last\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(1, result.getEventCount());
        assertEquals("line1\nline2\n\n spaced\nlast", cb.events.get(0).getData());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testEventIdRetryAndStatePersistence() throws Exception {
        String text = "event: update\nid: 42\nretry: 1500\ndata: first\n\n"
                + "data: second\n\n"
                + "id: bad\u0000id\nretry: 30a\ndata: third\n\n"
                + "id:\nretry: 0\ndata: fourth\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(4, result.getEventCount());
        assertEquals("", result.getLastEventId());
        assertEquals("42", cb.events.get(0).getId());
        assertEquals(Long.valueOf(1500L), cb.events.get(0).getRetry());
        assertEquals("update", cb.events.get(0).getEvent());
        assertEquals("message", cb.events.get(1).getEvent());
        assertEquals("42", cb.events.get(1).getId());
        assertEquals(Long.valueOf(1500L), cb.events.get(1).getRetry());
        // id 含 NUL 与非法 retry 均忽略，沿用上一次的值
        assertEquals("42", cb.events.get(2).getId());
        assertEquals(Long.valueOf(1500L), cb.events.get(2).getRetry());
        // 空 id 清空 ID；retry: 0 合法
        assertEquals("", cb.events.get(3).getId());
        assertEquals(Long.valueOf(0L), cb.events.get(3).getRetry());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testComment() throws Exception {
        String text = ": hello\n:  two spaces\n:\ndata: ok\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(1, result.getEventCount());
        assertEquals("ok", cb.events.get(0).getData());
        assertEquals(Arrays.asList("hello", " two spaces", ""), cb.comments);
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testBlankLineDispatchAndEmptyDataNotDispatch() throws Exception {
        String text = "\n\n: comment\n\nevent: ignored\ndata:\n\n"
                + "data: \n\n"
                + "data: real\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(1, result.getEventCount());
        assertEquals("message", cb.events.get(0).getEvent());
        assertEquals("real", cb.events.get(0).getData());
        assertEquals(Arrays.asList("comment"), cb.comments);
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testMixedLineEndings() throws Exception {
        String text = "data: a\r\n\r\n"
                + "data: b\ndata: c\n\r\n"
                + "\r"
                + "data: d\r\r"
                + "data: e\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(4, result.getEventCount());
        assertEquals(Arrays.asList("a", "b\nc", "d", "e"), dataList(cb));
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testCrLfAcrossChunkBoundaries() throws Exception {
        String text = "data: first\r\n\r\nevent: ping\r\nid: 7\r\ndata: second\r\n\r\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new SmallChunkReader(text, 2), cb);

        assertEquals(2, result.getEventCount());
        assertEquals("first", cb.events.get(0).getData());
        assertEquals("message", cb.events.get(0).getEvent());
        assertNull(cb.events.get(0).getId());
        assertEquals("ping", cb.events.get(1).getEvent());
        assertEquals("second", cb.events.get(1).getData());
        assertEquals("7", cb.events.get(1).getId());
        assertEquals("7", result.getLastEventId());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testUtf8ChineseAcrossByteChunks() throws Exception {
        String text = "\uFEFFevent: 中文事件\ndata: 你好，世界\n\ndata: 第二行\n\n";
        InputStream in = new OneByteAtATimeInputStream(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(in, null, cb);

        assertEquals(2, result.getEventCount());
        assertEquals("中文事件", cb.events.get(0).getEvent());
        assertEquals("你好，世界", cb.events.get(0).getData());
        assertEquals("第二行", cb.events.get(1).getData());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testUnknownFieldsIgnored() throws Exception {
        String text = "unknown: value\nfoo\ndata: hi\n\nretry: 250\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(1, result.getEventCount());
        assertEquals("hi", cb.events.get(0).getData());
        assertNull(cb.events.get(0).getRetry());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testFieldWithoutColon() throws Exception {
        String text = "data\n\nevent\ndata: x\n\nid\ndata: y\n\nretry\ndata: z\n\n";
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(3, result.getEventCount());
        assertEquals(Arrays.asList("x", "y", "z"), dataList(cb));
        assertEquals("message", cb.events.get(0).getEvent());
        assertEquals("", cb.events.get(1).getId());
        assertEquals("", result.getLastEventId());
        assertNull(cb.events.get(2).getRetry());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testStopEarly() throws Exception {
        String text = "data: 1\n\ndata: 2\n\ndata: 3\n\n";
        CollectingCallback cb = new CollectingCallback();
        cb.stopAfter = 1;
        SseResult result = parser.parse(new StringReader(text), cb);

        assertEquals(1, result.getEventCount());
        assertTrue(result.isStoppedEarly());
        assertEquals(1, cb.events.size());
        assertEquals("1", cb.events.get(0).getData());
        assertEquals(0, cb.completeCount);
    }

    @Test
    public void testEofWithPendingDataDispatchesOnce() throws Exception {
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader("event: tail\ndata: last"), cb);

        assertEquals(1, result.getEventCount());
        assertFalse(result.isStoppedEarly());
        assertEquals("tail", cb.events.get(0).getEvent());
        assertEquals("last", cb.events.get(0).getData());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testEmptyStreamCallsCompleteOnly() throws Exception {
        CollectingCallback cb = new CollectingCallback();
        SseResult result = parser.parse(new StringReader(""), cb);

        assertEquals(0, result.getEventCount());
        assertFalse(result.isStoppedEarly());
        assertNull(result.getLastEventId());
        assertTrue(cb.events.isEmpty());
        assertEquals(1, cb.completeCount);
    }

    @Test
    public void testIOExceptionPropagation() throws Exception {
        final IOException boom = new IOException("callback failed");
        CollectingCallback onEventFails = new CollectingCallback();
        onEventFails.eventFailure = boom;
        try {
            parser.parse(new StringReader("data: 1\n\n"), onEventFails);
            fail("期望抛出 IOException");
        } catch (IOException e) {
            assertEquals(boom, e);
        }
        assertEquals(0, onEventFails.completeCount);

        CollectingCallback onCommentFails = new CollectingCallback();
        onCommentFails.commentFailure = boom;
        try {
            parser.parse(new StringReader(": ping\ndata: 1\n\n"), onCommentFails);
            fail("期望抛出 IOException");
        } catch (IOException e) {
            assertEquals(boom, e);
        }
        assertTrue(onCommentFails.events.isEmpty());
        assertEquals(0, onCommentFails.completeCount);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullCallbackRejected() throws Exception {
        parser.parse(new StringReader("data: a\n\n"), null);
    }

    private static List<String> dataList(CollectingCallback cb) {
        List<String> data = new ArrayList<String>();
        for (SseEvent event : cb.events) {
            data.add(event.getData());
        }
        return data;
    }

    private static final class CollectingCallback implements SseCallback {
        final List<SseEvent> events = new ArrayList<SseEvent>();
        final List<String> comments = new ArrayList<String>();
        int completeCount;
        int stopAfter = -1;
        IOException eventFailure;
        IOException commentFailure;

        @Override
        public boolean onEvent(SseEvent event) throws IOException {
            events.add(event);
            if (eventFailure != null) {
                throw eventFailure;
            }
            return stopAfter < 0 || events.size() < stopAfter;
        }

        @Override
        public void onComment(String comment) throws IOException {
            comments.add(comment);
            if (commentFailure != null) {
                throw commentFailure;
            }
        }

        @Override
        public void onComplete() {
            completeCount++;
        }
    }

    /**
     * 每次 read 最多返回 maxChars 个字符，模拟小 chunk 边界
     */
    private static final class SmallChunkReader extends Reader {
        private final String text;
        private final int maxChars;
        private int pos;

        SmallChunkReader(String text, int maxChars) {
            this.text = text;
            this.maxChars = maxChars;
        }

        @Override
        public int read(char[] cbuf, int off, int len) throws IOException {
            if (pos >= text.length()) {
                return -1;
            }
            int count = Math.min(Math.min(len, maxChars), text.length() - pos);
            text.getChars(pos, pos + count, cbuf, off);
            pos += count;
            return count;
        }

        @Override
        public void close() throws IOException {
        }
    }

    /**
     * 每次 read 最多返回 1 字节，模拟 UTF-8 多字节字符跨 chunk
     */
    private static final class OneByteAtATimeInputStream extends FilterInputStream {
        OneByteAtATimeInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return super.read(b, off, Math.min(len, 1));
        }
    }
}
