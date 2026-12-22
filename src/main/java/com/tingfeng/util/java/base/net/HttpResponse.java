package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.body.BodyStore;
import com.tingfeng.util.java.base.net.body.BodyStoreContext;
import com.tingfeng.util.java.base.net.body.StoredBody;
import com.tingfeng.util.java.base.net.transport.TransportResponse;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * HTTP 响应（唯一响应类型）
 *
 * - status 始终是真实 HTTP 状态码；4xx/5xx 正常返回，不抛异常；
 * - body 默认由 getBody() 阻塞读取（10MiB 内存阈值，超出按 BodyStore 策略溢写临时文件），
 *   也可用 getBody(true) 立即取得原始流；
 * - getBodyAsBytes/getBodyAsString/getBodyAs(mapper) 为完整数据/返回型快捷转换；
 * - getBodyAsLines(LineConsumer) 为行协议回调型流式解析；
 * - 异步：getBodyAsync / getBodyAsAsync 在工作线程读取并返回 CompletableFuture，取消会关闭响应流；
 * - 默认对非 2xx 做状态校验（调用 body 方法时抛 HttpStatusException），可用 ignoreStatus 跳过；
 * - body 一次性消费；close() 释放连接并清理存储资源。
 *
 * @author huitoukest
 */
public final class HttpResponse implements Closeable {

    private final int status;
    private final HttpHeaders headers;
    private final TransportResponse transportResponse;
    private final HttpConfig config;
    private final boolean ignoreStatus;
    private final String finalUrl;
    private final MediaType mediaType;
    private final Charset charset;
    private final Executor asyncExecutor;

    private final List<Closeable> resources = new ArrayList<Closeable>();
    private boolean bodyUsed;
    private boolean closed;

    HttpResponse(TransportResponse transportResponse, HttpConfig config, boolean ignoreStatus,
                 String finalUrl) {
        this(transportResponse, config, ignoreStatus, finalUrl, null);
    }

    HttpResponse(TransportResponse transportResponse, HttpConfig config, boolean ignoreStatus,
                 String finalUrl, Executor asyncExecutor) {
        if (transportResponse == null) {
            throw new IllegalArgumentException("transportResponse must not be null");
        }
        this.transportResponse = transportResponse;
        this.config = config == null ? HttpConfig.defaults() : config;
        this.ignoreStatus = ignoreStatus;
        this.finalUrl = finalUrl;
        this.asyncExecutor = asyncExecutor;
        this.status = transportResponse.getStatus();
        this.headers = transportResponse.getHeaders();
        MediaType parsed = MediaType.parse(this.headers.get("Content-Type"));
        this.mediaType = parsed;
        Charset cs = parsed == null ? null : parsed.getCharset();
        this.charset = cs == null ? StandardCharsets.UTF_8 : cs;
    }

    /**
     * 构造一个合成响应（供拦截器短路/缓存/测试使用）
     */
    public static HttpResponse of(int status, HttpHeaders headers, InputStream body, String finalUrl) {
        return of(status, headers, body, finalUrl, false);
    }

    public static HttpResponse of(int status, HttpHeaders headers, InputStream body, String finalUrl,
                                  boolean ignoreStatus) {
        InputStream actual = body == null ? new ByteArrayInputStream(new byte[0]) : body;
        TransportResponse transportResponse = new TransportResponse(status, headers, actual);
        return new HttpResponse(transportResponse, HttpConfig.defaults(), ignoreStatus, finalUrl, null);
    }

    public int getStatus() {
        return status;
    }

    public boolean isSuccess() {
        return status >= 200 && status < 300;
    }

    public boolean isRedirect() {
        return status >= 300 && status < 400;
    }

    public HttpHeaders getHeaders() {
        return headers;
    }

    public String getHeader(String name) {
        return headers.get(name);
    }

