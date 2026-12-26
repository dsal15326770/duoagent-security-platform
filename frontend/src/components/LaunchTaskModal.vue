<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Cpu, Lock, MessageSquareText, Network, Plug, Rocket, Send, ShieldCheck, SlidersHorizontal, Target, Wifi, Wrench, X } from 'lucide-vue-next'
import { api } from '@/api/client'
import { customAgentsApi, type CustomAgentDefinition } from '@/api/customAgents'
import { missionDialogueApi, type MissionPlanResponse } from '@/api/missionDialogue'
import { usePlatformStore } from '@/stores/platform'
import type { AgentSpec, ConnectivityTestResult } from '@/types'
import { AGENT_NAME_ZH, agentNameZh, connectivityStatusZh, modelProviderZh, teamZh } from '@/utils/zhMap'

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'launched', runId: number): void
}>()

const store = usePlatformStore()
const router = useRouter()

const submitting = ref(false)
const testingProxy = ref(false)
const proxyTestRes = ref<ConnectivityTestResult | null>(null)
const errorMsg = ref('')
const planningDraft = ref('')
const planningBusy = ref(false)
const planningError = ref('')
const planningTurns = ref<{ role: 'USER' | 'ASSISTANT'; content: string; modelUsed?: string | null }[]>([])
const planningResult = ref<MissionPlanResponse | null>(null)
const planningContext = ref('')
const lastSuccessfulPlanId = ref<string | null>(null)

function currentPlanningContext(): string {
  return JSON.stringify([
    form.value.modelConfigId,
    form.value.targetUrl.trim(),
    form.value.authorizedScope.trim(),
    form.value.authorizationRef.trim(),
    form.value.environmentReproductionRequired,
    form.value.selectedAgentIds.filter((id) => id >= 1001).sort((a, b) => a - b)
  ])
}
const planningContextIsCurrent = computed(() => planningContext.value === currentPlanningContext())

// 所有 65 个智能体元数据
const allAgentSpecs = ref<AgentSpec[]>([])
const customAgentSpecs = ref<CustomAgentDefinition[]>([])
const customAgentLoadError = ref('')
// 默认直接展示 #1 ~ #65 完整 65 智能体清单（也可一键切换按 17 业务模块批量勾选）
const selectionTab = ref<'agents' | 'modules'>('agents')
const agentSearch = ref('')
const agentTeamFilter = ref('ALL')

const enabledModels = computed(() => store.models.filter((m) => m.enabled))
const enabledProxies = computed(() => store.proxies.filter((p) => p.enabled))
const enabledMcpServers = computed(() => store.mcpServers.filter((m) => m.enabled))

const RECENT_TEST_MS = 24 * 60 * 60 * 1000
function recentlyTested(status: string | null | undefined, expected: string, testedAt: string | null | undefined): boolean {
  const testedMs = Date.parse(testedAt || '')
  const ageMs = Date.now() - testedMs
  return status === expected && Number.isFinite(testedMs) && ageMs >= -5 * 60 * 1000 && ageMs <= RECENT_TEST_MS
}

const defaultModelId = computed(() => {
  const ready = enabledModels.value.filter((m) =>
    recentlyTested(m.lastTestStatus, 'SUCCESS', m.lastTestedAt) && (m.provider === 'OLLAMA' || m.hasApiKey)
  )
  const def = ready.find((m) => m.defaultConfig) || ready[0]
  return def ? def.id : null
})

const defaultProxyId = computed(() => {
  const ready = enabledProxies.value.filter((p) => recentlyTested(p.lastCheckStatus, 'REACHABLE', p.lastCheckedAt))
  const def = ready.find((p) => p.defaultConfig) || ready[0]
  return def ? def.id : null
})

interface ModuleGroup {
  key: string
  title: string
  rangeLabel: string
  badge: string
  badgeType: 'core' | 'web' | 'ext' | 'special'
  desc: string
  agentIds: number[]
  lockedByDefault?: boolean
  required?: boolean
}

// 17 个模块严格划分 #1 ~ #65 全部 65 个智能体（零遗漏、零重叠）
const moduleGroups: ModuleGroup[] = [
  {
    key: 'core_orchestration',
    title: '总控编排与资产侦察模块',
    rangeLabel: '#1 ~ #2',
    badge: '骨干必选',
    badgeType: 'core',
    desc: '#1 总控调度官、#2 资产侦察与测绘（任务入口与攻击面盘点）',
    agentIds: [1, 2],
    required: true
  },
  {
    key: 'web',
    title: 'Web 应用核心安全模块',
    rangeLabel: '#3~#6, #10, #12',
    badge: 'Web 核心',
    badgeType: 'web',
    desc: '注入检测、认证越权、业务逻辑/上传、前端XSS/CSRF、API与信息泄露、全网CVE情报',
    agentIds: [3, 4, 5, 6, 10, 12]
  },
  {
    key: 'web_advanced',
    title: 'Web 高级协议与反序列化模块',
    rangeLabel: '#7~#9, #11',
    badge: 'Web 高级',
    badgeType: 'web',
    desc: '全语言反序列化、OAuth/JWT认证协议、HTTP走私与缓存投毒、模板注入与原型链污染',
    agentIds: [7, 8, 9, 11]
  },
  {
    key: 'web_deep',
    title: 'Web 深度漏洞与白盒挖掘模块',
    rangeLabel: '#13 ~ #18',
    badge: 'Web 深度',
    badgeType: 'web',
    desc: '模糊测试、白盒源码追踪、深度业务逻辑、反序列化链、补丁差异对比、同根弱点变体',
    agentIds: [13, 14, 15, 16, 17, 18]
  },
  {
    key: 'qa_report',
    title: '组合攻击链、质量复核与报告模块',
    rangeLabel: '#19 ~ #24',
    badge: '闭环必选',
    badgeType: 'core',
    desc: '组合链建模与验证(#19~#20)、常规/零日/链路三类质量复核(#21~#23)、三段式报告(#24)',
    agentIds: [19, 20, 21, 22, 23, 24]
  },
  {
    key: 'cloud',
    title: '云原生与容器集群安全模块',
    rangeLabel: '#25 ~ #28',
    badge: '云原生',
    badgeType: 'ext',
    desc: '云元数据与IAM权限(#25)、容器逃逸(#26)、K8s编排集群(#27)、无服务器函数(#28)',
    agentIds: [25, 26, 27, 28]
  },
  {
    key: 'mobile',
    title: '移动应用安全模块（安卓/苹果）',
    rangeLabel: '#29 ~ #31',
    badge: '移动端',
    badgeType: 'ext',
    desc: '安卓APK深度分析(#29)、苹果IPA深度分析(#30)、移动后端加密与签名分析(#31)',
    agentIds: [29, 30, 31]
  },
  {
    key: 'web3',
    title: '区块链与智能合约安全模块',
    rangeLabel: '#32 ~ #34',
    badge: 'Web3',
    badgeType: 'ext',
    desc: '智能合约代码审计(#32)、去中心化前端安全(#33)、跨链桥安全审计(#34)',
    agentIds: [32, 33, 34]
  },
  {
    key: 'llm',
    title: '大模型与智能体安全模块',
    rangeLabel: '#35 ~ #39',
    badge: 'AI 安全',
    badgeType: 'ext',
    desc: '提示词安全(#35)、工具调用(#36)、知识库向量投毒(#37)、交互协议(#38)、模型供应链(#39)',
    agentIds: [35, 36, 37, 38, 39]
  },
  {
    key: 'https',
    title: '传输加密与协议层安全模块',
    rangeLabel: '#40',
    badge: '传输协议',
    badgeType: 'ext',
    desc: 'TLS/HTTP3/QUIC/WebRTC 传输层加密与新协议安全评估(#40)',
    agentIds: [40]
  },
  {
    key: 'supply_chain',
    title: '软件与构建供应链安全模块',
    rangeLabel: '#45 ~ #47',
    badge: '供应链',
    badgeType: 'ext',
    desc: '开源包仓库供应链(#45)、CI/CD 持续集成流水线(#46)、容器镜像构建供应链(#47)',
    agentIds: [45, 46, 47]
  },
  {
    key: 'miniprogram',
    title: '微信小程序安全模块',
    rangeLabel: '#65',
    badge: '小程序',
    badgeType: 'ext',
    desc: '小程序客户端解包、隐藏接口还原、后端API越权与支付逻辑审计(#65)',
    agentIds: [65]
  },
  {
    key: 'post_exploit',
    title: '内网拓扑与横向安全评估模块',
    rangeLabel: '#41~#44, #61~#64',
    badge: '专项授权',
    badgeType: 'special',
    desc: 'AD域(#41)、驻留审计(#42)、内网横向(#43)、检测绕过(#44)、内网拓扑/提权/凭据/非网页服务(#61~#64)',
    agentIds: [41, 42, 43, 44, 61, 62, 63, 64],
    lockedByDefault: true
  },
  {
    key: 'kernel_native',
    title: '内核与虚拟化安全研究模块',
    rangeLabel: '#48 ~ #51',
    badge: '隔离虚机',
    badgeType: 'special',
    desc: 'Linux内核(#48)、Windows内核(#49)、虚拟化逃逸(#50)、处理器侧信道(#51)',
    agentIds: [48, 49, 50, 51],
    lockedByDefault: true
  },
  {
    key: 'firmware_hw',
    title: '固件与硬件安全研究模块',
    rangeLabel: '#52 ~ #55',
    badge: '物理实验',
    badgeType: 'special',
    desc: '底层引导固件(#52)、服务器带外管理(#53)、物联网嵌入式固件(#54)、硬件物理接口(#55)',
    agentIds: [52, 53, 54, 55],
    lockedByDefault: true
  },
  {
    key: 'ics',
    title: '工业控制系统安全评估模块',
    rangeLabel: '#56 ~ #58',
    badge: '强安全门禁',
    badgeType: 'special',
    desc: '工控协议评估(#56)、工控主机与人机界面(#57)、安全仪表系统只读核查(#58)',
    agentIds: [56, 57, 58],
    lockedByDefault: true
  },
  {
    key: 'c2_opsec',
    title: '远控基础设施与操作安全审计模块',
    rangeLabel: '#59 ~ #60',
    badge: '隔离设施',
    badgeType: 'special',
    desc: '远控基础设施合规审计(#59)、操作安全与归因审计(#60)',
    agentIds: [59, 60],
    lockedByDefault: true
  }
]

