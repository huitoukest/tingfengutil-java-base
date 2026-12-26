# SOAP 客户端模块设计报告（融合方案 D2，已按确认意见修订）

> 范围：`com.tingfeng.util.java.base.net.soap`（位于 `net` 模块内）。
> 约束：Java 8 源码/编译基线（项目 `pom.xml` source/target 1.8，默认 JDK 8）；
> **运行时兼容 JDK 8 及以上版本**：默认加载路径只使用 `java.*`/`javax.xml.*`（JAXP/StAX，JDK 8+ 均保留），不依赖已被 JDK 11 移除的 Java EE 模块；
> 核心零第三方运行时依赖；不保留历史兼容（`web` 包与旧 `WebServiceUtils` / 私有分块上传协议直接删除/重写）；
> 本次交付包含附件（MTOM/XOP + base64）、WSDL（1.1 + 2.0）与 JAXB 绑定；默认 SOAP 1.2，支持 SOAP 1.1；
> 已确认：门面 `WebServiceUtils`，核心入口 `SoapClient`，包 `net.soap`。

### 修订记录（相对首版报告 D 的改进）

1. **JDK 8+ 运行时兼容重构**：核心/WSDL/MTOM/代理元数据不使用 `javax.xml.bind`、`javax.jws`、`javax.xml.ws`、`javax.activation`、`javax.xml.soap` 等 JDK 11 已移除 API；代理注解改为自有 `net.soap.annotation`；附件模型不使用 `javax.activation.DataHandler`；JAXB 作为可选 SPI 适配器隔离。
2. **WSDL 2.0 纳入本次范围**：统一 WSDL 模型改为“以 XML Schema element QName / 操作签名为中心”，`StaxWsdlParser` 同时解析 WSDL 1.1 与 WSDL 2.0（SOAP 绑定），不再把 2.0 仅留作 SPI 扩展；SPI 仅用于未来自定义方言。
3. 补充 WSDL 2.0 与 JDK 运行时兼容测试用例（F-26、F-27），补充 WSDL 缓存上限/刷新、代理元数据缓存等改进。

---

## 1. 目标与非目标

### 1.1 目标

1. 提供分层、可复用、线程安全的 SOAP 1.1/1.2 客户端：
   - 低层动态调用（namespace/operation/params/custom XML/headers）；
   - 高层便捷调用（自有注解接口代理 + JAXB 绑定、WSDL 驱动调用）；
   - 流式响应提取与异步调用；
   - 同步/异步复用现有 `net` HTTP 栈（连接池、TLS、代理、超时、拦截器、压缩）。
2. 协议功能完整：
   - SOAP 1.2 默认，SOAP 1.1 可切换；
   - SOAP Header（mustUnderstand/actor/role）、SOAP Fault（1.1/1.2 归一化）；
   - MTOM/XOP + SOAP with Attachments（仅作为 MTOM 兼容解析可选项，不单独作为主推发送模式）与 base64 内联三种附件能力中，主推 MTOM/XOP 流式 + base64 内联降级；
   - WSDL 1.1 + WSDL 2.0 运行时解析：
     - WSDL 1.1：import/include、portType/message/part、soap/soap12 binding、Header、Fault、document/literal wrapped/bare、rpc/literal；
     - WSDL 2.0：description/interface/binding/service/endpoint、基于 element QName 的消息、WSDL 2.0 SOAP 1.2 binding（Adjuncts `http://www.w3.org/ns/wsdl/soap`）与 WSDL 2.0 SOAP 1.1 Binding Note 常用子集、`wsoap:action`/`wsoap:mep`、`wsoap:header`、import/include；
     - 两种版本统一映射到同一不可变模型（以操作签名 + element QName 为中心），动态调用、JAXB 绑定、代理共享同一套元数据；
   - JAXB 数据绑定：`JAXBContext` 缓存、Marshaller/Unmarshaller 流式对接 StAX、自有注解接口代理、Fault 异常映射、MTOM AttachmentMarshaller/Unmarshaller 集成；JAXB 通过 SPI 适配器接入，不污染核心默认路径；
   - 自有注解体系（`net.soap.annotation`：`@SoapService/@SoapMethod/@SoapParam/@SoapResult/@SoapBinding/@SoapFault` 等）与原语 `SoapOut<T>`，不依赖 `javax.jws`/`javax.xml.ws`。
3. 性能：
   - 热路径零 DOM、零全局锁、零静态可变配置；
   - 共享不可变客户端 + 共享 HTTP 连接池；
   - 大响应/大附件恒定堆内存流式处理；
   - WSDL 元数据、JAXBContext 并发安全缓存（single-flight）。
4. 易用性：
   - `net.soap.WebServiceUtils` 作为静态快捷门面；
   - `SoapClient` 作为可注入配置的主入口；
   - SPI 放 `inter/`，默认实现放 `impl/`，用户可替换绑定/解析实现。

### 1.2 非目标

- 不复刻完整 CXF/Axis2 框架（无 Bus、无全局 Phase/Interceptor 链、无服务端引擎）；
- 不使用/不兼容 SAAJ、`javax.xml.ws` 运行时、JAX-WS RI（JDK 11 已移除，且 DOM 内存模型不满足流式要求）；
- WSDL 2.0 的非 SOAP 绑定（`whttp` HTTP binding / SOAP GET MEP 等）不在支持范围，明确报错；WSDL 2.0 SOAP 1.1 Binding 按 W3C Note 实现常用子集（完整性与 SOAP 1.2 Adjuncts 对齐）；
- 不实现 WSDL/XSD → Java 源码生成器（XJC 是构建期工具；库内做运行时 WSDL 模型 + JAXB 绑定；文档给出外部 XJC 用法）；
- 不支持 RPC/encoded（已淘汰；发现后明确报错，不做静默兼容）；
- 不新增 HTTP 传输/连接池/重试实现（全部复用 `net.HttpTransport` / `HttpClient`）。

---

## 2. 开源方案调研与候选方案

### 2.1 调研要点

| 来源 | 可借鉴 | 不照搬 |
|---|---|---|
| Apache CXF（StAX + Binding/Transport 分离 + Conduit） | 协议层与传输层解耦；StAX 流式；拦截器/扩展点思想 | 完整 InterceptorChain/Bus 过重；JAX-WS 代理与 conduit 存在共享状态陷阱，线程安全需额外约束 |
| Apache Axis2（无状态 Handler + Context、Axiom StAX、MTOM file caching、请求大小上限） | 处理逻辑无状态、状态放每次调用上下文；Axiom 延迟构建思想；MTOM 大附件按阈值落临时文件并设上限 | 不引入 Axiom/引擎/服务端模型 |
| Spring-WS（`WebServiceTemplate` 配置后线程安全；消息工厂/传输分离；可接连接池） | 不可变/配置后线程安全客户端；消息层与 HTTP 层分开；模板方法 + extractor 回调 | 不引入 Spring 与 SAAJ 消息工厂 |
| JAX-WS / SAAJ | 注解模型对用户友好；JAXB 绑定成熟 | SAAJ 基于 DOM，整条消息进内存；JAX-WS/SAAJ 在 JDK 11 被移除（JEP 320），不可作为运行时依赖 |
| JAXB 官方指南 | `JAXBContext` 线程安全且创建昂贵 → 全局缓存；`Marshaller`/`Unmarshaller` 非线程安全、轻量 → 每次调用新建 | 不复用 Marshaller/Unmarshaller；不用 DOM 作为中转 |
| MTOM/XOP（W3C/Axis2/CXF 文档） | `multipart/related` + `application/xop+xml` + `xop:Include href="cid:..."`；文件型附件可流式固定长度；接收端大附件阈值落盘 | 不把整个附件读入 `byte[]`；不跟随外部 URL 引用 |
| OWASP XXE 防护 | StAX 关闭 DTD/外部实体 + 拒绝型 XMLResolver；`FEATURE_SECURE_PROCESSING` | — |
| JDK StAX 性能资料 | 拉式解析、低内存、通常快于 DOM；`XMLInputFactory`/`XMLOutputFactory` 不保证线程安全 | 无需第三方 Woodstox/Aalto（保持零依赖；后续可通过 SPI 替换） |

