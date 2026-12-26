export const AGENT_NAME_ZH: Record<number, string> = {
  1: '总控调度官',
  2: '资产侦察与测绘',
  3: '注入类漏洞检测',
  4: '身份认证与越权检测',
  5: '业务逻辑与文件上传',
  6: '前端与客户端安全',
  7: '全语言反序列化检测',
  8: '认证协议安全(OAuth/JWT)',
  9: 'HTTP协议层(缓存/走私)',
  10: '信息泄露与接口安全',
  11: '模板注入与原型链污染',
  12: '全网漏洞情报分析',
  13: '模糊测试零日挖掘',
  14: '白盒源码数据流审计',
  15: '深度业务逻辑零日挖掘',
  16: '反序列化链自研构造',
  17: '补丁差异对比挖掘',
  18: '同根弱点变体分析',
  19: '组合攻击链全量建模',
  20: '组合攻击链端到端验证',
  21: '常规漏洞质量复核',
  22: '零日漏洞唯一性复核',
  23: '组合攻击链完整性复核',
  24: '三段式安全报告生成',
  25: '云元数据与权限审计',
  26: '容器逃逸安全评估',
  27: '容器编排集群评估',
  28: '无服务器函数安全',
  29: '安卓应用深度分析',
  30: '苹果应用深度分析',
  31: '移动后端加密签名分析',
  32: '智能合约代码审计',
  33: '去中心化前端安全',
  34: '跨链桥安全审计',
  35: '大模型提示词安全',
  36: '大模型工具调用安全',
  37: '知识库向量投毒检测',
  38: '智能体交互协议安全',
  39: '人工智能模型供应链',
  40: '传输加密与新协议评估',
  41: '活动目录域安全评估',
  42: '持久化驻留风险审计',
  43: '内网横向移动评估',
  44: '原生工具与检测绕过',
  45: '开源包仓库供应链审计',
  46: '持续集成流水线安全',
  47: '容器镜像构建供应链',
  48: 'Linux内核安全研究',
  49: 'Windows内核安全研究',
  50: '虚拟化逃逸安全研究',
  51: '处理器侧信道研究',
  52: '底层引导固件安全',
  53: '服务器带外管理安全',
  54: '物联网嵌入式固件分析',
  55: '硬件物理接口评估',
  56: '工业控制协议评估',
  57: '工控主机与人机界面',
  58: '安全仪表系统只读核查',
  59: '远控基础设施合规审计',
  60: '操作安全与归因审计',
  61: '内网资产拓扑测绘',
  62: '主机本地提权评估',
  63: '凭据暴露风险审计',
  64: '内网非网页服务评估',
  65: '小程序客户端与后端审计',
  900: '题目环境逆向分析',
  901: '题目环境复刻验收'
}

export const TEAM_ZH: Record<string, string> = {
  core: '核心调度与主战组',
  client_side: '客户端与业务认证组',
  advanced: '高级协议与反序列化组',
  zeroday_hunter: '零日六维挖掘组',
  chain_builder: '组合攻击链组',
  qa: '质量复核验证组',
  cloud_native: '云原生安全组',
  mobile: '移动端与小程序组',
  web3: '区块链合约组',
  ai_security: '大模型安全组',
  protocol: '传输协议安全组',
  post_exploit: '内网与后渗透组',
  supply_chain: '供应链安全组',
  kernel_native: '内核与虚拟化组',
  firmware_hw: '固件与硬件组',
  ics: '工业控制安全组',
  c2_opsec: '远控与合规审计组',
  challenge_environment: '题目环境逆向复刻组'
}

