package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapAttachment;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * MTOM 解码结果（内部跨泳道 DTO，由 {@link SoapMimeCodec#decode} 返回）。
 *
 * <p>持有根 SOAP XML 字节、按 Content-ID 索引的附件列表，以及 {@code net.body.StoredBody}
 * 等临时资源清理句柄；{@link #close()} 幂等，负责释放全部附件与临时文件。
 * 调用方必须在消费完毕后关闭本对象，以完成临时资源清理；附件列表与资源列表仅内部拷贝，
 * 不共享可变解析状态。</p>
 *
 * @author huitoukest
 */
public final class MimeDecodeResult implements Closeable {

    private final byte[] rootXml;
    private final List<SoapAttachment> attachments;
    private final List<Closeable> resources;
    private volatile boolean closed;

    /**
     * @param rootXml     根部件 SOAP XML 字节（受 maxRootXmlBytes 约束）
     * @param attachments 已按 start/Content-ID 解析的附件列表
     * @param resources   附件对应的底层可关闭临时资源（所有权转移至本对象）
     */
    public MimeDecodeResult(byte[] rootXml, List<SoapAttachment> attachments, List<Closeable> resources) {
        this.rootXml = rootXml == null ? new byte[0] : rootXml;
        this.attachments = attachments == null
                ? Collections.<SoapAttachment>emptyList()
                : Collections.unmodifiableList(new ArrayList<SoapAttachment>(attachments));
        this.resources = resources == null
                ? new ArrayList<Closeable>() : new ArrayList<Closeable>(resources);
    }

    /** @return 根部件 SOAP XML 字节 */
    public byte[] getRootXml() {
        return rootXml;
    }

    /** @return 只读附件列表（以规范化 Content-ID 标识） */
    public List<SoapAttachment> getAttachments() {
        return attachments;
    }

    /** @return 内部临时资源句柄列表，供所有权移交/清理 */
    public List<Closeable> getResources() {
        return resources;
    }

    /**
     * 幂等关闭：先关闭全部附件，再按逆序尽力关闭底层存储资源并清空句柄列表（删除临时文件）。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (SoapAttachment attachment : attachments) {
            attachment.close();
        }
        for (int i = resources.size() - 1; i >= 0; i--) {
            try {
                resources.get(i).close();
            } catch (Exception ignored) {
                // best effort
            }
        }
        resources.clear();
    }
}