const SPECIAL_AGENT_IDS = new Set([41, 42, 43, 44, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63, 64])
const STANDARD_AGENT_IDS = Array.from({ length: 65 }, (_, i) => i + 1).filter((id) => !SPECIAL_AGENT_IDS.has(id))
const ALL_65_IDS = Array.from({ length: 65 }, (_, i) => i + 1)

const modulePresets = [
  { label: '全部 65 个 (#1 ~ #65)', ids: ALL_65_IDS },
  { label: 'Web 应用全量 (#1~#24, #40)', ids: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 40] },
  { label: '单点侦察 (#2)', ids: [2] },
  { label: '单点注入核查 (#3)', ids: [3] },
  { label: 'Web + 云原生 + 供应链', ids: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 40, 45, 46, 47] },
  { label: 'Web + AI 大模型', ids: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 19, 20, 21, 22, 23, 24, 35, 36, 37, 38, 39, 40] },
  { label: '全部常规（44 个）', ids: STANDARD_AGENT_IDS },
  { label: '清空自由单选', ids: [] }
]

const form = ref({
  name: '',
  targetUrl: '',
  targetIp: '',
  regionKey: 'CN-SH',
  complianceJurisdiction: 'CN',
  ciiTarget: false,
  authorizationRef: '',
  authorizedScope: '',
  authorizationConfirmed: false,
  selectedAgentIds: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 40] as number[],
  authorizeSpecialAgents: false,
  notes: '',
  // 灵活任务指令（可选，自动绑定到已选智能体）
  initialTaskPrompt: '',
  initialTargetScope: '',
  bypassDependencies: true,
  // 默认灵活手动控制：创建后保持待命，随时点选任意智能体执行/暂停/停止；也可选择授权目标驱动模式
  launchMode: 'manual' as 'manual' | 'objective-driven' | 'dispatch-selected' | 'auto-first-wave',
  objectiveTitle: '',
  objectiveCriteria: '',
  environmentReproductionRequired: false,
  autoGenerateLedger: false,
  ledgerEndpoints: '',
  ledgerVulnClasses: '',
  ledgerParamTypes: '',
  ledgerScope: '',
  // v2026.12.4 scope.json 评估模式与流量预算
  engagementMode: 'GRAY_BOX',
  maxParallel: 6,
  httpRps: 5,
  // 大模型与代理 IP 配置
  modelConfigId: null as number | null,
  fallbackModelId: null as number | null,
  proxyMode: 'DIRECT' as 'DIRECT' | 'PROFILE' | 'CUSTOM',
  proxyProfileId: null as number | null,
  proxyProtocol: 'HTTP',
  proxyHost: '',
  proxyPort: null as number | null,
  proxyUsername: '',
  proxyPassword: '',
  proxyBypassHosts: 'localhost,127.0.0.1',
  saveCustomProxy: false,
  customProxyName: '',
  // MCP 工具服务绑定
  mcpServerIds: [] as number[]
})

const selectedModelObj = computed(() => store.models.find((m) => m.id === form.value.modelConfigId))
const selectedFallbackModelObj = computed(() => store.models.find((m) => m.id === form.value.fallbackModelId))
const selectedProxyObj = computed(() => store.proxies.find((p) => p.id === form.value.proxyProfileId))
const selectedModelRecentlyReady = computed(() => !!selectedModelObj.value &&
  recentlyTested(selectedModelObj.value.lastTestStatus, 'SUCCESS', selectedModelObj.value.lastTestedAt) &&
  (selectedModelObj.value.provider === 'OLLAMA' || selectedModelObj.value.hasApiKey))
const selectedProxyRecentlyReady = computed(() => !!selectedProxyObj.value &&
  recentlyTested(selectedProxyObj.value.lastCheckStatus, 'REACHABLE', selectedProxyObj.value.lastCheckedAt))
const selectedFallbackRecentlyReady = computed(() => !!selectedFallbackModelObj.value &&
  recentlyTested(selectedFallbackModelObj.value.lastTestStatus, 'SUCCESS', selectedFallbackModelObj.value.lastTestedAt) &&
  (selectedFallbackModelObj.value.provider === 'OLLAMA' || selectedFallbackModelObj.value.hasApiKey))
const unverifiedSelectedMcpNames = computed(() => enabledMcpServers.value
  .filter((m) => form.value.mcpServerIds.includes(m.id) && !recentlyTested(m.lastTestStatus, 'SUCCESS', m.lastTestedAt))
  .map((m) => m.name))
const isAuthorizedRedTeam = computed(() => form.value.engagementMode === 'AUTHORIZED_RED_TEAM')

function onEngagementModeChange() {
  if (!isAuthorizedRedTeam.value) return
  form.value.launchMode = 'objective-driven'
  if (!form.value.objectiveTitle.trim()) {
    form.value.objectiveTitle = '在书面授权范围内完成目标系统攻击面、关键风险路径与防守检测覆盖验证并形成可复验闭环'
  }
  if (!form.value.objectiveCriteria.trim()) {
    form.value.objectiveCriteria = '1. 仅在授权范围和时间窗内执行；2. 每个问题必须包含完整脱敏 Payload、请求响应、预期与实际结果及清理步骤；3. Agent 真实产物、独立 QA 与最终交付门禁全部通过后才可标记目标达成。'
  }
}

function onReproductionChange() {
  if (form.value.environmentReproductionRequired) form.value.launchMode = 'objective-driven'
}

const selectedIdSet = computed(() => new Set(form.value.selectedAgentIds))
const selectedSpecialCount = computed(() => form.value.selectedAgentIds.filter((id) => SPECIAL_AGENT_IDS.has(id)).length)
const selectedCustomCount = computed(() => form.value.selectedAgentIds.filter((id) => id >= 1001).length)

const ordered65Agents = computed(() => {
  const byId = new Map<number, AgentSpec>()
  for (const a of allAgentSpecs.value) byId.set(a.id, a)
  return ALL_65_IDS.map((id) => {
    const spec = byId.get(id)
    const tc = store.getToolchainForAgent(id, spec?.toolchainProfile)
    return {
      id,
      name: agentNameZh(id, spec?.code || AGENT_NAME_ZH[id]),
      teamCode: spec?.team || '',
      team: spec ? teamZh(spec.team) : '',
      phase: spec?.phase || '',
      tools: tc?.candidateTools || [],
      special: SPECIAL_AGENT_IDS.has(id)
    }
  }).filter((item) => {
    if (agentTeamFilter.value !== 'ALL' && item.teamCode !== agentTeamFilter.value) return false
    if (!agentSearch.value.trim()) return true
    const q = agentSearch.value.trim().toLowerCase()
    return (`#${item.id} ${item.name} ${item.team} ${item.phase} ${item.tools.join(' ')}`).toLowerCase().includes(q)
  })
})

const distinctTeams = computed(() => {
  const map = new Map<string, string>()
  for (const a of allAgentSpecs.value) {
    if (!map.has(a.team)) map.set(a.team, teamZh(a.team))
  }
  return Array.from(map.entries())
})

function moduleSelectedCount(g: ModuleGroup) {
  return g.agentIds.filter((id) => selectedIdSet.value.has(id)).length
}

function isModuleFullySelected(g: ModuleGroup) {
  return moduleSelectedCount(g) === g.agentIds.length
}

function isModulePartiallySelected(g: ModuleGroup) {
  const c = moduleSelectedCount(g)
  return c > 0 && c < g.agentIds.length
}

function toggleModule(g: ModuleGroup) {
  const set = new Set(form.value.selectedAgentIds)
  if (isModuleFullySelected(g)) {
    for (const id of g.agentIds) {
      set.delete(id)
    }
  } else {
    for (const id of g.agentIds) set.add(id)
  }
  form.value.selectedAgentIds = Array.from(set).sort((a, b) => a - b)
}

function toggleSingleAgent(id: number) {
  const set = new Set(form.value.selectedAgentIds)
  if (set.has(id)) set.delete(id)
  else set.add(id)
  form.value.selectedAgentIds = Array.from(set).sort((a, b) => a - b)
}

const objectivePresets = [
  {
    label: 'Web / API 全链路鉴权与业务核查',
    title: '完成授权目标 Web 与 API 鉴权、业务逻辑与注入类风险全链路核查并形成脱敏复现证据闭环',
    criteria: '1. 完成资产与接口暴露面测绘；2. 逐项核验鉴权越权、参数注入与业务逻辑风险并留存脱敏请求/响应快照；3. 通过独立 QA 复核并输出交付级报告。',
    agentIds: [1, 2, 3, 4, 5, 6, 8, 10, 12, 19, 20, 21, 22, 23, 24, 40]
  },
  {
    label: '云原生 + 大模型接口边界验证',
    title: '验证云原生权限、容器集群与大模型/MCP 智能体接口安全边界并收敛至合规基线',
    criteria: '1. 完成云资产、容器配置与 AI 接口暴露面盘点；2. 验证提示词边界、工具调用白名单与租户隔离；3. 完成脱敏证据归档与三段式报告交付。',
    agentIds: [1, 2, 10, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 35, 36, 37, 38, 39, 40]
  },
  {
    label: '移动端/小程序与紫队防线覆盖验证',
    title: '完成移动端、小程序接口核查及紫队协同遥测覆盖评估并达成整改闭环',
    criteria: '1. 完成移动/小程序客户端与后端接口测绘；2. 验证接口签名、越权与传输加密合规；3. 校验安全防线覆盖与报告交付门禁。',
    agentIds: [1, 2, 4, 5, 8, 10, 19, 20, 21, 22, 23, 24, 29, 30, 31, 40, 65]
  }
]

