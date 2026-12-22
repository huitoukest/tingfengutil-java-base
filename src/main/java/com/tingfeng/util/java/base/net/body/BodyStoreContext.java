package com.tingfeng.util.java.base.net.body;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 响应体存储上下文，保存内存阈值、临时目录与读写缓冲大小；不可变对象。
 *
 * <p>当 {@code tempDirectory} 为 null 时，构造时解析 {@code System.getProperty("java.io.tmpdir")}，
 * 系统属性为 null 或空白时回退到当前目录 {@code "."}。</p>
 *
 * @author huitoukest
 */
public final class BodyStoreContext {

    /** 默认内存阈值：10MiB */
    public static final long DEFAULT_MAX_MEMORY_SIZE = 10L * 1024 * 1024;
    /** 默认 IO 缓冲区大小：8KB */
    public static final int DEFAULT_IO_BUFFER_SIZE = 8192;

    private final long maxMemorySize;
    private final Path tempDirectory;
    private final int ioBufferSize;

    /**
     * 使用默认内存阈值与 IO 缓冲大小，临时目录取系统默认目录。
     */
    public BodyStoreContext() {
        this(DEFAULT_MAX_MEMORY_SIZE, null, DEFAULT_IO_BUFFER_SIZE);
    }

    /**
     * 构造存储上下文。
     *
     * @param maxMemorySize 内存缓存上限（字节），必须 >= 0；0 表示全部溢写文件
     * @param tempDirectory 临时目录，可为 null 表示使用系统默认临时目录
     * @param ioBufferSize  读写缓冲区大小（字节），必须 > 0
     * @throws IllegalArgumentException 参数非法时抛出
     */
    public BodyStoreContext(long maxMemorySize, Path tempDirectory, int ioBufferSize) {
        if (maxMemorySize < 0) {
            throw new IllegalArgumentException("maxMemorySize must be >= 0: " + maxMemorySize);
        }
        if (ioBufferSize <= 0) {
            throw new IllegalArgumentException("ioBufferSize must be > 0: " + ioBufferSize);
        }
        this.maxMemorySize = maxMemorySize;
        this.tempDirectory = resolveTempDirectory(tempDirectory);
        this.ioBufferSize = ioBufferSize;
    }

    /**
     * 解析临时目录：null 时取系统属性，属性缺失或空白时回退当前目录。
     *
     * @param tempDirectory 传入的临时目录或 null
     * @return 非 null 的临时目录路径
     */
    private static Path resolveTempDirectory(Path tempDirectory) {
        if (tempDirectory == null) {
            String property = System.getProperty("java.io.tmpdir");
            if (property == null || property.trim().isEmpty()) {
                return Paths.get(".");
            }
            return Paths.get(property);
        }
        return tempDirectory;
    }

    /**
     * @return 内存缓存上限（字节），0 表示全部溢写文件
     */
    public long getMaxMemorySize() {
        return maxMemorySize;
    }

    /**
     * @return 解析后的非 null 临时目录路径
     */
    public Path getTempDirectory() {
        return tempDirectory;
    }

    /**
     * @return 读写缓冲区大小（字节），大于 0
     */
    public int getIoBufferSize() {
        return ioBufferSize;
    }
}
