package com.tingfeng.util.java.base.net.soap.mtom;

import com.tingfeng.util.java.base.net.body.BodyStoreContext;
import com.tingfeng.util.java.base.net.body.StoredBody;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.DefaultSoapMimeCodec;
import com.tingfeng.util.java.base.net.soap.impl.MimeDecodeResult;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeResult;
import com.tingfeng.util.java.base.net.soap.impl.SoapAttachmentStore;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.CODEC;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.ENVELOPE;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.ascii;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.encode;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.headerBlock;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.meta;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.mime;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.pattern;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 手工 MIME 夹具、base64/折叠头、安全限制与临时文件清理测试。
 */
public class MimeDecodeFixtureTest {

    private static final String BOUNDARY = "----=FixtureBoundary123";

    @FunctionalInterface
    private interface IoRunnable {
        void run() throws IOException;
    }

    @Test
    public void rootNotFirstAndNormalizedContentIds() throws IOException {
        byte[] att1 = pattern(500, 2);
        byte[] att2 = pattern(900, 9);
        byte[] wire = mime(BOUNDARY, true, ENVELOPE,
                "application/xop+xml; charset=UTF-8; type=\"application/soap+xml\"", "root-1@soap",
                Arrays.asList(att1, att2),
                Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                                "Content-Transfer-Encoding: binary", "Content-ID: <att-1@soap>"),
                        headerBlock("Content-Type: text/plain",
                                "Content-Transfer-Encoding: 8bit", "Content-ID: <cid:att-2@soap>",
                                "Content-Disposition: attachment; filename=\"two.txt\"")));
        String contentType = "multipart/related; type=\"application/xop+xml\"; boundary=" + BOUNDARY
                + "; start=\"<root-1@soap>\"; start-info=\"application/soap+xml; charset=UTF-8\"";
        MimeDecodeResult result = CODEC.decode(meta(contentType), new ByteArrayInputStream(wire),
                SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, result.getRootXml());
            assertEquals(2, result.getAttachments().size());
            assertEquals("att-1@soap", result.getAttachments().get(0).getContentId());
            assertArrayEquals(att1, readAll(result.getAttachments().get(0)));
            assertEquals("att-2@soap", result.getAttachments().get(1).getContentId());
            assertEquals("text/plain", result.getAttachments().get(1).getContentType());
            assertEquals("two.txt", result.getAttachments().get(1).getFileName());
            assertArrayEquals(att2, readAll(result.getAttachments().get(1)));
        } finally {
            result.close();
        }
    }

    @Test
    public void base64TransferEncodingFoldedHeadersAndQuotedFilename() throws IOException {
        byte[] one = new byte[]{0x41};
        byte[] two = new byte[]{0x42, (byte) 0xFF};
        byte[] three = new byte[]{0x00, 0x01, (byte) 0xFE};
        Base64.Encoder encoder = Base64.getMimeEncoder(8, "\r\n".getBytes(StandardCharsets.US_ASCII));
        String rootHeaders = headerBlock(
                "Content-Type: application/xop+xml;\r\n charset=UTF-8;\r\n type=\"application/soap+xml\"",
                "Content-Transfer-Encoding: binary");
        String b64Headers1 = headerBlock(
                "Content-Type: application/octet-stream;\r\n name=\"x;y\"",
                "Content-Transfer-Encoding: base64",
                "Content-ID: <cid-b64-1@soap>",
                "Content-Disposition: attachment;\r\n filename=\"bin \\\"quoted\\\".dat\"");
        String b64Headers2 = headerBlock("Content-Type: application/octet-stream",
                "Content-Transfer-Encoding: BASE64", "Content-ID: <cid-b64-2@soap>");
        String b64Headers3 = headerBlock("Content-Type: application/octet-stream",
                "Content-Transfer-Encoding: base64", "Content-ID: <cid-b64-3@soap>");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(ascii("--" + BOUNDARY + "\r\n" + rootHeaders));
        out.write(ENVELOPE);
        out.write(ascii("\r\n"));
        writePart(out, BOUNDARY, b64Headers1, encoder.encode(one));
        writePart(out, BOUNDARY, b64Headers2, encoder.encode(two));
        writePart(out, BOUNDARY, b64Headers3, encoder.encode(three));
        out.write(ascii("--" + BOUNDARY + "--\r\n"));

        String contentType = "multipart/related; type=\"application/xop+xml\"; boundary=" + BOUNDARY;
        MimeDecodeResult result = CODEC.decode(meta(contentType), new ByteArrayInputStream(out.toByteArray()),
                SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, result.getRootXml());
            assertEquals(3, result.getAttachments().size());
            assertEquals("cid-b64-1@soap", result.getAttachments().get(0).getContentId());
            assertEquals("bin \"quoted\".dat", result.getAttachments().get(0).getFileName());
            assertArrayEquals(one, readAll(result.getAttachments().get(0)));
            assertArrayEquals(two, readAll(result.getAttachments().get(1)));
            assertArrayEquals(three, readAll(result.getAttachments().get(2)));
        } finally {
            result.close();
        }
    }

    @Test
    public void rootOnlyWithoutAttachments() throws IOException {
        byte[] wire = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-only@soap",
                new ArrayList<byte[]>(), new ArrayList<String>());
        MimeDecodeResult result = CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, result.getRootXml());
            assertTrue(result.getAttachments().isEmpty());
        } finally {
            result.close();
        }
    }

    @Test
    public void malformedInputsThrowSoapException() throws IOException {
        MimeEncodeResult valid = encode(ENVELOPE, SoapVersion.SOAP_1_2, null,
                Arrays.asList(SoapAttachment.fromBytes("cid-1", "text/plain", pattern(200, 5))),
                SoapAttachmentLimits.defaults(), null);
        byte[] validWire = write(valid.getBody());
        String validType = valid.getContentType();
        String validBoundary = com.tingfeng.util.java.base.net.MediaType.parse(validType).getParameter("boundary");

        expectSoapException("expected multipart/related",
                () -> CODEC.decode(meta("application/soap+xml; charset=UTF-8"),
                        new ByteArrayInputStream(validWire), SoapAttachmentLimits.defaults()));
        expectSoapException("missing boundary",
                () -> CODEC.decode(meta("multipart/related; type=\"application/xop+xml\""),
                        new ByteArrayInputStream(validWire), SoapAttachmentLimits.defaults()));
        byte[] truncated = Arrays.copyOf(validWire, validWire.length - 12);
        expectSoapException("truncated",
                () -> CODEC.decode(meta(validType), new ByteArrayInputStream(truncated),
                        SoapAttachmentLimits.defaults()));
        expectSoapException("boundary",
                () -> CODEC.decode(meta("multipart/related; boundary=----=WrongBoundary123"),
                        new ByteArrayInputStream(validWire), SoapAttachmentLimits.defaults()));

        String missingRootType = "multipart/related; boundary=" + validBoundary + "; start=\"<nope@soap>\"";
        expectSoapException("missing root",
                () -> CODEC.decode(meta(missingRootType), new ByteArrayInputStream(validWire),
                        SoapAttachmentLimits.defaults()));

        byte[] noCidAttachment = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                Arrays.asList(pattern(10, 1)),
                Arrays.asList(headerBlock("Content-Type: application/octet-stream")));
        expectSoapException("Content-ID",
                () -> CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                        new ByteArrayInputStream(noCidAttachment), SoapAttachmentLimits.defaults()));

        byte[] threeParts = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                Arrays.asList(pattern(10, 1), pattern(10, 2)),
                Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                                "Content-ID: <a@soap>"),
                        headerBlock("Content-Type: application/octet-stream", "Content-ID: <b@soap>")));
        expectSoapException("maxParts", () -> CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                new ByteArrayInputStream(threeParts),
                SoapAttachmentLimits.builder().maxParts(2).build()));
        expectSoapException("maxPartBytes", () -> CODEC.decode(meta(validType),
                new ByteArrayInputStream(validWire),
                SoapAttachmentLimits.builder().maxPartBytes(100).build()));
        expectSoapException("maxTotalBytes", () -> CODEC.decode(meta(validType),
                new ByteArrayInputStream(validWire),
                SoapAttachmentLimits.builder().maxTotalBytes(200).build()));
        expectSoapException("maxRootXmlBytes", () -> CODEC.decode(meta(validType),
                new ByteArrayInputStream(validWire),
                SoapAttachmentLimits.builder().maxRootXmlBytes(10).build()));
        expectSoapException("maxHeaderBytes", () -> CODEC.decode(meta(validType),
                new ByteArrayInputStream(validWire),
                SoapAttachmentLimits.builder().maxHeaderBytes(32).build()));

        byte[] unsupportedCte = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                Arrays.asList(pattern(10, 1)),
                Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                        "Content-ID: <a@soap>", "Content-Transfer-Encoding: quoted-printable")));
        expectSoapException("Content-Transfer-Encoding",
                () -> CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                        new ByteArrayInputStream(unsupportedCte), SoapAttachmentLimits.defaults()));

        byte[] badBase64 = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                Arrays.asList(ascii("@@@@")),
                Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                        "Content-ID: <a@soap>", "Content-Transfer-Encoding: base64")));
        expectSoapException("base64",
                () -> CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                        new ByteArrayInputStream(badBase64), SoapAttachmentLimits.defaults()));
    }

    @Test
    public void boundaryLookingBytesInsideAttachmentDoNotBreakParsing() throws IOException {
        byte[] tricky = ("line1\r\n--" + BOUNDARY + "X\r\nline2\r\n--" + BOUNDARY + "-Y\r\nend")
                .getBytes(StandardCharsets.UTF_8);
        byte[] wire = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                Arrays.asList(tricky),
                Arrays.asList(headerBlock("Content-Type: text/plain", "Content-ID: <tricky@soap>")));
        MimeDecodeResult result = CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, result.getRootXml());
            assertEquals(1, result.getAttachments().size());
            assertArrayEquals(tricky, readAll(result.getAttachments().get(0)));
        } finally {
            result.close();
        }
    }

    @Test
    public void tempFilesCleanedOnCloseAndOnParseFailure() throws IOException {
        String previousTmp = System.getProperty("java.io.tmpdir");
        Path tmpRoot = Files.createTempDirectory("laneB-soap-tmp-");
        try {
            System.setProperty("java.io.tmpdir", tmpRoot.toString());

            byte[] big = pattern(11 * 1024 * 1024, 77);
            byte[] wire = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                    Arrays.asList(big),
                    Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                            "Content-ID: <big@soap>")));
            MimeDecodeResult result = CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                    new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
            assertFalse("large attachment should spill to temp file", tempFiles(tmpRoot).isEmpty());
            SoapAttachment attachment = result.getAttachments().get(0);
            assertArrayEquals(big, readAll(attachment));
            result.close();
            assertTrue("temp files must be deleted after close", tempFiles(tmpRoot).isEmpty());
            try {
                attachment.openStream();
                fail("expected IOException after close");
            } catch (IOException expected) {
                // file-backed StoredBody rejects openStream after close
            }

            byte[] failWire = mime(BOUNDARY, false, ENVELOPE, "text/xml; charset=UTF-8", "root-x",
                    Arrays.asList(big, pattern(4, 1)),
                    Arrays.asList(headerBlock("Content-Type: application/octet-stream",
                                    "Content-ID: <big@soap>"),
                            headerBlock("Content-Type: application/octet-stream")));
            try {
                CODEC.decode(meta("multipart/related; boundary=" + BOUNDARY),
                        new ByteArrayInputStream(failWire), SoapAttachmentLimits.defaults());
                fail("expected SoapException for missing Content-ID");
            } catch (SoapException expected) {
                assertTrue(tempFiles(tmpRoot).isEmpty());
            }

            SoapAttachmentStore store = new SoapAttachmentStore(new BodyStoreContext(4, tmpRoot, 8192));
            StoredBody stored = store.store(new ByteArrayInputStream(pattern(256, 9)));
            assertTrue(stored.isFileBacked());
            assertFalse(tempFiles(tmpRoot).isEmpty());
            stored.close();
            assertTrue(tempFiles(tmpRoot).isEmpty());
        } finally {
            if (previousTmp == null) {
                System.clearProperty("java.io.tmpdir");
            } else {
                System.setProperty("java.io.tmpdir", previousTmp);
            }
            deleteRecursively(tmpRoot);
        }
    }

    private static List<Path> tempFiles(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(p -> p.getFileName().toString().startsWith("tingfeng-http-"))
                    .collect(Collectors.toList());
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> all = paths.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .collect(Collectors.toList());
            for (Path path : all) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void writePart(java.io.ByteArrayOutputStream out, String boundary, String headers,
                                  byte[] body) throws IOException {
        out.write(ascii("--" + boundary + "\r\n" + headers));
        out.write(body);
        out.write(ascii("\r\n"));
    }

    private static byte[] readAll(SoapAttachment attachment) throws IOException {
        InputStream in = attachment.openStream();
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void expectSoapException(String expectedMessagePart, IoRunnable action) {
        try {
            action.run();
            fail("expected SoapException containing: " + expectedMessagePart);
        } catch (SoapException e) {
            assertNull(e.getCause());
            if (expectedMessagePart != null) {
                assertTrue("unexpected exception message: " + e.getMessage(),
                        e.getMessage() != null && e.getMessage().contains(expectedMessagePart));
            }
        } catch (IOException e) {
            fail("expected SoapException but got IOException: " + e.getMessage());
        }
    }
}
