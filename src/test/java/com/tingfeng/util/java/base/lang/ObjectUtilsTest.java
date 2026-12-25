package com.tingfeng.util.java.base.lang;

import com.tingfeng.util.java.base.bean.User;
import com.tingfeng.util.java.base.common.constant.ObjectType;
import org.junit.Assert;
import org.junit.Test;

import java.io.UnsupportedEncodingException;
import java.lang.reflect.Field;
import java.util.*;

/**
 * ObjectUtils单元测试
 */
public class ObjectUtilsTest {

    // ==================== getObjectType 系列测试 ====================

    @Test
    public void getObjectTypeByClass() {
        Assert.assertEquals(ObjectType.BOOLEAN, ObjectUtils.getObjectType(Boolean.class));
        Assert.assertEquals(ObjectType.INTEGER, ObjectUtils.getObjectType(Integer.class));
        Assert.assertEquals(ObjectType.LONG, ObjectUtils.getObjectType(Long.class));
        Assert.assertEquals(ObjectType.DOUBLE, ObjectUtils.getObjectType(Double.class));
        Assert.assertEquals(ObjectType.FLOAT, ObjectUtils.getObjectType(Float.class));
        Assert.assertEquals(ObjectType.STRING, ObjectUtils.getObjectType(String.class));
        Assert.assertEquals(ObjectType.SHORT, ObjectUtils.getObjectType(Short.class));
        Assert.assertEquals(ObjectType.BYTE, ObjectUtils.getObjectType(Byte.class));
        Assert.assertEquals(ObjectType.DATE, ObjectUtils.getObjectType(Date.class));
        Assert.assertEquals(ObjectType.OTHER, ObjectUtils.getObjectType(Object.class));
        Assert.assertEquals(ObjectType.OTHER, ObjectUtils.getObjectType(List.class));
    }

    @Test
    public void getObjectTypeByClassName() {
        Assert.assertEquals(ObjectType.BOOLEAN, ObjectUtils.getObjectType("java.lang.Boolean"));
        Assert.assertEquals(ObjectType.BOOLEAN, ObjectUtils.getObjectType("boolean"));
        Assert.assertEquals(ObjectType.INTEGER, ObjectUtils.getObjectType("java.lang.Integer"));
        Assert.assertEquals(ObjectType.INTEGER, ObjectUtils.getObjectType("int"));
        Assert.assertEquals(ObjectType.STRING, ObjectUtils.getObjectType("java.lang.String"));
        Assert.assertEquals(ObjectType.OTHER, ObjectUtils.getObjectType("java.util.HashMap"));
    }

    @Test
    public void getObjectTypeByField() throws NoSuchFieldException {
        Field intField = User.class.getDeclaredField("age");
        Field stringField = User.class.getDeclaredField("userName");
        Field mapField = User.class.getDeclaredField("map");

        Assert.assertEquals(ObjectType.INTEGER, ObjectUtils.getObjectType(intField));
        Assert.assertEquals(ObjectType.STRING, ObjectUtils.getObjectType(stringField));
        Assert.assertEquals(ObjectType.OTHER, ObjectUtils.getObjectType(mapField));
    }

    // ==================== isBaseTypeObject 系列测试 ====================

    @Test
    public void isBaseTypeObjectByClassName() {
        Assert.assertTrue(ObjectUtils.isBaseTypeObject("java.lang.Integer"));
        Assert.assertTrue(ObjectUtils.isBaseTypeObject("int"));
        Assert.assertTrue(ObjectUtils.isBaseTypeObject("java.lang.String"));
        Assert.assertTrue(ObjectUtils.isBaseTypeObject("java.util.Date"));
        Assert.assertFalse(ObjectUtils.isBaseTypeObject("java.util.List"));
        Assert.assertFalse(ObjectUtils.isBaseTypeObject("com.example.CustomClass"));
    }