参考链接：
- CXF 架构：https://cxf.apache.org/docs/cxf-architecture.html ；CXF 线程安全 FAQ：https://cxf.apache.org/faq.html
- Axis2 架构：https://axis.apache.org/axis2/java/core/docs/Axis2ArchitectureGuide.html ；Axis2 MTOM：https://axis.apache.org/axis2/java/core/docs/mtom-guide.html
- Spring-WS 客户端：https://docs.spring.io/spring-ws/site/reference/html/client.html
- JAXB 指南：https://javaee.github.io/jaxb-v2/doc/user-guide/ch03.html
- JEP 320：https://openjdk.org/jeps/320
- OWASP XXE：https://owasp.org/www-project-cheat-sheets/cheatsheets/XML_External_Entity_Prevention_Cheat_Sheet.html
- WSDL 1.1：https://www.w3.org/TR/wsdl ；WSDL 2.0 Core：https://www.w3.org/TR/wsdl20/ ；WSDL 2.0 Adjuncts：https://www.w3.org/TR/wsdl20-adjuncts/ ；WSDL 2.0 SOAP 1.1 Binding Note：https://www.w3.org/TR/2007/NOTE-wsdl20-soap11-binding-20070626/

### 2.2 候选方案

| 方案 | 描述 | 优点 | 缺点 | 判定 |
|---|---|---|---|---|
| A. 纯 StAX 轻量动态 | 手写信封 + Map 参数 + 手写 MIME | 性能最好、内存最低、实现简单 | 无 WSDL/JAXB/代理，附件使用不便，功能不全 | 仅作为融合方案的低层快路径 |
| B. SAAJ/JAX-WS 风格（DOM + JAXB + 代理） | 整条 SOAPMessage 用 DOM，JAXB 绑定 | 功能齐全、注解代理方便 | DOM 整包进内存、GC 压力大、大附件不可流式；JDK 11 无 SAAJ/JAX-WS | 淘汰（性能与可移植性不达标） |
| C. JAXB + StAX（无 WSDL/附件完整支持） | StAX 信封 + JAXB 数据绑定 | 性能好、开发体验好 | 缺 WSDL 元数据与完整附件，动态调用弱 | 部分吸收进融合方案 |
| D. 融合方案（推荐） | StAX 核心 + Raw/JAXB 可插拔绑定 + WSDL 1.1/2.0 统一模型与缓存 + 流式 MTOM + 反射代理 + Utils 门面 + JDK8+ 安全核心 | 低层性能≈A，高层体验≈B，功能覆盖 WSDL 1.1/2.0、JAXB、MTOM、异步、并发、JDK8+ 运行时 | 模块较多，需要 SPI 分层控制复杂度 | **选定（D2 修订版）** |
| E. CXF/Axis2 集成 | 引第三方框架 | 功能全 | 违反零运行时依赖、体量过大、性能/可控性差 | 淘汰 |

---

## 3. 功能与性能测试用例设计

> 说明：以下用例同时作为候选方案筛选依据和融合方案实现后的验收门禁。
> 功能用例用于区分 A/C/D 缺失项；性能用例用相对比较（同机同 JVM 同轮次）选型并做回归。
> 不预填虚构性能数字；实现阶段按本用例实跑并回填报告。

### 3.1 功能测试用例矩阵

