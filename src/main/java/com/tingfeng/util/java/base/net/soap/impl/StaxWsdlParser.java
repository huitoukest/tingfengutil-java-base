package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.HttpClient;
import com.tingfeng.util.java.base.net.HttpException;
import com.tingfeng.util.java.base.net.HttpResponse;
import com.tingfeng.util.java.base.net.soap.SoapException;
import com.tingfeng.util.java.base.net.soap.SoapVersion;
import com.tingfeng.util.java.base.net.soap.spi.WsdlParser;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlDefinition;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlFaultInfo;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlHeaderPart;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlOperation;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlPort;
import com.tingfeng.util.java.base.net.soap.wsdl.WsdlVersion;
import com.tingfeng.util.java.base.net.soap.wsdl.XsdElementInfo;
import com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.XmlNode;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.attr;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.attrSoap;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.readNodeTree;
import static com.tingfeng.util.java.base.net.soap.impl.XsdMetadataParser.resolveQName;

/**
 * 基于 JDK StAX 的 WSDL 1.1 + WSDL 2.0 统一解析器。
 *
 * <p>两种版本统一映射到不可变 {@link WsdlDefinition}（{@link WsdlPort} / {@link WsdlOperation} /
 * {@link WsdlHeaderPart} / {@link WsdlFaultInfo}），并通过 {@link XsdMetadataParser} 提取
 * document/literal 包装元素的直接子元素 {@link XsdElementInfo}；单次 parse 使用独立
 * {@link Context}，无静态可变状态，因此可并发调用。</p>
 *
 * <p>位置与安全策略：支持 http/https/file/本地路径；相对 import/include 由 {@link Context#resolve}
 * 解析并去除 fragment；HTTP(S) 导入限制同源（scheme/host/port），本地文件禁止导入远程资源；
 * 使用 {@link XsdMetadataParser#secureFactory()} 禁用 DTD/XXE 与外部实体；
 * 通过 {@code activeDocs} 检测导入循环，以 {@link #MAX_DOCUMENTS} 与 {@link #MAX_TOTAL_BYTES}
 * 限制文档数与总字节数，并按绝对位置去重缓存文档字节。</p>
 *
 * <p>不支持构造明确报错：WSDL 1.1 {@code use="encoded"}（rpc/encoded）及非 HTTP SOAP transport，
 * WSDL 2.0 非 SOAP 绑定类型/协议、未知 SOAP 版本与非常规 MEP（仅 in-out、in-only、
 * robust-in-only）。无 SOAP 端口时亦报错。</p>
 *
 * @author huitoukest
 */
public final class StaxWsdlParser implements WsdlParser {

    /** WSDL 1.1 / SOAP 1.1 / SOAP 1.2 与 WSDL 2.0 相关命名空间常量。 */
    public static final String WSDL1_NS = "http://schemas.xmlsoap.org/wsdl/";
    public static final String WSDL2_NS = "http://www.w3.org/ns/wsdl";
    public static final String SOAP11_BINDING_NS = "http://schemas.xmlsoap.org/wsdl/soap/";
    public static final String SOAP12_BINDING_NS = "http://schemas.xmlsoap.org/wsdl/soap12/";
    public static final String WSDL2_SOAP_NS = "http://www.w3.org/ns/wsdl/soap";
    public static final String WSDL2_SOAP11_NOTE_NS = "http://www.w3.org/2005/05/wsdl/soap";
    public static final String SOAP_HTTP_PROTOCOL = "http://www.w3.org/2003/05/soap/bindings/HTTP/";
    public static final String SOAP11_HTTP_TRANSPORT = "http://schemas.xmlsoap.org/soap/http";

    /** 支持的 WSDL 2.0 MEP 与 style 常量。 */
    public static final String MEP_IN_ONLY = "http://www.w3.org/ns/wsdl/in-only";
    public static final String MEP_ROBUST_IN_ONLY = "http://www.w3.org/ns/wsdl/robust-in-only";
    public static final String MEP_IN_OUT = "http://www.w3.org/ns/wsdl/in-out";
    public static final String WSDL2_STYLE_RPC = "http://www.w3.org/ns/wsdl/style/rpc";

    /** 单次 parse 可读取的 WSDL/XSD 文档数上限与去重后字节总数上限。 */
    public static final int MAX_DOCUMENTS = 64;
    public static final long MAX_TOTAL_BYTES = 8L * 1024 * 1024;

    private final HttpClient defaultHttpClient;

    /**
     * 使用默认 HTTP 客户端构造解析器。
     */
    public StaxWsdlParser() {
        this(null);
    }

    /**
     * 使用指定 HTTP 客户端读取远程 WSDL/XSD；{@code null} 时使用 {@link HttpClient#defaultClient()}。
     */
    public StaxWsdlParser(HttpClient httpClient) {
        this.defaultHttpClient = httpClient;
    }

    /**
     * 从给定位置解析 WSDL（含递归 import/include）并构建不可变 {@link WsdlDefinition}；
     * {@code httpClient} 非空时覆盖构造器默认值。
     */
    @Override
    public WsdlDefinition parse(String location, HttpClient httpClient) {
        return WsdlParserOps.parse(defaultHttpClient, location, httpClient);
    }
}