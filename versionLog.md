# 版本变更日志

## 1.0.0 系列
| 版本 | 日期 | 更新说明 |
|------|------|---------|
| 1.0.0 | 2026-12-26 | 新增 `net.soap` SOAP 客户端模块：SOAP 1.1/1.2、MTOM/XOP 流式附件、WSDL 1.1/2.0、JAXB 代理、自有注解与并发安全；移除遗留 `web` 模块；JDK 8+ 运行时兼容与 JDK 11/17/21 测试通过 |

详细日志：[查看详细日志](./versionLog/1.0.0.md)

## 0.2.x 系列
| 版本 | 日期 | 更新说明 |
|------|------|---------|
| 0.2.6 | 2026-04-12 | 增强前缀树、HttpUtils；修复StringUtils兼容性问题 |
| 0.2.5 | 2024-05-20 | 修复TreeUtils遍历level问题 |
| 0.2.4 | 2024-04-10 | 修复LocalDateUtils#getDateString bug |
| 0.2.3 | 2024-01-05 | 新增ArrayUtils.join、shuffle方法 |
| 0.2.2 | 2023-11-06 | 增强CacheSupplier、日期工具类、CSVUtil优化 |
| 0.2.1 | 2023-08-10 | TimeBufferConsumerList优化、CollectionUtils修复 |

详细日志：[查看详细日志](./versionLog/0.2.md)

---

maven 引用:
```xml
        <dependency>
          <groupId>com.tingfeng</groupId>
          <artifactId>tingfengutil-java-base</artifactId>
          <version>0.2.6</version>
        </dependency>
```
