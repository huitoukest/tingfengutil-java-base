package com.tingfeng.util.java.base.concurrent;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 每秒的频率控制类，非阻塞设计
 */
public abstract class BaseFrequencyHelper {

    /**
     * 单个秒窗口：切换秒时整体替换引用，避免同秒内多计数器竞争与 synchronized 双检锁
     */
    private static final class Window {
        final long second;
        final AtomicLong count = new AtomicLong(0);

        Window(long second) {
            this.second = second;
        }
    }

    private final AtomicReference<Window> windowRef =
            new AtomicReference<>(new Window(System.currentTimeMillis() / 1000L));

    /**
     * 每秒的最大访问次数
     */
    private final int secondMaxCount;

    public BaseFrequencyHelper() {
        this.secondMaxCount = Integer.MAX_VALUE;
    }

    public BaseFrequencyHelper(int secondMaxCount) {
        this.secondMaxCount = secondMaxCount;
    }

    /**
     * 获取指定秒对应的窗口，必要时通过 CAS 替换旧窗口（最多重试一次以避免并发下重复分配）。
     */
    private Window currentWindow(long nowSecond) {
        Window window = windowRef.get();
        if (window.second != nowSecond) {
            Window candidate = new Window(nowSecond);
            if (windowRef.compareAndSet(window, candidate)) {
                return candidate;
            }
            window = windowRef.get();
            if (window.second != nowSecond) {
                candidate = new Window(nowSecond);
                if (windowRef.compareAndSet(window, candidate)) {
                    return candidate;
                }
                window = windowRef.get();
            }
        }
        return window;
    }

    /**
     * 检查频率是否超出限制。
     *
     * 此方法为非阻塞设计，仅返回布尔值表示当前是否超出频率限制。
     * 如果需要阻塞等待直到频率限制解除，请使用 {@link #waitIfRateLimited()}。
     *
     * @return true 表示超出频率限制，调用方应适当暂停；false 表示未超出，可继续执行
     */
    public boolean isRateLimited() {
        long nowSecond = System.currentTimeMillis() / 1000L;
        Window window = currentWindow(nowSecond);
        long count = window.count.incrementAndGet();
        if (secondMaxCount < 0) {
            return false; // 无限制
        }
        return count > secondMaxCount;
    }

    /**
     * 获取超出最大次数后的休眠时间。
     *
     * 此方法不应阻塞线程，仅返回休眠毫秒数；阻塞行为由 {@link #waitIfRateLimited()} 处理。
     *
     * @param incrementalCount 当前秒内的访问次数
     * @param secondMaxCount 每秒的最大访问次数
     * @return 休眠时间，单位毫秒
     */
    public abstract long getSleepTimeWhileOverMaxCount(int incrementalCount, int secondMaxCount);

    private int currentCount() {
        return (int) currentWindow(System.currentTimeMillis() / 1000L).count.get();
    }

    /**
     * 阻塞等待直到速率限制解除。
     *
     * 当 {@link #isRateLimited()} 返回 true 时，调用 {@link #getSleepTimeWhileOverMaxCount(int, int)}
     * 获取等待时长并执行 {@link Thread#sleep(long)}，循环直到速率限制解除。
     * 如果返回的休眠时间小于等于 0，将默认使用 1 毫秒以防止 CPU 空转。
     *
     * @throws InterruptedException 如果当前线程被中断，恢复中断标志后抛出
     */
    public void waitIfRateLimited() throws InterruptedException {
        while (isRateLimited()) {
            long sleepTime = getSleepTimeWhileOverMaxCount(currentCount(), secondMaxCount);
            if (sleepTime <= 0) {
                sleepTime = 1; // 防止 CPU 忙等
            }
            try {
                Thread.sleep(sleepTime);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // 恢复中断标志
                throw e;
            }
        }
    }
}