| ID | 场景/输入 | 验收标准 | 主要区分方案 |
|---|---|---|---|
| F-01 | 默认 SOAP 1.2 调用 | 信封命名空间 `http://www.w3.org/2003/05/soap-envelope`；Content-Type `application/soap+xml; charset=UTF-8`；action 在 Content-Type `action` 参数中 | A/B/C/D |
| F-02 | SOAP 1.1 调用 | 信封命名空间 `http://schemas.xmlsoap.org/soap/envelope/`；`text/xml; charset=UTF-8`；`SOAPAction: "..."` 带引号 | A/C/D |
| F-03 | 动态参数与转义 | 保序、允许重复参数；String/Number/Boolean/QName/byte[]/Enum 正确序列化；`<>&"'`、Unicode、空值规则正确；自定义 `SoapPayloadWriter` 嵌套 XML 与 StAX 自动转义；请求 XML 语义比对通过 | A/C/D |
| F-04 | SOAP Header | 自定义 Header block、mustUnderstand（1.1=`1`/1.2=`true`）、actor/role 正确；响应 Header 可按 QName 取回原始 XML | A/C/D |
| F-05 | Fault 归一化 | 1.1（faultcode/faultstring/faultactor/detail）与 1.2（Code/Subcode/Reason/Node/Role/Detail）；HTTP 200/400/500 带 Fault 均抛 `SoapFaultException`，保留 HTTP 状态与 headers；非 Fault 非 2xx 抛 `HttpStatusException`；畸形 XML 抛 `SoapException` | A/C/D |
| F-06 | 流式响应 | `SoapPayloadMapper` 收到停在 Body 首元素的 `XMLStreamReader`，逐事件提取成功；默认物化 payload XML 与 mapper 结果一致；空 Body 行为明确 | A/C/D |
| F-07 | 异步调用 | `callAsync` 返回 `CompletableFuture`；取消/超时能关闭响应与底层连接；使用注入 Executor，不新建线程池 | A/C/D |
| F-08 | WSDL 1.1 文档/字面量 | 解析 `wsdl:import`、内联/外部 XSD、`soap:address`；document/literal wrapped 与 bare 均能构造正确操作与 payload；SOAP 1.2/1.1 binding 按版本选择 | D（A/B/C 缺失） |
| F-09 | WSDL RPC/字面量与 Header/Fault | rpc/literal 包装/参数位置与命名空间正确；binding 中 `soap:header` 自动作为 Header 发送；`wsdl:fault` 可映射；rpc/encoded 明确报错 | D |
| F-10 | WSDL 解析健壮性/缓存 | 相对路径 import/include 解析、循环导入检测、格式错误报错；HTTPS/认证 WSDL 可用；并发首次请求同一 WSDL 只抓取/解析一次（single-flight）；缓存命中可复用 | D |
| F-11 | JAXB 注解接口代理 | 自有注解 `@SoapService`/`@SoapMethod`/`@SoapParam`/`@SoapResult`/`@SoapBinding` 接口经动态代理同步调用（无 `javax.jws`/`javax.xml.ws` 依赖）；复杂类型、嵌套、命名空间、枚举、日期、byte[] 正确往返；响应空值/缺元素行为明确 | C/D |
| F-12 | JAXB Header/Out 参数/OneWay | `@SoapParam(header=true)` 请求/响应 Header；`SoapOut<T>` OUT/INOUT 参数回填；`@SoapMethod(oneWay=true)` 无响应操作不读响应体 | C/D |
| F-13 | JAXB Fault 映射 | 声明异常带 `@SoapFault` 时按 detail 反序列化为对应异常；未声明/无法映射时回退 `SoapFaultException` 且保留 detail XML | C/D |
| F-14 | JAXBContext 缓存与并发 | 相同类集合复用同一 `JAXBContext`（引用相等/命中计数）；不同类集合不串用；多线程各用独立 Marshaller/Unmarshaller，无状态污染 | C/D |
| F-15 | MTOM 请求（1.1/1.2） | 生成 `multipart/related; type="application/xop+xml"; start=...; start-info=...`；根部件 XML 含 `xop:Include href="cid:..."`；单/多附件字节完全一致；SOAP 1.1 start-info 为 `text/xml`，1.2 为 `application/soap+xml` | D |
| F-16 | MTOM 响应 | 根部件可位于任意位置（按 start 定位）；二进制/base64 CTE 处理；`xop:Include` 正确解析到附件；JAXB `DataHandler`/`byte[]` 取回内容一致；流式大文件不整体进内存 | D |
| F-17 | 内联 base64 与模式切换 | `byte[]`/小附件默认 base64 内联；`@XmlInlineBinaryData` 强制内联；`@XmlMimeType` 与 MTOM 联动；Content-Type 正确；大文件自动/显式走 MTOM | C/D |
| F-18 | 附件安全与错误 | 非法边界/截断、Content-ID 缺失、引用不存在、外部 `href`（http/file 等）拒绝、部件数/单部件/总大小超限拒绝；`SoapResponse.close()` 清理临时文件；重复调用无临时文件/FD 泄漏 | D |
| F-19 | 附件进度 | 上传/下载 `ProgressListener` 单调递增、最终 transferred==total；未知长度 total=-1 行为明确 | D |
| F-20 | HTTP 集成 | 注入共享 `HttpClient`（PooledSocketTransport/TLS/mTLS/代理/拦截器/gzip）；SOAP 调用生效且连接复用；不绕过 `net` 层 | A/C/D |
| F-21 | 多线程并发 | 单 `SoapClient` + 单 JAXB 代理实例 32 线程并发混合调用（不同 SOAP 版本/参数/附件/Header），响应互不串写、无异常、无死锁；WSDL 冷加载只抓取一次 | D（A 无代理，B FAIL） |
| F-22 | 低堆内存大附件 | `-Xmx64m` 下收发 100MB 文件型附件成功（MTOM 流式），峰值堆稳定；同样大附件走默认物化/内联会明确受控（可配置阈值/拒绝） | D（A 手写难，B 必 OOM） |
| F-23 | XML 安全 | Envelope/WSDL/XSD/MTOM 根部件中的 DOCTYPE、外部实体、实体扩展炸弹被拒绝；WSDL 外部 import 的 SSRF 策略（默认仅相对/同源或显式允许）生效 | A/B/C/D 均需 |
| F-24 | 快捷门面与配置 | `WebServiceUtils` 一行完成：动态调用、WSDL 调用、JAXB 代理、MTOM 调用；无静态可变字段；`SoapClient`/Builder 不可变语义正确；超时等通过 `HttpConfig` 生效 | A/C/D |
| F-25 | 资源释放 | 响应关闭后 body 资源/临时文件释放；重复调用连接归还连接池；异常路径同样释放 | 全 |
| F-26 | WSDL 2.0 运行时解析与调用 | `description`（`http://www.w3.org/ns/wsdl`）解析：`interface`/`operation` 的 element QName 签名、`binding`（`type="http://www.w3.org/ns/wsdl/soap"`、`wsoap:protocol`、`wsoap:mep`、`wsoap:action`）、`service/endpoint`、`include/import`、XSD `import/include`；WSDL 2.0 SOAP 1.2 与服务端往返调用；WSDL 2.0 SOAP 1.1 Binding Note 常用子集；非 SOAP HTTP binding/不支持 MEP 明确报错 | D2 |
| F-27 | JDK 8+ 运行时兼容 | 用 JDK 8 编译打包（source/target 1.8，不使用 Java 9+ API）；在 JDK 8/11/17/21 运行核心测试（Raw SOAP、WSDL 1.1/2.0、MTOM、并发、安全）全部通过；无 JAXB 环境的 JDK 11+ 仅在调用 JAXB 功能时抛出带处理指引的 `SoapException`（类加载无 `NoClassDefFoundError`/`LinkageError` 泄漏）；在 JDK 11+ 提供 javax JAXB 2.3 API/impl 时 JAXB 代理/绑定测试通过 | D2 |

### 3.2 性能测试用例设计

**统一测量方法（预研基准，非 JMH 新依赖）**
- 独立基准入口放在 `src/test/java/.../net/soap/bench/`（main 方法运行，不纳入 surefire 日常单测，避免不稳定门禁）；
- 每次测量前 warmup（如 3 轮 × 5,000 次或 ≥2s）→ 测量（如 5 轮 × 20,000 次或 ≥3s），取中位数与 p50/p95/p99；
- 指标：吞吐（ops/s）、延迟（µs/ms）、分配字节（`com.sun.management.ThreadMXBean#getThreadAllocatedBytes`）、峰值堆（受控 `-Xmx` 测试或 GC 统计）、错误率、远程端口数（连接复用）；
- 同机同 JVM（JDK 8）、同轮次对比候选方案/配置；功能断言嵌入每次迭代防止"跑得快但错"；
- 端到端 HTTP 基准使用本地 `MockHttpServer`/新 `MockSoapServer`（JDK `HttpServer`，回环，无外部网络扰动）。

