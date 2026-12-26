# 架构与开发规则（tingfengutil-java-base）

> 本文件是仓库内权威规则（随代码版本化）；`.opencode/memory/project/*` 为同步副本，冲突时以本文件为准。
> 适用于新增功能、重构、分包调整、性能优化与公共 API 评审。

## 1. 项目定位与基线

- 纯 Java SE **对外工具库**，jar 打包；核心零第三方运行时依赖（SLF4J/Lombok 为 provided；JUnit/fastjson 仅测试）。
- Java 8 源码/编译基线；禁止 Java 9+ API。
- 构建/验证命令：`JAVA_HOME=D:\soft\jdk8 mvn -q clean test`（Windows PowerShell 下先设 `$env:JAVA_HOME='D:\soft\jdk8'`）。
- 日志统一走 `com.tingfeng.util.java.base.support.log.LogUtils`；异常继承 `support.exception.BaseException`。
- 公共包必须有 `package-info.java` 说明职责与依赖方向。

## 2. 公共 API 取舍（防误删红线）

> **对外工具库的公共类型不因“工程内 0 引用”删除。** 企业开发工程中可能使用的公共能力必须保留；内部引用数只是信号，不是删除依据。

保留/归位优先：能保留就保留，并按领域归位、统一命名；不保留只允许以下情形，且必须能说清“能力去向”：

| 情形 | 处理 | 例子 |
|---|---|---|
| 能力与 JDK 标准接口或已保留 API **签名/语义完全等价**的零增量别名 | 不重复定义，调用方用标准类型 | `ConvertI`→`Function`、`Base64ConvertToStringI`→`BiFunction`、`Function1`→`Function` |
| **纯内部实现细节**，外部无入口或不构成通用工具 | 收为包级私有或合并进实现 | 旧 `*Ops` 若被提升；`BeanCopyFun` 等无任何 API 消费的孤立接口 |
| 与保留 API **重复且冲突**的旧数据（如被替代的过时枚举/实现模型） | 合并到归属领域并保留能力 | 算法枚举统一归入 `crypto`；缓存条目模型归入 `cache` |

要求：
- 删除任何 public 类型/方法前，在 PR/变更说明中列出“原类型 → 新归属/等价 API”，并同步 `doc/package-optimization-plan.md`。
- 公共工具类/模型/常量即使暂无内部调用也要有 Javadoc 与基础测试（尤其是恢复/新增的公共 API）。
- 1.0 不要求旧包名兼容，但**不允许丢失能力**；旧能力改名时统一命名风格。

### 命名约定

- 类：`XxxUtils`（public 静态门面，`final` + 私有构造）、`XxxHelper`（有状态/实例化）、`XxxOps`（包级私有实现）、`XxxException`。
- 接口：UpperCamelCase，**不加 `I` 前缀/后缀**（遗留仅保留在已归档不推荐位置或已重命名）。
- 函数式接口：统一参数个数后缀，参数类型 `T1..Tn`、结果 `R` 置末，方法名对齐 JDK：
  - 0~2 参直接用 JDK `Supplier`/`Runnable`、`Function`/`Consumer`、`BiFunction`/`BiConsumer`；
  - 3~10 参用 `lang.function.Function3`~`Function10`、`Consumer3`~`Consumer10`，均提供 `andThen`。
- 包名：领域语义；禁止 `inter`（用 `spi`）；`base`/`internal`/`support` 子包只放真正的公共基础类型/SPI/独立子领域。

## 3. 分包与依赖规则

目标分层（依赖只允许指向下层或同层已声明的单向关系）：

```text
L0   support.{log, exception, test, stopwatch}       零领域依赖（log 仅可选 SLF4J）
L0.5 common.constant（仅 Constants/SystemConstants）、lang.base、pool
L1   领域工具：lang, array, collection, math, datetime, text, crypto,
     concurrent, cache, bean, io, file, retry, version, gis, validate
L2   资源/协议：net, net.transport(transport.pool), net.body, net.cookie, net.sse
L3   协议扩展：net.soap（annotation / spi / impl / wsdl）
```