    public List<String> getHeaderValues(String name) {
        return headers.getAll(name);
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    /**
     * 响应字符集：取自 Content-Type charset，缺省 UTF-8
     */
    public Charset getCharset() {
        return charset;
    }

    public String getFinalUrl() {
        return finalUrl;
    }

    // ==================== 原始/缓冲流 ====================

    /**
     * 默认阻塞读完响应体：<= 10MiB 返回内存流，超出按 BodyStore 溢写临时文件返回自动清理流
     */
    public InputStream getBody() {
        return getBody(false, config.getBuffer().getDefaultMaxMemorySize(),
                config.getBuffer().getTempDirectory());
    }

    /**
     * @param async true 立即返回原始响应流，不预读不缓冲；false 阻塞读完（默认参数）
     */
    public InputStream getBody(boolean async) {
        return getBody(async, config.getBuffer().getDefaultMaxMemorySize(),
                config.getBuffer().getTempDirectory());
    }

    public InputStream getBody(boolean async, long maxMemorySize) {
        return getBody(async, maxMemorySize, config.getBuffer().getTempDirectory());
    }

    /**
     * @param async         true 返回原始流；false 阻塞读完
     * @param maxMemorySize 阻塞模式下内存阈值（字节），超出溢写临时文件；0 表示全部溢写
     * @param tempDirectory 临时目录，null 使用配置默认目录
     */
    public InputStream getBody(boolean async, long maxMemorySize, Path tempDirectory) {
        validateMaxMemorySize(maxMemorySize);
        if (async) {
            return openRawStream();
        }
        Path dir = resolveTempDirectory(tempDirectory);
        return materialize(maxMemorySize, dir);
    }

    public InputStream getBody(long maxMemorySize) {
        return getBody(false, maxMemorySize, config.getBuffer().getTempDirectory());
    }

    public InputStream getBody(long maxMemorySize, Path tempDirectory) {
        return getBody(false, maxMemorySize, tempDirectory);
    }

    public InputStream getBody(BodyReadOptions options) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        if (options.isAsync()) {
            return getBody(true, options.getMaxMemorySize(), options.getTempDirectory());
        }
        return getBody(false, options.getMaxMemorySize(), options.getTempDirectory());
    }

    // ==================== 完整数据（返回值型，阻塞） ====================

