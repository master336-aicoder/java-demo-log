# Java 日志框架深度实践：SLF4J、Logback、Log4j2、结构化日志与 MDC 全解析

> 配套代码仓库：`https://pa.master336.cn:3080/share/java-demo-log.git`
> 所有代码均在麒麟 V10 + JDK 21 + Maven 3.9.9 环境编译、运行、测试通过（8 个测试全部通过）。
> 本文涉及版本：SLF4J 2.0.16、Logback 1.5.16、Log4j2 2.24.3、logstash-logback-encoder 8.0、LMAX Disruptor 3.4.4。

---

## 目录

1. [从 System.out.println 说起：为什么需要日志框架](#1)
2. [日志框架演进史：JUL、JCL、Log4j 1.x、SLF4J、Logback、Log4j2](#2)
3. [SLF4J 门面模式：绑定、桥接与占位符的秘密](#3)
4. [Logback 深入：Logger、Appender、Encoder 与异步落盘](#4)
5. [Log4j2 深入：插件体系、AsyncLogger 与 JsonTemplateLayout](#5)
6. [结构化日志：从"给人看"到"给机器看"](#6)
7. [MDC 深度解析：ThreadLocal、链路追踪与线程池传递](#7)
8. [生产落地：级别规范、脱敏、切割与可观测性联动](#8)
9. [性能对比与方案选型](#9)
10. [常见踩坑与排错手册](#10)
11. [验证环境与完整运行记录](#11)
12. [结语](#12)
13. [附录 A：大白话再讲一遍（异步日志与 JSON 日志）](#appendix-a)

---

<a id="1"></a>

## 1. 从 System.out.println 说起：为什么需要日志框架

先看一段"能跑"的代码：

```java
public void create(Order order) {
    System.out.println("创建订单: " + order.id());
    try {
        inventory.deduct(order);
    } catch (Exception e) {
        e.printStackTrace();
        throw e;
    }
}
```

它能跑，但在生产环境会立刻暴露出一堆问题：

1. **无法分级**：调试信息与错误信息混在一起，线上想关掉调试日志只能改代码重新发版。
2. **没有上下文**：`创建订单: 1001` 不知道是哪台机器、哪个线程、哪个请求、什么时间。
3. **输出目标僵化**：只能打到标准输出，想写文件、按天切割、发到 Kafka 都得改代码。
4. **性能黑洞**：字符串 `"创建订单: " + order.id()` 无论日志是否开启都会拼接；`printStackTrace()` 是同步刷栈，高 QPS 下能拖垮吞吐。
5. **无法检索**：几十个字段拼成一行自然语言，ELK / Loki 里只能做全文搜索，无法做结构化聚合。

日志框架解决的正是这些问题，它的核心抽象非常朴素：

```
业务代码  --(门面 API)-->  日志框架  --(Appender)-->  控制台 / 文件 / Kafka / ES
                              |
                              +--(Layout/Encoder)--> 决定"长什么样"
                              |
                              +--(Filter/Level)----> 决定"要不要记"
```

一句话概括：**日志框架 = 分级开关 + 上下文注入 + 格式化输出 + 可插拔目的地 + 异步缓冲**。

而 SLF4J 是这套体系里的"门面"，Logback 和 Log4j2 是"实现"。下面逐一拆解。

---

<a id="2"></a>

## 2. 日志框架演进史：JUL、JCL、Log4j 1.x、SLF4J、Logback、Log4j2

理解现状，必须先理解历史。Java 日志领域曾有"四方混战"，很多遗留问题至今仍在影响我们的依赖树。

### 2.1 时间线

| 时间 | 框架 | 关键事件 |
|------|------|----------|
| 1996 | Log4j 1.x | Ceki Gülcü 创建，成为事实标准，后捐给 Apache |
| 2002 | JUL (`java.util.logging`) | JDK 1.4 内置，API 设计保守，早期性能不佳 |
| 2003 | Commons Logging (JCL) | Apache 的"门面"，用动态查找适配 Log4j/JUL，类加载器问题频发 |
| 2006 | SLF4J | Ceki 离开 Apache 后创建，简单、稳定、编译期绑定 |
| 2011 | Log4j 2.x | Apache 重写，吸收 Logback 优点，主打异步与插件化 |
| 2012 | Logback 1.0 | SLF4J 原生实现，设计现代，成为 Spring Boot 默认 |

### 2.2 为什么门面是必要的

假设你的应用依赖了三个库：

- A 库用 Log4j 1.x
- B 库用 JUL
- C 库用 Logback

如果没有门面，你的应用要同时配置三套日志系统，日志格式五花八门，级别开关各自为政。门面模式把这个问题变成：

```
应用代码 --SLF4J API--> 唯一绑定（Logback 或 Log4j2）
                          ^
                          |
             桥接层：jcl-over-slf4j / log4j-over-slf4j / jul-to-slf4j
                          ^
                          |
              第三方库仍在用老 API，但日志被"劫持"到统一实现
```

这就是 SLF4J 的核心价值：**让代码依赖抽象，让应用决定实现**。

### 2.3 一个必须记住的原则：只保留一个绑定

SLF4J 在启动时会扫描 classpath 找 `SLF4JServiceProvider`（SLF4J 2.x）或 `StaticLoggerBinder`（1.x）。如果找到多个实现，会打印警告并随机选一个：

```
SLF4J: Class path contains multiple SLF4J providers.
SLF4J: Found provider [ch.qos.logback.classic.spi.LogbackServiceProvider@...]
SLF4J: Found provider [org.apache.logging.slf4j.SLF4JServiceProvider@...]
```

排查方法：

```bash
# Maven 查看依赖树中的日志实现
mvn dependency:tree -Dincludes=org.slf4j:*,ch.qos.logback:*,org.apache.logging.log4j:*
```

排除规则：

```xml
<exclusions>
    <exclusion>
        <groupId>ch.qos.logback</groupId>
        <artifactId>logback-classic</artifactId>
    </exclusion>
</exclusions>
```

---

<a id="3"></a>

## 3. SLF4J 门面模式：绑定、桥接与占位符的秘密

### 3.1 API 层：你真正写的代码

```java
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

private static final Logger log = LoggerFactory.getLogger(OrderService.class);

log.info("创建订单开始, orderId={}, amount={}", order.id(), order.amount());
log.error("创建订单失败, orderId={}", order.id(), e);
```

注意两个细节：

1. `Logger` 用 `static final`：每个类一个实例，避免每次调用都查找。
2. 最后一个参数如果是 `Throwable`，SLF4J 会识别为异常对象并打印完整栈，而不是当成 `{}` 的占位参数。

### 3.2 `{}` 占位符：不只是好看

字符串拼接的代价：

```java
// 反例：即使日志级别是 ERROR，INFO 的字符串拼接也会执行
log.debug("用户详情: " + expensiveToString(user));
```

占位符的代价：

```java
// 正例：只有 DEBUG 开启时才序列化参数
log.debug("用户详情: {}", user);
```

SLF4J 内部先判断 `isDebugEnabled()`，只有开启时才调用参数的 `toString()`。在高 QPS 且大量 DEBUG 日志被关闭的场景，这个差异是数量级的。

但要注意 **参数求值的边界**：

```java
// 仍然是反例！方法调用发生在 log.debug 之前
log.debug("用户详情: {}", buildUserJson(user));

// 正确：把昂贵计算包在判级里
if (log.isDebugEnabled()) {
    log.debug("用户详情: {}", buildUserJson(user));
}
```

### 3.3 绑定机制：SLF4J 2.x 的 ServiceLoader

SLF4J 1.x 靠硬编码类名 `org.slf4j.impl.StaticLoggerBinder` 查找实现；2.x 改用 Java 标准 `ServiceLoader`：

```
META-INF/services/org.slf4j.spi.SLF4JServiceProvider
```

Logback 的 jar 里声明了 `ch.qos.logback.classic.spi.LogbackServiceProvider`，Log4j2 的 `log4j-slf4j2-impl` 声明了 `org.apache.logging.slf4j.SLF4JServiceProvider`。这就是"绑定"的全部秘密。

### 3.4 桥接：让老代码"改邪归正"

| 老 API | 桥接依赖 | 作用 |
|--------|----------|------|
| Commons Logging | `jcl-over-slf4j` | 把 JCL 调用转到 SLF4J |
| Log4j 1.x | `log4j-over-slf4j` | 把 Log4j 1.x 调用转到 SLF4J |
| JUL | `jul-to-slf4j` | 把 `java.util.logging` 转到 SLF4J |
| Log4j2 API | `log4j-to-slf4j` | 把 Log4j2 原生 API 转到 SLF4J |

**危险组合**：`log4j-to-slf4j` 与 `log4j-slf4j2-impl` 同时存在会造成无限循环（Log4j2 → SLF4J → Log4j2）。二者只能留一个。

本项目 `log4j2-demo` 用的是 `log4j-slf4j2-impl`（SLF4J → Log4j2 绑定），没有引入 `log4j-to-slf4j`。

---

<a id="4"></a>

## 4. Logback 深入：Logger、Appender、Encoder 与异步落盘

### 4.1 核心对象模型

```
LoggerContext（全局上下文）
    └── Logger（按类名层次继承，root 是根）
          └── Appender（输出目的地，可多个）
                ├── Filter（级别过滤、自定义过滤）
                └── Encoder / Layout（格式化）
```

Logger 的层级继承：

```xml
<logger name="com.demo.log" level="DEBUG" additivity="true"/>
<root level="INFO">...</root>
```

`additivity="true"` 表示事件先发给 `com.demo.log` 的 appender，再向上冒泡给 root。**设置不当会导致重复输出**——这是新手最常见的"一条日志打两遍"的原因。

### 4.2 一个生产级配置逐段拆解

完整文件见 `logback-demo/src/main/resources/logback.xml`：

```xml
<appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
    <encoder>
        <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%thread] [%X{traceId:-}] %logger{36} - %msg%n%ex{full}</pattern>
    </encoder>
</appender>
```

Pattern 关键字释义：

| 关键字 | 含义 |
|--------|------|
| `%d{...}` | 时间戳，支持 `yyyy-MM-dd HH:mm:ss.SSS` |
| `%-5level` | 级别，左对齐 5 字符 |
| `%thread` | 线程名 |
| `%X{traceId:-}` | MDC 中的 traceId，不存在时显示 `-` |
| `%logger{36}` | logger 名，超长缩写 |
| `%msg` | 消息体 |
| `%ex{full}` | 完整异常栈；`%nopex` 可抑制 |

### 4.3 滚动策略：别把磁盘写爆

```xml
<rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
    <fileNamePattern>${LOG_DIR}/logback-app.%d{yyyy-MM-dd}.%i.log.gz</fileNamePattern>
    <maxFileSize>10MB</maxFileSize>
    <maxHistory>7</maxHistory>
    <totalSizeCap>1GB</totalSizeCap>
</rollingPolicy>
```

三个参数缺一不可：

- `maxFileSize`：单个文件超过 10MB 就切下一个 `%i`。
- `maxHistory`：只保留 7 天，配合 `.gz` 压缩省空间。
- `totalSizeCap`：总量硬上限，防止历史文件把磁盘占满。

### 4.4 AsyncAppender：把 I/O 挪出业务线程

```xml
<appender name="ASYNC_FILE" class="ch.qos.logback.classic.AsyncAppender">
    <appender-ref ref="FILE"/>
    <queueSize>1024</queueSize>
    <discardingThreshold>0</discardingThreshold>
    <includeCallerData>false</includeCallerData>
    <neverBlock>false</neverBlock>
</appender>
```

关键参数：

- `queueSize`：环形队列容量。太小容易丢，太大占内存。
- `discardingThreshold`：默认 `queueSize/5`，队列剩余不足时丢弃 TRACE/DEBUG/INFO。**设为 0 表示不主动丢弃**，只在队列真正满时根据 `neverBlock` 决定。
- `includeCallerData`：是否采集调用者类名/行号。开启代价高（要填栈），默认关闭。
- `neverBlock`：`false` 表示队列满时业务线程阻塞（安全）；`true` 表示直接丢弃（高吞吐但丢日志）。

**AsyncAppender 的坑**：MDC 默认会随事件复制（`mappedDiagnosticContextMap`），所以 traceId 能传递；但 `includeCallerData=false` 时行号会丢失。Log4j2 的 AsyncLogger 在这两点上做得更彻底，见第 5 章。

### 4.5 过滤器：只把 ERROR 单独落一份

```xml
<filter class="ch.qos.logback.classic.filter.LevelFilter">
    <level>ERROR</level>
    <onMatch>ACCEPT</onMatch>
    <onMismatch>DENY</onMismatch>
</filter>
```

`LevelFilter` 是精确匹配，若要做范围匹配（如 >= WARN）用 `ThresholdFilter`：

```xml
<filter class="ch.qos.logback.classic.filter.ThresholdFilter">
    <level>WARN</level>
</filter>
```

---

<a id="5"></a>

## 5. Log4j2 深入：插件体系、AsyncLogger 与 JsonTemplateLayout

### 5.1 与 Logback 的架构差异

| 维度 | Logback | Log4j2 |
|------|---------|--------|
| 配置模型 | XML 元素直接映射类 | 插件注解 + 工厂方法 |
| 异步层级 | AsyncAppender（Appender 级） | AsyncLogger（Logger 级）+ AsyncAppender |
| 队列实现 | `BlockingQueue` | LMAX Disruptor 无锁环形队列 |
| JSON 布局 | 依赖 logstash-logback-encoder | 内置 JsonTemplateLayout（独立构件） |
| API 分离 | 无 | log4j-api 与 log4j-core 分离 |

### 5.2 AsyncLogger：真正的低延迟异步

```xml
<AsyncLogger name="com.demo.log" level="debug" additivity="false">
    <AppenderRef ref="Console"/>
    <AppenderRef ref="AsyncFile"/>
    <AppenderRef ref="JsonFile"/>
</AsyncLogger>
```

前置条件：**必须有 disruptor 依赖**，否则 Log4j2 会静默回退到同步 Logger：

```xml
<dependency>
    <groupId>com.lmax</groupId>
    <artifactId>disruptor</artifactId>
    <version>3.4.4</version>
</dependency>
```

AsyncLogger 把"构造 LogEvent → 入环形队列"这一步做到几乎无锁，业务线程只做一次 CAS 发布；落盘由独立的消费者线程完成。官方基准中，异步模式下吞吐比 Logback 同步模式高一个数量级。

### 5.3 JsonTemplateLayout：需要独立依赖

这是本次实操踩到的第一个坑：

```xml
<!-- 必须显式引入，log4j-core 里没有 -->
<dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-layout-template-json</artifactId>
</dependency>
```

否则启动时报：

```
ERROR File contains an invalid element or attribute "JsonTemplateLayout"
```

### 5.4 事件模板与 resolver：第二个坑

本项目 `log4j2-demo/src/main/resources/log4j2-event-template.json`：

```json
{
  "@timestamp": {"$resolver": "timestamp"},
  "level": {"$resolver": "level", "field": "name"},
  "logger": {"$resolver": "logger", "field": "name"},
  "thread": {"$resolver": "thread", "field": "name"},
  "message": {"$resolver": "message"},
  "traceId": {"$resolver": "mdc", "key": "traceId", "stringified": true},
  "userId": {"$resolver": "mdc", "key": "userId", "stringified": true},
  "service": "log4j2-demo",
  "exception": {"$resolver": "exception", "field": "message", "stringified": true}
}
```

**踩坑记录**：

1. 最初写 `{"$resolver": "contextData", ...}` 报错 `unknown resolver: contextData`。Log4j2 2.24 的官方名称是 **`mdc`**（读取 ThreadContext map）。
2. 异常字段最初写 `{"$resolver": "exception", "field": "trace", ...}` 报错 `unknown field`。正确的 field 是 `message` / `className` / `stackTrace` 等，或者干脆不指定 field 输出完整栈。

官方 resolver 清单（2.24）：`timestamp`、`level`、`logger`、`thread`、`message`、`mdc`、`ndc`、`exception`、`exceptionRootCause`、`map`、`marker`、`source`、`pattern`、`counter`、`main`、`caseConverter`。

### 5.5 配置自动加载顺序

Log4j2 按以下顺序查找配置（找到即停）：

1. `log4j2.configurationFile` 系统属性
2. `log4j2-test.xml`（**测试 classpath 优先**）
3. `log4j2.xml`
4. `log4j2.json` / `log4j2.yaml`

本项目正是利用 `log4j2-test.xml` 让测试用同步 File appender，避免异步队列刷盘导致断言不稳定。Logback 同理使用 `logback-test.xml`。

---

<a id="6"></a>

## 6. 结构化日志：从"给人看"到"给机器看"

### 6.1 为什么必须结构化

传统日志：

```
2026-12-03 09:53:01 INFO  创建订单开始, orderId=1001, amount=299.00
```

机器想知道"orderId=1001 的所有日志"只能正则匹配。结构化日志把字段变成一等公民：

```json
{"@timestamp":"2026-12-03T09:53:01.049+08:00","level":"INFO","message":"创建订单开始, orderId=1001","orderId":"1001","traceId":"325d05fe98ab457b","service":"logback-demo"}
```

ELK / Loki / ClickHouse 可以直接按 `traceId` 聚合，秒级还原一次完整调用链。

### 6.2 推荐字段规范

| 字段 | 类型 | 说明 |
|------|------|------|
| `@timestamp` | string | ISO-8601，带时区 |
| `level` | string | TRACE/DEBUG/INFO/WARN/ERROR |
| `service` | string | 服务名，多服务聚合必备 |
| `env` | string | prod / staging / test |
| `traceId` | string | 全链路追踪 ID |
| `spanId` | string | 当前调用链片段 ID |
| `userId` | string | 业务主体，注意脱敏 |
| `message` | string | 人类可读的消息模板 |
| `exception` | object | 异常类型、消息、栈 |

### 6.3 两种实现对比（本项目均已验证）

**Logback**（logstash-logback-encoder 8.0）：

```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder">
    <includeMdc>true</includeMdc>
    <customFields>{"service":"logback-demo","env":"demo"}</customFields>
</encoder>
```

实测输出：

```json
{"@timestamp":"2026-12-03T09:53:01.036406902+08:00","@version":"1","message":"=== Logback 演示开始, traceId=325d05fe98ab457b ===","logger_name":"com.demo.log.back.LogbackDemoMain","thread_name":"main","level":"INFO","level_value":20000,"traceId":"325d05fe98ab457b","userId":"U-10086","service":"logback-demo","env":"demo"}
```

特点：MDC 字段自动提升为顶层字段，`customFields` 注入静态字段。

**Log4j2**（JsonTemplateLayout）：

```xml
<File name="JsonFile" fileName="${LOG_DIR}/log4j2-structured.json" immediateFlush="true">
    <JsonTemplateLayout eventTemplateUri="classpath:log4j2-event-template.json"/>
</File>
```

实测输出：

```json
{"@timestamp":"2026-12-03T09:53:09.283+0800","level":"INFO","logger":"com.demo.log.log4j2.Log4j2DemoMain","thread":"main","message":"=== Log4j2 演示开始, traceId=bc5386f96ff948ff ===","traceId":"bc5386f96ff948ff","userId":"U-10086","service":"log4j2-demo"}
```

特点：字段完全由模板控制，能精确输出需要的字段，不依赖 Jackson，性能更好。

### 6.4 采集链路

```
应用写 JSON 文件
    ↓ Filebeat / Fluent Bit 采集
Kafka（削峰）
    ↓ Logstash 解析 enhancement
Elasticsearch / Loki（存储检索）
    ↓ Kibana / Grafana
查询 traceId=xxx 的完整调用链
```

生产建议用 Kafka 削峰，不要让日志采集直接压 ES。

---

<a id="7"></a>

## 7. MDC 深度解析：ThreadLocal、链路追踪与线程池传递

### 7.1 MDC 的本质

MDC（Mapped Diagnostic Context）底层就是 `ThreadLocal<Map<String,String>>`：

```java
// 简化模型
static final ThreadLocal<Map<String,String>> CONTEXT =
    ThreadLocal.withInitial(HashMap::new);

public static void put(String key, String value) {
    CONTEXT.get().put(key, value);
}
```

Logback 的实现类是 `LogbackMDCAdapter`；Log4j2 通过 `log4j-slf4j2-impl` 把 SLF4J 的 `MDC.put()` 映射到 `ThreadContext.put()`。本项目 `log4j2-demo` 的测试 `slf4jMdcMapsToThreadContext()` 就是验证这一点。

### 7.2 标准用法：一次请求一个 traceId

```java
// 入口（Filter / Interceptor）
String traceId = TraceIdGenerator.next();
MdcUtils.startTrace(traceId);
try {
    chain.doFilter(request, response);
} finally {
    MdcUtils.clear();   // 必须清理！
}
```

Pattern 里用 `%X{traceId}` 打印，结构化日志里 MDC 字段自动成为 JSON 字段。

### 7.3 线程池：MDC 丢失与串味

问题一：**丢失**。业务线程设置了 traceId，提交到线程池后，工作线程的 ThreadLocal 里没有：

```java
executor.submit(() -> log.info("这条日志没有 traceId"));
```

问题二：**串味**。线程池线程是复用的，如果上一个请求没清理 MDC，下一个请求会继承上一个的 traceId。

本项目 `MdcAwareExecutor` 的解法（完整代码见 `log-common`）：

```java
@Override
public void execute(Runnable command) {
    Map<String, String> submitterContext = MDC.getCopyOfContextMap();  // 提交时快照
    super.execute(() -> {
        Map<String, String> workerContext = MDC.getCopyOfContextMap(); // 保存工作线程原状
        if (submitterContext != null) {
            MDC.setContextMap(submitterContext);
        } else {
            MDC.clear();
        }
        try {
            command.run();
        } finally {
            if (workerContext != null) {
                MDC.setContextMap(workerContext);
            } else {
                MDC.clear();
            }
        }
    });
}
```

测试 `mdcPropagatesToPoolAndDoesNotLeak()` 同时验证了"传递"和"不泄漏"两个方向。

### 7.4 更彻底的方案：TransmittableThreadLocal

手写装饰器只覆盖了自己创建的线程池。如果想无侵入覆盖所有线程池（包括框架内部的），用阿里巴巴的 TTL：

```xml
<dependency>
    <groupId>com.alibaba</groupId>
    <artifactId>transmittable-thread-local</artifactId>
    <version>2.14.5</version>
</dependency>
```

```java
// 方式一：装饰线程池
ExecutorService executor = TtlExecutors.getTtlExecutorService(original);

// 方式二：装饰 Runnable
executor.submit(TtlRunnable.get(() -> log.info("有 traceId")));
```

TTL 通过修改 `ThreadPoolExecutor` 的提交点，在任务对象里携带上下文快照，比手写方案覆盖更全。SkyWalking、Sentinel 等 APM 工具也内置了类似机制。

### 7.5 异步日志与 MDC

异步 Appender / AsyncLogger 必须在**业务线程**把 MDC 快照写进 LogEvent，否则消费线程拿不到上下文：

- Logback `AsyncAppender`：默认复制 MDC 到事件，可用 `<includeMDC>true</includeMDC>` 显式开启。
- Log4j2 AsyncLogger：LogEvent 在发布前捕获 `ThreadContext` 数据，天然支持。

本项目两个演示主类中，线程池日志都带上了主线程的 traceId，证明两条链路都正确。

---

<a id="8"></a>

## 8. 生产落地：级别规范、脱敏、切割与可观测性联动

### 8.1 日志级别使用规范

| 级别 | 使用场景 | 线上策略 |
|------|----------|----------|
| ERROR | 系统不可用、数据不一致、需要立即告警 | 开启，配告警 |
| WARN | 可恢复异常、降级、慢调用 | 开启 |
| INFO | 关键业务节点（请求入口/出口、状态变更） | 开启 |
| DEBUG | 排查用的详细过程 | 默认关闭，按需临时开启 |
| TRACE | 最细粒度（如每次循环） | 关闭 |

三条铁律：

1. **不要用 ERROR 记录业务异常**（如"用户不存在"），那应该是 WARN 或 INFO。ERROR 要留给"需要人介入"的问题。
2. **不要在循环里打 INFO**，一次请求产生几百条日志会拖垮 I/O。
3. **异常必须带栈**：`log.error("失败, id={}", id, e)`，不要 `log.error("失败: " + e.getMessage())`。

### 8.2 敏感信息脱敏

三种做法，从轻到重：

**① 源头不打印**：手机号、身份证、密码、token 一律不进日志，这是最有效的。

**② Pattern 层脱敏**（Logback）：

```java
public class MaskingConverter extends ClassicConverter {
    @Override
    public String convert(ILoggingEvent event) {
        return event.getFormattedMessage().replaceAll(
            "(\\d{3})\\d{4}(\\d{4})", "$1****$2");
    }
}
```

```xml
<conversionRule conversionWord="mask" converterClass="com.demo.log.MaskingConverter"/>
<pattern>%mask(%msg)%n</pattern>
```

**③ 结构化字段级脱敏**（Logstash）：

```ruby
filter {
  mutate { gsub => ["message", "[0-9]{11}", "PHONE_MASKED"] }
}
```

### 8.3 日志切割与清理

- 应用侧：按天 + 大小双触发（见 4.3），保留 7~14 天。
- 系统侧：`logrotate` 兜底，防止应用配置失效。
- 采集侧：Filebeat 只采集 `*.log`，排除 `.gz` 历史文件。

### 8.4 与可观测性联动

```
日志（MDC traceId） ─┐
指标（Micrometer）  ─┼─→ 同一个 traceId 贯穿
链路（OpenTelemetry）┘
```

最佳实践：**不要让日志框架自己生成 traceId**，而是接入 OpenTelemetry / SkyWalking，把 APM 的 traceId 注入 MDC。这样日志、指标、链路才能用同一个 ID 关联。

### 8.5 异步日志的可靠性取舍

| 场景 | neverBlock | discardingThreshold | 说明 |
|------|-----------|---------------------|------|
| 金融/支付 | false | 0 | 宁可阻塞也不丢日志 |
| 高吞吐网关 | true | queueSize/5 | 极端情况丢 DEBUG，保吞吐 |
| 普通业务 | false | 0 | 平衡 |

无论哪种，都要监控队列丢弃数。Log4j2 可通过 `log4j2.asyncQueueFullEventCount` 指标暴露。

---

<a id="9"></a>

## 9. 性能对比与方案选型

### 9.1 性能认知

> 注意：性能数据高度依赖硬件、消息长度、异步队列大小。以下为定性结论，具体数值请以自己环境的 JMH 压测为准。

| 模式 | 相对吞吐 | 延迟 | 风险 |
|------|----------|------|------|
| Logback 同步 | 1x（基线） | 最低（单线程内） | I/O 阻塞业务线程 |
| Logback AsyncAppender | 3~5x | 入队即返回 | 队列满可能丢/阻塞 |
| Log4j2 同步 | 1.5~2x | 低 | 同上 |
| Log4j2 AsyncLogger | 10x+ | 入队即返回 | 需 disruptor，进程退出前需刷盘 |

### 9.2 选型建议

| 场景 | 推荐 | 理由 |
|------|------|------|
| Spring Boot 默认 | Logback | 零配置、生态成熟、 starter 默认 |
| 高吞吐/低延迟 | Log4j2 + AsyncLogger | Disruptor 无锁队列优势明显 |
| 需要严格结构化 | Log4j2 + JsonTemplateLayout | 模板可控、无 Jackson 依赖 |
| 已有大量 Logback 配置 | Logback + logstash encoder | 迁移成本低 |
| 库开发 | 只用 SLF4J API | 绝不绑定具体实现，避免污染使用方 |

### 9.3 本项目模块结构

```
java-demo-log/
├── log-common/       TraceId、MDC 工具、线程池传递、业务服务模拟
├── logback-demo/     Logback 全套：控制台/滚动/异步/JSON/ERROR 单独文件
└── log4j2-demo/      Log4j2 全套：AsyncLogger/JsonTemplateLayout/ThreadContext
```

---

<a id="10"></a>

## 10. 常见踩坑与排错手册

### 10.1 SLF4J 报 multiple bindings

**现象**：启动打印 `Class path contains multiple SLF4J providers`。
**原因**：classpath 里有两个以上实现绑定。
**解决**：`mvn dependency:tree` 找到多余依赖并 `<exclusion>` 排除。

### 10.2 一条日志打印两遍

**原因**：`<logger additivity="true">` + root 也配置了同一个 appender。
**解决**：设置 `additivity="false"`，或只让 root 持有 appender。

### 10.3 异步日志丢失最后几条

**原因**：JVM 退出时异步线程还没刷完队列。
**解决**：调用 `LoggerContext.stop()`（Logback）或 `LogManager.shutdown()`（Log4j2）；Web 容器用 `LogbackShutdownServletContextListener` / `Log4j2WebListener`。

### 10.4 JsonTemplateLayout 不生效

**现象**：JSON 文件里只有消息文本，没有结构。
**原因**：缺 `log4j-layout-template-json` 依赖，或模板 resolver 名称写错。
**解决**：见 5.3 / 5.4。

### 10.5 MDC 在线程池里丢失

**原因**：ThreadLocal 不跨线程。
**解决**：用 `MdcAwareExecutor` 或 TransmittableThreadLocal，见 7.3 / 7.4。

### 10.6 日志打到错误目录

**原因**：相对路径基于 JVM 启动工作目录，而不是模块目录。
**解决**：用绝对路径或 `${sys:log.dir}` 系统属性显式指定。本项目演示中，从项目根运行，日志落在 `/opt/java-demo-log/target/logs/`。

---

<a id="11"></a>

## 11. 验证环境与完整运行记录

### 11.1 环境

```
OS:            麒麟 V10 (Linux)
JDK:           /opt/jdk/jdk-21.0.2  (OpenJDK 21.0.2)
Maven:         /opt/maven (3.9.9)
依赖版本:      SLF4J 2.0.16 / Logback 1.5.16 / Log4j2 2.24.3 / logstash-logback-encoder 8.0
```

### 11.2 编译与测试

```bash
export JAVA_HOME=/opt/jdk/jdk-21.0.2
export PATH=$JAVA_HOME/bin:/opt/maven/bin:$PATH
cd /opt/java-demo-log
mvn clean test
```

结果：

```
[INFO] Reactor Summary for Java Logging Deep Dive 1.0.0:
[INFO] Java Logging Deep Dive ............................ SUCCESS
[INFO] log-common ........................................ SUCCESS
[INFO] logback-demo ...................................... SUCCESS
[INFO] log4j2-demo ....................................... SUCCESS
[INFO] BUILD SUCCESS

Tests=8 Failures=0 Errors=0 Skipped=0
```

测试覆盖：

| 测试类 | 用例 | 验证点 |
|--------|------|--------|
| LogbackIntegrationTest | 4 | Pattern+MDC、JSON 字段、线程池传递与防泄漏、异常栈 |
| Log4j2IntegrationTest | 4 | SLF4J MDC→ThreadContext、JsonTemplateLayout 字段、线程池传递、异常栈 |

### 11.3 跨进程演示运行

```bash
mvn clean install -DskipTests
mvn -q -pl logback-demo dependency:build-classpath -Dmdep.outputFile=/tmp/cp-logback.txt
java -cp "logback-demo/target/classes:$(cat /tmp/cp-logback.txt)" \
     com.demo.log.back.LogbackDemoMain
```

Logback 实际输出（节选）：

```
2026-12-03 09:53:01.036 INFO  [main] [325d05fe98ab457b] c.d.l.b.LogbackDemoMain - === Logback 演示开始
2026-12-03 09:53:01.050 DEBUG [main] [325d05fe98ab457b] c.d.l.c.OrderService - 订单明细, sku=SKU-2026-DEMO
2026-12-03 09:53:01.051 ERROR [main] [325d05fe98ab457b] c.d.l.c.OrderService - 创建订单失败, orderId=1002
java.lang.IllegalStateException: 库存不足: SKU-OUT
    at com.demo.log.common.OrderService.fail(OrderService.java:22)
2026-12-03 09:53:01.056 INFO  [logback-pool-1] [325d05fe98ab457b] c.d.l.b.LogbackDemoMain - 异步任务日志：traceId 通过 MDC 自动传递
```

Log4j2 运行方式相同，主类为 `com.demo.log.log4j2.Log4j2DemoMain`，输出格式一致，线程池日志同样带 traceId。

### 11.4 结构化日志实测样本

Logback（logstash-logback-encoder）：

```json
{"@timestamp":"2026-12-03T09:53:01.036406902+08:00","@version":"1","message":"=== Logback 演示开始, traceId=325d05fe98ab457b ===","logger_name":"com.demo.log.back.LogbackDemoMain","thread_name":"main","level":"INFO","level_value":20000,"traceId":"325d05fe98ab457b","userId":"U-10086","service":"logback-demo","env":"demo"}
```

Log4j2（JsonTemplateLayout）：

```json
{"@timestamp":"2026-12-03T09:53:09.283+0800","level":"INFO","logger":"com.demo.log.log4j2.Log4j2DemoMain","thread":"main","message":"=== Log4j2 演示开始, traceId=bc5386f96ff948ff ===","traceId":"bc5386f96ff948ff","userId":"U-10086","service":"log4j2-demo"}
```

两者都把 MDC 中的 `traceId` / `userId` 提升为顶层字段，可直接被 ELK / Loki 索引。

### 11.5 本次实操踩坑清单

1. `Order.sample()` 误写在 `OrderService` 中 → 编译错误，修正为 `OrderService.sample()`。
2. Log4j2 缺 `log4j-layout-template-json` → `JsonTemplateLayout` 元素无法识别。
3. JSON 模板 resolver 写成 `contextData` → 官方名称为 `mdc`。
4. 异常字段 `field: trace` 非法 → 改为 `field: message`。
5. 测试 File appender 用 `append=false` 导致文件预分配 null 字节 → 改为 `append=true` + 测试前清空。

---

<a id="appendix-a"></a>

## 附录 A：大白话再讲一遍（异步日志与 JSON 日志）

前面章节偏工程细节，这里用最生活化的方式把两个最容易混淆的概念再讲一遍。

### A.1 异步日志：别让"抄单子"挡着"招呼客人"

打日志最后一步是往**磁盘**写东西，而磁盘比内存慢几万倍。

- **同步**：业务线程自己抱着日志跑到磁盘前，等它写完，才回来继续处理请求。就像服务员每接一单，都亲自跑到后厨把单子抄到本子上，抄完才招呼下一桌——客人干等着。
- **异步**：中间加个"小票篮"（队列）。业务线程把小票往篮子里一扔就立刻回去干活，后厨有个专职记账员（后台线程）慢慢取、慢慢抄。

天下没有免费午餐，异步有三个必须记住的"但是"：

1. **篮子会满**：满了要么让服务员稍等一下（阻塞业务，但一条不丢），要么把小票直接扔了（不卡业务，但丢日志）。配置里的 `neverBlock` 和 `discardingThreshold` 纠结的就是这件事。
2. **打烊会漏**：程序退出时篮子里可能还有没抄完的小票，最后几条日志就没了。所以退出前得喊一声"收尾"（`LoggerContext.stop()` / `LogManager.shutdown()`）。
3. **小票要自带信息**：抄单的人不是点单的人，所以 `traceId` 这类上下文必须在业务线程就贴到小票上（LogEvent 快照），不然到了后台线程就不知道"这是谁的单"。

顺带说清两个框架的差别：Logback 的 `AsyncAppender` 是"只在最后一步雇了个记账员"；Log4j2 的 `AsyncLogger` 是从接单那一刻就走快速通道（无锁队列），更快，但必须额外加 `disruptor` 依赖，否则会悄悄退回同步。

### A.2 JSON 日志：把"写作文"改成"填表格"

普通日志是一句人话：

```
2026-12-03 09:53 INFO 用户张三下单 1001，花了 299
```

人看着舒服，可机器想找"订单 1001 的所有日志"，只能通读全文拿正则去猜——字段换个位置、换个说法就漏了。

JSON 日志是给每个信息一个固定格子：

```json
{"level":"INFO","orderId":1001,"traceId":"abc123","message":"用户张三下单"}
```

像快递面单上印好条码，分拣机扫一下就知道往哪走。想查这次请求的全部日志，直接按 `traceId` 这一列筛，一秒拉出整条调用链。

MDC 在这里特别关键：它把 `traceId` 变成表格里固定的一列，相当于给同一条请求产生的所有日志盖了同一个编号章——这就是"按一列筛出整条调用链"的前提。

代价也直白：一堆引号括号人读着不如人话顺眼，文件也稍大。所以生产里常见做法是**两份都输出**：控制台打彩色文本给人看，文件里写 JSON 给机器看。

### A.3 一句话记住

> 异步解决"别挡着业务"，JSON 解决"让机器查得动"，两者垂直叠加、互不冲突。

本项目两个 demo 模块正是这么做的：`ASYNC_FILE` / `AsyncLogger` 负责异步，`LogstashEncoder` / `JsonTemplateLayout` 负责 JSON，MDC 负责给每条日志盖章。

---

<a id="12"></a>

## 12. 结语

日志看似简单，实则牵涉到门面设计、并发、I/O、序列化、可观测性等多个层面。本文从 `System.out.println` 出发，走过了 SLF4J 门面与绑定机制、Logback 与 Log4j2 的完整配置体系、结构化日志字段规范、MDC 的 ThreadLocal 本质与线程池传递、生产环境的级别与脱敏策略，以及性能选型与踩坑排错。

三条最值得记住的原则：

1. **代码依赖门面，应用决定实现**：库只用 SLF4J API，应用只保留一个绑定。
2. **结构化 + traceId 是现代日志的底线**：没有 traceId 的日志，在微服务时代几乎无法排查。
3. **异步不是免费的**：它用队列换吞吐，必须理解队列满时的取舍，并在退出前正确刷盘。

配套代码已在真实 Linux 环境编译、测试、运行验证，所有示例均可直接复用。

---

> 本文完整代码：`https://pa.master336.cn:3080/share/java-demo-log.git`
