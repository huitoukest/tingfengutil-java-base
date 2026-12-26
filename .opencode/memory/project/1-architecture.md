# 项目架构 — tingfengutil-java-base

## 项目性质

纯 Java SE 工具库（非 Web 项目），打包方式 `jar`，Java 8 源码/编译基线，核心零第三方运行时依赖（仅测试用 JUnit、fastjson；`slf4j` / `lombok` 为 provided）。

## 物理结构

包根路径：`com.tingfeng.util.java.base`（1.0 重构后）

```text
com.tingfeng.util.java.base/
├── support/                          ← 支撑全项目工具开发的横切基础设施（只依赖 JDK，零领域依赖）
│   ├── log/                          ← LogUtils（零项目依赖叶子）
│   ├── exception/                    ← BaseException / InfoException 等通用异常体系
│   ├── test/                         ← TestUtils + 测试异常 + 测试结果模型（对外公开）
│   └── stopwatch/                    ← StopWatch
├── common/
│   └── constant/                     ← 仅全局常量：Constants、SystemConstants
├── lang/                             ← 语言工具（public 门面 + 包级私有 *Ops）
│   ├── base/                         ← 公共值类型：Tuple2/3/4、EntryBean、UnionKey、IEnum、TrieNode、ObjectType、PrimitiveType、ObjectTypeString
│   ├── function/                     ← 多参函数式接口：Function3..10、Consumer3..10、PropertyFunction（0~2 参直接用 JDK）
│   ├── reflect/                      ← 反射/泛型工具（原 lang.support）
│   ├── runtime/                      ← RuntimeUtils + 运行时信息模型 + 包级私有 Ops
│   └── ...
├── array/                            ← ArrayUtils 门面 + 包级私有 Array*Ops（Query/Modify/Convert/Format/Math）
├── collection/
│   ├── base/                         ← 自定义集合/树节点 + ReadWriteArrayList（原 common.collection）
│   └── tree/                         ← 树遍历策略 + TraversalPolicy + TreeHelper（原 collection.support.tree）
├── math/                             ← 数值/统计/随机；fraction/ 为分数体系（原 math.base）
├── datetime/                         ← DateUtils、LocalDateUtils、DateFormat（不依赖 lang/text）
├── text/                             ← 文本门面 + html/regex/template/token/internal
├── crypto/                           ← 加解密/哈希 + EncryptionUtils + EncryptionAlgorithmType + AlgorithmType + digest/
├── concurrent/                       ← 并发线程工具（NamedThreadFactory 包级私有）
├── pool/                             ← 通用资源池
├── cache/                            ← SimpleCacheHelper + CacheSupplier + 缓存条目模型 + CacheType + CacheReader/CacheWriter/FileRangeCache（通用块缓存）
├── bean/                             ← BeanUtils + CommonType + converter/ + copier/
├── io/
│   ├── IOUtils（统一 public 门面）+ LineIterator + 包级私有 Stream*Ops
│   └── cache/                        ← 缓存流 API
│       ├── store/                    ← 缓存存储抽象与文件实现
│       └── exception/                ← CacheStreamException / CacheStorageException 等
├── file/                             ← FileUtils 门面 + 包级私有 File*Ops + strategy/ + csv/
├── retry/                            ← RetryUtils + 重试框架（原 common.utils.retry）
├── version/                          ← VersionUtils + 版本解析（原 common.utils.version）
├── net/                              ← HTTP 客户端（根包公共 API + 包级私有编排）
│   ├── body/ cookie/ sse/
│   ├── transport/（pool/：PoolConfig → ConnectionPoolConfig、PoolStats → ConnectionPoolStats）
│   └── soap/                         ← SOAP 客户端
│       ├── annotation/ wsdl/
│       ├── spi/                      ← 扩展 SPI（原 net.soap.inter）
│       └── impl/                     ← 实现细节
├── gis/                              ← 地理坐标计算（op/ 算子）
└── validate/                         ← 参数校验
```

## 依赖组织原则

1. **按领域分包**；`base`/`support` 子包只承载真正的公共基础类型或公开扩展点，父包私有辅助类留在父包做包级私有（Java 8 无法跨包隐藏）。
2. **支撑包 `support.*` 是零领域依赖的最底层**：`support.log`、`support.exception`、`support.test`、`support.stopwatch` 只依赖 JDK（log 可选 SLF4J）。
3. **大型工具类统一 `Utils`（public 门面）+ 包级私有 `*Ops`（按职责拆分）**：`lang`、`file`、`io`、`array`、`lang.runtime`、`collection`、`datetime`、`support.test`、`net.soap` 均已按此组织。
4. **领域间禁止跨领域环依赖**（父子包互依除外，如 `lang` 与 `lang.reflect` 属同模块）；已消除：array↔lang/math、lang↔datetime、TraversalPolicy 反向依赖、lang.inter↔math.base、file↔file.strategy、根包↔datetime↔pool 等环。
5. **`net` 核心禁止反向依赖 `net.soap`**；`net.soap` 依赖 `net` 公开 API 与 `net.body`。`io.cache` 依赖 `io.cache.store`，存储层不反向依赖流层。
6. **`common` 仅保留全局常量**；领域类型/枚举归属领域包（TraversalPolicy→collection.tree、EncryptionAlgorithmType/AlgorithmType→crypto、RandomType/BigNumberConstants→math、ObjectType/PrimitiveType/ObjectTypeString→lang.base、CacheType/缓存条目模型→cache）。
7. **对外公共工具不因“工程内未引用”而删除**：通用能力（多参函数式接口、元组、缓存条目模型、常量枚举等）保留并统一命名/归位；仅当能力与 JDK 或已保留 API 完全等价（如 ConvertI≈Function、base64 回调≈BiFunction）或属纯内部实现细节时才不重复提供。
8. **架构边界由源码扫描测试固化**：`src/test/java/com/tingfeng/util/java/base/arch/ArchitectureBoundaryTest.java` 校验支撑/基础包自包含、分层不反向依赖（store↛stream、file.strategy↛file 门面、net 核心↛net.soap）、非嵌套包无循环依赖。

## 当前状态（20 个大包任务全部完成）

- 20 个大包结构/性能任务已全部完成并记录于 `doc/package-optimization-plan.md`，无未决待办项。
- 已完成拆分示例：EnumUtils→EnumUtils+EnumLookupOps；CollectionUtils→门面+Query/Convert Ops；DateUtils→门面+DateOps；StaxWsdlParser→门面+WsdlParserOps；TestUtils→门面+4 Ops。
- `net.soap` 根包只通过 `impl.SoapEngine` 单一入口访问实现；impl-only 类型已收为包级私有。
- 缓存分层：`io.RangeCachingInputStream`（流式适配）单向依赖 `cache.{CacheReader,CacheWriter,FileRangeCache}`（通用块缓存）；`io.cache` 为独立缓存流/存储体系。
- 维护约定：新增公开包/依赖时同步 `package-info.java` 与 `ArchitectureBoundaryTest` 约束，并保持 `JAVA_HOME=D:\soft\jdk8 mvn -q clean test` 全绿。
