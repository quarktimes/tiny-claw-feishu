# TINY-CLAW-FEISHU 项目说明

## 项目概述

极小化 AI Agent 框架的 Java 实现，集成飞书（Lark）机器人。提供 CLI、飞书 Bot、基准测试三种运行模式。

### 核心理念
- **辛架重于框架**：真正的护城河在工具调度、上下文管理和安全拦截，而不是调用 LLM API
- **最小化原则**：只暴露四个原子工具——Read、Write、Edit、Bash
- **状态外化**：记忆和计划持久化在 `PLAN.md` 和 `TODO.md` 文件中

## 项目结构

```
tiny-claw-feishu/
├── pom.xml                          # Maven 构建
├── CLAUDE.md                        # 本文件
├── README.md                        # 项目说明
├── workspace/                       # 工作目录
│   ├── .claw/skills/                # 技能目录
│   ├── AGENTS.md                    # 运维基线规则
│   ├── nginx.conf                   # 测试用 nginx 配置
│   └── error.log                    # 模拟 nginx 错误日志
└── src/
    ├── main/java/com/tinyclaw/
    │   ├── App.java                 # CLI 入口
    │   ├── BotServer.java           # 飞书 Bot 服务入口
    │   ├── BenchmarkRunner.java     # 基准测试入口
    │   ├── schema/                  # 核心数据类型
    │   ├── provider/                # LLM 提供者
    │   ├── tool/                    # 工具系统
    │   ├── engine/                  # Agent 引擎（ReAct 循环）
    │   ├── context/                 # 上下文管理
    │   ├── observability/           # 链路追踪 + 成本追踪
    │   ├── feishu/                  # 飞书集成
    │   └── eval/                    # 评估系统
    └── test/java/com/tinyclaw/      # 单元测试
```

## 技术栈

| 组件 | 选择 | 说明 |
|------|------|------|
| 语言 | Java 21 | Virtual Threads, Records, Pattern Matching |
| 构建 | Maven | pom.xml 管理依赖 |
| JSON | Jackson | 序列化/反序列化 |
| HTTP | java.net.http.HttpClient | JDK 内置 |
| 日志 | SLF4J + Logback | 标准日志门面 |
| LLM API | 直接 HTTP 调用 | 智谱 AI OpenAI 兼容 API |
| 飞书 SDK | larksuite oapi-sdk 2.4.19 | 官方 SDK |
| 测试 | JUnit 5 + Mockito | 单元测试 |
| Web 服务器 | com.sun.net.httpserver | JDK 内置 |

## 核心接口签名

| 入口 | 签名 | 说明 |
|------|------|------|
| `AgentEngine.run()` | `(TraceContext, Session, Reporter)` | 上下文携带 span + reporter |
| `ToolRegistry.execute()` | `(TraceContext, ToolCall)` | 中间件从 ctx 读 reporter |
| `Middleware.intercept()` | `(TraceContext, ToolCall)` | 中间件接口 |
| `Provider.generate()` | `(messages, tools) -> Message` | LLM 调用（非流式） |
| `FeishuBot` | 创建 `TraceContext.withReporter(span, reporter)` | 通过上下文传 reporter |

## 架构规则

1. **无 DI 框架**、**无 Spring Boot**、**无数据库**
2. 并发模型：Java 21 Virtual Threads + CompletableFuture
3. 上下文数据（reporter, trace span）走 `TraceContext`，不额外传参
4. 所有工具定义、系统提示词、错误消息使用中文
5. Secret（API Key 等）通过环境变量注入

## 注意事项

- LLM 目标：**智谱 AI**，模型 `glm-4.5-air`
- API 端点：`https://open.bigmodel.cn/api/paas/v4/chat/completions`
- 定价：输入/输出均 0.15 元/百万 tokens
- Bash 超时：30 秒 | API 超时：60 秒
- 工具输出截断：8000 字节 | Reporter 显示截断：200 字符
- 子 Agent 最大 10 轮
- 死循环检测：连续 3 次相同失败
- 飞书 SDK 版本：`oapi-sdk:2.4.19`
- Webhook 端点：`POST /webhook/event`

## 已知问题

| 严重度 | 问题 | 说明 |
|--------|------|------|
| LOW | ToolRegistry 非线程安全 | `LinkedHashMap` 需改为并发安全结构 |
| LOW | Span 时间戳不精确 | `getStartTime()` 用 wall clock 倒推 |
| LOW | 主 ReAct 循环无上限 | 无限 `while(true)`，建议加最大轮次限制 |
| LOW | SubAgentTool 实现但未注册 | 代码存在但 CLI/Server 均未启用 |

## 关键常量

| 用途 | 值 | 位置 |
|------|-----|------|
| Working memory | 20 条消息 | `AgentEngine.WORKING_MEMORY_LIMIT` |
| Compactor 上限 | 200,000 字符 | `Compactor.maxChars` |
| 保留消息数 | 6 条 | `Compactor.retainLast` |
| Bash 超时 | 30 秒 | `BashTool.TIMEOUT_SECONDS` |
| 输出截断 | 8,000 字节 | `ToolUtils.MAX_OUTPUT_BYTES` |
| 子 Agent 轮次 | 10 轮 | `AgentEngine.MAX_SUB_TURNS` |
| 死循环阈值 | 3 次 | `ReminderInjector` |
| 服务端口 | 48080 | `BotServer` |