    /** 阻塞读完响应体并返回字节数组（全内存） */
    public byte[] getBodyAsBytes() {
        synchronized (this) {
            beginBody();
        }
        InputStream in = openDecodedStreamSafely();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(initialCapacity());
            byte[] buffer = new byte[ioBufferSize()];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > Integer.MAX_VALUE - 8) {
                    throw new HttpBodyException("response body is too large for byte[]: " + finalUrl);
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new HttpBodyException("failed to read response body as bytes: " + finalUrl, e);
        } finally {
            closeQuietly(in);
        }
    }

    /** 阻塞读完并按响应 charset（缺省 UTF-8）解码为字符串 */
    public String getBodyAsString() {
        return getBodyAsString(charset);
    }

    public String getBodyAsString(Charset charset) {
        if (charset == null) {
            throw new IllegalArgumentException("charset must not be null");
        }
        synchronized (this) {
            beginBody();
        }
        InputStream in = openDecodedStreamSafely();
        InputStreamReader reader = null;
        try {
            reader = new InputStreamReader(in, charset);
            StringBuilder sb = new StringBuilder(initialCapacity());
            char[] buffer = new char[Math.max(1024, ioBufferSize())];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                sb.append(buffer, 0, read);
            }
            return sb.toString();
        } catch (IOException e) {
            throw new HttpBodyException("failed to read response body as string: " + finalUrl, e);
        } finally {
            closeQuietly(reader == null ? in : reader);
        }
    }

    /**
     * 自定义格式转换（JSON 等由调用方传 mapper），阻塞到 mapper 返回
     */
    public <T> T getBodyAs(BodyMapper<T> mapper) {
        if (mapper == null) {
            throw new IllegalArgumentException("mapper must not be null");
        }
        synchronized (this) {
            beginBody();
        }
        InputStream in = openDecodedStreamSafely();
        ResponseMeta meta = new ResponseMeta(status, headers, mediaType, charset, finalUrl);
        try {
            return mapper.map(meta, in);
        } catch (IOException e) {
            throw new HttpBodyException("failed to convert response body: " + finalUrl, e);
        } finally {
            closeQuietly(in);
        }
    }

    // ==================== 中间过程（协议回调型，流式） ====================

    /**
     * 按行流式消费响应体（增量解码，不预缓冲）
     */
    public void getBodyAsLines(LineConsumer consumer) {
        if (consumer == null) {
            throw new IllegalArgumentException("consumer must not be null");
        }
        synchronized (this) {
            beginBody();
        }
        InputStream in = openDecodedStreamSafely();
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(in, charset),
                    Math.max(1024, ioBufferSize()));
            long lineNumber = 1;
            String line;
            while ((line = reader.readLine()) != null) {
                boolean continueRead;
                try {
                    continueRead = consumer.onLine(lineNumber++, line);
                } catch (IOException e) {
                    throw new HttpBodyException("line consumer failed: " + finalUrl, e);
                }
                if (!continueRead) {
                    break;
                }
            }
        } catch (IOException e) {
            throw new HttpBodyException("failed to read response body lines: " + finalUrl, e);
        } finally {
            closeQuietly(reader == null ? in : reader);
        }
    }

    // ==================== 异步读取 ====================

    public CompletableFuture<InputStream> getBodyAsync() {
        return getBodyAsync(BodyReadOptions.defaults());
    }

    public CompletableFuture<InputStream> getBodyAsync(Executor executor) {
        return getBodyAsync(BodyReadOptions.defaults(), executor);
    }

    public CompletableFuture<InputStream> getBodyAsync(BodyReadOptions options) {
        return getBodyAsync(options, resolveAsyncExecutor(null));
    }

    public CompletableFuture<InputStream> getBodyAsync(final BodyReadOptions options, Executor executor) {
        if (options == null) {
            throw new IllegalArgumentException("options must not be null");
        }
        return runBodyAsync(new Callable<InputStream>() {
            @Override
            public InputStream call() {
                return getBody(options);
            }
        }, executor);
    }

    public CompletableFuture<byte[]> getBodyAsBytesAsync() {
        return getBodyAsBytesAsync(resolveAsyncExecutor(null));
    }

    public CompletableFuture<byte[]> getBodyAsBytesAsync(Executor executor) {
        return runBodyAsync(new Callable<byte[]>() {
            @Override
            public byte[] call() {
                return getBodyAsBytes();
            }
        }, executor);
    }

    public CompletableFuture<String> getBodyAsStringAsync() {
        return getBodyAsStringAsync(charset);
    }

    public CompletableFuture<String> getBodyAsStringAsync(final Charset charset) {
        return getBodyAsStringAsync(charset, resolveAsyncExecutor(null));
    }

    public CompletableFuture<String> getBodyAsStringAsync(final Charset charset, Executor executor) {
        if (charset == null) {
            throw new IllegalArgumentException("charset must not be null");
        }
        return runBodyAsync(new Callable<String>() {
            @Override
            public String call() {
                return getBodyAsString(charset);
            }
        }, executor);
    }

    public <T> CompletableFuture<T> getBodyAsAsync(final BodyMapper<T> mapper) {
        return getBodyAsAsync(mapper, resolveAsyncExecutor(null));
    }

    public <T> CompletableFuture<T> getBodyAsAsync(final BodyMapper<T> mapper, Executor executor) {
        if (mapper == null) {
            throw new IllegalArgumentException("mapper must not be null");
        }
        return runBodyAsync(new Callable<T>() {
            @Override
            public T call() {
                return getBodyAs(mapper);
            }
        }, executor);
    }

    private <T> CompletableFuture<T> runBodyAsync(final Callable<T> task, Executor executor) {
        final Executor actualExecutor = resolveAsyncExecutor(executor);
        final CancellableFuture<T> future = new CancellableFuture<T>(null, new Runnable() {
            @Override
            public void run() {
                close();
            }
        });
        try {
            actualExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    if (future.isCancelled()) {
                        return;
                    }
                    try {
                        T result = task.call();
                        if (!future.complete(result)) {
                            if (result instanceof InputStream) {
                                closeQuietly((InputStream) result);
                            }
                        }
                    } catch (Throwable t) {
                        future.completeExceptionally(t);
                    }
                }
            });
        } catch (RuntimeException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    private Executor resolveAsyncExecutor(Executor executor) {
        if (executor != null) {
            return executor;
        }
        if (asyncExecutor != null) {
            return asyncExecutor;
        }
        return HttpClient.defaultClient().getAsyncExecutor();
    }

    // ==================== 生命周期 ====================

    /**
     * 释放响应流/连接并清理存储资源；幂等
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (int i = resources.size() - 1; i >= 0; i--) {
            closeQuietly(resources.get(i));
        }
        resources.clear();
        transportResponse.close();
    }

    @Override
    public String toString() {
        return "HttpResponse{status=" + status
                + ", headers=" + headers
                + ", finalUrl='" + finalUrl + "'}";
    }

    /**
     * 重定向时丢弃中间响应体：小体读完占满 64KB 以内以便连接复用，超大/未知体直接关闭连接
     */
    void drainAndCloseForRedirect() {
        final InputStream raw;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            bodyUsed = true;
            for (int i = resources.size() - 1; i >= 0; i--) {
                closeQuietly(resources.get(i));
            }
            resources.clear();
            raw = transportResponse.getBody();
        }
        if (raw != null) {
            byte[] buffer = new byte[4096];
            long total = 0;
            try {
                while (total < 64 * 1024) {
                    int max = (int) Math.min(buffer.length, 64 * 1024 - total);
                    int read = raw.read(buffer, 0, max);
                    if (read == -1) {
                        break;
                    }
                    total += read;
                }
            } catch (IOException ignored) {
                // 丢弃中间响应体失败不影响后续重定向
            }
        }
        transportResponse.close();
    }

    // ==================== 内部实现 ====================

    private void beginBody() {
        if (closed) {
            throw new IllegalStateException("response has been closed");
        }
        if (bodyUsed) {
            throw new IllegalStateException("response body has already been consumed");
        }
        if (!ignoreStatus && !isSuccess()) {
            bodyUsed = true;
            close();
            throw new HttpStatusException(status, headers, mediaType, finalUrl);
        }
        bodyUsed = true;
    }

    private InputStream openRawStream() {
        synchronized (this) {
            beginBody();
        }
        InputStream stream = openDecodedStreamSafely();
        synchronized (this) {
            if (closed) {
                closeQuietly(stream);
                throw new IllegalStateException("response has been closed");
            }
            resources.add(stream);
        }
        return stream;
    }

    private InputStream openDecodedStreamSafely() {
        try {
            return openDecodedStream();
        } catch (IOException e) {
            close();
            throw new HttpBodyException("failed to open response body stream: " + finalUrl, e);
        }
    }

    private InputStream openDecodedStream() throws IOException {
        InputStream raw = transportResponse.getBody();
        if (raw == null) {
            raw = new ByteArrayInputStream(new byte[0]);
        }
        int bufferSize = ioBufferSize();
        boolean decode = config.isAutoDecompress();
        String encoding = headers.get("Content-Encoding");
        if (decode && encoding != null && encoding.trim().length() > 0) {
            String[] codings = encoding.split(",");
            InputStream current = raw;
            for (int i = codings.length - 1; i >= 0; i--) {
                String coding = codings[i].trim().toLowerCase(Locale.ROOT);
                if (coding.length() == 0 || "identity".equals(coding)) {
                    continue;
                }
                if ("gzip".equals(coding) || "x-gzip".equals(coding)) {
                    current = new GZIPInputStream(current, bufferSize);
                } else if ("deflate".equals(coding)) {
                    current = new InflaterInputStream(current, new Inflater(), bufferSize);
                } else {
                    // 不支持的编码：保持原样，不破坏数据
                    break;
                }
            }
            if (current != raw) {
                return current;
            }
        }
        return new BufferedInputStream(raw, bufferSize);
    }

    private InputStream materialize(long maxMemorySize, Path tempDirectory) {
        synchronized (this) {
            beginBody();
        }
        InputStream in = openDecodedStreamSafely();
        StoredBody stored = null;
        try {
            BodyStore store = config.getBuffer().getBodyStore();
            BodyStoreContext context = new BodyStoreContext(maxMemorySize, tempDirectory, ioBufferSize());
            stored = store.store(in, context);
            closeQuietly(in);
            in = null;
            InputStream stream = stored.openStream();
            CleanupInputStream cleanup = new CleanupInputStream(stream, stored);
            synchronized (this) {
                if (closed) {
                    closeQuietly(cleanup);
                    throw new IllegalStateException("response has been closed");
                }
                resources.add(cleanup);
            }
            return cleanup;
        } catch (IOException e) {
            if (stored != null) {
                closeQuietly(stored);
            }
            throw new HttpBodyException("failed to materialize response body: " + finalUrl, e);
        } finally {
            if (in != null) {
                closeQuietly(in);
            }
        }
    }

    private Path resolveTempDirectory(Path tempDirectory) {
        return tempDirectory == null ? config.getBuffer().getTempDirectory() : tempDirectory;
    }

    private int ioBufferSize() {
        return Math.max(1, config.getBuffer().getIoBufferSize());
    }

    private int initialCapacity() {
        long contentLength = parseContentLength();
        if (contentLength <= 0) {
            return 8192;
        }
        long capped = Math.min(contentLength, 1024L * 1024L);
        if (capped > Integer.MAX_VALUE - 8) {
            capped = Integer.MAX_VALUE - 8;
        }
        return (int) capped;
    }

    private long parseContentLength() {
        String value = headers.get("Content-Length");
        if (value == null) {
            return -1;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void validateMaxMemorySize(long maxMemorySize) {
        if (maxMemorySize < 0) {
            throw new IllegalArgumentException("maxMemorySize must be >= 0");
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    /**
     * 返回流包装：关闭或读到 EOF 时释放 StoredBody（例如删除临时文件）
     */
    private static final class CleanupInputStream extends InputStream {

        private final InputStream delegate;
        private final StoredBody storedBody;
        private boolean closed;

        private CleanupInputStream(InputStream delegate, StoredBody storedBody) {
            this.delegate = delegate;
            this.storedBody = storedBody;
        }

        @Override
        public int read() throws IOException {
            if (closed) {
                return -1;
            }
            try {
                int result = delegate.read();
                if (result == -1) {
                    cleanup();
                }
                return result;
            } catch (IOException e) {
                cleanup();
                throw e;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (closed) {
                return -1;
            }
            try {
                int result = delegate.read(b, off, len);
                if (result == -1) {
                    cleanup();
                }
                return result;
            } catch (IOException e) {
                cleanup();
                throw e;
            }
        }

        @Override
        public int available() throws IOException {
            return closed ? 0 : delegate.available();
        }

        @Override
        public void close() {
            cleanup();
        }

        private void cleanup() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                delegate.close();
            } catch (IOException ignored) {
                // ignore
            }
            storedBody.close();
        }
    }
}
