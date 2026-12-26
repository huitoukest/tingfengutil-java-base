package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.MediaType;
import com.tingfeng.util.java.base.net.ResponseMeta;
import com.tingfeng.util.java.base.net.body.BodyStoreContext;
import com.tingfeng.util.java.base.net.body.StoredBody;
import com.tingfeng.util.java.base.net.soap.SoapAttachment;
import com.tingfeng.util.java.base.net.soap.SoapAttachmentLimits;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 默认 MIME/MTOM 编解码实现（Java 8、零第三方依赖，内部 SPI 实现，见 {@link SoapMimeCodec}）。
 *
 * <p>编码输出 {@code multipart/related}（CRLF 分隔、自动生成 boundary 与 Content-ID）：
 * 根部件为首部件，SOAP 1.1 根类型 {@code text/xml; charset=UTF-8}、
 * 1.2 根类型 {@code application/xop+xml; charset=UTF-8; type="application/soap+xml"}，
 * 1.2 且 action 非空时转义并追加 action 参数（拒绝 CR/LF）；外层 {@code start-info} 按版本取
 * {@code text/xml}（1.1）或 {@code application/soap+xml; charset=UTF-8}（1.2）。
 * 通过 {@link SoapMultipartBody} 流式写出：所有附件长度已知且可重复读取、且总长度不溢出时
 * 提供精确 Content-Length 与可重放性，否则 Content-Length 为 -1 交由传输层 chunked。</p>
 *
 * <p>解码按 {@code boundary} 与 {@code start} 参数逐部件流式解析：
 * 通过 {@code start}（规范化 Content-ID）定位根部件，缺省时取首个部件；根 XML 受
 * {@code maxRootXmlBytes} 限制，附件受部件数/头部/单部件/总字节数限制（见
 * {@link SoapAttachmentLimits}），附件内容经 {@link SoapAttachmentStore} 复用
 * {@code net.body.BodyStore} 的内存阈值/临时文件机制，不整体缓冲响应。
 * 成功时临时资源所有权转移给 {@link MimeDecodeResult}；异常路径清理已创建的存储体与附件。</p>
 *
 * <p>实现无实例可变状态、无共享解析器，方法可跨线程调用。</p>
 *
 * @author huitoukest
 */
public final class DefaultSoapMimeCodec implements SoapMimeCodec {

    private static final String XOP_ROOT_TYPE = "application/xop+xml; charset=UTF-8; type=\"application/soap+xml\"";
    private static final String SOAP_11_START_INFO = "text/xml";
    private static final String SOAP_12_START_INFO = "application/soap+xml; charset=UTF-8";

    /**
     * 编码 SOAP 信封与附件为 MIME 请求体；先按限制校验附件数（含根部件）、已知单部件与总长度，
     * 再生成 boundary/Content-ID 与带 start-info 的 Content-Type。
     *
     * @throws SoapException 附件超限、action 含 CR/LF 或头部非法
     * @return 流式请求体与实际 Content-Type（长度/可重放性由 {@link SoapMultipartBody} 决定）
     */
    @Override
    public MimeEncodeResult encode(MimeEncodeRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        SoapVersion version = request.getVersion();
        SoapAttachmentLimits limits = request.getLimits();
        List<SoapAttachment> attachments = request.getAttachments();

        if (attachments.size() > limits.getMaxParts() - 1) {
            throw new SoapException("too many MIME attachments: " + attachments.size()
                    + " (maxParts=" + limits.getMaxParts() + ")");
        }
        long knownTotal = 0L;
        for (SoapAttachment attachment : attachments) {
            long size = attachment.getSize();
            if (size >= 0) {
                if (size > limits.getMaxPartBytes()) {
                    throw new SoapException("attachment exceeds maxPartBytes: " + size
                            + " > " + limits.getMaxPartBytes());
                }
                knownTotal += size;
                if (knownTotal > limits.getMaxTotalBytes()) {
                    throw new SoapException("attachments exceed maxTotalBytes: " + limits.getMaxTotalBytes());
                }
            }
        }

        String boundary = MimeMultipartWriter.generateBoundary();
        String rootId = MimeMultipartWriter.generateRootId();
        String rootContentType = version.isSoap11()
                ? "text/xml; charset=UTF-8" : rootContentType12(request.getAction());
        String startInfo = version.isSoap11() ? SOAP_11_START_INFO : SOAP_12_START_INFO;

        MimeMultipartWriter writer = new MimeMultipartWriter(boundary, rootContentType, rootId,
                request.getEnvelopeXml(), attachments);
        String contentType = writer.getContentType() + "; start-info=\"" + startInfo + "\"";
        return new MimeEncodeResult(new SoapMultipartBody(writer, contentType, request.getProgressListener()),
                contentType);
    }

