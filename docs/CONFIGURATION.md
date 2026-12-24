# 配置参考

根目录 [`.env.example`](../.env.example) 是可复制的变量清单，但 Spring Boot 与启动脚本不会自动加载 `.env`；请通过当前 Shell、服务管理器或 Secret Store 注入。

[返回项目主页](../README.md) · [快速开始](QUICKSTART.md) · [安全模型](SECURITY_MODEL.md)

## 1. 环境变量

`CANJIAN_*` 是正式前缀。原部署使用的 `DUOAGENT_*` 在本次改名版本中仍作为低优先级兼容输入：两者同时存在时以 `CANJIAN_*` 为准。兼容入口用于无损升级，不建议新部署继续使用旧前缀。

| 变量 | 建议值/说明 |
|---|---|
| `CANJIAN_PORT` | 后端端口，默认 18080 |
| `CANJIAN_BIND_ADDRESS` | 默认 `127.0.0.1` |
| `CANJIAN_DATA_DIR` | 数据根目录，必须在仓库外或被 Git 忽略 |
| `CANJIAN_DB_PATH` | H2 文件前缀，不带扩展名 |
| `CANJIAN_WORKSPACES_DIR` | 每任务 Shared Store 根目录 |
| `CANJIAN_LOG_FILE` | 后端日志路径 |
| `CANJIAN_SKILL_ROOT` | pentest-skill 根目录；默认仓库内，亦可外置覆盖 |
| `CANJIAN_PYTHON` | Python 解释器路径或命令 |
| `CANJIAN_H2_CONSOLE` | 应保持 `false` |
| `CANJIAN_JWT_SECRET` | 可由 Secret Store 注入；不得提交 Git |
| `CANJIAN_ADMIN_PASSWORD` | 首次管理员密码；部署后立即轮换 |
| `CANJIAN_TOKEN_TTL_MINUTES` | 登录令牌有效期 |
| `CANJIAN_ALLOW_PRIVATE_PROBES` | 默认 `false`，谨慎控制私网探测 |
| `CANJIAN_FRONTEND_HOST` | 前端监听地址，默认回环 |
| `CANJIAN_FRONTEND_PORT` | 前端端口，默认 5173 |

路径应使用环境变量，不要在源码、README 或发布包中保留开发者用户名、盘符或机器专用目录。

Windows 启动器对其显式管理的变量（端口、监听地址、技能目录与 Python 路径）按「当前进程 → 用户级 → 机器级」读取，每一级内部优先 `CANJIAN_*`、其次旧版 `DUOAGENT_*`；其他后端环境变量仍由进程正常继承。这样从已经打开的 PowerShell 重启时，也不会因为未继承新保存的用户级 `CANJIAN_SKILL_ROOT` 而退回空技能目录。前端 Vite 的 `/api` 代理端口会跟随 `CANJIAN_PORT`；若端口被其他程序占用，启动器会检查 HTTP 平台身份而不是把占用误报为启动成功。

## 2. 评估模式

| 模式 | 输入可见性 | 典型用途 | 额外要求 |
|---|---|---|---|
| `BLACK_BOX` | 外部目标 | 外部暴露面评估 | 低速率、明确范围 |
| `GRAY_BOX` | 测试账户/部分资料 | 常规应用评估 | 记录账户和前置条件 |
| `WHITE_BOX` | 源码/配置 | 数据流和补丁审计 | 代码版本和构建证据 |
| `PURPLE_TEAM` | 攻防双方协作 | 检测和响应有效性 | C2/Shell 仍需单独开启 |
| `CONFIG_REVIEW` | 配置/IAM/基线 | 无主动利用的审查 | 标明只读边界 |
| `RETEST` | 已知 Finding | 修复复核 | 绑定原 Finding 和基线 |
| `AUTHORIZED_RED_TEAM` | 明确目标和授权 | 目标驱动红队验证 | 强制目标、验收和证据门禁 |

## 3. 调度模式

| 模式 | 调度者 | 行为 | 连续性 |
|---|---|---|---|
| `MANUAL` | 操作员 | 逐个 Agent 派发和控制 | 派发时建立断点 |
| `GUIDED_WAVE` | 波次调度器 | 派发就绪 Agent，等待真实结果 | 每个波次派发 Agent 建立断点 |
| `OBJECTIVE_DRIVEN` | 目标规划器 | 关键词/Signals 选域，阶段补位 | 每个派发 Agent 建立断点 |

三种模式都只创建控制状态和连续性断点；实际模型推理仍由外部 Worker 执行。

## 4. 门禁策略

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

## 5. C2 和 Shell 参数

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

## 6. 模型配置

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

## 7. MCP 配置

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

## 8. 代理配置

支持 HTTP/SOCKS 类代理画像。代理配置应包含：

- 主机、端口和协议；
- 出口区域；
- bypass 列表；
- 凭据引用；
- 是否启用/默认。

不要将真实代理凭据写入任务导出、日志或文档。

## 9. 客户端 Agent

推荐通过仅当前账户可读的 Secret 文件启动：

```bash
python3 client-agent/canjian_security_agent_client.py \
  --server https://manager.example.test \
  --node-id <node-id> \
  --secret-file <path-to-node-secret> \
  --interval 5
```

非回环 HTTP 只允许在隔离 VM 测试中通过显式开关启用。生产环境必须使用 HTTPS。

## 10. 数据库和连接池

H2 使用文件模式并由 JPA 管理 Schema。单机部署可使用当前连接池；不要让多个独立后端实例同时共享普通文件系统上的 H2 文件。

## 11. CORS 和网络

- 默认 Origin 只包含本机前端和后端地址；
- 生产域名应显式配置；
- 不要使用通配符 Origin 搭配凭据；
- TLS 应由可信反向代理或应用网关终止；
- 只开放必要端口。

## 12. 推荐生产基线

```text
CANJIAN_BIND_ADDRESS=127.0.0.1
CANJIAN_H2_CONSOLE=false
CANJIAN_ALLOW_PRIVATE_PROBES=false
```

再通过 TLS 反向代理向授权管理网络提供访问。
