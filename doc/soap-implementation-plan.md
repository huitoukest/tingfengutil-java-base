# SOAP 模块实施与分工协作方案（D2 执行版）

> 对应设计报告：`doc/soap-module-design-report.md`（D2）
> 本文件只定义实施分工、冻结契约、波次、文件所有权与验收门禁；不改变报告中的架构决定。
> 约束：Java 8 源码/编译基线；JDK 8+ 运行时兼容；核心零第三方运行时依赖；默认 SOAP 1.2（支持 1.1）；
> 本版一次交付：附件（MTOM/XOP + base64）、WSDL 1.1 + 2.0、JAXB 绑定/代理、自有注解、异步与并发；
> 不保留历史兼容（`web` 包直接删除）；门面 `WebServiceUtils`，核心入口 `SoapClient`，包 `net.soap`。

---

## 1. 需求条目（REQ）

| REQ | 目标 | 边界 | 验收标准 |
|---|---|---|---|
| REQ-01 | `net.soap` 包与门面 | 删除 `web` 包；`WebServiceUtils` 快捷门面；`SoapClient` 不可变线程安全；无静态可变配置 | 编译通过；F-24；架构边界测试（`net` 不 import `soap`） |
| REQ-02 | SOAP 1.1/1.2 协议 | 默认 1.2；信封/Header/action/Content-Type/Fault 双版本；响应按实际版本解析 | F-01..F-05 |
| REQ-03 | 流式/异步/HTTP 集成 | `SoapPayloadMapper` 流式响应；`callAsync` 复用 net futures；注入共享 `HttpClient`/PooledSocketTransport；不绕过 net | F-06、F-07、F-20；P-04/P-08 |
| REQ-04 | 附件（本次交付） | MTOM/XOP 流式收发 + base64 内联；进度；大小/部件数限制；临时文件清理；核心不依赖 `javax.activation` | F-15..F-19、F-22；P-05/P-06 |
| REQ-05 | WSDL 1.1 + 2.0（本次交付） | 统一 element QName 模型；1.1/2.0 运行时解析；import/include；缓存 single-flight+上限/TTL；动态调用 `WsdlClient`；不支持项明确报错 | F-08..F-10、F-26、F-23（WSDL 部分）；P-06/P-07 |
| REQ-06 | JAXB 绑定与代理 | JAXBContext 缓存；Marshaller/Unmarshaller 每次新建并对接 StAX；自有注解 `net.soap.annotation`；`SoapOut`；Fault 映射；MTOM 联动；JAXB 延迟加载 | F-11..F-14；P-02/P-03；JAXB 缺失时清晰 `SoapException` |
| REQ-07 | 并发/性能 | 共享 `SoapClient`、无热路径锁、ThreadLocal 加固 StAX 工厂、元数据缓存、大响应/附件恒定堆 | P-01..P-10 基线；F-21、F-22；F-27 |
| REQ-08 | JDK 8+ 运行时兼容/零依赖 | JDK8 source/target；默认路径只使用 `java.*`/`javax.xml.*`；不使用 JDK9+ API；不引用已移除 Java EE API；不新增 pom 依赖 | F-27；静态 import/源码扫描；JDK8 全量 + JDK11/17/21 核心冒烟 |
| REQ-09 | 安全加固 | 全 XML 入口禁 DTD/外部实体+拒绝型 XMLResolver；WSDL/XSD 导入限制防 SSRF；MTOM 仅本地 cid；大小/深度限制 | F-23、F-18；安全用例 |
| REQ-10 | 测试、基准与文档 | F-01..F-27、P-01..P-10 落地；报告回填基准；更新 `doc/http-development-plan.md`、`versionLog`、`.opencode/memory/project/1-architecture.md` | 门禁命令全绿 + 报告/文档提交 |

---

## 2. 冻结契约（Wave 0 必须先完成）

**目的**：并行泳道之间的接口只此一份；Wave 0 产出可编译骨架 + 签名/语义冻结，之后改契约必须走变更流程。

### 2.1 冻结文件（Wave 0 单写者，其他泳道不得直接改）