    /**
     * 流式解码 {@code multipart/related} 响应：按 {@code start} 解析根 SOAP XML 字节并按
     * {@code Content-ID} 注册附件；未知/重复根或重复附件 ID 均报错；解码流受
     * {@link MimeMultipartReader} 的部件数/头部/单部件/总字节限制与根 XML 上限约束。
     *
     * <p>返回值持有临时资源所有权（调用方必须关闭）；若解码失败则在此方法内清理已分配资源。
     * 源流 {@code body} 不由本方法关闭。</p>
     *
     * @param meta   HTTP 响应元信息（需含 multipart/related Content-Type 与 boundary）
     * @param body   响应体输入流
     * @param limits 限制配置，null 时取 {@link SoapAttachmentLimits#defaults()}
     * @throws SoapException Content-Type/边界/根部件/限制/CTE 非法时抛出
     * @throws IOException  底层流读取或附件落盘失败
     */
    @Override
    public MimeDecodeResult decode(ResponseMeta meta, InputStream body, final SoapAttachmentLimits limits)
            throws IOException {
        if (meta == null) {
            throw new SoapException("missing ResponseMeta");
        }
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        final SoapAttachmentLimits effectiveLimits =
                limits == null ? SoapAttachmentLimits.defaults() : limits;
        MediaType mediaType = meta.getMediaType();
        if (mediaType == null || !"multipart".equals(mediaType.getType())
                || !"related".equals(mediaType.getSubtype())) {
            throw new SoapException("expected multipart/related Content-Type");
        }
        String boundary = mediaType.getParameter("boundary");
        if (boundary == null || boundary.trim().length() == 0) {
            throw new SoapException("missing boundary in multipart/related Content-Type");
        }
        final String startId = SoapAttachment.normalizeContentId(mediaType.getParameter("start"));

        long memoryThreshold = Math.min(effectiveLimits.getMaxPartBytes(),
                BodyStoreContext.DEFAULT_MAX_MEMORY_SIZE);
        SoapAttachmentStore store = new SoapAttachmentStore(new BodyStoreContext(memoryThreshold, null,
                BodyStoreContext.DEFAULT_IO_BUFFER_SIZE));

        final List<SoapAttachment> attachments = new ArrayList<SoapAttachment>();
        final List<Closeable> resources = new ArrayList<Closeable>();
        final Set<String> seenIds = new HashSet<String>();
        final byte[][] rootXml = new byte[1][];
        final int[] partIndex = new int[1];

        try {
            MimeMultipartReader.read(body, boundary.trim(), effectiveLimits,
                    new MimeMultipartReader.PartCallback() {
                @Override
                public void onPart(MimeMultipartReader.PartHeaders headers, InputStream partBody)
                        throws IOException {
                    int index = partIndex[0]++;
                    String cid = SoapAttachment.normalizeContentId(headers.get("Content-ID"));
                    boolean isRoot = startId == null ? index == 0 : startId.equals(cid);
                    if (isRoot) {
                        if (rootXml[0] != null) {
                            throw new SoapException("duplicate root part in multipart/related");
                        }
                        rootXml[0] = readRootXml(partBody, effectiveLimits.getMaxRootXmlBytes());
                        return;
                    }
                    if (cid == null) {
                        throw new SoapException("missing Content-ID on MIME attachment part");
                    }
                    if (!seenIds.add(cid)) {
                        throw new SoapException("duplicate attachment Content-ID: " + cid);
                    }
                    String contentType = headers.get("Content-Type");
                    if (contentType == null || contentType.trim().length() == 0) {
                        contentType = SoapAttachment.DEFAULT_CONTENT_TYPE;
                    }
                    String fileName = headers.getFilename();
                    StoredBody stored = store.store(partBody);
                    resources.add(stored);
                    attachments.add(SoapAttachment.fromStoredBody(cid, contentType, fileName, stored));
                }
            });
            if (rootXml[0] == null) {
                throw new SoapException("missing root part in multipart/related"
                        + (startId == null ? "" : ": start=" + startId));
            }
            return new MimeDecodeResult(rootXml[0], attachments, resources);
        } catch (IOException | RuntimeException e) {
            for (Closeable resource : resources) {
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // best effort cleanup
                }
            }
            for (SoapAttachment attachment : attachments) {
                attachment.close();
            }
            throw e;
        }
    }

    // SOAP 1.2 根部件类型按 action 追加参数；拒绝 CR/LF 防头部注入，转义引号与反斜杠
    private static String rootContentType12(String action) {
        if (action == null || action.length() == 0) {
            return XOP_ROOT_TYPE;
        }
        if (action.indexOf('\r') >= 0 || action.indexOf('\n') >= 0) {
            throw new SoapException("SOAP action must not contain CR/LF");
        }
        StringBuilder sb = new StringBuilder(XOP_ROOT_TYPE.length() + action.length() + 12);
        sb.append(XOP_ROOT_TYPE).append("; action=\"");
        for (int i = 0; i < action.length(); i++) {
            char c = action.charAt(i);
            if (c == '\\' || c == '"') {
                sb.append('\\');
            }
            sb.append(c);
        }
        sb.append('"');
        return sb.toString();
    }

    // 根 XML 单独受 maxRootXmlBytes 约束；逐块读取并即时校验，避免无界缓冲
    private static byte[] readRootXml(InputStream in, long maxRootXmlBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (read == 0) {
                continue;
            }
            if (out.size() + read > maxRootXmlBytes) {
                throw new SoapException("root XML exceeds maxRootXmlBytes: " + maxRootXmlBytes);
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
