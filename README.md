# DuoAgent 多智能体安全协作与态势感知平台

DuoAgent 是面向**已取得书面授权的安全评估、紫队协作、配置审查与修复复测**的多智能体编排平台。平台提供任务范围治理、65 个专业 Agent 的依赖图、证据化问题管理、独立 QA、受控 HTTP Repeater、客户端节点和模型断联续跑控制协议。

> **授权边界**：本项目仅用于所有者明确授权的系统、隔离靶场或竞赛环境。使用者必须自行确认授权范围、测试窗口、数据处理和回滚义务。平台不会把“状态已更新”“字段已填写”或“模型生成了描述”视为真实执行结果。

## 当前实现边界

- 本仓库包含前端、后端、控制面、证据门禁、客户端 Agent 以及模型连续性 API。
- 65 Agent 注册表、交接拓扑、JSON Schema 和 Python Verifier 来自外部依赖 **`pentest-skill`**；本仓库不复制该依赖。
- 本仓库**不内置真实大模型推理 Worker**。外部模型适配器必须读取续跑信封，并调用 heartbeat/disconnect API 回传真实进度。
- Agent 变为 `RUNNING` 仅表示已派发；只有真实工作区工件、完整复现包、独立 QA 和机械门禁通过，才能视为完成。

## 核心能力

- Vue 3 管理界面、Spring Boot API、H2 元数据存储和每任务 Shared Store。
- 7 种评估模式、3 种调度模式和 3 种门禁策略。
- 65 Agent DAG、类型化工件交接、阶段屏障和目标驱动调度。
- 每个问题强制保存 Payload、请求、响应、步骤、预期/实测结果、清理步骤及 SHA-256。
- `VERIFIED` 必须同时满足复现材料完整和独立 QA `APPROVED`。
- 已确认问题的 HTTP History / Repeater；主动重放仅用于 `AUTHORIZED_RED_TEAM / PURPLE_TEAM / RETEST`，并严格绑定任务所有者、授权范围和原始 Origin。
- 模型断联、平台重启、旧租约回执和重复副作用调用的恢复与防重放控制。
- Windows/Linux 客户端 Agent：纯出站 HMAC 轮询、任务签名、防重放和受控授权 Shell。
- 可配置 `STRICT / BALANCED / CUSTOM` 门禁，但授权范围、复现证据和 C2/Shell 授权等关键规则不可关闭。

## 架构概览

```mermaid
flowchart LR
    U["操作员浏览器"] --> FE["Vue 3 / Pinia / Vite"]
    FE <-->|"JWT REST + SSE"| API["Spring Boot API"]
    API --> ORCH["任务与 Agent 编排"]
    API --> GATE["证据、QA 与交付门禁"]
    API --> CONT["模型连续性控制协议"]
    ORCH --> H2[("H2 元数据")]
    GATE --> STORE["每任务 Shared Store"]
    CONT --> H2
    CONT --> STORE
    SKILL["外部 pentest-skill"] --> ORCH
    SKILL --> VERIFY["Python Verifier"]
    VERIFY --> STORE
    WORKER["外部模型 Worker"] <-->|"resume / heartbeat / disconnect"| CONT
    NODE["Windows/Linux 客户端 Agent"] <-->|"HMAC 出站轮询"| API
    NODE --> TARGET["书面授权目标或隔离 VM"]
```

完整图与组件职责见 [架构说明](docs/ARCHITECTURE.md)。

## 快速开始

### 依赖

- Java 21
- Gradle
- Node.js 与 npm
- Python 3
- 与平台版本匹配的外部 `pentest-skill`

### 推荐目录

```text
<workspace>/
├─ duoagent/          # 本仓库
├─ pentest-skill/     # 外部依赖
└─ duoagent-data/     # 数据库、日志和任务工作区，不提交 Git
```

### 关键环境变量

```text
DUOAGENT_SKILL_ROOT=<workspace>/pentest-skill
DUOAGENT_DATA_DIR=<workspace>/duoagent-data
DUOAGENT_DB_PATH=<workspace>/duoagent-data/db/duoagent_platform
DUOAGENT_WORKSPACES_DIR=<workspace>/duoagent-data/workspaces
DUOAGENT_ADMIN_PASSWORD=<strong-bootstrap-password>
```

Windows：

```powershell
./start-all.cmd
```

Linux：

```bash
bash scripts/build-linux.sh
bash scripts/start-linux.sh
```

默认地址：

- 前端：`http://127.0.0.1:5173`
- 后端状态：`http://127.0.0.1:18080/api/auth/status`

完整安装、首次登录和验证步骤见 [快速开始](docs/QUICKSTART.md)。
可配置项汇总见 [配置参考](docs/CONFIGURATION.md)；根目录 [`.env.example`](.env.example) 仅作为环境变量清单，应用不会自动读取 `.env` 文件。

## 典型授权评估流程

```mermaid
flowchart TD
    A["登录并创建书面授权任务"] --> B["Commander 初始化范围、预算和 DAG"]
    B --> C["Recon 建立事实层与资产清单"]
    C --> D["按目标和 Signals 激活专项 Agent"]
    D --> E["提交真实工件与完整复现包"]
    E --> F["攻击路径建模与最小影响验证"]
    F --> G["独立 QA 与机械 Verifier"]
    G --> H["报告、回滚和数据处置"]
    H --> I{"最终门禁通过？"}
    I -- "否" --> D
    I -- "是" --> J["目标 ACHIEVED / 交付"]
```

详见 [渗透评估流程](docs/PENTEST_WORKFLOW.md) 和 [Agent 协作说明](docs/AGENT_COLLABORATION.md)。

## 模式概览

### 评估模式

`BLACK_BOX`、`GRAY_BOX`、`WHITE_BOX`、`PURPLE_TEAM`、`CONFIG_REVIEW`、`RETEST`、`AUTHORIZED_RED_TEAM`。

### 调度模式

`MANUAL`、`GUIDED_WAVE`、`OBJECTIVE_DRIVEN`。

### 门禁策略

`STRICT`、`BALANCED`、`CUSTOM`。

模式差异与安全边界见 [配置参考](docs/CONFIGURATION.md)。

## 文档索引

- [快速开始](docs/QUICKSTART.md)
- [客户使用指南](docs/USER_GUIDE.md)
- [系统架构](docs/ARCHITECTURE.md)
- [渗透评估流程](docs/PENTEST_WORKFLOW.md)
- [65 Agent 协作与交接](docs/AGENT_COLLABORATION.md)
- [模型连续性与事实约束](docs/MODEL_CONTINUITY_AND_GROUNDING.md)
- [安全模型](docs/SECURITY_MODEL.md)
- [配置参考](docs/CONFIGURATION.md)
- [数据生命周期](docs/DATA_LIFECYCLE.md)

## 发布前验证原则

发布版本必须至少验证：

1. 前后端从空数据目录启动成功；
2. 空库不会自动生成历史测试任务或演示 Finding；
3. 三种调度模式派发时均按发布设计生成可恢复断点；
4. 外部模型 Worker 的真实请求和断联续跑经过端到端测试；
5. Finding、QA、Verifier、Repeater 和授权 Shell 门禁无法仅通过状态切换绕过；
6. 重启后数据库、工作区、Agent 结果和证据仍可读取；
7. Git 仓库不包含密钥、运行数据库、日志、工作区、测试证据、缓存或本机绝对路径。

## 安全报告

发现平台自身安全问题时，请避免在公开 Issue 中提交真实凭据、客户数据或可复用令牌。请使用仓库所有者提供的私密报告渠道，并附带脱敏请求、响应、复现步骤、影响范围和清理建议。
