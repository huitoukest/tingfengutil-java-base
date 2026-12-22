package com.tingfeng.util.java.base.net;

import com.alibaba.fastjson.JSON;
import com.tingfeng.util.java.base.net.support.MockHttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 核心 HTTP 集成测试（Mock 服务，零外网依赖）
 */
public class HttpClientIntegrationTest {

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
    public void testGetAndQueryEncoding() {
        HttpResponse response = HttpRequest.get(server.getUrl("/echo"))
                .query("k", "中文 值")
                .rawQuery("x=1")
                .execute();
        assertEquals(200, response.getStatus());
        assertTrue(response.isSuccess());
        String body = response.getBodyAsString();
        assertTrue(body.contains("method=GET"));
        assertTrue(body.contains("k=%E4%B8%AD%E6%96%87+%E5%80%BC"));
        assertTrue(body.contains("x=1"));
    }

    @Test
    public void testStaticFacade() {
        Map<String, Object> params = new HashMap<String, Object>();
        params.put("a", "1");
        HttpResponse response = HttpUtils.get(server.getUrl("/echo"), params);
        assertEquals(200, response.getStatus());
        assertTrue(response.getBodyAsString().contains("uri=/echo?a=1"));
    }

    @Test
    public void testPostForm() {
        HttpResponse response = HttpRequest.post(server.getUrl("/echo"))
                .form("k", "v 中")
                .form("a", "1")
                .execute();
        assertEquals(200, response.getStatus());
        String body = response.getBodyAsString();
        assertTrue(body.contains("method=POST"));
        assertTrue(body.contains("body=k=v+%E4%B8%AD&a=1"));
        assertTrue(body.contains("application/x-www-form-urlencoded"));
    }

    @Test
    public void testAllHttpMethods() {
        HttpResponse put = HttpRequest.put(server.getUrl("/echo")).body("put-body").execute();
        String putBody = put.getBodyAsString();
        assertTrue(putBody.contains("method=PUT"));
        assertTrue(putBody.contains("body=put-body"));

        HttpResponse delete = HttpRequest.delete(server.getUrl("/echo")).body("del-body").execute();
        String deleteBody = delete.getBodyAsString();
        assertTrue(deleteBody.contains("method=DELETE"));
        assertTrue(deleteBody.contains("body=del-body"));

        HttpResponse head = HttpRequest.head(server.getUrl("/echo")).execute();
        assertEquals(200, head.getStatus());
        assertEquals("", head.getBodyAsString());

        HttpResponse options = HttpRequest.options(server.getUrl("/echo")).execute();
        assertTrue(options.getBodyAsString().contains("method=OPTIONS"));

        HttpResponse facadePost = HttpUtils.post(server.getUrl("/echo"), "facade", "text/plain");
        assertTrue(facadePost.getBodyAsString().contains("body=facade"));

        Map<String, Object> form = new HashMap<String, Object>();
        form.put("f", "1");
        HttpResponse facadeForm = HttpUtils.postForm(server.getUrl("/echo"), form);
        assertTrue(facadeForm.getBodyAsString().contains("body=f=1"));
    }

    @Test
    public void testRequestBodyTypes() throws Exception {
        HttpResponse text = HttpRequest.post(server.getUrl("/echo")).body("hello").execute();
        String textBody = text.getBodyAsString();
        assertTrue(textBody.contains("body=hello"));
        assertTrue(textBody.contains("text/plain"));

        HttpResponse bytes = HttpRequest.post(server.getUrl("/echo"))
                .body("bin".getBytes(StandardCharsets.UTF_8))
                .contentType("application/octet-stream")
                .execute();
        assertTrue(bytes.getBodyAsString().contains("body=bin"));

        Path file = Files.createTempFile("http-req-body-", ".txt");
        try {
            Files.write(file, "file-content".getBytes(StandardCharsets.UTF_8));
            HttpResponse fileResp = HttpRequest.post(server.getUrl("/echo")).body(file.toFile()).execute();
            String fileBody = fileResp.getBodyAsString();
            assertTrue(fileBody.contains("body=file-content"));
            assertTrue(fileBody.contains("application/octet-stream"));
        } finally {
            Files.deleteIfExists(file);
        }

        HttpResponse stream = HttpRequest.post(server.getUrl("/echo"))
                .body(new ByteArrayInputStream("stream-content".getBytes(StandardCharsets.UTF_8)))
                .execute();
        assertTrue(stream.getBodyAsString().contains("body=stream-content"));
    }

