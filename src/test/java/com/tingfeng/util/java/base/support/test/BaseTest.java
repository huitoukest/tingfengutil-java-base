package com.tingfeng.util.java.base.support.test;


import com.tingfeng.util.java.base.support.log.LogUtils;
import com.tingfeng.util.java.base.support.exception.BaseException;
import java.util.function.Consumer;
import com.tingfeng.util.java.base.lang.reflect.ReflectUtils;
import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

public class BaseTest {
    /**
     *
     * @param thread 启动的线程数量
     * @param cycleCountInThread 线程内的循环次数
     * @param functionVOne 需要执行的业务逻辑,传入cycleCountInThread中每次循环的下标，从0到(cycleCountInThread-1)的
     */
    public void printTime(int thread,int cycleCountInThread,Consumer<Integer> functionVOne) {
        long startTime = System.currentTimeMillis();
        AtomicInteger value = new AtomicInteger(0);
        for(int i = 0 ; i < thread ;i++) {
            new Thread(()->{
                try{
                    try {
                        for(int  j = 0;j < cycleCountInThread ; j++) {
                            functionVOne.accept(j);
                        }
                    } catch (Exception e) {
                        throw new BaseException(e);
                    }
                }finally {
                    value.incrementAndGet();
                }
            }).start();
        }
        while (value.get() < thread){
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        LogUtils.info("use time:" + (System.currentTimeMillis() - startTime));
    }


    // 判断是否为char数组（含包装类型）
    public static boolean isCharTypeArray(Field field) {
        Class<?> type = field.getType();
        if (!type.isArray()) return false;

        Class<?> componentType = type.getComponentType();
        return componentType == char.class ||
                componentType == Character.class;
    }

    public static class A{
        private final char[] chars;
        private final byte[] bytes;

        public A(char[] chars, byte[] bytes) {
            this.chars = chars;
            this.bytes = bytes;
        }
    }

    @Test
    public void typeTest(){
        Assert.assertTrue(isCharTypeArray(ReflectUtils.getField(A.class,"chars")));
        Assert.assertFalse(isCharTypeArray(ReflectUtils.getField(A.class,"bytes")));
    }

    @Test
    public void typeTest2(){
        Class<Integer> integerClass = int.class;
        Assert.assertEquals("int", integerClass.getName());
        Assert.assertEquals("java.lang.Integer", Integer.class.getName());
    }

}