```
net/soap/
├── SoapVersion.java
├── SoapException.java / SoapFaultException.java / SoapFault.java
├── SoapCall.java (+ Builder / Param / Header 内部模型)
├── SoapResponse.java / SoapResponseMeta.java
├── SoapPayloadWriter.java / SoapPayloadMapper.java
├── SoapAttachment.java / SoapOut.java
├── annotation/SoapService.java / SoapMethod.java / SoapParam.java / SoapResult.java / SoapBinding.java / SoapFault.java
├── inter/SoapPayloadCodec.java
├── inter/WsdlParser.java
└── (内部跨泳道 SPI) impl/SoapMimeCodec.java（MTOM 编解码接口，B 实现、A/D 调用）
```

### 2.2 契约必须固定的语义

- **`SoapClient`**：不可变、线程安全；`call(SoapCall)`、`call(SoapCall, SoapPayloadMapper<T>)`、`callAsync(...)`、`wsdlClient(WsdlDefinition)`、`proxy(Class<T>)`（或 `WebServiceUtils.proxy` 代为创建）等入口在 Wave 0 固定；`Builder` 支持 `httpClient(HttpClient)`、`soapVersion(SoapVersion)`、`endpoint(String)`、缓存/限制配置（WSDL cache、attachment limits）；默认 `HttpClient.defaultClient()` 与 `SOAP_1_2`。
- **`SoapCall`**：build 后不可变；endpoint/namespace/operation/action/params（保序可重复）/headers/payloadWriter/attachments/httpHeaders/progressListener；参数值类型规则（标量、QName、byte[] base64、`SoapPayloadWriter` 嵌套 XML；不支持类型明确报错）。
- **`SoapResponse`**：`Closeable`；`getHttpStatus/getHttpHeaders/getVersion/getSoapHeaders/getPayloadXml/getAttachments/getAttachment(cid)`；关闭清理附件临时文件。
- **异常映射**：Fault → `SoapFaultException`（带归一化 `SoapFault` + HTTP 状态/headers）；非 Fault 非 2xx → `HttpStatusException`；传输层 → `HttpException`/`HttpTimeoutException`；解析/用法 → `SoapException`；JAXB 缺失 → `SoapException` 带指引。
- **`inter.SoapPayloadCodec`**：负责 Java 参数/对象 ↔ SOAP Body 片段及 Header 片段编解码，带附件注册/解析回调；`RawXmlCodec`（核心默认）与 `JaxbCodec`（D 实现）实现同一接口；不得让核心默认路径 `Class.forName`/引用 JAXB 类。
- **`inter.WsdlParser`**：`parse(Source/资源标识, 解析选项) → WsdlDefinition`；`StaxWsdlParser` 同时支持 WSDL 1.1 与 2.0；`wsdl/WsdlDefinition` 及模型类型不可变。
- **`impl.SoapMimeCodec`**（内部 SPI）：对 A 暴露 `encode(call, payloadBytes/attachments, progress) → RequestBody + 实际 Content-Type`；`decode(HttpResponse, AttachmentStore) → root XML bytes/stream + attachments + cleanup handle`；B 实现；A/D 不直接写 MIME 解析。
- **自有注解**：`net.soap.annotation.*` 字段/默认值在 Wave 0 固定；代理实现只读这些注解（不得引入 `javax.jws`/`javax.xml.ws`）。
- **JDK 兼容红线**：冻结目录外所有默认加载类不得出现 `import javax.xml.bind`、`javax.activation`、`javax.jws`、`javax.xml.ws`、`javax.xml.soap`、`com.sun.*`；JAXB 相关 import 只允许存在于 `impl/Jaxb*.java` 且由 `JaxbSupport` 延迟探测。

**Wave 0 门禁**：`mvn -q -DskipTests compile` 通过；契约清单与文件所有权表评审通过（oracle/架构评审）；之后一次性通知所有泳道冻结版本。

---

## 3. 工作分解与并行泳道

### 3.1 泳道表

