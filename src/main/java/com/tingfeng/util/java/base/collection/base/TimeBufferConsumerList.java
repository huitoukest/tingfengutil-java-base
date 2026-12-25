package com.tingfeng.util.java.base.collection.base;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 线程安全，基于时间和缓冲区触发消费的 List
 *
 * <p>add 路径使用线程本地缓冲（Slot）避免全局锁竞争；缓冲达到 batchSize 时将完整批次放入
 * {@link ConcurrentLinkedQueue}，由 consumerIfMatch 或后台检查线程统一消费。超过 maxHoldMs
 * 时 consumerIfMatch 会把各线程本地缓冲中的残余元素一并转入批次队列并消费。</p>
 *
 * @param <T> 元素类型
 */
public class TimeBufferConsumerList<T> extends BaseTimeBufferConsumerCollection<T> {

    private static final class Slot<E> {
        final List<E> items = new ArrayList<E>();
    }

    private final int batchSize;
    private final Consumer<List<T>> consumer;
    private final int maxHoldMs;
    /**
     * 是否在添加时检查,且在检查符合当前条件时触发消费逻辑
     */
    private final boolean consumerIfMatchWhenAdd;

    private final ConcurrentLinkedQueue<List<T>> batches = new ConcurrentLinkedQueue<List<T>>();
    private final CopyOnWriteArrayList<Slot<T>> slots = new CopyOnWriteArrayList<Slot<T>>();
    private final ThreadLocal<Slot<T>> localSlot = new ThreadLocal<Slot<T>>() {
        @Override
        protected Slot<T> initialValue() {
            Slot<T> slot = new Slot<T>();
            slots.add(slot);
            return slot;
        }
    };
    private volatile long lastConsumerTime = System.currentTimeMillis();
    private volatile boolean initialized;

    /**
     * if the add elements size >= batchSize, or maxHoldMs milliseconds elapsed and 0 <= elements size ;
     * then call the consumerIfMatch, to invoke to consumer elements
     * @param checkInterval
     * @param batchSize must less than maxIntValue / 2;
     * @param maxHoldMs
     * @param consumerIfMatchWhenAdd 是否在添加时检查,且在检查符合当前条件时触发消费逻辑
     * @param consumer
     */
    public TimeBufferConsumerList(int checkInterval,int batchSize, int maxHoldMs, boolean consumerIfMatchWhenAdd,Consumer<List<T>> consumer) {
        super(checkInterval);
        if(checkInterval >= maxHoldMs){
           throw new IllegalArgumentException("checkInterval must be less than maxHoldMs");
        }
        this.batchSize = batchSize;
        this.maxHoldMs = maxHoldMs;
        this.consumer = consumer;
        this.consumerIfMatchWhenAdd = consumerIfMatchWhenAdd;
        this.initialized = true;
    }
    /**
     * if the add elements size >= batchSize, or maxHoldMs milliseconds elapsed and 0 <= elements size ;
     * then call the consumerIfMatch, to invoke to consumer elements
     * @param checkInterval
     * @param batchSize must less than maxIntValue / 2;
     * @param maxHoldMs
     * @param consumer
     */
    public TimeBufferConsumerList(int checkInterval,int batchSize, int maxHoldMs,Consumer<List<T>> consumer) {
        this(checkInterval,batchSize,maxHoldMs,false,consumer);
    }

    public TimeBufferConsumerList(int batchSize, Consumer<List<T>> consumer) {
        this(batchSize, 128,5, consumer);
    }

    @Override
    public void add(T t) {
        Slot<T> slot = localSlot.get();
        synchronized (slot) {
            slot.items.add(t);
            if (slot.items.size() >= batchSize) {
                batches.add(new ArrayList<T>(slot.items));
                slot.items.clear();
            }
        }
        if (consumerIfMatchWhenAdd) {
            consumerIfMatch();
        }
    }

    @Override
    public void consumerIfMatch() {
        if (!initialized) {
            return;
        }
        boolean timeMatch = System.currentTimeMillis() - lastConsumerTime >= maxHoldMs;
        if (timeMatch) {
            for (Slot<T> slot : slots) {
                synchronized (slot) {
                    if (!slot.items.isEmpty()) {
                        batches.add(new ArrayList<T>(slot.items));
                        slot.items.clear();
                    }
                }
            }
        }
        for (;;) {
            List<T> batch = batches.poll();
            if (batch == null) {
                break;
            }
            if (batch.isEmpty()) {
                continue;
            }
            consumer.accept(batch);
            lastConsumerTime = System.currentTimeMillis();
        }
    }
}
