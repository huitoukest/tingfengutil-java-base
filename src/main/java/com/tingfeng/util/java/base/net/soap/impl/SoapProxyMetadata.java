package com.tingfeng.util.java.base.net.soap.impl;

import com.tingfeng.util.java.base.net.soap.SoapFaultException;
import com.tingfeng.util.java.base.net.soap.SoapOut;
import com.tingfeng.util.java.base.net.soap.annotation.SoapBinding;
import com.tingfeng.util.java.base.net.soap.annotation.SoapFault;
import com.tingfeng.util.java.base.net.soap.annotation.SoapMethod;
import com.tingfeng.util.java.base.net.soap.annotation.SoapParam;
import com.tingfeng.util.java.base.net.soap.annotation.SoapResult;
import com.tingfeng.util.java.base.net.soap.annotation.SoapService;

import javax.xml.namespace.QName;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 由注解派生的 JAXB SOAP 服务接口不可变元数据，通过 {@link ClassValue} 按接口 {@link Class}
 * 缓存，使代理实例无状态且线程安全。
 *
 * <p>默认值约定：绑定风格 document/literal；服务名为接口简名；操作 QName 使用
 * targetNamespace + {@code @SoapMethod.name}（默认方法名）；参数元素名为 {@code arg<index>}、
 * 命名空间为服务 targetNamespace、模式 IN；返回值名默认 {@code <操作名>Result}；
 * SOAP Fault 异常支持 {@code (SoapFault)}、{@code (SoapFaultException)} 与无参 public 构造器。</p>
 *
 * @author huitoukest
 */
public final class SoapProxyMetadata {

    private static final ClassValue<SoapProxyMetadata> CACHE = new ClassValue<SoapProxyMetadata>() {
        @Override
        protected SoapProxyMetadata computeValue(Class<?> type) {
            return new SoapProxyMetadata(type);
        }
    };

    private final Class<?> serviceInterface;
    private final String serviceName;
    private final String targetNamespace;
    private final String endpoint;
    private final String wsdlLocation;
    private final SoapBinding.Style style;
    private final SoapBinding.Use use;
    private final Map<Method, MethodMetadata> methods;

    /**
     * 获取接口的缓存元数据，首次访问时解析注解并构造不可变快照。
     */
    public static SoapProxyMetadata of(Class<?> serviceInterface) {
        return CACHE.get(serviceInterface);
    }

    private SoapProxyMetadata(Class<?> serviceInterface) {
        this.serviceInterface = serviceInterface;
        SoapService service = serviceInterface.getAnnotation(SoapService.class);
        this.serviceName = service != null && !service.name().isEmpty()
                ? service.name() : serviceInterface.getSimpleName();
        this.targetNamespace = service == null ? "" : nvl(service.targetNamespace());
        this.endpoint = service == null ? "" : nvl(service.endpoint());
        this.wsdlLocation = service == null ? "" : nvl(service.wsdlLocation());
        SoapBinding binding = serviceInterface.getAnnotation(SoapBinding.class);
        this.style = binding == null ? SoapBinding.Style.DOCUMENT : binding.style();
        this.use = binding == null ? SoapBinding.Use.LITERAL : binding.use();

        Map<Method, MethodMetadata> map = new LinkedHashMap<Method, MethodMetadata>();
        for (Method method : serviceInterface.getMethods()) {
            if (method.getDeclaringClass() == Object.class || method.isSynthetic() || method.isBridge()) {
                continue;
            }
            map.put(method, new MethodMetadata(method, this));
        }
        this.methods = Collections.unmodifiableMap(map);
    }

    public Class<?> getServiceInterface() {
        return serviceInterface;
    }

    public String getServiceName() {
        return serviceName;
    }