| 泳道 | 职责与交付物 | 独占写入范围（文件/目录） | 依赖 | 主体验收 |
|---|---|---|---|---|
| **L0 契约/基础**（顺序先行） | 上述冻结契约、骨架、删除 `web` 包、包说明/枚举常量、内部 SPI 定义；不做具体实现 | `net/soap/{SoapVersion,SoapException,SoapFaultException,SoapFault,SoapCall,SoapResponse,SoapResponseMeta,SoapPayloadWriter,SoapPayloadMapper,SoapAttachment,SoapOut}.java`、`net/soap/annotation/`、`net/soap/inter/`、删除 `src/main/java/.../web/` | 无 | G0：编译 + 契约评审 + 边界扫描骨架 |
| **Lane A 核心协议/客户端** | `StaxSoapEnvelopeCodec`、`RawXmlCodec`、`SoapXmlSupport`（加固工厂 ThreadLocal）、`SoapClient` 编排（调用/异步/状态/Fault/Header）、接入 `SoapMimeCodec` 与 `SoapPayloadCodec`；默认共享客户端；性能快路径 | `net/soap/SoapClient.java`、`net/soap/impl/{StaxSoapEnvelopeCodec,RawXmlCodec,SoapXmlSupport}.java`、测试 `src/test/java/.../net/soap/core/**` | L0；集成 MTOM 时依赖 B 的 `SoapMimeCodec` 实现（按冻结接口先打桩） | F-01..F-07、F-20、F-23（信封/Fault）；P-01/P-02/P-04（raw 侧） |
| **Lane B MIME/MTOM/附件** | `MimeMultipartWriter/Reader`、`SoapMultipartBody`、`SoapAttachmentStore`（复用 `net.body.BodyStore` 阈值/临时文件）、`SoapMimeCodec` 实现、base64 辅助、进度、限制与清理 | `net/soap/impl/{MimeMultipartWriter,MimeMultipartReader,SoapMultipartBody,SoapAttachmentStore,DefaultSoapMimeCodec}.java`、测试 `src/test/java/.../net/soap/mtom/**` | L0；与 A/D 仅通过冻结接口交互（先用单元流测试，不依赖服务端） | F-15..F-19、F-22；P-05/P-06；MIME 单测 |
| **Lane C WSDL 1.1 + 2.0** | `StaxWsdlParser`（双版本统一模型）、`WsdlModel`、import/include/XSD 元数据、安全解析、`WsdlCache`（single-flight/maxEntries/TTL/refresh）、`WsdlClient` 动态调用、可选 XSD 校验懒构建 | `net/soap/wsdl/**`、`net/soap/impl/{StaxWsdlParser,WsdlCache,XsdMetadataParser}.java`、`net/soap/WsdlClient.java`、测试 `src/test/java/.../net/soap/wsdl/**`、`src/test/resources/soap/wsdl/**` | L0 模型/SPI；`WsdlClient` 集成依赖 Lane A 的 `SoapClient`（先按契约打桩/后接真） | F-08..F-10、F-26、F-23（WSDL/XSD 部分）；P-06/P-07 |
| **Lane D JAXB + 注解代理** | `JaxbSupport`（延迟探测/缺失报错）、`JaxbContextCache`、`JaxbCodec`（StAX 直连、Fault、AttachmentMarshaller/Unmarshaller 适配）、`JaxbProxyFactory`（读取自有注解、参数/Header/SoapOut/one-way/Fault 映射、元数据缓存） | `net/soap/impl/{JaxbSupport,JaxbContextCache,JaxbCodec,JaxbProxyFactory,SoapProxyMetadata}.java`、测试 `src/test/java/.../net/soap/jaxb/**`、`src/test/resources/soap/jaxb/**` | L0 SPI/注解；编解码可独立单测；代理集成依赖 A 的 `SoapClient`；MTOM 依赖 B 的接口 | F-11..F-14、F-27（JAXB 部分）；P-02/P-03；代理并发测试 |
| **Lane E 测试基建/基准/边界** | `MockSoapServer`（JDK HttpServer，支持自定义请求断言/响应夹具、SOAP Fault、gzip、MTOM、慢响应、连接端口记录）；WSDL/JAXB 夹具目录规范；架构边界扫描测试；基准框架 `bench/`（P-01..P-10 入口骨架）；JDK 运行时兼容脚本/测试支撑 | `src/test/java/.../net/soap/support/**`、`src/test/java/.../net/soap/arch/**`、`src/test/java/.../net/soap/bench/**`、`src/test/resources/soap/support/**` | L0；Wave 1 早期交付 `MockSoapServer` 供 A/B/C/D 使用 | G2 边界/兼容测试；P-01..P-10 可运行入口；MockSoapServer 自测 |
| **Lane F 集成/门面/文档**（Wave 2） | `WebServiceUtils` 门面、跨泳道接线、`doc/http-development-plan.md`/`versionLog`/`.opencode/memory/...` 更新；阶段回归与文档整理 | `net/soap/WebServiceUtils.java`、`doc/**`、`versionLog*`、`.opencode/memory/project/1-architecture.md`；不改其他泳道业务文件 | A/B/C/D/E 的 Wave 1 交付 | 全量 F-01..F-27 回归；发布前文档一致 |