export const PHASE_ZH: Record<string, string> = {
  T0: 'T0 前置自检',
  T1: 'T1 总控启动',
  T2: 'T2 资产侦察',
  T3: 'T3 并行检测',
  T4: 'T4 链路建模',
  'T4.5': 'T4.5 链路验证',
  T5: 'T5 质量复核',
  T6: 'T6 报告生成',
  'T6.5': 'T6.5 回归测试',
  T7: 'T7 成果交付',
  T8: 'T8 数据销毁',
  P0_CONTROL: 'P0 总控启动',
  P1_RECON: 'P1 外部侦察测绘',
  P1_REVERSE_ANALYSIS: 'P1.1 题目环境逆向分析',
  P1_REPRO_VALIDATION: 'P1.2 环境复刻与独立验收',
  P2_SPECIALIST_VALIDATION: 'P2 专项并行检测',
  P4_FOOTHOLD_RECON: 'P4 内网拓扑测绘',
  P5_HOST_PATHS: 'P5 主机权限路径',
  P6_IDENTITY_PATHS: 'P6 身份与域路径',
  P6_OPTIONAL_HIGH_RISK: 'P6 高危专项评估',
  P7_PATH_MODEL: 'P7 组合链建模',
  P7_PATH_VALIDATE: 'P7 组合链验证',
  P8_QA: 'P8 独立质量复核',
  P8_CHAIN_QA: 'P8 组合链复核',
  P9_REPORT: 'P9 三段式报告'
}

export const RUN_STATUS_ZH: Record<string, string> = {
  INITIALIZED: '已初始化',
  READY: '待命可控',
  RUNNING: '进行中',
  COMPLETED: '已完成',
  PAUSED: '已暂停',
  STOPPED: '已停止',
  FAILED: '异常中断'
}

export const EXECUTION_MODE_ZH: Record<string, string> = {
  MANUAL: '灵活手动控制',
  GUIDED_WAVE: '波次辅助推进',
  OBJECTIVE_DRIVEN: '授权目标驱动编排'
}

export const OBJECTIVE_STATUS_ZH: Record<string, string> = {
  NOT_SET: '未设定目标',
  IN_PROGRESS: '目标推进中',
  ACHIEVED: '目标已达成',
  PAUSED: '目标已暂停',
  STOPPED: '目标已停止'
}

export const VERIFICATION_STATUS_ZH: Record<string, string> = {
  VERIFIED: '复现细节已核验',
  RECORDED: '已录入复现细节',
  NEEDS_DETAIL: '待补全复现细节'
}

export const AGENT_STATUS_ZH: Record<string, string> = {
  PENDING: '等待前置',
  READY: '就绪待派发',
  RUNNING: '执行中',
  PAUSED: '已暂停',
  STOPPED: '已停止',
  COMPLETED: '已完成',
  REJECTED: '复核打回',
  SKIPPED: '未激活/跳过',
  BLOCKED_SAFETY: '安全门禁锁定'
}

export const PRIORITY_ZH: Record<string, string> = {
  HIGH: '高优先级',
  NORMAL: '标准',
  LOW: '低优先级'
}

export const FINDING_STATUS_ZH: Record<string, string> = {
  CONFIRMED: '已确认',
  QA_APPROVED: '复核通过',
  REMEDIATED: '已修复',
  UNVERIFIED: '待核实',
  FALSE_POSITIVE: '误报排除'
}

export const QA_STATUS_ZH: Record<string, string> = {
  PENDING: '待复核',
  APPROVED: '已通过',
  REJECTED: '已打回'
}

export const CATEGORY_ZH: Record<string, string> = {
  VULN: '常规漏洞',
  ZDAY: '零日发现',
  CHAIN: '组合攻击链'
}

export const SEVERITY_ZH: Record<string, string> = {
  CRITICAL: '严重',
  HIGH: '高危',
  MEDIUM: '中危',
  LOW: '低危',
  INFO: '信息'
}

export const LEDGER_STATUS_ZH: Record<string, string> = {
  OPEN: '待测试',
  CLOSED: '已闭合',
  'SKIP-DESTRUCTIVE': '红线跳过',
  'SKIP-NO-TOOL': '缺工具跳过',
  'N/A': '不适用'
}

export const LEDGER_RESULT_ZH: Record<string, string> = {
  CONFIRMED: '确认命中',
  'NO-RESULT': '测试无果'
}

