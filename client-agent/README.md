# 残剑多智能体安全检测平台 跨平台客户端 Agent（Linux / Windows）

主入口已改为 `canjian_security_agent_client.py`。旧 `duoagent_client.py` 仅保留为带弃用提示的兼容包装器，便于现有 VM 服务平滑升级。

客户端仅主动出站轮询，不监听端口。请求使用单节点 HMAC-SHA256、时间戳与 Nonce；管理端下发的每个任务也使用同一节点密钥签名，并绑定 `nodeId/taskId/actionType/paramsJson/签发时间/过期时间/Nonce`。客户端在执行前验证签名、有效期和持久化防重放日志。

> 安全边界：被攻陷的客户端不能凭节点密钥访问管理 API、伪造其他节点或把客户端结果当作管理端命令执行。若管理平台本身及节点密钥存储同时被攻陷，平台仍能为对应节点签发任务，这不属于客户端能够单独消除的风险。

## 1. 推荐启动方式

优先使用 HTTPS，并把节点密钥写入仅当前账户可读的文件；不要把密钥直接放在命令行参数中（命令行可能出现在进程列表）。

```bash
install -d -m 700 ~/.canjian-multi-agent-security-platform
printf '%s' '<your-64-hex-node-secret>' > ~/.canjian-multi-agent-security-platform/node.secret
chmod 600 ~/.canjian-multi-agent-security-platform/node.secret

# 单次心跳、拉取和执行
python3 canjian_security_agent_client.py \
  --server https://manager.example:18080 \
  --node-id node-linux-vm-01 \
  --secret-file ~/.canjian-multi-agent-security-platform/node.secret \
  --once

# 守护轮询
python3 canjian_security_agent_client.py \
  --server https://manager.example:18080 \
  --node-id node-linux-vm-01 \
  --secret-file ~/.canjian-multi-agent-security-platform/node.secret \
  --interval 5

# 25 次签名心跳性能测试
python3 canjian_security_agent_client.py \
  --server https://manager.example:18080 \
  --node-id node-linux-vm-01 \
  --secret-file ~/.canjian-multi-agent-security-platform/node.secret \
  --benchmark 25
```

也可使用环境变量 `CANJIAN_NODE_SECRET`。改名版本仍兼容读取低优先级的 `DUOAGENT_NODE_SECRET`；两者同时存在且不同则使用新变量并告警。`--node-secret/--secret` 仅为兼容旧脚本保留，运行时会给出进程列表泄露警告。

任务防重放状态默认保存在 `~/.canjian-multi-agent-security-platform/task-replay-<nodeId>.json`；可用 `--state-file` 指定位置。若只发现旧 `~/.duoagent/task-replay-<nodeId>.json`，客户端会原子迁移；迁移失败时继续使用旧 journal，绝不以空状态接受历史任务。状态无法安全写入时，客户端会拒绝执行任务（fail closed）。

## 2. 仅限隔离 VM 的 HTTP 测试

非回环 HTTP 必须显式确认，生产部署应使用 HTTPS：

```bash
CANJIAN_NODE_SECRET='<your-64-hex-node-secret>' \
python3 canjian_security_agent_client.py \
  --server http://<宿主机IP>:18080 \
  --node-id node-kali-vm-01 \
  --allow-insecure-http \
  --once
```

## 3. VM 功能、性能与防反控验证

将 `canjian_security_agent_client.py` 和 `vm_client_qa.py` 放入 Kali/麒麟/Ubuntu/Windows VM：

```bash
export CANJIAN_NODE_SECRET='<your-64-hex-node-secret>'
python3 vm_client_qa.py \
  --server http://<宿主机IP>:18080 \
  --node-id <节点ID>

# 增加已认证的越权、路径、重放和“伪造签名不得隔离节点”测试
python3 vm_client_qa.py \
  --server http://<宿主机IP>:18080 \
  --node-id <节点ID> \
  --include-quarantine-test
```

`--include-quarantine-test` 会产生安全审计记录；未通过 HMAC 的流量不会增加节点异常计数，也不能把猜中的节点强制隔离。只有完成身份认证后的真实作用域/载荷违规才允许计入隔离策略。
