# HTTP 模块开发计划与功能候选池

> 范围：`com.tingfeng.util.java.base.net` 及其子包。原则：Java 8、核心零第三方运行时依赖、传输/协议/应用解析分层。

## 当前能力基线

已完成：

- 唯一响应模型 `HttpResponse`：真实 HTTP 状态码；body 默认阻塞读取（10MiB 内存阈值 + `java.io.tmpdir` 溢写，临时文件自动清理）；`getBody(true)` 原始流；
- 状态语义：`execute()` 对任意 HTTP 状态正常返回；非 2xx 默认在 body 数据处理方法抛 `HttpStatusException`（可用 `ignoreStatus(true)` 关闭）；传输失败抛 `HttpException`/`HttpTimeoutException`；
- 转换与流式：`getBodyAsBytes/String`、`getBodyAs(BodyMapper)`、`getBodyAsLines(LineConsumer)`、`BodyMappers`（含流式落盘与进度）、独立 SSE 模块（`Sse.mapper` / `Sse.read` / `Sse.subscribeAsync`）；JSON 不内置；
- 配置：`HttpConfig`（时间/重定向/TLS/缓冲/保活/自动解压/代理/忽略状态/重试/请求体 spool）、`HttpBufferConfig`、`HttpTimeouts`、`HttpRedirectPolicy`、`HttpTlsConfig`、`BodyReadOptions`、`RequestSpoolConfig`；
- 请求体：`RequestBody`（bytes/String/File/InputStream/form/multipart，流式/fixed-length/chunked）、`RequestSpooler`；
- 扩展基础设施：`HttpInterceptor`、`CookieJar`/`InMemoryCookieJar`、`RetryPolicy` + `RetryListener`、`BodyStore`/`DefaultBodyStore`（可替换内存/临时文件存储）、异步 `executeAsync`/`getBodyAsync`/`getBodyAsAsync` + 取消令牌；
- 传输：`HttpTransport` SPI；`JdkHttpTransport`（keep-alive 复用、超时、TLS、取消、callTimeout watchdog）；`PooledSocketTransport`（纯 Java HTTP/1.1 Socket 连接池、池参数/空闲淘汰/获取超时、chunked/fixed 响应、代理、TLS/mTLS、读写超时/取消）；
- SOAP 客户端：`net.soap` 子包（快捷门面 `WebServiceUtils`、线程安全 `SoapClient`）；SOAP 1.2 默认 + 1.1；StAX 流式信封/Header/Fault、动态参数/XML 片段、流式 mapper、异步、MTOM/XOP 流式附件与 base64 内联、WSDL 1.1/2.0 统一模型与缓存/`WsdlClient`、JAXB 编解码/自有注解代理（`inter/` SPI + `impl/` 实现）；详见 `doc/soap-module-design-report.md`、`doc/soap-implementation-plan.md`；
- 集成测试：HTTP/HTTPS 端到端（自签证书、信任库、主机名校验、TLS 版本、mTLS、连接复用）、Cookie 重定向传播、状态重试/超时重试/请求体 spool、异步取消、SSE 流式、BodyStore 注入等。

## 功能候选池（后续迭代）

按优先级排列；实现前需单独评审接口与测试计划。

| 优先级 | 候选功能 | 建议落点 | 关键设计/验收点 |
|---|---|---|---|
| P1 | HTTP/2 传输适配 | `transport` SPI + 独立可选适配模块 | 纯手写 HPACK/多路复用/流控风险过高；保持核心零依赖，通过适配器/可选依赖接入；验证多路复用、流取消、HTTPS ALPN |
| P1 | 可观测事件与指标 | `HttpEventListener`/拦截器默认实现 | 连接新建/复用/淘汰统计、重定向/重试次数、请求耗时、body 字节数、取消/超时原因；不强制日志框架，不输出敏感头/body |
| P1 | 代理认证与 ProxySelector | `HttpConfig` 扩展 `Authenticator`/`ProxySelector` | Basic/Digest 代理认证、CONNECT 凭据、每请求代理选择；注意 JDK 全局 `Authenticator` 线程安全问题 |
| P2 | 自定义 ContentCodec SPI | `codec` 包 | 扩展 br/zstd 等编码；自动协商 Accept-Encoding、按 Content-Encoding 链式解码、与自动解压开关/阈值统计协同 |
| P2 | 自定义 DNS/连接路由 | `DnsResolver`/Socket 工厂 SPI | 自定义域名解析、连接超时细化、IPv6 优先策略；用于 `PooledSocketTransport` |
| P2 | 失败重连/连接池健康探活增强 | `transport.pool` | 空闲连接主动探活、优雅关闭、连接预热、租约统计/管理 API；避免把失败连接放回池 |
| P2 | 上传/下载进度与断点续传 | `RequestBody`/`BodyMappers` | 上传进度回调、`Range`/`If-Range` 下载、临时文件原子替换；与 `BodyStore` 清理策略配合 |
| P2 | Cookie 增强 | `net.cookie` | `SameSite` 策略执行、公有后缀列表（Psl）领域校验、持久化文件/加密示例、CookieJar 自定义实现文档与示例 |
| P3 | 请求/响应压缩上传 | `RequestBody` 包装/Codec SPI | 请求体 gzip 编码、Content-MD5/摘要校验；需服务端兼容性开关 |
| P3 | 结构化流式响应扩展 | 独立 application 模块（类 `sse`） | NDJSON/JSON Lines、Server-Sent Events 重连（Last-Event-ID/retry）、WebSocket 握手与帧协议（需独立大模块评审） |
| P3 | 响应式/背压适配 | 可选适配模块 | 与 Java 8 兼容的回调/`CompletableFuture` 之外的 Reactive Streams 适配；避免引入核心依赖 |
| P3 | 缓存层 | 拦截器/缓存模块 | HTTP Cache-Control/ETag/Last-Modified、磁盘缓存与缓存键规则；默认关闭，避免错误缓存 |
| P3 | Benchmark 与性能看板 | `src/test` 性能基准或独立脚本 | 连接池吞吐/复用率、SSE 内存上限、body 溢写磁盘 IO、mallocs/拷贝对比；不引入运行时依赖 |
| P4 | HTTP/3 (QUIC) | 独立扩展模块 | 成本极高，仅作为远期评估，不进入当前核心 |

## 维护约束

- 任何新能力不得破坏现有 `HttpResponse` 一次性 body 语义、状态校验默认值、临时文件清理与取消资源释放；
- 新增传输实现必须通过现有 `HttpTransport` SPI 接入，并补齐明文/HTTPS、连接复用、超时、取消和异常路径测试；
- 新增应用层协议必须独立包/模块，核心包不反向依赖；
- 文档与测试同步更新，功能候选池变更记录在本文件。