export const SIDE_ZH: Record<string, string> = {
  server: '服务端基线',
  client: '客户端基线',
  advanced: '高级协议基线',
  cloud_native: '云原生扩展',
  mobile: '移动应用扩展',
  miniprogram: '小程序扩展',
  web3: '区块链合约',
  ai: '大模型安全',
  post_exploit: '内网后渗透',
  supply_chain: '供应链安全',
  kernel: '内核虚拟化',
  firmware: '固件与硬件',
  ics: '工业控制'
}

export const ENV_CONSTRAINT_ZH: Record<string, string> = {
  'CASCADE-OK': '常规隔离授权环境',
  'ISOLATED-VM': '独立隔离虚拟机',
  'PHYSICAL-LAB': '物理实验室环境',
  'SAFETY-CRITICAL': '物理安全强门禁',
  'ISOLATED-VM_WITH_AUTH_INFRA': '隔离虚机与授权设施'
}

export const TIER_ZH: Record<string, string> = {
  tier1: '一级必查源',
  tier2: '二级应查源',
  tier3: '三级补充源'
}

export const VERIFIER_STAGE_ZH: Record<string, string> = {
  selfcheck: '技能包完整性自检',
  sample: '确定性契约与单元测试回归',
  'sample-legacy': '历史样例对照校验',
  'contract-audit': '65 智能体编排契约校验',
  'delivery-parity': '门禁清单交付等价审计',
  'pre-test': '测试前门禁自检',
  'post-test': '测试后账本与证据校验',
  'pre-report': '报告前跨智能体一致性校验',
  delivery: '最终交付硬门禁（全量超集）',
  'recon-audit': 'Recon 12 项能力事实层审计',
  'internal-audit': '内网事实层与路径交叉审计',
  'schema-audit': '全量结构化工件 Schema 审计',
  'purple-team-audit': '紫队控制与遥测事实层审计',
  'specialist-validation-audit': 'Phase3 专家漏洞验证契约审计（#3~#18）',
  'specialist-domain-audit': 'Phase3 专项域安全边界审计（#25~#65）',
  'credential-audit': '明文凭据防泄露审计',
  'rollback-audit': '目标侧回滚与清理审计',
  regression: '修复回归测试校验'
}

