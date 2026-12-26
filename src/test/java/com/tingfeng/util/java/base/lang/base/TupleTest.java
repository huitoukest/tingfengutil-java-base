package com.tingfeng.util.java.base.lang.base;

import org.junit.Assert;
import org.junit.Test;

/**
 * Tuple2/3/4 与 EntryBean 基础行为测试。
 */
public class TupleTest {

    @Test
    public void tuple3AndTuple4ExposeAllElements() {
        Tuple3<String, Integer, Boolean> t3 = new Tuple3<>("a", 1, true);
        Assert.assertEquals("a", t3.get_1());
        Assert.assertEquals(Integer.valueOf(1), t3.get_2());
        Assert.assertEquals(Boolean.TRUE, t3.get_3());
        t3.set_3(false);
        Assert.assertEquals(Boolean.FALSE, t3.get_3());

        Tuple4<String, Integer, Boolean, Double> t4 = new Tuple4<>("a", 1, true, 2.5d);
        Assert.assertEquals(Double.valueOf(2.5d), t4.get_4());
        t4.set_4(3.5d);
        Assert.assertEquals(Double.valueOf(3.5d), t4.get_4());
        Assert.assertEquals("a", t4.get_1());
    }

    @Test
    public void entryBeanBehavesAsKeyValue() {
        EntryBean<String, Integer> entry = new EntryBean<>("k", 1);
        Assert.assertEquals("k", entry.getKey());
        Assert.assertEquals(Integer.valueOf(1), entry.getValue());
        entry.setKey("k2");
        entry.setValue(2);
        Assert.assertEquals("k2", entry.getKey());
        Assert.assertEquals(Integer.valueOf(2), entry.getValue());
    }
}
