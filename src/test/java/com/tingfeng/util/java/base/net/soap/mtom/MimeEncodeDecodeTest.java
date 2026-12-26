package com.tingfeng.util.java.base.net.soap.mtom;

import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.RequestBody;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.impl.MimeDecodeResult;
import com.tingfeng.util.java.base.net.soap.impl.MimeEncodeResult;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.CODEC;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.ENVELOPE;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.encode;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.meta;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.pattern;
import static com.tingfeng.util.java.base.net.soap.mtom.MtomTestSupport.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * MTOM 编码/解码往返、Content-Length、进度、MIME 头与限制测试。
 */
public class MimeEncodeDecodeTest {

    @Test
    public void roundTripWithMultipleAttachmentSources() throws IOException {
        byte[] bytesData = pattern(1024, 1);
        byte[] fileData = pattern(2048, 7);
        byte[] pathData = pattern(4096, 13);
        byte[] streamData = pattern(512, 19);
        Path tempFile = Files.createTempFile("laneB-mtom-", ".bin");
        Path tempPath = Files.createTempFile("laneB-mtom-path-", ".png");
        try {
            Files.write(tempFile, fileData);
            Files.write(tempPath, pathData);

            List<SoapAttachment> attachments = Arrays.asList(
                    SoapAttachment.fromBytes("att-bytes@soap", "text/plain", bytesData)
                            .withFileName("hello.txt"),
                    SoapAttachment.fromFile("att-file@soap", "application/octet-stream", tempFile.toFile()),
                    SoapAttachment.fromPath(tempPath, "image/png").withContentId("att-path@soap"),
                    SoapAttachment.fromStream(new ByteArrayInputStream(streamData), streamData.length,
                            "application/pdf").withContentId("att-stream@soap"));

            MtomTestSupport.ProgressRecorder progress = new MtomTestSupport.ProgressRecorder();
            MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_2, "urn:upload",
                    attachments, SoapAttachmentLimits.defaults(), progress);
            RequestBody body = encoded.getBody();
            byte[] wire = write(body);

            assertEquals(encoded.getContentType(), body.getContentType());
            assertEquals("one-shot stream attachment makes body chunked", -1L, body.getContentLength());
            assertFalse(body.isRepeatable());
            progress.assertMonotonic(wire.length, -1L);

            MimeDecodeResult decoded = CODEC.decode(meta(encoded.getContentType()),
                    new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
            try {
                assertArrayEquals(ENVELOPE, decoded.getRootXml());
                assertEquals(4, decoded.getAttachments().size());
                assertAttachment(decoded, 0, "att-bytes@soap", "text/plain", "hello.txt", bytesData);
                assertAttachment(decoded, 1, "att-file@soap", "application/octet-stream",
                        tempFile.getFileName().toString(), fileData);
                assertAttachment(decoded, 2, "att-path@soap", "image/png",
                        tempPath.getFileName().toString(), pathData);
                assertAttachment(decoded, 3, "att-stream@soap", "application/pdf", null, streamData);
            } finally {
                decoded.close();
            }
        } finally {
            Files.deleteIfExists(tempFile);
            Files.deleteIfExists(tempPath);
        }
    }

    @Test
    public void fixedLengthForAllRepeatableSources() throws IOException {
        byte[] bytesData = pattern(1024, 1);
        byte[] fileData = pattern(2048, 7);
        byte[] pathData = pattern(4096, 13);
        Path tempFile = Files.createTempFile("laneB-mtom-fixed-", ".bin");
        Path tempPath = Files.createTempFile("laneB-mtom-fixed-path-", ".png");
        try {
            Files.write(tempFile, fileData);
            Files.write(tempPath, pathData);
            List<SoapAttachment> attachments = Arrays.asList(
                    SoapAttachment.fromBytes("att-bytes@soap", "text/plain", bytesData)
                            .withFileName("hello.txt"),
                    SoapAttachment.fromFile("att-file@soap", "application/octet-stream", tempFile.toFile()),
                    SoapAttachment.fromPath(tempPath, "image/png").withContentId("att-path@soap"));
            MtomTestSupport.ProgressRecorder progress = new MtomTestSupport.ProgressRecorder();
            MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_2, "urn:fixed",
                    attachments, SoapAttachmentLimits.defaults(), progress);
            byte[] wire = write(encoded.getBody());
            assertEquals("Content-Length must equal actual written bytes",
                    wire.length, encoded.getBody().getContentLength());
            assertTrue(encoded.getBody().isRepeatable());
            progress.assertMonotonic(wire.length, wire.length);
            assertArrayEquals("repeatable body writes identical bytes", wire, write(encoded.getBody()));

            MimeDecodeResult decoded = CODEC.decode(meta(encoded.getContentType()),
                    new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
            try {
                assertArrayEquals(ENVELOPE, decoded.getRootXml());
                assertEquals(3, decoded.getAttachments().size());
                assertAttachment(decoded, 0, "att-bytes@soap", "text/plain", "hello.txt", bytesData);
                assertAttachment(decoded, 1, "att-file@soap", "application/octet-stream",
                        tempFile.getFileName().toString(), fileData);
                assertAttachment(decoded, 2, "att-path@soap", "image/png",
                        tempPath.getFileName().toString(), pathData);
            } finally {
                decoded.close();
            }
        } finally {
            Files.deleteIfExists(tempFile);
            Files.deleteIfExists(tempPath);
        }
    }