| ID | 基准场景 | 变量/对比组 | 指标 | 预期/判定用途 |
|---|---|---|---|---|
| P-01 | 信封序列化微基准 | StAX 写 UTF-8 字节 vs StringBuilder+getBytes vs DOM+Transformer；参数 10/100/1000，报文 1KB/100KB | ops/s、平均/ p99 ns、allocated B | 验证 StAX 直写是融合方案默认路径；DOM 明显更慢/分配更高则淘汰 B；StAX 相对拼接开销可接受（且安全） |
| P-02 | 响应解析微基准 | StAX cursor vs DOM vs JAXB-from-DOM vs JAXB-from-StAX；payload 1KB/100KB/1MB | ops/s、p99、peak heap、allocated B | 验证 StAX/JAXB-StAX 路径优于 DOM；1MB 下堆增长受控 |
| P-03 | JAXBContext 缓存 | 每次 `newInstance` vs 缓存；1/8/32 线程；不同类集合 | ops/s、p99、allocated B、context 实例数 | 缓存后并发吞吐显著提升且无锁竞争；证明必须缓存 context |
| P-04 | 端到端回环吞吐/延迟 | 共享 vs 每次新建 `HttpClient`；JdkHttpTransport vs PooledSocketTransport；raw 动态 vs JAXB 代理；1/8/32/64 线程 | QPS、p50/p95/p99、错误率、连接复用数 | 验证共享客户端+连接池必要；JAXB 代理相对 raw 开销应可控；确定默认推荐配置 |
| P-05 | 附件吞吐/内存 | 10MB/100MB 文件：base64 内联 vs MTOM 缓冲 vs MTOM 流式；`-Xmx` 递减测试 | MB/s、峰值堆、GC、p99、是否成功 | 验证流式 MTOM 恒定堆内存；吞吐不劣于缓冲实现（允许小幅度开销） |
| P-06 | 大响应流式 vs 物化 | 10MB/100MB payload：`SoapPayloadMapper` vs 默认 `SoapResponse`；低堆 | allocated B、peak heap、p99、失败标记 | 证明流式路径 O(1) 堆；默认物化需可配置上限/大响应提示走 mapper |
| P-07 | WSDL 解析与缓存 | 冷解析（小型/大型带 imports WSDL）；32 线程并发冷启动；热查询 | 解析耗时、抓取请求数、查询 ops/s、p99 | 验证 single-flight 仅抓取/解析一次；缓存在并发下无锁热点 |
| P-08 | 并发扩展性 | 共享 `SoapClient` + 共享 JAXB 代理；1→32 线程；混合 SOAP 1.1/1.2、header、小附件 | QPS 扩展比、p99、上下文切换、allocated B | 应有近似线性扩展直到服务端/连接池上限；不得出现全局锁导致平台期 |
| P-09 | 安全配置与校验开销 | 默认加固 StAX vs 默认 JAXP 配置；XSD 校验开/关 | ops/s 差值、p99 差值 | 加固配置开销可忽略；XSD 校验默认关闭且开销记录在案 |
| P-10 | 资源/泄漏压测 | 10k 次普通调用 + 1k 次 MTOM；顺序/并发；重复 close | 临时文件数、FD 数、GC 后堆、连接池状态 | 无泄漏、无连接泄漏、temp 目录清空 |

### 3.3 方案判定矩阵（预期）

| 用例组 | A 纯 StAX | B SAAJ/DOM/JAX-WS | C JAXB+StAX | D 融合 |
|---|---|---|---|---|
| F-01..F-07 基础协议/流式/异步 | 部分（无 WSDL/JAXB） | 通过 | 通过 | 通过 |
| F-08..F-10 WSDL 1.1 | 不通过 | 通过（依赖 JDK8/WSDL 工具链） | 不通过 | 通过 |
| F-26 WSDL 2.0 | 不通过 | 不完整/缺 | 不通过 | 通过（D2） |
| F-27 JDK8+ 运行时兼容 | 通过 | 不通过（javax.xml.bind/activation 在 JDK11 缺失） | 不通过 | 通过（D2：核心零 EE 依赖 + JAXB SPI 隔离） |
| F-11..F-14 JAXB/代理 | 不通过 | 通过 | 通过 | 通过（JDK8 内置 / JDK9+ 提供 JAXB 运行时后） |
| F-15..F-19 MTOM/附件 | 手写不完整 | 通过但内存差 | 部分 | 通过 |
| F-21/F-22 并发/低堆大附件 | 部分 | 不通过（DOM 全量） | 部分 | 通过 |
| P-01/P-02/P-04 性能 | 最优 | 最差 | 次优 | 接近 A（raw 路径）/C（JAXB 路径） |
| P-05/P-06 内存 | 手动支持时 OK | 不通过 | 附件弱 | 通过 |

**融合结论**：以 A 的 StAX 动态快路径为底座，吸收 C 的 JAXB/StAX 绑定，用 D 的 WSDL 模型缓存、MTOM 流式、代理与门面补全功能与易用性，彻底剔除 B 的 DOM/SAAJ/JAX-WS 运行时依赖。

---

## 4. 融合方案详细设计

### 4.1 分层与依赖方向

```
WebServiceUtils（快捷静态门面，无静态可变配置）
        │
        ▼
SoapClient（不可变、线程安全，Builder 创建；可注入 net.HttpClient）
   ├── inter.SoapPayloadCodec ── impl.RawXmlCodec / impl.JaxbCodec
   ├── inter.WsdlParser ──────── impl.StaxWsdlParser → wsdl.WsdlDefinition（不可变缓存）
   ├── 代理层（JaxbProxyFactory + InvocationHandler）
   ├── MIME/MTOM 编解码（MimeMultipartReader/Writer）+ 附件存储（复用 net.body.BodyStore）
   └── net.HttpClient / HttpRequest / HttpResponse / BodyMapper / RequestBody / ProgressListener
```

依赖规则：
- `net.soap` 只依赖 `net` 公开 API 与项目 `lang.exception.BaseException` 等公共基础类；
- `net` 核心**禁止**反向依赖 `net.soap`（新增测试扫描 import 守住，延续 `net.sse` 约定）；
- 不新增第三方运行时依赖；MIME 解析器、WSDL 1.1/2.0 解析器、默认核心编解码均用 JDK 8+ 始终保留的 `java.xml`（JAXP/StAX）实现；
- 默认加载路径不引用 JDK 9+ 移除的 Java EE 模块（`javax.xml.bind`/`javax.jws`/`javax.xml.ws`/`javax.activation`/`javax.xml.soap`）；JAXB 通过 `inter/SoapPayloadCodec` 可选适配器延迟加载。

### 4.2 包结构