    public String getTargetNamespace() {
        return targetNamespace;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getWsdlLocation() {
        return wsdlLocation;
    }

    public SoapBinding.Style getStyle() {
        return style;
    }

    public SoapBinding.Use getUse() {
        return use;
    }

    /**
     * 查找方法的不可变元数据；未知方法（含 {@code Object} 方法）抛 {@link IllegalArgumentException}。
     */
    public MethodMetadata getMethod(Method method) {
        MethodMetadata metadata = methods.get(method);
        if (metadata == null) {
            throw new IllegalArgumentException("Unknown service method: " + method);
        }
        return metadata;
    }

    /**
     * 返回接口所有服务方法的不可变映射。
     */
    public Map<Method, MethodMetadata> getMethods() {
        return methods;
    }

    /**
     * 单个服务方法的元数据：操作/包装 QName、SOAP action、oneWay 标志、
     * 生效绑定风格、结果元素名称及参数与异常映射（均为不可变集合）。
     */
    public static final class MethodMetadata {
        private final Method method;
        private final QName operationQName;
        private final String action;
        private final boolean oneWay;
        private final SoapBinding.Style style;
        private final SoapBinding.Use use;
        private final String resultLocalName;
        private final String resultNamespace;
        private final boolean explicitResult;
        private final List<ParamMetadata> params;
        private final List<FaultMapping> faultMappings;

        private MethodMetadata(Method method, SoapProxyMetadata service) {
            this.method = method;
            SoapMethod soapMethod = method.getAnnotation(SoapMethod.class);
            String opName = soapMethod != null && !soapMethod.name().isEmpty()
                    ? soapMethod.name() : method.getName();
            this.operationQName = new QName(service.targetNamespace, opName);
            this.action = soapMethod == null ? "" : nvl(soapMethod.action());
            this.oneWay = soapMethod != null && soapMethod.oneWay();
            SoapBinding binding = method.getAnnotation(SoapBinding.class);
            this.style = binding == null ? service.style : binding.style();
            this.use = binding == null ? service.use : binding.use();
            SoapResult result = method.getAnnotation(SoapResult.class);
            this.explicitResult = result != null && !result.name().isEmpty();
            this.resultLocalName = explicitResult ? result.name() : opName + "Result";
            this.resultNamespace = result != null && !result.namespace().isEmpty()
                    ? result.namespace() : service.targetNamespace;

            Type[] genericTypes = method.getGenericParameterTypes();
            Class<?>[] parameterTypes = method.getParameterTypes();
            java.lang.annotation.Annotation[][] paramAnnotations = method.getParameterAnnotations();
            List<ParamMetadata> list = new ArrayList<ParamMetadata>(parameterTypes.length);
            for (int i = 0; i < parameterTypes.length; i++) {
                SoapParam annotation = null;
                for (java.lang.annotation.Annotation a : paramAnnotations[i]) {
                    if (a instanceof SoapParam) {
                        annotation = (SoapParam) a;
                        break;
                    }
                }
                String name = annotation != null && !annotation.name().isEmpty()
                        ? annotation.name() : "arg" + i;
                String ns = annotation != null && !annotation.namespace().isEmpty()
                        ? annotation.namespace() : service.targetNamespace;
                boolean header = annotation != null && annotation.header();
                SoapParam.Mode mode = annotation == null ? SoapParam.Mode.IN : annotation.mode();
                list.add(new ParamMetadata(i, name, new QName(ns, name), header, mode,
                        parameterTypes[i], genericTypes[i]));
            }
            this.params = Collections.unmodifiableList(list);

            List<FaultMapping> faults = new ArrayList<FaultMapping>();
            for (Class<?> exceptionType : method.getExceptionTypes()) {
                if (!Throwable.class.isAssignableFrom(exceptionType)
                        || exceptionType.getAnnotation(SoapFault.class) == null) {
                    continue;
                }
                FaultMapping mapping = FaultMapping.forType(exceptionType);
                if (mapping != null) {
                    faults.add(mapping);
                }
            }
            this.faultMappings = Collections.unmodifiableList(faults);
        }

        public Method getMethod() {
            return method;
        }

        public QName getOperationQName() {
            return operationQName;
        }

        public String getOperationLocalName() {
            return operationQName.getLocalPart();
        }

        public String getAction() {
            return action;
        }

        public boolean isOneWay() {
            return oneWay;
        }

        public SoapBinding.Style getStyle() {
            return style;
        }

        public SoapBinding.Use getUse() {
            return use;
        }

        /**
         * 返回 {@code @SoapResult} 指定的结果元素 QName（或默认 {@code <操作名>Result}）。
         */
        public QName getResultQName() {
            return new QName(resultNamespace, resultLocalName);
        }

        public String getResultLocalName() {
            return resultLocalName;
        }

        public String getResultNamespace() {
            return resultNamespace;
        }

        public boolean isExplicitResult() {
            return explicitResult;
        }

        public List<ParamMetadata> getParams() {
            return params;
        }

        public List<FaultMapping> getFaultMappings() {
            return faultMappings;
        }
    }

    /**
     * 单个参数元数据：方法下标、元素 QName、是否为 Header、IN/OUT/INOUT 模式及原始/泛型类型。
     */
    public static final class ParamMetadata {
        private final int index;
        private final String name;
        private final QName elementQName;
        private final boolean header;
        private final SoapParam.Mode mode;
        private final Class<?> rawType;
        private final Type genericType;

        private ParamMetadata(int index, String name, QName elementQName, boolean header,
                              SoapParam.Mode mode, Class<?> rawType, Type genericType) {
            this.index = index;
            this.name = name;
            this.elementQName = elementQName;
            this.header = header;
            this.mode = mode;
            this.rawType = rawType;
            this.genericType = genericType;
        }

        public int getIndex() {
            return index;
        }

        public String getName() {
            return name;
        }

        public QName getElementQName() {
            return elementQName;
        }

        public boolean isHeader() {
            return header;
        }

        public SoapParam.Mode getMode() {
            return mode;
        }

        public Class<?> getRawType() {
            return rawType;
        }

        public Type getGenericType() {
            return genericType;
        }

        /**
         * 对 {@code SoapOut<T>} 参数解析实际类型参数 {@code T}（嵌套泛型取原始类型），
         * 无法解析时回退为 {@link String}。
         */
        public Class<?> getOutValueType() {
            if (genericType instanceof java.lang.reflect.ParameterizedType) {
                Type arg = ((java.lang.reflect.ParameterizedType) genericType).getActualTypeArguments()[0];
                if (arg instanceof Class<?>) {
                    return (Class<?>) arg;
                }
                if (arg instanceof java.lang.reflect.ParameterizedType) {
                    Type raw = ((java.lang.reflect.ParameterizedType) arg).getRawType();
                    if (raw instanceof Class<?>) {
                        return (Class<?>) raw;
                    }
                }
            }
            return String.class;
        }

        /**
         * 参数类型是否为 {@link SoapOut} 持有者（OUT/INOUT 输出回填用）。
         */
        public boolean isOutHolder() {
            return SoapOut.class.isAssignableFrom(rawType);
        }
    }

    /**
     * {@code @SoapFault} 注解异常到 SOAP Fault 的构造器映射；按
     * {@code (SoapFault)} &gt; {@code (SoapFaultException)} &gt; 无参顺序选取 public 构造器。
     */
    public static final class FaultMapping {
        private static final int CONSTRUCTOR_SOAP_FAULT = 1;
        private static final int CONSTRUCTOR_SOAP_FAULT_EXCEPTION = 2;
        private static final int CONSTRUCTOR_NO_ARG = 3;

        private final Class<? extends Throwable> exceptionType;
        private final Constructor<?> constructor;
        private final int kind;

        private FaultMapping(Class<? extends Throwable> exceptionType, Constructor<?> constructor, int kind) {
            this.exceptionType = exceptionType;
            this.constructor = constructor;
            this.kind = kind;
        }

        public Class<? extends Throwable> getExceptionType() {
            return exceptionType;
        }

        /**
         * 调用选定的构造器实例化映射异常；实例化失败抛 {@link IllegalStateException}。
         */
        public Throwable create(com.tingfeng.util.java.base.net.soap.SoapFault fault,
                                SoapFaultException exception) {
            try {
                if (kind == CONSTRUCTOR_SOAP_FAULT) {
                    return (Throwable) constructor.newInstance(fault);
                }
                if (kind == CONSTRUCTOR_SOAP_FAULT_EXCEPTION) {
                    return (Throwable) constructor.newInstance(exception);
                }
                return (Throwable) constructor.newInstance();
            } catch (Exception e) {
                throw new IllegalStateException("Unable to instantiate mapped SOAP fault exception "
                        + exceptionType.getName(), e);
            }
        }

        /**
         * 按构造器签名优先级查找可用映射；无匹配 public 构造器返回 {@code null}（退化为原始异常）。
         */
        @SuppressWarnings("unchecked")
        private static FaultMapping forType(Class<?> type) {
            Class<? extends Throwable> exceptionType = (Class<? extends Throwable>) type;
            try {
                return new FaultMapping(exceptionType,
                        type.getConstructor(com.tingfeng.util.java.base.net.soap.SoapFault.class),
                        CONSTRUCTOR_SOAP_FAULT);
            } catch (NoSuchMethodException ignored) {
                // 尝试下一种构造器签名
            }
            try {
                return new FaultMapping(exceptionType,
                        type.getConstructor(SoapFaultException.class), CONSTRUCTOR_SOAP_FAULT_EXCEPTION);
            } catch (NoSuchMethodException ignored) {
                // 尝试下一种构造器签名
            }
            try {
                return new FaultMapping(exceptionType, type.getConstructor(), CONSTRUCTOR_NO_ARG);
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}