硬约束（由 `ArchitectureBoundaryTest` + `SoapArchitectureBoundaryTest` 自动校验）：
1. `support.*` 不得依赖 `support` 之外的任何项目包。
2. `common.constant`、`lang.base`、`cache`、`io.cache.exception` 不得依赖项目内其他包。
3. `io.cache.store` 不得依赖 `io.cache` 流层（共享异常在 `io.cache.exception`）。
4. `file.strategy` 不得依赖 `file` 门面层（常量/回调定义在策略层内）。
5. `net` 核心不得反向依赖 `net.soap`；`net.soap.impl` 不对外承诺稳定契约（对外入口是 `net.soap` 与 `net.soap.spi`）。
6. **跨领域包之间禁止循环依赖**（同模块父子包互依如 `lang ↔ lang.reflect` 允许）；依赖图必须为 DAG。
7. 位于子包的辅助类如果不是公开 API，就不应建子包（Java 8 下跨包只能 public）：放回父包做包级私有。
8. 领域常量/枚举随领域包走：`common.constant` 只留全局常量；领域内常量不得放 `common`。

## 4. 大型工具类：Utils + Ops

- 对外只暴露一个 public 门面 `XxxUtils`（`final` + 私有构造，负责 Javadoc 与委托）；实现拆到同包的包级私有 `Xxx*Ops`（按职责，禁止被外部 import）。
- 判定“需要拆分”：单文件 > ~500 行或明显承载 ≥2 类职责；拆分按“变更原因/职责”而非按行数机械切割。
- 新增功能优先按职责放入已有 Ops；新增 Ops 需同包且包级私有；门面方法只做一行委托。
- 已有范本：`lang.StringUtils`、`file.FileUtils`、`io.IOUtils`、`array.ArrayUtils`、`lang.runtime.RuntimeUtils`、`support.test.TestUtils`。

## 5. 扩展性与维护性

- 可替换点放 SPI（`*.spi` 或公开接口包），默认实现放 `impl`/子包；依赖方向 `api → spi ← impl` 或 `api → 单一工厂 → impl`，禁止核心层散乱 import 实现细节。
- 配置对象不可变 + Builder；客户端/模型线程安全契约写入 Javadoc。
- 不使用全局可变静态配置；禁止在构造函数做重 IO；资源关闭/清理走 try-with-resources 或明确 `close()`。
- 公共包 `package-info.java` 写清：职责、依赖方向、线程安全、典型用法。
- 测试包镜像主代码包；测试支撑类/异常/模型放 `support.test`（对外公开）；测试不得引用包级私有实现（除非同包测试需要的白盒测试）。
- 新增/移动包时同步更新：`package-info.java`、`ArchitectureBoundaryTest`（禁止边/自包含规则）、本文件、`doc/package-optimization-plan.md`。

## 6. 性能优化规约

1. **先证后改**：任何“性能问题/优化”结论须有复杂度分析 + 单元测试/基准证据；不允许仅凭直觉改实现。
2. **保持语义**：输出、异常、线程安全、资源释放、日志行为一致；性能优化不得引入行为回归。
3. **热点优先**：避免无界 String 格式化/拷贝/装箱、锁竞争、重复反射/正则编译；优先复用池/缓存/不可变对象。
4. 已标记验证过的高性能方法（如 `StringUtils.doAppend`）非必要不重构。
5. 每个大包优化任务需给出：结构审查结论、优化点清单（含前后复杂度/基准）、测试结果。

## 7. 每个大包任务的完成定义（DoD）

- [ ] 结构：门面/Ops/子包/可见性符合本文；无跨领域环、无越层依赖、无孤立辅助子包。
- [ ] 公共 API：无能力丢失；命名统一；新增/恢复类型有 Javadoc + 基础测试。
- [ ] 性能：热点路径审查有结论；优化有证据且无行为回归。
- [ ] 文档：`package-info.java`、本文件/计划表/memory 同步。
- [ ] 验证：`JAVA_HOME=D:\soft\jdk8 mvn -q clean test` 通过；`ArchitectureBoundaryTest`、`SoapArchitectureBoundaryTest` 通过。
