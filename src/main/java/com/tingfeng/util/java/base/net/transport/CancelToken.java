package com.tingfeng.util.java.base.net.transport;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;

/**
 * 可取消调用令牌（线程安全）
 *
 * 传输层注册取消监听以关闭连接/响应流；取消幂等，取消后再注册监听会立即执行。
 *
 * @author huitoukest
 */
public final class CancelToken {

    private boolean cancelled;
    private final List<Runnable> listeners = new ArrayList<Runnable>();

    public synchronized boolean isCancelled() {
        return cancelled;
    }

    /**
     * 取消调用：执行并清空已注册监听
     */
    public void cancel() {
        final List<Runnable> toRun;
        synchronized (this) {
            if (cancelled) {
                return;
            }
            cancelled = true;
            toRun = new ArrayList<Runnable>(listeners);
            listeners.clear();
        }
        for (Runnable listener : toRun) {
            try {
                listener.run();
            } catch (Throwable ignored) {
                // best effort
            }
        }
    }

    /**
     * 注册取消监听；返回的注册句柄可在资源关闭时移除监听避免残留
     */
    public Registration onCancel(Runnable listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        boolean runNow;
        synchronized (this) {
            runNow = cancelled;
            if (!runNow) {
                listeners.add(listener);
            }
        }
        if (runNow) {
            try {
                listener.run();
            } catch (Throwable ignored) {
                // best effort
            }
        }
        return new Registration(this, listener);
    }

    public static final class Registration implements Closeable {

        private final CancelToken token;
        private final Runnable listener;
        private boolean closed;

        private Registration(CancelToken token, Runnable listener) {
            this.token = token;
            this.listener = listener;
        }

        @Override
        public void close() {
            synchronized (token) {
                if (closed) {
                    return;
                }
                closed = true;
                token.listeners.remove(listener);
            }
        }
    }
}
