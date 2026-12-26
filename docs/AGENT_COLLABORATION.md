# 65 Agent 协作与交接

[返回项目主页](../README.md) · [渗透评估流程](PENTEST_WORKFLOW.md) · [模型连续性](MODEL_CONTINUITY_AND_GROUNDING.md)

## 1. 权威来源

Agent 定义、阶段、依赖、输入、输出和 handoff 来自外部 `pentest-skill/references/_meta/agents-registry.json`。平台启动时由 `SkillRegistryService` 加载；本文是面向操作员的协作摘要，运行时注册表是最终权威。

平台只在前置 Agent 完成并提交真实工件后，把下游 Agent 从 `PENDING` 转为 `READY`。`dependency_mode=all` 要求全部活动依赖完成，`any` 只要求任一活动依赖完成。显式 bypass 只影响调度依赖，不会关闭授权、证据和最终交付门禁。

## 2. 总协作图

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

## 3. 阶段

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

### 题目环境复刻任务的附加节点

`#900` 与 `#901` 是平台在**显式开启复刻模式**时加入的运行级工作流节点，**不是**技能包原有 65 Agent，也不计入内置注册表。`#900` 在 Recon 真实工件之后形成 `environment/reverse-analysis.md`；根据题型和 Recon 事实，平台还会冻结并安排适用的内置逆向专项 Agent。`#901` 在这些分析工件到位之后，要求隔离环境还原清单及来源/复刻证据通过机械校验。模型随后依据已验收环境提出后续专项 Agent；如果没有真实模型回复或清单校验未过，就保持待处理，不能把模型描述当作已复刻。

```mermaid
flowchart LR
    R["#2 Recon 事实层"] --> A["适用内置逆向 Agent"]
    R --> G["#900 通用逆向分析"]
    A --> V["#901 独立复刻验收"]
    G --> V
    V --> M["真实模型基于验收环境选后续 Agent"]
    M --> S["专项测试与真实工件"]
```

管理员定义的自定义智能体可放在逆向分析阶段，但不能替代 `#901` 的独立验收；任务进行中追加定义时仍须满足声明的依赖、授权和阶段门禁。具体材料见 [自然语言任务与题目环境复刻](NATURAL_MISSION_AND_RECONSTRUCTION.md)。

## 4. 每个 Agent 的职责与主要交接

### 总控、Web、Zero-day、攻击链和 QA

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

### 云原生、移动端、Web3、AI 和协议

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

### 内网、身份、供应链、底层、工控和 C2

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

## 5. 工件交接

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

## 6. 激活与安全锁

- 非条件 Agent 可按模式默认激活；
- 条件 Agent 根据 Recon Signals 激活；
- 操作员可显式选择 Agent；
- `SAFETY-CRITICAL`、隔离 VM、物理实验室或需专项授权的 Agent 默认锁定；
- 解锁必须记录书面授权和隔离环境确认；
- 激活不等于执行；执行不等于完成；完成不等于 QA 通过。

## 7. 并发和阶段屏障

目标驱动模式按阶段补充空闲并发槽位。当前阶段仍有运行、暂停、阻断或缺工件 Agent 时，后续 QA/报告阶段不会越级派发。

目标文字匹配只覆盖已实现的专业域规则；它不是通用的 LLM 自主规划。未被规则匹配的专项 Agent 需要操作员显式选择。

## 8. 交付验证

要证明 Agent 协作真实发生，至少需要：

- 上游输出文件存在且非占位；
- 下游 inputFiles 引用正确；
- 工件 Schema 和 SHA-256 可验证；
- 执行轨迹记录派发、接管、完成或退回；
- QA 决策引用具体证据；
- Reporter 只收录已通过门禁的内容。
