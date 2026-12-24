# 安全模型

[返回项目主页](../README.md) · [系统架构](ARCHITECTURE.md) · [数据生命周期](DATA_LIFECYCLE.md)

## 1. 信任边界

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

## 2. 身份认证

- 业务 API 默认要求登录；
- 管理员与普通用户分权；
- 任务、Finding、Agent、工作区、SSE 和 Repeater 按任务所有者隔离；
- 登录失败达到限制后锁定；
- 退出登录后令牌进入吊销状态；
- 初始管理员密码应由环境变量提供，或使用随机生成的 bootstrap 文件；
- 不应公开算法、密钥位置或可预测默认密码。

安全性不依赖隐藏算法名称，而依赖服务端身份校验、最小权限、密钥强度、令牌吊销和对象所有权检查。

## 3. 授权模型

### 用户授权

普通用户只能访问自己的任务；管理员可以执行平台治理。所有通过路径参数访问的任务资源都必须重新验证所有权，而不是依赖前端隐藏按钮。

### 任务授权

授权红队模式要求：

- 书面授权确认；
- 可审计授权编号；
- 明确授权范围；
- 主目标位于范围内；
- 最终目标和验收标准；
- 专项 Agent 的隔离环境确认。

### 动作授权

高影响动作还要经过：

- 门禁策略；
- 预算和速率；
- 节点绑定；
- 单次操作理由；
- 状态变更确认；
- 工件和回滚要求。

## 4. 安全控制图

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

## 5. MCP 和代理安全

MCP 配置可能使用 HTTP 或本地 STDIO。应限制：

- URL scheme、主机和端口；
- 重定向；
- 私有地址和元数据地址；
- STDIO 命令和参数中的 shell 元字符；
- 环境变量只允许键名，不在页面回显秘密值；
- 每个 MCP 只绑定需要其能力的 Agent。

代理凭据属于敏感配置，不应出现在日志、任务摘要、前端导出或 Git 仓库。

## 6. Repeater 安全边界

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

## 7. 客户端 Agent 防反控

客户端设计为纯出站拉取，不开放监听端口，也不保存管理员 JWT。

### 请求签名

每个节点使用独立 HMAC Secret，请求签名绑定：

- HTTP 方法；
- API 路径；
- 时间戳；
- Nonce；
- 请求体 SHA-256。

### 任务信封

服务端任务签名绑定：

- nodeId；
- taskId；
- actionType；
- 签发和过期时间；
- envelopeNonce；
- paramsJson SHA-256。

客户端先验证信封，再把 taskId 和 Nonce 写入持久化防重放日志。日志不能安全写入时 fail closed。

### 动作白名单

```text
HEALTH_CHECK
TOOL_INVENTORY
WORKSPACE_SYNC_CHECK
AUTHORIZED_DIAGNOSTIC
AUTHORIZED_SHELL
```

通用的 `EXEC_SHELL`、`SHELL_EXEC` 等动作不被接受。

### 授权 Shell

授权 Shell 还验证：

- 评估模式只能是授权红队或紫队；
- 当前任务授权编号和范围完整；
- 单条命令已确认；
- 命令和 stdin SHA-256；
- Shell 类型；
- 工作目录；
- 超时和输出上限。

客户端被攻陷后，其节点 Secret 只应能影响该节点，不能访问管理员 API或伪造其他节点。若管理平台和节点密钥存储同时被攻陷，客户端无法单独消除该风险。

## 8. C2 Canary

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

## 9. 模型和幻觉安全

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

详情见 [模型连续性与事实约束](MODEL_CONTINUITY_AND_GROUNDING.md)。

## 10. Secret 管理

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

## 11. 网络部署

- 默认使用回环监听；
- 跨主机访问必须使用 TLS；
- 前端和后端只允许明确 Origin；
- 管理面不应暴露至公网；
- 客户端 Agent 只允许访问明确的管理端地址；
- 使用防火墙限制后端、模型、MCP 和数据库流量；
- 不启用 H2 Console 或不必要的管理端点。

## 12. 审计要求

重要操作应记录：

- 操作主体；
- 时间；
- 任务和节点；
- 变更前后状态；
- 操作理由；
- 证据路径和 SHA-256；
- 失败原因；
- 清理和回滚结果。
