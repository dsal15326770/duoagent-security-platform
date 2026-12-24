# 从旧名称升级到残剑多智能体安全检测平台

## 1. 正式名称

| 项目 | 新标识 |
|---|---|
| 产品名 | `残剑多智能体安全检测平台` |
| GitHub 仓库 | `canjian-multi-agent-security-platform` |
| Java package | `com.canjian.multiagent` |
| Spring 应用 | `canjian-multi-agent-security-platform` |
| 前端 npm package | `canjian-multi-agent-security-platform-ui` |
| 客户端主入口 | `client-agent/canjian_security_agent_client.py` |
| Linux service | `scripts/canjian-multi-agent-security-platform.service` |
| 环境变量前缀 | `CANJIAN_*` |

## 2. 无损升级原则

重命名不得改变历史证据、数据库表、API 路由或对象 ID。以下旧标识是有期限的兼容入口，不是新的正式名称：

- `DUOAGENT_*` 环境变量；
- `data/db/duoagent_platform` H2 basename；
- `duoagent-auth-token` 与旧界面偏好键；
- `~/.duoagent/task-replay-<nodeId>.json`；
- `client-agent/duoagent_client.py` 兼容包装器；
- `duoagent.continuity.*` Spring 调度属性。

新旧环境变量同时存在时，`CANJIAN_*` 优先。不要批量改写历史 Finding、Payload、日志或证据文件中的旧名称，否则会破坏原始性和已有 SHA-256。

## 3. Windows 原地升级

1. 停止旧前后端，备份数据目录和数据库文件。
2. 拉取新代码，但保留原数据目录。
3. 将原配置中的 `DUOAGENT_*` 逐项迁移为 `CANJIAN_*`。
4. 如果未显式设置数据库路径，`start-backend.ps1` 会检查旧库；只有旧库存在时继续使用旧 basename。
5. 运行 `start-all.cmd`。
6. 登录并核对用户、任务、Finding、Payload、连续性检查点、客户端节点和证据数量。
7. 完成重启复测后再清理已经确认不用的旧配置项，绝不能删除仍在使用的数据库或 replay journal。

## 4. Linux 原地升级

推荐把代码部署到 `/opt/canjian-multi-agent-security-platform`，数据可以继续挂载原目录。systemd 单元中的旧数据库 basename 是有意保留的升级默认值；全新部署可显式设置：

```ini
Environment=CANJIAN_DB_PATH=/opt/canjian-multi-agent-security-platform/data/db/canjian_multi_agent_security_platform
```

安装新单元后执行：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now canjian-multi-agent-security-platform.service
sudo systemctl status canjian-multi-agent-security-platform.service
```

不要让旧服务与新服务同时连接同一 H2 数据库。

## 5. 浏览器状态

前端首次加载时，如果新键不存在，会把旧 token、主题、密度和侧栏偏好复制到 `canjian-*` 新键。注销或收到 401 时会同时删除新旧 token，避免旧 token 残留。

## 6. 客户端状态

客户端优先读取 `CANJIAN_NODE_SECRET`，兼容 `DUOAGENT_NODE_SECRET`。发现只有旧 replay journal 时，会先复制到临时文件、限制权限，再原子替换为新 journal；任何迁移错误都会回退旧 journal，不会以空防重放状态继续运行。

旧入口仍可执行：

```bash
python3 duoagent_client.py --help
```

但会显示弃用提示；应改为：

```bash
python3 canjian_security_agent_client.py --help
```

## 7. 回滚

回滚前停止服务。旧版本可继续使用旧环境变量、旧数据库 basename 和旧客户端 journal。若新版已经产生新数据库或新 journal，不要直接覆盖；先比较对象数量、时间戳和哈希，再选择恢复点。

## 8. 验收清单

- 新、旧环境变量分别启动成功，冲突时新变量优先；
- 旧数据库升级后用户、任务、Finding、Payload 和检查点仍存在；
- 浏览器不因改名被强制退出；
- 已消费客户端任务在改名后仍被判定为 replay；
- 新旧客户端入口均可运行，主文档只推荐新入口；
- 后端测试、前端构建、Python 单元测试和清洁发布扫描通过；
- 公开仓库 HEAD 与本地 HEAD 一致。