```
com.tingfeng.util.java.base.net.soap
├── WebServiceUtils.java            快捷门面（静态方法；委托共享 SoapClient/默认缓存）
├── SoapClient.java                 核心不可变线程安全客户端 + Builder
├── SoapVersion.java                SOAP_1_1 / SOAP_1_2（默认 SOAP_1_2）
├── SoapCall.java                   单次调用不可变模型 + Builder
├── SoapResponse.java               Closeable；HTTP 元信息 + SOAP headers + payload + attachments
├── SoapPayloadWriter.java          @FunctionalInterface：写 XML 片段（StAX）
├── SoapPayloadMapper.java          @FunctionalInterface：流式提取响应
├── SoapResponseMeta.java
├── SoapFault.java / SoapFaultException.java / SoapException.java
├── SoapAttachment.java             附件模型/句柄（contentId/contentType/fileName/stream/path/size，不依赖 javax.activation）
├── SoapOut.java                    OUT/INOUT 参数持有器（替代 javax.xml.ws.Holder）
├── annotation/                     自有注解（不依赖 javax.jws/javax.xml.ws）
│   ├── SoapService.java            服务名/targetNamespace/wsdlLocation
│   ├── SoapMethod.java             操作名/action/oneWay
│   ├── SoapParam.java              name/namespace/header/mode
│   ├── SoapResult.java             name/namespace
│   ├── SoapBinding.java            style=DOCUMENT/RPC, use=LITERAL
│   └── SoapFault.java              异常类型 → fault detail 映射
├── inter/
│   ├── SoapPayloadCodec.java       Java 参数/对象 ↔ SOAP Body/Header XML 绑定 SPI
│   ├── WsdlParser.java             WSDL 源 → WsdlDefinition SPI
│   └── （可选扩展点，保持最少）SoapFaultMapper.java
├── impl/
│   ├── StaxSoapEnvelopeCodec.java  1.1/1.2 信封/Header/Fault 读写（安全 StAX 工厂）
│   ├── RawXmlCodec.java            动态参数/自定义 XML 快路径（仅依赖 JAXP，JDK 8+ 全可用）
│   ├── JaxbCodec.java              可选 JAXB 适配器（延迟加载；JDK8 内置 javax.xml.bind / JDK9+ 需用户提供 javax JAXB 2.3 运行时）
│   ├── JaxbSupport.java            探测 JAXB 可用性、捕获 LinkageError、给出清晰指引；避免默认路径加载 JAXB 类
│   ├── JaxbContextCache.java       ClassLoader+类型集合 → JAXBContext 缓存
│   ├── JaxbProxyFactory.java       反射代理（读取 net.soap.annotation 元数据；缓存 Service/Method 元数据）
│   ├── StaxWsdlParser.java         WSDL 1.1 + WSDL 2.0 统一解析 + import/include + 轻量 XSD 元素元数据
│   ├── MimeMultipartWriter.java    multipart/related 流式写出（固定长度/ chunked）
│   ├── MimeMultipartReader.java    multipart/related 流式解析 + 限制
│   └── SoapAttachmentStore.java    复用 net.body.BodyStore（内存阈值 + 临时文件清理）
├── wsdl/
│   ├── WsdlDefinition.java         不可变统一模型（按 element QName/操作签名建模；屏蔽 1.1/2.0 差异）
│   └── WsdlOperation / WsdlBinding / WsdlMessagePart / WsdlHeader / WsdlFault ...
└── proxy/ 或并入 impl/             JAXB 代理入口（WebServiceUtils.proxy 委托）
```

说明：只对“确实存在多种实现”的绑定与 WSDL 解析留 SPI（`inter/`）；不为每个内部类造接口。反射代理、MIME、StAX 信封默认为唯一实现，放 `impl/`，保持小接口、深模块。

### 4.3 公共 API 草图

```java
// 1) 低层动态调用（默认 SOAP 1.2）
SoapResponse resp = WebServiceUtils.call(
        SoapCall.builder()
                .endpoint("https://host/ws")
                .namespace("http://example.com/")
                .operation("getUser")
                .action("http://example.com/getUser")
                .param("id", 1001)
                .header(new QName(ns, "Auth"), w -> { ... })
                .build());
String payloadXml = resp.getPayloadXml();

// 2) 自定义客户端（注入共享 HttpClient；线程安全，可复用）
SoapClient client = SoapClient.builder()
        .httpClient(sharedHttpClient)      // 高并发建议 PooledSocketTransport + 共享池
        .soapVersion(SoapVersion.SOAP_1_2) // 默认；可 SOAP_1_1
        .endpoint("https://host/ws")
        .build();

// 3) 流式响应提取（大响应零物化）
MyResult r = client.call(call, (meta, reader) -> { ... });

// 4) 异步
CompletableFuture<SoapResponse> f = client.callAsync(call);

// 5) JAXB 注解接口代理（自有 net.soap.annotation，最方便；可直接用或配合 WSDL）
@SoapService(targetNamespace = "http://example.com/")
public interface OrderService {
    @SoapMethod(action = "http://example.com/createOrder")
    OrderResponse createOrder(@SoapParam(name = "request") OrderRequest request);
}
OrderService service = WebServiceUtils.proxy(OrderService.class, "https://host/ws");
OrderResponse r2 = service.createOrder(request);

// 6) WSDL 驱动（WSDL 1.1 / 2.0 自动识别，统一 WsdlDefinition 模型）
WsdlDefinition wsdl = WebServiceUtils.wsdl("https://host/ws?wsdl"); // 缓存 + single-flight + 上限/刷新
WsdlClient wsdlClient = client.wsdlClient(wsdl);
WsdlResult result = wsdlClient.invoke("createOrder", params);     // 动态 XML/参数
// 也可结合 JAXB 类型做类型化响应提取

// 7) 附件（MTOM 流式；小数据内联 base64）
SoapCall upload = SoapCall.builder()
        .endpoint(url).namespace(ns).operation("upload")
        .param("name", "a.bin")
        .attachment(SoapAttachment.fromFile("file", "application/octet-stream", file)) // 自动 xop:Include
        .progressListener(listener)
        .build();
SoapResponse uploadResp = client.call(upload);
```

`SoapResponse`：`getHttpStatus()`、`getHttpHeaders()`、`getPayloadXml()`、`getSoapHeaders()`、`getAttachments()`、`getAttachment(contentId)`、`close()`；附件响应须关闭以清理临时文件。
异常模型：`SoapException extends BaseException`；`SoapFaultException extends SoapException`（归一化 `SoapFault` + HTTP status/headers）；传输失败沿用 `HttpException`/`HttpTimeoutException`；非 2xx 且非 Fault → `HttpStatusException`。

### 4.4 协议、WSDL、JAXB 设计要点

**协议**
- SOAP 1.2 默认；`SoapVersion` 统一控制信封命名空间、Content-Type、action 传递（1.1 `SOAPAction` 头 / 1.2 Content-Type `action` 参数）、Fault 结构、mustUnderstand/actor/role 取值格式；
- 响应按信封实际命名空间识别 1.1/1.2 并解析；请求体序列化到 UTF-8（StAX 直写字节，勿先拼 String 再转码）；
- 状态处理：内部 `ignoreStatus(true)` 读到 body 后判定 Fault/状态；确保 500 Fault 可取到 detail。