function applyObjectivePreset(p: { title: string; criteria: string; agentIds: number[] }) {
  form.value.launchMode = 'objective-driven'
  form.value.objectiveTitle = p.title
  form.value.objectiveCriteria = p.criteria
  form.value.selectedAgentIds = [...p.agentIds].sort((a, b) => a - b)
}

function applyPreset(ids: number[]) {
  form.value.selectedAgentIds = Array.from(new Set(ids)).sort((a, b) => a - b)
}

function deriveActiveSignals(): string[] {
  const set = new Set<string>(['web_scoped'])
  for (const g of moduleGroups) {
    if (moduleSelectedCount(g) > 0) {
      set.add(g.key)
      if (g.key === 'cloud') set.add('k8s')
    }
  }
  return Array.from(set)
}

onMounted(async () => {
  const tasks: Promise<unknown>[] = []
  if (store.models.length === 0 || store.proxies.length === 0 || store.mcpServers.length === 0) {
    tasks.push(store.loadSettings())
  }
  if (store.toolchainProfiles.length === 0) {
    tasks.push(store.loadToolchainProfiles())
  }
  tasks.push(
    api.getSkillAgents().then((list) => {
      allAgentSpecs.value = list
    }).catch(() => {})
  )
  tasks.push(customAgentsApi.list().then((list) => {
    customAgentSpecs.value = list.filter((agent) => agent.enabled)
  }).catch((e: any) => {
    customAgentLoadError.value = e?.response?.data?.error || e?.message || '自定义智能体列表加载失败'
  }))
  await Promise.all(tasks)
  if (!form.value.modelConfigId) form.value.modelConfigId = defaultModelId.value
  if (!form.value.proxyProfileId) form.value.proxyProfileId = defaultProxyId.value
})

function toggleMcpServer(id: number) {
  const s = new Set(form.value.mcpServerIds)
  if (s.has(id)) s.delete(id)
  else s.add(id)
  form.value.mcpServerIds = Array.from(s)
}

async function askModelToPlan() {
  const message = planningDraft.value.trim()
  const selectedCustomIds = customAgentSpecs.value.filter((agent) => form.value.selectedAgentIds.includes(agent.agentId)).map((agent) => agent.agentId)
  if (!message) { planningError.value = '请先输入希望模型展开的任务。'; return }
  if (!form.value.modelConfigId) { planningError.value = '请先在上方选择可用的大模型配置。'; return }
  if (!form.value.targetUrl.trim() || !form.value.authorizedScope.trim()) {
    planningError.value = '请先填写已授权目标网址与范围，再发送给模型。'
    return
  }
  if (!form.value.authorizationConfirmed) {
    planningError.value = '请先确认已取得书面授权；模型不会替代授权确认。'
    return
  }
  if (selectedCustomIds.length > 55) {
    planningError.value = '模型规划候选上限为 120 个（内置 65 + 自定义最多 55）；请先缩小下方已勾选自定义智能体范围。'
    return
  }
  planningBusy.value = true
  planningError.value = ''
  try {
    const result = await missionDialogueApi.plan({
      modelConfigId: form.value.modelConfigId,
      message,
      targetUrl: form.value.targetUrl.trim(),
      authorizedScope: form.value.authorizedScope.trim(),
      authorizationRef: form.value.authorizationRef.trim(),
      candidateAgentIds: [...ALL_65_IDS, ...selectedCustomIds],
      priorPlanId: planningContextIsCurrent.value && lastSuccessfulPlanId.value ? lastSuccessfulPlanId.value : undefined
    })
    planningTurns.value.push({ role: 'USER', content: message })
    planningResult.value = result
    if (result.modelStatus === 'RESPONDED' && result.reply?.trim()) {
      planningContext.value = currentPlanningContext()
      if (result.planId) lastSuccessfulPlanId.value = result.planId
      planningTurns.value.push({ role: 'ASSISTANT', content: result.reply, modelUsed: result.modelUsed })
      if (!form.value.objectiveTitle.trim()) form.value.objectiveTitle = message.slice(0, 300)
      if (!form.value.initialTaskPrompt.trim()) form.value.initialTaskPrompt = message
      form.value.launchMode = 'objective-driven'
      planningDraft.value = ''
    }
  } catch (e: any) {
    planningError.value = e?.response?.data?.error || e?.message || '模型规划请求失败；没有收到模型回复。'
  } finally {
    planningBusy.value = false
  }
}

function applyModelSuggestion() {
  if (planningResult.value?.modelStatus !== 'RESPONDED' || !planningContextIsCurrent.value) return
  const validIds = new Set<number>([...ALL_65_IDS, ...customAgentSpecs.value.map((agent) => agent.agentId)])
  const suggested = (planningResult.value.suggestedAgentIds || []).filter((id) => validIds.has(id))
  if (!suggested.length) return
  const selected = new Set<number>([1, 2, ...suggested])
  for (const agent of customAgentSpecs.value) {
    if (selected.has(agent.agentId)) agent.dependsOnIds.forEach((id) => selected.add(id))
  }
  form.value.selectedAgentIds = [...selected].sort((a, b) => a - b)
  form.value.launchMode = 'objective-driven'
  planningContext.value = currentPlanningContext()
}

function discardPlanningResult() {
  planningResult.value = null
  planningContext.value = ''
  lastSuccessfulPlanId.value = null
  planningTurns.value = []
  planningError.value = ''
}

function ledgerLines(value: string): string[] {
  return [...new Set(value.split(/\r?\n/).map((line) => line.trim()).filter(Boolean))]
}

function onRegionChange() {
  const preset = store.geoPresets.find((g) => g.key === form.value.regionKey)
  if (preset) {
    form.value.complianceJurisdiction = preset.defaultJurisdiction
  }
}

function goSettings(tab: 'models' | 'proxies' | 'mcp') {
  emit('close')
  router.push({ path: '/settings', query: { tab } })
}

async function testChosenProxy() {
  testingProxy.value = true
  proxyTestRes.value = null
  try {
    if (form.value.proxyMode === 'PROFILE' && form.value.proxyProfileId) {
      proxyTestRes.value = await api.testProxy(form.value.proxyProfileId)
      await store.loadSettings()
    } else if (form.value.proxyMode === 'CUSTOM') {
      proxyTestRes.value = await api.testProxyDraft({
        protocol: form.value.proxyProtocol,
        host: form.value.proxyHost,
        port: Number(form.value.proxyPort)
      })
    }
  } catch (e: any) {
    proxyTestRes.value = {
      success: false,
      status: 'UNREACHABLE',
      latencyMs: 0,
      message: e?.response?.data?.error || e.message || '代理测通失败',
      endpointTested: '',
      testedAt: new Date().toISOString()
    }
  } finally {
    testingProxy.value = false
  }
}