    @Test
    public void testMultipartBody() throws Exception {
        Path file = Files.createTempFile("http-multipart-", ".txt");
        try {
            Files.write(file, "file-part-content".getBytes(StandardCharsets.UTF_8));
            MultipartBody multipart = MultipartBody.builder()
                    .text("field", "张三")
                    .file("upload", file.toFile())
                    .build();
            assertTrue(multipart.getContentLength() > 0);
            assertTrue(multipart.getContentType().startsWith("multipart/form-data; boundary="));
            HttpResponse response = HttpRequest.post(server.getUrl("/echo"))
                    .multipart(multipart)
                    .execute();
            String body = response.getBodyAsString();
            assertTrue(body.contains("multipart/form-data; boundary="));
            assertTrue(body.contains("name=\"field\""));
            assertTrue(body.contains("张三"));
            assertTrue(body.contains("name=\"upload\"; filename=\""));
            assertTrue(body.contains("file-part-content"));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void testHeadersOverrideAndBearer() {
        HttpClient client = HttpClient.builder()
                .defaultHeader("X-App", "app")
                .defaultHeader("X-Keep", "keep")
                .build();
        HttpResponse response = client.get(server.getUrl("/echo"))
                .header("x-app", "override")
                .bearerToken("token-123")
                .execute();
        String body = response.getBodyAsString();
        assertTrue(body.toLowerCase().contains("x-app=[override]"));
        assertFalse(body.toLowerCase().contains("x-app=[app]"));
        assertTrue(body.toLowerCase().contains("x-keep=[keep]"));
        assertTrue(body.contains("Bearer token-123"));
    }

    @Test
    public void testStatus404ReturnsResponseAndBodyThrows() {
        HttpResponse response = HttpRequest.get(server.getUrl("/status/404")).execute();
        assertEquals(404, response.getStatus());
        assertFalse(response.isSuccess());
        try {
            response.getBodyAsString();
            fail("expected HttpStatusException");
        } catch (HttpStatusException e) {
            assertEquals(404, e.getStatus());
        }
        response.close();
    }

    @Test
    public void testIgnoreStatusAllowsReadingErrorBody() {
        HttpResponse response = HttpRequest.get(server.getUrl("/status/500"))
                .ignoreStatus(true)
                .execute();
        assertEquals(500, response.getStatus());
        assertEquals("status-500", response.getBodyAsString());
    }

    @Test
    public void testConfigIgnoreStatus() {
        HttpClient client = HttpClient.builder()
                .config(HttpConfig.builder().ignoreStatus(true).build())
                .build();
        HttpResponse response = client.get(server.getUrl("/status/404")).execute();
        assertEquals("status-404", response.getBodyAsString());
    }

    @Test
    public void testStatus204EmptyBody() {
        HttpResponse response = HttpRequest.get(server.getUrl("/status/204")).execute();
        assertEquals(204, response.getStatus());
        assertTrue(response.isSuccess());
        assertEquals("", response.getBodyAsString());
    }

    @Test
    public void testGzipAndDeflateAutoDecompress() {
        assertEquals("gzip-response-content",
                HttpRequest.get(server.getUrl("/gzip")).execute().getBodyAsString());
        assertEquals("deflate-response-content",
                HttpRequest.get(server.getUrl("/deflate")).execute().getBodyAsString());
    }

    @Test
    public void testAutoDecompressDisabled() {
        HttpResponse gzip = HttpRequest.get(server.getUrl("/gzip"))
                .autoDecompress(false)
                .execute();
        byte[] bytes = gzip.getBodyAsBytes();
        assertTrue(bytes.length > 2);
        assertEquals((byte) 0x1f, bytes[0]);
        assertEquals((byte) 0x8b, bytes[1]);

        HttpResponse echo = HttpRequest.get(server.getUrl("/echo"))
                .autoDecompress(false)
                .execute();
        assertFalse(echo.getBodyAsString().toLowerCase().contains("accept-encoding"));
    }

    @Test
    public void testCharsetDetection() {
        HttpResponse response = HttpRequest.get(server.getUrl("/charset/gbk")).execute();
        assertEquals("GBK", response.getCharset().name());
        assertEquals("中文内容", response.getBodyAsString());
        assertNotNull(response.getMediaType());
        assertEquals("text", response.getMediaType().getType());
    }

    @Test
    public void testBinaryBody() {
        HttpResponse response = HttpRequest.get(server.getUrl("/binary")).execute();
        byte[] bytes = response.getBodyAsBytes();
        assertEquals(256, bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            assertEquals((byte) i, bytes[i]);
        }
    }

    @Test
    public void testBodyAsLines() {
        final List<String> lines = new ArrayList<String>();
        final List<Long> numbers = new ArrayList<Long>();
        HttpRequest.get(server.getUrl("/lines")).execute().getBodyAsLines(new LineConsumer() {
            @Override
            public boolean onLine(long lineNumber, String line) {
                numbers.add(lineNumber);
                lines.add(line);
                return true;
            }
        });
        assertEquals(Arrays.asList("line1", "line2", "line3", "line4"), lines);
        assertEquals(Arrays.asList(1L, 2L, 3L, 4L), numbers);
    }

    @Test
    public void testBodyAsLinesStopEarly() {
        final List<String> lines = new ArrayList<String>();
        HttpRequest.get(server.getUrl("/lines")).execute().getBodyAsLines(new LineConsumer() {
            @Override
            public boolean onLine(long lineNumber, String line) {
                lines.add(line);
                return lineNumber < 2;
            }
        });
        assertEquals(Arrays.asList("line1", "line2"), lines);
    }

    public static class UserInfo {
        public String name;
        public int age;
    }

    @Test
    public void testBodyMapperJsonAndMeta() {
        HttpResponse response = HttpRequest.get(server.getUrl("/json")).execute();
        UserInfo user = response.getBodyAs(new BodyMapper<UserInfo>() {
            @Override
            public UserInfo map(ResponseMeta meta, InputStream body) throws IOException {
                assertEquals(200, meta.getStatus());
                assertEquals("application/json", meta.getMediaType().getType() + "/"
                        + meta.getMediaType().getSubtype());
                assertEquals(StandardCharsets.UTF_8, meta.getCharset());
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[256];
                int read;
                while ((read = body.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                return JSON.parseObject(new String(out.toByteArray(), StandardCharsets.UTF_8), UserInfo.class);
            }
        });
        assertEquals("张三", user.name);
        assertEquals(18, user.age);
    }

    @Test
    public void testBodyMapperIOExceptionWrapped() {
        HttpResponse response = HttpRequest.get(server.getUrl("/echo")).execute();
        try {
            response.getBodyAs(new BodyMapper<Object>() {
                @Override
                public Object map(ResponseMeta meta, InputStream body) throws IOException {
                    throw new IOException("boom");
                }
            });
            fail("expected HttpBodyException");
        } catch (HttpBodyException e) {
            assertTrue(e.getCause() instanceof IOException);
        }
        try {
            response.getBodyAsString();
            fail("body should be consumed");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void testBodyMapperToFileAndProgress() throws Exception {
        Path dir = Files.createTempDirectory("http-to-file-");
        Path target = dir.resolve("out.bin");
        final AtomicInteger progressCalls = new AtomicInteger();
        final long[] lastTransferred = new long[]{-1};
        try {
            HttpResponse response = HttpRequest.get(server.getUrl("/large?size=5000")).execute();
            Path result = response.getBodyAs(BodyMappers.toFile(target, new ProgressListener() {
                @Override
                public void onProgress(long transferred, long total) {
                    progressCalls.incrementAndGet();
                    lastTransferred[0] = transferred;
                }
            }));
            assertEquals(target, result);
            byte[] bytes = Files.readAllBytes(target);
            assertEquals(5000, bytes.length);
            for (int i = 0; i < bytes.length; i++) {
                assertEquals((byte) (i % 251), bytes[i]);
            }
            assertTrue(progressCalls.get() > 0);
            assertEquals(5000, lastTransferred[0]);
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    public void testDefaultBodyAndRawBody() {
        HttpResponse memory = HttpRequest.get(server.getUrl("/echo")).execute();
        try {
            InputStream in = memory.getBody();
            byte[] bytes = readAll(in);
            assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("method=GET"));
            in.close();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        try {
            memory.getBody();
            fail("body is single-use");
        } catch (IllegalStateException expected) {
            // expected
        }

        HttpResponse raw = HttpRequest.get(server.getUrl("/large?size=2000")).execute();
        try {
            InputStream in = raw.getBody(true);
            byte[] bytes = readAll(in);
            assertEquals(2000, bytes.length);
            in.close();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testBodySpillToTempAndCleanup() throws Exception {
        Path dir = Files.createTempDirectory("http-spill-");
        try {
            HttpResponse response = HttpRequest.get(server.getUrl("/large?size=4000")).execute();
            InputStream in = response.getBody(16, dir);
            try {
                assertEquals(1, countFiles(dir));
                byte[] bytes = readAll(in);
                assertEquals(4000, bytes.length);
                for (int i = 0; i < bytes.length; i++) {
                    assertEquals((byte) (i % 251), bytes[i]);
                }
            } finally {
                in.close();
            }
            assertEquals(0, countFiles(dir));
            response.close();

            // 未 close 流时 response.close 兜底清理
            HttpResponse response2 = HttpRequest.get(server.getUrl("/large?size=4000")).execute();
            InputStream in2 = response2.getBody(16, dir);
            assertEquals(1, countFiles(dir));
            response2.close();
            assertEquals(0, countFiles(dir));
            try {
                in2.read();
            } catch (IOException expected) {
                // closed stream
            }
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    public void testBodyReadEofCleansTempFile() throws Exception {
        Path dir = Files.createTempDirectory("http-spill-eof-");
        try {
            HttpResponse response = HttpRequest.get(server.getUrl("/large?size=1000")).execute();
            InputStream in = response.getBody(16, dir);
            byte[] bytes = readAll(in);
            assertEquals(1000, bytes.length);
            assertEquals(0, countFiles(dir));
            response.close();
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    public void testBodyReadOptions() throws Exception {
        Path dir = Files.createTempDirectory("http-options-");
        try {
            HttpResponse response = HttpRequest.get(server.getUrl("/echo")).execute();
            BodyReadOptions options = BodyReadOptions.builder()
                    .maxMemorySize(1024)
                    .tempDirectory(dir)
                    .build();
            InputStream in = response.getBody(options);
            assertTrue(new String(readAll(in), StandardCharsets.UTF_8).contains("method=GET"));
            in.close();
            assertEquals(0, countFiles(dir));
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    public void testRedirectDefaultsFollow302() {
        HttpResponse response = HttpRequest.get(server.getUrl("/redirect/302")).execute();
        assertEquals(200, response.getStatus());
        assertTrue(response.getBodyAsString().contains("method=GET"));
        assertTrue(response.getFinalUrl().endsWith("/echo?from=redirect"));
    }

    @Test
    public void testRedirectDisabled() {
        HttpResponse response = HttpRequest.get(server.getUrl("/redirect/302"))
                .followRedirects(false)
                .execute();
        assertEquals(302, response.getStatus());
        assertNotNull(response.getHeader("Location"));
        assertTrue(response.getHeader("Location").endsWith("/echo?from=redirect"));
        try {
            response.getBodyAsString();
            fail("expected HttpStatusException for 302");
        } catch (HttpStatusException e) {
            assertEquals(302, e.getStatus());
        }
    }

    @Test
    public void testRedirect303PostBecomesGet() {
        HttpResponse response = HttpRequest.post(server.getUrl("/redirect/303"))
                .body("payload")
                .execute();
        assertEquals(200, response.getStatus());
        String body = response.getBodyAsString();
        assertTrue(body.contains("method=GET"));
        assertTrue(body.contains("body=\n"));
    }

    @Test
    public void testRedirect307PreservesMethodAndBody() {
        HttpResponse response = HttpRequest.post(server.getUrl("/redirect/307"))
                .body("payload")
                .execute();
        assertEquals(200, response.getStatus());
        String body = response.getBodyAsString();
        assertTrue(body.contains("method=POST"));
        assertTrue(body.contains("body=payload"));
    }

    @Test
    public void testRedirect307NonRepeatableBodyFails() {
        try {
            HttpRequest.post(server.getUrl("/redirect/307"))
                    .body(new ByteArrayInputStream("stream-payload".getBytes(StandardCharsets.UTF_8)))
                    .execute();
            fail("expected HttpException");
        } catch (HttpException expected) {
            assertTrue("unexpected message: " + expected.getMessage(), expected.getMessage().contains("non-repeatable"));
        }
    }

    @Test
    public void testRedirectLoopAndMaxRedirects() {
        try {
            HttpRequest.get(server.getUrl("/redirect/loop")).execute();
            fail("expected HttpException");
        } catch (HttpException expected) {
            // loop or too many redirects
        }
        try {
            HttpRequest.get(server.getUrl("/redirect/302")).maxRedirects(0).execute();
            fail("expected HttpException");
        } catch (HttpException expected) {
            assertTrue(expected.getMessage().contains("too many redirects"));
        }
    }

    @Test
    public void testCrossOriginRedirectStripsAuthorization() throws Exception {
        MockHttpServer target = MockHttpServer.start();
        try {
            String redirectUrl = server.getUrl("/redirect/custom?code=302&location="
                    + java.net.URLEncoder.encode(target.getUrl("/echo"), "UTF-8"));
            HttpResponse response = HttpRequest.get(redirectUrl)
                    .header("Authorization", "Bearer secret-token")
                    .header("X-Custom", "keep-me")
                    .execute();
            assertEquals(200, response.getStatus());
            String body = response.getBodyAsString();
            assertFalse(body.contains("secret-token"));
            assertTrue(body.contains("keep-me"));
            assertTrue(response.getFinalUrl().startsWith(target.getBaseUrl()));
        } finally {
            target.close();
        }
    }

    @Test
    public void testHttpClientBaseUrlAndAbsoluteUrl() {
        HttpClient client = HttpClient.builder()
                .baseUrl(server.getBaseUrl())
                .defaultHeader("X-App", "app")
                .build();
        HttpResponse relative = client.get("/echo").execute();
        String body = relative.getBodyAsString();
        assertTrue(body.contains("uri=/echo"));
        assertTrue(body.toLowerCase().contains("x-app=[app]"));

        HttpResponse absolute = client.get(server.getUrl("/echo")).execute();
        assertTrue(absolute.getBodyAsString().contains("uri=/echo"));
    }

    @Test
    public void testInvalidUrlAndMethodBodyValidation() throws Exception {
        try {
            HttpRequest.get("  ");
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HttpRequest.get(server.getUrl("/echo")).body("x").execute();
            fail("GET with body should fail");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HttpRequest.get("ftp://127.0.0.1/x").execute();
            fail("non http url should fail");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HttpRequest.get("/relative").execute();
            fail("relative url without baseUrl should fail");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HttpClient.builder().build().get("/relative");
            fail("relative url requires baseUrl");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void testTransportFailuresThrowHttpException() throws Exception {
        // read timeout
        try {
            HttpRequest.get(server.getUrl("/slow?delay=1500"))
                    .readTimeout(100)
                    .execute();
            fail("expected HttpTimeoutException on read timeout");
        } catch (HttpTimeoutException expected) {
            // expected
        }
        // call timeout
        long start = System.currentTimeMillis();
        try {
            HttpRequest.get(server.getUrl("/slow?delay=1500"))
                    .callTimeout(100)
                    .execute();
            fail("expected HttpTimeoutException on call timeout");
        } catch (HttpTimeoutException expected) {
            // expected
        }
        long elapsed = System.currentTimeMillis() - start;
        assertTrue("callTimeout took too long: " + elapsed, elapsed < 1400);

        // connection refused
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        try {
            HttpRequest.get("http://127.0.0.1:" + port + "/echo").connectTimeout(200).execute();
            fail("expected HttpException on connection refused");
        } catch (HttpException expected) {
            // expected
        }
    }

    @Test
    public void testConnectionReuseByDefault() {
        server.resetRemotePorts();
        HttpClient client = HttpClient.builder().build();
        for (int i = 0; i < 2; i++) {
            HttpResponse response = client.get(server.getUrl("/echo")).execute();
            assertTrue(response.getBodyAsString().contains("method=GET"));
            response.close();
        }
        Set<Integer> ports = server.getRemotePorts();
        assertEquals("expected connection reuse, ports=" + ports, 1, ports.size());
    }

    @Test
    public void testGzipResponseConnectionReuse() {
        server.resetRemotePorts();
        HttpClient client = HttpClient.builder().build();
        for (int i = 0; i < 2; i++) {
            HttpResponse response = client.get(server.getUrl("/gzip")).execute();
            assertEquals("gzip-response-content", response.getBodyAsString());
            response.close();
        }
        Set<Integer> ports = server.getRemotePorts();
        assertEquals("expected gzip connection reuse, ports=" + ports, 1, ports.size());
    }

    @Test
    public void testKeepAliveDisabledOpensNewConnection() {
        server.resetRemotePorts();
        HttpClient client = HttpClient.builder().config(HttpConfig.builder().keepAlive(false).build()).build();
        for (int i = 0; i < 2; i++) {
            HttpResponse response = client.get(server.getUrl("/echo")).execute();
            assertTrue(response.getBodyAsString().contains("method=GET"));
            response.close();
        }
        Set<Integer> ports = server.getRemotePorts();
        assertTrue("expected two connections, ports=" + ports, ports.size() >= 2);
    }

    @Test
    public void testCloseWithoutReadingBody() {
        HttpResponse response = HttpRequest.get(server.getUrl("/large?size=100000")).execute();
        assertEquals(200, response.getStatus());
        response.close();
        response.close();
        HttpResponse next = HttpRequest.get(server.getUrl("/echo")).execute();
        assertEquals(200, next.getStatus());
        assertTrue(next.getBodyAsString().contains("method=GET"));
    }

    @Test
    public void testRepeatBodyAccessRejected() {
        HttpResponse response = HttpRequest.get(server.getUrl("/echo")).execute();
        response.getBodyAsBytes();
        try {
            response.getBody();
            fail("body consumed");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void testMaximumMemoryZeroAlwaysSpills() throws Exception {
        Path dir = Files.createTempDirectory("http-zero-mem-");
        try {
            HttpResponse response = HttpRequest.get(server.getUrl("/large?size=100")).execute();
            InputStream in = response.getBody(0, dir);
            assertEquals(1, countFiles(dir));
            assertEquals(100, readAll(in).length);
            in.close();
            assertEquals(0, countFiles(dir));
        } finally {
            deleteRecursively(dir);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static long countFiles(Path dir) throws IOException {
        java.util.stream.Stream<Path> stream = Files.list(dir);
        try {
            return stream.count();
        } finally {
            stream.close();
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        if (Files.isDirectory(dir)) {
            java.util.stream.Stream<Path> stream = Files.list(dir);
            try {
                java.util.Iterator<Path> iterator = stream.iterator();
                while (iterator.hasNext()) {
                    deleteRecursively(iterator.next());
                }
            } finally {
                stream.close();
            }
        }
        Files.deleteIfExists(dir);
    }
}