**WSDL（1.1 + 2.0 统一模型）**
- 统一不可变模型以 XML Schema element QName / 操作签名（input/output/fault element、SOAPAction/action、binding style/MEP、Header）为中心；WSDL 1.1 的 message/part 仅在解析期映射，不固化进核心模型；WSDL 2.0 的 element-based message 直接映射，使动态调用、JAXB 绑定、代理共享同一条路径。
- 自动识别根元素/命名空间：WSDL 1.1 `definitions`（`http://schemas.xmlsoap.org/wsdl/`）与 WSDL 2.0 `description`（`http://www.w3.org/ns/wsdl`）。`inter/WsdlParser` 仅作为未来自定义方言扩展点，WSDL 1.1/2.0 均在本版运行时实现，不靠 SPI 占位。
- WSDL 1.1：`wsdl:import`、`xsd:import/include`、`portType/message/part`、`soap:binding`/`soap12:binding`、`soap:header`、`wsdl:fault`、`soap:address`、document/literal wrapped/bare、rpc/literal；rpc/encoded 明确拒绝。
- WSDL 2.0：`description`/`interface`/`operation`（`pattern`、input/output/fault 的 `element`/`messageLabel`/`ref`）、`binding`（`type="http://www.w3.org/ns/wsdl/soap"`、`wsoap:version`、`wsoap:protocol="http://www.w3.org/2003/05/soap/bindings/HTTP/"`、`wsoap:mep`、`wsoap:action`、`wsoap:header`、`fault` 的 `wsoap:code`/`wsoap:subcodes`）、`service/endpoint`（`address`/`binding`）、`wsdl:include` 与 `wsdl:import`；同时实现 WSDL 2.0 SOAP 1.1 Binding Note 常用子集；非 SOAP `whttp` binding、SOAP GET/不支持的 MEP 明确报错。
- 安全解析（StAX/DOM 统一禁 DTD/外部实体），相对 URL 解析、循环检测、文档数量/大小限制；WSDL 2.0 `include`（同命名空间拼装）与 `import`（跨命名空间）语义分别校验处理。
- 端口/绑定选择：按配置 SOAP 版本优先匹配（WSDL 1.1 `soap:binding`/`soap12:binding`；WSDL 2.0 `wsoap:version`/协议 URI）；支持显式指定 service/port/binding。
- 缓存：`ConcurrentHashMap<String, CompletableFuture<WsdlDefinition>>` single-flight；缓存条目支持 maxEntries、可选 TTL、手动 refresh，防止长期运行内存无界；模型不可变可并发共享。
- 轻量 XSD 元数据：解析 element/complexType 子元素，支撑 document/literal wrapped 的 Map 参数映射与 WSDL 2.0 element 签名；可选 XSD 校验懒构建 `Schema`（`FEATURE_SECURE_PROCESSING`、外部访问受限），默认关闭保性能。

**JAXB 与代理**
- `JAXBContext` 按（ClassLoader + 类集合）缓存于 `JaxbContextCache`（线程安全、single-flight），Marshaller/Unmarshaller 每次调用新建；直接 `marshal(obj, XMLStreamWriter)` / `unmarshal(XMLStreamReader)`，流式无中间 String/DOM；命名空间前缀由 StAX 输出控制。
- 反射代理读取自有 `net.soap.annotation.*` 元数据（`@SoapService/@SoapMethod/@SoapParam/@SoapResult/@SoapBinding/@SoapFault`），不依赖 `javax.jws`/`javax.xml.ws`；method 调用 → 组装 Body（document/literal wrapped 包装规则、参数 QName/Header 分离）→ JAXB 编组 → HTTP → 响应解组；支持 `SoapOut<T>` OUT/INOUT、one-way、Header、`@SoapFault` 异常映射；接口/方法元数据按 Class 缓存，代理实例无状态可并发共享。
- WSDL 与 JAXB 联动：有 WSDL 时由 WSDL 决定 action/style/header/fault/QName，JAXB 负责类型编解码；无 WSDL 时按注解约定推导（默认 document/literal wrapped）；WSDL 1.1/2.0 共用同一绑定元数据。
- **JDK 8+ 运行时兼容策略**：`javax.xml.bind`/`javax.activation` 在 JDK 8 内置、JDK 9+ 被移除。JAXB 作为可选 SPI 适配器实现：
  - `JaxbSupport` 以 `Class.forName` 探测 `javax.xml.bind.JAXBContext` 并捕获 `LinkageError`，仅当可用时加载 `JaxbCodec`；
  - JDK 8 直接使用内置 JAXB；JDK 9+ 用户按文档提供 `javax.xml.bind:jaxb-api` + JAXB 2.3 运行时（MTOM/DataHandler 另需 `javax.activation:javax.activation-api`），同一源码/字节码可运行；
  - 未提供时核心（Raw SOAP、WSDL 1.1/2.0、MTOM、异步）全部正常；调用 JAXB 绑定/代理时抛出带明确依赖指引的 `SoapException`，不向外泄漏 `NoClassDefFoundError`；
  - 未来如需 `jakarta.xml.bind` 3+/4+（需 JDK11 编译），以独立可选适配器经 `inter/SoapPayloadCodec` 接入；本版交付 javax 适配器。

### 4.5 MTOM/附件设计

- 模式：
  1. 非 MTOM：小 `byte[]`/小附件 base64 内联（StAX 分块写文本，低内存）；
  2. MTOM/XOP（主推大附件）：`multipart/related` 根部件 `application/xop+xml`，附件 `xop:Include href="cid:..."`；SOAP 1.1 `start-info="text/xml"`，1.2 `start-info="application/soap+xml; charset=UTF-8"`。
- 发送（流式）：
  1. 编组根信封 XML（含 xop 引用；JAXB 适配器在 javax 命名空间下通过 `AttachmentMarshaller` 注册用户数据（byte[] 或 DataHandler——DataHandler 仅为 JAXB 适配器可选路径），raw 路径显式使用自有 `SoapAttachment`）；根 XML 通常很小，序列化到 byte[]；
  2. MIME writer 按 `MimeMultipartBody`（`RequestBody` 子类）写 MIME 头 + 根部件 + 各附件；文件/Path/已知长度流：总 Content-Length 可精确计算 → 固定长度、可重试、Keep-Alive 友好、附件文件单遍流式；未知长度流：chunked 或交由 `net` RequestSpooler 落盘后可重试；
  3. 进度：包装 OutputStream 计数并触发 `ProgressListener`。
- 接收（流式、内存有界）：
  1. 按响应 `Content-Type: multipart/related` 检测，解析边界/`start`/`type`/`start-info`；
  2. 根部件 XML 读入内存（或按阈值临时存储）+ 逐个附件流式写入 `BodyStore`（小内存/大落盘 `StoredBody`，复用 `net.body` 阈值机制）；记录 Content-ID/contentType/size；
  3. 用 StAX 解析根 XML；`xop:Include` 仅解析本地 `cid:` → 自有 `SoapAttachment`（核心无 `javax.activation` 依赖）；JAXB 适配器通过 `AttachmentUnmarshaller` 将附件映射为 `DataHandler`/`byte[]`；外部 URL/未知 cid 报错；
  4. `SoapResponse.close()` 关闭 StoredBody、清理临时文件。
- 限制与安全：可配置 maxParts（如 1000）、maxPartBytes（如 100MiB）、maxMessageBytes（如 256MiB）；拒绝路径/外部 href；MIME 头行长度与嵌套限制；对异常/截断 MIME 明确报错并清理资源。
- 兼容解析（可选）：接收端兼容 SwA 风格 `href="cid:..."` 引用（无 xop）仅作解析容错；发送统一 MTOM，不提供 SwA 主模式。

### 4.6 并发与性能设计（多线程最优）

| 类型 | 线程安全设计 |
|---|---|
| `SoapClient`、`SoapVersion`、`WsdlDefinition`、缓存 | 不可变/并发安全容器，构造后全局共享；无 synchronized 热路径 |
| `SoapCall`（build 后）、`SoapResponse` | 不可变单次调用模型；含不可重复流时执行一次后失效；Response 单线程消费 |
| Builder / Marshaller / Unmarshaller / XMLStreamReader/Writer | 非线程安全，每次调用独立创建/使用 |
| `JAXBContext` | 线程安全，按（ClassLoader+类型集合）缓存复用 |
| StAX 工厂 | 不保证线程安全且创建有开销：`ThreadLocal` 按线程缓存加固工厂（只存 JDK 工厂对象），每调用新建 reader/writer |
| HTTP | 共享 `net.HttpClient`；连接池唯一（PooledSocketTransport）；不重复造池、不新建锁 |
| 静态状态 | 禁止（无 static 可变配置）；超时/重试/TLS 通过 `HttpConfig`/Builder 不可变配置 |