async function launchTask() {
  if ((form.value.environmentReproductionRequired || lastSuccessfulPlanId.value) && !form.value.authorizationConfirmed) {
    errorMsg.value = '题目环境复刻或模型规划任务必须先确认书面授权、目标范围与停止条件。'
    return
  }
  if (lastSuccessfulPlanId.value && !planningContextIsCurrent.value) {
    errorMsg.value = '模型规划后目标、授权范围或模型配置已变化；请重新规划，或丢弃旧建议后手动创建。'
    return
  }
  if (planningResult.value?.modelStatus === 'RESPONDED' && !planningResult.value.planId) {
    errorMsg.value = '模型回复缺少服务端可验证的计划编号，不能接续到新任务；请重新规划或丢弃旧建议。'
    return
  }
  if (!form.value.name.trim() || !form.value.targetUrl.trim()) {
    errorMsg.value = '请填写任务名称和已授权的目标网址'
    return
  }
  if (!form.value.authorizedScope.trim()) {
    errorMsg.value = '请填写真实的授权测试范围清单，平台不会使用示例目标代替授权范围'
    return
  }
  if (!form.value.modelConfigId && form.value.launchMode !== 'manual') {
    errorMsg.value = '自动调度需要明确选择主执行模型；未在最近 24 小时内测试成功的模型不会自动选中。纯手动任务可不绑定模型'
    return
  }
  if (form.value.autoGenerateLedger && (
    !ledgerLines(form.value.ledgerEndpoints).length ||
    !ledgerLines(form.value.ledgerVulnClasses).length ||
    !ledgerLines(form.value.ledgerParamTypes).length ||
    !form.value.ledgerScope.trim()
  )) {
    errorMsg.value = '预生成任务账本前，请逐项填写真实端点、漏洞分类、请求方式和测试边界；留空不会使用示例数据'
    return
  }
  if (form.value.launchMode === 'objective-driven' && !form.value.objectiveTitle.trim()) {
    errorMsg.value = '在「授权目标驱动模式」下，请填写清晰的评估目标（或点击下方目标预设一键填入）'
    return
  }
  if (form.value.environmentReproductionRequired && form.value.launchMode !== 'objective-driven') {
    errorMsg.value = '题目环境复刻流程必须使用目标驱动模式，先完成信息收集、逆向产物与复刻验收。'
    return
  }
  if (form.value.environmentReproductionRequired && !form.value.objectiveCriteria.trim()) {
    errorMsg.value = '题目环境复刻流程请填写真实、可核验的环境还原与后续任务验收标准。'
    return
  }
  if (isAuthorizedRedTeam.value) {
    if (form.value.launchMode !== 'objective-driven') {
      errorMsg.value = '授权红队模式必须使用「授权目标驱动模式」'
      return
    }
    if (!form.value.authorizationConfirmed) {
      errorMsg.value = '授权红队模式必须勾选书面授权、目标范围与停止条件确认'
      return
    }
    if (form.value.authorizationRef.trim().length < 6 || !form.value.authorizedScope.trim()) {
      errorMsg.value = '授权红队模式必须填写可审计的授权编号和明确的目标范围'
      return
    }
    if (form.value.objectiveCriteria.trim().length < 30) {
      errorMsg.value = '授权红队模式必须填写不少于 30 字的可验证验收标准'
      return
    }
  }
  if (form.value.selectedAgentIds.length === 0) {
    errorMsg.value = '请至少勾选 1 个协作智能体（支持 #1 ~ #65 任意单选或多选）'
    return
  }
  if (selectedCustomCount.value > 0) {
    if (!form.value.authorizationConfirmed || form.value.authorizationRef.trim().length < 6) {
      errorMsg.value = '使用自定义智能体需勾选书面授权确认，并填写至少 6 字符的授权编号'
      return
    }
    for (const id of form.value.selectedAgentIds.filter((value) => value >= 1001)) {
      const agent = customAgentSpecs.value.find((item) => item.agentId === id)
      if (!agent) {
        errorMsg.value = `自定义智能体 #${id} 已停用或不存在，请刷新任务面板`
        return
      }
      const missing = agent.dependsOnIds.filter((depId) => !form.value.selectedAgentIds.includes(depId))
      if (missing.length) {
        errorMsg.value = `自定义智能体 #${id} 需要一并选中上游 ${missing.map((depId) => `#${depId}`).join('、')}`
        return
      }
    }
  }
  if (form.value.proxyMode === 'PROFILE' && !form.value.proxyProfileId) {
    errorMsg.value = '请从代理池选择一个代理 IP 节点，或切换为直连/自定义代理模式'
    return
  }
  if (form.value.proxyMode === 'CUSTOM' && (!form.value.proxyHost.trim() || !form.value.proxyPort)) {
    errorMsg.value = '请填写自定义代理主机 IP 和端口号'
    return
  }

  submitting.value = true
  errorMsg.value = ''
  try {
    const hasInitialDirective = form.value.initialTaskPrompt.trim().length > 0 || form.value.initialTargetScope.trim().length > 0
    const agentDirectives = hasInitialDirective
      ? form.value.selectedAgentIds.map((aid) => ({
          agentId: aid,
          customTaskPrompt: form.value.initialTaskPrompt.trim() || undefined,
          customTargetScope: form.value.initialTargetScope.trim() || undefined,
          bypassDependencies: aid >= 1001 ? false : form.value.bypassDependencies
        }))
      : []

    const run = await api.createRun({
      name: form.value.name,
      targetUrl: form.value.targetUrl.trim(),
      targetIp: form.value.targetIp,
      regionKey: form.value.regionKey,
      complianceJurisdiction: form.value.complianceJurisdiction,
      ciiTarget: form.value.ciiTarget,
      authorizationRef: form.value.authorizationRef.trim(),
      authorizedScope: form.value.authorizedScope.trim(),
      activeSignals: deriveActiveSignals(),
      selectedAgentIds: form.value.selectedAgentIds,
      authorizeSpecialAgents: form.value.authorizeSpecialAgents,
      authorizationConfirmed: form.value.authorizationConfirmed,
      notes: form.value.notes,
      modelConfigId: form.value.modelConfigId,
      fallbackModelIds: form.value.fallbackModelId ? [form.value.fallbackModelId] : [],
      proxyMode: form.value.proxyMode,
      proxyProfileId: form.value.proxyMode === 'PROFILE' ? form.value.proxyProfileId : null,
      proxyProtocol: form.value.proxyMode === 'CUSTOM' ? form.value.proxyProtocol : null,
      proxyHost: form.value.proxyMode === 'CUSTOM' ? form.value.proxyHost : null,
      proxyPort: form.value.proxyMode === 'CUSTOM' ? Number(form.value.proxyPort) : null,
      proxyUsername: form.value.proxyMode === 'CUSTOM' ? form.value.proxyUsername : null,
      proxyPassword: form.value.proxyMode === 'CUSTOM' ? form.value.proxyPassword : null,
      proxyBypassHosts: form.value.proxyMode === 'CUSTOM' ? form.value.proxyBypassHosts : null,
      saveCustomProxy: form.value.proxyMode === 'CUSTOM' ? form.value.saveCustomProxy : false,
      customProxyName: form.value.proxyMode === 'CUSTOM' ? form.value.customProxyName : null,
      mcpServerIds: form.value.mcpServerIds,
      engagementMode: form.value.engagementMode,
      maxParallel: Number(form.value.maxParallel) || 6,
      httpRps: Number(form.value.httpRps) || 5,
      executionMode:
        form.value.launchMode === 'objective-driven'
          ? 'OBJECTIVE_DRIVEN'
          : form.value.launchMode === 'auto-first-wave'
            ? 'GUIDED_WAVE'
            : 'MANUAL',
      objectiveTitle: form.value.objectiveTitle.trim() || null,
      objectiveCriteria: form.value.objectiveCriteria.trim() || null,
      environmentReproductionRequired: form.value.environmentReproductionRequired,
      agentDirectives
    })

    if (lastSuccessfulPlanId.value && planningContextIsCurrent.value) {
      try {
        await missionDialogueApi.importPrelaunchPlan(run.id, lastSuccessfulPlanId.value)
      } catch (e: any) {
        const reason = e?.response?.data?.error || e?.message || '未能导入发起前规划'
        sessionStorage.setItem(`canjian-run-notice-${run.id}`, `任务已创建，但发起前对话未能导入：${reason}。请在对话页重新发送。`)
      }
    }

    if (form.value.autoGenerateLedger) {
      await api.generateLedgerCells(run.id, {
        endpoints: ledgerLines(form.value.ledgerEndpoints),
        vulnClasses: ledgerLines(form.value.ledgerVulnClasses),
        paramTypes: ledgerLines(form.value.ledgerParamTypes),
        scope: form.value.ledgerScope.trim()
      })
    }

    // OBJECTIVE_DRIVEN is started by the backend as part of run creation so API and UI
    // launches have identical behavior.  Do not issue a second request that could race.
    if (form.value.launchMode === 'auto-first-wave') {
      await api.advanceRunWave(run.id)
    } else if (form.value.launchMode === 'dispatch-selected') {
      const builtinIds = form.value.selectedAgentIds.filter((id) => id < 1001)
      if (builtinIds.length) {
        await api.batchAgentAction(run.id, {
          agentIds: builtinIds,
          action: 'DISPATCH',
          customTaskPrompt: form.value.initialTaskPrompt.trim() || undefined,
          customTargetScope: form.value.initialTargetScope.trim() || undefined,
          bypassDependencies: true
        })
      }
      for (const id of form.value.selectedAgentIds.filter((value) => value >= 1001)) {
        const custom = customAgentSpecs.value.find((item) => item.agentId === id)
        if (custom && custom.dependsOnIds.length === 0) {
          await api.executeAgentAction(run.id, id, { action: 'DISPATCH', bypassDependencies: false })
        }
      }
    }

    await Promise.all([store.loadRuns(), store.loadOverview(), store.loadSettings()])
    store.setRunFilter(run.id)
    emit('launched', run.id)
    emit('close')
    const firstAgent = form.value.selectedAgentIds[0]
    router.push({ path: `/runs/${run.id}`, query: { tab: 'agents', ...(firstAgent ? { agentId: String(firstAgent) } : {}) } })
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '发起任务失败'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="modal-backdrop" @click.self="emit('close')">
    <div class="modal-panel" style="max-width: 900px">
      <div class="glass-card-header">
        <h3 class="glass-card-title">
          <Rocket :size="16" color="#38bdf8" />
          任务发起（授权确认、大模型与 MCP 工具服务、代理出口、#1~#65 全量编排）
        </h3>
        <button class="btn btn-sm" @click="emit('close')"><X :size="15" /></button>
      </div>

      <div class="launch-body">
        <div class="info-banner">
          <ShieldCheck :size="15" color="#34d399" />
          <span>创建后将在 <span class="mono">data/workspaces/</span> 生成共享工作区与 <span class="mono">runtime-config.json</span>，初始化 65 智能体依赖图并进入调度编排台。</span>
        </div>
        <div class="info-banner dependency-warning">
          <Plug :size="15" />
          <span>模型、代理、MCP 在此仅是配置，启用不代表可用。仅最近 24 小时连通测试成功的模型/代理可能自动选中；请确认模型 Worker 与客户端节点就绪。MCP 均需主动绑定。</span>
        </div>

        <div v-if="errorMsg" class="err-box">{{ errorMsg }}</div>

        <div class="grid-2">
          <div class="field">
            <label>测试任务名称 *</label>
            <input class="input" v-model="form.name" placeholder="请输入本次授权任务名称" />
          </div>
          <div class="field">
            <label>授权凭据/合同编号</label>
            <input class="input mono" v-model="form.authorizationRef" />
          </div>
        </div>

        <div class="grid-2">
          <div class="field">
            <label>授权目标网址 *</label>
            <input class="input mono" v-model="form.targetUrl" placeholder="请输入本次已授权的目标网址" />
          </div>
          <div class="field">
            <label>目标服务器地址（IP）</label>
            <input class="input mono" v-model="form.targetIp" placeholder="可选：请输入真实目标 IP" />
          </div>
        </div>

        <div class="grid-2">
          <div class="field">
            <label>目标所属地区（自动绑定态势地图坐标）</label>
            <select class="select" v-model="form.regionKey" @change="onRegionChange">
              <option v-for="g in store.geoPresets" :key="g.key" :value="g.key">{{ g.label }}</option>
            </select>
          </div>
          <div class="field">
            <label>合规管辖区与关键信息基础设施</label>
            <div style="display:flex;gap:10px;align-items:center">
              <select class="select" v-model="form.complianceJurisdiction" style="flex:1">
                <option value="CN">中国大陆（网安法/数安法）</option>
                <option value="US">美国（授权研究安全港）</option>
                <option value="EU">欧盟（GDPR/NIS2）</option>
                <option value="UK">英国</option>
                <option value="SG">新加坡</option>
                <option value="JP">日本</option>
                <option value="KR">韩国</option>
                <option value="AU">澳大利亚</option>
                <option value="IN">印度</option>
              </select>
              <label style="display:flex;align-items:center;gap:5px;font-size:12px;white-space:nowrap;cursor:pointer">
                <input type="checkbox" v-model="form.ciiTarget" /> 关键基础设施
              </label>
            </div>
          </div>
        </div>

        <div class="grid-2">
          <div class="field">
            <label>评估模式（写入 scope.json 授权契约）</label>
            <select class="select" v-model="form.engagementMode" @change="onEngagementModeChange">
              <option value="AUTHORIZED_RED_TEAM">授权红队目标模式（AUTHORIZED_RED_TEAM · 证据门禁）</option>
              <option value="GRAY_BOX">灰盒评估（GRAY_BOX · 推荐）</option>
              <option value="BLACK_BOX">黑盒评估（BLACK_BOX）</option>
              <option value="WHITE_BOX">白盒源码审计（WHITE_BOX）</option>
              <option value="PURPLE_TEAM">紫队协同演练（PURPLE_TEAM）</option>
              <option value="CONFIG_REVIEW">配置核查（CONFIG_REVIEW）</option>
              <option value="RETEST">修复回归复测（RETEST）</option>
            </select>
          </div>
          <div class="field">
            <label>范围流量预算（并发上限 / HTTP 速率上限 RPS）</label>
            <div style="display:flex;gap:8px;align-items:center">
              <input class="input mono" type="number" min="1" max="32" v-model.number="form.maxParallel" placeholder="并发" style="flex:1" />
              <span style="font-size:11.5px;color:var(--text-muted)">并发</span>
              <input class="input mono" type="number" min="1" max="100" v-model.number="form.httpRps" placeholder="HTTP RPS" style="flex:1" />
              <span style="font-size:11.5px;color:var(--text-muted)">HTTP/s</span>
            </div>
          </div>
        </div>

        <div v-if="isAuthorizedRedTeam || selectedCustomCount > 0" class="special-auth-box">
          <label style="display:flex;align-items:flex-start;gap:8px;cursor:pointer;font-size:12px;color:var(--sev-medium);line-height:1.55">
            <input type="checkbox" v-model="form.authorizationConfirmed" style="margin-top:3px" />
            <span>
              <b>{{ isAuthorizedRedTeam ? '授权红队任务确认' : '自定义智能体任务授权确认' }}：</b>我确认已取得书面授权，目标、时间窗、允许动作和停止条件均已明确；平台仅在上述范围内调配 Agent。任何问题必须附真实脱敏复现包，运行中 Agent 不会被自动伪造为完成。
            </span>
          </label>
        </div>

        <!-- ==================== 大模型接入与代理 IP 配置区 ==================== -->
        <div class="runtime-section">
          <div class="runtime-section-head">
            <div style="display:flex;align-items:center;gap:7px;font-weight:700;font-size:13px;color:var(--text-primary)">
              <Cpu :size="15" color="var(--accent-cyan)" />
              大模型执行引擎、MCP 工具服务与代理 IP 出口配置
            </div>
            <div style="display:flex;gap:8px;flex-wrap:wrap">
              <button class="btn btn-sm" type="button" @click="goSettings('models')">
                <SlidersHorizontal :size="12" /> 管理接入模型
              </button>
              <button class="btn btn-sm" type="button" @click="goSettings('mcp')">
                <Plug :size="12" /> 管理 MCP 工具
              </button>
              <button class="btn btn-sm" type="button" @click="goSettings('proxies')">
                <Network :size="12" /> 管理代理池
              </button>
            </div>
          </div>

          <div class="grid-2">
            <div class="field">
              <label>主执行大模型（驱动 65 智能体协作推理）</label>
              <select class="select" v-model="form.modelConfigId">
                <option :value="null">-- 不绑定模型（仅适用于纯手动任务） --</option>
                <option v-for="m in enabledModels" :key="m.id" :value="m.id">
                  {{ m.defaultConfig ? '★ ' : '' }}{{ m.name }} ｜ {{ modelProviderZh(m.provider) }} ｜ {{ m.modelId }}（{{ connectivityStatusZh(m.lastTestStatus) }} · {{ m.provider === 'OLLAMA' ? '免密钥' : m.hasApiKey ? '密钥已配' : '未填密钥' }}）
                </option>
              </select>
            </div>
            <div class="field">
              <label>备选降级模型（主模型限流/故障时自动切换）</label>
              <select class="select" v-model="form.fallbackModelId">
                <option :value="null">-- 不配置备选模型 --</option>
                <option v-for="m in enabledModels" :key="m.id" :value="m.id">
                  {{ m.name }} ｜ {{ m.modelId }} ｜ {{ connectivityStatusZh(m.lastTestStatus) }}
                </option>
              </select>
            </div>
          </div>
          <div v-if="selectedModelObj" class="hint-line">
            <span>接口：<span class="mono">{{ selectedModelObj.baseUrl }}</span></span>
            <span>·</span>
            <span>连通状态：{{ connectivityStatusZh(selectedModelObj.lastTestStatus) }}</span>
            <span v-if="selectedModelObj.provider !== 'OLLAMA' && !selectedModelObj.hasApiKey" style="color:#fbbf24">
              · 提示：尚未填写 API 密钥，可点右上角「管理接入模型」填入
            </span>
          </div>
          <div v-if="selectedModelObj && !selectedModelRecentlyReady" class="readiness-warning">
            当前主模型最近 24 小时内没有成功连通记录，或密钥未配置。您是手动选择该配置；任务可创建，但实际推理可能无法启动。请先到设置页测试并确认 Worker 就绪。
          </div>
          <div v-if="!form.modelConfigId && form.launchMode === 'manual'" class="readiness-warning">
            当前仅创建人工管理的任务与工作区，不绑定模型，也不会自动执行模型推理。
          </div>
          <div v-if="selectedFallbackModelObj && !selectedFallbackRecentlyReady" class="readiness-warning">
            当前备选模型最近 24 小时内没有成功连通记录，或密钥未配置；主模型故障时可能无法降级切换。
          </div>

          <div class="field" style="margin-top:4px">
            <label>任务代理 IP 配置（支持直连 / 选用代理池 / 临时手动输入代理 IP）</label>
            <div class="proxy-mode-tabs">
              <button
                type="button"
                class="pm-btn"
                :class="{ active: form.proxyMode === 'DIRECT' }"
                @click="form.proxyMode = 'DIRECT'; proxyTestRes = null"
              >
                直连模式（不使用代理）
              </button>
              <button
                type="button"
                class="pm-btn"
                :class="{ active: form.proxyMode === 'PROFILE' }"
                @click="form.proxyMode = 'PROFILE'; proxyTestRes = null"
              >
                从代理池选择 IP（{{ enabledProxies.length }} 节点）
              </button>
              <button
                type="button"
                class="pm-btn"
                :class="{ active: form.proxyMode === 'CUSTOM' }"
                @click="form.proxyMode = 'CUSTOM'; proxyTestRes = null"
              >
                手动临时填写代理 IP
              </button>
            </div>
          </div>

          <div v-if="form.proxyMode === 'PROFILE'" class="proxy-subbox">
            <div style="display:flex;gap:8px;align-items:center">
              <select class="select" v-model="form.proxyProfileId" style="flex:1">
                <option :value="null">-- 请选择代理 IP 节点 --</option>
                <option v-for="p in enabledProxies" :key="p.id" :value="p.id">
                  {{ p.defaultConfig ? '★ ' : '' }}{{ p.name }} ｜ {{ p.protocol }}://{{ p.host }}:{{ p.port }}（{{ p.exitRegion || '自定义出口' }} · {{ connectivityStatusZh(p.lastCheckStatus) }}）
                </option>
              </select>
              <button class="btn btn-sm btn-emerald" type="button" :disabled="testingProxy || !form.proxyProfileId" @click="testChosenProxy">
                <Wifi :size="13" /> {{ testingProxy ? '测通中...' : '测通代理' }}
              </button>
            </div>
            <div v-if="selectedProxyObj" class="hint-line">
              <span>出口：{{ selectedProxyObj.exitRegion || '-' }}</span>
              <span>·</span>
              <span>免代理：<span class="mono">{{ selectedProxyObj.bypassHosts || '无' }}</span></span>
              <span v-if="selectedProxyObj.username">· 账号：<span class="mono">{{ selectedProxyObj.username }}</span></span>
            </div>
            <div v-if="selectedProxyObj && !selectedProxyRecentlyReady" class="readiness-warning">
              当前代理最近 24 小时内没有可达记录。您可继续手动使用，但应先测试出口连通性。
            </div>
          </div>

          <div v-if="form.proxyMode === 'CUSTOM'" class="proxy-subbox">
            <div class="grid-proxy-main">
              <div class="field">
                <label>代理协议</label>
                <select class="select" v-model="form.proxyProtocol">
                  <option value="HTTP">HTTP</option>
                  <option value="HTTPS">HTTPS</option>
                  <option value="SOCKS5">SOCKS5</option>
                </select>
              </div>
              <div class="field">
                <label>代理主机 / IP 地址 *</label>
                <input class="input mono" v-model="form.proxyHost" placeholder="127.0.0.1 或代理网关 IP" />
              </div>
              <div class="field">
                <label>端口 *</label>
                <input class="input mono" type="number" min="1" max="65535" v-model.number="form.proxyPort" placeholder="8080" />
              </div>
              <div class="field" style="justify-content:flex-end">
                <button class="btn btn-sm btn-emerald" type="button" :disabled="testingProxy" @click="testChosenProxy" style="height:36px">
                  <Wifi :size="13" /> {{ testingProxy ? '测通中' : '测通 IP' }}
                </button>
              </div>
            </div>

            <div class="grid-3-sm">
              <div class="field">
                <label>代理用户名（可选）</label>
                <input class="input mono" v-model="form.proxyUsername" placeholder="无认证留空" />
              </div>
              <div class="field">
                <label>代理密码（可选）</label>
                <input class="input mono" type="password" v-model="form.proxyPassword" placeholder="无认证留空" />
              </div>
              <div class="field">
                <label>免代理白名单</label>
                <input class="input mono" v-model="form.proxyBypassHosts" placeholder="localhost,127.0.0.1" />
              </div>
            </div>

            <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap">
              <label style="display:flex;align-items:center;gap:6px;font-size:12px;cursor:pointer">
                <input type="checkbox" v-model="form.saveCustomProxy" />
                同时保存到代理 IP 节点池（方便后续任务复用）
              </label>
              <input
                v-if="form.saveCustomProxy"
                class="input"
                style="flex:1;min-width:180px"
                v-model="form.customProxyName"
                placeholder="给该代理节点起个中文名（例如：上海专线出口）"
              />
            </div>
          </div>

          <div v-if="proxyTestRes" class="proxy-test-res" :class="proxyTestRes.success ? 'ok' : 'err'">
            <b>{{ proxyTestRes.success ? '✓ 代理连通正常' : '✕ 代理连接失败' }}</b>：{{ proxyTestRes.message }}
          </div>

          <!-- MCP Tool Server Selector -->
          <div class="field" style="margin-top:4px">
            <label>绑定 MCP 安全工具服务（供各智能体按工具画像调用，已选 {{ form.mcpServerIds.length }} / {{ enabledMcpServers.length }}）</label>
            <div class="mcp-chips-grid" v-if="enabledMcpServers.length">
              <label
                v-for="m in enabledMcpServers"
                :key="m.id"
                class="mcp-chip"
                :class="{ checked: form.mcpServerIds.includes(m.id) }"
                @click.prevent="toggleMcpServer(m.id)"
              >
                <input type="checkbox" :checked="form.mcpServerIds.includes(m.id)" />
                <div class="mc-info">
                  <div class="mc-name">{{ m.name }}</div>
                  <div class="mc-sub mono">{{ m.transportType }} · {{ m.code }} · {{ connectivityStatusZh(m.lastTestStatus) }}</div>
                </div>
              </label>
            </div>
            <div v-else class="hint-line">
              尚未启用 MCP 工具服务，可点击右上角「管理 MCP 工具」配置（支持 STDIO / SSE / Streamable HTTP）。
            </div>
            <div v-if="unverifiedSelectedMcpNames.length" class="readiness-warning">
              已主动绑定最近 24 小时内未测试成功的 MCP：{{ unverifiedSelectedMcpNames.join('、') }}。相关工具调用可能失败，请先测试服务并确认实际依赖已启动。
            </div>
          </div>
        </div>

        <div class="field">
          <label>授权测试范围清单 *（每行一个主机名或主机级网址；路径级范围暂不支持）</label>
          <textarea class="textarea mono" rows="2" v-model="form.authorizedScope" placeholder="请输入书面授权中的真实主机范围，不会自动填入示例"></textarea>
        </div>

        <section class="mission-planning-box" aria-label="自然语言任务规划对话">
          <div class="mission-planning-head">
            <div>
              <strong><MessageSquareText :size="15" /> 用自然语言告诉大模型要展开什么任务</strong>
              <p>先让已配置的大模型分析目标、建议智能体；您确认建议及授权范围后再创建任务。这里不会执行测试或自动扩大范围。</p>
            </div>
            <span class="pill pill-cyan">发起前规划</span>
          </div>
          <label v-if="!isAuthorizedRedTeam && selectedCustomCount === 0" class="planning-confirm">
            <input type="checkbox" v-model="form.authorizationConfirmed" /> 我确认已取得本目标的书面授权，范围与停止条件明确
          </label>
          <div v-if="planningTurns.length" class="planning-history">
            <div v-for="(turn, index) in planningTurns" :key="index" class="planning-turn" :class="turn.role.toLowerCase()">
              <div class="planning-role">{{ turn.role === 'USER' ? '您' : `大模型${turn.modelUsed ? ` · ${turn.modelUsed}` : ''}` }}</div>
              <div class="planning-text">{{ turn.content }}</div>
            </div>
          </div>
          <textarea class="textarea" v-model="planningDraft" rows="3" maxlength="4000"
            placeholder="描述授权目标、已有资料、希望先做的信息收集，以及是否需要在题目环境中还原/复刻服务与依赖。"></textarea>
          <div class="planning-send-row">
            <span>当前模型：{{ selectedModelObj?.name || '未选择' }}；候选池包含内置 #1~#65 与下方已勾选的自定义智能体，专项节点仍受门禁限制。</span>
            <button type="button" class="btn btn-sm btn-emerald" :disabled="planningBusy" @click="askModelToPlan"><Send :size="13" /> {{ planningBusy ? '模型分析中…' : '发送并获取模型建议' }}</button>
          </div>
          <div v-if="planningError" class="planning-error">{{ planningError }}</div>
          <div v-if="planningResult" class="planning-result">
            <b :class="planningResult.modelStatus === 'RESPONDED' ? 'ok' : 'failed'">{{ planningResult.modelStatus === 'RESPONDED' ? '已收到真实模型回复' : `模型未回复：${planningResult.modelStatus}` }}</b>
            <span v-if="planningResult.stage">· {{ planningResult.stage }}</span>
            <div v-for="(warning, index) in planningResult.warnings || []" :key="index" class="planning-warning">{{ warning }}</div>
            <div v-if="planningResult.modelStatus === 'RESPONDED' && planningResult.suggestedAgentIds?.length" class="planning-suggestions">
              <span>建议智能体：{{ planningResult.suggestedAgentIds.map((id) => `#${id}`).join('、') }}</span>
              <button type="button" class="btn btn-sm" :disabled="!planningContextIsCurrent" @click="applyModelSuggestion">采纳建议到下方候选清单</button>
            </div>
            <div v-if="!planningContextIsCurrent && planningResult.modelStatus === 'RESPONDED'" class="planning-warning">目标、范围、授权编号或模型配置已变化；这轮建议不能直接采纳或接续到新任务。</div>
            <div v-if="lastSuccessfulPlanId && planningResult.modelStatus !== 'RESPONDED'" class="planning-warning">本轮模型未回复；之前真实成功的规划链仍可在授权范围不变时导入新任务。</div>
            <button v-if="lastSuccessfulPlanId" type="button" class="btn btn-sm" @click="discardPlanningResult">丢弃已保存的模型规划，改为手动创建</button>
          </div>
          <label class="planning-reproduction">
            <input type="checkbox" v-model="form.environmentReproductionRequired" @change="onReproductionChange" />
            <span><b>题目/靶场环境复刻流程</b>：信息收集后先由逆向相关智能体还原服务、依赖与关键行为；后端自动加入 #900 逆向与 #901 独立复刻验收节点，只有真实产物和对照证据通过验收，才进入后续专项测试。此模式必须使用目标驱动编排。</span>
          </label>
          <p class="planning-footnote">该对话仅为发起前规划，关闭窗口不会保存；创建后的持久化对话请在任务详情“与模型对话 / 增补智能体”中继续。模型建议不等于任务执行或完成。</p>
        </section>

        <!-- ==================== 65 智能体全量选择区（#1 ~ #65 无遗漏） ==================== -->
        <div class="agents-picker-box">
          <div class="picker-head">
            <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">
              <strong style="font-size:13px;color:var(--text-primary)">协作智能体模块与全量清单（完整覆盖 #1 ~ #65 · 附所需检测工具说明）</strong>
              <span class="pill pill-cyan mono">已选 {{ form.selectedAgentIds.length }} 个（内置 65 + 自定义 {{ customAgentSpecs.length }}）</span>
              <span v-if="selectedSpecialCount > 0" class="pill pill-amber mono">含专项门禁 {{ selectedSpecialCount }} 个</span>
            </div>

            <div class="view-switch">
              <button type="button" class="vs-btn" :class="{ active: selectionTab === 'agents' }" @click="selectionTab = 'agents'">
                全部 #1 ~ #65 逐一选择（65 个）
              </button>
              <button type="button" class="vs-btn" :class="{ active: selectionTab === 'modules' }" @click="selectionTab = 'modules'">
                按 17 业务模块批量勾选
              </button>
            </div>
          </div>

          <div class="preset-row">
            <span style="font-size:11.5px;color:var(--text-muted)">快速选择：</span>
            <button
              v-for="p in modulePresets"
              :key="p.label"
              type="button"
              class="btn btn-sm"
              @click="applyPreset(p.ids)"
            >
              {{ p.label }}
            </button>
          </div>

          <!-- View 1 (DEFAULT): Complete #1 ~ #65 Agent Roster individually selectable -->
          <div v-if="selectionTab === 'agents'" class="single-agent-panel">
            <div style="display:flex;gap:8px;align-items:center;margin-bottom:8px;flex-wrap:wrap">
              <input class="input" v-model="agentSearch" placeholder="按编号（如 1、25、45、65）或中文名称搜索 #1 ~ #65..." style="flex:1;min-width:220px" />
              <select class="select" v-model="agentTeamFilter" style="min-width:155px">
                <option value="ALL">全部 17 专业团队</option>
                <option v-for="[code, label] in distinctTeams" :key="code" :value="code">{{ label }}</option>
              </select>
              <span class="mono" style="font-size:11.5px;color:var(--text-muted)">完整展示 {{ ordered65Agents.length }} / 65</span>
            </div>
            <div class="agent-65-grid">
              <label
                v-for="ag in ordered65Agents"
                :key="ag.id"
                class="agent-chip"
                :class="{ checked: selectedIdSet.has(ag.id), special: ag.special }"
                :title="`#${ag.id} ${ag.name}（${ag.team}）\n所需工具：${ag.tools.length ? ag.tools.join(', ') : '通用内置核查工具'}`"
                @click.prevent="toggleSingleAgent(ag.id)"
              >
                <input type="checkbox" :checked="selectedIdSet.has(ag.id)" style="margin-top:2px;flex-shrink:0" />
                <div class="ag-body">
                  <div class="ag-top-line">
                    <span class="mono" style="color:var(--accent-cyan);font-weight:700">#{{ ag.id }}</span>
                    <span class="ag-name">{{ ag.name }}</span>
                    <Lock v-if="ag.special" :size="11" color="var(--sev-medium)" title="专项隔离门禁智能体" />
                  </div>
                  <div class="ag-tools-line mono" v-if="ag.tools.length">
                    <Wrench :size="9" style="flex-shrink:0" />
                    <span class="ag-name">{{ ag.tools.slice(0, 3).join(', ') }}<template v-if="ag.tools.length > 3"> +{{ ag.tools.length - 3 }}</template></span>
                  </div>
                </div>
              </label>
            </div>
          </div>

          <!-- View 2: 17 Business Modules covering #1 ~ #65 -->
          <div v-else class="mod-grid">
            <div
              v-for="g in moduleGroups"
              :key="g.key"
              class="mod-card"
              :class="{
                active: isModuleFullySelected(g),
                partial: isModulePartiallySelected(g),
                special: g.badgeType === 'special'
              }"
              @click="toggleModule(g)"
            >
              <div class="mod-card-top">
                <div class="mod-title">
                  <Lock v-if="g.badgeType === 'special'" :size="12" color="#fbbf24" style="margin-right:3px;vertical-align:-1px" />
                  {{ g.title }}
                </div>
                <span class="mod-badge" :class="g.badgeType">{{ g.badge }}</span>
              </div>
              <div class="mod-meta mono">
                <span>编号 {{ g.rangeLabel }}</span>
                <span>已选 {{ moduleSelectedCount(g) }}/{{ g.agentIds.length }}</span>
              </div>
              <div class="mod-desc">{{ g.desc }}</div>
            </div>
          </div>

          <div class="directive-init-box">
            <strong style="font-size:12px;color:var(--text-primary)">已保存的自定义智能体（可与内置节点一起编排）</strong>
            <p v-if="customAgentLoadError" style="color:var(--sev-high);font-size:12px">{{ customAgentLoadError }}</p>
            <p v-else-if="customAgentSpecs.length === 0" style="font-size:12px;color:var(--text-muted)">暂无已启用定义；请先在「智能体编排」页面由管理员创建并保存。</p>
            <div v-else class="agent-65-grid" style="margin-top:9px">
              <label v-for="agent in customAgentSpecs" :key="agent.agentId" class="agent-chip"
                :class="{ checked: selectedIdSet.has(agent.agentId) }" @click.prevent="toggleSingleAgent(agent.agentId)">
                <input type="checkbox" :checked="selectedIdSet.has(agent.agentId)" style="margin-top:2px;flex-shrink:0" />
                <div class="ag-body">
                  <div class="ag-top-line"><span class="mono" style="color:var(--accent-cyan);font-weight:700">#{{ agent.agentId }}</span><span class="ag-name">{{ agent.name }}</span></div>
                  <div class="ag-tools-line">{{ agent.role }} · 依赖 {{ agent.dependsOnIds.length ? agent.dependsOnIds.map(id => `#${id}`).join('、') : '无' }}</div>
                </div>
              </label>
            </div>
          </div>

          <!-- Flexible Custom Directive right inside Launch Modal -->
          <div class="directive-init-box">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
              <strong style="font-size:12px;color:var(--text-primary)">为所选智能体指派初始专属任务指令（可选 · 创建后也可在工作台为每个智能体单独修改）</strong>
              <label style="display:flex;align-items:center;gap:5px;font-size:11.5px;cursor:pointer;color:var(--text-secondary)">
                <input type="checkbox" v-model="form.bypassDependencies" /> 允许跳过上游依赖独立启动
              </label>
            </div>
            <div class="grid-2" style="margin-top:6px">
              <input
                class="input"
                v-model="form.initialTaskPrompt"
                placeholder="例如：仅排查 /api/v1/orders 越权与参数注入，忽略静态资源..."
              />
              <input
                class="input mono"
                v-model="form.initialTargetScope"
                placeholder="可选：聚焦路径/子域名（默认沿用上方目标网址）"
              />
            </div>
          </div>

          <!-- Special authorization confirmation for #41~#64 -->
          <div v-if="selectedSpecialCount > 0" class="special-auth-box">
            <label style="display:flex;align-items:flex-start;gap:8px;cursor:pointer;font-size:12px;color:var(--sev-medium);line-height:1.5">
              <input type="checkbox" v-model="form.authorizeSpecialAgents" style="margin-top:3px" />
              <span>
                <b>专项授权与隔离环境解锁确认：</b>您已勾选 {{ selectedSpecialCount }} 个专项安全评估智能体（#41~#44、#48~#64 属内网/内核/固件/工控/隔离设施类）。勾选此项表示已持有书面授权并处于独立隔离/物理测试环境，创建后将解锁其调度状态；若不勾选，这些节点将自动保持「安全门禁锁定」状态。
              </span>
            </label>
          </div>
        </div>

        <div class="objective-launch-section">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
            <div style="display:flex;align-items:center;gap:7px;font-weight:700;font-size:13px;color:var(--text-primary)">
              <Target :size="15" color="#10b981" />
              任务编排模式与授权目标设定（支持「授权目标驱动」按目标动态灵活调配 #1~#65 智能体）
            </div>
            <div class="proxy-mode-tabs" style="max-width:520px;width:100%">
              <button type="button" class="pm-btn" :class="{ active: form.launchMode === 'manual' }" :disabled="form.environmentReproductionRequired" @click="form.launchMode = 'manual'">
                灵活手动控制
              </button>
              <button type="button" class="pm-btn obj" :class="{ active: form.launchMode === 'objective-driven' }" @click="form.launchMode = 'objective-driven'">
                授权目标驱动模式
              </button>
              <button type="button" class="pm-btn" :class="{ active: form.launchMode === 'auto-first-wave' }" :disabled="form.environmentReproductionRequired" @click="form.launchMode = 'auto-first-wave'">
                波次辅助推进
              </button>
            </div>
          </div>

          <div v-if="form.launchMode === 'objective-driven'" class="obj-form-inner">
            <div class="preset-row">
              <span style="font-size:11.5px;color:var(--text-muted)">目标模板：</span>
              <button
                v-for="op in objectivePresets"
                :key="op.label"
                type="button"
                class="btn btn-sm btn-emerald"
                @click="applyObjectivePreset(op)"
              >
                {{ op.label }}
              </button>
            </div>
            <div class="field">
              <label>最终评估目标 *（系统将围绕此目标动态匹配并分阶段调配对应智能体，全程可随时暂停/停止）</label>
              <input
                class="input"
                v-model="form.objectiveTitle"
                placeholder="例如：完成授权系统 Web/API 鉴权、云原生与大模型接口安全核查并达成 QA 复核闭环"
              />
            </div>
            <div class="field">
              <label>目标达成判定标准 / 验收里程碑{{ form.environmentReproductionRequired ? ' *（含环境复刻验收）' : '' }}</label>
              <textarea
                class="textarea"
                rows="2"
                v-model="form.objectiveCriteria"
                placeholder="1. 完成暴露面梳理；2. 关键风险项均附脱敏复现证据；3. 通过独立 QA 复核并生成交付报告。"
              ></textarea>
            </div>
            <div class="hint-box">
              创建后由后端立即启动目标编排，并在真实产物被确认后自动补位/推进下一阶段；不会越级跳到 QA 或报告阶段，也不会自动解锁专项安全门禁节点。运行期间仍可随时暂停或停止。
            </div>
          </div>
        </div>

        <div class="grid-2">
          <div class="field">
            <label>启动调度模式（运行期间随时可一键暂停 / 恢复 / 停止）</label>
            <select class="select" v-model="form.launchMode">
              <option value="manual" :disabled="form.environmentReproductionRequired">灵活手动控制（创建后保持待命，自由挑选任意智能体单独启停）</option>
              <option value="objective-driven">授权目标驱动模式（给定评估目标，自动灵活匹配并分步调配智能体）</option>
              <option value="dispatch-selected" :disabled="form.environmentReproductionRequired">创建并仅启动已勾选智能体（随时可暂停/停止单个或全部）</option>
              <option value="auto-first-wave" :disabled="form.environmentReproductionRequired">按波次推进首波侦察（随时可一键暂停/停止）</option>
            </select>
          </div>
          <div class="field" style="justify-content:flex-end">
            <label style="display:flex;align-items:center;gap:8px;cursor:pointer;padding:8px 0">
              <input type="checkbox" v-model="form.autoGenerateLedger" />
              按本次真实范围预生成任务账本（可选，需填写以下维度）
            </label>
          </div>
        </div>

        <div v-if="form.autoGenerateLedger" class="ledger-config grid-2">
          <div class="field">
            <label>本次授权的端点 *（每行一个，原样写入账本）</label>
            <textarea class="textarea mono" rows="3" v-model="form.ledgerEndpoints"></textarea>
          </div>
          <div class="field">
            <label>本次要核查的漏洞分类 *（每行一个分类 ID）</label>
            <textarea class="textarea mono" rows="3" v-model="form.ledgerVulnClasses"></textarea>
          </div>
          <div class="field">
            <label>本次使用的请求方式/参数类型 *（每行一个）</label>
            <textarea class="textarea mono" rows="2" v-model="form.ledgerParamTypes"></textarea>
          </div>
          <div class="field">
            <label>本次测试边界 *</label>
            <input class="input mono" v-model="form.ledgerScope" placeholder="填写本次真实边界名称" />
          </div>
          <div class="field ledger-note">不填任一项将阻止创建任务；端点与分类请从本次授权范围及技能包中核对。生成的仅是待测计划。</div>
        </div>

        <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:6px">
          <button class="btn" @click="emit('close')">取消</button>
          <button class="btn btn-primary" :disabled="submitting" @click="launchTask">
            <Rocket :size="14" />
            {{ submitting ? '正在初始化协作任务...' : `立即发起任务（已选 ${form.selectedAgentIds.length} 个智能体）` }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.launch-body { padding: 18px 20px; display: flex; flex-direction: column; gap: 13px; }
.info-banner { display: flex; align-items: center; gap: 8px; padding: 9px 12px; border-radius: 9px; background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.35); font-size: 12px; color: var(--accent-emerald); }
.dependency-warning { background: rgba(245, 158, 11, 0.12); border-color: rgba(245, 158, 11, 0.4); color: var(--sev-medium); }
.dependency-warning svg { flex: none; }
.readiness-warning { padding: 8px 10px; border-radius: 8px; border: 1px solid rgba(245, 158, 11, .4); background: rgba(245, 158, 11, .12); color: var(--sev-medium); font-size: 12px; line-height: 1.5; }
.ledger-config { padding: 12px; border-radius: 9px; border: 1px solid var(--border-accent); }
.ledger-note { justify-content: center; font-size: 12px; line-height: 1.5; color: var(--text-muted); }
.err-box { padding: 8px 12px; border-radius: 8px; background: rgba(239, 68, 68, 0.14); border: 1px solid rgba(239, 68, 68, 0.45); color: var(--sev-critical); font-size: 12.5px; }
.grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); }
.mission-planning-box { border: 1px solid rgba(56, 189, 248, .35); background: rgba(56, 189, 248, .05); border-radius: 10px; padding: 13px; display: flex; flex-direction: column; gap: 9px; }
.mission-planning-head, .planning-send-row, .planning-suggestions { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.mission-planning-head strong { display: flex; align-items: center; gap: 7px; color: var(--text-primary); font-size: 13px; }
.mission-planning-head p, .planning-footnote { margin: 4px 0 0; color: var(--text-muted); font-size: 11.5px; line-height: 1.5; }
.planning-confirm, .planning-reproduction { display: flex; align-items: flex-start; gap: 8px; color: var(--text-secondary); font-size: 12px; line-height: 1.5; }
.planning-confirm input, .planning-reproduction input { flex: none; margin-top: 3px; }
.planning-history { max-height: 240px; overflow: auto; border: 1px solid var(--border-subtle); border-radius: 8px; padding: 8px; }
.planning-turn { border: 1px solid var(--border-subtle); border-radius: 8px; padding: 8px 10px; margin: 6px 0; font-size: 12px; }
.planning-turn.user { margin-left: 10%; background: rgba(56, 189, 248, .08); }
.planning-turn.assistant { margin-right: 10%; background: rgba(16, 185, 129, .08); }
.planning-role { color: var(--text-muted); font-size: 11px; font-weight: 700; margin-bottom: 4px; }
.planning-text { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.55; }
.planning-send-row span { color: var(--text-muted); font-size: 11.5px; }
.planning-error, .planning-warning { color: #fbbf24; font-size: 12px; }
.planning-result { border: 1px solid var(--border-subtle); border-radius: 8px; padding: 9px 10px; font-size: 12px; }
.planning-result .ok { color: #34d399; } .planning-result .failed { color: #f87171; }
.planning-suggestions { margin-top: 8px; color: var(--accent-cyan); }
.planning-reproduction { padding-top: 8px; border-top: 1px solid var(--border-subtle); }

.runtime-section {
  padding: 13px 14px;
  border-radius: 11px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-accent);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.runtime-section-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.hint-line { display: flex; gap: 6px; flex-wrap: wrap; font-size: 11.5px; color: var(--text-secondary); margin-top: 2px; }

.proxy-mode-tabs { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
.pm-btn {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s;
}
.pm-btn:hover { border-color: var(--border-accent); color: var(--text-primary); }
.pm-btn.active { border-color: var(--accent-brand); background: rgba(14, 165, 233, 0.15); color: var(--accent-cyan); }

.proxy-subbox {
  padding: 10px 12px;
  border-radius: 9px;
  background: var(--bg-panel);
  border: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 9px;
}
.grid-proxy-main { display: grid; grid-template-columns: 110px 1fr 96px 96px; gap: 8px; }
.grid-3-sm { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }

.proxy-test-res { padding: 8px 11px; border-radius: 8px; font-size: 12px; }
.proxy-test-res.ok { background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.35); color: var(--accent-emerald); }
.proxy-test-res.err { background: rgba(239, 68, 68, 0.12); border: 1px solid rgba(239, 68, 68, 0.4); color: var(--sev-critical); }

.mcp-chips-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
.mcp-chip {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 6px 9px;
  border-radius: 8px;
  background: var(--bg-panel);
  border: 1px solid var(--border-subtle);
  cursor: pointer;
  transition: all 0.14s;
}
.mcp-chip.checked { border-color: var(--accent-emerald); background: rgba(16, 185, 129, 0.1); }
.mc-info { min-width: 0; flex: 1; }
.mc-name { font-size: 11.5px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mc-sub { font-size: 10px; color: var(--text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.agents-picker-box {
  padding: 13px 14px;
  border-radius: 11px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.picker-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.view-switch { display: flex; gap: 4px; background: var(--bg-muted); padding: 3px; border-radius: 8px; border: 1px solid var(--border-subtle); }
.vs-btn { border: none; background: transparent; color: var(--text-secondary); padding: 5px 10px; border-radius: 6px; font-size: 11.5px; font-weight: 600; cursor: pointer; }
.vs-btn.active { background: var(--bg-panel); color: var(--accent-cyan); box-shadow: 0 1px 2px rgba(0, 0, 0, 0.12); }

.preset-row { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }

.mod-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; max-height: 360px; overflow-y: auto; padding-right: 4px; }
.mod-card { padding: 9px 11px; border-radius: 9px; background: var(--bg-panel); border: 1px solid var(--border-subtle); cursor: pointer; transition: all 0.15s; }
.mod-card:hover { border-color: var(--border-accent); }
.mod-card.active { border-color: var(--accent-brand); background: rgba(14, 165, 233, 0.12); }
.mod-card.partial { border-color: var(--border-accent); background: rgba(14, 165, 233, 0.06); }
.mod-card.special.active { border-color: #f59e0b; background: rgba(245, 158, 11, 0.12); }
.mod-card-top { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.mod-title { font-size: 12.5px; font-weight: 600; color: var(--text-primary); }
.mod-meta { display: flex; justify-content: space-between; align-items: center; font-size: 11px; color: var(--accent-cyan); margin-top: 3px; }
.mod-desc { font-size: 11px; color: var(--text-secondary); margin-top: 3px; line-height: 1.4; }

.mod-badge { font-size: 10px; padding: 1px 6px; border-radius: 999px; white-space: nowrap; font-weight: 600; }
.mod-badge.core { background: rgba(16, 185, 129, 0.14); color: var(--accent-emerald); border: 1px solid rgba(16, 185, 129, 0.35); }
.mod-badge.web { background: rgba(14, 165, 233, 0.14); color: var(--accent-cyan); border: 1px solid rgba(56, 189, 248, 0.35); }
.mod-badge.ext { background: rgba(139, 92, 246, 0.14); color: var(--accent-indigo); border: 1px solid rgba(139, 92, 246, 0.35); }
.mod-badge.special { background: rgba(245, 158, 11, 0.14); color: var(--sev-medium); border: 1px solid rgba(245, 158, 11, 0.35); }

.single-agent-panel { display: flex; flex-direction: column; }
.agent-65-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 6px; max-height: 360px; overflow-y: auto; padding-right: 4px; }
.agent-chip {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 6px 8px;
  border-radius: 7px;
  background: var(--bg-panel);
  border: 1px solid var(--border-subtle);
  color: var(--text-primary);
  font-size: 11.5px;
  cursor: pointer;
  transition: all 0.14s;
}
.agent-chip:hover { border-color: var(--border-accent); }
.agent-chip.checked { border-color: var(--accent-brand); background: rgba(14, 165, 233, 0.13); color: var(--text-primary); }
.agent-chip.special.checked { border-color: #f59e0b; background: rgba(245, 158, 11, 0.14); }
.ag-body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.ag-top-line { display: flex; align-items: center; gap: 5px; min-width: 0; }
.ag-tools-line { display: flex; align-items: center; gap: 3px; font-size: 10px; color: var(--text-muted); min-width: 0; }
.ag-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.special-auth-box {
  padding: 9px 11px;
  border-radius: 8px;
  background: rgba(245, 158, 11, 0.12);
  border: 1px solid rgba(245, 158, 11, 0.4);
}
.directive-init-box {
  padding: 10px 12px;
  border-radius: 9px;
  background: var(--bg-panel);
  border: 1px dashed var(--border-accent);
}
.objective-launch-section {
  padding: 13px 14px;
  border-radius: 11px;
  background: var(--bg-elevated);
  border: 1px solid rgba(16, 185, 129, 0.36);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.obj-form-inner {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-top: 6px;
  border-top: 1px solid var(--border-subtle);
}
.hint-box {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(16, 185, 129, 0.3);
  background: rgba(16, 185, 129, 0.08);
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.55;
}
.pm-btn.obj.active {
  border-color: #10b981;
  background: rgba(16, 185, 129, 0.16);
  color: var(--accent-emerald);
}
</style>
