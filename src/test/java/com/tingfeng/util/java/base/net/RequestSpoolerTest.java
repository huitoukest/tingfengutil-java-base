package com.tingfeng.util.java.base.net;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * {@link RequestSpooler} 与 {@link RequestSpoolConfig} 单元测试（不联网）
 */
public class RequestSpoolerTest {

    private Path root;

    @Before
    public void setUp() throws IOException {
        root = Files.createTempDirectory("tingfeng-spooler-test-");
    }

    @After
    public void tearDown() throws IOException {
        deleteTree(root);
    }

    private static HttpBufferConfig buffer(Path dir) {
        return HttpBufferConfig.builder().tempDirectory(dir).build();
    }

    private static RequestSpoolConfig config(long maxMemorySize, Path dir) {
        return RequestSpoolConfig.builder()
                .enabled(true)
                .maxMemorySize(maxMemorySize)
                .tempDirectory(dir)
                .build();
    }

    private static byte[] readAll(RequestBody body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        body.writeTo(out);
        return out.toByteArray();
    }

    private static List<Path> listFiles(Path dir) throws IOException {
        List<Path> files = new ArrayList<Path>();
        DirectoryStream<Path> stream = Files.newDirectoryStream(dir);
        try {
            for (Path path : stream) {
                files.add(path);
            }
        } finally {
            stream.close();
        }
        return files;
    }