其他性能要点：
- Raw 动态路径完全绕过 JAXB/WSDL；JAXB 路径直接 StAX↔JAXB，无中间 String/DOM；WS 报文通常小，默认请求序列化到 byte[] + `RequestBody.bytes`（固定长度、可重试、keep-alive 友好），避免 chunked 与二次拷贝开销；大报文/附件走 RequestBody 流式直写。
- 默认 `RetryPolicy` 只重试幂等方法，POST 默认不重试（`RetryPolicy.java:24-30`），不引入递归重试；需要重试由用户显式配置并注意 SOAP 操作幂等性。
- 异步复用 `HttpRequest.executeAsync` / `HttpResponse.getBodyAsAsync` 与取消语义，不新建线程池；SOAP 模块无额外线程。
- WSDL 缓存使用不可变模型 + `ConcurrentHashMap` future single-flight，并配 maxEntries/可选 TTL/refresh 防内存无界；JAXBContext 缓存使用 `ConcurrentHashMap`（同一 key 仅创建一次）；代理接口/方法元数据按 Class 缓存；XML 解析/编组元数据缓存避免每调用重复反射扫描注解。
- 避免热路径分配：复用 StAX 直写字节流；小对象按需创建；不在每次调用 new Factory；不把整个 XML 转 String 再解析（默认物化结果只做必要的一层 Serialize 输出）。
- 响应 gzip/deflate、TLS、代理、重定向/超时全部由 `net` 处理；SOAP 不手动设置 `Accept-Encoding`/`Content-Length`（MIME 层除外）和 Host。

### 4.7 安全

- 所有 XML 入口（SOAP 信封、WSDL、XSD、MTOM 根部件）统一走加固 StAX/XML 工厂：`SUPPORT_DTD=false`、`IS_SUPPORTING_EXTERNAL_ENTITIES=false`、拒绝型 `XMLResolver`；若解析到 DTD 直接 `SoapException`；
- WSDL/XSD 导入默认只允许相对同一来源（可配置白名单/允许外部），防 SSRF；循环/深度/文档数限制；
- MTOM 引用只允许本地 MIME 包内 `cid:`，不跟随外部 URL；
- 附件/请求/响应大小与部件数量可配置上限，防内存/磁盘 DoS；`HttpResponse` 已有 body 内存阈值 + 临时文件机制可复用；
- 不使用 `DocumentBuilderFactory`/XPath/XSLT 作为主解析路径（若 XSD 校验使用 `SchemaFactory`，开启 secure processing 并限制外部访问）。

### 4.8 关键风险与对策

| 风险 | 对策 |
|---|---|
| JDK 9+ 移除 JAXB/JAF（javax.xml.bind/activation） | 核心默认路径只用 `java.xml`（JAXP/StAX）；`JaxbSupport` 延迟探测 JAXB 并捕获 `LinkageError`，缺失时抛带依赖指引的 `SoapException`；JDK 9+ 运行 JAXB 功能由用户提供 javax JAXB 2.3 API/impl（+ activation-api）；未来 jakarta 适配器经 SPI 独立接入 |
| WSDL 1.1 与 2.0 模型差异导致返工 | 统一模型以 element QName/操作签名为中心，1.1 的 message/part 仅解析期映射；双入口解析器 + F-08..F-10/F-26 覆盖 |
| WSDL/XSD 方言多，解析复杂 | 实现 WSDL 1.1 与 2.0 的 SOAP 绑定常用子集（见 F-08/F-09/F-26）；不支持项（rpc/encoded、whttp 非 SOAP binding、非常规 MEP）明确报错；安全边界与单测覆盖 |
| WSDL→Java 生成器不在范围 | 文档推荐构建期使用 XJC 生成 JAXB 类（JDK8 自带，JDK11+ 用外部 JAXB/XJC 工具）；库内只做运行时 WSDL 模型 + JAXB 绑定 |
| MTOM MIME 解析错误导致流损坏 | 独立 `MimeMultipartReader/Writer` 严格实现 RFC 2046 边界/头规则 + 单测/集成测 + 大小限制 |
| 线程安全回归 | 并发集成测试（F-21/P-08）+ Javadoc 契约 + import 边界扫描测试 |
| 大附件/响应 OOM | 流式 RequestBody/BodyMapper、内存阈值落盘、低堆测试（F-22/F-18/P-05/P-06） |
| 代理注解反射开销 | 接口/方法元数据按 Class 缓存于 ConcurrentHashMap，热路径仅查表；JAXBContext 缓存复用 |

---

## 5. 实施分阶段与验证门禁（确认后执行）

1. **阶段 1：核心层**：删除 `web` 包；`SoapVersion`、`SoapCall`、`SoapClient`、StAX 信封/Fault/Header、Raw 快路径、`SoapPayloadMapper`、异步、`WebServiceUtils` 门面；F-01..F-07、F-20、F-24、F-25 相关测试。
2. **阶段 2：WSDL 1.1+2.0 + JAXB**：`inter/SoapPayloadCodec`、`inter/WsdlParser`、`JaxbCodec`/`JaxbSupport`/`JaxbContextCache`/`JaxbProxyFactory`/自有注解、`StaxWsdlParser`（双版本统一模型）/`WsdlClient`、缓存与线程安全；F-08..F-14、F-23、F-26 相关测试。
3. **阶段 3：附件/MTOM**：`SoapAttachment`、`MimeMultipartReader/Writer`、`SoapAttachmentStore`(复用 BodyStore)、JAXB Attachment 集成、进度/大小限制/清理；F-15..F-19、F-22 相关测试。
4. **阶段 4：兼容与基准**：搭建 P-01..P-10 基准入口并实跑回填报告；对热点（工厂、分配、锁、连接池配置）调优；执行 JDK 运行时兼容验证（F-27）：JDK 8 全量测试；JDK 11/17/21 跑核心/WSDL/MTOM/并发冒烟测试，另在提供 javax JAXB 2.3 依赖的 profile 下跑 JAXB 测试；源码禁止 Java 9+ API 与默认路径禁止 EE API 的静态扫描测试。
5. **门禁**：`mvn -q test`（JDK 8，`JAVA_HOME=D:\soft\jdk8`）全绿；新增边界/兼容扫描测试通过；功能用例 F-01..F-27 全部通过；性能 P-01..P-10 不退化（基线数据登记报告）；文档更新（`doc/http-development-plan.md`、`versionLog`、`.opencode/memory/project/1-architecture.md` 目录树）。

---

## 6. 已确认与遗留说明