> 说明：Lane F 的 `WebServiceUtils` 依赖全部公开入口，所以只在 Wave 2 写一次；Wave 1 各泳道不得提前修改它。
> Mock 相关：`MockSoapServer` 归 Lane E，不在既有 `MockHttpServer.java` 上多人编辑（避免冲突；如需复用逻辑，Lane E 可复制最小实现到新类，不改旧文件）。

### 3.2 波次与依赖

```
Wave 0（顺序，契约冻结）
  L0 ──► 冻结契约 + 可编译骨架 + 删除 web
          │
Wave 1（并行，互斥写入范围）
  ├─ Lane A 核心协议/客户端（先实现 Raw 路径，对 MIME/JAXB 使用冻结接口）
  ├─ Lane B MIME/MTOM 编解码（独立单元测试先行）
  ├─ Lane C WSDL 1.1/2.0 解析器+模型+缓存（先解析器/单测，WsdlClient 待 A）
  ├─ Lane D JAXB/注解/代理（先 codec/cache/注解单测，代理待 A）
  └─ Lane E MockSoapServer/边界测试/基准骨架（早期交付 MockSoapServer）
          │ 各泳道定向验证 + 提交证据
Wave 2（集成）
  Lane F + A/B/C/D 原实现者修复：Wire SoapClient ↔ MIME ↔ JAXB ↔ WSDL ↔ Proxy
  产出 WebServiceUtils；跑全量 F-01..F-27；修复必须走原泳道（不新开写者）
          │
Wave 3（验证/调优/收尾）
  P-01..P-10 基准实跑回填报告；目标热点调优（回原泳道改）
  JDK8 全量 + JDK11/17/21 冒烟（F-27）；静态边界/禁用 API 扫描
  文档、versionLog、架构图更新；最终 git diff 审查
```

**集成并行原则**：
- Wave 1 各泳道先针对**接口桩/本地流**做单元测试，不等其他泳道；一旦 L0 冻结即可并行。
- Lane C/D 的端到端集成测试在 Wave 2 与 Lane A 对接；可先在各自测试中用最小假 `HttpClient`/假 `BodyMapper` 验证逻辑，不修改 A 的文件。
- 所有跨泳道缺陷/接口缺口：定位到责任泳道，由该泳道修改其文件；Lane F 只接线与修文档，不越界改业务实现。

---

## 4. 协作与变更控制

