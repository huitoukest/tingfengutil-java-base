package com.tingfeng.util.java.base.text.benchmark;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import com.tingfeng.util.java.base.crypto.MessageDigestUtils;
import com.tingfeng.util.java.base.lang.Base64Utils;
import com.tingfeng.util.java.base.text.HtmlUtils;
import com.tingfeng.util.java.base.text.PatternStr;
import com.tingfeng.util.java.base.text.RegExpUtils;
import com.tingfeng.util.java.base.text.StringTemplateUtils;
import com.tingfeng.util.java.base.text.TokenUtils;
import com.tingfeng.util.java.base.text.regex.Patterns;
import com.tingfeng.util.java.base.text.token.Base64Url;
import com.tingfeng.util.java.base.text.token.TokenSigner;
import com.tingfeng.util.java.base.text.token.TokenSigners;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Text 最终方案 16 线程吞吐与关键微基准。
 *
 * <p>仅对比最终实现及底层关键微基准（Base64/MAC/整数正则），不包含历史快照或旧实现对比。
 * 使用项目 {@link TestUtils#runConcurrentTest} 执行；每个场景预热后测量固定时长。</p>
 * <p>为避免 DCE/LICM 与逃逸分析把 workload 优化掉：</p>
 * <ul>
 *   <li>每个操作按 seq 在预置的等价输入样本间轮换，结果随输入变化；</li>
 *   <li>每次结果写入静态 {@link #RESULT_SINK} 数组（按线程步长隔离），强制结果逃逸；</li>
 *   <li>计时窗口从各线程首轮动作开始到超时结束，不包含线程创建时间。</li>
 * </ul>
 */
public final class TextSchemeBenchmark {

    private static final int THREADS = Integer.getInteger("bench.threads", 16);
    private static final long WARMUP_MS = Long.getLong("bench.warmupMs", 800L);
    private static final long MEASURE_MS = Long.getLong("bench.measureMs", 2000L);
    private static final int BATCH = Integer.getInteger("bench.batch", 8);
    private static final String FILTER = System.getProperty("bench.filter", "");
    private static final int SINK_STRIDE = 8;

    /** 全局结果槽位，保证操作结果逃逸与写入可见，防止 JIT 消除计算。 */
    private static final Object[] RESULT_SINK = new Object[Math.max(THREADS, 1) * SINK_STRIDE];
    private static final AtomicLong BLACKHOLE = new AtomicLong();

    private TextSchemeBenchmark() {
    }

    private interface Op {
        Object run(int seq);
    }

    private static final class Result {
        final String group;
        final String scheme;
        final long ops;
        final long elapsedNanos;

        Result(String group, String scheme, long ops, long elapsedNanos) {
            this.group = group;
            this.scheme = scheme;
            this.ops = ops;
            this.elapsedNanos = elapsedNanos;
        }

        double opsPerSec() {
            return ops / (elapsedNanos / 1_000_000_000.0);
        }

        double avgLatencyUs() {
            return (elapsedNanos / 1_000_000_000.0) * 1_000_000.0 * THREADS / Math.max(1, ops);
        }
    }

    private static final class PhaseResult {
        final long ops;
        final long elapsedNanos;

        PhaseResult(long ops, long elapsedNanos) {
            this.ops = ops;
            this.elapsedNanos = elapsedNanos;
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("JVM=" + System.getProperty("java.version")
                + " threads=" + THREADS
                + " warmupMs=" + WARMUP_MS
                + " measureMs=" + MEASURE_MS
                + " batch=" + BATCH
                + " filter=" + (FILTER.isEmpty() ? "*" : FILTER)
                + " runner=TestUtils.runConcurrentTest");
        System.out.println("---------------------------------------------------------------------------------------------------------------");
        System.out.printf(Locale.US, "%-26s %-18s %12s %14s %14s%n",
                "case", "scheme", "ops", "ops/s", "avgLatencyUs");
        System.out.println("---------------------------------------------------------------------------------------------------------------");

        List<Result> results = new ArrayList<>();
        addCase(results, "html.escapeHtml", "final", finalEscape());

        addCase(results, "html.plainText", "final", finalPlainText());
        addCase(results, "html.delHTMLTag", "final", finalDelTag());
        addCase(results, "html.truncate", "final", finalTruncate());
        addCase(results, "html.transUrl", "final", finalTransUrl());

        addCase(results, "template.render", "final", finalTemplate());
        addCase(results, "template.oneShot", "cached", cachedTemplateOneShot());

        addCase(results, "token.roundTrip", "final", finalTokenRoundTrip());
        addCase(results, "token.encode", "final", finalTokenEncode());
        addCase(results, "token.decode", "final", finalTokenDecode());
        addCase(results, "token.base64", "jdk_base64", jdkBase64());
        addCase(results, "token.base64", "table_base64", tableBase64());
        addCase(results, "token.mac", "md_util_pool", macPool());
        addCase(results, "token.mac", "threadlocal_mac", macThreadLocal());

        addCase(results, "regex.isInteger", "char_scan", regexCharScan());
        addCase(results, "regex.isInteger", "cached_pattern", regexCachedPattern());
        addCase(results, "regex.isInteger", "precompiled_pattern", regexPrecompiledPattern());

        System.out.println("---------------------------------------------------------------------------------------------------------------");
        long totalOps = 0;
        long totalNanos = 0;
        for (Result r : results) {
            totalOps += r.ops;
            totalNanos += r.elapsedNanos;
        }
        System.out.printf(Locale.US, "totalOps=%d totalElapsed=%.3fs blackhole=%d%n",
                totalOps, totalNanos / 1_000_000_000.0, BLACKHOLE.get());
    }

    private static void addCase(List<Result> results, String group, String scheme, Op op) throws Exception {
        if (!FILTER.isEmpty() && !group.contains(FILTER) && !scheme.contains(FILTER)) {
            return;
        }
        Object check = op.run(0);
        if (check == null) {
            throw new IllegalStateException(group + "/" + scheme + " returned null");
        }
        runPhase(op, WARMUP_MS);
        PhaseResult measured = runPhase(op, MEASURE_MS);
        Result result = new Result(group, scheme, measured.ops, measured.elapsedNanos);
        results.add(result);
        System.out.printf(Locale.US, "%-26s %-18s %12d %14.0f %14.2f%n",
                result.group, result.scheme, result.ops, result.opsPerSec(), result.avgLatencyUs());
        System.out.flush();
    }

    private static PhaseResult runPhase(final Op op, final long durationMs) {
        final long durationNanos = TimeUnit.MILLISECONDS.toNanos(durationMs);
        final long[] counts = new long[THREADS * SINK_STRIDE];
        final long[] starts = new long[THREADS];
        final long[] deadlines = new long[THREADS];
        final long[] ends = new long[THREADS];

        TestUtils.runConcurrentTest(THREADS, Integer.MAX_VALUE,
                (threadNo, cycle) -> {
                    int seq = cycle * BATCH;
                    int sinkIndex = threadNo * SINK_STRIDE;
                    for (int i = 0; i < BATCH; i++) {
                        RESULT_SINK[sinkIndex] = op.run(seq + i);
                    }
                    counts[threadNo * SINK_STRIDE] += BATCH;
                },
                (threadNo, cycle) -> {
                    long now = System.nanoTime();
                    if (cycle == 0) {
                        starts[threadNo] = now;
                        deadlines[threadNo] = now + durationNanos;
                        return true;
                    }
                    if (now >= deadlines[threadNo]) {
                        ends[threadNo] = now;
                        return false;
                    }
                    return true;
                },
                durationMs + 60_000L);

        long total = 0;
        long minStart = Long.MAX_VALUE;
        long maxEnd = 0;
        long now = System.nanoTime();
        for (int t = 0; t < THREADS; t++) {
            total += counts[t * SINK_STRIDE];
            if (starts[t] > 0) {
                minStart = Math.min(minStart, starts[t]);
            }
            long end = ends[t] > 0 ? ends[t] : now;
            maxEnd = Math.max(maxEnd, end);
            Object last = RESULT_SINK[t * SINK_STRIDE];
            BLACKHOLE.addAndGet(last == null ? 0 : 1);
        }
        long elapsed = maxEnd - minStart;
        if (elapsed <= 0) {
            elapsed = 1;
        }
        return new PhaseResult(total, elapsed);
    }

    // ==================== shared inputs ====================

    private static final String HTML_SAMPLE = "<div class=\"article\">"
            + "<h2>Title &amp; Subtitle</h2>"
            + "<p>Hello&nbsp;World, this is a <strong>sample</strong> paragraph with   extra   spaces.</p>"
            + "<br/><p>Second line<br>with break and <a href=\"/page/detail.html\">a link</a>.</p>"
            + "<img src=\"/images/pic.jpg\" alt=\"sample image\"/>"
            + "<p>More text &lt;escaped&gt; and \"quotes\" and 'single' chars. </p>"
            + "</div>";

    private static final String[] HTML_INPUTS = buildHtmlInputs();
    private static final String[] ESCAPE_INPUTS = repeatAll(HTML_INPUTS, 4);
    private static final String[] TRUNCATE_INPUTS = buildTruncateInputs();
    private static final String[] TRANS_URL_INPUTS = buildTransUrlInputs();

    private static final String TEMPLATE_CONTENT =
            repeat("Hello ${name}, order ${orderId}: ${item} x ${count}, total ${total}. Note: ${note}. ", 6);
    private static final Set<String> TEMPLATE_KEYS = new HashSet<>(Arrays.asList(
            "name", "orderId", "item", "count", "total", "note"));
    private static final Map<String, Object>[] TEMPLATE_PARAMS = buildTemplateParams();

    private static final List<String>[] TOKEN_FIELDS = buildTokenFields();
    private static final String TOKEN_KEY = "s3cr3t-key-for-benchmark";
    private static final String[] CURRENT_TOKENS = buildCurrentTokens();

    private static final byte[][] B64_DATASETS = buildByteDatasets(96);
    private static final byte[][] MAC_PAYLOADS = buildByteDatasets(64);
    private static final byte[][] MAC_KEYS = buildKeyDatasets(32);
    private static final String REGEX_GOOD = "1234567890123456789";
    private static final String[] REGEX_INPUTS = {
            REGEX_GOOD, "-1234567890", "0", "abc"
    };

    // ==================== html (final) ====================

    private static Op finalEscape() {
        return seq -> HtmlUtils.escapeHtml(ESCAPE_INPUTS[seq & 3]);
    }

    private static Op finalPlainText() {
        return seq -> HtmlUtils.getStringByRemoveHtmlLabel(ESCAPE_INPUTS[seq & 3]);
    }

    private static Op finalDelTag() {
        return seq -> HtmlUtils.delHTMLTag(ESCAPE_INPUTS[seq & 3]);
    }

    private static Op finalTruncate() {
        return seq -> HtmlUtils.getHtmlSubString(TRUNCATE_INPUTS[seq & 3], 1000, "...");
    }

    private static Op finalTransUrl() {
        return seq -> HtmlUtils.transUrl("http://example.com", TRANS_URL_INPUTS[seq & 3]);
    }

    // ==================== template (final / cached) ====================

    /** 预编译模板的最终渲染路径。 */
    private static Op finalTemplate() {
        final com.tingfeng.util.java.base.text.template.StringTemplate template =
                StringTemplateUtils.compile(null, null, TEMPLATE_CONTENT, TEMPLATE_KEYS);
        return seq -> template.render(TEMPLATE_PARAMS[seq & 3]);
    }

    /** 单次调用的缓存模板渲染路径。 */
    private static Op cachedTemplateOneShot() {
        return seq -> StringTemplateUtils.render(TEMPLATE_CONTENT, TEMPLATE_PARAMS[seq & 3]);
    }

    // ==================== token (final) & micro benchmarks ====================

    private static Op finalTokenEncode() {
        return seq -> TokenUtils.encode(TOKEN_FIELDS[seq & 3], TOKEN_KEY);
    }

    private static Op finalTokenDecode() {
        return seq -> TokenUtils.decode(CURRENT_TOKENS[seq & 3], TOKEN_KEY);
    }

    private static Op finalTokenRoundTrip() {
        return seq -> {
            List<String> fields = TOKEN_FIELDS[seq & 3];
            String token = TokenUtils.encode(fields, TOKEN_KEY);
            return TokenUtils.decode(token, TOKEN_KEY);
        };
    }

    /** JDK Base64 微基准。 */
    private static Op jdkBase64() {
        return seq -> {
            byte[] data = B64_DATASETS[seq & 3];
            String encoded = Base64Utils.enCodeBase64UrlSafeString(data);
            return Base64Utils.deCodeBase64UrlSafe(encoded);
        };
    }

    /** 查表 Base64 微基准。 */
    private static Op tableBase64() {
        return seq -> {
            byte[] data = B64_DATASETS[seq & 3];
            String encoded = Base64Url.encode(data);
            return Base64Url.decode(encoded);
        };
    }

    /** 池化 MessageDigest 微基准。 */
    private static Op macPool() {
        return seq -> MessageDigestUtils.macSha(MessageDigestUtils.DigestType.SHAMAC256,
                MAC_PAYLOADS[seq & 3], MAC_KEYS[seq & 3]);
    }

    /** 线程本地 Mac 微基准。 */
    private static Op macThreadLocal() {
        final TokenSigner signer = TokenSigners.hmacSha256();
        return seq -> signer.sign(MAC_PAYLOADS[seq & 3], MAC_KEYS[seq & 3]);
    }

    // ==================== regex (micro benchmarks) ====================

    private static Op regexCharScan() {
        return seq -> RegExpUtils.isIntegerNumber(REGEX_INPUTS[seq & 3]) ? Boolean.TRUE : Boolean.FALSE;
    }

    private static Op regexCachedPattern() {
        return seq -> RegExpUtils.isMatch(REGEX_INPUTS[seq & 3],
                PatternStr.INTEGER, true) ? Boolean.TRUE : Boolean.FALSE;
    }

    private static Op regexPrecompiledPattern() {
        return seq -> RegExpUtils.matches(REGEX_INPUTS[seq & 3],
                Patterns.INTEGER, true) ? Boolean.TRUE : Boolean.FALSE;
    }

    // ==================== data builders ====================

    private static String[] buildHtmlInputs() {
        String[] result = new String[4];
        for (int i = 0; i < result.length; i++) {
            result[i] = HTML_SAMPLE.replace("Title", "Title" + i).replace("sample", "sample" + i);
        }
        return result;
    }

    private static String[] repeatAll(String[] inputs, int times) {
        String[] result = new String[inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            result[i] = repeat(inputs[i], times);
        }
        return result;
    }

    private static String[] buildTruncateInputs() {
        String[] result = new String[4];
        for (int k = 0; k < result.length; k++) {
            StringBuilder sb = new StringBuilder(6000);
            sb.append("<div class=\"article\">");
            for (int i = 0; i < 80; i++) {
                sb.append("<p class=\"para\">Paragraph ").append(k).append('-').append(i)
                        .append(" with <strong>bold</strong> and <a href=\"/page/").append(i)
                        .append(".html\">link</a> and some more text to make it longer.</p>");
            }
            sb.append("</div>");
            result[k] = sb.toString();
        }
        return result;
    }

    private static String[] buildTransUrlInputs() {
        String[] result = new String[4];
        for (int k = 0; k < result.length; k++) {
            StringBuilder sb = new StringBuilder(3000);
            sb.append("<div class=\"content\"><h1>Gallery").append(k).append("</h1>");
            for (int i = 0; i < 40; i++) {
                sb.append("<p><a href=\"/page/detail-").append(k).append('-').append(i)
                        .append(".html\">detail</a><img src=\"/images/pic-").append(k).append('-').append(i)
                        .append(".jpg\" alt=\"pic\"/><a href=\"https://other.example/x\">abs</a></p>");
            }
            sb.append("</div>");
            result[k] = sb.toString();
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object>[] buildTemplateParams() {
        Map<String, Object>[] all = new Map[4];
        for (int i = 0; i < all.length; i++) {
            Map<String, Object> params = new HashMap<>();
            params.put("name", "John" + i);
            params.put("orderId", "ORDER-20261225-00" + i);
            params.put("item", "Widget" + i);
            params.put("count", i + 3);
            params.put("total", "99.9" + i);
            params.put("note", "deliver asap " + i);
            all[i] = params;
        }
        return all;
    }

    @SuppressWarnings("unchecked")
    private static List<String>[] buildTokenFields() {
        List<String>[] all = new List[4];
        for (int i = 0; i < all.length; i++) {
            all[i] = new ArrayList<>(Arrays.asList(
                    "user-1008" + i, "173000000000" + i, String.valueOf(i), "\\,", "hello,world" + i, "trailing\\"));
        }
        return all;
    }

    private static String[] buildCurrentTokens() {
        String[] tokens = new String[4];
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = TokenUtils.encode(TOKEN_FIELDS[i], TOKEN_KEY);
        }
        return tokens;
    }

    private static byte[][] buildByteDatasets(int length) {
        byte[][] all = new byte[4][length];
        for (int i = 0; i < all.length; i++) {
            for (int j = 0; j < length; j++) {
                all[i][j] = (byte) (i * 37 + j * 31 + 7);
            }
        }
        return all;
    }

    private static byte[][] buildKeyDatasets(int length) {
        byte[][] all = new byte[4][length];
        for (int i = 0; i < all.length; i++) {
            String key = TOKEN_KEY + i;
            byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
            System.arraycopy(bytes, 0, all[i], 0, Math.min(bytes.length, length));
        }
        return all;
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder(s.length() * n);
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }
}
