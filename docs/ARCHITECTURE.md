# 系统架构

[返回项目主页](../README.md) · [配置参考](CONFIGURATION.md) · [安全模型](SECURITY_MODEL.md)

## 1. 设计目标

残剑多智能体安全检测平台 将“任务编排”“真实执行”“证据验证”和“最终交付”分开：

- 编排器决定谁在什么条件下可以开始；
- 外部模型 Worker、MCP 或客户端节点执行真实动作；
- Shared Store 保存可复核工件；
- QA 和机械 Verifier 决定结果是否可进入交付；
- 任何状态字段都不能代替真实执行证据。

## 2. 组件架构图

```mermaid
flowchart LR
    subgraph UI["浏览器层"]
        Browser["Vue 3 SPA"]
        StoreUI["Pinia 状态"]
        Browser --> StoreUI
    end

    subgraph Backend["Spring Boot 后端"]
        Filter["AuthFilter / AuthContext"]
        Controllers["REST Controllers"]
        SSE["RealtimeEventService"]
        Orchestrator["OrchestratorService"]
        ControlPlane["ControlPlaneBridgeService"]
        Gate["GatePolicyService"]
        Finding["FindingReproductionService"]
        Continuity["ModelContinuityService"]
        Replay["PayloadReplayService"]
        NodeService["AgentNode / AuthorizedShell"]
        KnowledgeOverlay["KnowledgeOverlayService"]
        CustomAgent["CustomAgentService"]
        MissionDialogue["任务对话 / 无工具模型规划"]
        ReconstructionGate["题目环境复刻证据门禁"]
        C2Console["C2 操作记录 / 声明式插件"]
        VerifierRunner["VerifierRunnerService"]
    end

    Browser -->|"JWT REST"| Filter
    Filter --> Controllers
    SSE -->|"SSE"| Browser
    Controllers --> Orchestrator
    Controllers --> ControlPlane
    Controllers --> Gate
    Controllers --> Finding
    Controllers --> Continuity
    Controllers --> Replay
    Controllers --> NodeService
    Controllers --> KnowledgeOverlay
    Controllers --> CustomAgent
    Controllers --> MissionDialogue
    Controllers --> ReconstructionGate
    Controllers --> C2Console
    Controllers --> VerifierRunner

    subgraph Persistence["持久化层"]
        H2[("H2 元数据库")]
        Workspace["每任务 Shared Store"]
        RunDB[("SQLite run-state.db")]
        Evidence["JSON / JSONL / Markdown / SHA-256"]
        Workspace --> RunDB
        Workspace --> Evidence
    end

    Orchestrator --> H2
    Gate --> H2
    Finding --> H2
    Continuity --> H2
    KnowledgeOverlay --> H2
    CustomAgent --> H2
    MissionDialogue --> H2
    ReconstructionGate --> Workspace
    C2Console --> H2
    CustomAgent --> Orchestrator
    CustomAgent --> Continuity
    MissionDialogue --> Orchestrator
    ReconstructionGate --> Orchestrator
    Orchestrator --> Workspace
    ControlPlane --> Workspace
    Gate --> Workspace
    Finding --> Evidence
    Continuity --> Evidence

    Skill["仓库内独立 pentest-skill（可外置覆盖）"] --> ControlPlane
    Skill --> VerifierRunner
    Worker["外部模型适配器"] <-->|"连续性 API"| Continuity
    MissionDialogue <-->|"无工具规划请求"| ModelProvider["管理员配置的模型"]
    Client["跨平台客户端 Agent"] <-->|"HMAC Pull"| NodeService
    Replay --> Target["授权目标"]
    Client --> Target
```

## 3. 部署图

```mermaid
flowchart TB
    subgraph Manager["管理主机"]
        FE["Vite/Vue :5173"]
        BE["Spring Boot :18080"]
        DB[("data/db")]
        WS["data/workspaces"]
        SkillRoot["pentest-skill 技能目录"]
        FE -->|"/api 反向代理"| BE
        BE --> DB
        BE --> WS
        BE --> SkillRoot
    end

    Operator["操作员浏览器"] --> FE
    ModelProvider["模型提供商或本地模型"] <-->|"无工具任务对话"| BE
    ModelProvider <-->|"专业 Agent 推理"| ModelWorker["外部模型 Worker"]
    ModelWorker <-->|"续跑 API"| BE

    subgraph VM["隔离 VM / 授权客户端"]
        Agent["canjian_security_agent_client.py"]
        Tools["本地安全工具"]
        Agent --> Tools
    end

    Agent -->|"仅出站 HTTPS/HMAC"| BE
    BE -->|"受控 Repeater"| AuthorizedTarget["书面授权目标"]
    VM --> AuthorizedTarget
```

默认开发部署只监听 `127.0.0.1`。生产或实验室跨主机部署应使用 TLS、反向代理、防火墙和独立数据卷。