export const VERIFIER_STEP_ZH: Record<string, string> = {
  selfcheck: '技能包结构与计数自检',
  skill_selfcheck: '技能包结构与计数自检',
  delivery_parity_audit: '门禁清单交付等价审计',
  orchestration_contract_audit: '65 智能体静态契约与 DAG 审计',
  orchestration_state_audit: 'SQLite 控制面状态与事件哈希链审计',
  agent_handoff_topology_check: '65 智能体移交拓扑防漂移校验',
  telemetry_reference_audit: '反取证规则静态规范审计',
  telemetry_preservation_audit: '目标日志与遥测保留审计',
  verifier_regression_tests: '确定性正负例回归单元测试',
  artifact_schema_audit: '结构化工件 Schema 校验',
  credential_exposure_audit: '明文密码与私钥防泄露审计',
  internal_path_audit: '内网立足点与授权路径引用审计',
  internal_capability_audit: '内网网络/主机/隧道/服务/影响事实审计',
  purple_team_capability_audit: '紫队控制验证、金丝雀与遥测事实审计',
  specialist_validation_audit: '专家漏洞验证与复现环境契约审计（#3~#18）',
  specialist_domain_audit: '专项域环境、安全包络与观察契约审计（#25~#65）',
  target_rollback_audit: '目标侧变更回滚闭环审计',
  recon_contract_audit: '外部侦察 12 项能力事实层审计',
  persistence_authorization_audit: '持久化逐主机书面授权审计',
  persistence_purge_completeness: '持久化零残留清理核验',
  lateral_blast_radius: '内网横向移动越界审计',
  internal_scope_audit: '内网范围边界硬阻断审计',
  supply_chain_blast_radius: '供应链公网投毒阻断审计',
  sbom_real_diff_check: 'SBOM 依赖变更真实性核验',
  cicd_target_isolation_audit: 'CI/CD 隔离目标校验',
  kernel_target_isolation: '内核隔离虚拟机环境校验',
  kernel_crash_evidence: '内核崩溃证据链核验',
  c2_infrastructure_audit: '远控授权基础设施清单审计',
  c2_traffic_window_audit: '远控流量授权时间窗审计',
  opsec_consistency_audit: '多智能体 OpSec 一致性审计',
  attribution_leak_audit: '测试者归因信息防泄露审计',
  hardware_ownership_audit: '硬件设备物理所有权核验',
  firmware_modification_audit: '固件修改授权与刷回恢复核验',
  ics_lockout_tagout_audit: '工控 LOTO 物理锁定硬阻断',
  ics_safety_function_check: '工控安全仪表系统功能核查',
  ics_recovery_audit: '工控 PLC 恢复运行状态核验',
  intel_update_tier1: '一级漏洞情报源拉取',
  intel_subscribe: '当日新增情报订阅',
  ledger_audit: '任务账本完备性审计',
  count_findings: '安全问题条目计数核对',
  coverage_diff: '漏洞类与编码覆盖缺口核对',
  evidence_integrity: '证据文件哈希与完整性核验',
  evidence_integrity_drift: '证据防篡改漂移核验',
  blast_radius_check: '越界请求与破坏操作审计',
  cross_agent_consistency: '跨智能体引用闭环核验',
  timing_sanity: '智能体执行耗时合理性校验',
  agent_workload_check: '高风险智能体工作量核验',
  subjective_judgment_audit: '主观结论实证依据审计',
  conditional_activation_audit: '条件激活智能体漏误检审计',
  agent_input_completeness: '前置输入依赖完整性核验',
  commander_schedule_audit: '总控调度依赖时序审计',
  chain_combinatorial_completeness: '组合攻击链全量枚举校验',
  mandatory_references_audit: '必读参考规范加载审计',
  evidence_orphan_audit: '孤立无引用证据双向核验',
  duplicate_findings_audit: '重复漏洞条目去重审计',
  regression_runner: '修复方案回归复测校验',
  'e2e-vuln-audit': '端到端漏洞验证闭环审计',
  'context-fidelity-audit': '上下文保真与重水合审计',
  'assessment-chain-audit': '评估链路完整契约审计',
  'adaptive-c2-build-audit': '自适应远控构建基线审计',
  'c2-operator-control-audit': '远控操作员控制与终止开关审计',
  'c2-runtime-receipt-audit': '远控运行时回执链审计',
  end_to_end_vulnerability_audit: '端到端漏洞验证闭环审计',
  context_fidelity_audit: '上下文保真与重水合审计',
  assessment_chain_audit: '评估链路完整契约审计',
  adaptive_c2_build_audit: '自适应远控构建基线审计',
  c2_operator_control_audit: '远控操作员控制与终止开关审计',
  c2_runtime_receipt_audit: '远控运行时回执链审计'
}

export const RECON_CAPABILITY_ZH: Record<string, string> = {
  ASSET_DISCOVERY: '被动与外部资产发现',
  DNS_OWNERSHIP: '域名解析与资产归属画像',
  NETWORK_SERVICE_DISCOVERY: '端口与网络服务测绘',
  HTTP_TLS: 'HTTP 与 TLS 证书边缘架构',
  TECHNOLOGY_FINGERPRINT: '多信号技术栈指纹识别',
  WEB_CONTENT_DISCOVERY: 'Web 路由与内容基线发现',
  BROWSER_CLIENT_DISCOVERY: '浏览器运行时与前端资产测绘',
  API_DISCOVERY: 'API 契约与参数接口测绘',
  AUTH_IDENTITY_DISCOVERY: '认证机制与多角色上下文测绘',
  BUSINESS_FLOW_DISCOVERY: '核心业务流与状态机测绘',
  CLOUD_SUPPLY_DISCOVERY: '云原生与供应链暴露面线索',
  THIRD_PARTY_INTEGRATIONS: '第三方集成与外部信任边界'
}

