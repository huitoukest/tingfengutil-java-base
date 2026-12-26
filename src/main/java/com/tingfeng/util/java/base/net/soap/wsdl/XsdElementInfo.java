package com.tingfeng.util.java.base.net.soap.wsdl;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 轻量 XSD 元素元数据（用于 document/literal wrapped 参数映射）。
 *
 * <p>仅记录元素 QName、类型名、{@code nillable} 及按声明顺序排列的直接子元素；
 * 不构建完整 {@code javax.xml.validation.Schema}，也不做类型或约束校验。
 * {@code WsdlClient} 按子元素局部名从 {@link #getChildren()} 解析子元素 QName，并在值为
 * {@code Map} 时递归使用对应子元素的元数据。</p>
 *
 * <p>子元素列表在构造时防御性复制且不可变，实例线程安全。</p>
 *
 * @author huitoukest
 */
public final class XsdElementInfo {

    private final QName name;
    private final String typeName;
    private final boolean nillable;
    private final List<XsdElementInfo> children;

    /**
     * 构造元素元数据；{@code name} 不可为 null。
     *
     * @param name 元素 QName（不可为 null）
     * @param typeName 类型 QName 的字符串表示，内联匿名类型为 null
     * @param nillable 是否声明 {@code nillable="true"}（仅记录，不生成 xsi:nil）
     * @param children 直接子元素列表（防御性复制为不可变列表，可为 null）
     * @throws IllegalArgumentException name 为 null
     */
    public XsdElementInfo(QName name, String typeName, boolean nillable,
                          List<XsdElementInfo> children) {
        if (name == null) {
            throw new IllegalArgumentException("element name must not be null");
        }
        this.name = name;
        this.typeName = typeName;
        this.nillable = nillable;
        this.children = children == null
                ? Collections.<XsdElementInfo>emptyList()
                : Collections.unmodifiableList(new ArrayList<XsdElementInfo>(children));
    }

    /**
     * 默认 {@code nillable=false} 的便捷构造。
     *
     * @param name 元素 QName（不可为 null）
     * @param typeName 类型名字符串，可为 null
     * @param children 直接子元素列表，可为 null
     */
    public XsdElementInfo(QName name, String typeName, List<XsdElementInfo> children) {
        this(name, typeName, false, children);
    }

    /**
     * 返回元素 QName。
     *
     * @return 非 null 的元素 QName
     */
    public QName getName() {
        return name;
    }

    /**
     * 类型 QName 的字符串表示（{@code {namespace}localPart} 或 {@code localPart}）；内联匿名类型时为 null。
     *
     * @return 类型名字符串，或 null
     */
    public String getTypeName() {
        return typeName;
    }

    /**
     * 元素是否声明为 nillable（仅作元数据，序列化时不自动写入 {@code xsi:nil}）。
     *
     * @return true 表示 nillable
     */
    public boolean isNillable() {
        return nillable;
    }

    /**
     * 直接子元素（按声明顺序，不可变）。
     *
     * @return 不可变子元素列表，未声明时为空列表
     */
    public List<XsdElementInfo> getChildren() {
        return children;
    }

    /**
     * 按 localName 查找首个匹配的直接子元素；不存在或参数为 null 时返回 null。
     *
     * @param localName 子元素局部名
     * @return 匹配的子元素元数据，或 null
     */
    public XsdElementInfo findChild(String localName) {
        if (localName == null) {
            return null;
        }
        for (XsdElementInfo child : children) {
            if (localName.equals(child.getName().getLocalPart())) {
                return child;
            }
        }
        return null;
    }
}