## 4. 前端

前端采用 Vue Router 懒加载业务页面。主要路由：

| 路由 | 页面 |
|---|---|
| `/login` | 安全登录 |
| `/` | 态势大屏 |
| `/runs` | 任务中心 |
| `/runs/:id` | 任务详情工作台 |
| `/agents` | Agent DAG |
| `/c2` | C2 操作台与审计记录 |
| `/ledger` | 任务账本与 Verifier |
| `/findings` | Finding 与 Payload History |
| `/knowledge` | 技能知识与合规资料编辑、覆盖和自定义条目 |
| `/settings` | 模型、MCP、客户端和权限配置 |

路由守卫先恢复会话；未认证用户访问业务页面时跳转登录页。

## 5. 后端服务边界

### 任务与 Agent

`OrchestratorService`：

- 创建任务并绑定任务所有者；
- 初始化 Shared Store、控制面和 Agent DAG；
- 根据依赖和信号计算 `PENDING/READY`；
- 处理手动、波次和目标驱动派发；
- 暂停、停止、恢复和目标进度；
- 阻止无真实工件的目标推进。

### 技能注册表

`SkillRegistryService` 从外部技能根目录加载：

- Agent 注册表；
- 阶段和团队；
- 交接边；
- 工具链画像；
- 漏洞分类；
- Gate Manifest；
- JSON Schema；
- Verifier 清单。

### 控制面

`ControlPlaneBridgeService` 创建并维护：

- `scope.json`；
- `tool-plan.json`；
- `recon-coverage.json`；
- `run-state.db`；
- 授权、预算、重规划和范围修订；
- 上下文、专项、端到端和 C2 审计入口。

### Finding 和交付门禁

- `FindingReproductionService` 检查复现材料并生成哈希证据包。
- `FindingQaPolicy` 以复核人、任务所有者快照和复核时间做 fail-closed 判定；普通编辑不能直接批准。
- `GatePolicyService` 评估授权、复现包、Agent 工件、QA、Verifier 和 Shell 证据。
- `VerifierRunnerService` 只允许固定的 Python 验证阶段，不接受任意脚本路径。

### 模型连续性

`ModelContinuityService` 实现断点、租约、序列、防重放、模型候选链和重启恢复，但不负责调用真实模型提供商。

### 客户端控制面

客户端从不监听入站端口，只主动执行：

1. HMAC heartbeat；
2. HMAC poll；
3. 验证服务器签发的任务信封；
4. 执行白名单动作；
5. HMAC 回传结果。

## 6. 数据模型

主要实体：

- `UserAccount`
- `AssessmentRun`
- `AgentTaskExecution`
- `SecurityFinding`
- `LedgerCell`
- `VerifierExecution`
- `ModelContinuityCheckpoint`
- `PayloadReplayRecord`
- `AgentNode`
- `AgentNodeTask`
- `AgentNodeAuditLog`
- `LlmModelConfig`
- `McpServerConfig`
- `ProxyProfile`

H2 保存控制元数据；大型工件、证据和任务上下文保存在 Shared Store。两者必须作为同一备份单元处理。

## 7. 外部依赖边界

### pentest-skill

平台不会在代码中硬编码完整 65 Agent 规范，而是在启动时读取外部注册表。发布时必须明确：

- 支持的技能版本；
- 安装方式；
- 完整性校验方式；
- 升级回滚方法。

### 模型 Worker

模型配置页面和连通性测试不等于存在模型执行器。真正执行必须由外部 Worker 完成，并遵循续跑协议。Worker 不应绕过平台直接把未经证据核验的文本写成 `VERIFIED`。

### MCP

MCP 服务是外部工具能力，不应默认信任。每个服务应有明确的传输方式、端点、环境变量、能力和绑定 Agent。

## 8. 真实执行判定

| 信号 | 能否证明执行 |
|---|---|
| Agent 状态为 `RUNNING` | 否，仅证明派发状态 |
| 存在模型配置 | 否，仅证明定义存在 |
| 连通性测试成功 | 否，仅证明端点可连接 |
| 工作区存在模板文件 | 否，可能是占位工件 |
| 外部 Worker heartbeat | 只能证明 Worker 回报过进度 |
| 非占位真实工件 + 工具账本 + 证据 | 可以证明限定范围内的执行事实 |
| 完整复现包 + 独立 QA + Verifier | 可以支持正式 Finding 结论 |

## 9. 高可用和恢复边界

当前架构是单后端实例和文件型数据库，适合单机、实验室和受控工作组。多实例部署前需要额外解决：

- H2 文件锁和共享存储；
- 调度器唯一性；
- 分布式租约；
- SSE 会话；
- Shared Store 一致性；
- Secret 管理和 TLS 终止。

不要将单机断点恢复描述为分布式高可用。
