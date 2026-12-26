# 大包逐个优化计划（结构 + 性能）

> 规则见 [`architecture-rules.md`](architecture-rules.md)。每个大包一个任务，按依赖从底向上（`从前到后`）推进；
> 每个任务完成必须满足 DoD 并跑 `JAVA_HOME=D:\soft\jdk8 mvn -q clean test`。

| 序号 | 任务包 | 范围 | 状态 | 备注 |
|---:|---|---|---|---|
| 1 | `support` | log / exception / test / stopwatch | ✅ 已完成 | TestUtils→门面+3 个包私有 Ops（TestOpsSupport/ConcurrentTestOps/ConcurrencyDiagnosticOps/TimeoutTestOps）；补齐 withResults/withBarrier 超时异常；LogUtils 新增 isWarnEnabled/isErrorEnabled，级别关闭时跳过 String.format 与参数 toString；新增 LogUtilsTest |
| 2 | `lang` | lang、base、function、reflect、runtime | ✅ 已完成 | EnumUtils 拆门面+EnumLookupOps（54 个公开方法不变）；枚举缓存改嵌套 Map 去掉热路径 UnionKey 分配；6 处 Stream 改直接循环；StringSearchOps 2 处正则编译改走 RegExpUtils 有界缓存 |
| 3 | `array` | ArrayUtils + Array*Ops | ✅ 已完成 | 门面+5 Ops 结构合规；map(2 个重载)与 filter 由 Stream 管道改为直接循环/类型化数组，避免管道对象与装箱，行为与组件类型语义保持一致 |
| 4 | `collection` | collection、base、tree | ✅ 已完成 | CollectionUtils 拆门面 + CollectionQueryOps/CollectionConvertOps；isContainAny/getOne/getFirst/getLast/eq(Set)/createSet/getList(String,regex) 去 Stream 管道改为直接循环（45 个公开方法签名与文档保持） |
| 5 | `math` | math、fraction | ✅ 已完成 | RandomUtils 预计算常用字符集常量，常用随机串 API 免 varargs/键拼接/Map 查找；ThreadLocalRandom 提到循环外（每字符一次降为每次调用一次）；getRandomValue 去 Stream 管道；fraction 领域类型内聚无拆分 |
| 6 | `datetime` | DateUtils / LocalDateUtils / DateFormat | ✅ 已完成 | DateUtils 拆门面 + DateOps（公共配置字段与常量保留在门面，静态初始化委托 DateOps.init）；LocalDateUtils 新增有界 DateTimeFormatter 缓存（128 项）复用格式器；getRangeItems 两处 Stream 改循环 |
| 7 | `text` | text、regex、html、template、token | ✅ 已完成（复核） | 前序重构已具备：Patterns 预编译常量、RegexCache 有界缓存、TemplateCache 无锁命中+有界 FIFO、TextBuffers 线程复用；无 >500 行工具类、无每次 Pattern.compile，未发现需改动热点 |
| 8 | `crypto` | crypto、digest、AlgorithmType、EncryptionUtils | ✅ 已完成 | MD5Strategy/SHAStrategy 由每次 MessageDigest.getInstance 改为复用 DigestPoolHolder 固定摘要池（池化复用、语义不变）；其余策略/门面结构合规 |
| 9 | `concurrent` | concurrent | ✅ 已完成 | NamedThreadFactory 线程命名由 String.format 改为直接拼接（避免 Formatter 开销）；线程池/限频/ThreadLocal 已采用原子窗口与命名工厂，复核通过 |
| 10 | `pool` | pool | ✅ 已完成 | 池实现热路径已为高性能设计，本轮不改核心；定位 `testUnboundedQueueQueueFirstNeverExceedsCore` 失败根因：测试未等待 w1 入队就启动 w2，调度竞争导致 FIFO 断言不稳定，已改为按序确认入队；Policy 连续回归通过；等待断言由 2s 放宽至 5s |
| 11 | `cache` | cache | ✅ 已完成 | SimpleCacheHelper/条目模型/缓存枚举/Supplier + 通用块缓存抽象 CacheReader/CacheWriter + FileRangeCache（原 io 包迁入）；cache 包零项目依赖，io.RangeCachingInputStream 单向依赖 cache |
| 12 | `bean` | bean、converter、copier | ✅ 已完成（复核） | BeanUtils 786 行已是纯门面（委托 BeanCopier/BeanDesc/ConverterUtils），Ops/引擎分层清晰；转换器注册表与 BeanCopier/BeanDesc 已使用 ConcurrentHashMap + SimpleCacheHelper 缓存反射元数据，错误路径 String.format 非热点；无安全高收益改动 |
| 13 | `io` | io、cache、cache.store、cache.exception | ✅ 已完成 | IOUtils 唯一门面 + 包级私有 Stream*Ops + LineIterator；通用缓存抽象/文件实现（CacheReader/CacheWriter/FileRangeCache）归位顶层 cache 包，io 仅保留流式适配 RangeCachingInputStream（依赖方向 io→cache） |
| 14 | `file` | file、strategy、csv | ✅ 复核完成 | FileUtils 门面 + 包级私有 File*Ops/strategy 已符合规范；拷贝策略使用固定缓冲/Channel 零拷贝、异步背压与进度回调；CSV 复用 BeanCopier 转换；本轮复核无安全高收益改动 |
| 15 | `retry` | retry、strategies | ✅ 复核完成 | RetryUtils 门面 + RetryerBuilder/Retryer 职责清晰；退避/等待/停止策略均为独立小类（O(1) 计算，无共享可变状态）；本轮复核无改动 |
| 16 | `version` | version | ✅ 复核完成 | VersionUtils 门面 + VersionParser SPI + PatternVersionParser（编译一次 Pattern 复用）；文件均 <200 行，结构清晰；本轮复核无改动 |
| 17 | `net` | net 核心、transport、transport.pool、body、cookie、sse | ✅ 复核完成 | HTTP 根包公共 API + 包级私有 HttpExecutor/CancellableFuture；transport SPI + JdkHttpTransport/PooledSocketTransport 双实现；body BodyStore、cookie、sse 子包边界清晰；已有连接池/流式/背压/多测试覆盖，本轮复核无改动 |
| 18 | `net.soap` | soap、spi、impl、wsdl、annotation | ✅ 已完成（部分遗留） | 公共 API 与 SPI 分层明确，架构边界测试守护；impl-only 类型 MimeMultipartReader/MimeMultipartWriter/SoapMultipartBody/XsdMetadataParser 收为包级私有，减少公共 impl 表面积；StaxWsdlParser（1292 行）拆分与 SoapClient 直接依赖 impl 收敛留待后续专项 |
| 19 | `gis` | gis、op | ✅ 复核完成 | GisUtils 为 24 个公开方法的门面，委托 EarthOp 策略族（WGS84/Vincenty/Karney/Spherical/EGM96）；策略实例单例预检查，热点算法各自封装；本轮复核无改动 |
| 20 | `validate` + `common.constant` | ValidateUtils、全局常量 | ✅ 复核完成 | ValidateUtils 单类 403 行、私有构造、无状态；common.constant 仅保留 Constants/SystemConstants 全局常量；本轮复核无改动 |
