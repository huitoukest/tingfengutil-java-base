package com.tingfeng.util.java.base.io.cache;


import com.tingfeng.util.java.base.io.cache.exception.RangeOutOfBoundsException;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * FileRangeDataSource 范围读取单元测试。
 *
 * @author huitoukest
 */
public class FileRangeDataSourceTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static byte[] data(int size) {
        byte[] result = new byte[size];
        for (int i = 0; i < size; i++) {
            result[i] = (byte) ((i * 17L + 3L) & 0xFF);
        }
        return result;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16];
            int n;
            while ((n = stream.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * 校验总长查询、精确范围、读到 EOF 及越界裁剪。
     */
    @Test
    public void testRangesAndTotalLength() throws IOException {
        byte[] data = data(200);
        Path file = folder.newFile("source.bin").toPath();
        Files.write(file, data);
        FileRangeDataSource source = new FileRangeDataSource(file);
        try {
            Assert.assertEquals(200L, source.getTotalLength());
            Assert.assertTrue(source.ensureTotalLength());
            Assert.assertArrayEquals(Arrays.copyOfRange(data, 10, 50),
                    readAll(source.open(10, 50L)));
            Assert.assertArrayEquals(Arrays.copyOfRange(data, 150, 200),
                    readAll(source.open(150, null)));
            Assert.assertArrayEquals(Arrays.copyOfRange(data, 180, 200),
                    readAll(source.open(180, 500L)));
            Assert.assertArrayEquals(Arrays.copyOfRange(data, 0, 200),
                    readAll(source.open(0)));
            Assert.assertArrayEquals(new byte[0], readAll(source.open(50, 50L)));
            Assert.assertEquals(0L, source.open(50, 50L).skip(10));
            Assert.assertEquals(5L, source.open(10, 50L).skip(5));
        } finally {
            source.close();
        }
    }

    /**
     * 校验非法入参与空文件行为。
     */
    @Test
    public void testInvalidRangesAndEmptyFile() throws IOException {
        byte[] data = data(64);
        Path file = folder.newFile("invalid.bin").toPath();
        Files.write(file, data);
        FileRangeDataSource source = new FileRangeDataSource(file);
        try {
            try {
                source.open(64, null);
                Assert.fail("start >= length 应抛 RangeOutOfBoundsException");
            } catch (RangeOutOfBoundsException expected) {
                // 预期异常
            }
            try {
                source.open(-1, 10L);
                Assert.fail("负 start 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
            try {
                source.open(20, 10L);
                Assert.fail("end < start 应抛 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 预期异常
            }
            source.cancel();
            source.cancel();
            source.close();
            source.close();
        } finally {
            source.close();
        }

        Path empty = folder.newFile("empty.bin").toPath();
        FileRangeDataSource emptySource = new FileRangeDataSource(empty);
        try {
            Assert.assertEquals(0L, emptySource.getTotalLength());
            Assert.assertTrue(emptySource.ensureTotalLength());
            Assert.assertArrayEquals(new byte[0], readAll(emptySource.open(0, null)));
            try {
                emptySource.open(1, null);
                Assert.fail("空文件 start > 0 应抛 RangeOutOfBoundsException");
            } catch (RangeOutOfBoundsException expected) {
                // 预期异常
            }
        } finally {
            emptySource.close();
        }
    }
}