    @Test
    public void isBaseTypeObjectByClass() {
        Assert.assertTrue(ObjectUtils.isBaseTypeObject(Integer.class));
        Assert.assertTrue(ObjectUtils.isBaseTypeObject(int.class));
        Assert.assertTrue(ObjectUtils.isBaseTypeObject(String.class));
        Assert.assertFalse(ObjectUtils.isBaseTypeObject(List.class));
        Assert.assertFalse(ObjectUtils.isBaseTypeObject(Object.class));
    }

    @Test
    public void isBaseTypeObjectByField() throws NoSuchFieldException {
        Field intField = User.class.getDeclaredField("age");
        Field listField = User.class.getDeclaredField("homeNames");

        Assert.assertTrue(ObjectUtils.isBaseTypeObject(intField));
        Assert.assertFalse(ObjectUtils.isBaseTypeObject(listField));
    }

    // ==================== isBoolean 测试 ====================

    @Test
    public void isBooleanTest() {
        Assert.assertTrue(ObjectUtils.isBoolean(Boolean.class));
        Assert.assertTrue(ObjectUtils.isBoolean(boolean.class));
        Assert.assertFalse(ObjectUtils.isBoolean(Integer.class));
        Assert.assertFalse(ObjectUtils.isBoolean(String.class));
        Assert.assertFalse(ObjectUtils.isBoolean(null));
    }

    // ==================== getObject 测试 ====================

    @Test
    public void getObjectTest() {
        Assert.assertEquals(Integer.valueOf(123), ObjectUtils.getObject(Integer.class, "123"));
        Assert.assertEquals(Long.valueOf(123), ObjectUtils.getObject(Long.class, "123"));
        Assert.assertEquals("abc", ObjectUtils.getObject(String.class, "abc"));
        Assert.assertEquals(Double.valueOf(1.5), ObjectUtils.getObject(Double.class, "1.5"));
        Assert.assertEquals(Float.valueOf(1.5f), ObjectUtils.getObject(Float.class, "1.5"));
        Assert.assertEquals(Byte.valueOf((byte) 1), ObjectUtils.getObject(Byte.class, "1"));
        Assert.assertEquals(Short.valueOf((short) 1), ObjectUtils.getObject(Short.class, "1"));
        Assert.assertEquals(Boolean.TRUE, ObjectUtils.getObject(Boolean.class, "true"));

        // Date
        Date date = ObjectUtils.getObject(Date.class, "2024-01-15");
        Assert.assertNotNull(date);
        Calendar cal = Calendar.getInstance();
        cal.setTime(date);
        Assert.assertEquals(2024, cal.get(Calendar.YEAR));
        Assert.assertEquals(Calendar.JANUARY, cal.get(Calendar.MONTH));
        Assert.assertEquals(15, cal.get(Calendar.DAY_OF_MONTH));
    }

    @Test
    public void getObjectWithPrimitiveTypes() {
        // primitive types (int, boolean, long, double, float, byte, short)
        Assert.assertEquals(Integer.valueOf(0), ObjectUtils.getObject(int.class, "abc"));
        Assert.assertEquals(Integer.valueOf(42), ObjectUtils.getObject(int.class, "42"));
        Assert.assertEquals(Boolean.FALSE, ObjectUtils.getObject(boolean.class, "notboolean"));
        Assert.assertEquals(Boolean.TRUE, ObjectUtils.getObject(boolean.class, "true"));
        Assert.assertEquals(Long.valueOf(0L), ObjectUtils.getObject(long.class, "invalid"));
        Assert.assertEquals(Long.valueOf(99L), ObjectUtils.getObject(long.class, "99"));
        Assert.assertEquals(Double.valueOf(0d), ObjectUtils.getObject(double.class, "bad"));
        Assert.assertEquals(Double.valueOf(3.14), ObjectUtils.getObject(double.class, "3.14"));
        Assert.assertEquals(Float.valueOf(0f), ObjectUtils.getObject(float.class, "bad"));
        Assert.assertEquals(Float.valueOf(2.5f), ObjectUtils.getObject(float.class, "2.5"));
        Assert.assertEquals(Byte.valueOf((byte) 0), ObjectUtils.getObject(byte.class, "999"));
        Assert.assertEquals(Byte.valueOf((byte) 7), ObjectUtils.getObject(byte.class, "7"));
        Assert.assertEquals(Short.valueOf((short) 0), ObjectUtils.getObject(short.class, "99999"));
        Assert.assertEquals(Short.valueOf((short) 3), ObjectUtils.getObject(short.class, "3"));
    }

