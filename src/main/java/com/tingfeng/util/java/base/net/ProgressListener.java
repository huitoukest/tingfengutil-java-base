package com.tingfeng.util.java.base.net;

/**
 * 传输进度回调
 *
 * @author huitoukest
 */
@FunctionalInterface
public interface ProgressListener {

    /**
     * @param transferred 已传输字节数
     * @param total       总字节数，未知为 -1
     */
    void onProgress(long transferred, long total);
}
