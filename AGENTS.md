# tingfengutil-java-base 项目规则

纯 Java SE 工具库（对外提供），**不是业务应用**。架构约束、公共 API 取舍、分包与优化流程以 [`doc/architecture-rules.md`](doc/architecture-rules.md) 为准；包级优化进度见 [`doc/package-optimization-plan.md`](doc/package-optimization-plan.md)。

## 必须遵守

1. **公共 API 不因“工程内 0 引用”删除**：这是对外工具库，企业开发可能使用的公共类型/方法必须保留或有明确等价替代；删除/合并前必须按 `doc/architecture-rules.md` 的“公共 API 取舍”逐条确认能力不丢失。
2. **大型工具类统一 `Utils`（public 门面）+ 包级私有 `*Ops`**：Ops 不对外暴露；门面只委托 + Javadoc。
3. **分包规则**：`support.*` 为最底层零领域依赖；`common.constant` 仅放全局常量；领域常量归领域包；禁止跨领域包循环依赖；禁止用 `base`/`internal` 子包堆放仅父包使用的辅助类（放父包做包级私有）。
4. **环境与构建**：Java 8 源码/编译基线；核心零第三方运行时依赖；测试命令 `JAVA_HOME=D:\soft\jdk8 mvn -q clean test`（UTF-8）。
5. **日志与异常**：统一使用 `support.log.LogUtils` 与 `support.exception.BaseException` 体系；禁止直接使用 slf4j/System.out/printStackTrace。
6. **测试**：测试包镜像主代码包；测试支撑类放 `support.test`；改动后必须运行全量测试；新增/调整依赖或包必须通过 `ArchitectureBoundaryTest` 与 `SoapArchitectureBoundaryTest`。
7. **性能优化**：先给复杂度/基准/测试证据，再做优化；不得改变可观察语义；不重复分析/改动已标注验证过的高性能方法（如 `StringUtils.doAppend`）。
8. **文档**：公开包维护 `package-info.java`；架构调整同步更新 `doc/architecture-rules.md`、`doc/package-optimization-plan.md` 及 `.opencode/memory/project/*`。

## 当前阶段

按大包逐个做“结构 + 性能”优化：`support → lang → array → collection → math → datetime → text → crypto → concurrent → pool → cache → bean → io → file → retry → version → net → net.soap → gis → validate`。每个任务完成后更新计划表并跑全量测试。