    @Test
    public void getObjectWithWrapperTypes() {
        // wrapper types with default fallback behavior (null on parse failure)
        Assert.assertEquals(Boolean.TRUE, ObjectUtils.getObject(Boolean.class, "true"));
        Assert.assertEquals(Boolean.FALSE, ObjectUtils.getObject(Boolean.class, "false"));
        Assert.assertNull(ObjectUtils.getObject(Boolean.class, "notboolean"));

        Assert.assertEquals(Integer.valueOf(42), ObjectUtils.getObject(Integer.class, "42"));
        Assert.assertEquals(Long.valueOf(99L), ObjectUtils.getObject(Long.class, "99"));
        Assert.assertEquals(Double.valueOf(3.14), ObjectUtils.getObject(Double.class, "3.14"));
        Assert.assertEquals(Float.valueOf(2.5f), ObjectUtils.getObject(Float.class, "2.5"));
        Assert.assertEquals(Byte.valueOf((byte) 7), ObjectUtils.getObject(Byte.class, "7"));
        Assert.assertEquals(Short.valueOf((short) 3), ObjectUtils.getObject(Short.class, "3"));
    }

    @Test
    public void getObjectWithSameType() {
        Integer original = 100;
        Assert.assertSame(original, ObjectUtils.getObject(Integer.class, original));
        String str = "test";
        Assert.assertSame(str, ObjectUtils.getObject(String.class, str));
    }

    @Test
    public void getObjectWithNull() {
        Assert.assertNull(ObjectUtils.getObject(Integer.class, null));
        Assert.assertEquals("default", ObjectUtils.getObject(String.class, "default"));
    }

    @Test
    public void getObjectWithUnknownType() {
        // unknown types should return the original object unchanged
        List<String> list = Arrays.asList("a", "b");
        Assert.assertSame(list, ObjectUtils.getObject(List.class, list));
        Assert.assertEquals("raw", ObjectUtils.getObject(Object.class, "raw"));
    }

    // ==================== getObjectByXml 测试 ====================

