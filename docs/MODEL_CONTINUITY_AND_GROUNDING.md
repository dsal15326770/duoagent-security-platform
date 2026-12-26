# 模型连续性与事实约束

[返回项目主页](../README.md) · [系统架构](ARCHITECTURE.md) · [安全模型](SECURITY_MODEL.md)

## 1. 能力边界

平台实现**无工具任务对话/规划**和**专业 Agent 模型执行控制协议**两条不同链路。前者可直接调用管理员已配置的模型，让操作员讨论目标与候选 Agent；后者管理断点、租约、序列、账本、恢复和完整性校验。本仓库仍不内置实际执行专业 Agent 的模型 Worker。

因此：

- 模型配置存在，不等于模型已经调用；对话页面以真实调用状态区分成功、不可用和失败；
- Agent 为 `RUNNING`，不等于模型正在推理；
- 断点存在，只证明平台保存了可续跑状态；
- 真实执行必须由外部 Worker 请求模型或工具并回传进度；
- 正式 Finding 必须经过真实工件、复现包、QA 和 Verifier。

任务对话保留操作员消息、模型回复/错误状态、建议与实际调配编号。断联或重启后可继续读取历史；失败的请求不能被显示成模型已回复。题目环境复刻任务还需通过独立的清单与证据门禁，才能让模型依据已验收环境规划后续 Agent。模型建议始终不能覆盖授权范围或绕过 Agent 依赖。

## 2. 断点内容

每个 Agent 断点包含：

- `runCode`、评估模式和调度模式；
- 授权编号、授权范围和目标；
- 最终目标、验收标准和当前阶段；
- Agent 角色、自定义指令和目标子范围；
- 上游依赖、输入文件和期望输出；
- 执行轨迹；
- 主模型和备用模型链；
- `providerResponseId`；
- `lastSafeStep`；
- `completedSteps` 与 `pendingSteps`；
- `partialOutput` 与 `contextSummary`；
- `conversationJournal`；
- `toolCallJournal`；
- `artifactManifest`。

数据库保存控制状态，工作区同时保存原子 JSON 断点和 SHA-256。证据文件不保存可重用的 `resumeToken` 或模型 API Key。

## 3. 租约和防重放

Worker 每次回报必须携带：

- 当前 `invocationId`；
- 当前 `resumeToken`；
- 严格递增的 `sequence`。

规则：

1. 首次使用 `nextSequence`；
2. 后续严格加 1；
3. 相同 sequence 和相同 Payload SHA-256 可幂等重试；
4. 相同 sequence 但不同 Payload 被拒绝；
5. 跳号被拒绝；
6. 旧 invocation 或 token 被拒绝；
7. 新接管生成新租约并重置序列。

## 4. 上下文合并规则

### 已完成步骤

`completedSteps` 使用单调集合合并，只增不减。`pendingSteps` 自动删除已经完成的项。

### 对话账本

同一个 `messageId` 不能绑定不同 role 或 content；发现冲突时拒绝覆盖。

### 工具调用账本

- 同一个 `callId` 必须保持相同 toolName 和 argumentsSha256；
- 终态工具调用不能回退或改写；
- `sideEffectCommitted=true` 一旦出现不能恢复为 false；
- 已提交副作用的 callId 被加入 `doNotRepeatToolCallIds`。

### 工件清单

同一 `artifactId` 的 path、SHA-256 和大小不可变化。内容变化必须创建新 artifactId。

这些规则防止备用模型或迟到 Worker 覆盖已经确认的历史。

## 5. 连续性时序图

```mermaid
sequenceDiagram
    participant O as Orchestrator
    participant C as Continuity Service
    participant D as H2 + Checkpoint File
    participant W as 外部 Model Worker
    participant M as 主模型/备用模型

    O->>C: 派发 Agent
    C->>D: 保存上下文、模型链和新租约
    W->>C: GET resume-envelope
    C-->>W: invocationId + resumeToken + nextSequence
    W->>M: 请求真实推理或工具调用
    W->>C: heartbeat(sequence, steps, journals, artifacts)
    C->>D: 原子更新断点和 SHA-256

    alt 上游断流/超时
        W->>C: disconnect(error, lastSafeStep)
        C->>D: 保存部分输出和待完成步骤
        C->>C: 退避并切换模型游标
        C-->>W: 新租约 / 新 resume-envelope
        W->>M: 只继续 pendingSteps
    else 平台异常重启
        C->>D: 失效重启前租约
        C->>D: IN_FLIGHT/RESUMING -> WAITING_RETRY
        C-->>W: 新租约 / 新 resume-envelope
    end
```

