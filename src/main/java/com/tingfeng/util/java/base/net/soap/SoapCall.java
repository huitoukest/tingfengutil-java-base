package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.ProgressListener;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 单次 SOAP 调用模型（{@link Builder#build()} 后不可变、可安全复用及并发读取）。
 *
 * <p>默认 SOAP 版本由 {@link SoapClient} 决定（{@link SoapVersion#SOAP_1_2}），默认字符集 UTF-8。
 * 若包含 {@link SoapAttachment#fromStream} 创建的一次性流附件，则仅能执行一次调用。</p>
 *
 * <p>{@code action} 的传递方式取决于版本：SOAP 1.1 写入 {@code SOAPAction} 请求头，
 * SOAP 1.2 写入 {@code Content-Type} 的 {@code action} 参数；含 {@code CR/LF} 时抛出异常。</p>
 *
 * <p>{@link Builder#build()} 约束：必须指定 {@code operation()} 或 {@code payload()}，二者互斥于
 * {@code payload()} 与 {@code param()}；附件按归一化 Content-ID 去重，缺失时自动生成
 * {@code att-<UUID>@soap}；重复 Content-ID 抛 {@link IllegalArgumentException}。</p>
 *
 * @author huitoukest
 */
public final class SoapCall {

    private final String endpoint;
    private final SoapVersion soapVersion;
    private final String namespace;
    private final QName operation;
    private final String action;
    private final List<Param> params;
    private final List<SoapHeader> headers;
    private final SoapPayloadWriter payloadWriter;
    private final List<SoapAttachment> attachments;
    private final Map<String, String> httpHeaders;
    private final ProgressListener progressListener;
    private final boolean oneWay;

    private SoapCall(Builder builder, QName operation, List<Param> params, List<SoapAttachment> attachments) {
        this.endpoint = builder.endpoint;
        this.soapVersion = builder.soapVersion;
        this.namespace = builder.namespace;
        this.operation = operation;
        this.action = builder.action;
        this.params = params;
        this.headers = Collections.unmodifiableList(new ArrayList<SoapHeader>(builder.headers));
        this.payloadWriter = builder.payloadWriter;
        this.attachments = attachments;
        this.httpHeaders = Collections.unmodifiableMap(new LinkedHashMap<String, String>(builder.httpHeaders));
        this.progressListener = builder.progressListener;
        this.oneWay = builder.oneWay;
    }

    /**
     * 创建非线程安全的调用构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 目标端点；为 null 时继承 {@link SoapClient.Builder#endpoint(String)}。
     */
    public String getEndpoint() {
        return endpoint;
    }

    /**
     * 本次调用的 SOAP 版本；为 null 时继承 {@link SoapClient#getSoapVersion()}（默认 SOAP 1.2）。
     */
    public SoapVersion getSoapVersion() {
        return soapVersion;
    }

    /**
     * 本地参数名/操作名使用的默认命名空间；可为 null（视为空命名空间）。
     */
    public String getNamespace() {
        return namespace;
    }

    /**
     * 操作 QName；使用 {@code payload()} 时为 null。
     */
    public QName getOperation() {
        return operation;
    }

    /**
     * SOAP action；SOAP 1.1 写入 {@code SOAPAction} 头，SOAP 1.2 写入 {@code Content-Type; action="..."}。
     */
    public String getAction() {
        return action;
    }

    /**
     * 不可变参数列表（按声明顺序）。
     */
    public List<Param> getParams() {
        return params;
    }

    /**
     * 不可变 SOAP Header 列表。
     */
    public List<SoapHeader> getHeaders() {
        return headers;
    }

    /**
     * 自定义 Body 载荷 writer；为 null 时按 {@link #getOperation()} 与 {@link #getParams()} 生成。
     */
    public SoapPayloadWriter getPayloadWriter() {
        return payloadWriter;
    }

    /**
     * 不可变附件列表（按首次出现顺序，Content-ID 已归一化且唯一）。
     */
    public List<SoapAttachment> getAttachments() {
        return attachments;
    }

    /**
     * 不可变附加 HTTP 请求头。
     */
    public Map<String, String> getHttpHeaders() {
        return httpHeaders;
    }

    /**
     * 传输进度监听器，可为 null。
     */
    public ProgressListener getProgressListener() {
        return progressListener;
    }

    /**
     * 是否 one-way 调用：仅校验 HTTP 2xx，不读取/解析响应体；带 mapper 时返回 null。
     */
    public boolean isOneWay() {
        return oneWay;
    }

    /**
     * 是否携带附件；为 true 时请求以 {@code multipart/related}（MTOM）发送。
     */
    public boolean hasAttachments() {
        return !attachments.isEmpty();
    }

    /**
     * 不可变调用参数；支持标量或 XML 片段 writer，{@code name} 不得为 null。
     *
     * <p>普通值支持：{@code String}/{@code Character}/{@code Number}/{@code Boolean}/
     * {@code Enum}（写 {@code name()}）/{@code QName}/{@code byte[]}（Base64）/
     * {@link SoapAttachment}（写 {@code xop:Include}）；其他类型抛 {@link SoapException}。
     * 值为 null 时跳过该参数元素；{@code writer != null} 时由 writer 写入参数元素内部内容。</p>
     */
    public static final class Param {

        private final QName name;
        private final Object value;
        private final SoapPayloadWriter writer;

        /**
         * @throws IllegalArgumentException {@code name} 为 null
         */
        public Param(QName name, Object value, SoapPayloadWriter writer) {
            if (name == null) {
                throw new IllegalArgumentException("param name must not be null");
            }
            this.name = name;
            this.value = value;
            this.writer = writer;
        }

        /** 参数元素 QName。 */
        public QName getName() {
            return name;
        }

        /** 参数标量值或 {@link SoapAttachment}；XML 片段场景为 null。 */
        public Object getValue() {
            return value;
        }

        /** 写入参数元素内部内容的 XML writer，可为 null。 */
        public SoapPayloadWriter getWriter() {
            return writer;
        }

        /**
         * true 表示参数值是一个由 writer 写入外层元素内部内容的 XML 片段。
         */
        public boolean isXml() {
            return writer != null;
        }
    }

    /**
     * 构建器（非线程安全，单次配置使用）；{@link #build()} 返回不可变 {@link SoapCall}。
     */
    public static final class Builder {

        private String endpoint;
        private SoapVersion soapVersion;
        private String namespace;
        private String operationLocal;
        private QName operationQName;
        private String action;
        private final List<BuilderParam> params = new ArrayList<BuilderParam>();
        private final List<SoapHeader> headers = new ArrayList<SoapHeader>();
        private SoapPayloadWriter payloadWriter;
        private final List<SoapAttachment> attachments = new ArrayList<SoapAttachment>();
        private final LinkedHashMap<String, String> httpHeaders = new LinkedHashMap<String, String>();
        private ProgressListener progressListener;
        private boolean oneWay;

        private Builder() {
        }

        /** 设置目标端点；不设置时继承 client 默认端点。 */
        public Builder endpoint(String endpoint) {
            this.endpoint = endpoint;
            return this;
        }

        /** 覆盖本次调用的 SOAP 版本；不设置时继承 client 默认版本（SOAP 1.2）。 */
        public Builder soapVersion(SoapVersion soapVersion) {
            this.soapVersion = soapVersion;
            return this;
        }

        /** 设置本地操作名/参数名的默认命名空间；可为 null。 */
        public Builder namespace(String namespace) {
            this.namespace = namespace;
            return this;
        }

        /**
         * 使用本地名指定操作，QName 命名空间取 {@link #namespace(String)}（null 时为空）；
         * 与 {@link #operation(QName)} 二选一，后调用者生效。
         */
        public Builder operation(String localName) {
            this.operationLocal = localName;
            this.operationQName = null;
            return this;
        }

        /** 使用完整 QName 指定操作（忽略 {@link #namespace(String)}）；与 {@link #operation(String)} 二选一，后调用者生效。 */
        public Builder operation(QName name) {
            this.operationQName = name;
            this.operationLocal = null;
            return this;
        }

        /**
         * 设置 SOAP action：SOAP 1.1 写入 {@code SOAPAction} 头，SOAP 1.2 写入 {@code Content-Type} 的 action 参数。
         * 含 CR/LF 时在请求构建阶段抛 {@link IllegalArgumentException}。
         */
        public Builder action(String action) {
            this.action = action;
            return this;
        }

        /**
         * 添加标量/附件参数，元素名取 {@link #namespace(String)} + {@code name}；
         * {@code value == null} 时序列化阶段跳过该元素，非支持类型抛 {@link SoapException}。
         *
         * @throws IllegalArgumentException {@code name} 为 null 或空串
         */
        public Builder param(String name, Object value) {
            ensureName(name);
            params.add(BuilderParam.local(name, value, null));
            return this;
        }

        /**
         * 添加带完整 QName 的标量/附件参数；{@code value == null} 时跳过该元素。
         *
         * @throws IllegalArgumentException {@code name} 为 null
         */
        public Builder param(QName name, Object value) {
            if (name == null) {
                throw new IllegalArgumentException("param name must not be null");
            }
            params.add(BuilderParam.qname(name, value, null));
            return this;
        }

        /**
         * 添加 XML 片段参数，writer 只写参数元素内部内容（外层元素由框架生成并闭合）。
         *
         * @throws IllegalArgumentException {@code name} 为 null 或空串，或 {@code writer} 为 null
         */
        public Builder param(String name, SoapPayloadWriter writer) {
            ensureName(name);
            if (writer == null) {
                throw new IllegalArgumentException("param writer must not be null");
            }
            params.add(BuilderParam.local(name, null, writer));
            return this;
        }

        /**
         * 添加带完整 QName 的 XML 片段参数，writer 只写参数元素内部内容。
         *
         * @throws IllegalArgumentException {@code name} 或 {@code writer} 为 null
         */
        public Builder param(QName name, SoapPayloadWriter writer) {
            if (name == null) {
                throw new IllegalArgumentException("param name must not be null");
            }
            if (writer == null) {
                throw new IllegalArgumentException("param writer must not be null");
            }
            params.add(BuilderParam.qname(name, null, writer));
            return this;
        }

        /** 添加 SOAP Header block（writer 只写 header 元素内部内容）。 */
        public Builder header(QName name, SoapPayloadWriter writer) {
            headers.add(SoapHeader.of(name, writer));
            return this;
        }

        /** 添加纯文本 SOAP Header block；{@code text} 为 null 时生成空元素。 */
        public Builder header(QName name, String text) {
            headers.add(SoapHeader.of(name, text));
            return this;
        }

        /**
         * 添加预置 SOAP Header（可设置 mustUnderstand/role）。
         *
         * @throws IllegalArgumentException {@code header} 为 null
         */
        public Builder header(SoapHeader header) {
            if (header == null) {
                throw new IllegalArgumentException("header must not be null");
            }
            headers.add(header);
            return this;
        }

        /**
         * 完全自定义 Body 内容（writer 只写 {@code soap:Body} 内部内容）；不可与 {@code param()} 组合。
         */
        public Builder payload(SoapPayloadWriter writer) {
            this.payloadWriter = writer;
            return this;
        }

        /**
         * 添加 MTOM 附件；Content-ID 缺失时自动补全 {@code att-<UUID>@soap}，重复 ID 在 build 时报错。
         *
         * @throws IllegalArgumentException {@code attachment} 为 null
         */
        public Builder attachment(SoapAttachment attachment) {
            if (attachment == null) {
                throw new IllegalArgumentException("attachment must not be null");
            }
            attachments.add(attachment);
            return this;
        }

        /**
         * 添加附加 HTTP 请求头；{@code value == null} 表示移除该头。
         *
         * @throws IllegalArgumentException {@code name} 为 null
         */
        public Builder httpHeader(String name, String value) {
            if (name == null) {
                throw new IllegalArgumentException("http header name must not be null");
            }
            if (value == null) {
                httpHeaders.remove(name);
            } else {
                httpHeaders.put(name, value);
            }
            return this;
        }

        /** 批量添加附加 HTTP 请求头；{@code headers} 为 null 时忽略。 */
        public Builder httpHeaders(Map<String, String> headers) {
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    httpHeader(entry.getKey(), entry.getValue());
                }
            }
            return this;
        }

        /** 设置传输进度监听器，可为 null。 */
        public Builder progressListener(ProgressListener progressListener) {
            this.progressListener = progressListener;
            return this;
        }

        /** 设置 one-way 调用（仅校验 HTTP 2xx，不解析响应体）。 */
        public Builder oneWay(boolean oneWay) {
            this.oneWay = oneWay;
            return this;
        }

        /**
         * 构建不可变调用对象；作为 {@code param} 传入的 {@link SoapAttachment} 也会自动归入附件列表。
         *
         * @throws IllegalArgumentException 缺少 operation/payload、payload 与 param 混用，或附件 Content-ID 重复
         */
        public SoapCall build() {
            QName operation;
            if (operationQName != null) {
                operation = operationQName;
            } else if (operationLocal != null && operationLocal.length() > 0) {
                operation = new QName(namespace == null ? "" : namespace, operationLocal);
            } else {
                operation = null;
            }
            if (payloadWriter == null && operation == null) {
                throw new IllegalArgumentException("operation() or payload() is required");
            }
            if (payloadWriter != null && !params.isEmpty()) {
                throw new IllegalArgumentException("payload() cannot be combined with param()");
            }

            LinkedHashMap<String, SoapAttachment> normalizedAttachments = new LinkedHashMap<String, SoapAttachment>();
            for (SoapAttachment attachment : attachments) {
                addAttachment(normalizedAttachments, normalizeAttachment(attachment));
            }

            List<Param> finalParams = new ArrayList<Param>(params.size());
            for (BuilderParam p : params) {
                QName paramName = p.qname != null ? p.qname
                        : new QName(namespace == null ? "" : namespace, p.localName);
                Object value = p.value;
                if (value instanceof SoapAttachment) {
                    SoapAttachment attachment = normalizeAttachment((SoapAttachment) value);
                    addAttachment(normalizedAttachments, attachment);
                    value = attachment;
                }
                finalParams.add(new Param(paramName, value, p.writer));
            }

            return new SoapCall(this, operation, Collections.unmodifiableList(finalParams),
                    Collections.unmodifiableList(new ArrayList<SoapAttachment>(normalizedAttachments.values())));
        }

        private static void ensureName(String name) {
            if (name == null || name.length() == 0) {
                throw new IllegalArgumentException("param name must not be null or empty");
            }
        }

        private static SoapAttachment normalizeAttachment(SoapAttachment attachment) {
            if (attachment == null) {
                throw new IllegalArgumentException("attachment must not be null");
            }
            String id = SoapAttachment.normalizeContentId(attachment.getContentId());
            if (id == null) {
                id = "att-" + UUID.randomUUID().toString() + "@soap";
            }
            if (!id.equals(attachment.getContentId())) {
                return attachment.withContentId(id);
            }
            return attachment;
        }

        private static void addAttachment(Map<String, SoapAttachment> target, SoapAttachment attachment) {
            String id = SoapAttachment.normalizeContentId(attachment.getContentId());
            if (id == null) {
                throw new IllegalArgumentException("attachment contentId must not be null");
            }
            SoapAttachment existing = target.get(id);
            if (existing != null && existing != attachment) {
                throw new IllegalArgumentException("duplicate attachment contentId: " + id);
            }
            target.put(id, attachment);
        }
    }

    private static final class BuilderParam {
        private final QName qname;
        private final String localName;
        private final Object value;
        private final SoapPayloadWriter writer;

        private BuilderParam(QName qname, String localName, Object value, SoapPayloadWriter writer) {
            this.qname = qname;
            this.localName = localName;
            this.value = value;
            this.writer = writer;
        }

        private static BuilderParam local(String name, Object value, SoapPayloadWriter writer) {
            return new BuilderParam(null, name, value, writer);
        }

        private static BuilderParam qname(QName name, Object value, SoapPayloadWriter writer) {
            return new BuilderParam(name, null, value, writer);
        }
    }
}