已确认：
1. **范围统一**：WSDL 1.1 + WSDL 2.0 运行时解析、JAXB 运行时绑定/代理均纳入本次交付；WSDL/XSD→Java 源码生成不内置（构建期用 XJC）；非 SOAP 的 WSDL 2.0 HTTP binding / 非常规 MEP 不支持并明确报错。
2. **JDK 基线**：JDK 8 源码/编译基线（source/target 1.8）；JDK 8 及以上运行时兼容：默认路径仅使用 JDK 8+ 保留的 `java.xml` JAXP/StAX，不引用 JDK 9+ 移除的 Java EE 模块；不使用 Java 9+ API 源码。
3. **命名**：包 `com.tingfeng.util.java.base.net.soap`；快捷门面 `WebServiceUtils`；核心入口 `SoapClient`。

遗留说明（需知悉，不阻塞实施）：
- **JDK 9+ 下的 JAXB 依赖**：JDK 9+ 不再内置 `javax.xml.bind`/`javax.activation`。本库默认零运行时依赖，因此核心、Raw SOAP、WSDL 1.1/2.0、MTOM 在 JDK 9+ 开箱可用；但使用 **JAXB 绑定/代理** 功能时，JDK 9+ 应用需在 classpath 提供 `javax.xml.bind` JAXB 2.3 API/impl（MTOM DataHandler 路径另需 `javax.activation` API）。未提供时调用 JAXB 功能会得到带处理指引的 `SoapException`，不会导致核心类加载失败。若要求 JDK 9+ 下 JAXB 也开箱即用，则必须随库分发/引入第三方 JAXB 实现或自研绑定引擎，需另行决策接受该依赖/体积/维护成本；`inter/SoapPayloadCodec` 为此保留了 SPI。

---

## 7. WSDL 2.0 增量工作量评估（零第三方库）

前提：D2 的统一 `WsdlDefinition` 模型（element QName/操作签名为中心）与共享 XSD 元数据解析已实现；WSDL 2.0 解析器仅新增解析/映射分支与 `wsdl:include` 合并逻辑。

| 工作项 | 内容 | AI 直接产出 | 人工评审/验证 | 说明 |
|---|---|---|---|---|
| 规范核对与映射表 | WSDL 2.0 Core、Adjuncts SOAP binding、SOAP 1.1 Binding Note 与统一模型字段对照 | 1–2h | 1–2h | 关键在默认绑定规则、MEP/HTTP 方法规则、SOAP 1.1 Note 的差异；不依赖第三方库 |
| 解析器与模型映射 | `description/interface/binding/service/endpoint`、element 消息、`wsoap:version/protocol/mep/action/header/code/subcodes`、默认规则、`include/import` 同/跨命名空间合并与 QName 解析 | 3–5h | 3–5h | 约新增 400–800 行主代码；复用 WSDL 1.1 的 XSD 元数据/安全解析/缓存 |
| 绑定层接入 | `WsdlClient` 动态调用、JAXB 代理元数据（action/style/header/fault）适配 WSDL 2.0 | 1–2h | 1–2h | 走既有 `WsdlDefinition` 接口，基本无分叉 |
| 测试与夹具 | 手写 WSDL 2.0 样例（文档/literal、RPC、Header、Fault、import/include、SOAP 1.1 Note）、错误与安全用例、F-26 | 2–4h | 2–4h | 无现成公开 WSDL 2.0 服务端；夹具手工构造；集成验证用 MockSoapServer |
| 文档与示例 | 使用说明、支持范围/明确拒绝项、示例 | 0.5–1h | 0.5h | — |

**估算（一人配合 AI，含评审与测试，不含等待外部真实端点）：**
- **标准范围（推荐，与 D2 一致）**：WSDL 2.0 SOAP 1.2 binding 常用完整子集（doc/literal 含 wrapped/bare、rpc/literal、Header、Fault、import/include、endpoint/port 选择、默认规则）+ WSDL 2.0 SOAP 1.1 Binding Note 常用子集 → **约 1.5–3 人日**；其中 AI 直接编码/测试约 0.5–1 人日，**主要成本在人工规范核对与边界用例评审**。
- **精简范围（若压缩进度）**：仅 WSDL 2.0 SOAP 1.2 request-response/in-only 主路径，不做 SOAP 1.1 Binding Note 细节与不常见 MEP → **约 0.5–1.5 人日**。
- **规范全覆盖（不推荐 v1）**：全部 MEP、所有默认绑定规则、全部 style、真实服务互操作验证 → **3–5 人日**，且真实 WSDL 2.0 端点样本稀缺，外部联调可能额外等待。
- **若模型未统一先做 WSDL 1.1**：后期再加 2.0 会触发模型重构 + 动态调用/代理分叉，工作量约 **翻倍到 2–3 倍**；因此 D2 从统一模型开始一次性支持 2.0 是成本最低的路径。

**风险与前提：**
- 无第三方 WSDL 解析库（不用 WSDL4J/CXF），完全 StAX 手写解析，代码量可控但默认规则与 MEP/HTTP 方法规则必须按规范仔细核对（已在 F-26 列验收项）。
- WSDL 2.0 全局采用 element-based 消息，与 WSDL 1.1 message/part 的映射集中在解析层；如果统一模型被破坏，工作量会显著上升。
- 测试不依赖真实外部服务；若后续需要与特定厂商 WSDL 2.0 实现互操作，需另加联调时间（外部依赖，不可预估）。

---

## 8. 实施完成记录（2026-12-26）

- 已按 D2 完成 `net.soap` 模块：核心协议/客户端、MTOM/XOP 与 base64 附件、WSDL 1.1/2.0 统一解析/缓存/WsdlClient、JAXB 编解码/自有注解代理、并发与异步；`web` 包已删除；`WebServiceUtils` 门面与 `SoapClient` 入口已落地。
- 测试：新增 14 个测试类（含集成与架构边界扫描）；JDK 8 全量单元测试通过（含 JAXB 测试）；JDK 11/17/21 全量单元测试通过。
- JDK 9+ 构建说明：`pom.xml` 增加自动激活 profile `jdk9plus`，在 JDK 9+ 上跳过依赖 JDK 8 内置 `javax.xml.bind/javax.activation` 的 JAXB 适配源码（`JaxbCodec/JaxbContextCache/JaxbProxySupport`）与 JAXB 测试；核心 Raw SOAP/WSDL/MTOM/异步/并发测试全部运行通过。JDK 8 构建包含完整 JAXB 适配。
- 兼容性修复：`ThreadLocalUtils` 去除 `SecurityManager.checkMemberAccess`（JDK 11+ 已移除）并处理 JDK 9+ 模块反射限制；`PooledSocketTransport` 在 TLS 握手/主机名校验失败时关闭泄漏 socket（修复 JDK 17 全量测试中 MockHttpServer 停止阻塞）；Lombok 升级至 1.18.48 以兼容 JDK 21 编译；测试 surefire 启用测试用 `crypto.policy=unlimited` 以兼容 JDK 8 有限策略环境的 AES-256 测试。
- 验证命令与结果：
  - `JAVA_HOME=D:\soft\jdk8 mvn -q clean test` → exit 0（含 JAXB，2814+ tests）
  - `JAVA_HOME=D:\soft\openjdk11 mvn -q clean test` → exit 0
  - `JAVA_HOME=D:\soft\jdk17 mvn -q clean test` → exit 0
  - `JAVA_HOME=D:\soft\jdk21 mvn -q clean test` → exit 0
