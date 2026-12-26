package com.tingfeng.util.java.base.net.soap.jaxb;

import com.tingfeng.util.java.base.net.soap.SoapOut;
import com.tingfeng.util.java.base.net.soap.annotation.SoapFault;
import com.tingfeng.util.java.base.net.soap.annotation.SoapMethod;
import com.tingfeng.util.java.base.net.soap.annotation.SoapParam;
import com.tingfeng.util.java.base.net.soap.annotation.SoapResult;
import com.tingfeng.util.java.base.net.soap.annotation.SoapService;

import javax.activation.DataHandler;
import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlMimeType;
import javax.xml.bind.annotation.XmlRootElement;
import javax.xml.bind.annotation.XmlType;
import javax.xml.namespace.QName;
import java.util.Arrays;

/**
 * Shared JAXB models and annotated service interfaces for the Lane D tests.
 *
 * @author huitoukest
 */
public final class JaxbTestModels {

    public static final String NS = "http://example.com/jaxbtest";

    private JaxbTestModels() {
    }

    public enum Status {
        NEW, DONE
    }

    @XmlRootElement(name = "order", namespace = NS)
    @XmlType(name = "Order", namespace = NS, propOrder = {"id", "customer", "status", "tags", "payload", "qname"})
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class Order {
        @XmlElement(name = "id", namespace = NS)
        public int id;

        @XmlElement(name = "customer", namespace = NS)
        public Customer customer;

        @XmlElement(name = "status", namespace = NS)
        public Status status;

        @XmlElement(name = "tag", namespace = NS)
        public byte[] tags;

        @XmlElement(name = "payload", namespace = NS)
        @XmlMimeType("application/octet-stream")
        public DataHandler payload;

        @XmlElement(name = "qname", namespace = NS)
        public QName qname;

        public Order() {
        }

        public Order(int id, String customerName, Status status) {
            this.id = id;
            this.customer = new Customer(customerName);
            this.status = status;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof Order)) {
                return false;
            }
            Order other = (Order) obj;
            return id == other.id
                    && status == other.status
                    && eq(customer == null ? null : customer.name, other.customer == null ? null : other.customer.name)
                    && Arrays.equals(tags, other.tags)
                    && eq(qname, other.qname);
        }

        @Override
        public int hashCode() {
            return id * 31 + (customer == null ? 0 : customer.name.hashCode());
        }

        @Override
        public String toString() {
            return "Order{id=" + id + ", customer=" + (customer == null ? null : customer.name)
                    + ", status=" + status + ", tags=" + (tags == null ? null : tags.length)
                    + ", qname=" + qname + '}';
        }

        private static boolean eq(Object a, Object b) {
            return a == null ? b == null : a.equals(b);
        }
    }

    @XmlType(name = "Customer", namespace = NS)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class Customer {
        @XmlElement(name = "name", namespace = NS)
        public String name;

        public Customer() {
        }

        public Customer(String name) {
            this.name = name;
        }
    }

    @XmlRootElement(name = "trace", namespace = NS)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class TraceHeader {
        @XmlElement(name = "requestId", namespace = NS)
        public String requestId;

        public TraceHeader() {
        }

        public TraceHeader(String requestId) {
            this.requestId = requestId;
        }
    }

    @XmlRootElement(name = "orderResponse", namespace = NS)
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class OrderResponse {
        @XmlElement(name = "order", namespace = NS)
        public Order order;

        public OrderResponse() {
        }

        public OrderResponse(Order order) {
            this.order = order;
        }
    }

    @SoapFault
    public static class OrderFaultException extends Exception {
        private static final long serialVersionUID = 1L;
        private final com.tingfeng.util.java.base.net.soap.SoapFault soapFault;

        public OrderFaultException(com.tingfeng.util.java.base.net.soap.SoapFault fault) {
            super(fault == null ? "order fault" : fault.getReason());
            this.soapFault = fault;
        }

        public com.tingfeng.util.java.base.net.soap.SoapFault getSoapFault() {
            return soapFault;
        }
    }

    @SoapService(targetNamespace = NS, endpoint = "http://example.com/annotated-endpoint")
    public interface OrderService {

        @SoapMethod(name = "echo", action = "urn:echo")
        @SoapResult(name = "echoResult")
        String echo(@SoapParam(name = "message") String message,
                    @SoapParam(name = "auth", header = true) String auth);

        @SoapMethod(name = "createOrder", action = "urn:createOrder")
        OrderResponse createOrder(@SoapParam(name = "request") Order request,
                                  @SoapParam(name = "trace", header = true) TraceHeader trace,
                                  @SoapParam(name = "status", mode = SoapParam.Mode.OUT) SoapOut<String> status,
                                  @SoapParam(name = "version", mode = SoapParam.Mode.INOUT) SoapOut<Integer> version)
                throws OrderFaultException;

        @SoapMethod(name = "notify", oneWay = true)
        void notify(@SoapParam(name = "event") String event);

        @SoapMethod(name = "uploadBinary")
        String uploadBinary(@SoapParam(name = "file") com.tingfeng.util.java.base.net.soap.SoapAttachment file);
    }

    public interface PlainService {
        @SoapMethod(name = "ping")
        String ping(@SoapParam(name = "value") String value);
    }
}
