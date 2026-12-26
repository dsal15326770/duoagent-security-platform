# 数据生命周期

[返回项目主页](../README.md) · [安全模型](SECURITY_MODEL.md) · [快速开始](QUICKSTART.md)

## 1. 数据分类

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

## 2. 存储布局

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
│     ├─ environment/      # 仅显式复刻任务：逆向分析、清单及对照证据
│     ├─ governance/
│     ├─ continuity/checkpoints/
│     └─ evidence/
└─ admin-secrets/      # 首次安装秘密
```

源码目录和数据目录应分离。Git 只保存源码、配置模板和文档。

## 3. 创建

任务创建时：

1. H2 保存任务和所有者；
2. 创建独立工作区；
3. 写入 scope、工具计划和 Recon 草案；
4. 初始化 `run-state.db`；
5. 初始化 Agent DAG；
6. 创建门禁策略和审计记录。

任何一步失败都应报告实际状态，不能把只创建了数据库行的任务描述为控制面完全就绪。

## 4. 运行期间

- Agent 工件写入任务工作区；
- Finding 证据写入 `evidence/findings`；
- Repeater 证据写入 `evidence/payload-replay`；
- Shell 证据写入 `evidence/c2-shell`；
- C2 依据 ACK 上报计数预留累计回调/字节预算，并写入 Agent 可写工作区之外的 `${CANJIAN_DATA_DIR}/c2-budget/run-<runId>.jsonl`；通过格式检查但被外部工具拒绝的 token 或其他外部工具失败仍消耗预留，这是 fail-closed 设计；
- 连续性断点写入数据库和原子 JSON；
- 任务对话、真实模型调用状态、建议/采纳的 Agent 编号写入 H2；发起前规划使用服务端短期记录，导入任务时验证所有者与目标范围，不能由浏览器伪造模型回复；
- 复刻任务的逆向分析、来源/复刻证据和验收清单写入该任务工作区，模型方案应绑定验收清单摘要；
- 重要策略修改追加审计 JSONL；
- 敏感 Header 和令牌在持久化前脱敏。

实时凭据可用于当前授权请求，但不得原样保存到页面历史、数据库或证据文件。

## 5. 重启连续性

要保证重启后可继续使用，必须同时保留：

- H2 数据库全部文件；
- Shared Store 全目录；
- 平台级 `c2-budget` 预算账本；
- 日志和审计记录；
- pentest-skill 的兼容版本及知识/Verifier 文件；
- 运行时 Secret 或其安全恢复机制。

只有数据库没有工作区时，Agent 工件、证据和断点文件会缺失；只有工作区没有数据库时，用户、所有权和控制状态会缺失；缺少 `c2-budget` 时已预留的累计额度也会丢失，不能把这种恢复结果当成可继续执行的原状态。

## 6. 备份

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

## 7. 恢复测试

在隔离环境执行：

1. 复制备份到新的数据目录；
2. 使用相同或兼容的软件版本启动；
3. 验证用户登录；
4. 验证任务所有权；
5. 验证工作区文件；
6. 验证 Finding SHA-256；
7. 验证模型断点完整性；
8. 验证任务对话、复刻标志、验收清单和复刻后模型方案仍与原任务绑定；
9. 验证旧租约不能提交；
10. 验证 Agent 节点历史和证据；
11. 不向真实目标发送请求。

## 8. 数据处置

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

## 9. 测试数据隔离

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

## 10. Git 忽略建议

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

## 11. 最小数据原则

- 只收集支持授权目标所需的数据；
- 请求和响应尽早脱敏；
- 不把可重用 token 写入上下文摘要；
- 不保存无关主机、用户或目录信息；
- Repeater 响应设置有界上限；
- Shell 输出设置有界上限；
- 模型和 Verifier 日志设置有界上限；
- 到期数据按合同处置。
