package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.body.BodyStore;
import com.tingfeng.util.java.base.net.body.BodyStoreContext;
import com.tingfeng.util.java.base.net.body.DefaultBodyStore;
import com.tingfeng.util.java.base.net.body.StoredBody;

import java.io.IOException;
import java.io.InputStream;

/**
 * SOAP 附件存储：复用 {@code net.body.BodyStore}/{@code DefaultBodyStore} 的内存阈值与临时文件机制。
 *
 * <p>小于阈值的附件驻留内存，超过阈值自动溢写系统临时目录（由 {@link BodyStoreContext} 配置），
 * 使大附件的解析与后续读取保持有界堆占用；传入源流须已限定在当前 MIME 部件边界内，
 * 本存储读到该流 EOF 为止且不关闭源流。</p>
 *
 * <p>所有权：成功返回的 {@link StoredBody} 必须由其持有者（如 {@code MimeDecodeResult} /
 * {@code SoapAttachment}）关闭以删除临时文件；读取或落盘失败时底层存储实现负责清理已创建的临时文件。
 * 本类仅持有不可变配置并委托共享的无状态 {@code DefaultBodyStore.INSTANCE}，可跨线程使用。</p>
 *
 * @author huitoukest
 */
public final class SoapAttachmentStore {

    private final BodyStore bodyStore;
    private final BodyStoreContext context;

    /**
     * 使用默认上下文（10MiB 内存阈值、系统临时目录、8KB IO 缓冲）。
     */
    public SoapAttachmentStore() {
        this(DefaultBodyStore.INSTANCE, new BodyStoreContext());
    }

    /**
     * 使用指定存储上下文。
     *
     * @param context 存储上下文，不可为 null
     */
    public SoapAttachmentStore(BodyStoreContext context) {
        this(DefaultBodyStore.INSTANCE, context);
    }

    /**
     * 使用指定存储实现与上下文（便于替换/测试）。
     *
     * @param bodyStore 存储实现
     * @param context   存储上下文
     */
    public SoapAttachmentStore(BodyStore bodyStore, BodyStoreContext context) {
        if (bodyStore == null) {
            throw new IllegalArgumentException("bodyStore must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        this.bodyStore = bodyStore;
        this.context = context;
    }

    /** @return 当前存储上下文（内存阈值、临时目录、IO 缓冲大小） */
    public BodyStoreContext getContext() {
        return context;
    }

    /**
     * 将限定在单一 MIME 部件内的字节流缓冲为 {@link StoredBody}。
     *
     * @param boundedSource 已限定的附件内容流（不由本方法关闭）
     * @return 内存或临时文件形式的存储体，由调用方关闭
     * @throws IOException 读取或落盘失败
     */
    public StoredBody store(InputStream boundedSource) throws IOException {
        return bodyStore.store(boundedSource, context);
    }
}
