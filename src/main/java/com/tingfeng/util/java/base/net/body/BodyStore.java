package com.tingfeng.util.java.base.net.body;

import java.io.IOException;
import java.io.InputStream;

/**
 * 响应体存储策略：将字节流缓冲为内存或临时文件形式的 {@link StoredBody}。
 *
 * <p>契约：从 {@code source} 读取直到 EOF，不负责关闭 {@code source}（由调用方关闭）；
 * 不得将超过 {@link BodyStoreContext#getMaxMemorySize()} 的数据整包读入内存；
 * 读取或写文件异常时必须清理已创建的临时文件后重新抛出 IOException，不吞异常。</p>
 *
 * @author huitoukest
 */
public interface BodyStore {

    /**
     * 缓冲输入流直到 EOF。
     *
     * @param source  源字节流，不由本方法关闭
     * @param context 存储上下文
     * @return 内存或文件形式的已存储响应体，由调用方在关闭读取流后调用 {@link StoredBody#close()}
     * @throws IOException 读取源流或创建/写入临时文件失败时抛出
     */
    StoredBody store(InputStream source, BodyStoreContext context) throws IOException;
}