1. **单写者原则**：同一文件同一时间只归一个泳道；并行期间严禁跨范围编辑；集成阶段如必须改他泳道文件，必须回到原泳道执行。
2. **契约变更流程**：任何冻结类/SPI 签名/注解字段变更 → 先写变更说明（原因、影响泳道、迁移点）→ 架构评审通过 → L0 更新契约与通知所有受影响泳道 → 相关泳道重新编译并通过各自定向测试。禁止"各泳道各自加方法/改签名"。
3. **验证责任**：每个泳道实现者提交前必须执行自己的定向测试命令并记录输出（无证据不算完成）；Wave 2/3 全量验证由独立验证通道（test-execution/orchestrator）执行，不在实现者本地结果上直接签收。
4. **失败熔断**：同一失败连续 3 次修复无效 → 停手，提交失败日志与最小复现，由架构评审（oracle）定位后重新分派。
5. **证据格式**：每条交付附 `JAVA_HOME=... mvn -q -Dtest=... test` 实际输出/退出码、`git diff --stat`；新增/修改测试必须与实现一并提交。
6. **零依赖红线**：pom.xml 不新增 runtime/test 依赖（如确需变更先问用户）；不复制第三方源码进主代码；JDK8 编译；默认加载路径不得引用已移除 Java EE API（边界测试强制）。
7. **范围红线**：不实现报告 Non-Goals（WSDL 2.0 `whttp` 非 SOAP binding、SOAP GET/非常规 MEP、rpc/encoded、WSDL/XSD→Java 源码生成、SAAJ/JAX-WS 运行时、完整 CXF 拦截器链）。发现新需求记入 `doc/http-development-plan.md` 候选池，不静默扩围。

---

## 5. 测试与验收分工

| 层级 | 用例 | 归属泳道 | 执行波次 |
|---|---|---|---|
| 单元 | 信封/转义/Header/Fault 1.1/1.2/安全 | A | Wave 1 |
| 单元 | MIME boundary/header/limits/xop/cid/临时文件清理/低堆 | B | Wave 1 |
| 单元+集成 | WSDL 1.1/2.0、import/include/缓存并发/F-26、F-08..F-10 | C | Wave 1~2 |
| 单元+集成 | JAXB/代理/注解/Header/Out/Fault/上下文缓存/并发 F-11..F-14 | D | Wave 1~2 |
| 支撑 | `MockSoapServer`、连接端口复用、gzip、慢响应 | E | Wave 1 早交付 |
| 架构/兼容 | `net` 不 import `soap`；默认路径禁用 EE API/Java9+ API；禁第三方 import | E | Wave 1~3 |
| 端到端 | F-01..F-27 全量回归（JDK8）；F-21/F-22 并发/低堆；F-27 多 JDK 冒烟 | 独立验证（F/验证通道）+ 原泳道修复 | Wave 2/3 |
| 基准 | P-01..P-10 运行、记录、回填报告第 3.2 节 | E 搭框架；各泳道调优 | Wave 3 |
| 文档 | 设计报告/开发计划/versionLog/架构记忆树更新 | F | Wave 2/3 |

**必过门禁：**
- G0：L0 契约冻结编译 + 评审。
- G1：各泳道定向测试全绿（各自命令/证据）。
- G2：`mvn -q test`（JDK8）全绿（包含既有 net 测试无回归）；F-01..F-27 全部通过/归档证据；JDK 11/17/21 核心/WSDL/MTOM 冒烟通过（本机可用 `D:\soft\openjdk11`、`D:\soft\jdk17`、`D:\soft\jdk21`；JDK8 `D:\soft\jdk8`）；源码/import 扫描通过。
- G3：P-01..P-10 基线数据写入报告；无性能门禁退化（相对基线不劣化，合并判定由报告数据说明）；文档/版本日志更新；`git status` 无未预期文件。

> 说明：JDK 9+ 默认无 JAXB，因此 F-27 多 JDK 冒烟以核心/Raw/WSDL/MTOM/代理的“无 JAXB 可加载与清晰报错”为准；JAXB 全量功能测试在 JDK8（内置 JAXB）执行；若需验证 JDK 11+ 提供 JAXB 的运行路径，由外部 classpath 注入 jars 手动执行，不写入 pom（遵守零依赖）。

---

## 6. 风险与回滚

