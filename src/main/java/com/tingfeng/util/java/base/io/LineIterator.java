package com.tingfeng.util.java.base.io;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * 惰性行迭代器（{@link IOUtils#lineIterator} 的返回类型）。
 *
 * <p>惰性读取：{@link #hasNext()} 时才从底层流读取下一行；{@link #close()} 关闭底层流；
 * 与 try-with-resources 兼容。</p>
 */
public class LineIterator implements Iterator<String>, AutoCloseable {

    private final BufferedReader reader;
    private String nextLine;
    private boolean exhausted;

    LineIterator(InputStream input, Charset charset) {
        this.reader = new BufferedReader(new InputStreamReader(input, charset), StreamOps.BUFFER_SIZE);
    }

    LineIterator(Reader reader) {
        this.reader = new BufferedReader(reader, StreamOps.BUFFER_SIZE);
    }

    /**
     * 是否有下一行
     * @return true 表示还有未消费的行
     */
    @Override
    public boolean hasNext() {
        if (nextLine != null) {
            return true;
        }
        if (exhausted) {
            return false;
        }
        try {
            nextLine = reader.readLine();
            if (nextLine == null) {
                exhausted = true;
                return false;
            }
            return true;
        } catch (IOException e) {
            throw new com.tingfeng.util.java.base.support.exception.IOException(e);
        }
    }

    /**
     * 返回下一行
     * @return 下一行内容
     * @throws java.util.NoSuchElementException 无更多行时
     */
    @Override
    public String next() {
        if (!hasNext()) {
            throw new NoSuchElementException("No more lines");
        }
        String line = nextLine;
        nextLine = null;
        return line;
    }

    /**
     * 关闭迭代器并释放底层流（安静模式，异常不抛出）
     */
    @Override
    public void close() {
        StreamOps.closeQuietly(reader);
    }
}