## 6. 自动恢复状态

| 状态 | 含义 |
|---|---|
| `CHECKPOINTED` | 已保存初始断点，尚未执行 |
| `IN_FLIGHT` | Worker 已接管或等待 heartbeat |
| `WAITING_RETRY` | 已断联，等待退避时间 |
| `RESUMING` | 已签发新租约，等待 Worker 确认 |
| `PAUSED` | 操作员暂停 |
| `STOPPED` | 操作员停止 |
| `COMPLETED` | Agent 已进入完成/证据门禁 |
| `NEEDS_OPERATOR` | 超过重试限制或不可自动恢复 |

平台周期性检查：

- `IN_FLIGHT` 超过心跳阈值时转重试或人工处理；
- `RESUMING` 长时间未确认时重新排队；
- 服务重启后立即失效旧租约；
- 自动恢复只在任务未暂停/停止时运行。

## 7. 外部 Worker 最小契约

Worker 必须：

1. 派发后读取最新 resume-envelope；
2. 验证授权范围和 Agent 指令；
3. 读取现有工件和账本；
4. 从 `lastSafeStep` 后继续；
5. 不重复 `completedSteps`；
6. 不重复 `doNotRepeatToolCallIds`；
7. 每个安全步骤后提交 heartbeat；
8. 网络异常时提交 disconnect；
9. 对工具参数和工件计算真实 SHA-256；
10. 不把模型自然语言输出直接标为 VERIFIED。

## 8. 幻觉抑制图

```mermaid
flowchart TD
    A["模型或 Agent 产生候选结论"] --> B{"是否有真实非占位工件？"}
    B -- "否" --> R1["拒绝 Agent 完成"]
    B -- "是" --> C{"复现包字段、步骤和脱敏是否完整？"}
    C -- "否" --> R2["INCOMPLETE / NEEDS_DETAIL"]
    C -- "是" --> D["生成 reproduction.json 和 SHA-256"]
    D --> E{"独立 QA 是否 APPROVED？"}
    E -- "否" --> R3["RECORDED / 退回补测"]
    E -- "是" --> F["VERIFIED"]
    F --> G["Schema / Context / E2E / Delivery Verifier"]
    G --> H{"机械门禁是否通过？"}
    H -- "否" --> R4["阻断报告或目标达成"]
    H -- "是" --> I["允许进入正式交付"]
```

## 9. 事实约束层

### 编排事实

Agent 依赖、阶段、输入和输出来自版本化注册表，而不是由模型临时编造。

### 工件事实

完成门禁检查声明的输出文件是否存在、是否具有最小有效内容、是否仍为占位模板。

### Finding 事实

复现服务要求 Payload、前置条件、步骤、请求、响应、预期、实测和清理步骤，并拒绝模板和疑似明文凭据。

### QA 事实

`VERIFIED` 只能由材料完整和独立 QA `APPROVED` 联合产生。

### 机械事实

独立 pentest-skill Verifier 检查 Schema、上下文忠实度、端到端验证、回滚、凭据暴露和交付一致性。

## 10. 尚不能自动解决的问题

- 平台没有内置通用语义真值模型；
- 外部 Worker 可以回传错误摘要，因此仍要核对工具账本和工件；
- QA 的独立性依赖实际部署的角色、模型和操作流程；
- Verifier 只能检查其规则覆盖的结构和一致性；
- 未执行端到端模型适配器测试时，不能把连续性 API 视为真实推理已续跑。

## 11. 发布验收

三种调度模式应在发布测试中逐一验证：

```text
MANUAL          -> 派发 -> 断点 -> heartbeat -> disconnect -> recover
GUIDED_WAVE     -> 波次派发 -> 每 Agent 断点 -> 重启恢复
OBJECTIVE_DRIVEN-> 自动派发 -> 每 Agent 断点 -> 工件门禁 -> 下一阶段
```

最终以发布构建的真实端到端测试为准，不能仅根据方法存在或状态字段判断通过。