| 风险 | 等级 | 缓解 | 回滚 |
|---|---|---|---|
| 冻结契约遗漏导致并行返工 | 中 | Wave 0 评审清单覆盖 F-01..F-27 所需入口；接口桩先编译；变更流程 | 契约文件可整体恢复至 G0 标签 |
| WSDL 2.0 默认规则/MEP 边界遗漏 | 中 | 标准范围限定（SOAP 1.2 Adjuncts + SOAP 1.1 Note 常用子集）；不支持项显式报错；F-26 覆盖 | 降级为仅 WSDL 2.0 SOAP 1.2 主路径并记录 |
| MIME 解析器 RFC 边界/大附件 OOM | 中 | 独立 `MimeMultipart*` + 单元流/低堆测试 + 大小限制 + temp 清理 | 单测/实现独立可关；不影响无附件路径 |
| JAXB 在 JDK9+ 缺失导致类加载失败 | 高 | `JaxbSupport` 延迟探测；默认路径禁用 import；JDK11+ 冒烟测试强制 | 无 JAXB 环境下核心路径不受影响 |
| 性能不达标（反射/分配/锁） | 中 | 元数据缓存/ThreadLocal 工厂/无锁热路径；P-01..P-10 实测；热点回原泳道调优 | 按基准结果调优；极端情况可降低非关键功能默认开关 |
| 并行文件冲突 | 中 | 单写者 + 互斥范围 + 契约冻结 + 集成前 `git status` 审查 | 丢弃越界修改，回原泳道重做 |
| JDK 版本 API 漂移（误用 Java 9+ API） | 中 | JDK8 编译；源码扫描；JDK8 全量测试 | 立即用 JDK8 修正并重跑 |

---

## 7. 工作量估算（AI 协同，含人工评审/验证）

> 估算前提：零第三方库；统一模型已在 Wave 0 冻结；不包含等待外部真实 WSDL 2.0 厂商服务的时间。

| 波次/泳道 | 估算（人日） | 主要成本 |
|---|---|---|
| Wave 0 契约冻结 | 0.5–1 | API/SPI 设计评审，删 web |
| Lane A 核心协议/客户端 | 2–3.5 | StAX 信封/双版本/流式/异步 + 集成 |
| Lane B MIME/MTOM/附件 | 2–3 | RFC 2046/2387 流式收发 + 限制/清理 + 低堆验证 |
| Lane C WSDL 1.1+2.0 | 3–5 | WSDL 1.1 基线 + WSDL 2.0 增量（约 1.5–3）+ 统一模型/XSD/cache/WsdlClient |
| Lane D JAXB/代理 | 2–3.5 | context 缓存/StAX marshalling/注解代理/附件/Fault/JDK 兼容 |
| Lane E 测试基建/边界/基准 | 1.5–2.5 | MockSoapServer + 基准框架 + 兼容/边界测试 |
| Wave 2 集成/门面/全量回归 | 1.5–2.5 | 跨泳道接线、缺陷修复、F-01..F-27 全量 |
| Wave 3 基准/JDK 矩阵/文档收尾 | 1–2 | P-01..P-10 实跑调优、多 JDK 冒烟、文档 |
| **合计（含并行压缩）** | **约 8–14 人日串行工作量；并行墙钟约 5–8 人日** | 主导成本是跨泳道集成、WSDL 2.0 规范核对、MTOM 边界与多 JDK/性能验证（不是 AI 打字） |

注：AI 直接编码/测试产出通常为小时的量级；上表已含人工评审、修复、环境执行与独立验证。若 WSDL 2.0 压缩到精简范围，Lane C 可降至约 2–3.5 人日（整体节省约 1–1.5 人日）；若增加真实厂商端点联调，需另加外部等待时间。

---

## 8. 完成定义（DoD）

- [ ] `web` 包已删除且全仓无引用；`net.soap` 包结构按报告落地；pom 无新增依赖。
- [ ] 冻结契约类/注解/SPI 与报告 D2 一致；各泳道仅修改授权范围。
- [ ] F-01..F-27 功能用例与 P-01..P-10 基准均有可复现执行记录；JDK8 全量测试全绿。
- [ ] JDK 11/17/21 核心路径冒烟通过；默认加载路径无已移除 Java EE API/Java9+ API。
- [ ] MTOM 流式大附件低堆测试通过；临时文件/FD 清理测试通过。
- [ ] 并发测试（共享 SoapClient/代理）通过；无静态可变配置；热路径无全局锁。
- [ ] 文档（报告/开发计划/versionLog/架构目录树）更新完毕；无未预期 git 变更。
