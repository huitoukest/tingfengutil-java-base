package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.net.HttpHeaders;

/**
 * 服务端响应包含 SOAP Fault（{@code soap:Fault}）时抛出，属于 {@link SoapException} 子类。
 *
 * <p>即使 HTTP 状态码非 2xx，只要有合法 SOAP Fault 就优先抛出本异常而非
 * {@link com.tingfeng.util.java.base.net.HttpStatusException}；无 Fault 的 HTTP 错误由后者表示，
 * 协议/编解码/配置错误由 {@link SoapException} 表示。JAXB 代理会按 {@code @SoapFault} 尝试映射为用户自定义异常。</p>
 *
 * @author huitoukest
 */
public class SoapFaultException extends SoapException {

    private static final long serialVersionUID = 1L;

    private final SoapFault fault;
    private final int httpStatus;
    private final HttpHeaders httpHeaders;

    /**
     * 构造不带 HTTP 状态信息的 Fault 异常（{@link #getHttpStatus()} 为 {@code 0}）。
     */
    public SoapFaultException(SoapFault fault) {
        this(fault, 0, HttpHeaders.empty());
    }

    /**
     * 构造携带 HTTP 状态码与响应头的 Fault 异常（消息取 reason，缺省回退到 code）。
     */
    public SoapFaultException(SoapFault fault, int httpStatus, HttpHeaders httpHeaders) {
        super(buildMessage(fault));
        this.fault = fault;
        this.httpStatus = httpStatus;
        this.httpHeaders = httpHeaders == null ? HttpHeaders.empty() : httpHeaders;
    }

    /** 归一化后的 SOAP Fault 详情，可为 null。 */
    public SoapFault getFault() {
        return fault;
    }

    /** 关联响应的 HTTP 状态码；无响应上下文时为 {@code 0}。 */
    public int getHttpStatus() {
        return httpStatus;
    }

    /** 关联响应的 HTTP 头；永不为 null。 */
    public HttpHeaders getHttpHeaders() {
        return httpHeaders;
    }

    private static String buildMessage(SoapFault fault) {
        if (fault == null) {
            return "SOAP fault";
        }
        String reason = fault.getReason();
        if (reason == null || reason.length() == 0) {
            reason = fault.getCode();
        }
        return "SOAP fault: " + (reason == null ? "" : reason);
    }
}
