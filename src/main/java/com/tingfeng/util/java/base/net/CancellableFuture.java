package com.tingfeng.util.java.base.net;

import com.tingfeng.util.java.base.net.transport.CancelToken;

import java.util.concurrent.CompletableFuture;

/**
 * 支持取消传播的 CompletableFuture（包内使用）
 *
 * @author huitoukest
 */
final class CancellableFuture<T> extends CompletableFuture<T> {

    private final CancelToken cancelToken;
    private final Runnable onCancel;

    CancellableFuture(CancelToken cancelToken, Runnable onCancel) {
        this.cancelToken = cancelToken;
        this.onCancel = onCancel;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        boolean cancelled = super.cancel(mayInterruptIfRunning);
        if (cancelToken != null) {
            cancelToken.cancel();
        }
        if (cancelled && onCancel != null) {
            onCancel.run();
        }
        return cancelled;
    }
}
