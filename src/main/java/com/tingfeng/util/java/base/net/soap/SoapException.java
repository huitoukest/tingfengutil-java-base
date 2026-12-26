package com.tingfeng.util.java.base.net.soap;

import com.tingfeng.util.java.base.support.exception.BaseException;

/**
 * SOAP 层异常统一基类（非受检，继承 {@link BaseException}），涵盖协议校验、信封/MIME 编解码、
 * 附件超限、WSDL 解析、JAXB 不可用及配置错误。
 *
 * <p>子类 {@link SoapFaultException} 专用于服务端返回 SOAP Fault；HTTP 非 2xx 且无 Fault 时
 * 使用 {@link com.tingfeng.util.java.base.net.HttpStatusException}（非本类子类）。</p>
 *
 * @author huitoukest
 */
public class SoapException extends BaseException {

    private static final long serialVersionUID = 1L;

    /** 构造无消息异常。 */
    public SoapException() {
        super();
    }

    /** 构造带消息异常。 */
    public SoapException(String message) {
        super(message);
    }

    /** 构造带消息与原因异常。 */
    public SoapException(String message, Throwable cause) {
        super(message, cause);
    }

    /** 构造带原因异常。 */
    public SoapException(Throwable cause) {
        super(cause);
    }
}
