package com.tingfeng.util.java.base.lang.function;

import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 多参函数式接口（Function3..10 / Consumer3..10）的编译与行为测试。
 */
public class FunctionArityTest {

    @Test
    public void function3AppliesAndComposes() {
        Function3<Integer, Integer, Integer, Integer> sum = (a1, a2, a3) -> a1 + a2 + a3;
        Assert.assertEquals(Integer.valueOf(6), sum.apply(1, 2, 3));
        Assert.assertEquals("6", sum.andThen(String::valueOf).apply(1, 2, 3));
    }

    @Test
    public void consumer3AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer3<Integer, Integer, Integer> addSum = (a1, a2, a3) -> total.addAndGet(a1 + a2 + a3);
        Consumer3<Integer, Integer, Integer> addHundred = (a1, a2, a3) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3);
        Assert.assertEquals(106, total.get());
    }

    @Test
    public void function4AppliesAndComposes() {
        Function4<Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4) -> a1 + a2 + a3 + a4;
        Assert.assertEquals(Integer.valueOf(10), sum.apply(1, 2, 3, 4));
        Assert.assertEquals("10", sum.andThen(String::valueOf).apply(1, 2, 3, 4));
    }

    @Test
    public void consumer4AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer4<Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4) -> total.addAndGet(a1 + a2 + a3 + a4);
        Consumer4<Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4);
        Assert.assertEquals(110, total.get());
    }

    @Test
    public void function5AppliesAndComposes() {
        Function5<Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5) -> a1 + a2 + a3 + a4 + a5;
        Assert.assertEquals(Integer.valueOf(15), sum.apply(1, 2, 3, 4, 5));
        Assert.assertEquals("15", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5));
    }

    @Test
    public void consumer5AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer5<Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5) -> total.addAndGet(a1 + a2 + a3 + a4 + a5);
        Consumer5<Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5);
        Assert.assertEquals(115, total.get());
    }

    @Test
    public void function6AppliesAndComposes() {
        Function6<Integer, Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5, a6) -> a1 + a2 + a3 + a4 + a5 + a6;
        Assert.assertEquals(Integer.valueOf(21), sum.apply(1, 2, 3, 4, 5, 6));
        Assert.assertEquals("21", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5, 6));
    }

    @Test
    public void consumer6AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer6<Integer, Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5, a6) -> total.addAndGet(a1 + a2 + a3 + a4 + a5 + a6);
        Consumer6<Integer, Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5, a6) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5, 6);
        Assert.assertEquals(121, total.get());
    }

    @Test
    public void function7AppliesAndComposes() {
        Function7<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5, a6, a7) -> a1 + a2 + a3 + a4 + a5 + a6 + a7;
        Assert.assertEquals(Integer.valueOf(28), sum.apply(1, 2, 3, 4, 5, 6, 7));
        Assert.assertEquals("28", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5, 6, 7));
    }

    @Test
    public void consumer7AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer7<Integer, Integer, Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5, a6, a7) -> total.addAndGet(a1 + a2 + a3 + a4 + a5 + a6 + a7);
        Consumer7<Integer, Integer, Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5, a6, a7) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5, 6, 7);
        Assert.assertEquals(128, total.get());
    }

    @Test
    public void function8AppliesAndComposes() {
        Function8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5, a6, a7, a8) -> a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8;
        Assert.assertEquals(Integer.valueOf(36), sum.apply(1, 2, 3, 4, 5, 6, 7, 8));
        Assert.assertEquals("36", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5, 6, 7, 8));
    }

    @Test
    public void consumer8AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5, a6, a7, a8) -> total.addAndGet(a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8);
        Consumer8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5, a6, a7, a8) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5, 6, 7, 8);
        Assert.assertEquals(136, total.get());
    }

    @Test
    public void function9AppliesAndComposes() {
        Function9<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5, a6, a7, a8, a9) -> a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8 + a9;
        Assert.assertEquals(Integer.valueOf(45), sum.apply(1, 2, 3, 4, 5, 6, 7, 8, 9));
        Assert.assertEquals("45", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5, 6, 7, 8, 9));
    }

    @Test
    public void consumer9AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer9<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5, a6, a7, a8, a9) -> total.addAndGet(a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8 + a9);
        Consumer9<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5, a6, a7, a8, a9) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5, 6, 7, 8, 9);
        Assert.assertEquals(145, total.get());
    }

    @Test
    public void function10AppliesAndComposes() {
        Function10<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> sum = (a1, a2, a3, a4, a5, a6, a7, a8, a9, a10) -> a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8 + a9 + a10;
        Assert.assertEquals(Integer.valueOf(55), sum.apply(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
        Assert.assertEquals("55", sum.andThen(String::valueOf).apply(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
    }

    @Test
    public void consumer10AcceptsAndChains() {
        AtomicInteger total = new AtomicInteger();
        Consumer10<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addSum = (a1, a2, a3, a4, a5, a6, a7, a8, a9, a10) -> total.addAndGet(a1 + a2 + a3 + a4 + a5 + a6 + a7 + a8 + a9 + a10);
        Consumer10<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer> addHundred = (a1, a2, a3, a4, a5, a6, a7, a8, a9, a10) -> total.addAndGet(100);
        addSum.andThen(addHundred).accept(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        Assert.assertEquals(155, total.get());
    }

}
