# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概览
从零构建的 AI Coding Agent，Java 17 + Spring Boot 4.0.6，通过 Anthropic 兼容接口调用 DeepSeek。
Spring Boot 入口：`AgentApplication.java`。也支持 CLI 模式：`AgentCli.java`。

## 构建与测试

```bash
./mvnw compile -q                           # 编译
./mvnw test -Dtest='MessageBusTest' -q      # 运行单个测试类
./mvnw test -Dtest='MessageBusTest,TeamManagerPersistenceTest' -q  # 运行多个
./mvnw test -Dtest='!AgentLoopServiceTest' -q          # 全部测试，排除已知故障
./mvnw test -Dtest='!AgentTest,!AgentLoopServiceTest' -q  # 仅单元测试（跳过慢速集成）
```

### 测试速查
| 测试类 | 数量 | 速度 | 说明 |
|--------|------|------|------|
| MessageBusTest | 8 | <1s | JSONL 文件邮箱 |
| TeamManagerPersistenceTest | 6 | <1s | 持久化+恢复 |
| AgentControllerTest | 4 | <1s | REST 接口 |
| ToolRegistryTest | 3 | <1s | 工具注册 |
| BashToolTest | 14 | <1s | Bash 安全 |
| WeatherToolTest | 6 | ~5s | 真实天气 API |
| AgentTest | 9 | 3min+ | 真实 LLM API 集成 |
| AgentLoopServiceTest | 12 | — | ⛔ 预存 UnnecessaryStubbing，永远排除 |

## 核心架构

### 主循环（AgentLoopService）
```
run(userMessage) → while(true):
  1. SystemPromptBuilder.build()          # 拼接 system prompt (含 skills/memory)
  2. LLMClient.chat(messages, tools)      # POST /v1/messages (Anthropic 协议)
  3. 解析 ContentBlock 列表               # text 块 vs tool_use 块
  4. 执行工具                             # ToolRegistry.execute() / TaskTool (子agent)
  5. ContextCompressor.microCompact()     # 超过3轮的旧 tool_result 替换为占位符
  6. HookManager.fire(PostToolUse)        # 触发 hooks，exit=2 则阻断
  7. ErrorRecovery 决策                   # 是否升档/重试/停止
  8. stop_reason != "tool_use" → 返回
```
关键约束：`ThreadLocal<Integer> currentDepth` 限制子 agent 递归深度最大 3 层，`MAX_SUBAGENT_ROUNDS = 10`。

### Message 的 content 双态
`Message.content` 是 `Object` 类型，实际运行时可以是：
- `String` — 纯文本消息
- `List<Map<String, Object>>` — 工具调用/结果块（`type: "tool_use"` / `"tool_result"`）

代码里大量 `instanceof` 检查和 `@SuppressWarnings("unchecked")` 强转。

### 错误恢复状态机（ErrorRecovery）
四级递进策略，每级有计数器防死循环（上限 50 轮）：

| 策略 | 触发条件 | 上限 | 行为 |
|------|---------|------|------|
| max_tokens 升档 | stop_reason=max_tokens | 3次 (4K→8K→16K→32K) | 扩大 token 预算 |
| 续写注入 | 升档耗尽仍截断 | 2次 | 注入 "continue from..." prompt |
| 响应式压缩 | prompt_too_long | 1次 | autoCompact 后重试 |
| 工具错误重试 | tool_error | 2次 | 带错误反馈重试 |

### 三层上下文压缩（ContextCompressor）
- **Layer 1 - micro_compact**：每轮自动。保留最近 3 个 tool_result，更早的替换为 `[Previous: used {tool}]` 占位符。`read_file` 结果永不压缩。
- **Layer 2 - auto_compact**：~50K tokens 阈值触发。保存完整 transcript 到 `.transcripts/`，让 LLM 总结，清空消息列表替换为摘要。
- **Layer 3 - compact 工具**：模型主动调 `compact` 工具触发。

### Hook 系统
配置：`.claude/hooks.json`。事件类型：`PreToolUse` / `PostToolUse` 等。
退出码约定：**0**=通过，**2**=阻断（stderr 反馈给模型），**其他**=非阻断错误。
超时：30 秒。支持 async 模式。执行时注入环境变量 `CLAUDE_HOOK_EVENT`、`CLAUDE_TOOL_NAME`、`CLAUDE_TOOL_INPUT`。

## REST API

```
POST /api/agent/chat
Content-Type: application/json
{"prompt": "用户输入"}
→ AgentResponse { finalText, messages[] }
```

`AgentController` 直接委托给 `AgentLoopService.run()`。

## LLM API 配置

```properties
agent.llm.api-key=sk-xxx                    # @Value 注入，必填
agent.llm.base-url=https://api.anthropic.com # 默认 Anthropic，项目用 DeepSeek
agent.llm.model=claude-sonnet-4-6
agent.workspace=${user.dir}                 # 工作目录，文件操作由此校验
```

`LLMClient` 用 `RestTemplate`，发出 Anthropic `/v1/messages` 协议，headers 带 `x-api-key` 和 `anthropic-version: 2023-06-01`。

## Agent Team 系统（S15）

```
TeamManager
├── Mailbox          ← 内存 BlockingQueue（主读路径）
├── MessageBus       ← 文件 JSONL WAL（崩溃恢复，S15新增）
│   └── .team/inbox/{name}.jsonl
├── TeamConfig       ← 持久化注册表（S15新增）
│   └── .team/config.json
└── TeamMessage      ← 协议消息（6种类型）
```

**数据流**：send() → 内存 + 文件双写 / checkInbox() → 纯内存读取 / 启动 → config.json + JSONL 回放

**设计决策**：
- 文件是 WAL 非主存储，消息始终从内存读
- 恢复时不重启线程（LLM 配置可能已变）
- 线程安全：`synchronized(path.toString().intern())`，不同队友文件可并行写
- 结构变更（spawn/shutdown/loop exit）必须调 `persistConfig()`
- 构造函数：`TeamManager(LLMClient, AgentConfig)`，循环依赖用 `setToolRegistry()` 后设

## 代码规范
- 不用 Lombok，手动 getter/setter
- 不用 Jackson，手动 JSON（`esc()`/`extractString()` 模式，参考 `TaskFileManager`）
- 文件操作必须走 `AgentConfig.safePath()`，防止路径穿越
- 测试：JUnit 5.12 + AssertJ + Mockito，不用 `@SpringBootTest`，用 `@TempDir`
- API Key 不硬编码，走 `@Value` 注入或环境变量

## 已知问题
- `AgentLoopServiceTest` 有 5 个 UnnecessaryStubbing 错误（预存，非本次改动引入）
- Mockito 启动打印 self-attach 警告（无害）
- `extractString()` 不处理 JSON 内嵌转义引号边缘情况（与 `TaskFileManager` 保持一致）