export const TOOLCHAIN_PROFILE_ZH: Record<string, string> = {
  control: '总控调度与哈希链',
  external_recon: '外部侦察与测绘',
  web_api_validation: 'Web 与 API 专项验证',
  security_research: '零日挖掘与代码审计',
  chain_analysis: '组合攻击链建模验证',
  qa: '独立质量复核抽检',
  reporting: '三段式报告与交付索引',
  cloud: '云原生与容器安全',
  mobile: '移动端与小程序分析',
  web3: '智能合约与 Web3 审计',
  ai: '大模型与智能体安全',
  protocol: '传输层与底层协议分析',
  internal_recon: '内网立足点与拓扑测绘',
  privesc: '主机基线与本地提权',
  credential: '凭据元数据与保险库管理',
  identity: '域控与身份权限图谱',
  lateral: '授权内网横向与多跳隧道',
  persistence_control: '受控持久化与清理核验',
  edr_control: '安全控制与遥测验证',
  supply_chain: '供应链与镜像安全审计',
  kernel: '隔离虚机内核安全研究',
  firmware: '自有硬件与底层固件分析',
  hardware: '自有硬件与底层固件分析',
  ics: '物理隔离工控安全评估',
  c2_opsec: '授权远控与归因合规审计',
  c2: '授权远控与回调边界审计',
  application_validation_phase3: 'Phase3 应用层状态化验证与正反对照',
  vulnerability_intelligence_phase3: 'Phase3 漏洞情报与补丁版本对照',
  security_research_phase3: 'Phase3 隔离模糊测试与代码研究活动',
  cloud_native_phase3: 'Phase3 云原生只读API与租户边界验证',
  mobile_phase3: 'Phase3 移动端与小程序静动态分析',
  web3_phase3: 'Phase3 区块链本地分叉与合约仿真',
  ai_security_phase3: 'Phase3 大模型与MCP安全追踪审计',
  protocol_phase3: 'Phase3 传输协议抓包与握手重放验证',
  purple_control_phase3: 'Phase3 紫队金丝雀与检测遥测协同',
  supply_chain_phase3: 'Phase3 供应链溯源与隔离仓库审计',
  kernel_native_phase3: 'Phase3 内核符号与快照隔离调试',
  firmware_hardware_phase3: 'Phase3 固件离线仿真与硬件接口安全',
  ics_safety_phase3: 'Phase3 工控数字孪生与功能码白名单',
  c2_purple_phase3: 'Phase3 紫队回连预算与终止开关演练',
  opsec_risk_phase3: 'Phase3 暴露面清点与遥测留存审计'
}

export const HANDOFF_EDGE_ZH: Record<string, string> = {
  required: '强依赖移交',
  active_barrier: '动态活跃汇聚栅栏',
  optional_context: '可选上下文增强',
  replan_event: '重规划回流事件'
}

export const SSE_EVENT_ZH: Record<string, string> = {
  'finding-created': '新检出安全问题',
  'finding-updated': '安全问题状态更新',
  'agent-updated': '智能体调度状态变更',
  'run-updated': '测试任务批次更新',
  'ledger-updated': '任务账本状态同步',
  'verifier-completed': '确定性校验完成',
  'settings-updated': '模型/MCP/代理配置变更'
}

export const MODEL_PROVIDER_ZH: Record<string, string> = {
  DEEPSEEK: '深度求索 DeepSeek',
  QWEN: '阿里云通义千问',
  ZHIPU: '智谱清言 GLM',
  OPENAI: 'OpenAI 官方/兼容',
  ANTHROPIC: 'Anthropic Claude',
  GEMINI: 'Google Gemini',
  OLLAMA: '本地 Ollama（私有部署）',
  OPENAI_COMPATIBLE: '自定义兼容接口（OneAPI/vLLM）'
}

export const MODEL_ROLE_ZH: Record<string, string> = {
  ALL: '全局默认（所有智能体）',
  COMMANDER: '总控编排与侦察（#1~#2）',
  DETECTION: '并行安全检测组（#3~#18）',
  QA_REPORT: '质量复核与报告生成（#19~#24）'
}

export const CONNECTIVITY_STATUS_ZH: Record<string, string> = {
  UNTESTED: '尚未测试',
  SUCCESS: '连通正常',
  FAILED: '连接异常',
  REACHABLE: '代理可达',
  UNREACHABLE: '不可达'
}

