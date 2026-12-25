package com.tingfeng.util.java.base.common.collection;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.Iterator;
import java.util.ListIterator;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ReadWriteArrayList 写时复制快照读的并发验证。
 */
public class ReadWriteArrayListConcurrencyTest {

    @Test(timeout = 5000)
    public void testHighConcurrencyMixedReadWrite() {
        final int minSize = 100;
        final int maxSize = 400;
        final ReadWriteArrayList<Integer> list = new ReadWriteArrayList<>();
        for (int i = 0; i < 200; i++) {
            list.add(i);
        }
        final AtomicInteger expectedSize = new AtomicInteger(200);

        // 8 线程 * 1000 次：90% 读（get/indexOf/contains/size），10% 写（set/add/remove）
        TestUtils.runConcurrentTestWithBarrier(8, 1000, (threadNo, cycle) -> {
            if (cycle % 10 != 0) {
                int size = list.size();
                Assert.assertTrue("size dropped below minSize: " + size, size >= minSize);
                int index = (threadNo + cycle) % minSize;
                list.get(index);
                list.indexOf(index);
                list.contains(index);
            } else {
                int op = (threadNo + cycle / 10) % 3;
                int value = threadNo * 100000 + cycle;
                if (op == 0) {
                    list.set((threadNo + cycle) % minSize, value);
                } else if (op == 1) {
                    if (list.size() < maxSize) {
                        list.add(value);
                        expectedSize.incrementAndGet();
                    }
                } else {
                    if (list.size() > minSize) {
                        list.remove(minSize - 1);
                        expectedSize.decrementAndGet();
                    }
                }
            }
        }, 4000);

        Assert.assertEquals("final size should match successful writes", expectedSize.get(), list.size());
        for (int i = 0; i < list.size(); i++) {
            Assert.assertNotNull(list.get(i));
        }
    }

    @Test(timeout = 5000)
    public void testReadsObserveCompleteSnapshots() {
        final int length = 64;
        final ReadWriteArrayList<Integer> list = new ReadWriteArrayList<>();
        list.addAll(Collections.nCopies(length, 0));

        // 读多写少：单写线程通过 clear + addAll 发布「整组同代」快照，
        // 读者一次 toArray 读取到的必须是完整快照，不出现 null 或半填充状态。
        TestUtils.runConcurrentTestWithBarrier(6, 400, (threadNo, cycle) -> {
            if (threadNo == 0) {
                list.clear();
                list.addAll(Collections.nCopies(length, threadNo * 10000 + cycle));
            } else {
                Object[] snap = list.toArray();
                Assert.assertTrue("partial snapshot length: " + snap.length,
                        snap.length == 0 || snap.length == length);
                Object first = null;
                for (Object e : snap) {
                    Assert.assertNotNull("null element in snapshot", e);
                    if (first == null) {
                        first = e;
                    }
                    Assert.assertEquals("torn snapshot generation", first, e);
                }
            }
        }, 4000);

        Assert.assertEquals(length, list.size());
    }

    @Test(timeout = 5000)
    public void testConcurrentIteratorTraversal() {
        final int minSize = 50;
        final ReadWriteArrayList<Integer> list = new ReadWriteArrayList<>();
        for (int i = 0; i < 100; i++) {
            list.add(i);
        }

        TestUtils.runConcurrentTestWithBarrier(8, 200, (threadNo, cycle) -> {
            if (threadNo % 4 == 0) {
                int value = threadNo * 100000 + cycle;
                if (threadNo % 8 == 0) {
                    // 只做不缩小 size 的写操作，保证弱一致迭代器不会因快照收缩而越界
                    list.add(value);
                } else {
                    list.set((threadNo + cycle) % minSize, value);
                }
            } else {
                Iterator<Integer> it = list.iterator();
                while (it.hasNext()) {
                    Assert.assertNotNull(it.next());
                }
                ListIterator<Integer> lit = list.listIterator();
                while (lit.hasNext()) {
                    Assert.assertNotNull(lit.next());
                }
            }
        }, 4000);

        Assert.assertTrue(list.size() >= 100);
    }
}
