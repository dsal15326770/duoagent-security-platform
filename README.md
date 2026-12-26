# 残剑多智能体安全检测平台

<p align="center">
  <img src="docs/assets/brand/canjian-banner.png" width="640" alt="残剑多智能体安全检测平台，断剑入土，红绸迎风">
</p>

残剑多智能体安全检测平台 是面向**已取得书面授权的安全评估、紫队协作、配置审查与修复复测**的多智能体编排平台。平台提供任务范围治理、65 个专业 Agent 的依赖图、证据化问题管理、独立 QA、受控 HTTP Repeater、客户端节点和模型断联续跑控制协议。

> **授权边界**：本项目仅用于所有者明确授权的系统、隔离靶场或竞赛环境。使用者必须自行确认授权范围、测试窗口、数据处理和回滚义务。平台不会把“状态已更新”“字段已填写”或“模型生成了描述”视为真实执行结果。

公开仓库：[`dsal153267703-sudo/canjian-multi-agent-security-platform`](https://github.com/dsal153267703-sudo/canjian-multi-agent-security-platform)

```bash
git clone https://github.com/dsal153267703-sudo/canjian-multi-agent-security-platform.git
cd canjian-multi-agent-security-platform
```

> **改名兼容说明**：`残剑多智能体安全检测平台` 是正式产品名，`canjian-multi-agent-security-platform` 是代码与仓库标识。新版优先读取 `CANJIAN_*`；为确保原部署的数据、登录会话和客户端防重放状态不丢失，旧 `DUOAGENT_*`、旧 H2 数据库 basename、旧浏览器键和 `~/.duoagent` 状态只作为一版迁移/兼容入口保留。新部署不应继续创建旧标识。

## 当前实现边界

- 本仓库包含前端、后端、控制面、证据门禁、客户端 Agent 以及模型连续性 API。
- 65 Agent 注册表、交接拓扑、JSON Schema、知识资料和 Python Verifier 随仓库的独立 `pentest-skill/` 目录发布；已排除历史 sample-run、生成报告和本机缓存。可用 `CANJIAN_SKILL_ROOT` 指向另外受信版本。
- 平台可使用已配置模型进行无工具任务对话与 Agent 规划，但**不内置执行 65 个专业 Agent 的大模型推理 Worker**。外部执行端必须读取续跑信封，并调用 heartbeat/disconnect API 回传真实进度。
- Agent 变为 `RUNNING` 仅表示已派发；只有真实工作区工件、完整复现包、独立 QA 和机械门禁通过，才能视为完成。

## 核心能力

### 可扩展的技能资料、智能体与 C2 操作台

- 管理员可在“技能知识合规”中新增、编辑、恢复知识文档和地区合规资料；内容持久化至平台数据库，重启后保留。`pentest-skill` 原件及 Verifier/Schema 不被在线编辑器改写，知识内容不能自行放宽授权门禁。
- 管理员可在“智能体编排台”定义自定义智能体、阶段、依赖、指令和可选的自定义知识引用；发起任务时可选择，定义会快照到任务 DAG 与模型续跑上下文。平台不内置专业 Agent 的模型执行 Worker，派发不等于模型已经执行。
- 发起任务前可用自然语言与已配置模型讨论目标、阶段和候选 Agent；任务运行中可继续对话、追加已保存的自定义 Agent。题目/靶场任务可开启“环境复刻”门禁：Recon 后先完成适用逆向分析与来源/复刻证据对照，再让模型根据已验收环境建议后续 Agent。模型不可用时明确报错，不生成假回复或假执行。
- “C2 操作台”按任务展示受控队列和节点命令的交互及审计记录；上传的插件是经校验的声明式动作清单，不会在管理平台上执行上传代码。实际节点命令仍受任务模式、授权范围、门禁和绑定限制。

具体操作和限制见 [扩展功能与 C2 操作指南](docs/EXTENSIBILITY_AND_C2.md)及[自然语言任务与环境复刻指南](docs/NATURAL_MISSION_AND_RECONSTRUCTION.md)。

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
    SKILL["独立 pentest-skill 目录"] --> ORCH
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
- 仓库内置的 `pentest-skill/`，或手动指定的兼容版本

### 推荐目录

```text
<workspace>/
├─ canjian-multi-agent-security-platform/          # 本仓库
│  └─ pentest-skill/                               # 已净化的技能源码和知识库
└─ canjian-multi-agent-security-platform-data/     # 数据库、日志和任务工作区，不提交 Git
```

### 关键环境变量

```text
CANJIAN_SKILL_ROOT=<workspace>/canjian-multi-agent-security-platform/pentest-skill
CANJIAN_DATA_DIR=<workspace>/canjian-multi-agent-security-platform-data
CANJIAN_DB_PATH=<workspace>/canjian-multi-agent-security-platform-data/db/canjian_multi_agent_security_platform
CANJIAN_WORKSPACES_DIR=<workspace>/canjian-multi-agent-security-platform-data/workspaces
CANJIAN_ADMIN_PASSWORD=<strong-bootstrap-password>
```

若从改名前版本原地升级，不要手工删除旧数据库或客户端状态。启动器会优先使用显式 `CANJIAN_*`，其次兼容 `DUOAGENT_*`；发现只有旧 `data/db/duoagent_platform.mv.db` 时会继续连接旧库，避免出现“数据看似丢失”。浏览器首次加载新版时会迁移登录令牌和界面偏好；客户端会原子迁移防重放 journal，迁移失败时继续使用旧 journal，而不是以空状态运行。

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
    C --> C1{"是否要求题目环境复刻？"}
    C1 -- "是" --> C2["适用逆向 Agent、逐步还原与证据验收"]
    C1 -- "否" --> D["按目标和 Signals 激活专项 Agent"]
    C2 --> D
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
- [自定义技能资料、智能体与 C2 操作指南](docs/EXTENSIBILITY_AND_C2.md)
- [自然语言任务、运行中增补 Agent 与题目环境复刻](docs/NATURAL_MISSION_AND_RECONSTRUCTION.md)
- [系统架构](docs/ARCHITECTURE.md)
- [渗透评估流程](docs/PENTEST_WORKFLOW.md)
- [65 Agent 协作与交接](docs/AGENT_COLLABORATION.md)
- [模型连续性与事实约束](docs/MODEL_CONTINUITY_AND_GROUNDING.md)
- [安全模型](docs/SECURITY_MODEL.md)
- [配置参考](docs/CONFIGURATION.md)
- [数据生命周期](docs/DATA_LIFECYCLE.md)
- [旧名称无损升级与回滚](docs/RENAME_MIGRATION.md)

## 发布前验证原则

发布版本必须至少验证：

1. 前后端从空数据目录启动成功；
2. 空库不会自动生成历史测试任务或演示 Finding；
3. 三种调度模式派发时均按发布设计生成可恢复断点；
4. 若部署外部模型 Worker，必须完成真实请求、断联与续跑的端到端测试；
5. Finding、QA、Verifier、Repeater 和授权 Shell 门禁无法仅通过状态切换绕过；
6. 重启后数据库、工作区、Agent 结果和证据仍可读取；
7. Git 仓库不包含密钥、运行数据库、日志、工作区、测试证据、缓存或本机绝对路径。

## 安全报告

发现平台自身安全问题时，请避免在公开 Issue 中提交真实凭据、客户数据或可复用令牌。请使用仓库所有者提供的私密报告渠道，并附带脱敏请求、响应、复现步骤、影响范围和清理建议。


---

<!-- FULL_HANDBOOK_BEGIN -->

## 完整使用、架构、渗透流程与 Agent 协作手册

本节把安装、客户操作、架构、全部模式、P0-P9 渗透流程、65 个 Agent 的职责与交接、模型断联恢复、幻觉抑制、客户端防反控和数据生命周期直接展开在仓库首页。`docs/` 仍保留同主题的独立文档，便于客户按主题审阅。

重要边界：源码仓库不包含运行数据、测试数据库、日志、历史 Finding、证据输出或 Secret；JUnit 和 Python QA 文件是可审计的回归测试源码，不是运行测试数据。

### 手册目录

1. [手册 1：快速开始](#手册-1快速开始)
2. [手册 2：客户使用指南](#手册-2客户使用指南)
3. [手册 3：系统架构](#手册-3系统架构)
4. [手册 4：配置参考与全部模式](#手册-4配置参考)
5. [手册 5：P0-P9 授权渗透评估流程](#手册-5授权渗透评估流程)
6. [手册 6：65 Agent 协作与逐个交接](#手册-665-agent-协作与交接)
7. [手册 7：模型连续性、上下文恢复与幻觉约束](#手册-7模型连续性与事实约束)
8. [手册 8：安全模型与客户端防反控](#手册-8安全模型)
9. [手册 9：数据生命周期、备份与恢复](#手册-9数据生命周期)
10. [公开版本复验清单与能力边界](#公开版本复验清单)

## 手册 1：快速开始

本文说明如何在一台受控主机上完成空数据安装、启动、首次登录和基础健康验证。

### 1. 使用前提

本平台仅用于书面授权目标、隔离靶场或竞赛环境。不要把开发服务器直接暴露到公网，也不要将真实客户密钥写进仓库、命令行历史或截图。

### 2. 系统依赖

| 依赖 | 建议要求 | 用途 |
|---|---|---|
| Java | 21 | Spring Boot 后端 |
| Gradle | 可执行 `gradle --version` | 构建后端；仓库无可用 Wrapper 时必须安装 |
| Node.js/npm | 当前 LTS | 构建和运行 Vue 前端 |
| Python | 3.x | 执行仓库内 pentest-skill Verifier |
| pentest-skill | 随仓库提供，可由环境变量替换 | 65 Agent、Schema、知识资料和验证脚本 |

先执行无副作用的版本检查：

```text
java -version
gradle --version
node --version
npm --version
python --version
```

### 3. 目录布局

建议将源码/技能包和运行数据分开：

```text
<workspace>/
├─ canjian-multi-agent-security-platform/
│  └─ pentest-skill/
└─ canjian-multi-agent-security-platform-data/
   ├─ db/
   ├─ logs/
   ├─ workspaces/
   └─ admin-secrets/
```

不要把 `canjian-multi-agent-security-platform-data` 放入 Git 仓库。

### 4. 配置环境变量

#### Windows PowerShell

```powershell
$env:CANJIAN_SKILL_ROOT = "<workspace>\canjian-multi-agent-security-platform\pentest-skill"
$env:CANJIAN_DATA_DIR = "<workspace>\canjian-multi-agent-security-platform-data"
$env:CANJIAN_DB_PATH = "<workspace>\canjian-multi-agent-security-platform-data\db\canjian_multi_agent_security_platform"
$env:CANJIAN_WORKSPACES_DIR = "<workspace>\canjian-multi-agent-security-platform-data\workspaces"
$env:CANJIAN_LOG_FILE = "<workspace>\canjian-multi-agent-security-platform-data\logs\backend.log"
$env:CANJIAN_ADMIN_PASSWORD = "<strong-bootstrap-password>"
```

#### Linux Bash

```bash
export CANJIAN_SKILL_ROOT="<workspace>/canjian-multi-agent-security-platform/pentest-skill"
export CANJIAN_DATA_DIR="<workspace>/canjian-multi-agent-security-platform-data"
export CANJIAN_DB_PATH="<workspace>/canjian-multi-agent-security-platform-data/db/canjian_multi_agent_security_platform"
export CANJIAN_WORKSPACES_DIR="<workspace>/canjian-multi-agent-security-platform-data/workspaces"
export CANJIAN_LOG_FILE="<workspace>/canjian-multi-agent-security-platform-data/logs/backend.log"
export CANJIAN_ADMIN_PASSWORD='<strong-bootstrap-password>'
```

如果不设置 `CANJIAN_ADMIN_PASSWORD`，后端会随机生成首次登录密码并保存到运行数据目录中的 `admin-secrets/bootstrap-admin.txt`。读取后应立即修改密码并妥善保护或销毁该文件。

### 5. 构建

#### Windows

后端：

```powershell
gradle -p backend clean test bootJar --no-daemon
```

前端：

```powershell
Set-Location frontend
npm install
npm run build
```

#### Linux

```bash
bash scripts/build-linux.sh
```

生产发布前不要使用 `-x test` 代替完整测试。

### 6. 启动

#### Windows

```powershell
./start-all.cmd
```

#### Linux

```bash
bash scripts/start-linux.sh
```

默认只监听回环地址：

- 后端：`127.0.0.1:18080`
- 前端：`127.0.0.1:5173`

只有在隔离 VM 或受防火墙保护的网络中，才应显式调整绑定地址。

### 7. 健康检查

```text
GET http://127.0.0.1:18080/api/auth/status
GET http://127.0.0.1:5173/
```

预期两个请求均返回 HTTP 200。后端状态接口不应泄露管理员密码、JWT Secret 或模型密钥。

### 8. 首次登录

1. 打开 `http://127.0.0.1:5173`。
2. 使用管理员账户登录。
3. 立即修改初始密码。
4. 在“用户与权限管理”中为日常使用创建普通用户。
5. 管理员账户只用于用户、模型、MCP、代理、客户端节点、独立 QA 和高风险专项治理；日常评估任务使用普通用户。

### 9. 检查技能包或绑定外置版本

启动后检查技能摘要页面：

- `skillAvailable` 应为 `true`；
- Agent 数量应符合所安装技能版本；
- 交接边、Schema 和 Verifier 数量不应为零。

如果技能不可用：

1. 确认 `CANJIAN_SKILL_ROOT` 指向仓库内 `pentest-skill/`，或移除旧的用户级覆盖环境变量以使用启动器默认值；
2. 确认存在 `references/_meta/agents-registry.json`；
3. 确认存在 `verifier/gate-manifest.json`；
4. 确认后端进程账户有只读权限；
5. 重启后端或调用管理员技能重载功能。

### 10. 配置模型和 MCP

模型配置仅保存提供商、模型标识和连接信息。保存配置或连通性测试不等于完成真实模型推理。若要自动执行 Agent，必须部署外部模型 Worker，并实现 [模型连续性协议](docs/MODEL_CONTINUITY_AND_GROUNDING.md)。

MCP 服务应先完成：

- 端点或命令来源核对；
- 最小权限环境变量；
- SSRF/重定向边界检查；
- 工具能力与 Agent 画像匹配；
- 隔离测试后再绑定任务。

### 11. 创建第一个任务

推荐先使用无破坏性的 `GRAY_BOX + MANUAL`：

1. 填写目标 URL；
2. 填写授权编号和范围；
3. 只选择 Recon 和少量只读专项 Agent；
4. 设置低并发与低 HTTP RPS；
5. 派发 Agent 后确认工作区出现真实工件；
6. 不要仅把状态切换为完成。

授权红队流程见 [客户使用指南](docs/USER_GUIDE.md) 和 [渗透评估流程](docs/PENTEST_WORKFLOW.md)。

### 12. 停止与重启

Linux：

```bash
bash scripts/stop-linux.sh
```

Windows 可在平台启动窗口中正常终止后端和前端进程。不要在数据库正在写入时直接删除数据目录。

重启验收应检查：

- 用户仍可登录；
- 任务、Finding、Verifier 历史仍存在；
- Shared Store 工件仍可读取；
- 未完成模型断点被安全转换为待恢复状态；
- 旧模型租约无法覆盖新断点。

### 13. 发布前最小检查

```text
[ ] 空数据目录启动
[ ] 无演示任务/历史测试 Finding
[ ] 前后端构建和测试通过
[ ] pentest-skill 加载成功
[ ] 普通用户无法访问管理员 API
[ ] 三种调度模式断点行为符合发布设计
[ ] 重启后数据和证据可恢复
[ ] 仓库秘密扫描无命中
```


## 手册 2：客户使用指南

本文从操作员视角说明平台主要页面、任务创建、Agent 调度、证据录入、QA、Repeater、C2 和续跑功能。

### 1. 账户与权限

#### 管理员

管理员负责：

- 创建、禁用和删除用户；
- 配置模型、代理和 MCP 服务；
- 注册、隔离、激活和轮换客户端节点密钥；
- 查看跨用户治理数据；
- 对高风险节点和专项 Agent 执行治理操作。

#### 普通用户

普通用户只能访问自己拥有的任务及其 Finding、Agent、账本、工作区和实时事件。不要共用账户；每位成员应使用独立账号，以便审计操作来源。

### 2. 页面导航

| 页面 | 用途 |
|---|---|
| 态势大屏 | 查看任务、严重等级、地理态势和实时事件 |
| 任务中心 | 创建、筛选、暂停、恢复和停止评估任务 |
| 任务详情 | 查看目标、Agent、工作区、门禁、C2、Repeater 和续跑状态 |
| Agent 编排台 | 查看 65 Agent DAG、依赖、状态和工件交接 |
| 任务账本 | 查看测试矩阵、编码覆盖和确定性验证结果 |
| 安全问题 | 管理 Finding、复现包、QA 和 Payload History |
| 技能知识合规 | 查看仓库内 pentest-skill Agent、Schema、Verifier 和合规元数据，并维护知识覆盖层 |
| 平台设置 | 管理用户、模型、MCP、代理和客户端节点 |

### 3. 创建任务

任务至少应包含：

- 可解析的 HTTP/HTTPS 主目标；
- 书面授权编号；
- 明确的主机、URL、端口或接口范围；
- 评估模式和调度模式；
- 允许的 HTTP RPS 和并发数；
- 目标和验收标准；
- 需要激活的信号、Agent、模型和 MCP。

#### 授权范围示例

```text
https://app.example.test
api.example.test
*.lab.example.test
```

范围应尽量使用明确的主机或 URL。不要使用无法审计的“全部资产”“所有相关系统”等描述。

### 4. 选择评估模式

| 模式 | 推荐场景 |
|---|---|
| `BLACK_BOX` | 仅获得外部目标和授权范围 |
| `GRAY_BOX` | 获得测试账号、部分接口或架构信息 |
| `WHITE_BOX` | 可审阅源码、配置和部署清单 |
| `PURPLE_TEAM` | 需要同时验证攻击路径和检测响应 |
| `CONFIG_REVIEW` | 仅审阅配置、策略、IAM 或基线 |
| `RETEST` | 修复后针对已知问题复核 |
| `AUTHORIZED_RED_TEAM` | 有明确最终目标、验收标准和高风险专项授权 |

`AUTHORIZED_RED_TEAM` 必须配合 `OBJECTIVE_DRIVEN`，并确认目标在书面授权范围内。

### 5. 选择调度模式

#### `MANUAL`

操作员逐个控制 Agent。适合首次部署、功能验证和需要精细审计的任务。

#### `GUIDED_WAVE`

平台按 DAG 将就绪 Agent 分批派发，并为每个实际派发的 Agent 建立连续性断点。如果本轮仍有 Agent 运行，平台等待真实结果，不会自动伪造完成。发布构建仍应执行波次派发、断联和重启恢复端到端测试。

#### `OBJECTIVE_DRIVEN`

平台从目标、验收标准和 Signals 中匹配专业域，并按阶段并发派发。每个阶段必须有真实工件才能进入下一阶段。

### 6. Agent 生命周期

常见状态：

```text
PENDING -> READY -> RUNNING -> COMPLETED
                    |    |
                    |    +-> REJECTED -> RESET/重新派发
                    +-> PAUSED/STOPPED -> RESUME
```

操作原则：

- `DISPATCH` 只表示已派发；
- `RUNNING` 不证明模型或工具已经执行；
- `COMPLETE` 前检查声明的输出文件；
- 所有评估模式和调度模式都会拒绝无真实工件的完成请求；
- 高风险 Agent 必须先解锁专项门禁。

### 7. Finding 录入与复现包

每个 Finding 必须提交：

1. 实际脱敏 Payload；
2. 复现前置条件；
3. 至少三条编号步骤；
4. 完整请求快照；
5. 完整响应证据；
6. 可直接执行的授权复核命令；
7. 预期安全结果；
8. 实际观察结果；
9. 清理或回滚步骤。

平台拒绝模板占位符、疑似明文 Authorization/Cookie，以及完全相同的预期和实际结果。证据写入任务工作区并计算 SHA-256。

### 8. 独立 QA

QA 不应由最初提交 Finding 的同一执行上下文直接自批。复核至少检查：

- 目标仍在授权范围；
- 请求和响应与 Payload 一致；
- 实际结果可由证据支持；
- 严重等级与影响边界合理；
- 清理步骤可执行；
- 未把推测写成已验证事实。

只有材料完整且 QA 为 `APPROVED`，Finding 才能进入 `VERIFIED`。

操作约束：

1. 创建 Finding 和普通编辑不能直接修改 QA 状态；
2. 管理员在 Finding 详情中填写至少 10 个字符的复核依据，再选择“批准”或“打回”；
3. 复核账号不得与任务所有者账号相同；管理员自己创建的任务需要另一名管理员复核；
4. 批准会记录复核人、时间、任务所有者快照和意见；仅有 `qaStatus=APPROVED` 字符串不算通过；
5. 修改标题、严重性/CVSS、描述、影响、目标或任何复现材料都会自动撤销旧批准，状态回到 `PENDING / RECORDED`。
6. 普通编辑与 QA 复核并发冲突时接口返回 `409`；应刷新最新 Finding 后重新核对并提交，旧 QA 结论不会覆盖新材料。

对应接口为 `POST /api/findings/{id}/qa-review`，请求体示例：

```json
{
  "decision": "APPROVED",
  "comment": "已独立核对请求、响应、对象归属差异和清理结果。"
}
```

### 9. Payload History / Repeater

主动重放只允许 `AUTHORIZED_RED_TEAM`、`PURPLE_TEAM` 或 `RETEST` 任务；其他评估模式可以查看已确认问题和脱敏历史，但不能发包。

只有状态为 `CONFIRMED / QA_APPROVED / REMEDIATED`，并同时满足 `COMPLETE + APPROVED + VERIFIED` 的问题才可重放。

使用步骤：

1. 在“安全问题”或任务详情打开 Payload 实验室；
2. 从 HTTP History 选择 Finding 或历史重放；
3. 发送到 Repeater；
4. 仅修改原问题严格同源且仍在授权范围内的 URL；
5. 使用结构化 Header，不粘贴原始多行 Header 块；
6. 填写操作理由并确认书面授权；
7. 对 `POST/PUT/PATCH/DELETE` 单独确认破坏性操作；
8. 检查首跳响应、耗时、截断标记和证据 SHA-256。

Repeater 不跟随 3xx，不接受 CR/LF Header，不把实时 Authorization/Cookie 原样写入历史或证据。

### 10. 门禁策略

#### `STRICT`

适合正式交付。要求真实 Agent 工件、独立 QA 和 Delivery Verifier。

#### `BALANCED`

保留工件和 QA 门禁，但 Delivery Verifier 可不作为阻断项。适合中间轮次，不建议作为最终交付默认策略。

#### `CUSTOM`

允许调整部分规则。以下规则不可关闭：授权范围、复现包、无运行中 Agent、目标达成复核、C2 审批和 Shell 授权。

### 11. C2 Canary 与授权 Shell

#### 固定 Canary

只允许：

```text
PING
HOST_SUMMARY
SLEEP
EXIT
```

用于低风险连通性、回调和遥测验证，不提供任意命令接口。

#### 授权 Shell

只有 `AUTHORIZED_RED_TEAM` 或 `PURPLE_TEAM` 可开启。执行前必须：

- 管理员注册客户端节点；
- 节点绑定当前任务；
- 同时开启 C2 和 Shell 门禁；
- 逐条填写命令、Shell、工作目录、超时和理由；
- 对每条命令确认授权；
- 客户端验证任务 HMAC、有效期、Nonce 和防重放状态。

执行结果保存 stdout、stderr、退出码、超时、截断信息和证据 SHA-256。

### 12. 模型断联续跑

Agent 派发后，外部模型 Worker 应：

1. 读取 `resume-envelope`；
2. 使用当前 `invocationId + resumeToken + nextSequence`；
3. 定期提交 heartbeat；
4. 上报已完成/待完成步骤、对话、工具调用和工件；
5. 断流时调用 disconnect；
6. 恢复后只执行 pendingSteps，不重复已提交副作用。

页面上的断点存在并不证明真实模型已经接管；应检查 heartbeat、Provider Response ID、工件和工作区内容。

### 13. 暂停、停止和恢复

- **暂停任务**：阻止自动推进，保留任务状态和工件。
- **停止任务**：终止当前批次调度，保留审计证据。
- **恢复任务**：产生新的执行租约；旧模型迟到回执应返回冲突。
- **删除任务**：属于数据处置操作，执行前先确认备份、保留策略和客户要求。

### 14. 最终交付检查

```text
[ ] 授权范围和目标一致
[ ] 所有激活 Agent 进入终态
[ ] 已完成 Agent 均有真实工件
[ ] 所有 Finding 复现包完整并有 SHA-256
[ ] 所有需交付 Finding 已通过独立 QA
[ ] 攻击路径已验证或明确标为未验证
[ ] Shell/C2 任务均关闭并留存证据
[ ] 回滚和数据处置完成
[ ] Delivery Verifier 通过
```


## 手册 3：系统架构

### 1. 设计目标

残剑多智能体安全检测平台 将“任务编排”“真实执行”“证据验证”和“最终交付”分开：

- 编排器决定谁在什么条件下可以开始；
- 外部模型 Worker、MCP 或客户端节点执行真实动作；
- Shared Store 保存可复核工件；
- QA 和机械 Verifier 决定结果是否可进入交付；
- 任何状态字段都不能代替真实执行证据。

### 2. 组件架构图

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
    Orchestrator --> Workspace
    ControlPlane --> Workspace
    Gate --> Workspace
    Finding --> Evidence
    Continuity --> Evidence

Skill["独立 pentest-skill 目录"] --> ControlPlane
    Skill --> VerifierRunner
    Worker["外部模型适配器"] <-->|"连续性 API"| Continuity
    Client["跨平台客户端 Agent"] <-->|"HMAC Pull"| NodeService
    Replay --> Target["授权目标"]
    Client --> Target
```

### 3. 部署图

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
    ModelProvider["模型提供商或本地模型"] <-->|"由外部 Worker 调用"| ModelWorker["模型 Worker"]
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

### 4. 前端

前端采用 Vue Router 懒加载业务页面。主要路由：

| 路由 | 页面 |
|---|---|
| `/login` | 安全登录 |
| `/` | 态势大屏 |
| `/runs` | 任务中心 |
| `/runs/:id` | 任务详情工作台 |
| `/agents` | Agent DAG |
| `/ledger` | 任务账本与 Verifier |
| `/findings` | Finding 与 Payload History |
| `/knowledge` | 技能和治理元数据 |
| `/settings` | 模型、MCP、客户端和权限配置 |

路由守卫先恢复会话；未认证用户访问业务页面时跳转登录页。

### 5. 后端服务边界

#### 任务与 Agent

`OrchestratorService`：

- 创建任务并绑定任务所有者；
- 初始化 Shared Store、控制面和 Agent DAG；
- 根据依赖和信号计算 `PENDING/READY`；
- 处理手动、波次和目标驱动派发；
- 暂停、停止、恢复和目标进度；
- 阻止无真实工件的目标推进。

#### 技能注册表

`SkillRegistryService` 从外部技能根目录加载：

- Agent 注册表；
- 阶段和团队；
- 交接边；
- 工具链画像；
- 漏洞分类；
- Gate Manifest；
- JSON Schema；
- Verifier 清单。

#### 控制面

`ControlPlaneBridgeService` 创建并维护：

- `scope.json`；
- `tool-plan.json`；
- `recon-coverage.json`；
- `run-state.db`；
- 授权、预算、重规划和范围修订；
- 上下文、专项、端到端和 C2 审计入口。

#### Finding 和交付门禁

- `FindingReproductionService` 检查复现材料并生成哈希证据包。
- `FindingQaPolicy` 以复核人、任务所有者快照和复核时间做 fail-closed 判定；普通编辑不能直接批准。
- `GatePolicyService` 评估授权、复现包、Agent 工件、QA、Verifier 和 Shell 证据。
- `VerifierRunnerService` 只允许固定的 Python 验证阶段，不接受任意脚本路径。

#### 模型连续性

`ModelContinuityService` 实现断点、租约、序列、防重放、模型候选链和重启恢复，但不负责调用真实模型提供商。

#### 客户端控制面

客户端从不监听入站端口，只主动执行：

1. HMAC heartbeat；
2. HMAC poll；
3. 验证服务器签发的任务信封；
4. 执行白名单动作；
5. HMAC 回传结果。

### 6. 数据模型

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

### 7. 外部依赖边界

#### pentest-skill

平台不会在代码中硬编码完整 65 Agent 规范，而是在启动时读取外部注册表。发布时必须明确：

- 支持的技能版本；
- 安装方式；
- 完整性校验方式；
- 升级回滚方法。

#### 模型 Worker

模型配置页面和连通性测试不等于存在模型执行器。真正执行必须由外部 Worker 完成，并遵循续跑协议。Worker 不应绕过平台直接把未经证据核验的文本写成 `VERIFIED`。

#### MCP

MCP 服务是外部工具能力，不应默认信任。每个服务应有明确的传输方式、端点、环境变量、能力和绑定 Agent。

### 8. 真实执行判定

| 信号 | 能否证明执行 |
|---|---|
| Agent 状态为 `RUNNING` | 否，仅证明派发状态 |
| 存在模型配置 | 否，仅证明定义存在 |
| 连通性测试成功 | 否，仅证明端点可连接 |
| 工作区存在模板文件 | 否，可能是占位工件 |
| 外部 Worker heartbeat | 只能证明 Worker 回报过进度 |
| 非占位真实工件 + 工具账本 + 证据 | 可以证明限定范围内的执行事实 |
| 完整复现包 + 独立 QA + Verifier | 可以支持正式 Finding 结论 |

### 9. 高可用和恢复边界

当前架构是单后端实例和文件型数据库，适合单机、实验室和受控工作组。多实例部署前需要额外解决：

- H2 文件锁和共享存储；
- 调度器唯一性；
- 分布式租约；
- SSE 会话；
- Shared Store 一致性；
- Secret 管理和 TLS 终止。

不要将单机断点恢复描述为分布式高可用。


## 手册 4：配置参考

根目录 [`.env.example`](.env.example) 是可复制的变量清单，但 Spring Boot 与启动脚本不会自动加载 `.env`；请通过当前 Shell、服务管理器或 Secret Store 注入。


### 1. 环境变量

| 变量 | 建议值/说明 |
|---|---|
| `CANJIAN_PORT` | 后端端口，默认 18080 |
| `CANJIAN_BIND_ADDRESS` | 默认 `127.0.0.1` |
| `CANJIAN_DATA_DIR` | 数据根目录，必须在仓库外或被 Git 忽略 |
| `CANJIAN_DB_PATH` | H2 文件前缀，不带扩展名 |
| `CANJIAN_WORKSPACES_DIR` | 每任务 Shared Store 根目录 |
| `CANJIAN_LOG_FILE` | 后端日志路径 |
| `CANJIAN_SKILL_ROOT` | pentest-skill 根目录，默认仓库内，可外置覆盖 |
| `CANJIAN_PYTHON` | Python 解释器路径或命令 |
| `CANJIAN_H2_CONSOLE` | 应保持 `false` |
| `CANJIAN_JWT_SECRET` | 可由 Secret Store 注入；不得提交 Git |
| `CANJIAN_ADMIN_PASSWORD` | 首次管理员密码；部署后立即轮换 |
| `CANJIAN_TOKEN_TTL_MINUTES` | 登录令牌有效期 |
| `CANJIAN_ALLOW_PRIVATE_PROBES` | 默认 `false`，谨慎控制私网探测 |
| `CANJIAN_FRONTEND_HOST` | 前端监听地址，默认回环 |
| `CANJIAN_FRONTEND_PORT` | 前端端口，默认 5173 |

路径应使用环境变量，不要在源码、README 或发布包中保留开发者用户名、盘符或机器专用目录。

### 2. 评估模式

| 模式 | 输入可见性 | 典型用途 | 额外要求 |
|---|---|---|---|
| `BLACK_BOX` | 外部目标 | 外部暴露面评估 | 低速率、明确范围 |
| `GRAY_BOX` | 测试账户/部分资料 | 常规应用评估 | 记录账户和前置条件 |
| `WHITE_BOX` | 源码/配置 | 数据流和补丁审计 | 代码版本和构建证据 |
| `PURPLE_TEAM` | 攻防双方协作 | 检测和响应有效性 | C2/Shell 仍需单独开启 |
| `CONFIG_REVIEW` | 配置/IAM/基线 | 无主动利用的审查 | 标明只读边界 |
| `RETEST` | 已知 Finding | 修复复核 | 绑定原 Finding 和基线 |
| `AUTHORIZED_RED_TEAM` | 明确目标和授权 | 目标驱动红队验证 | 强制目标、验收和证据门禁 |

### 3. 调度模式

| 模式 | 调度者 | 行为 | 连续性 |
|---|---|---|---|
| `MANUAL` | 操作员 | 逐个 Agent 派发和控制 | 派发时建立断点 |
| `GUIDED_WAVE` | 波次调度器 | 派发就绪 Agent，等待真实结果 | 每个波次派发 Agent 建立断点 |
| `OBJECTIVE_DRIVEN` | 目标规划器 | 关键词/Signals 选域，阶段补位 | 每个派发 Agent 建立断点 |

三种模式都只创建控制状态和连续性断点；实际模型推理仍由外部 Worker 执行。

### 4. 门禁策略

| 规则 | STRICT | BALANCED | CUSTOM 是否可改 |
|---|---:|---:|---:|
| `authorizationScopeRequired` | 是 | 是 | 否 |
| `reproductionPacketRequired` | 是 | 是 | 否 |
| `noRunningAgentsRequired` | 是 | 是 | 否 |
| `objectiveAchievementRequiresPass` | 是 | 是 | 否 |
| `completedAgentEvidenceRequired` | 是 | 是 | 是 |
| `independentQaRequired` | 是 | 是 | 是 |
| `deliveryVerifierRequired` | 是 | 否 | 是 |
| `c2ApprovalRequired` | 是 | 是 | 否 |
| `shellAuthorizationRequired` | 是 | 是 | 否 |

所有评估模式和调度模式在 Agent 完成边界都直接要求真实、非占位工件；DAG 重算也只信任带有效工件的 `COMPLETED`。即使操作员选择自定义策略，也不能把状态切换当成真实产出。

### 5. C2 和 Shell 参数

| 参数 | 作用 |
|---|---|
| `c2InteractiveEnabled` | 开启固定 Canary 交互 |
| `shellInteractiveEnabled` | 开启授权 Shell；必须先启用 C2 |
| `allowedC2Commands` | 仅可从 `PING/HOST_SUMMARY/SLEEP/EXIT` 选择 |
| `c2CallbackLimit` | 任务级累计回调上限 |
| `c2ByteLimit` | 任务级累计请求与响应字节上限 |
| `shellMaxTimeoutSeconds` | 单命令超时，服务端限制范围 |
| `shellMaxOutputBytes` | stdout+stderr 保存上限 |

C2 和 Shell 只适用于 `AUTHORIZED_RED_TEAM` 或 `PURPLE_TEAM`。

C2 ACK 的预算依据 ACK 请求上报的 `callbackDelta`、`requestBytes` 和 `responseBytes`。平台在调用外部队列工具前，先把 `commandId + nonce` 对应的回调数和传输字节预留到 Agent 可写工作区之外的 `${CANJIAN_DATA_DIR}/c2-budget/run-<runId>.jsonl`。相同计数的精确重试复用原预留；计数不一致、累计超限、账本损坏或无法持久化时均 fail closed。通过平台格式检查、但被外部工具判定为错误的 token，以及外部工具的其他失败，都不会退还预留，避免重试风暴绕过预算。

C2 计划和命令账本中的 `token_env_var` 只允许使用 `ASSESSMENT_C2_*` 专用命名空间，不能把瞬态 token 注入 `PATH`、`PYTHONPATH`、`JAVA_TOOL_OPTIONS` 等进程控制变量。

### 6. 模型配置

模型配置字段通常包括：

- 名称和提供商；
- Base URL；
- Model ID；
- API Key；
- Temperature；
- Max Tokens；
- Timeout；
- 角色绑定；
- 是否启用/默认。

API Key 应由 Secret 管理设施提供。页面保存或 `/models` 连通性测试只证明配置和连接，不证明 Agent 已执行。

模型链选择顺序：

1. Agent 单独绑定模型；
2. 任务主模型；
3. 任务备用模型；
4. 平台默认模型；
5. 其他已启用模型。

断联时按模型游标切换。

### 7. MCP 配置

| 字段 | 说明 |
|---|---|
| Code/Name | 稳定标识和显示名称 |
| Transport | HTTP 类或 STDIO |
| Endpoint/Command | 端点或可执行程序 |
| Args | 结构化参数数组 |
| Environment Keys | 所需环境变量名称，不存值 |
| Capabilities | 工具能力列表 |
| Bound Agents | 允许使用该服务的 Agent ID |
| Enabled | 是否启用 |

正式使用前执行安全连通性测试，并确认 SSRF、重定向、命令参数和权限边界。

### 8. 代理配置

支持 HTTP/SOCKS 类代理画像。代理配置应包含：

- 主机、端口和协议；
- 出口区域；
- bypass 列表；
- 凭据引用；
- 是否启用/默认。

不要将真实代理凭据写入任务导出、日志或文档。

### 9. 客户端 Agent

推荐通过仅当前账户可读的 Secret 文件启动：

```bash
python3 client-agent/canjian_security_agent_client.py \
  --server https://manager.example.test \
  --node-id <node-id> \
  --secret-file <path-to-node-secret> \
  --interval 5
```

非回环 HTTP 只允许在隔离 VM 测试中通过显式开关启用。生产环境必须使用 HTTPS。

### 10. 数据库和连接池

H2 使用文件模式并由 JPA 管理 Schema。单机部署可使用当前连接池；不要让多个独立后端实例同时共享普通文件系统上的 H2 文件。

### 11. CORS 和网络

- 默认 Origin 只包含本机前端和后端地址；
- 生产域名应显式配置；
- 不要使用通配符 Origin 搭配凭据；
- TLS 应由可信反向代理或应用网关终止；
- 只开放必要端口。

### 12. 推荐生产基线

```text
CANJIAN_BIND_ADDRESS=127.0.0.1
CANJIAN_H2_CONSOLE=false
CANJIAN_ALLOW_PRIVATE_PROBES=false
```

再通过 TLS 反向代理向授权管理网络提供访问。


## 手册 5：授权渗透评估流程

### 1. 原则

- 先确认书面授权，再执行任何主动动作。
- 先建立事实层，再派发专项 Agent。
- 单变量、最小影响、可回滚。
- 推测、候选、已验证事实和最终结论必须分开。
- 每个 Finding 都要可复验、可脱敏、可清理。
- 任务状态和模型文本不能替代真实证据。

### 2. 总流程图

```mermaid
flowchart TD
    A["账户登录和租户鉴权"] --> B["创建任务：目标、授权编号、范围、预算、模式"]
    B --> C{"目标位于授权范围？"}
    C -- "否" --> X1["拒绝任务"]
    C -- "是" --> D["P0 Commander：初始化工作区、控制面、工具计划和 DAG"]
    D --> E["P1 Recon：资产、DNS、服务、Web、API、认证和业务流"]
    E --> F{"Recon 证据与覆盖完整？"}
    F -- "否" --> E
    F -- "是" --> G["P2 按 Signals 激活专项 Agent"]

    G --> H["最小可复现验证与类型化工件"]
    H --> I{"是否形成可支持 Finding 的真实观察？"}
    I -- "否" --> I1["记录 NO-RESULT / PARTIAL / BLOCKED"]
    I -- "是" --> J["完整复现包 + SHA-256"]

    J --> K{"存在已接受入口且授权允许后续阶段？"}
    K -- "是" --> L["P4-P6 内网、主机、身份和可选高风险支线"]
    K -- "否" --> M["P7 攻击路径建模"]
    L --> M

    M --> N["P7 Chain Validator：最小影响端到端验证"]
    N --> O["P8 VulnQA / 0dayQA / ChainQA"]
    O --> P{"复现、唯一性、影响和清理均通过？"}
    P -- "否" --> H
    P -- "是" --> Q["P9 Reporter：报告、整改、回归和回滚"]
    Q --> R{"最终门禁全部通过？"}
    R -- "否" --> R1["补证据、补 QA、复测或处置数据"]
    R1 --> H
    R -- "是" --> S["ACHIEVED / 交付"]
```

### 3. P0：控制面和授权

Commander 应确认：

- 任务所有者；
- 主目标和授权范围；
- 评估模式和调度模式；
- 最大并发、HTTP RPS 和专项预算；
- 允许的模型、MCP、代理和客户端节点；
- 停止条件、回滚责任和数据保留期限。

平台创建 `scope.json`、工具计划、Agent 指令、Commander 日志和控制面数据库。

### 4. P1：Recon 事实层

Recon 的职责不是直接宣称漏洞，而是建立可引用事实：

- 域名、IP 和所有权；
- 开放服务和协议；
- Web 路径与技术指纹；
- 浏览器端和客户端表面；
- API、参数和 Schema；
- 认证上下文；
- 业务流程；
- 云、供应链和第三方信号。

重要输出包括资产清单、服务清单、Web/API/客户端表面、认证上下文、业务流程、覆盖状态、行动日志和攻击假设。

`attack-hypotheses.jsonl` 只是候选假设，不能作为 Finding 证据。

### 5. P2：专项验证

平台根据 Recon Signals、目标文字和显式选择激活专项 Agent。每个 Agent：

1. 读取上游类型化工件；
2. 检查自己的工具和环境约束；
3. 在授权范围内执行最小动作；
4. 保存正向和反向观察；
5. 写入声明的输出文件；
6. 将候选问题整理成完整复现包；
7. 对发生的状态变化记录清理义务。

特殊环境 Agent，如内核、虚拟化、固件、硬件、ICS、持久化和 C2，必须显式解锁专项门禁并在隔离环境执行。

### 6. P4-P6：入口后的授权验证

仅在已接受的入口 Finding 和明确授权下执行：

- `InternalRecon`：网络上下文、主机和内部服务可达性；
- `LocalPrivEsc`：本地提权候选与影响证明；
- `CredentialAccess`：凭据元数据、使用记录和轮换要求；
- `InternalServiceExploit`：内部服务验证；
- `AD-Domain`：身份和信任图；
- `LateralMovement`：明确授权的横向和多跳路径；
- 可选 Persistence、LOLBIN、C2 和 OpSec 控制有效性验证。

此阶段不是默认自动执行路径。没有专项授权、隔离条件或回滚计划时必须保持锁定。

### 7. P7：攻击路径

#### Chain Modeler

从活动 Finding 和类型化事实构建候选链，明确：

- 每一跳的前置条件；
- 身份、会话和状态如何传递；
- 哪些是事实、哪些是假设；
- 影响边界和停止条件。

#### Chain Validator

以单变量、最小影响方式验证候选链。没有真实端到端证据时，只能保留为未验证路径，不得写成已确认攻击链。

### 8. P8：独立 QA

| QA Agent | 核查范围 |
|---|---|
| VulnQA | 传统漏洞、平台和专项 Finding 的证据完整性与误报 |
| 0dayQA | 唯一性、补丁状态、复现率和已知问题排除 |
| ChainQA | 前置条件、状态连续性、影响证明和清理义务 |

QA 应独立读取证据，不应只复述原 Agent 的摘要。

平台把 Agent 的 QA 产物视为复核输入，而不是可自证通过的结论。最终 `APPROVED` 必须由专用
`POST /api/findings/{id}/qa-review` 接口记录；当前实现仅允许管理员复核，并强制复核账号与
任务所有者账号不同。复核记录保存 reviewer ID、用户名、复核时间、当时的任务所有者和复核意见。
创建接口、普通编辑接口和工作区导入均不能写入 `APPROVED`。标题、严重性/CVSS、描述、影响、
目标、请求、响应、Payload、步骤、预期/实际结果或清理步骤发生变化时，已有批准自动重置为
`PENDING`，必须重新独立复核。

### 9. P9：报告与交付

Reporter 只汇总已通过相应门禁的内容，并将内容分成：

- 已确认问题；
- 修复建议与优先级；
- 需要进一步研究或未完全验证的候选；
- 已执行回滚和仍待处置的数据；
- 修复复测计划。

### 10. Finding 状态和质量

```mermaid
stateDiagram-v2
    [*] --> NEEDS_DETAIL: 材料缺失或含模板
    NEEDS_DETAIL --> RECORDED: 材料完整
    RECORDED --> VERIFIED: 独立 QA APPROVED
    VERIFIED --> RECORDED: 材料或安全主张变化，QA 重置
    RECORDED --> NEEDS_DETAIL: 证据被撤回或不一致
```

质量轴为 `NEEDS_DETAIL / RECORDED / VERIFIED`；独立的业务状态包括 `CONFIRMED / QA_APPROVED / REMEDIATED`。无论业务状态如何，能够进入 Repeater 的记录仍必须满足 `COMPLETE + APPROVED + VERIFIED`。主动发包还要求任务模式为 `AUTHORIZED_RED_TEAM`、`PURPLE_TEAM` 或 `RETEST`；其他模式只可查看历史。

### 11. Repeater 修复复测

Repeater 用于复核已确认问题，不是通用代理：

- 绑定任务所有者；
- 绑定书面授权范围；
- 绑定原问题 scheme/host/port；
- 不跟随重定向；
- 拒绝 hop-by-hop 和代理控制头；
- Header 禁止 CR/LF；
- 状态变更方法逐次确认；
- 响应大小、超时、并发和 RPS 有界；
- 实时凭据只用于当前网络请求并在证据中脱敏。

### 12. 停止条件

出现以下情况应暂停或停止：

- 目标离开授权范围；
- 授权窗口结束；
- 发现非预期生产影响；
- 无法执行约定回滚；
- 凭据或客户数据发生意外暴露；
- 证据与任务状态冲突；
- 工具、模型或节点身份无法验证；
- 预算或速率达到限制。

停止后应保留日志和证据，不应为了“看起来完成”而补造工件或状态。


## 手册 6：65 Agent 协作与交接

### 1. 权威来源

Agent 定义、阶段、依赖、输入、输出和 handoff 来自外部 `pentest-skill/references/_meta/agents-registry.json`。平台启动时由 `SkillRegistryService` 加载；本文是面向操作员的协作摘要，运行时注册表是最终权威。

平台只在前置 Agent 完成并提交真实工件后，把下游 Agent 从 `PENDING` 转为 `READY`。`dependency_mode=all` 要求全部活动依赖完成，`any` 只要求任一活动依赖完成。显式 bypass 只影响调度依赖，不会关闭授权、证据和最终交付门禁。

### 2. 总协作图

```mermaid
flowchart LR
    C["#1 Commander"] --> R["#2 Recon"]
    R --> WEB["#3-12 Web / API / 协议"]
    R --> ZERO["#13-18 Zero-day"]
    R --> CLOUD["#25-28 Cloud"]
    R --> MOBILE["#29-31,#65 Mobile"]
    R --> WEB3["#32-34 Web3"]
    R --> AI["#35-39 AI Security"]
    R --> PROTO["#40 Protocol"]
    R --> SUPPLY["#45-47 Supply Chain"]
    R --> LOW["#48-58 Kernel / Firmware / ICS"]
    WEB --> F["类型化 Finding 与工件"]
    ZERO --> F
    CLOUD --> F
    MOBILE --> F
    WEB3 --> F
    AI --> F
    PROTO --> F
    SUPPLY --> F
    LOW --> F
    F --> IR["#61 InternalRecon"]
    IR --> HOST["#62-64 Host / Credential / Internal Service"]
    IR --> ID["#41,#43 Identity / Lateral"]
    IR --> HR["#42,#44,#59,#60 可选高风险支线"]
    F --> CM["#19 ChainModeler"]
    HOST --> CM
    ID --> CM
    HR --> CM
    CM --> CV["#20 ChainValidator"]
    F --> VQA["#21 VulnQA"]
    ZERO --> ZQA["#22 0dayQA"]
    CV --> CQA["#23 ChainQA"]
    VQA --> CQA
    ZQA --> CQA
    VQA --> REP["#24 Reporter"]
    ZQA --> REP
    CQA --> REP
```

### 3. 阶段

| 阶段 | Agent | 作用 |
|---|---|---|
| P0_CONTROL | 1 | 授权、范围、工具、预算和控制面 |
| P1_RECON | 2 | 资产与攻击面事实层 |
| P2_SPECIALIST_VALIDATION | 3–18、25–40、45–58、65 | 专项目标验证 |
| P4_FOOTHOLD_RECON | 61 | 已接受入口后的内部事实层 |
| P5_HOST_PATHS | 62–64 | 主机、凭据和内部服务 |
| P6_IDENTITY_PATHS | 41、43 | 身份和横向路径 |
| P6_OPTIONAL_HIGH_RISK | 42、44、59、60 | 需专项授权的高风险控制验证 |
| P7_PATH_MODEL | 19 | 攻击路径建模 |
| P7_PATH_VALIDATE | 20 | 攻击路径实测 |
| P8_QA | 21、22 | 漏洞与 0day QA |
| P8_CHAIN_QA | 23 | 攻击链 QA |
| P9_REPORT | 24 | 报告和交付 |

### 4. 每个 Agent 的职责与主要交接

#### 总控、Web、Zero-day、攻击链和 QA

| ID | Agent | 职责 | 主要上游 | 主要下游 |
|---:|---|---|---|---|
| 1 | `Commander` | 任务编排、范围、预算和工作区初始化 | 操作员 | 2 |
| 2 | `Recon` | 资产、服务、Web、API、认证和业务流测绘 | 1 | 所有按信号激活的专项 Agent |
| 3 | `Injection` | 注入、路径、命令、SSRF、XXE、NoSQL 等验证 | 2 | 18、19、21、61 |
| 4 | `3A-AuthAccess` | 认证、授权、会话和越权 | 2 | 18、19、21、61 |
| 5 | `3B-BusinessUpload` | 业务逻辑、上传和竞争条件 | 2 | 15、18、19、21、61 |
| 6 | `3C-Frontend` | XSS、CSRF、DOM 和客户端边界 | 2 | 18、19、21、33 |
| 7 | `4A-Deserialization` | 多语言反序列化与 Gadget 候选 | 2 | 16、18、19、21、39、61 |
| 8 | `4B-AuthProtocol` | OAuth、OIDC、JWT 和协议认证 | 2 | 18、19、21、61 |
| 9 | `4C-HTTPLayer` | 缓存、Host、请求走私和 HTTP 差异 | 2 | 18、19、21、61 |
| 10 | `4D-1-InfoAPI` | 信息暴露、API、开放重定向和组件风险 | 2 | 18、19、21 |
| 11 | `4D-2-TemplateAdv` | 模板、表达式和高级注入 | 2 | 18、19、21、61 |
| 12 | `CVE-CWE-CAPEC` | 已知漏洞情报、映射和版本核验 | 2 | 17、18、19、21、61 |
| 13 | `7A-Fuzz` | Fuzzing 与异常输入探索 | 2 | 19、22、61 |
| 14 | `7B-Whitebox` | 白盒 Source-to-Sink 跟踪 | 2 | 16、19、22、61 |
| 15 | `7C-Business` | 深层业务逻辑变种 | 2、5 | 19、22、61 |
| 16 | `7D-Gadget` | 自研反序列化 Gadget | 7、14 | 19、22、61 |
| 17 | `7E-PatchDiff` | 补丁差异和未公开变种 | 12 | 19、22、61 |
| 18 | `7F-CWEVariant` | 从既有 Finding 推导同根变种 | 3–12 | 19、22、61 |
| 19 | `19A-ChainModeler` | 基于活动 Finding 构建候选路径 | 所有活动 Finding Agent | 20 |
| 20 | `19B-ChainValidator` | 最小影响端到端验证候选链 | 19 | 23 |
| 21 | `9A-VulnQA` | 传统和专项 Finding 的证据与误报复核 | 活动传统 Finding Agent | 23、24 |
| 22 | `9B-0dayQA` | 0day 唯一性和复现率复核 | 13–18 | 23、24 |
| 23 | `9C-ChainQA` | 链前置条件、连续性、影响和清理复核 | 20、21、22 | 24 |
| 24 | `Reporter` | 报告、整改、回归和索引 | 21、22、23 | 最终交付 |

#### 云原生、移动端、Web3、AI 和协议

| ID | Agent | 职责 | 主要上游 | 主要下游 |
|---:|---|---|---|---|
| 25 | `CloudIAM` | 云元数据、IAM 和临时凭据边界 | 2 | 19、21、61 |
| 26 | `ContainerEscape` | Docker/runc/containerd 隔离验证 | 2 | 19、21、47、61 |
| 27 | `Kubernetes` | API Server、Kubelet 和 RBAC | 2 | 19、21、61 |
| 28 | `Serverless` | Function、API Gateway 和事件边界 | 2 | 19、21、61 |
| 29 | `Android` | APK、组件、存储和签名分析 | 2 | 19、21、31 |
| 30 | `iOS` | IPA、Entitlement、Keychain 和运行时边界 | 2 | 19、21、31 |
| 31 | `MobileBackend` | 移动 API 加密参数与签名逆向闭环 | 29、30 | 19、21、61 |
| 32 | `SmartContract` | Solidity 和合约状态安全 | 2 | 19、21、33、34 |
| 33 | `DAppFrontend` | DApp、钱包交互和前端信任边界 | 6、32 | 19、21 |
| 34 | `Bridge` | 跨链消息和桥接状态验证 | 32 | 19、21 |
| 35 | `PromptOutput` | Prompt/Output 注入和上下文边界 | 2 | 19、21、36–39 |
| 36 | `ToolCalling` | Tool/Function Calling 参数和授权 | 35 | 19、21、61 |
| 37 | `RAGEmbedding` | RAG、向量库和知识污染 | 35 | 19、21 |
| 38 | `MCPProtocol` | MCP/Agent 协议和资源边界 | 35 | 19、21、61 |
| 39 | `ModelSupply` | 模型文件、序列化和供应链 | 7、35 | 19、21、61 |
| 40 | `Protocol` | TLS、QUIC、HTTP/3 和 WebRTC | 2 | 19、21、61 |
| 65 | `MiniProgram` | 小程序包、隐藏接口、登录/支付态和后端 API | 2 | 19、21 |

#### 内网、身份、供应链、底层、工控和 C2

| ID | Agent | 职责 | 主要上游 | 主要下游 |
|---:|---|---|---|---|
| 41 | `AD-Domain` | AD/云身份枚举、权限图和攻击路径 | 61 | 19、21、43 |
| 42 | `Persistence` | 仅批准 Canary 的持久化控制验证 | 61 | 19、21 |
| 43 | `LateralMovement` | 授权横向和多跳路径 | 61、63 | 19、21、59 |
| 44 | `LivingOffTheLand` | LOLBIN/EDR 控制有效性，不做规避隐藏 | 61 | 19、21 |
| 45 | `PkgRegistry-Poison` | 包注册表与依赖混淆模拟 | 2 | 19、21 |
| 46 | `CICD-Attack` | CI/CD 触发器、脚本和 Runner 信任边界 | 2 | 19、21、61 |
| 47 | `ContainerBuild-Poison` | OCI 镜像和构建链 | 26 | 19、21、61 |
| 48 | `LinuxKernel` | Linux 内核隔离复现 | 2 | 19、21 |
| 49 | `WindowsKernel` | Windows 内核隔离复现 | 2 | 19、21 |
| 50 | `Hypervisor-Escape` | 虚拟化设备和逃逸候选的隔离复现 | 2 | 19、21 |
| 51 | `CPU-SideChannel` | CPU 侧信道和缓解有效性 | 2 | 19、21 |
| 52 | `UEFI-BIOS` | UEFI、SMM、Boot Guard 和 Secure Boot | 2 | 19、21 |
| 53 | `BMC-IPMI` | BMC、IPMI 和 Redfish | 2 | 19、21 |
| 54 | `IoT-Embedded` | 固件提取、仿真和组件分析 | 2 | 19、21、55 |
| 55 | `HW-Interface` | JTAG、SWD、UART 等物理接口隔离测试 | 54 | 19、21 |
| 56 | `ICS-Protocol` | Modbus、DNP3、S7、OPC-UA 等协议 | 2 | 19、21、57、58 |
| 57 | `PLC-HMI` | PLC/HMI 隔离验证 | 56 | 19、21 |
| 58 | `SIS-Safety` | 安全仪表系统，只检测不利用 | 56 | 19、21 |
| 59 | `C2-Implant` | 固定安全指令集、哈希绑定的 C2 Canary | 61、43 | 19、21、60 |
| 60 | `OpSec-Attribution` | 基础设施归属、第三方暴露和遥测完整性 | 59 | 19、21 |
| 61 | `InternalRecon` | 入口后的网络上下文、可达性和内部资产 | 活动入口 Finding Agent | 19、21、41–44、59、62–64 |
| 62 | `LocalPrivEsc` | Linux/Windows 本地提权候选 | 61 | 19、21、59 |
| 63 | `CredentialAccess` | 凭据元数据、使用、轮换和清理 | 61 | 19、21、41、43、64 |
| 64 | `InternalServiceExploit` | DB、缓存、共享和中间件验证 | 61 | 19、21、Recon 重规划 |

### 5. 工件交接

交接不是一段自然语言摘要，而是路径明确、Schema 可验证的工件集合：

```text
Recon 资产事实
  -> 专项 Agent Finding 索引与验证工件
  -> Chain Modeler 候选路径
  -> Chain Validator 端到端影响证明
  -> QA 决策 JSON
  -> Reporter 报告索引
```

下游 Agent 应：

1. 从断点中的 `inputFiles` 读取实际文件；
2. 验证文件存在、Schema 和 SHA-256；
3. 区分 observation、hypothesis、candidate 和 verified finding；
4. 不把上游摘要当成完整证据；
5. 对内容冲突发起重规划或退回，而不是自行覆盖。

### 6. 激活与安全锁

- 非条件 Agent 可按模式默认激活；
- 条件 Agent 根据 Recon Signals 激活；
- 操作员可显式选择 Agent；
- `SAFETY-CRITICAL`、隔离 VM、物理实验室或需专项授权的 Agent 默认锁定；
- 解锁必须记录书面授权和隔离环境确认；
- 激活不等于执行；执行不等于完成；完成不等于 QA 通过。

### 7. 并发和阶段屏障

目标驱动模式按阶段补充空闲并发槽位。当前阶段仍有运行、暂停、阻断或缺工件 Agent 时，后续 QA/报告阶段不会越级派发。

目标文字匹配只覆盖已实现的专业域规则；它不是通用的 LLM 自主规划。未被规则匹配的专项 Agent 需要操作员显式选择。

### 8. 交付验证

要证明 Agent 协作真实发生，至少需要：

- 上游输出文件存在且非占位；
- 下游 inputFiles 引用正确；
- 工件 Schema 和 SHA-256 可验证；
- 执行轨迹记录派发、接管、完成或退回；
- QA 决策引用具体证据；
- Reporter 只收录已通过门禁的内容。


## 手册 7：模型连续性与事实约束

### 1. 能力边界

平台实现的是**模型执行控制协议**，包括断点、租约、序列、账本、恢复和完整性校验。本仓库不内置调用真实模型提供商的 Worker。

因此：

- 模型配置存在，不等于模型已经调用；
- Agent 为 `RUNNING`，不等于模型正在推理；
- 断点存在，只证明平台保存了可续跑状态；
- 真实执行必须由外部 Worker 请求模型或工具并回传进度；
- 正式 Finding 必须经过真实工件、复现包、QA 和 Verifier。

### 2. 断点内容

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

### 3. 租约和防重放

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

### 4. 上下文合并规则

#### 已完成步骤

`completedSteps` 使用单调集合合并，只增不减。`pendingSteps` 自动删除已经完成的项。

#### 对话账本

同一个 `messageId` 不能绑定不同 role 或 content；发现冲突时拒绝覆盖。

#### 工具调用账本

- 同一个 `callId` 必须保持相同 toolName 和 argumentsSha256；
- 终态工具调用不能回退或改写；
- `sideEffectCommitted=true` 一旦出现不能恢复为 false；
- 已提交副作用的 callId 被加入 `doNotRepeatToolCallIds`。

#### 工件清单

同一 `artifactId` 的 path、SHA-256 和大小不可变化。内容变化必须创建新 artifactId。

这些规则防止备用模型或迟到 Worker 覆盖已经确认的历史。

### 5. 连续性时序图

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

### 6. 自动恢复状态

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

### 7. 外部 Worker 最小契约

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

### 8. 幻觉抑制图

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

### 9. 事实约束层

#### 编排事实

Agent 依赖、阶段、输入和输出来自版本化注册表，而不是由模型临时编造。

#### 工件事实

完成门禁检查声明的输出文件是否存在、是否具有最小有效内容、是否仍为占位模板。

#### Finding 事实

复现服务要求 Payload、前置条件、步骤、请求、响应、预期、实测和清理步骤，并拒绝模板和疑似明文凭据。

#### QA 事实

`VERIFIED` 只能由材料完整和独立 QA `APPROVED` 联合产生。

#### 机械事实

独立 pentest-skill Verifier 检查 Schema、上下文忠实度、端到端验证、回滚、凭据暴露和交付一致性。

### 10. 尚不能自动解决的问题

- 平台没有内置通用语义真值模型；
- 外部 Worker 可以回传错误摘要，因此仍要核对工具账本和工件；
- QA 的独立性依赖实际部署的角色、模型和操作流程；
- Verifier 只能检查其规则覆盖的结构和一致性；
- 未执行端到端模型适配器测试时，不能把连续性 API 视为真实推理已续跑。

### 11. 发布验收

三种调度模式应在发布测试中逐一验证：

```text
MANUAL          -> 派发 -> 断点 -> heartbeat -> disconnect -> recover
GUIDED_WAVE     -> 波次派发 -> 每 Agent 断点 -> 重启恢复
OBJECTIVE_DRIVEN-> 自动派发 -> 每 Agent 断点 -> 工件门禁 -> 下一阶段
```

最终以发布构建的真实端到端测试为准，不能仅根据方法存在或状态字段判断通过。


## 手册 8：安全模型

### 1. 信任边界

平台区分以下主体：

- 管理员；
- 普通任务所有者；
- 浏览器前端；
- Spring Boot 管理面；
- H2 和 Shared Store；
- 仓库内独立 pentest-skill（可外置覆盖）；
- 外部模型 Worker/提供商；
- MCP 工具服务；
- 客户端 Agent 节点；
- 书面授权目标。

外部技能、模型输出、MCP 返回、客户端结果、上传文件和任务工件都属于不可信输入，必须通过边界检查和证据门禁。

### 2. 身份认证

- 业务 API 默认要求登录；
- 管理员与普通用户分权；
- 任务、Finding、Agent、工作区、SSE 和 Repeater 按任务所有者隔离；
- 登录失败达到限制后锁定；
- 退出登录后令牌进入吊销状态；
- 初始管理员密码应由环境变量提供，或使用随机生成的 bootstrap 文件；
- 不应公开算法、密钥位置或可预测默认密码。

安全性不依赖隐藏算法名称，而依赖服务端身份校验、最小权限、密钥强度、令牌吊销和对象所有权检查。

### 3. 授权模型

#### 用户授权

普通用户只能访问自己的任务；管理员可以执行平台治理。所有通过路径参数访问的任务资源都必须重新验证所有权，而不是依赖前端隐藏按钮。

#### 任务授权

授权红队模式要求：

- 书面授权确认；
- 可审计授权编号；
- 明确授权范围；
- 主目标位于范围内；
- 最终目标和验收标准；
- 专项 Agent 的隔离环境确认。

#### 动作授权

高影响动作还要经过：

- 门禁策略；
- 预算和速率；
- 节点绑定；
- 单次操作理由；
- 状态变更确认；
- 工件和回滚要求。

### 4. 安全控制图

```mermaid
flowchart LR
    Request["用户或 Worker 请求"] --> Identity{"身份认证"}
    Identity -- "失败" --> Deny["401/403/拒绝"]
    Identity -- "通过" --> Owner{"角色与任务所有权"}
    Owner -- "失败" --> Deny
    Owner -- "通过" --> Scope{"授权范围与模式"}
    Scope -- "失败" --> Deny
    Scope -- "通过" --> Gate{"动作门禁、预算和确认"}
    Gate -- "失败" --> Deny
    Gate -- "通过" --> Execute["受控执行"]
    Execute --> Evidence["脱敏证据、审计日志和 SHA-256"]
    Evidence --> QA["独立 QA / Verifier"]
    QA --> Delivery{"允许交付？"}
```

### 5. MCP 和代理安全

MCP 配置可能使用 HTTP 或本地 STDIO。应限制：

- URL scheme、主机和端口；
- 重定向；
- 私有地址和元数据地址；
- STDIO 命令和参数中的 shell 元字符；
- 环境变量只允许键名，不在页面回显秘密值；
- 每个 MCP 只绑定需要其能力的 Agent。

代理凭据属于敏感配置，不应出现在日志、任务摘要、前端导出或 Git 仓库。

### 6. Repeater 安全边界

Repeater 只允许已验证 Finding：

- 任务模式必须为 `AUTHORIZED_RED_TEAM`、`PURPLE_TEAM` 或 `RETEST`；
- 严格同源；
- 仍在 authorizedScope；
- 不跟随 3xx；
- 禁止 URL userinfo 和 fragment；
- 禁止 Host、Content-Length、Connection、Transfer-Encoding 和 Proxy-* 等托管 Header；
- Header 名和值拒绝控制字符和 CR/LF；
- 方法覆盖同样按状态变更动作处理；
- 请求、响应、超时和并发有界；
- Authorization、Cookie、API Key 等在持久化证据中脱敏。

### 7. 客户端 Agent 防反控

客户端设计为纯出站拉取，不开放监听端口，也不保存管理员 JWT。

#### 请求签名

每个节点使用独立 HMAC Secret，请求签名绑定：

- HTTP 方法；
- API 路径；
- 时间戳；
- Nonce；
- 请求体 SHA-256。

#### 任务信封

服务端任务签名绑定：

- nodeId；
- taskId；
- actionType；
- 签发和过期时间；
- envelopeNonce；
- paramsJson SHA-256。

客户端先验证信封，再把 taskId 和 Nonce 写入持久化防重放日志。日志不能安全写入时 fail closed。

#### 动作白名单

```text
HEALTH_CHECK
TOOL_INVENTORY
WORKSPACE_SYNC_CHECK
AUTHORIZED_DIAGNOSTIC
AUTHORIZED_SHELL
```

通用的 `EXEC_SHELL`、`SHELL_EXEC` 等动作不被接受。

#### 授权 Shell

授权 Shell 还验证：

- 评估模式只能是授权红队或紫队；
- 当前任务授权编号和范围完整；
- 单条命令已确认；
- 命令和 stdin SHA-256；
- Shell 类型；
- 工作目录；
- 超时和输出上限。

客户端被攻陷后，其节点 Secret 只应能影响该节点，不能访问管理员 API或伪造其他节点。若管理平台和节点密钥存储同时被攻陷，客户端无法单独消除该风险。

### 8. C2 Canary

固定 Canary 队列不是通用 C2 框架，只允许低风险指令：

```text
PING / HOST_SUMMARY / SLEEP / EXIT
```

启用条件：

- `AUTHORIZED_RED_TEAM` 或 `PURPLE_TEAM`；
- `c2InteractiveEnabled=true`；
- 任务级审批和固定命令白名单；
- 回调次数和传输字节采用任务级累计预算；
- ACK、Cancel、STOP 和证据导出。

平台依据 ACK 请求上报的 `callbackDelta`、`requestBytes` 和 `responseBytes`，在执行外部 ACK 工具前将 `commandId + nonce` 的预算预留写入 Agent 可写工作区之外的 `${CANJIAN_DATA_DIR}/c2-budget/run-<runId>.jsonl`。精确重试不会重复扣减；超限、计数漂移、账本损坏或写入失败均 fail closed。通过平台格式检查、但被外部工具判定为错误的 token，以及外部工具的其他失败，都不会退还预留。

计划和命令账本里的 `token_env_var` 必须属于 `ASSESSMENT_C2_*` 专用命名空间，不能指向 `PATH`、`PYTHONPATH`、`JAVA_TOOL_OPTIONS` 等进程控制变量。

### 9. 模型和幻觉安全

- 外部 Worker 不能用旧租约覆盖新断点；
- 工具参数以 SHA-256 绑定；
- 已提交副作用不能重复；
- 工件 ID 不可静默改写；
- Finding 必须有请求和响应证据；
- `VERIFIED` 需要独立 QA；
- QA 通过只接受专用复核接口生成的审计事实；复核人必须与任务所有者为不同账号；
- 创建、普通编辑和工作区导入不能夹带 `APPROVED`，安全主张或复现材料变化会自动撤销旧批准；
- 交付门禁会从任务工作区重新读取复现证据，拒绝越界路径、符号链接、空文件和超过 16 MiB 的文件，并实时比对已记录的 SHA-256；
- 最终交付需要机械门禁。

详情见 [模型连续性与事实约束](docs/MODEL_CONTINUITY_AND_GROUNDING.md)。

### 10. Secret 管理

以下内容不得提交 Git：

- 管理员 bootstrap 文件；
- JWT Secret；
- H2 数据库；
- 模型 API Key；
- 代理用户名和密码；
- 节点 HMAC Secret；
- Authorization/Cookie；
- 客户任务工作区和原始证据；
- 日志和抓包文件。

生产部署建议使用操作系统 Secret Store、Vault 或容器 Secret，而不是明文环境文件。

### 11. 网络部署

- 默认使用回环监听；
- 跨主机访问必须使用 TLS；
- 前端和后端只允许明确 Origin；
- 管理面不应暴露至公网；
- 客户端 Agent 只允许访问明确的管理端地址；
- 使用防火墙限制后端、模型、MCP 和数据库流量；
- 不启用 H2 Console 或不必要的管理端点。

### 12. 审计要求

重要操作应记录：

- 操作主体；
- 时间；
- 任务和节点；
- 变更前后状态；
- 操作理由；
- 证据路径和 SHA-256；
- 失败原因；
- 清理和回滚结果。


## 手册 9：数据生命周期

### 1. 数据分类

| 类别 | 示例 | 敏感级别 |
|---|---|---|
| 身份数据 | 用户名、密码哈希、登录吊销状态 | 高 |
| 平台秘密 | JWT Secret、模型 API Key、代理凭据、节点 HMAC Secret | 最高 |
| 任务元数据 | 目标、授权编号、范围、Agent 状态 | 高 |
| 安全证据 | 请求、响应、Payload、Shell 输出、截图 | 高/可能含客户数据 |
| 模型上下文 | 对话、工具账本、部分输出、工件清单 | 高 |
| 审计数据 | 操作日志、Verifier 结果、SHA-256 | 中高 |
| 构建数据 | node_modules、build、dist、缓存 | 可再生 |
| 测试数据 | 单元测试临时目录和测试报告 | 不应混入正式运行数据 |

### 2. 存储布局

推荐：

```text
<data-root>/
├─ db/                 # H2 数据库
├─ logs/               # 后端和前端日志
├─ c2-budget/          # 平台级 C2 fail-closed 预算账本
├─ workspaces/         # 每任务 Shared Store
│  └─ <run-code>/
│     ├─ scope.json
│     ├─ run-state.db
│     ├─ commander-log.md
│     ├─ governance/
│     ├─ continuity/checkpoints/
│     └─ evidence/
└─ admin-secrets/      # 首次安装秘密
```

源码目录和数据目录应分离。Git 只保存源码、配置模板和文档。

### 3. 创建

任务创建时：

1. H2 保存任务和所有者；
2. 创建独立工作区；
3. 写入 scope、工具计划和 Recon 草案；
4. 初始化 `run-state.db`；
5. 初始化 Agent DAG；
6. 创建门禁策略和审计记录。

任何一步失败都应报告实际状态，不能把只创建了数据库行的任务描述为控制面完全就绪。

### 4. 运行期间

- Agent 工件写入任务工作区；
- Finding 证据写入 `evidence/findings`；
- Repeater 证据写入 `evidence/payload-replay`；
- Shell 证据写入 `evidence/c2-shell`；
- C2 依据 ACK 上报计数预留累计回调/字节预算，并写入 Agent 可写工作区之外的 `${CANJIAN_DATA_DIR}/c2-budget/run-<runId>.jsonl`；通过格式检查但被外部工具拒绝的 token 或其他外部工具失败仍消耗预留，这是 fail-closed 设计；
- 连续性断点写入数据库和原子 JSON；
- 重要策略修改追加审计 JSONL；
- 敏感 Header 和令牌在持久化前脱敏。

实时凭据可用于当前授权请求，但不得原样保存到页面历史、数据库或证据文件。

### 5. 重启连续性

要保证重启后可继续使用，必须同时保留：

- H2 数据库全部文件；
- Shared Store 全目录；
- 平台级 `c2-budget` 预算账本；
- 日志和审计记录；
- pentest-skill 的兼容版本及其知识/Verifier 文件；
- 运行时 Secret 或其安全恢复机制。

只有数据库没有工作区时，Agent 工件、证据和断点文件会缺失；只有工作区没有数据库时，用户、所有权和控制状态会缺失；缺少 `c2-budget` 时已预留的累计额度也会丢失，不能把这种恢复结果当成可继续执行的原状态。

### 6. 备份

推荐在正常停止写入后备份：

```text
<data-root>/db
<data-root>/c2-budget
<data-root>/workspaces
<data-root>/logs
必要的 Secret 引用和部署配置
```

备份清单应记录：

- 备份时间；
- 平台版本；
- pentest-skill 版本；
- 文件数量和总大小；
- SHA-256 清单；
- 恢复测试结果；
- 加密和访问控制。

不要把备份放进 Git 仓库。

### 7. 恢复测试

在隔离环境执行：

1. 复制备份到新的数据目录；
2. 使用相同或兼容的软件版本启动；
3. 验证用户登录；
4. 验证任务所有权；
5. 验证工作区文件；
6. 验证 Finding SHA-256；
7. 验证模型断点完整性；
8. 验证旧租约不能提交；
9. 验证 Agent 节点历史和证据；
10. 不向真实目标发送请求。

### 8. 数据处置

任务结束时先确定客户要求：

- 保留；
- 导出后删除；
- 脱敏归档；
- 法规或合同规定的保留期限。

处置顺序：

1. 停止任务和客户端交互；
2. 导出交付文件；
3. 运行凭据暴露和回滚审计；
4. 记录待删除路径和记录 ID；
5. 获得授权后删除；
6. 验证数据库、工作区、日志和备份副本；
7. 保存不含客户内容的处置证明。

不要在未确认范围时执行通配符或递归删除。

### 9. 测试数据隔离

发布仓库不应包含：

- 演示 H2 数据库；
- 历史任务工作区；
- 测试用户；
- 测试节点 Secret；
- 浏览器截图和临时抓包；
- 测试证据目录；
- 本地缓存和构建目录。

单元测试应使用临时目录或独立测试数据源，并在测试结束后清理。生产初始化代码不包含自动演示任务种子；部署方也不应向生产数据目录注入 Demo fixtures。

发布前可在源码树外创建临时目录并执行空库验收：

```bash
python scripts/qa_clean_bootstrap.py \
--skill-root <workspace>/canjian-multi-agent-security-platform/pentest-skill \
  --qa-dir <outside-repository>/clean-bootstrap
```

通过标准是 `runCount=0`、`workspaceFileCount=0`、`demoDataAbsent=true`；生成的数据库、随机管理员凭据和日志只保存在 `--qa-dir`。

### 10. Git 忽略建议

至少忽略：

```gitignore
data/
.backups/
test-evidence/
.gradle/
.npm-cache/
.tmp/
backend/build/
frontend/node_modules/
frontend/dist/
client-agent/__pycache__/
*.log
*.mv.db
*.trace.db
*.pid
*.secret
*.key
.env
.env.*
```

还应在提交前执行秘密扫描和大文件清单检查。

### 11. 最小数据原则

- 只收集支持授权目标所需的数据；
- 请求和响应尽早脱敏；
- 不把可重用 token 写入上下文摘要；
- 不保存无关主机、用户或目录信息；
- Repeater 响应设置有界上限；
- Shell 输出设置有界上限；
- 模型和 Verifier 日志设置有界上限；
- 到期数据按合同处置。


## 公开版本复验清单

当前发布候选已完成以下可复验检查：

| 检查项 | 当前结果 | 判定依据 |
|---|---|---|
| 后端回归 | 通过 | 14 个测试套件、74 个测试，failure/error/skipped 均为 0 |
| 前端依赖与构建 | 通过 | `npm ci`、`vue-tsc`、Vite 生产构建通过，依赖漏洞为 0 |
| 客户端 Agent | 通过 | Python 客户端回归测试 8/8 通过 |
| Python 工具链 | 通过 | 全部 Python 文件可编译；账户与 QA 工具缺少确认或显式账号时失败关闭且不产生输出 |
| 仓库数据清理 | 通过 | 不跟踪运行数据库、日志、任务工作区、历史 Finding、测试证据、构建产物或凭据输出 |
| 固定测试夹具清理 | 通过 | 生产账户工具全部参数化；QA 用户每次随机生成或由操作者显式提供，不携带固定测试账号 |
| Secret 与本机路径扫描 | 通过 | 私钥、GitHub/AWS/OpenAI Token、JWT 字面量和开发者绝对路径命中 0 |
| 首页文档 | 通过 | 严格 UTF-8、10 张 Mermaid、65 Agent 编号完整、围栏和相对链接完整 |

每次正式发布仍必须从公开远程执行匿名全新克隆，并重新核对提交 SHA、跟踪文件清单、构建测试和 Secret 扫描；部署了外部 Worker、MCP、客户端节点或 VM 时，还必须在对应真实部署环境单独验收。

### 不应被误解为已完成的事项

- 仓库不内置真实 LLM Worker，因此不能只根据连续性 API 存在就声称真实模型推理已续跑。
- Kali、麒麟等最终 VM 的资源、网络和工具链需在真实部署环境单独验收。
- 目标文字和 Signals 的规则匹配不是通用 LLM 自主规划。
- Verifier 只能检查已覆盖的结构和一致性，不能替代独立 QA 和人工判断。