export const PROXY_MODE_ZH: Record<string, string> = {
  DIRECT: '直连（不走代理）',
  PROFILE: '代理池节点',
  CUSTOM: '自定义代理 IP'
}

export const PARAM_TYPE_ZH: Record<string, string> = {
  GET: '查询参数 (GET)',
  'POST-FORM': '表单提交 (POST-FORM)',
  'POST-JSON': 'JSON请求体 (POST-JSON)',
  'POST-XML': 'XML请求体 (POST-XML)',
  'POST-MULTIPART': '文件上传表单 (MULTIPART)',
  PATH: '路径参数 (PATH)',
  COOKIE: '会话凭证 (COOKIE)',
  HEADER: '请求头 (HEADER)',
  HOST: '主机头 (HOST)',
  GRAPHQL: '图查询接口 (GRAPHQL)',
  WEBSOCKET: '长连接消息 (WEBSOCKET)',
  SERIALIZED: '序列化对象 (SERIALIZED)'
}

export function agentNameZh(agentId?: number | null, fallbackCode?: string | null): string {
  if (agentId && AGENT_NAME_ZH[agentId]) return AGENT_NAME_ZH[agentId]
  return fallbackCode || '未知智能体'
}

export function teamZh(team?: string | null): string {
  if (!team) return '未分组'
  return TEAM_ZH[team] || team
}

export function phaseZh(phase?: string | null): string {
  if (!phase) return '未知阶段'
  return PHASE_ZH[phase] || phase
}

export function runStatusZh(status?: string | null): string {
  if (!status) return '-'
  return RUN_STATUS_ZH[status.toUpperCase()] || status
}

export function executionModeZh(mode?: string | null): string {
  if (!mode) return '灵活手动控制'
  return EXECUTION_MODE_ZH[mode.toUpperCase()] || mode
}

export function objectiveStatusZh(status?: string | null): string {
  if (!status) return '未设定目标'
  return OBJECTIVE_STATUS_ZH[status.toUpperCase()] || status
}

export function verificationStatusZh(status?: string | null): string {
  if (!status) return '待补全复现细节'
  return VERIFICATION_STATUS_ZH[status.toUpperCase()] || status
}

export function priorityZh(priority?: string | null): string {
  if (!priority) return '标准'
  return PRIORITY_ZH[priority.toUpperCase()] || priority
}

export function agentStatusZh(status?: string | null): string {
  if (!status) return '-'
  return AGENT_STATUS_ZH[status.toUpperCase()] || status
}

export function findingStatusZh(status?: string | null): string {
  if (!status) return '-'
  return FINDING_STATUS_ZH[status.toUpperCase()] || status
}

export function qaStatusZh(status?: string | null): string {
  if (!status) return '-'
  return QA_STATUS_ZH[status.toUpperCase()] || status
}

export function categoryZh(cat?: string | null): string {
  if (!cat) return '常规漏洞'
  return CATEGORY_ZH[cat.toUpperCase()] || cat
}

export function severityZh(sev?: string | null): string {
  if (!sev) return '信息'
  return SEVERITY_ZH[sev.toUpperCase()] || sev
}

export function ledgerStatusZh(st?: string | null): string {
  if (!st) return '-'
  return LEDGER_STATUS_ZH[st] || st
}

export function ledgerResultZh(res?: string | null): string {
  if (!res) return '-'
  return LEDGER_RESULT_ZH[res] || res
}

export function verifierStageZh(stage?: string | null): string {
  if (!stage) return '-'
  return VERIFIER_STAGE_ZH[stage] || stage
}

export function verifierStepZh(step?: string | null): string {
  if (!step) return '-'
  return VERIFIER_STEP_ZH[step] || step
}

export function sseEventZh(ev?: string | null): string {
  if (!ev) return '系统事件'
  return SSE_EVENT_ZH[ev] || ev
}

export function sideZh(side?: string | null): string {
  if (!side) return '-'
  return SIDE_ZH[side] || side
}

export function envConstraintZh(env?: string | null): string {
  if (!env) return ''
  return ENV_CONSTRAINT_ZH[env] || env
}

export function tierZh(tier?: string | null): string {
  if (!tier) return '-'
  return TIER_ZH[tier] || tier
}