    @Test
    public void unknownLengthStreamUsesChunkedAndStillWritesCorrectly() throws IOException {
        byte[] data = pattern(3000, 23);
        List<SoapAttachment> attachments = Arrays.asList(
                SoapAttachment.fromBytes("att-known@soap", "text/plain", "abc".getBytes(StandardCharsets.UTF_8)),
                SoapAttachment.fromStream(new ByteArrayInputStream(data), -1L, "application/octet-stream")
                        .withContentId("att-unknown@soap"));
        MtomTestSupport.ProgressRecorder progress = new MtomTestSupport.ProgressRecorder();
        MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_2, null,
                attachments, SoapAttachmentLimits.defaults(), progress);
        RequestBody body = encoded.getBody();
        assertEquals(-1L, body.getContentLength());
        assertFalse(body.isRepeatable());

        byte[] wire = write(body);
        progress.assertMonotonic(wire.length, -1L);
        MimeDecodeResult decoded = CODEC.decode(meta(encoded.getContentType()),
                new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, decoded.getRootXml());
            assertEquals(2, decoded.getAttachments().size());
            assertAttachment(decoded, 1, "att-unknown@soap", "application/octet-stream", null, data);
        } finally {
            decoded.close();
        }
    }

    @Test
    public void knownLengthOneShotStreamIsNotRepeatableAndUnknownLength() throws IOException {
        byte[] data = pattern(777, 3);
        List<SoapAttachment> attachments = Arrays.asList(
                SoapAttachment.fromStream(new ByteArrayInputStream(data), data.length, "application/octet-stream")
                        .withContentId("att-oneshot@soap"));
        MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_2, null,
                attachments, SoapAttachmentLimits.defaults(), null);
        assertEquals(-1L, encoded.getBody().getContentLength());
        assertFalse(encoded.getBody().isRepeatable());
        byte[] wire = write(encoded.getBody());
        MimeDecodeResult decoded = CODEC.decode(meta(encoded.getContentType()),
                new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(data, readAll(decoded.getAttachments().get(0)));
        } finally {
            decoded.close();
        }
    }

    @Test
    public void mimeHeadersSoap12AndSoap11() throws IOException {
        String action = "urn:do\"It\\Now";
        MimeEncodeResult soap12 = encode(ENVELOPE, SoapVersion.SOAP_1_2, action,
                Arrays.asList(SoapAttachment.fromBytes("cid-1", "text/plain", "x".getBytes(StandardCharsets.UTF_8))
                        .withFileName("a\"b.txt")),
                SoapAttachmentLimits.defaults(), null);
        String type12 = soap12.getContentType();
        assertTrue(type12.startsWith("multipart/related;"));
        MediaType mt12 = MediaType.parse(type12);
        assertEquals("application/xop+xml", mt12.getParameter("type"));
        assertEquals("application/soap+xml; charset=UTF-8", mt12.getParameter("start-info"));
        String boundary = mt12.getParameter("boundary");
        assertNotNull(boundary);
        assertTrue(boundary.startsWith("----=SoapBoundary"));
        String start = mt12.getParameter("start");
        assertNotNull(start);
        String rootId = SoapAttachment.normalizeContentId(start);
        assertTrue(start.startsWith("<") && start.endsWith(">"));

        byte[] wire = write(soap12.getBody());
        String headerText = new String(wire, 0, Math.min(wire.length, 600), StandardCharsets.UTF_8);
        assertTrue(headerText.startsWith("--" + boundary + "\r\n"));
        assertTrue(headerText.contains("Content-ID: <" + rootId + ">\r\n"));
        assertTrue(headerText.contains("Content-Transfer-Encoding: binary\r\n"));
        assertTrue(headerText.contains("application/xop+xml; charset=UTF-8; type=\"application/soap+xml\"; action=\""
                + "urn:do\\\"It\\\\Now\""));
        assertTrue(headerText.contains("Content-Disposition: attachment; filename=\"a\\\"b.txt\"\r\n"));

        MimeDecodeResult decoded12 = CODEC.decode(meta(type12), new ByteArrayInputStream(wire),
                SoapAttachmentLimits.defaults());
        try {
            assertArrayEquals(ENVELOPE, decoded12.getRootXml());
            assertEquals("a\"b.txt", decoded12.getAttachments().get(0).getFileName());
        } finally {
            decoded12.close();
        }

        MimeEncodeResult soap11 = encode(ENVELOPE, SoapVersion.SOAP_1_1, action,
                Arrays.asList(SoapAttachment.fromBytes("cid-11", "text/plain", "y".getBytes(StandardCharsets.UTF_8))),
                SoapAttachmentLimits.defaults(), null);
        MediaType mt11 = MediaType.parse(soap11.getContentType());
        assertEquals("text/xml", mt11.getParameter("start-info"));
        byte[] wire11Bytes = write(soap11.getBody());
        String wire11 = new String(wire11Bytes, 0, Math.min(wire11Bytes.length, 600), StandardCharsets.UTF_8);
        assertTrue(wire11.contains("Content-Type: text/xml; charset=UTF-8\r\n"));
        assertFalse(wire11.contains("action="));
    }

    @Test
    public void actionWithCrLfIsRejected() {
        try {
            encode(ENVELOPE, SoapVersion.SOAP_1_2, "bad\r\naction",
                    Arrays.asList(SoapAttachment.fromBytes("cid-1", "text/plain", new byte[]{1})),
                    SoapAttachmentLimits.defaults(), null);
            fail("expected SoapException");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("CR/LF"));
        }
    }

    @Test
    public void encodeLimitValidation() {
        List<SoapAttachment> three = Arrays.asList(
                SoapAttachment.fromBytes("a", "text/plain", new byte[10]),
                SoapAttachment.fromBytes("b", "text/plain", new byte[10]),
                SoapAttachment.fromBytes("c", "text/plain", new byte[10]));
        try {
            encode(ENVELOPE, SoapVersion.SOAP_1_2, null, three,
                    SoapAttachmentLimits.builder().maxParts(3).build(), null);
            fail("expected maxParts violation");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("too many"));
        }
        try {
            encode(ENVELOPE, SoapVersion.SOAP_1_2, null, three,
                    SoapAttachmentLimits.builder().maxPartBytes(9).build(), null);
            fail("expected maxPartBytes violation");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("maxPartBytes"));
        }
        try {
            encode(ENVELOPE, SoapVersion.SOAP_1_2, null, three,
                    SoapAttachmentLimits.builder().maxTotalBytes(25).build(), null);
            fail("expected maxTotalBytes violation");
        } catch (SoapException expected) {
            assertTrue(expected.getMessage().contains("maxTotalBytes"));
        }
    }

    @Test
    public void largeFileAttachmentStreamsWithExactContentLength() throws IOException {
        Path tempFile = Files.createTempFile("laneB-mtom-large-", ".bin");
        try {
            byte[] big = pattern(6 * 1024 * 1024, 41);
            Files.write(tempFile, big);
            List<SoapAttachment> attachments = Arrays.asList(
                    SoapAttachment.fromFile("att-large@soap", "application/octet-stream", tempFile.toFile()));
            MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_2, "urn:large",
                    attachments, SoapAttachmentLimits.defaults(), null);
            byte[] wire = write(encoded.getBody());
            assertEquals(wire.length, encoded.getBody().getContentLength());
            assertTrue(encoded.getBody().isRepeatable());
            MimeDecodeResult decoded = CODEC.decode(meta(encoded.getContentType()),
                    new ByteArrayInputStream(wire), SoapAttachmentLimits.defaults());
            try {
                assertArrayEquals(ENVELOPE, decoded.getRootXml());
                assertEquals(1, decoded.getAttachments().size());
                assertArrayEquals(big, readAll(decoded.getAttachments().get(0)));
            } finally {
                decoded.close();
            }
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    public void extractBoundaryFromWireMatchesContentType() throws IOException {
        MimeEncodeResult encoded = encode(ENVELOPE, SoapVersion.SOAP_1_1, null,
                new ArrayList<SoapAttachment>(), SoapAttachmentLimits.defaults(), null);
        byte[] wire = write(encoded.getBody());
        String boundary = MediaType.parse(encoded.getContentType()).getParameter("boundary");
        String firstLine = new String(wire, 0, wire.length, StandardCharsets.UTF_8).split("\r\n", 2)[0];
        assertEquals("--" + boundary, firstLine);
        assertTrue(new String(wire, StandardCharsets.UTF_8).endsWith("--" + boundary + "--\r\n"));
    }

    private static void assertAttachment(MimeDecodeResult result, int index, String cid,
                                         String contentType, String fileName, byte[] expected)
            throws IOException {
        SoapAttachment attachment = result.getAttachments().get(index);
        assertEquals(cid, attachment.getContentId());
        assertEquals(contentType, attachment.getContentType());
        assertEquals(fileName, attachment.getFileName());
        assertEquals(expected.length, attachment.getSize());
        assertArrayEquals(expected, readAll(attachment));
    }

    private static byte[] readAll(SoapAttachment attachment) throws IOException {
        InputStream in = attachment.openStream();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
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
}