    private static void deleteTree(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        List<Path> paths = new ArrayList<Path>();
        DirectoryStream<Path> stream = Files.newDirectoryStream(path);
        try {
            for (Path child : stream) {
                paths.add(child);
            }
        } finally {
            stream.close();
        }
        for (Path child : paths) {
            if (Files.isDirectory(child)) {
                deleteTree(child);
            } else {
                Files.deleteIfExists(child);
            }
        }
        Files.deleteIfExists(path);
    }

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
            Assert.fail("期望抛出 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void testConfigDefaultsAndBuilder() {
        RequestSpoolConfig defaults = RequestSpoolConfig.defaults();
        Assert.assertFalse(defaults.isEnabled());
        Assert.assertEquals(0L, defaults.getMaxMemorySize());
        Assert.assertNull(defaults.getTempDirectory());

        Path dir = root.resolve("cfg");
        RequestSpoolConfig custom = RequestSpoolConfig.builder()
                .enabled(true).maxMemorySize(1024).tempDirectory(dir).build();
        Assert.assertTrue(custom.isEnabled());
        Assert.assertEquals(1024L, custom.getMaxMemorySize());
        Assert.assertEquals(dir, custom.getTempDirectory());

        RequestSpoolConfig copy = custom.toBuilder().enabled(false).build();
        Assert.assertFalse(copy.isEnabled());
        Assert.assertEquals(1024L, copy.getMaxMemorySize());
        Assert.assertEquals(dir, copy.getTempDirectory());
        Assert.assertTrue(custom.isEnabled());
        Assert.assertTrue(custom.toString().contains("maxMemorySize=1024"));

        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                RequestSpoolConfig.builder().maxMemorySize(-1).build();
            }
        });
    }

    @Test
    public void testBytesBodyInMemoryAndRepeatable() throws IOException {
        byte[] data = "hello spooler 中文".getBytes(StandardCharsets.UTF_8);
        String contentType = "text/plain; charset=UTF-8";
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(data, contentType), config(1024, root), buffer(root));

        Assert.assertTrue(body instanceof Closeable);
        Assert.assertTrue(body.isRepeatable());
        Assert.assertEquals(data.length, body.getContentLength());
        Assert.assertEquals(contentType, body.getContentType());
        Assert.assertArrayEquals(data, readAll(body));
        Assert.assertArrayEquals(data, readAll(body));
        Assert.assertTrue("未超过内存阈值不应创建临时文件", listFiles(root).isEmpty());

        ((Closeable) body).close();
        Assert.assertTrue(listFiles(root).isEmpty());
    }

    @Test
    public void testStreamBodyInMemoryAndRepeatable() throws IOException {
        byte[] data = new byte[300];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * 7);
        }
        RequestBody source = RequestBody.stream(
                new ByteArrayInputStream(data), -1, "application/octet-stream");
        Assert.assertFalse(source.isRepeatable());

        RequestBody body = RequestSpooler.spool(source, config(4096, root), buffer(root));
        Assert.assertTrue(body.isRepeatable());
        Assert.assertEquals(data.length, body.getContentLength());
        Assert.assertEquals("application/octet-stream", body.getContentType());
        Assert.assertArrayEquals(data, readAll(body));
        Assert.assertArrayEquals(data, readAll(body));
        Assert.assertTrue(listFiles(root).isEmpty());
        ((Closeable) body).close();
    }

    @Test
    public void testMemoryThresholdBoundary() throws IOException {
        byte[] data = new byte[64];
        Arrays.fill(data, (byte) 'x');
        RequestBody inMemory = RequestSpooler.spool(
                RequestBody.bytes(data, null), config(64, root), buffer(root));
        Assert.assertEquals(64L, inMemory.getContentLength());
        Assert.assertNull(inMemory.getContentType());
        Assert.assertArrayEquals(data, readAll(inMemory));
        Assert.assertTrue("恰好等于阈值应留在内存", listFiles(root).isEmpty());
        ((Closeable) inMemory).close();

        byte[] bigger = new byte[65];
        Arrays.fill(bigger, (byte) 'y');
        RequestBody spilled = RequestSpooler.spool(
                RequestBody.bytes(bigger, null), config(64, root), buffer(root));
        Assert.assertEquals(1, listFiles(root).size());
        Assert.assertArrayEquals(bigger, readAll(spilled));
        ((Closeable) spilled).close();
        Assert.assertTrue(listFiles(root).isEmpty());
    }

    @Test
    public void testMaxMemoryZeroSpillsAndClose() throws IOException {
        byte[] data = "spill to disk".getBytes(StandardCharsets.UTF_8);
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(data, "text/plain"), config(0, root), buffer(root));

        Assert.assertTrue(body instanceof Closeable);
        Assert.assertTrue(body.isRepeatable());
        Assert.assertEquals(data.length, body.getContentLength());
        Assert.assertEquals("text/plain", body.getContentType());
        List<Path> files = listFiles(root);
        Assert.assertEquals(1, files.size());
        Assert.assertTrue(files.get(0).getFileName().toString().startsWith("tingfeng-http-req-"));
        Assert.assertArrayEquals(data, readAll(body));
        Assert.assertArrayEquals(data, readAll(body));

        Closeable closeable = (Closeable) body;
        closeable.close();
        Assert.assertTrue("close 后应删除临时文件", listFiles(root).isEmpty());
        closeable.close();
        Assert.assertTrue("close 应幂等", listFiles(root).isEmpty());
        assertClosedWrite(body);
    }

    @Test
    public void testSpillAfterPartialMemoryPrefix() throws IOException {
        final byte[] first = "123456".getBytes(StandardCharsets.UTF_8);
        final byte[] second = "abcdef".getBytes(StandardCharsets.UTF_8);
        RequestBody source = new RequestBody() {
            @Override
            public long getContentLength() {
                return first.length + second.length;
            }

            @Override
            public boolean isRepeatable() {
                return false;
            }

            @Override
            public String getContentType() {
                return "text/plain";
            }

            @Override
            public void writeTo(OutputStream out) throws IOException {
                out.write(first);
                out.write(second);
            }
        };
        RequestBody body = RequestSpooler.spool(source, config(8, root), buffer(root));
        Assert.assertEquals(12L, body.getContentLength());
        Assert.assertEquals(1, listFiles(root).size());
        byte[] expected = new byte[12];
        System.arraycopy(first, 0, expected, 0, first.length);
        System.arraycopy(second, 0, expected, first.length, second.length);
        Assert.assertArrayEquals(expected, readAll(body));
        Assert.assertArrayEquals(expected, readAll(body));
        ((Closeable) body).close();
        Assert.assertTrue(listFiles(root).isEmpty());
    }

    @Test
    public void testMissingTempDirectoryCreated() throws IOException {
        Path nested = root.resolve("not-created-yet").resolve("nested");
        Assert.assertFalse(Files.exists(nested));
        byte[] data = "create dir".getBytes(StandardCharsets.UTF_8);
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(data, null), config(0, nested), buffer(root));
        Assert.assertTrue(Files.isDirectory(nested));
        Assert.assertEquals(1, listFiles(nested).size());
        Assert.assertArrayEquals(data, readAll(body));
        ((Closeable) body).close();
        Assert.assertTrue(listFiles(nested).isEmpty());
    }

    @Test
    public void testFallbackToBufferTempDirectory() throws IOException {
        byte[] data = "fallback".getBytes(StandardCharsets.UTF_8);
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(data, null), config(0, null), buffer(root));
        Assert.assertEquals(1, listFiles(root).size());
        Assert.assertArrayEquals(data, readAll(body));
        ((Closeable) body).close();
        Assert.assertTrue(listFiles(root).isEmpty());
    }

    @Test
    public void testSourceFailureCleansTempFile() {
        final byte[] data = "partial".getBytes(StandardCharsets.UTF_8);
        RequestBody failing = new RequestBody() {
            @Override
            public long getContentLength() {
                return -1;
            }

            @Override
            public boolean isRepeatable() {
                return false;
            }

            @Override
            public String getContentType() {
                return "text/plain";
            }

            @Override
            public void writeTo(OutputStream out) throws IOException {
                out.write(data);
                throw new IOException("source broken");
            }
        };
        try {
            RequestSpooler.spool(failing, config(0, root), buffer(root));
            Assert.fail("期望抛出 IOException");
        } catch (IOException expected) {
            Assert.assertEquals("source broken", expected.getMessage());
        }
        try {
            Assert.assertTrue("捕获失败时临时文件应被清理", listFiles(root).isEmpty());
        } catch (IOException e) {
            Assert.fail(e.getMessage());
        }
    }

    @Test
    public void testEmptyBodyWithZeroMemoryDoesNotCreateTempFile() throws IOException {
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(new byte[0], "text/plain"), config(0, root), buffer(root));
        Assert.assertEquals(0L, body.getContentLength());
        Assert.assertArrayEquals(new byte[0], readAll(body));
        Assert.assertTrue(listFiles(root).isEmpty());
        ((Closeable) body).close();
        assertClosedWrite(body);
        Assert.assertTrue(listFiles(root).isEmpty());
    }

    @Test
    public void testNullArguments() {
        final RequestBody source = RequestBody.bytes(new byte[]{1}, null);
        final RequestSpoolConfig spoolConfig = config(0, root);
        final HttpBufferConfig bufferConfig = buffer(root);
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                try {
                    RequestSpooler.spool(null, spoolConfig, bufferConfig);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                try {
                    RequestSpooler.spool(source, null, bufferConfig);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                try {
                    RequestSpooler.spool(source, spoolConfig, null);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    private static void assertClosedWrite(RequestBody body) throws IOException {
        try {
            body.writeTo(new ByteArrayOutputStream());
            Assert.fail("close 后 writeTo 应抛出 IOException");
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().contains("closed"));
        }
    }

    @Test
    public void testClosePreventsLeaks() throws IOException {
        byte[] data = new byte[100];
        RequestBody body = RequestSpooler.spool(
                RequestBody.bytes(data, null), config(0, root), buffer(root));
        List<Path> files = listFiles(root);
        Assert.assertEquals(1, files.size());
        Path tempFile = files.get(0);
        ((Closeable) body).close();
        Assert.assertFalse(Files.exists(tempFile));
        Assert.assertEquals(Collections.emptyList(), listFiles(root));
        assertClosedWrite(body);
    }
}
