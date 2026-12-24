# 快速开始

[返回项目主页](../README.md) · [客户使用指南](USER_GUIDE.md) · [配置参考](CONFIGURATION.md)

本文说明如何在一台受控主机上完成空数据安装、启动、首次登录和基础健康验证。

## 1. 使用前提

本平台仅用于书面授权目标、隔离靶场或竞赛环境。不要把开发服务器直接暴露到公网，也不要将真实客户密钥写进仓库、命令行历史或截图。

## 2. 系统依赖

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

## 3. 目录布局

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

## 4. 配置环境变量

### Windows PowerShell

```powershell
$env:CANJIAN_SKILL_ROOT = "<workspace>\canjian-multi-agent-security-platform\pentest-skill"
$env:CANJIAN_DATA_DIR = "<workspace>\canjian-multi-agent-security-platform-data"
$env:CANJIAN_DB_PATH = "<workspace>\canjian-multi-agent-security-platform-data\db\canjian_multi_agent_security_platform"
$env:CANJIAN_WORKSPACES_DIR = "<workspace>\canjian-multi-agent-security-platform-data\workspaces"
$env:CANJIAN_LOG_FILE = "<workspace>\canjian-multi-agent-security-platform-data\logs\backend.log"
$env:CANJIAN_ADMIN_PASSWORD = "<strong-bootstrap-password>"
```

### Linux Bash

```bash
export CANJIAN_SKILL_ROOT="<workspace>/canjian-multi-agent-security-platform/pentest-skill"
export CANJIAN_DATA_DIR="<workspace>/canjian-multi-agent-security-platform-data"
export CANJIAN_DB_PATH="<workspace>/canjian-multi-agent-security-platform-data/db/canjian_multi_agent_security_platform"
export CANJIAN_WORKSPACES_DIR="<workspace>/canjian-multi-agent-security-platform-data/workspaces"
export CANJIAN_LOG_FILE="<workspace>/canjian-multi-agent-security-platform-data/logs/backend.log"
export CANJIAN_ADMIN_PASSWORD='<strong-bootstrap-password>'
```

如果不设置 `CANJIAN_ADMIN_PASSWORD`，后端会随机生成首次登录密码并保存到运行数据目录中的 `admin-secrets/bootstrap-admin.txt`。读取后应立即修改密码并妥善保护或销毁该文件。

## 5. 构建

### Windows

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

### Linux

```bash
bash scripts/build-linux.sh
```

生产发布前不要使用 `-x test` 代替完整测试。

## 6. 启动

### Windows

```powershell
./start-all.cmd
```

### Linux

```bash
bash scripts/start-linux.sh
```

默认只监听回环地址：

- 后端：`127.0.0.1:18080`
- 前端：`127.0.0.1:5173`

只有在隔离 VM 或受防火墙保护的网络中，才应显式调整绑定地址。

## 7. 健康检查

```text
GET http://127.0.0.1:18080/api/auth/status
GET http://127.0.0.1:5173/
```

预期两个请求均返回 HTTP 200。后端状态接口不应泄露管理员密码、JWT Secret 或模型密钥。

HTTP 200 只证明平台本身在线，不证明外部依赖已就绪。登录后检查「技能知识库」的 `skillAvailable` 与 Agent/Schema/Verifier 数量；全新数据库中的模型、代理和 MCP 初始记录只是默认关闭的配置模板，填写所需密钥或启动外部服务、测通后再手动启用。已有数据库的启用状态不会被启动器重置；即使显示 `enabled`，也不等于当前连通。真实模型 Worker 和客户端节点仍需独立配置。

发起任务时须填写真实目标及授权范围；平台不会预填测试目标。当前控制面只能将主机名或主机级 URL 纳入范围，路径级 URL 会被拒绝，避免把窄范围自动扩大为整个主机。账本生成须提供实际端点、分类和参数类型，空输入不会回退到样例。关闭账本格须绑定当前任务工作区 `evidence/` 下真实、非空的文件，不能只填写一个看似有效的路径。

## 8. 首次登录

1. 打开 `http://127.0.0.1:5173`。
2. 使用管理员账户登录。
3. 立即修改初始密码。
4. 在“用户与权限管理”中为日常使用创建普通用户。
5. 管理员账户只用于用户、模型、MCP、代理、客户端节点、独立 QA 和高风险专项治理；日常评估任务使用普通用户。

## 9. 检查内置技能包或绑定外置版本

启动后检查技能摘要页面：

- `skillAvailable` 应为 `true`；
- Agent 数量应符合所安装技能版本；
- 交接边、Schema 和 Verifier 数量不应为零。

如果技能不可用：

1. 确认 `CANJIAN_SKILL_ROOT` 指向仓库内 `pentest-skill/`；若机器上原先设置了用户级外置路径，启动器会优先使用它，可在当前终端显式改为仓库内路径后再启动；
2. 确认存在 `references/_meta/agents-registry.json`；
3. 确认存在 `verifier/gate-manifest.json`；
4. 确认后端进程账户有只读权限；
5. 重启后端或调用管理员技能重载功能。

## 10. 配置模型和 MCP

模型配置仅保存提供商、模型标识和连接信息。保存配置或连通性测试不等于完成真实模型推理。若要自动执行 Agent，必须部署外部模型 Worker，并实现 [模型连续性协议](MODEL_CONTINUITY_AND_GROUNDING.md)。

MCP 服务应先完成：

- 端点或命令来源核对；
- 最小权限环境变量；
- SSRF/重定向边界检查；
- 工具能力与 Agent 画像匹配；
- 隔离测试后再绑定任务。

## 11. 创建第一个任务

推荐先使用无破坏性的 `GRAY_BOX + MANUAL`：

1. 填写目标 URL；
2. 填写授权编号和范围；
3. 只选择 Recon 和少量只读专项 Agent；
4. 设置低并发与低 HTTP RPS；
5. 派发 Agent 后确认工作区出现真实工件；
6. 不要仅把状态切换为完成。

授权红队流程见 [客户使用指南](USER_GUIDE.md) 和 [渗透评估流程](PENTEST_WORKFLOW.md)。

## 12. 停止与重启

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

## 13. 发布前最小检查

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
