package com.tingfeng.util.java.base.net.body;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * {@link DefaultBodyStore} 单元测试（不联网）
 *
 * @author huitoukest
 */
public class DefaultBodyStoreTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    /**
     * 小数据走内存：可多次打开读取，内容一致，不创建临时文件
     */
    @Test
    public void testSmallDataStaysInMemory() throws Exception {
        Path dir = temporaryFolder.newFolder("memory").toPath();
        BodyStoreContext context = new BodyStoreContext(1024, dir, 16);
        byte[] data = data(500);

        StoredBody body = DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(data), context);
        try {
            Assert.assertFalse(body.isFileBacked());
            Assert.assertEquals(data.length, body.getSize());
            Assert.assertEquals(0L, fileCount(dir));
            Assert.assertArrayEquals(data, readAndClose(body.openStream()));
            Assert.assertArrayEquals(data, readAndClose(body.openStream()));
            Assert.assertEquals(0L, fileCount(dir));
        } finally {
            body.close();
        }
        body.close();
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * 超过阈值溢写文件：大小正确、可重复读取、close 后清理并可重复调用，关闭后 openStream 抛异常
     */
    @Test
    public void testExceedThresholdSpillsToFile() throws Exception {
        Path dir = temporaryFolder.newFolder("file").toPath();
        BodyStoreContext context = new BodyStoreContext(16, dir, 4);
        byte[] data = data(100);

        StoredBody body = DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(data), context);
        Assert.assertTrue(body.isFileBacked());
        Assert.assertEquals(data.length, body.getSize());
        Assert.assertEquals(1L, fileCount(dir));
        Assert.assertArrayEquals(data, readAndClose(body.openStream()));
        Assert.assertArrayEquals(data, readAndClose(body.openStream()));
        Assert.assertEquals(1L, fileCount(dir));

        body.close();
        Assert.assertEquals(0L, fileCount(dir));
        body.close();
        Assert.assertEquals(0L, fileCount(dir));
        try {
            body.openStream();
            Assert.fail("openStream after close should fail");
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().contains("closed"));
        }
    }

    /**
     * 阈值为 0 且流为空时返回空内存 StoredBody，不创建文件
     */
    @Test
    public void testZeroThresholdEmptyBodyUsesMemory() throws Exception {
        Path dir = temporaryFolder.newFolder("zero-empty").toPath();
        BodyStoreContext context = new BodyStoreContext(0, dir, 8);

        StoredBody body = DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(new byte[0]), context);
        try {
            Assert.assertFalse(body.isFileBacked());
            Assert.assertEquals(0L, body.getSize());
            Assert.assertEquals(0L, fileCount(dir));
            Assert.assertArrayEquals(new byte[0], readAndClose(body.openStream()));
        } finally {
            body.close();
        }
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * 阈值为 0 且有数据时落文件
     */
    @Test
    public void testZeroThresholdWithDataSpillsToFile() throws Exception {
        Path dir = temporaryFolder.newFolder("zero-data").toPath();
        BodyStoreContext context = new BodyStoreContext(0, dir, 8);
        byte[] data = data(20);

        StoredBody body = DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(data), context);
        Assert.assertTrue(body.isFileBacked());
        Assert.assertEquals(data.length, body.getSize());
        Assert.assertEquals(1L, fileCount(dir));
        Assert.assertArrayEquals(data, readAndClose(body.openStream()));
        body.close();
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * 临时目录不存在时自动创建
     */
    @Test
    public void testMissingTempDirectoryIsCreated() throws Exception {
        Path dir = temporaryFolder.getRoot().toPath().resolve("nested/created/dir");
        Assert.assertFalse(Files.exists(dir));
        BodyStoreContext context = new BodyStoreContext(4, dir, 4);
        byte[] data = data(50);

        StoredBody body = DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(data), context);
        Assert.assertTrue(Files.isDirectory(dir));
        Assert.assertTrue(body.isFileBacked());
        Assert.assertEquals(1L, fileCount(dir));
        Assert.assertArrayEquals(data, readAndClose(body.openStream()));
        body.close();
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * 临时目录路径已存在但为文件时抛 IOException
     */
    @Test
    public void testTempDirectoryIsFileThrowsIOException() throws Exception {
        Path file = temporaryFolder.newFile("not-a-dir").toPath();
        BodyStoreContext context = new BodyStoreContext(4, file, 4);

        try {
            DefaultBodyStore.INSTANCE.store(new ByteArrayInputStream(data(50)), context);
            Assert.fail("expected IOException when temp directory is a file");
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().contains("not a directory"));
        }
        Assert.assertTrue(Files.isRegularFile(file));
        Assert.assertEquals(1L, fileCount(temporaryFolder.getRoot().toPath()));
    }

    /**
     * 源流读取异常时清理已创建的临时文件并原样抛出
     */
    @Test
    public void testSourceReadExceptionCleansTempFile() throws Exception {
        Path dir = temporaryFolder.newFolder("source-error").toPath();
        BodyStoreContext context = new BodyStoreContext(4, dir, 4);
        IOException cause = new IOException("source broken");

        try {
            DefaultBodyStore.INSTANCE.store(failingSource(data(40), cause), context);
            Assert.fail("expected IOException from source");
        } catch (IOException expected) {
            Assert.assertSame(cause, expected);
        }
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * store 不关闭源流（内存与文件两条路径均验证）
     */
    @Test
    public void testSourceIsNotClosedByStore() throws Exception {
        Path dir = temporaryFolder.newFolder("source-open").toPath();
        byte[] data = data(50);

        TrackingInputStream memorySource = new TrackingInputStream(data);
        StoredBody memoryBody = DefaultBodyStore.INSTANCE.store(
                memorySource, new BodyStoreContext(1024, dir, 8));
        try {
            Assert.assertFalse(memorySource.closed);
            Assert.assertFalse(memoryBody.isFileBacked());
        } finally {
            memoryBody.close();
        }

        TrackingInputStream fileSource = new TrackingInputStream(data);
        StoredBody fileBody = DefaultBodyStore.INSTANCE.store(
                fileSource, new BodyStoreContext(4, dir, 8));
        try {
            Assert.assertFalse(fileSource.closed);
            Assert.assertTrue(fileBody.isFileBacked());
        } finally {
            fileBody.close();
        }
    }

    /**
     * 阈值边界恰好等于数据量时仍走内存，超出 1 字节落文件；ioBufferSize=1 可正常工作
     */
    @Test
    public void testThresholdBoundaryAndSmallIoBuffer() throws Exception {
        Path dir = temporaryFolder.newFolder("boundary").toPath();
        byte[] data = data(17);

        StoredBody exact = DefaultBodyStore.INSTANCE.store(
                new ByteArrayInputStream(data), new BodyStoreContext(17, dir, 1));
        try {
            Assert.assertFalse(exact.isFileBacked());
            Assert.assertEquals(17L, exact.getSize());
            Assert.assertArrayEquals(data, readAndClose(exact.openStream()));
            Assert.assertEquals(0L, fileCount(dir));
        } finally {
            exact.close();
        }

        StoredBody exceeded = DefaultBodyStore.INSTANCE.store(
                new ByteArrayInputStream(data), new BodyStoreContext(16, dir, 1));
        try {
            Assert.assertTrue(exceeded.isFileBacked());
            Assert.assertEquals(17L, exceeded.getSize());
            Assert.assertArrayEquals(data, readAndClose(exceeded.openStream()));
            Assert.assertEquals(1L, fileCount(dir));
        } finally {
            exceeded.close();
        }
        Assert.assertEquals(0L, fileCount(dir));
    }

    /**
     * 上下文参数校验与 null 临时目录解析
     */
    @Test
    public void testContextValidationAndDefaultTempDirectory() {
        try {
            new BodyStoreContext(-1, null, 16);
            Assert.fail("negative maxMemorySize should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            new BodyStoreContext(10, null, 0);
            Assert.fail("zero ioBufferSize should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            new BodyStoreContext(10, null, -1);
            Assert.fail("negative ioBufferSize should be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        String property = System.getProperty("java.io.tmpdir");
        Path expectedDefault = property == null || property.trim().isEmpty()
                ? Paths.get(".") : Paths.get(property);
        Assert.assertEquals(expectedDefault, new BodyStoreContext(10, null, 16).getTempDirectory());

        String original = property;
        try {
            System.setProperty("java.io.tmpdir", "   ");
            Assert.assertEquals(Paths.get("."), new BodyStoreContext(10, null, 16).getTempDirectory());
        } finally {
            if (original == null) {
                System.clearProperty("java.io.tmpdir");
            } else {
                System.setProperty("java.io.tmpdir", original);
            }
        }
    }

    private static byte[] data(int length) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (i * 31 + 7);
        }
        return bytes;
    }

    private static byte[] readAndClose(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[7];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static long fileCount(Path dir) throws IOException {
        long count = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path entry : stream) {
                if (Files.isRegularFile(entry)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static InputStream failingSource(final byte[] prefix, final IOException failure) {
        return new InputStream() {
            private int index;
            private boolean failed;

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                int n = read(one, 0, 1);
                return n == -1 ? -1 : one[0] & 0xFF;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (failed || index >= prefix.length) {
                    failed = true;
                    throw failure;
                }
                int n = Math.min(len, prefix.length - index);
                System.arraycopy(prefix, index, b, off, n);
                index += n;
                return n;
            }
        };
    }

    private static final class TrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private TrackingInputStream(byte[] buf) {
            super(buf);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
