package com.tingfeng.util.java.base.pool;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 池的抽象基类，提供与并发状态机无关的通用回调封装能力。
 *
 * <p>acquire/release 等核心状态机由具体实现负责，本类不持有锁也不管理成员状态。</p>
 *
 * @param <T> 池成员类型
 * @author huitoukest
 */
public abstract class AbstractPool<T> implements Pool<T> {

    @Override
    public <R> R run(Function<? super T, ? extends R> action) {
        Objects.requireNonNull(action, "action");
        T member = acquire();
        try {
            return action.apply(member);
        } finally {
            release(member);
        }
    }

    @Override
    public void accept(Consumer<? super T> action) {
        Objects.requireNonNull(action, "action");
        T member = acquire();
        try {
            action.accept(member);
        } finally {
            release(member);
        }
    }

    @Override
    public void close() {
        shutdown();
        boolean interrupted = false;
        try {
            while (!isTerminated()) {
                try {
                    awaitTermination(1L, TimeUnit.DAYS);
                } catch (InterruptedException e) {
                    if (!interrupted) {
                        shutdownNow();
                        interrupted = true;
                    }
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
