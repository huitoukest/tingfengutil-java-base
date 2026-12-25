package com.tingfeng.util.java.base.validate;

import com.tingfeng.util.java.base.common.utils.TestUtils;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

public class JudgeEmptyHelperTest {

    @Test
    public void newInstanceReturnsCachedInstancePerCombination() {
        JudgeEmptyHelper[][] helpers = new JudgeEmptyHelper[2][2];
        for (int recursive = 0; recursive < 2; recursive++) {
            for (int trim = 0; trim < 2; trim++) {
                boolean r = recursive == 1;
                boolean t = trim == 1;
                JudgeEmptyHelper helper = JudgeEmptyHelper.newInstance(r, t);
                Assert.assertNotNull(helper);
                Assert.assertSame(helper, JudgeEmptyHelper.newInstance(r, t));
                helpers[recursive][trim] = helper;
            }
        }
        Assert.assertSame(helpers[0][1], JudgeEmptyHelper.newInstance());
        for (int i = 0; i < 4; i++) {
            for (int j = i + 1; j < 4; j++) {
                Assert.assertNotSame(helpers[i / 2][i % 2], helpers[j / 2][j % 2]);
            }
        }
    }

    @Test
    public void newInstanceDistinguishesRecursiveAndTrimBehavior() {
        // 非递归：非空集合即使元素均为空，也判定为非空
        Assert.assertFalse(JudgeEmptyHelper.newInstance(false, true)
                .dealCollection(Collections.singletonList("")));
        // 递归 + trim：集合内空串与空白串均视为空
        Assert.assertTrue(JudgeEmptyHelper.newInstance(true, true)
                .dealCollection(Arrays.asList("", "   ")));
        // 递归 + 不 trim：空白串视为非空
        Assert.assertFalse(JudgeEmptyHelper.newInstance(true, false)
                .dealCollection(Arrays.asList("", "   ")));

        // trim 行为差异
        Assert.assertTrue(JudgeEmptyHelper.newInstance(false, true).dealCharSequence("   "));
        Assert.assertFalse(JudgeEmptyHelper.newInstance(false, false).dealCharSequence("   "));

        // 递归行为差异（Optional）
        Assert.assertTrue(JudgeEmptyHelper.newInstance(true, true)
                .dealOptional(Optional.of("   ")));
        Assert.assertFalse(JudgeEmptyHelper.newInstance(false, true)
                .dealOptional(Optional.of("   ")));
    }

    @Test
    public void newInstanceConcurrentAccessIsSafe() {
        TestUtils.runConcurrentTestWithBarrier(8, 1000, (threadNo, cycle) -> {
            boolean recursive = ((threadNo + cycle) & 1) == 0;
            boolean trim = (cycle & 2) == 0;
            JudgeEmptyHelper helper = JudgeEmptyHelper.newInstance(recursive, trim);
            Assert.assertSame(helper, JudgeEmptyHelper.newInstance(recursive, trim));
            Assert.assertTrue(helper.dealCollection(Collections.emptyList()));
            Assert.assertTrue(helper.dealCharSequence(trim ? "  " : ""));
            Assert.assertFalse(helper.dealArray(new String[]{"x"}));
            Assert.assertTrue(helper.dealOptional(Optional.empty()));
        }, 30_000L);
    }
}
