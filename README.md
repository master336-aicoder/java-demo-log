# Java 日志框架深度实践

配套技术博客《Java 日志框架深度实践：SLF4J、Logback、Log4j2、结构化日志与 MDC 全解析》的完整可运行代码。

> 完整博客：[docs/Java日志框架深度实践.md](docs/Java日志框架深度实践.md)
> 所有代码均在麒麟 V10 + JDK 21 + Maven 3.9.9 环境编译、运行、测试通过（8 个测试全部通过）。

## 技术栈版本

| 组件 | 版本 |
|------|------|
| SLF4J | 2.0.16 |
| Logback | 1.5.16 |
| logstash-logback-encoder | 8.0 |
| Log4j2 | 2.24.3 |
| LMAX Disruptor | 3.4.4 |
| JUnit | 5.11.4 |

## 模块结构

```
java-demo-log/
├── log-common/     TraceId 生成、MDC 工具、支持 MDC 传播的线程池、业务服务模拟
├── logback-demo/   SLF4J + Logback：控制台/滚动/异步/JSON/ERROR 单独文件/过滤器
├── log4j2-demo/    SLF4J + Log4j2：AsyncLogger/JsonTemplateLayout/ThreadContext
└── docs/           深度技术博客（Markdown）
```

## 快速开始

### 1. 环境要求

JDK 21+，Maven 3.9+，需要能访问 Maven 中央仓库。

### 2. 编译与测试

```bash
mvn clean test
```

预期：`Tests=8, Failures=0, Errors=0, Skipped=0`，`BUILD SUCCESS`。

### 3. 运行 Logback 演示

```bash
mvn clean install -DskipTests
mvn -q -pl logback-demo dependency:build-classpath -Dmdep.outputFile=/tmp/cp-logback.txt
java -cp "logback-demo/target/classes:$(cat /tmp/cp-logback.txt)" \
     com.demo.log.back.LogbackDemoMain
```

观察点：每行日志都带 `[traceId]`，线程池线程 `logback-pool-1` 的日志同样带 traceId。

### 4. 运行 Log4j2 演示

```bash
mvn -q -pl log4j2-demo dependency:build-classpath -Dmdep.outputFile=/tmp/cp-log4j2.txt
java -cp "log4j2-demo/target/classes:$(cat /tmp/cp-log4j2.txt)" \
     com.demo.log.log4j2.Log4j2DemoMain
```

观察点：SLF4J MDC 映射到 Log4j2 ThreadContext，JSON 模板把 traceId 提升为顶层字段。

### 5. 查看结构化日志

从**项目根目录**运行时，日志落在 `target/logs/`：

```bash
cat target/logs/logback-structured.json
cat target/logs/log4j2-structured.json
```

## 关键代码索引

| 主题 | 文件 |
|------|------|
| MDC 工具类 | `log-common/.../MdcUtils.java` |
| MDC 跨线程池传递 | `log-common/.../MdcAwareExecutor.java` |
| 业务日志模拟 | `log-common/.../OrderService.java` |
| Logback 主配置 | `logback-demo/src/main/resources/logback.xml` |
| Logback 测试配置 | `logback-demo/src/test/resources/logback-test.xml` |
| Logback JSON 编码器 | `logback.xml` 中的 `LogstashEncoder` |
| Log4j2 主配置 | `log4j2-demo/src/main/resources/log4j2.xml` |
| Log4j2 JSON 事件模板 | `log4j2-demo/src/main/resources/log4j2-event-template.json` |
| Log4j2 测试配置 | `log4j2-demo/src/test/resources/log4j2-test.xml` |
| Logback 集成测试 | `logback-demo/src/test/java/.../LogbackIntegrationTest.java` |
| Log4j2 集成测试 | `log4j2-demo/src/test/java/.../Log4j2IntegrationTest.java` |

## 验证覆盖

| 测试 | 验证内容 |
|------|----------|
| Pattern + MDC | 日志文件中包含 traceId 与格式化消息 |
| JSON 结构化 | MDC 字段提升为 JSON 顶层字段、level/message/service 正确 |
| 线程池 MDC | 提交线程的 traceId 传递到工作线程，且执行后不残留 |
| 异常栈 | ERROR 日志包含完整 `IllegalStateException` 栈 |

## 注意事项

1. **只保留一个 SLF4J 绑定**。本项目两个 demo 模块各自独立绑定：logback-demo 用 `logback-classic`，log4j2-demo 用 `log4j-slf4j2-impl`，不要把它们放进同一个 classpath。
2. **JsonTemplateLayout 在独立构件** `log4j-layout-template-json` 中，仅引入 `log4j-core` 会报元素无法识别。
3. **Log4j2 2.24 的 MDC resolver 名称是 `mdc`**，不是 `contextData`。
4. **AsyncLogger 需要 disruptor 依赖**，否则静默回退到同步。
5. **相对日志路径基于 JVM 工作目录**，不是模块目录。
6. 详细信息与踩坑记录见博客第 10 章、第 11 章。