export function cleanRunNameZh(name?: string | null): string {
  if (!name) return ''
  return name.replace('(Sample Run)', '（官方样板）').replace('Pentest-Skill', '渗透技能库')
}

export function modelProviderZh(provider?: string | null): string {
  if (!provider) return '-'
  return MODEL_PROVIDER_ZH[provider.toUpperCase()] || provider
}

export function modelRoleZh(role?: string | null): string {
  if (!role) return '全局默认'
  return MODEL_ROLE_ZH[role.toUpperCase()] || role
}

export function connectivityStatusZh(st?: string | null): string {
  if (!st) return '尚未测试'
  return CONNECTIVITY_STATUS_ZH[st.toUpperCase()] || st
}

export function proxyModeZh(mode?: string | null): string {
  if (!mode) return '直连'
  return PROXY_MODE_ZH[mode.toUpperCase()] || mode
}

export function reconCapabilityZh(cap?: string | null): string {
  if (!cap) return '-'
  return RECON_CAPABILITY_ZH[cap] || cap
}

export function toolchainProfileZh(pid?: string | null): string {
  if (!pid) return '通用画像'
  return TOOLCHAIN_PROFILE_ZH[pid] || pid
}

export function handoffEdgeZh(edge?: string | null): string {
  if (!edge) return '强依赖'
  return HANDOFF_EDGE_ZH[edge] || edge
}

export const ENGAGEMENT_MODE_ZH: Record<string, string> = {
  BLACK_BOX: '黑盒评估 (BLACK_BOX)',
  GRAY_BOX: '灰盒评估 (GRAY_BOX)',
  WHITE_BOX: '白盒审计 (WHITE_BOX)',
  PURPLE_TEAM: '紫队协同 (PURPLE_TEAM)',
  AUTHORIZED_RED_TEAM: '授权红队目标模式 (AUTHORIZED_RED_TEAM)',
  CONFIG_REVIEW: '配置核查 (CONFIG_REVIEW)',
  RETEST: '修复回归复测 (RETEST)'
}

export const RECON_STATUS_ZH: Record<string, string> = {
  COMPLETED: '已完成覆盖',
  PARTIAL: '部分覆盖',
  BLOCKED: '受阻待处理',
  NOT_APPLICABLE: '不适用',
  NOT_ATTEMPTED: '尚未执行'
}

export const DISCOVERY_TYPE_ZH: Record<string, string> = {
  ASSET: '新发现资产',
  FOOTHOLD: '新立足点候选',
  IDENTITY: '新身份/租户',
  SERVICE: '新内部服务',
  TRUST_BOUNDARY: '第三方信任边界',
  SCOPE_CONFLICT: '范围冲突项',
  OTHER: '其他重规划线索'
}

export const GOVERNANCE_STATE_ZH: Record<string, string> = {
  PROPOSED: '待独立审批',
  APPROVED: '已批准待生效',
  APPLIED: '已生效',
  REJECTED: '已驳回',
  CANCELLED: '已取消',
  READY: '就绪',
  ACTIVE: '运行中',
  SCOPE_CHANGE_PENDING: '范围修订待决（阻断领取）',
  REPLAN_REQUIRED: '重规划待决（阻断交付）',
  RESERVED: '已预留租约',
  COMMITTED: '已结算',
  RELEASED: '已释放',
  EXPIRED: '已过期'
}

export function engagementModeZh(mode?: string | null): string {
  if (!mode) return '灰盒评估 (GRAY_BOX)'
  return ENGAGEMENT_MODE_ZH[mode.toUpperCase()] || mode
}

export function reconStatusZh(st?: string | null): string {
  if (!st) return '尚未执行'
  return RECON_STATUS_ZH[st.toUpperCase()] || st
}

export function discoveryTypeZh(t?: string | null): string {
  if (!t) return '新发现资产'
  return DISCOVERY_TYPE_ZH[t.toUpperCase()] || t
}

export function governanceStateZh(st?: string | null): string {
  if (!st) return '-'
  return GOVERNANCE_STATE_ZH[st.toUpperCase()] || st
}