    @Test
    public void getObjectByXmlTest() throws UnsupportedEncodingException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><java version=\"1.8\" class=\"java.beans.XMLDecoder\"><object class=\"java.lang.String\"><string>test</string></object></java>";
        Object result = ObjectUtils.getObjectByXml(xml);
        Assert.assertEquals("test", result);
    }

    @Test(expected = Exception.class)
    public void getObjectByXmlInvalidTest() throws UnsupportedEncodingException {
        ObjectUtils.getObjectByXml("invalid xml");
    }

    // ==================== isNull / isNotNull 系列测试 ====================

    @Test
    public void isNullTest() {
        Assert.assertTrue(ObjectUtils.isNull(null));
        Assert.assertFalse(ObjectUtils.isNull(""));
        Assert.assertFalse(ObjectUtils.isNull(new Object()));
    }

    @Test
    public void isNotNullTest() {
        Assert.assertFalse(ObjectUtils.isNotNull(null));
        Assert.assertTrue(ObjectUtils.isNotNull(""));
        Assert.assertTrue(ObjectUtils.isNotNull(new Object()));
    }

    @Test
    public void isAnyNullTest() {
        Assert.assertTrue(ObjectUtils.isAnyNull(null, "a", "b"));
        Assert.assertTrue(ObjectUtils.isAnyNull("a", null, "b"));
        Assert.assertFalse(ObjectUtils.isAnyNull("a", "b", "c"));
        // 空输入（无参数或 null 数组）按空序列处理
        Assert.assertFalse(ObjectUtils.isAnyNull((Object[]) null));
        Assert.assertFalse(ObjectUtils.isAnyNull());
        Assert.assertFalse(ObjectUtils.isAnyNull(Arrays.asList("a", "b")));
        Assert.assertTrue(ObjectUtils.isAnyNull(Arrays.asList("a", null)));
        Assert.assertFalse(ObjectUtils.isAnyNull((Iterable<?>) null));
    }

    @Test
    public void isAllNullTest() {
        Assert.assertTrue(ObjectUtils.isAllNull(null, null, null));
        Assert.assertFalse(ObjectUtils.isAllNull(null, "a", null));
        Assert.assertFalse(ObjectUtils.isAllNull("a", "b", "c"));
        Assert.assertTrue(ObjectUtils.isAllNull());
        Assert.assertTrue(ObjectUtils.isAllNull((Object[]) null));
        Assert.assertTrue(ObjectUtils.isAllNull(Arrays.asList(null, null)));
        Assert.assertFalse(ObjectUtils.isAllNull(Arrays.asList(null, "a")));
        Assert.assertTrue(ObjectUtils.isAllNull((Iterable<?>) null));
    }

    @Test
    public void isAnyNotNullTest() {
        Assert.assertTrue(ObjectUtils.isAnyNotNull(null, "a", null));
        Assert.assertTrue(ObjectUtils.isAnyNotNull("a", "b", "c"));
        Assert.assertFalse(ObjectUtils.isAnyNotNull(null, null, null));
        Assert.assertFalse(ObjectUtils.isAnyNotNull());
        Assert.assertFalse(ObjectUtils.isAnyNotNull((Object[]) null));
    }

    @Test
    public void isAllNotNullTest() {
        Assert.assertTrue(ObjectUtils.isAllNotNull("a", "b", "c"));
        Assert.assertFalse(ObjectUtils.isAllNotNull("a", null, "c"));
        Assert.assertFalse(ObjectUtils.isAllNotNull(null, null, null));
        Assert.assertTrue(ObjectUtils.isAllNotNull());
        // 与 isAnyNull 严格互补：空输入 allNotNull 为 true
        Assert.assertTrue(ObjectUtils.isAllNotNull((Object[]) null));
        Assert.assertFalse(ObjectUtils.isAnyNull((Object[]) null));
    }

    // ==================== isEmpty 系列测试 ====================

    @Test
    public void isEmptyWithNull() {
        Assert.assertTrue(ObjectUtils.isEmpty(null));
        Assert.assertTrue(ObjectUtils.isEmpty(null, true));
        Assert.assertTrue(ObjectUtils.isEmpty(null, true, true));
    }

    @Test
    public void isEmptyWithString() {
        Assert.assertTrue(ObjectUtils.isEmpty(""));
        Assert.assertTrue(ObjectUtils.isEmpty("", true, true));
        Assert.assertTrue(ObjectUtils.isEmpty("   ", true, true));
        Assert.assertFalse(ObjectUtils.isEmpty("   ", false, false));
        Assert.assertFalse(ObjectUtils.isEmpty("abc"));
    }

    @Test
    public void isEmptyWithCollection() {
        Assert.assertTrue(ObjectUtils.isEmpty(Collections.emptyList()));
        Assert.assertFalse(ObjectUtils.isEmpty(Arrays.asList("a", "b")));
    }

    @Test
    public void isEmptyWithMap() {
        Assert.assertTrue(ObjectUtils.isEmpty(Collections.emptyMap()));
        Assert.assertFalse(ObjectUtils.isEmpty(Collections.singletonMap("key", "value")));
    }

    @Test
    public void isEmptyWithArray() {
        Assert.assertTrue(ObjectUtils.isEmpty(new int[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new long[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new double[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new float[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new short[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new byte[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new char[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new boolean[]{}));
        Assert.assertTrue(ObjectUtils.isEmpty(new String[]{}));

        // 非空基本类型数组即使递归判断也不为空
        Assert.assertFalse(ObjectUtils.isEmpty(new int[]{0}, true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(new boolean[]{false}, true, true));

        int[][] nestedEmpty = new int[][]{{}};
        Assert.assertTrue(ObjectUtils.isEmpty(nestedEmpty, true, false));
        Object[] nestedObjects = new Object[]{"", Collections.emptyList(), new String[]{}};
        Assert.assertTrue(ObjectUtils.isEmpty(nestedObjects, true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(new Object[]{"", "x"}, true, true));
    }

    @Test
    public void isEmptyWithRecursive() {
        List<Object> nested = Arrays.asList("", Collections.emptyList());
        Assert.assertTrue(ObjectUtils.isEmpty(nested, true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(nested, false, true));

        // 递归 + trim 对嵌套字符串生效
        Assert.assertTrue(ObjectUtils.isEmpty(Arrays.asList("", "   "), true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(Arrays.asList("", "   "), true, false));
        // 非递归时非空集合一律不为空
        Assert.assertFalse(ObjectUtils.isEmpty(Collections.singletonList(""), false, true));

        // Map 递归按历史行为只检查 key
        Assert.assertTrue(ObjectUtils.isEmpty(Collections.singletonMap("", "value"), true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(Collections.singletonMap("key", ""), true, true));
    }

    @Test
    public void isEmptyWithOptional() {
        Assert.assertTrue(ObjectUtils.isEmpty(Optional.empty()));
        Assert.assertFalse(ObjectUtils.isEmpty(Optional.of("value")));

        // Optional 递归语义
        Assert.assertTrue(ObjectUtils.isEmpty(Optional.of("   "), true, true));
        Assert.assertFalse(ObjectUtils.isEmpty(Optional.of("   "), true, false));
        Assert.assertFalse(ObjectUtils.isEmpty(Optional.of("   "), false, true));
    }

    @Test
    public void isAllEmptyTest() {
        // 浅层、不 trim；仅包含空白字符的字符串不为空
        Assert.assertTrue(ObjectUtils.isAllEmpty());
        Assert.assertTrue(ObjectUtils.isAllEmpty((Object[]) null));
        Assert.assertTrue(ObjectUtils.isAllEmpty(null, "", Collections.emptyList(), new int[]{}));
        Assert.assertFalse(ObjectUtils.isAllEmpty(null, "   ", "a"));
        Assert.assertTrue(ObjectUtils.isAllEmpty("", ""));
        Assert.assertTrue(ObjectUtils.isAllEmpty(Arrays.asList("", Collections.emptyList(), null)));
        Assert.assertFalse(ObjectUtils.isAllEmpty(Arrays.asList("", "a")));
        Assert.assertTrue(ObjectUtils.isAllEmpty((Iterable<?>) null));
    }

    @Test
    public void isAnyEmptyTest() {
        Assert.assertTrue(ObjectUtils.isAnyEmpty(null, "a", new String[]{}));
        Assert.assertFalse(ObjectUtils.isAnyEmpty("a", "b", "c"));
        Assert.assertFalse(ObjectUtils.isAnyEmpty());
        Assert.assertFalse(ObjectUtils.isAnyEmpty((Object[]) null));
        Assert.assertFalse(ObjectUtils.isAnyEmpty("   "));
        Assert.assertTrue(ObjectUtils.isAnyEmpty(Arrays.asList("a", "")));
        Assert.assertFalse(ObjectUtils.isAnyEmpty(Arrays.asList("a", "   ")));
        Assert.assertFalse(ObjectUtils.isAnyEmpty((Iterable<?>) null));
    }

    @Test
    public void isNotEmptyTest() {
        Assert.assertFalse(ObjectUtils.isNotEmpty(null));
        Assert.assertFalse(ObjectUtils.isNotEmpty(""));
        Assert.assertFalse(ObjectUtils.isNotEmpty(Collections.emptyList()));
        Assert.assertTrue(ObjectUtils.isNotEmpty("abc"));
        Assert.assertTrue(ObjectUtils.isNotEmpty(Arrays.asList("a")));
        // 与 isEmpty 严格互补
        Assert.assertTrue(ObjectUtils.isNotEmpty("   "));
        Assert.assertFalse(ObjectUtils.isNotEmpty(Collections.emptyMap()));
    }

    // ==================== equals(String, String) 测试 ====================

    @Test
    public void equalsStringTest() {
        Assert.assertTrue(ObjectUtils.equals(null, null));
        Assert.assertTrue(ObjectUtils.equals("abc", "abc"));
        Assert.assertFalse(ObjectUtils.equals("abc", "def"));
        Assert.assertFalse(ObjectUtils.equals(null, "abc"));
        Assert.assertFalse(ObjectUtils.equals("abc", null));
    }

    // ==================== equals(Object, Object) 测试 ====================

    @Test
    public void equalsObjectTest() {
        Assert.assertTrue(ObjectUtils.equals(null, null));
        Assert.assertTrue(ObjectUtils.equals("abc", "abc"));
        Assert.assertFalse(ObjectUtils.equals("abc", "def"));
        Assert.assertFalse(ObjectUtils.equals(null, "abc"));
    }

    // ==================== deepEquals 测试 ====================

    @Test
    public void deepEqualsTest() {
        Assert.assertTrue(ObjectUtils.deepEquals(null, null));
        Assert.assertTrue(ObjectUtils.deepEquals("abc", "abc"));
        Assert.assertTrue(ObjectUtils.deepEquals(new int[]{1, 2}, new int[]{1, 2}));
        Assert.assertFalse(ObjectUtils.deepEquals(new int[]{1}, new int[]{1, 2}));
        Assert.assertFalse(ObjectUtils.deepEquals("abc", "def"));
    }

    // ==================== getValue 系列测试 ====================

    @Test
    public void getValueWithVarargs() {
        Assert.assertEquals("default", ObjectUtils.getValue("default"));
        Assert.assertEquals("first", ObjectUtils.getValue("default", "first", "second"));
        Assert.assertEquals("second", ObjectUtils.getValue("default", null, "second"));
        Assert.assertEquals("default", ObjectUtils.getValue("default", null, null));
    }

    @Test
    public void getValueWithSourceAndConvert() {
        Assert.assertEquals(Integer.valueOf(100), ObjectUtils.getValue(0, "100", Integer::parseInt));
        Assert.assertEquals(Integer.valueOf(0), ObjectUtils.getValue(0, ((String) null), Integer::parseInt));
        Assert.assertEquals(Integer.valueOf(0), ObjectUtils.getValue(0, "abc", Integer::parseInt));
    }

    @Test
    public void getValueWithCallable() {
        Assert.assertEquals("value", ObjectUtils.getValue("default", () -> "value"));
        Assert.assertEquals("default", ObjectUtils.getValue("default", () -> {
            throw new NullPointerException();
        }));
    }

    // ==================== clone / cloneArray 测试 ====================

    @Test
    public void cloneArrayTest() {
        String[] src = {"a", "b", "c"};
        String[] dest = new String[3];
        ObjectUtils.cloneArray(src, dest);

        Assert.assertArrayEquals(src, dest);
        Assert.assertNotSame(src, dest);
    }

    @Test
    public void cloneArrayWithNull() {
        String[] dest = new String[3];
        ObjectUtils.cloneArray(null, dest);
        Assert.assertNull(dest[0]);
    }

    @Test
    public void cloneTest() {
        List<String> original = new ArrayList<>(Arrays.asList("a", "b", "c"));
        List<String> cloned = ObjectUtils.clone(original);

        Assert.assertEquals(original, cloned);
        Assert.assertNotSame(original, cloned);
    }

    // ==================== isBaseJavaType 测试 ====================

    @Test
    public void isBaseJavaTypeTest() {
        Assert.assertFalse(ObjectUtils.isBaseJavaType(null));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(1));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(1L));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(1.0));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(1.0f));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(true));
        Assert.assertTrue(ObjectUtils.isBaseJavaType((byte) 1));
        Assert.assertTrue(ObjectUtils.isBaseJavaType((short) 1));
        Assert.assertTrue(ObjectUtils.isBaseJavaType("string"));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(new Date()));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(new Integer[]{1, 2}));
        Assert.assertTrue(ObjectUtils.isBaseJavaType(Arrays.asList("a")));
        Assert.assertFalse(ObjectUtils.isBaseJavaType(new User()));
    }

    // ==================== isInteger / isFloat 测试 ====================

    @Test
    public void isIntegerTest() {
        Assert.assertTrue(ObjectUtils.isInteger((byte) 1));
        Assert.assertTrue(ObjectUtils.isInteger((short) 1));
        Assert.assertTrue(ObjectUtils.isInteger(1));
        Assert.assertTrue(ObjectUtils.isInteger(1L));
        Assert.assertFalse(ObjectUtils.isInteger(1.0));
        Assert.assertFalse(ObjectUtils.isInteger("1"));
        Assert.assertFalse(ObjectUtils.isInteger(null));
    }

    @Test
    public void isFloatTest() {
        Assert.assertTrue(ObjectUtils.isFloat(1.0));
        Assert.assertTrue(ObjectUtils.isFloat(1.0f));
        Assert.assertFalse(ObjectUtils.isFloat(1));
        Assert.assertFalse(ObjectUtils.isFloat("1.0"));
        Assert.assertFalse(ObjectUtils.isFloat(null));
    }

    // ==================== valueEquals 测试 ====================

    @Test
    public void valueEqualsIntegerTest() {
        Assert.assertTrue(ObjectUtils.valueEquals(1, 1L));
        Assert.assertTrue(ObjectUtils.valueEquals(2, 2L));
        Assert.assertFalse(ObjectUtils.valueEquals(1, 2L));
    }

    @Test
    public void valueEqualsFloatTest() {
        Assert.assertTrue(ObjectUtils.valueEquals(1.0f, 1.0f));
        Assert.assertTrue(ObjectUtils.valueEquals(2.0f, 2.0));
        Assert.assertFalse(ObjectUtils.valueEquals(1.0f, 2.0));
    }

    @Test
    public void valueEqualsStringTest() {
        Assert.assertTrue(ObjectUtils.valueEquals(2.0f, "2.0"));
        Assert.assertTrue(ObjectUtils.valueEquals(2.0, "2.0"));
    }

    @Test
    public void valueEqualsNullTest() {
        Assert.assertTrue(ObjectUtils.valueEquals(null, null));
        Assert.assertFalse(ObjectUtils.valueEquals(2.0, null));
        Assert.assertFalse(ObjectUtils.valueEquals(null, "2.0"));
    }

    // ==================== arrayEquals 测试 ====================

    @Test
    public void arrayEqualsTest() {
        Assert.assertTrue(ObjectUtils.arrayEquals(null, null));
        Assert.assertTrue(ObjectUtils.arrayEquals(new String[]{"a", "b"}, new String[]{"a", "b"}));
        Assert.assertFalse(ObjectUtils.arrayEquals(new String[]{"a"}, new String[]{"a", "b"}));
        Assert.assertFalse(ObjectUtils.arrayEquals(null, new String[]{"a"}));
    }

    @Test
    public void arrayEqualsWithValueEq() {
        Assert.assertTrue(ObjectUtils.arrayEquals(new Object[]{1, 2L}, new Object[]{1, 2L}, true));
        Assert.assertTrue(ObjectUtils.arrayEquals(new Object[]{1.0, 2.0}, new Object[]{1.0, 2.0}, true));
        Assert.assertFalse(ObjectUtils.arrayEquals(new Object[]{1, 2.0}, new Object[]{1, 3.0}, true));
    }

    @Test
    public void arrayEqualsWithObjectEquals() {
        Assert.assertTrue(ObjectUtils.arrayEquals(
                new Object[]{"a", "b"},
                new Object[]{"a", "b"}
        ));
    }
}