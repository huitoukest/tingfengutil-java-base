package com.tingfeng.util.java.base.net.soap.mtom;

import com.tingfeng.util.java.base.net.HttpHeaders;
import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ProgressListener;
import com.tingfeng.util.java.base.net.RequestBody;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.DefaultSoapMimeCodec;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeRequest;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * MTOM 测试公共辅助（仅测试范围使用）。
 */
final class MtomTestSupport {

    static final DefaultSoapMimeCodec CODEC = new DefaultSoapMimeCodec();
    static final byte[] ENVELOPE = ("<env:Envelope xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\">"
            + "<env:Body><upload/></env:Body></env:Envelope>").getBytes(StandardCharsets.UTF_8);

    private MtomTestSupport() {
    }

    static MimeEncodeResult encode(byte[] envelope, SoapVersion version, String action,
                                   List<SoapAttachment> attachments, SoapAttachmentLimits limits,
                                   ProgressListener listener) {
        return CODEC.encode(new MimeEncodeRequest(envelope, version, action, attachments, limits, listener));
    }

    static ResponseMeta meta(String contentType) {
        return new ResponseMeta(200,
                HttpHeaders.builder().set("Content-Type", contentType).build(),
                MediaType.parse(contentType), StandardCharsets.UTF_8, "http://localhost/mtom");
    }

    static byte[] write(RequestBody body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        body.writeTo(out);
        return out.toByteArray();
    }

    static byte[] concat(byte[]... chunks) {
        int total = 0;
        for (byte[] chunk : chunks) {
            total += chunk.length;
        }
        byte[] result = new byte[total];
        int offset = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, result, offset, chunk.length);
            offset += chunk.length;
        }
        return result;
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    static byte[] pattern(int length, int seed) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) ((i * 31 + seed) & 0xFF);
        }
        return bytes;
    }

    static final class ProgressRecorder implements ProgressListener {
        final List<Long> transferred = new ArrayList<Long>();
        final List<Long> totals = new ArrayList<Long>();

        @Override
        public void onProgress(long done, long total) {
            transferred.add(done);
            totals.add(total);
        }

        void assertMonotonic(long expectedFinal, long expectedTotal) {
            if (transferred.isEmpty()) {
                throw new AssertionError("no progress events");
            }
            long previous = -1;
            for (Long done : transferred) {
                if (done < previous) {
                    throw new AssertionError("progress went backwards: " + previous + " -> " + done);
                }
                previous = done;
            }
            long last = transferred.get(transferred.size() - 1);
            long lastTotal = totals.get(totals.size() - 1);
            if (last != expectedFinal || lastTotal != expectedTotal) {
                throw new AssertionError("unexpected final progress: " + last + "/" + lastTotal
                        + ", expected " + expectedFinal + "/" + expectedTotal);
            }
            for (Long total : totals) {
                if (total != expectedTotal) {
                    throw new AssertionError("total changed during upload: " + total + " vs " + expectedTotal);
                }
            }
        }

        long maxTransferred() {
            long max = 0;
            for (Long done : transferred) {
                max = Math.max(max, done);
            }
            return max;
        }
    }

    static String headerBlock(String... lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append("\r\n");
        }
        sb.append("\r\n");
        return sb.toString();
    }

    static byte[] mime(String boundary, String... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < parts.length; i += 2) {
            out.write(ascii("--" + boundary + "\r\n" + parts[i]));
            out.write(parts[i + 1].getBytes(StandardCharsets.UTF_8));
            out.write(ascii("\r\n"));
        }
        out.write(ascii("--" + boundary + "--\r\n"));
        return out.toByteArray();
    }

    static byte[] mime(String boundary, boolean rootLast, byte[] rootXml, String rootContentType,
                       String rootCid, List<byte[]> attachmentBodies, List<String> attachmentHeaders)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String root = headerBlock("Content-Type: " + rootContentType,
                "Content-Transfer-Encoding: binary",
                "Content-ID: <" + rootCid + ">");
        if (!rootLast) {
            writePart(out, boundary, root, rootXml);
        }
        for (int i = 0; i < attachmentBodies.size(); i++) {
            writePart(out, boundary, attachmentHeaders.get(i), attachmentBodies.get(i));
        }
        if (rootLast) {
            writePart(out, boundary, root, rootXml);
        }
        out.write(ascii("--" + boundary + "--\r\n"));
        return out.toByteArray();
    }

    private static void writePart(ByteArrayOutputStream out, String boundary, String headers, byte[] body)
            throws IOException {
        out.write(ascii("--" + boundary + "\r\n" + headers));
        out.write(body);
        out.write(ascii("\r\n"));
    }

    static List<String> asList(String... items) {
        return Arrays.asList(items);
    }
}
