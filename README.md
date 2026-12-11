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

---

# 关于作者

> 源码猿（master336）—— 一个把「踩过的坑」写成「别人脚下的路」的技术作者。

## 一句话介绍

**源码猿（master336）**，现就职于**某公司**，担任**高级技术架构师 / 产品售前专家**（腾讯云开发者社区认证）。长期深耕 Java 后端与分布式架构，近年将主要精力投向 **AI Agent、大模型私有化部署与工程化落地**，坚持用「能跑通、可复现、讲原理」的标准写每一篇文章。

## 身份与平台

| 平台 | 主页 | 身份 / 荣誉 |
| --- | --- | --- |
| CSDN 博客 | [master336.blog.csdn.net](https://master336.blog.csdn.net) | 人工智能领域**新星创作者**，原力等级 **298**，累计获赞 **461** 次、评论 **86** 条 |
| 腾讯云开发者社区 | [cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800) | 认证作者 · 某公司｜高级技术架构师、产品售前专家 |

## 技术视野

作者的写作版图横跨「从底层到应用、从传统工程到 AI 原生」的完整链路：

- **后端与架构**：Java、Spring / SpringBoot / SpringCloud、微服务架构、Maven
- **数据与存储**：MySQL、Redis、PostgreSQL、Greenplum、GaussDB、ETL 与大数据处理
- **运维与基础设施**：Linux、Nginx、操作系统、网络协议（TCP/UDP、HTTP/HTTPS、OSI 七层模型）、RabbitMQ
- **前端与客户端**：JavaScript、CSS、Vue.js、HTML、Android、微信小程序
- **AI 与智能化**：机器学习、NLP、图像处理、数据分析、AIGC
- **AI 工程化（近期主线）**：AI Agent 架构与多智能体协同、Ollama / ComfyUI 私有大模型部署、MCP 协议、Skill 资产化、大模型评测与上下文召回

## 写作风格

不同于「Hello World 式」的速食教程，作者的文章有三个鲜明特点：

1. **讲透原理** —— 不满足于告诉你「怎么做」，更在意解释「为什么这么做」；
2. **给出可落地的工程** —— 完整目录结构、核心代码、硬件选型、避坑清单，拿来就能改；
3. **有数据、有出处** —— 明确区分哪些是实测、哪些是预测、哪些不可横向比较，拒绝拍脑袋结论。

近期在腾讯云开发者社区连续产出《用 CodeArts 把一个自托管云相册真正做完》《Ollama 私有大模型部署与生态配置完全指南》《从零构建 AI Agent：一份写给工程师的深度开发指南》《一次讲透 HTTP 与 HTTPS》等长文，几乎保持日更节奏。

## 联系方式

- CSDN：[https://master336.blog.csdn.net](https://master336.blog.csdn.net)
- 腾讯云开发者社区：[https://cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800)

---

## ☕ 支持作者

看到这里，说明你已经陪我读到了文章的最后。

如果这些文字曾经帮你**少踩一个坑、少熬一个夜、少走一次弯路**，那它就是有价值的。写作这件事，靠的不只是兴趣，还有一台够用的机器、几个付费的实验环境、以及愿意花在查证与实测上的时间。

**你的每一份支持，都会变成下一篇文章里的一个真实实验、一次更深入的拆解。**

> 不用有压力 —— 一杯咖啡的钱，就足够让我开心很久。
> 当然，一个点赞、一条评论、一次转发，同样是最好的鼓励。

### 打赏渠道

<div align="center">

| 微信支付 | 支付宝 |
| :---: | :---: |
| ![微信支付二维码](images/wx.png) | ![支付宝二维码](images/zfb.jpg) |
| *推荐使用微信支付* | *支持信用卡 / 花呗付款* |

</div>

### 不打烊的支持方式

如果不方便打赏，下面这些同样珍贵：

- 👍 **点赞** —— 让更多人看到这篇内容
- ⭐ **收藏** —— 下次要用时能第一时间找到
- 💬 **评论** —— 你的问题常常是下一篇选题的起点
- 🔗 **转发** —— 把有用的东西分享给需要的朋友

感谢每一位读到这里的人。我们下篇文章见。

---

*Made with ❤️ by 源码猿（master336）*
