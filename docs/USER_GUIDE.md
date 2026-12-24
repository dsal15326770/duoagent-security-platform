# 客户使用指南

[返回项目主页](../README.md) · [快速开始](QUICKSTART.md) · [渗透评估流程](PENTEST_WORKFLOW.md)

本文从操作员视角说明平台主要页面、任务创建、Agent 调度、证据录入、QA、Repeater、C2 和续跑功能。

## 1. 账户与权限

### 管理员

管理员负责：

- 创建、禁用和删除用户；
- 配置模型、代理和 MCP 服务；
- 注册、隔离、激活和轮换客户端节点密钥；
- 查看跨用户治理数据；
- 对高风险节点和专项 Agent 执行治理操作。

### 普通用户

普通用户只能访问自己拥有的任务及其 Finding、Agent、账本、工作区和实时事件。不要共用账户；每位成员应使用独立账号，以便审计操作来源。

## 2. 页面导航

| 页面 | 用途 |
|---|---|
| 态势大屏 | 查看任务、严重等级、地理态势和实时事件 |
| 任务中心 | 创建、筛选、暂停、恢复和停止评估任务 |
| 任务详情 | 查看目标、Agent、工作区、门禁、C2、Repeater 和续跑状态 |
| Agent 编排台 | 查看内置与自定义 Agent、依赖、状态和工件交接；管理员可维护自定义定义 |
| C2 操作台 | 在已授权任务内查看操作指引、输入输出和执行记录，并交互操作队列、节点与插件 |
| 任务账本 | 查看测试矩阵、编码覆盖和确定性验证结果 |
| 安全问题 | 管理 Finding、复现包、QA 和 Payload History |
| 技能知识合规 | 查看随仓库发布的 pentest-skill Agent、Schema、Verifier 和合规元数据；维护非执行性知识覆盖层及自定义条目 |
| 平台设置 | 管理用户、模型、MCP、代理和客户端节点 |

## 3. 创建任务

任务至少应包含：

- 可解析的 HTTP/HTTPS 主目标；
- 书面授权编号；
- 明确的主机、URL、端口或接口范围；
- 评估模式和调度模式；
- 允许的 HTTP RPS 和并发数；
- 目标和验收标准；
- 需要激活的信号、Agent、模型和 MCP。

### 授权范围示例

```text
https://app.example.test
api.example.test
*.lab.example.test
```

范围应尽量使用明确的主机或 URL。不要使用无法审计的“全部资产”“所有相关系统”等描述。

## 4. 选择评估模式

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

## 5. 选择调度模式

### `MANUAL`

操作员逐个控制 Agent。适合首次部署、功能验证和需要精细审计的任务。

### `GUIDED_WAVE`

平台按 DAG 将就绪 Agent 分批派发，并为每个实际派发的 Agent 建立连续性断点。如果本轮仍有 Agent 运行，平台等待真实结果，不会自动伪造完成。发布构建仍应执行波次派发、断联和重启恢复端到端测试。

### `OBJECTIVE_DRIVEN`

平台从目标、验收标准和 Signals 中匹配专业域，并按阶段并发派发。每个阶段必须有真实工件才能进入下一阶段。

## 6. Agent 生命周期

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

## 7. Finding 录入与复现包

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

## 8. 独立 QA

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

## 9. Payload History / Repeater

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

## 10. 门禁策略

### `STRICT`

适合正式交付。要求真实 Agent 工件、独立 QA 和 Delivery Verifier。

### `BALANCED`

保留工件和 QA 门禁，但 Delivery Verifier 可不作为阻断项。适合中间轮次，不建议作为最终交付默认策略。

### `CUSTOM`

允许调整部分规则。以下规则不可关闭：授权范围、复现包、无运行中 Agent、目标达成复核、C2 审批和 Shell 授权。

## 11. C2 Canary 与授权 Shell

### 固定 Canary

只允许：

```text
PING
HOST_SUMMARY
SLEEP
EXIT
```

用于低风险连通性、回调和遥测验证，不提供任意命令接口。

### 授权 Shell

只有 `AUTHORIZED_RED_TEAM` 或 `PURPLE_TEAM` 可开启。执行前必须：

- 管理员注册客户端节点；
- 节点绑定当前任务；
- 同时开启 C2 和 Shell 门禁；
- 逐条填写命令、Shell、工作目录、超时和理由；
- 对每条命令确认授权；
- 客户端验证任务 HMAC、有效期、Nonce 和防重放状态。

执行结果保存 stdout、stderr、退出码、超时、截断信息和证据 SHA-256。

新版独立 **C2 操作台** 支持按任务查看交互、审计时间线和上传声明式插件；**智能体编排台** 支持管理员自定义智能体，**技能知识合规** 支持知识及合规资料的持久化编辑。逐步操作、插件清单格式和安全边界见 [自定义技能资料、智能体与 C2 操作指南](EXTENSIBILITY_AND_C2.md)。

## 12. 模型断联续跑

Agent 派发后，外部模型 Worker 应：

1. 读取 `resume-envelope`；
2. 使用当前 `invocationId + resumeToken + nextSequence`；
3. 定期提交 heartbeat；
4. 上报已完成/待完成步骤、对话、工具调用和工件；
5. 断流时调用 disconnect；
6. 恢复后只执行 pendingSteps，不重复已提交副作用。

页面上的断点存在并不证明真实模型已经接管；应检查 heartbeat、Provider Response ID、工件和工作区内容。

## 13. 暂停、停止和恢复

- **暂停任务**：阻止自动推进，保留任务状态和工件。
- **停止任务**：终止当前批次调度，保留审计证据。
- **恢复任务**：产生新的执行租约；旧模型迟到回执应返回冲突。
- **删除任务**：属于数据处置操作，执行前先确认备份、保留策略和客户要求。

## 14. 最终交付检查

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
