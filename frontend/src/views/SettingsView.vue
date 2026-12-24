<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  CheckCircle2,
  Copy,
  Cpu,
  Edit3,
  Eye,
  EyeOff,
  Globe,
  KeyRound,
  Lock,
  Network,
  Play,
  Plug,
  Plus,
  RefreshCw,
  Server,
  ShieldAlert,
  ShieldCheck,
  Star,
  Trash2,
  Unlock,
  Users,
  Wifi,
  X,
  XCircle
} from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type {
  AgentNode,
  AgentNodeAuditLog,
  AgentNodeTask,
  AuthUser,
  ConnectivityTestResult,
  LlmModelConfig,
  McpServerConfig,
  ProxyProfile
} from '@/types'
import { connectivityStatusZh, modelProviderZh, modelRoleZh } from '@/utils/zhMap'

const store = usePlatformStore()
const route = useRoute()

type SettingsTab = 'models' | 'mcp' | 'proxies' | 'nodes' | 'users'
const validTabs: SettingsTab[] = ['models', 'mcp', 'proxies', 'nodes', 'users']
const activeTab = ref<SettingsTab>(
  validTabs.includes(String(route.query.tab) as SettingsTab) ? (String(route.query.tab) as SettingsTab) : 'models'
)
const notice = ref('')
const noticeType = ref<'ok' | 'err'>('ok')
const busyId = ref<string | null>(null)

function showBanner(msg: string, ok = true) {
  notice.value = msg
  noticeType.value = ok ? 'ok' : 'err'
}

// ==================== Tab 1: AI Models ====================
const providerPresets = [
  { provider: 'DEEPSEEK', label: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1', modelId: 'deepseek-reasoner', name: 'DeepSeek-R1 深度推理' },
  { provider: 'QWEN', label: '通义千问', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1', modelId: 'qwen-max', name: '通义千问 Qwen-Max' },
  { provider: 'ZHIPU', label: '智谱 GLM', baseUrl: 'https://open.bigmodel.cn/api/paas/v4', modelId: 'glm-4-plus', name: '智谱 GLM-4-Plus' },
  { provider: 'OPENAI', label: 'OpenAI', baseUrl: 'https://api.openai.com/v1', modelId: 'gpt-4.1', name: 'OpenAI GPT-4.1' },
  { provider: 'ANTHROPIC', label: 'Claude', baseUrl: 'https://api.anthropic.com/v1', modelId: 'claude-sonnet-4-5', name: 'Anthropic Claude Sonnet' },
  { provider: 'GEMINI', label: 'Gemini', baseUrl: 'https://generativelanguage.googleapis.com/v1beta', modelId: 'gemini-2.5-pro', name: 'Google Gemini 2.5 Pro' },
  { provider: 'OLLAMA', label: '本地 Ollama', baseUrl: 'http://127.0.0.1:11434/v1', modelId: 'qwen2.5:14b', name: '本地 Ollama 私有模型' },
  { provider: 'OPENAI_COMPATIBLE', label: '自建兼容接口', baseUrl: 'http://127.0.0.1:8000/v1', modelId: 'custom-model', name: '自建 OneAPI / vLLM 网关' }
]

const showModelModal = ref(false)
const editingModelId = ref<number | null>(null)
const showApiKeyText = ref(false)
const testingModelDraft = ref(false)
const modelDraftTestRes = ref<ConnectivityTestResult | null>(null)
const testViaProxyId = ref<number | null>(null)

const modelForm = ref({
  name: '',
  provider: 'DEEPSEEK',
  baseUrl: 'https://api.deepseek.com/v1',
  modelId: 'deepseek-reasoner',
  apiKey: '',
  temperature: 0.2,
  maxTokens: 8192,
  timeoutSeconds: 120,
  roleBinding: 'ALL',
  enabled: true,
  defaultConfig: false,
  notes: ''
})

const enabledProxyOptions = computed(() => store.proxies.filter((p) => p.enabled))

function openCreateModel(preset?: (typeof providerPresets)[number]) {
  editingModelId.value = null
  showApiKeyText.value = false
  modelDraftTestRes.value = null
  const p = preset || providerPresets[0]
  modelForm.value = {
    name: p.name,
    provider: p.provider,
    baseUrl: p.baseUrl,
    modelId: p.modelId,
    apiKey: '',
    temperature: 0.2,
    maxTokens: 8192,
    timeoutSeconds: 120,
    roleBinding: 'ALL',
    enabled: true,
    defaultConfig: store.models.length === 0,
    notes: ''
  }
  showModelModal.value = true
}

function openEditModel(m: LlmModelConfig) {
  editingModelId.value = m.id
  showApiKeyText.value = false
  modelDraftTestRes.value = null
  modelForm.value = {
    name: m.name,
    provider: m.provider,
    baseUrl: m.baseUrl,
    modelId: m.modelId,
    apiKey: '',
    temperature: m.temperature ?? 0.2,
    maxTokens: m.maxTokens ?? 8192,
    timeoutSeconds: m.timeoutSeconds ?? 120,
    roleBinding: m.roleBinding || 'ALL',
    enabled: m.enabled,
    defaultConfig: m.defaultConfig,
    notes: m.notes || ''
  }
  showModelModal.value = true
}

function applyPresetToForm(p: (typeof providerPresets)[number]) {
  modelForm.value.provider = p.provider
  modelForm.value.baseUrl = p.baseUrl
  modelForm.value.modelId = p.modelId
  if (!editingModelId.value || !modelForm.value.name.trim()) modelForm.value.name = p.name
}

async function saveModel() {
  if (!modelForm.value.name.trim() || !modelForm.value.baseUrl.trim() || !modelForm.value.modelId.trim()) {
    showBanner('请填写模型名称、接口地址（Base URL）和模型标识（Model ID）', false)
    return
  }
  try {
    if (editingModelId.value) {
      await api.updateModel(editingModelId.value, modelForm.value)
      showBanner(`已更新大模型配置「${modelForm.value.name}」`)
    } else {
      await api.createModel(modelForm.value)
      showBanner(`已新增大模型配置「${modelForm.value.name}」`)
    }
    showModelModal.value = false
    await store.loadSettings()
  } catch (e: any) {
    showBanner('保存失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function testDraftModel() {
  testingModelDraft.value = true
  modelDraftTestRes.value = null
  try {
    modelDraftTestRes.value = await api.testModelDraft({
      provider: modelForm.value.provider,
      baseUrl: modelForm.value.baseUrl,
      modelId: modelForm.value.modelId,
      apiKey: modelForm.value.apiKey,
      existingId: editingModelId.value,
      proxyProfileId: testViaProxyId.value
    })
  } catch (e: any) {
    modelDraftTestRes.value = {
      success: false, status: 'FAILED', latencyMs: 0,
      message: e?.response?.data?.error || e.message || '测试请求失败',
      endpointTested: modelForm.value.baseUrl, testedAt: new Date().toISOString()
    }
  } finally {
    testingModelDraft.value = false
  }
}

async function testSavedModel(m: LlmModelConfig) {
  busyId.value = 'm-' + m.id
  try {
    const res = await api.testModel(m.id, testViaProxyId.value)
    showBanner(`【${m.name}】${res.message}`, res.success)
    await store.loadSettings()
  } catch (e: any) {
    showBanner('测试失败：' + (e?.response?.data?.error || e.message), false)
  } finally {
    busyId.value = null
  }
}

async function setDefaultModel(m: LlmModelConfig) {
  try {
    await api.setDefaultModel(m.id)
    showBanner(`已将「${m.name}」设为默认执行模型`)
    await store.loadSettings()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function removeModel(m: LlmModelConfig) {
  if (!confirm(`确认删除大模型配置「${m.name}」？`)) return
  try {
    await api.deleteModel(m.id)
    showBanner(`已删除大模型配置「${m.name}」`)
    await store.loadSettings()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

// ==================== Tab 2: MCP Tool Servers ====================
const showMcpModal = ref(false)
const editingMcpId = ref<number | null>(null)
const showMcpToken = ref(false)
const mcpForm = ref({
  name: '',
  code: '',
  transportType: 'STREAMABLE_HTTP',
  endpointOrCommand: 'http://127.0.0.1:8081/mcp',
  argsText: '',
  envKeysText: '',
  authHeaderName: 'Authorization',
  authTokenSecret: '',
  capabilitiesText: 'http_probe, web_discovery',
  boundAgentIdsText: '2, 3, 4, 5, 10',
  timeoutSeconds: 30,
  enabled: true,
  notes: ''
})

function parseCsvToJsonArray(raw: string, numeric = false): string {
  const parts = raw.split(/[,，\n]/).map((s) => s.trim()).filter(Boolean)
  if (numeric) {
    const nums = parts.map((s) => Number(s.replace(/^#/, ''))).filter((n) => !Number.isNaN(n) && n >= 1 && n <= 65)
    return JSON.stringify(Array.from(new Set(nums)).sort((a, b) => a - b))
  }
  return JSON.stringify(parts)
}

function parseJsonArrayToList(raw?: string | null): string[] {
  if (!raw) return []
  try {
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? arr.map(String) : []
  } catch {
    return []
  }
}

function openCreateMcp() {
  editingMcpId.value = null
  showMcpToken.value = false
  mcpForm.value = {
    name: '自定义安全工具 MCP 服务',
    code: 'mcp-custom-' + Math.floor(Math.random() * 900 + 100),
    transportType: 'STREAMABLE_HTTP',
    endpointOrCommand: 'http://127.0.0.1:8081/mcp',
    argsText: '',
    envKeysText: '',
    authHeaderName: 'Authorization',
    authTokenSecret: '',
    capabilitiesText: 'http_probe, api_contract',
    boundAgentIdsText: '2, 3, 4, 5, 10',
    timeoutSeconds: 30,
    enabled: true,
    notes: ''
  }
  showMcpModal.value = true
}

function openEditMcp(m: McpServerConfig) {
  editingMcpId.value = m.id
  showMcpToken.value = false
  mcpForm.value = {
    name: m.name,
    code: m.code,
    transportType: m.transportType,
    endpointOrCommand: m.endpointOrCommand,
    argsText: parseJsonArrayToList(m.argsJson).join(', '),
    envKeysText: parseJsonArrayToList(m.envKeysJson).join(', '),
    authHeaderName: m.authHeaderName || 'Authorization',
    authTokenSecret: '',
    capabilitiesText: parseJsonArrayToList(m.capabilitiesJson).join(', '),
    boundAgentIdsText: parseJsonArrayToList(m.boundAgentIdsJson).join(', '),
    timeoutSeconds: m.timeoutSeconds || 30,
    enabled: m.enabled,
    notes: m.notes || ''
  }
  showMcpModal.value = true
}

async function saveMcp() {
  if (!mcpForm.value.name.trim() || !mcpForm.value.code.trim() || !mcpForm.value.endpointOrCommand.trim()) {
    showBanner('请填写 MCP 服务名称、服务编码和端点地址/启动命令', false)
    return
  }
  const payload = {
    name: mcpForm.value.name.trim(),
    code: mcpForm.value.code.trim(),
    transportType: mcpForm.value.transportType,
    endpointOrCommand: mcpForm.value.endpointOrCommand.trim(),
    argsJson: parseCsvToJsonArray(mcpForm.value.argsText, false),
    envKeysJson: parseCsvToJsonArray(mcpForm.value.envKeysText, false),
    authHeaderName: mcpForm.value.authHeaderName.trim() || 'Authorization',
    authTokenSecret: mcpForm.value.authTokenSecret,
    capabilitiesJson: parseCsvToJsonArray(mcpForm.value.capabilitiesText, false),
    boundAgentIdsJson: parseCsvToJsonArray(mcpForm.value.boundAgentIdsText, true),
    timeoutSeconds: Number(mcpForm.value.timeoutSeconds) || 30,
    enabled: mcpForm.value.enabled,
    notes: mcpForm.value.notes
  }
  try {
    if (editingMcpId.value) {
      await api.updateMcpServer(editingMcpId.value, payload)
      showBanner(`已更新 MCP 工具服务「${payload.name}」`)
    } else {
      await api.createMcpServer(payload)
      showBanner(`已新增 MCP 工具服务「${payload.name}」`)
    }
    showMcpModal.value = false
    await store.loadSettings()
  } catch (e: any) {
    showBanner('保存 MCP 失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function testMcp(m: McpServerConfig) {
  busyId.value = 'mcp-' + m.id
  try {
    const res = await api.testMcpServer(m.id)
    showBanner(`【${m.name}】${res.message}`, res.success)
    await store.loadSettings()
  } catch (e: any) {
    showBanner('MCP 测通失败：' + (e?.response?.data?.error || e.message), false)
  } finally {
    busyId.value = null
  }
}

async function removeMcp(m: McpServerConfig) {
  if (!confirm(`确认删除 MCP 工具服务「${m.name}」？`)) return
  try {
    await api.deleteMcpServer(m.id)
    showBanner(`已删除 MCP 工具服务「${m.name}」`)
    await store.loadSettings()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

// ==================== Tab 3: Proxy IP Pool ====================
const showProxyModal = ref(false)
const editingProxyId = ref<number | null>(null)
const showProxyPwdText = ref(false)
const testingProxyDraft = ref(false)
const proxyDraftTestRes = ref<ConnectivityTestResult | null>(null)

const proxyForm = ref({
  name: '', protocol: 'HTTP', host: '127.0.0.1', port: 8080,
  username: '', password: '', exitRegion: '本地回环',
  bypassHosts: 'localhost,127.0.0.1', enabled: true, defaultConfig: false, notes: ''
})

function openCreateProxy() {
  editingProxyId.value = null
  showProxyPwdText.value = false
  proxyDraftTestRes.value = null
  proxyForm.value = {
    name: '自定义代理节点', protocol: 'HTTP', host: '127.0.0.1', port: 8080,
    username: '', password: '', exitRegion: '中国 · 上海 (华东)',
    bypassHosts: 'localhost,127.0.0.1', enabled: true, defaultConfig: store.proxies.length === 0, notes: ''
  }
  showProxyModal.value = true
}

function openEditProxy(p: ProxyProfile) {
  editingProxyId.value = p.id
  showProxyPwdText.value = false
  proxyDraftTestRes.value = null
  proxyForm.value = {
    name: p.name, protocol: p.protocol, host: p.host, port: p.port,
    username: p.username || '', password: '', exitRegion: p.exitRegion || '',
    bypassHosts: p.bypassHosts || 'localhost,127.0.0.1', enabled: p.enabled, defaultConfig: p.defaultConfig, notes: p.notes || ''
  }
  showProxyModal.value = true
}

async function saveProxy() {
  if (!proxyForm.value.name.trim() || !proxyForm.value.host.trim() || !proxyForm.value.port) {
    showBanner('请填写代理名称、代理主机 IP 与端口号', false)
    return
  }
  try {
    if (editingProxyId.value) {
      await api.updateProxy(editingProxyId.value, proxyForm.value)
      showBanner(`已更新代理节点「${proxyForm.value.name}」`)
    } else {
      await api.createProxy(proxyForm.value)
      showBanner(`已新增代理节点「${proxyForm.value.name}」`)
    }
    showProxyModal.value = false
    await store.loadSettings()
  } catch (e: any) {
    showBanner('保存失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function testDraftProxy() {
  testingProxyDraft.value = true
  proxyDraftTestRes.value = null
  try {
    proxyDraftTestRes.value = await api.testProxyDraft({
      protocol: proxyForm.value.protocol, host: proxyForm.value.host, port: Number(proxyForm.value.port)
    })
  } catch (e: any) {
    proxyDraftTestRes.value = {
      success: false, status: 'UNREACHABLE', latencyMs: 0,
      message: e?.response?.data?.error || e.message || '检测失败',
      endpointTested: `${proxyForm.value.protocol}://${proxyForm.value.host}:${proxyForm.value.port}`,
      testedAt: new Date().toISOString()
    }
  } finally {
    testingProxyDraft.value = false
  }
}

async function testSavedProxy(p: ProxyProfile) {
  busyId.value = 'p-' + p.id
  try {
    const res = await api.testProxy(p.id)
    showBanner(`【${p.name}】${res.message}`, res.success)
    await store.loadSettings()
  } catch (e: any) {
    showBanner('检测失败：' + (e?.response?.data?.error || e.message), false)
  } finally {
    busyId.value = null
  }
}

async function setDefaultProxy(p: ProxyProfile) {
  try {
    await api.setDefaultProxy(p.id)
    showBanner(`已将「${p.name}」设为默认推荐代理节点`)
    await store.loadSettings()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function removeProxy(p: ProxyProfile) {
  if (!confirm(`确认删除代理 IP 节点「${p.name}」？`)) return
  try {
    await api.deleteProxy(p.id)
    showBanner(`已删除代理 IP 节点「${p.name}」`)
    await store.loadSettings()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

// ==================== Tab 4: Hardened Remote Client Nodes (Anti-Reverse-Control) ====================
const agentNodes = ref<AgentNode[]>([])
const nodeTasks = ref<AgentNodeTask[]>([])
const nodeAuditLogs = ref<AgentNodeAuditLog[]>([])
const showRegisterNodeModal = ref(false)
const newNodeForm = ref({ nodeId: '', name: 'Kali Linux 测试虚拟机节点', osType: 'LINUX' })
const revealedSecretModal = ref<{ nodeId: string; secret: string } | null>(null)
const dispatchActionMap = ref<Record<string, string>>({})

async function loadAgentNodesData() {
  if (!store.isAdmin) return
  try {
    const [nodes, tasks, logs] = await Promise.all([
      api.listAgentNodes(),
      api.listAgentNodeTasks(),
      api.listAgentNodeAuditLogs()
    ])
    agentNodes.value = nodes
    nodeTasks.value = tasks
    nodeAuditLogs.value = logs
    for (const n of nodes) {
      if (!dispatchActionMap.value[n.nodeId]) {
        dispatchActionMap.value[n.nodeId] = 'TOOL_INVENTORY'
      }
    }
  } catch (e: any) {
    showBanner('加载客户端节点失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function registerNode() {
  if (!newNodeForm.value.name.trim()) {
    showBanner('请填写客户端节点名称', false)
    return
  }
  try {
    const res = await api.registerAgentNode(newNodeForm.value)
    showRegisterNodeModal.value = false
    revealedSecretModal.value = { nodeId: res.node.nodeId, secret: res.nodeSecret }
    newNodeForm.value = { nodeId: '', name: 'Kali Linux 测试虚拟机节点', osType: 'LINUX' }
    showBanner(`已注册零信任客户端节点「${res.node.nodeId}」，请立即妥善保存一次性 HMAC 密钥`)
    await loadAgentNodesData()
  } catch (e: any) {
    showBanner('注册失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function toggleQuarantineNode(n: AgentNode) {
  try {
    if (n.status === 'ACTIVE') {
      await api.quarantineAgentNode(n.nodeId, '管理员在控制台手动执行安全隔离熔断')
      showBanner(`已将客户端节点「${n.nodeId}」安全隔离，所有通信即刻阻断`)
    } else {
      await api.activateAgentNode(n.nodeId, '管理员核验后解除安全隔离')
      showBanner(`已解除客户端节点「${n.nodeId}」的安全隔离并清零异常计数`)
    }
    await loadAgentNodesData()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function rotateSecret(n: AgentNode) {
  if (!confirm(`确认轮换节点「${n.nodeId}」的 HMAC 密钥？旧密钥将立即失效。`)) return
  try {
    const res = await api.rotateAgentNodeSecret(n.nodeId)
    revealedSecretModal.value = { nodeId: res.node.nodeId, secret: res.nodeSecret }
    showBanner(`节点「${n.nodeId}」密钥已轮换`)
    await loadAgentNodesData()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function dispatchNodeTask(n: AgentNode) {
  const actionType = dispatchActionMap.value[n.nodeId] || 'HEALTH_CHECK'
  try {
    const t = await api.dispatchAgentNodeTask(n.nodeId, { actionType })
    showBanner(`已向节点「${n.nodeId}」派发白名单只读任务 ${t.taskId}（${actionType}）`)
    await loadAgentNodesData()
  } catch (e: any) {
    showBanner('派发任务失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function removeAgentNode(n: AgentNode) {
  if (!confirm(`确认删除客户端节点「${n.nodeId}」？`)) return
  try {
    await api.deleteAgentNode(n.nodeId)
    showBanner(`已删除客户端节点「${n.nodeId}」`)
    await loadAgentNodesData()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

function copyText(text: string, label: string) {
  navigator.clipboard?.writeText(text)
  showBanner(`已复制${label}到剪贴板`)
}

// ==================== Tab 5: Users & RBAC ====================
const users = ref<AuthUser[]>([])
const showCreateUserModal = ref(false)
const userForm = ref({ username: '', displayName: '', password: '', role: 'USER' })
const pwdForm = ref({ currentPassword: '', newPassword: '', confirmPassword: '' })

async function loadUsers() {
  if (!store.isAdmin) return
  try {
    users.value = await api.listUsers()
  } catch (e: any) {
    showBanner('加载用户列表失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function submitChangePassword() {
  if (!pwdForm.value.currentPassword || !pwdForm.value.newPassword) {
    showBanner('请输入当前密码与新密码', false)
    return
  }
  if (pwdForm.value.newPassword !== pwdForm.value.confirmPassword) {
    showBanner('两次输入的新密码不一致', false)
    return
  }
  try {
    const res = await api.changePassword(pwdForm.value.currentPassword, pwdForm.value.newPassword)
    showBanner(res.message || '密码已更新')
    pwdForm.value = { currentPassword: '', newPassword: '', confirmPassword: '' }
  } catch (e: any) {
    showBanner('修改密码失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function createUserAccount() {
  if (!userForm.value.username.trim() || !userForm.value.password) {
    showBanner('请输入新用户的用户名和初始密码（至少 8 位）', false)
    return
  }
  try {
    const created = await api.createUser(userForm.value)
    showCreateUserModal.value = false
    userForm.value = { username: '', displayName: '', password: '', role: 'USER' }
    showBanner(`已创建账号「${created.username}」（角色：${created.role === 'ADMIN' ? '管理员' : '普通用户'}）`)
    await loadUsers()
  } catch (e: any) {
    showBanner('创建用户失败：' + (e?.response?.data?.error || e.message), false)
  }
}

async function toggleUserEnabled(u: AuthUser) {
  try {
    await api.updateUser(u.id, { enabled: !u.enabled })
    showBanner(`账号「${u.username}」已${u.enabled ? '停用' : '启用'}`)
    await loadUsers()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function unlockUser(u: AuthUser) {
  try {
    await api.updateUser(u.id, { unlock: true })
    showBanner(`账号「${u.username}」已解除登录锁定`)
    await loadUsers()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

async function deleteUserAccount(u: AuthUser) {
  if (!confirm(`确认删除账号「${u.username}」？`)) return
  try {
    await api.deleteUser(u.id)
    showBanner(`已删除账号「${u.username}」`)
    await loadUsers()
  } catch (e: any) {
    showBanner(e?.response?.data?.error || e.message, false)
  }
}

watch(
  () => route.query.tab,
  (val) => {
    const t = String(val || '') as SettingsTab
    if (validTabs.includes(t)) activeTab.value = t
  }
)

watch(activeTab, (tab) => {
  if (tab === 'nodes' && store.isAdmin) loadAgentNodesData()
  if (tab === 'users' && store.isAdmin) loadUsers()
})

onMounted(() => {
  store.loadSettings()
  if (activeTab.value === 'nodes' && store.isAdmin) loadAgentNodesData()
  if (activeTab.value === 'users' && store.isAdmin) loadUsers()
})
</script>

<template>
  <div class="settings-page">
    <!-- Overview KPIs -->
    <div class="summary-grid" v-if="store.settingsSummary">
      <div class="glass-card stat-card">
        <div class="stat-label"><Cpu :size="14" color="var(--accent-cyan)" /> 已接入大模型</div>
        <div class="stat-value mono">{{ store.settingsSummary.totalModels }}</div>
        <div class="stat-sub">已启用 {{ store.settingsSummary.enabledModels }} · 默认 {{ store.settingsSummary.defaultModelName }}</div>
      </div>
      <div class="glass-card stat-card">
        <div class="stat-label"><Plug :size="14" color="var(--accent-emerald)" /> MCP 工具服务</div>
        <div class="stat-value mono">{{ store.settingsSummary.totalMcpServers ?? store.mcpServers.length }}</div>
        <div class="stat-sub">已启用 {{ store.settingsSummary.enabledMcpServers ?? store.mcpServers.filter((x) => x.enabled).length }}（STDIO / SSE / HTTP）</div>
      </div>
      <div class="glass-card stat-card">
        <div class="stat-label"><Network :size="14" color="var(--accent-indigo)" /> 代理 IP 节点池</div>
        <div class="stat-value mono">{{ store.settingsSummary.totalProxies }}</div>
        <div class="stat-sub">可用 {{ store.settingsSummary.enabledProxies }} · {{ store.settingsSummary.defaultProxyLabel }}</div>
      </div>
      <div class="glass-card stat-card">
        <div class="stat-label"><ShieldCheck :size="14" color="var(--sev-medium)" /> 安全权限角色</div>
        <div class="stat-value-sm">{{ store.currentUser?.displayName || store.currentUser?.username }}</div>
        <div class="stat-sub">角色：{{ store.isAdmin ? '系统管理员（全局读写）' : '普通用户（仅本人租户隔离）' }}</div>
      </div>
    </div>

    <!-- Tab Bar -->
    <div class="glass-card tab-header">
      <div class="mode-tabs">
        <button class="tab-btn" :class="{ active: activeTab === 'models' }" @click="activeTab = 'models'">
          <Cpu :size="14" /> 大模型接入（{{ store.models.length }}）
        </button>
        <button class="tab-btn" :class="{ active: activeTab === 'mcp' }" @click="activeTab = 'mcp'">
          <Plug :size="14" /> MCP 工具服务（{{ store.mcpServers.length }}）
        </button>
        <button class="tab-btn" :class="{ active: activeTab === 'proxies' }" @click="activeTab = 'proxies'">
          <Network :size="14" /> 代理 IP 池（{{ store.proxies.length }}）
        </button>
        <button v-if="store.isAdmin" class="tab-btn" :class="{ active: activeTab === 'nodes' }" @click="activeTab = 'nodes'">
          <Server :size="14" /> 客户端防反控节点（{{ agentNodes.length }}）
        </button>
        <button class="tab-btn" :class="{ active: activeTab === 'users' }" @click="activeTab = 'users'">
          <Users :size="14" /> {{ store.isAdmin ? '用户与权限管理' : '账号安全设置' }}
        </button>
      </div>

      <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
        <template v-if="activeTab === 'models' && store.isAdmin">
          <select class="select" v-model="testViaProxyId" style="font-size:12px" title="测试海外模型接口时可选通过本地代理">
            <option :value="null">模型测通方式：本机直连</option>
            <option v-for="p in enabledProxyOptions" :key="p.id" :value="p.id">
              经代理测通：{{ p.name }} ({{ p.host }}:{{ p.port }})
            </option>
          </select>
          <button class="btn btn-primary" @click="openCreateModel()">
            <Plus :size="15" /> 新增接入模型
          </button>
        </template>
        <template v-else-if="activeTab === 'mcp' && store.isAdmin">
          <button class="btn btn-primary" @click="openCreateMcp()">
            <Plus :size="15" /> 新增 MCP 工具服务
          </button>
        </template>
        <template v-else-if="activeTab === 'proxies' && store.isAdmin">
          <button class="btn btn-primary" @click="openCreateProxy()">
            <Plus :size="15" /> 新增代理 IP 节点
          </button>
        </template>
        <template v-else-if="activeTab === 'nodes' && store.isAdmin">
          <button class="btn btn-sm" @click="loadAgentNodesData"><RefreshCw :size="13" /> 刷新状态</button>
          <button class="btn btn-primary" @click="showRegisterNodeModal = true">
            <Plus :size="15" /> 注册受限客户端节点
          </button>
        </template>
        <template v-else-if="activeTab === 'users' && store.isAdmin">
          <button class="btn btn-primary" @click="showCreateUserModal = true">
            <Plus :size="15" /> 新增平台用户
          </button>
        </template>
      </div>
    </div>

    <div v-if="notice" class="notice-bar" :class="noticeType === 'err' ? 'notice-err' : ''">{{ notice }}</div>

    <!-- ==================== Tab 1: AI Models ==================== -->
    <template v-if="activeTab === 'models'">
      <div v-if="store.isAdmin" class="glass-card quick-presets">
        <span style="font-size:12px;color:var(--text-secondary);white-space:nowrap">一键套用主流厂商模板：</span>
        <div class="preset-chips">
          <button v-for="p in providerPresets" :key="p.provider" class="btn btn-sm" @click="openCreateModel(p)">
            + {{ p.label }}
          </button>
        </div>
      </div>

      <div class="card-grid">
        <div v-for="m in store.models" :key="m.id" class="glass-card item-card" :class="{ 'is-default': m.defaultConfig }">
          <div class="card-top">
            <div>
              <div class="badge-row">
                <span v-if="m.defaultConfig" class="pill pill-cyan">★ 默认模型</span>
                <span class="pill pill-purple">{{ modelProviderZh(m.provider) }}</span>
                <span class="pill pill-slate">{{ modelRoleZh(m.roleBinding) }}</span>
                <span class="pill" :class="m.enabled ? 'pill-emerald' : 'pill-red'">{{ m.enabled ? '已启用' : '已停用' }}</span>
              </div>
              <h3 class="item-title">{{ m.name }}</h3>
            </div>
            <button v-if="store.isAdmin" class="btn btn-danger btn-sm" @click="removeModel(m)" title="删除配置">
              <Trash2 :size="13" />
            </button>
          </div>

          <div class="kv-list">
            <div class="kv-row">
              <span class="kv-k">模型标识</span>
              <span class="kv-v mono" style="color:var(--accent-cyan);font-weight:600">{{ m.modelId }}</span>
            </div>
            <div class="kv-row">
              <span class="kv-k">接口地址</span>
              <span class="kv-v mono">{{ m.baseUrl }}</span>
            </div>
            <div class="kv-row">
              <span class="kv-k">密钥状态</span>
              <span class="kv-v">
                <span v-if="m.provider === 'OLLAMA'" class="pill pill-emerald">本地免密钥</span>
                <span v-else-if="m.hasApiKey" class="pill pill-emerald mono"><KeyRound :size="11" /> 已配置（{{ m.apiKeyMasked }}）</span>
                <span v-else class="pill pill-amber">未填写 API 密钥</span>
              </span>
            </div>
            <div class="kv-row">
              <span class="kv-k">运行参数</span>
              <span class="kv-v mono" style="font-size:11.5px;color:var(--text-secondary)">
                温度 {{ m.temperature }} · 最大输出 {{ m.maxTokens }} Token · 超时 {{ m.timeoutSeconds }}秒
              </span>
            </div>
          </div>

          <div class="test-status-box" :class="m.lastTestStatus === 'SUCCESS' ? 'ok' : m.lastTestStatus === 'FAILED' ? 'err' : ''">
            <div style="display:flex;align-items:center;gap:6px;font-weight:600">
              <CheckCircle2 v-if="m.lastTestStatus === 'SUCCESS'" :size="14" color="var(--accent-emerald)" />
              <XCircle v-else-if="m.lastTestStatus === 'FAILED'" :size="14" color="var(--sev-critical)" />
              <Wifi v-else :size="14" color="var(--text-muted)" />
              <span>连通性：{{ connectivityStatusZh(m.lastTestStatus) }}</span>
              <span v-if="m.lastLatencyMs" class="mono" style="margin-left:auto;font-size:11px">{{ m.lastLatencyMs }} ms</span>
            </div>
            <div v-if="m.lastTestMessage" class="test-msg">{{ m.lastTestMessage }}</div>
          </div>

          <div v-if="m.notes" class="item-notes">{{ m.notes }}</div>

          <div v-if="store.isAdmin" class="card-actions">
            <button class="btn btn-sm btn-emerald" :disabled="busyId === 'm-' + m.id" @click="testSavedModel(m)">
              <RefreshCw :size="13" :class="{ spin: busyId === 'm-' + m.id }" />
              {{ busyId === 'm-' + m.id ? '测通中...' : '测试连通性' }}
            </button>
            <button v-if="!m.defaultConfig" class="btn btn-sm btn-primary" @click="setDefaultModel(m)">
              <Star :size="13" /> 设为默认
            </button>
            <button class="btn btn-sm" @click="openEditModel(m)">
              <Edit3 :size="13" /> 编辑 / 填写密钥
            </button>
          </div>
        </div>
      </div>
    </template>

    <!-- ==================== Tab 2: MCP Tool Servers ==================== -->
    <template v-else-if="activeTab === 'mcp'">
      <div class="glass-card info-strip">
        <ShieldCheck :size="15" color="var(--accent-emerald)" />
        <span>
          在此统一配置供 65 个协作智能体调用的 <b>MCP（Model Context Protocol）安全工具服务</b>（支持 STDIO / SSE / Streamable HTTP），内置 SSRF 元数据阻断与安全命令名白名单校验；在「智能体编排台」与「任务发起」中会自动为每个智能体展示所需工具与已绑定的 MCP 服务。
        </span>
      </div>

      <div class="card-grid">
        <div v-for="m in store.mcpServers" :key="m.id" class="glass-card item-card">
          <div class="card-top">
            <div>
              <div class="badge-row">
                <span class="pill pill-cyan mono">{{ m.transportType }}</span>
                <span class="pill pill-purple mono">{{ m.code }}</span>
                <span class="pill" :class="m.enabled ? 'pill-emerald' : 'pill-red'">{{ m.enabled ? '已启用' : '已停用' }}</span>
              </div>
              <h3 class="item-title">{{ m.name }}</h3>
            </div>
            <button v-if="store.isAdmin" class="btn btn-danger btn-sm" @click="removeMcp(m)" title="删除 MCP 服务">
              <Trash2 :size="13" />
            </button>
          </div>

          <div class="kv-list">
            <div class="kv-row">
              <span class="kv-k">{{ m.transportType === 'STDIO' ? '启动命令' : '服务端点' }}</span>
              <span class="kv-v mono" style="color:var(--accent-cyan);font-weight:600">{{ m.endpointOrCommand }}</span>
            </div>
            <div class="kv-row">
              <span class="kv-k">支持能力</span>
              <span class="kv-v" style="display:flex;flex-wrap:wrap;gap:4px">
                <span v-for="cap in parseJsonArrayToList(m.capabilitiesJson)" :key="cap" class="pill pill-slate mono" style="font-size:10.5px">{{ cap }}</span>
                <span v-if="parseJsonArrayToList(m.capabilitiesJson).length === 0" style="color:var(--text-muted)">通用</span>
              </span>
            </div>
            <div class="kv-row">
              <span class="kv-k">绑定智能体</span>
              <span class="kv-v mono" style="color:var(--text-secondary)">
                {{ parseJsonArrayToList(m.boundAgentIdsJson).map((id) => '#' + id).join('、') || '全局按需调用' }}
              </span>
            </div>
            <div class="kv-row">
              <span class="kv-k">认证凭据</span>
              <span class="kv-v">
                <span v-if="m.hasAuthToken" class="pill pill-emerald mono">{{ m.authHeaderName }}: {{ m.authTokenMasked }}</span>
                <span v-else style="color:var(--text-muted)">无认证令牌</span>
              </span>
            </div>
          </div>

          <div class="test-status-box" :class="m.lastTestStatus === 'SUCCESS' ? 'ok' : m.lastTestStatus === 'FAILED' ? 'err' : ''">
            <div style="display:flex;align-items:center;gap:6px;font-weight:600">
              <CheckCircle2 v-if="m.lastTestStatus === 'SUCCESS'" :size="14" color="var(--accent-emerald)" />
              <XCircle v-else-if="m.lastTestStatus === 'FAILED'" :size="14" color="var(--sev-critical)" />
              <Wifi v-else :size="14" color="var(--text-muted)" />
              <span>连通状态：{{ connectivityStatusZh(m.lastTestStatus) }}</span>
              <span v-if="m.lastLatencyMs" class="mono" style="margin-left:auto;font-size:11px">{{ m.lastLatencyMs }} ms</span>
            </div>
            <div v-if="m.lastTestMessage" class="test-msg">{{ m.lastTestMessage }}</div>
          </div>

          <div v-if="m.notes" class="item-notes">{{ m.notes }}</div>

          <div v-if="store.isAdmin" class="card-actions">
            <button class="btn btn-sm btn-emerald" :disabled="busyId === 'mcp-' + m.id" @click="testMcp(m)">
              <RefreshCw :size="13" :class="{ spin: busyId === 'mcp-' + m.id }" />
              {{ busyId === 'mcp-' + m.id ? '检测中...' : '安全连通性检测' }}
            </button>
            <button class="btn btn-sm" @click="openEditMcp(m)">
              <Edit3 :size="13" /> 编辑配置
            </button>
          </div>
        </div>
      </div>
    </template>

    <!-- ==================== Tab 3: Proxy IP Pool ==================== -->
    <template v-else-if="activeTab === 'proxies'">
      <div class="glass-card info-strip">
        <ShieldCheck :size="15" color="var(--accent-emerald)" />
        <span>
          此处维护的代理 IP 节点保存在本地数据库 <span class="mono">data/db/</span> 中，密码脱敏存储且内置云元数据 SSRF 防护；发起任务时可直接选用或临时输入。
        </span>
      </div>

      <div class="card-grid">
        <div v-for="p in store.proxies" :key="p.id" class="glass-card item-card" :class="{ 'is-default': p.defaultConfig }">
          <div class="card-top">
            <div>
              <div class="badge-row">
                <span v-if="p.defaultConfig" class="pill pill-cyan">★ 默认推荐代理</span>
                <span class="pill pill-purple mono">{{ p.protocol }}</span>
                <span class="pill pill-slate">{{ p.exitRegion || '自定义出口' }}</span>
                <span class="pill" :class="p.enabled ? 'pill-emerald' : 'pill-red'">{{ p.enabled ? '可用' : '已停用' }}</span>
              </div>
              <h3 class="item-title">{{ p.name }}</h3>
            </div>
            <button v-if="store.isAdmin" class="btn btn-danger btn-sm" @click="removeProxy(p)" title="删除节点">
              <Trash2 :size="13" />
            </button>
          </div>

          <div class="proxy-endpoint mono">{{ p.protocol.toLowerCase() }}://{{ p.host }}:{{ p.port }}</div>

          <div class="kv-list">
            <div class="kv-row">
              <span class="kv-k">代理认证</span>
              <span class="kv-v">
                <span v-if="p.username" class="pill pill-cyan mono">账号：{{ p.username }} {{ p.hasPassword ? '（已设密码）' : '' }}</span>
                <span v-else style="color:var(--text-muted)">无账号密码认证</span>
              </span>
            </div>
            <div class="kv-row">
              <span class="kv-k">免代理白名单</span>
              <span class="kv-v mono" style="font-size:11.5px;color:var(--text-secondary)">{{ p.bypassHosts || '无' }}</span>
            </div>
          </div>

          <div class="test-status-box" :class="p.lastCheckStatus === 'REACHABLE' ? 'ok' : p.lastCheckStatus === 'UNREACHABLE' ? 'err' : ''">
            <div style="display:flex;align-items:center;gap:6px;font-weight:600">
              <CheckCircle2 v-if="p.lastCheckStatus === 'REACHABLE'" :size="14" color="var(--accent-emerald)" />
              <XCircle v-else-if="p.lastCheckStatus === 'UNREACHABLE'" :size="14" color="var(--sev-critical)" />
              <Wifi v-else :size="14" color="var(--text-muted)" />
              <span>端口状态：{{ connectivityStatusZh(p.lastCheckStatus) }}</span>
              <span v-if="p.lastLatencyMs" class="mono" style="margin-left:auto;font-size:11px">{{ p.lastLatencyMs }} ms</span>
            </div>
            <div v-if="p.lastCheckMessage" class="test-msg">{{ p.lastCheckMessage }}</div>
          </div>

          <div v-if="p.notes" class="item-notes">{{ p.notes }}</div>

          <div v-if="store.isAdmin" class="card-actions">
            <button class="btn btn-sm btn-emerald" :disabled="busyId === 'p-' + p.id" @click="testSavedProxy(p)">
              <RefreshCw :size="13" :class="{ spin: busyId === 'p-' + p.id }" />
              {{ busyId === 'p-' + p.id ? '探活中...' : '检测代理连通性' }}
            </button>
            <button v-if="!p.defaultConfig" class="btn btn-sm btn-primary" @click="setDefaultProxy(p)">
              <Star :size="13" /> 设为默认推荐
            </button>
            <button class="btn btn-sm" @click="openEditProxy(p)">
              <Edit3 :size="13" /> 编辑节点
            </button>
          </div>
        </div>
      </div>
    </template>

    <!-- ==================== Tab 4: Hardened Client Agent Nodes ==================== -->
    <template v-else-if="activeTab === 'nodes' && store.isAdmin">
      <div class="glass-card info-strip">
        <ShieldAlert :size="15" color="var(--accent-emerald)" />
        <span>
          <b>零信任防反向控制客户端网关（Anti-Reverse-Control）：</b>每个远程 Linux / Windows 客户端节点仅持有单节点 HMAC-SHA256 凭证，强制 ±60s 防重放时间窗 + Nonce 去重 + 滑动限流 + 载荷大小/路径穿越过滤 + 连续 5 次违规自动安全隔离熔断。即使客户端 VM 被完全接管，也无法反向操控管理平台、篡改其他节点或触发服务端代码执行。
        </span>
      </div>

      <div class="card-grid" v-if="agentNodes.length">
        <div v-for="n in agentNodes" :key="n.nodeId" class="glass-card item-card">
          <div class="card-top">
            <div>
              <div class="badge-row">
                <span class="pill pill-cyan mono">{{ n.nodeId }}</span>
                <span class="pill pill-purple mono">{{ n.osType }}</span>
                <span class="pill" :class="n.status === 'ACTIVE' ? 'pill-emerald' : 'pill-red'">
                  {{ n.status === 'ACTIVE' ? '正常在线/受控' : n.status === 'QUARANTINED' ? '已安全隔离熔断' : n.status }}
                </span>
                <span v-if="n.anomalyCount > 0" class="pill pill-amber mono">异常告警 {{ n.anomalyCount }}/5</span>
              </div>
              <h3 class="item-title">{{ n.name }}</h3>
            </div>
            <button class="btn btn-danger btn-sm" @click="removeAgentNode(n)" title="删除节点"><Trash2 :size="13" /></button>
          </div>

          <div class="kv-list">
            <div class="kv-row">
              <span class="kv-k">主机与系统</span>
              <span class="kv-v mono">{{ n.hostname || '尚未上报' }} · {{ n.osVersion || '-' }}</span>
            </div>
            <div class="kv-row">
              <span class="kv-k">来源 IP / 延迟</span>
              <span class="kv-v mono">{{ n.lastClientIp || '-' }} · {{ n.lastHeartbeatLatencyMs ? n.lastHeartbeatLatencyMs + ' ms' : '-' }} · 已完成 {{ n.totalTasksExecuted }} 任务</span>
            </div>
            <div class="kv-row">
              <span class="kv-k">已探知工具</span>
              <span class="kv-v" style="display:flex;flex-wrap:wrap;gap:4px">
                <span v-for="t in parseJsonArrayToList(n.installedToolsJson).slice(0, 12)" :key="t" class="pill pill-slate mono" style="font-size:10px">{{ t }}</span>
                <span v-if="parseJsonArrayToList(n.installedToolsJson).length === 0" style="color:var(--text-muted)">待心跳/工具盘点上报</span>
              </span>
            </div>
            <div v-if="n.lastAnomalyReason" class="kv-row">
              <span class="kv-k">最近告警</span>
              <span class="kv-v" style="color:var(--sev-critical);font-size:11.5px">{{ n.lastAnomalyReason }}</span>
            </div>
          </div>

          <div class="card-actions" style="align-items:center">
            <select class="select" v-model="dispatchActionMap[n.nodeId]" style="font-size:11.5px;padding:4px 8px">
              <option value="HEALTH_CHECK">HEALTH_CHECK（健康体检）</option>
              <option value="TOOL_INVENTORY">TOOL_INVENTORY（安全工具盘点）</option>
              <option value="WORKSPACE_SYNC_CHECK">WORKSPACE_SYNC_CHECK（工作区状态）</option>
              <option value="AUTHORIZED_DIAGNOSTIC">AUTHORIZED_DIAGNOSTIC（只读环境诊断）</option>
            </select>
            <button class="btn btn-sm btn-primary" :disabled="n.status !== 'ACTIVE'" @click="dispatchNodeTask(n)">
              <Play :size="12" /> 派发白名单任务
            </button>
            <button class="btn btn-sm" :class="n.status === 'ACTIVE' ? 'btn-danger' : 'btn-emerald'" @click="toggleQuarantineNode(n)">
              <Lock v-if="n.status === 'ACTIVE'" :size="12" />
              <Unlock v-else :size="12" />
              {{ n.status === 'ACTIVE' ? '一键安全隔离' : '解除隔离' }}
            </button>
            <button class="btn btn-sm" @click="rotateSecret(n)">
              <KeyRound :size="12" /> 轮换密钥
            </button>
          </div>
        </div>
      </div>
      <div v-else class="glass-card" style="padding:24px;text-align:center;color:var(--text-secondary)">
        尚未注册远程客户端节点。点击右上角「注册受限客户端节点」后，在 Kali Linux / Ubuntu / Windows 虚拟机运行 <span class="mono">python3 canjian_security_agent_client.py</span> 即可安全接入。
      </div>

      <!-- Recent Client Tasks & Security Audit Logs -->
      <div class="card-grid">
        <div class="glass-card" style="overflow:hidden">
          <div class="glass-card-header">
            <h3 class="glass-card-title">最近白名单下发任务（{{ nodeTasks.length }}）</h3>
          </div>
          <div style="max-height:280px;overflow:auto">
            <table class="data-table">
              <thead>
                <tr><th>任务 ID</th><th>节点</th><th>白名单动作</th><th>状态</th><th>摘要</th></tr>
              </thead>
              <tbody>
                <tr v-for="t in nodeTasks.slice(0, 20)" :key="t.id">
                  <td class="mono" style="font-size:11px">{{ t.taskId }}</td>
                  <td class="mono">{{ t.nodeId }}</td>
                  <td class="mono">{{ t.actionType }}</td>
                  <td><span class="pill" :class="t.status === 'COMPLETED' ? 'pill-emerald' : t.status === 'FAILED' ? 'pill-red' : 'pill-cyan'">{{ t.status }}</span></td>
                  <td style="font-size:11.5px;max-width:200px">{{ t.resultSummary || '-' }}</td>
                </tr>
                <tr v-if="nodeTasks.length === 0"><td colspan="5" style="text-align:center;color:var(--text-muted)">暂无客户端任务记录</td></tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="glass-card" style="overflow:hidden">
          <div class="glass-card-header">
            <h3 class="glass-card-title">防反控安全审计日志（{{ nodeAuditLogs.length }}）</h3>
          </div>
          <div style="max-height:280px;overflow:auto">
            <table class="data-table">
              <thead>
                <tr><th>时间</th><th>节点</th><th>事件</th><th>详情</th></tr>
              </thead>
              <tbody>
                <tr v-for="lg in nodeAuditLogs.slice(0, 30)" :key="lg.id">
                  <td class="mono" style="font-size:11px;white-space:nowrap">{{ (lg.createdAt || '').slice(11, 19) }}</td>
                  <td class="mono">{{ lg.nodeId }}</td>
                  <td>
                    <span class="pill" :class="lg.severity === 'CRITICAL' ? 'pill-red' : lg.severity === 'WARN' ? 'pill-amber' : 'pill-emerald'">
                      {{ lg.eventType }}
                    </span>
                  </td>
                  <td style="font-size:11.5px">{{ lg.detail }}</td>
                </tr>
                <tr v-if="nodeAuditLogs.length === 0"><td colspan="4" style="text-align:center;color:var(--text-muted)">暂无安全审计记录</td></tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </template>

    <!-- ==================== Tab 5: Users & Account Security ==================== -->
    <template v-else-if="activeTab === 'users'">
      <div class="card-grid">
        <div class="glass-card item-card">
          <h3 class="item-title" style="margin-top:0">修改我的登录密码</h3>
          <div class="field">
            <label>当前密码</label>
            <input class="input" type="password" v-model="pwdForm.currentPassword" placeholder="请输入当前密码" />
          </div>
          <div class="field">
            <label>新密码（至少 8 位）</label>
            <input class="input" type="password" v-model="pwdForm.newPassword" placeholder="建议使用大小写字母+数字+符号组合" />
          </div>
          <div class="field">
            <label>确认新密码</label>
            <input class="input" type="password" v-model="pwdForm.confirmPassword" placeholder="再次输入新密码" />
          </div>
          <div>
            <button class="btn btn-primary" @click="submitChangePassword"><KeyRound :size="14" /> 更新登录密码</button>
          </div>
        </div>

        <div class="glass-card item-card">
          <h3 class="item-title" style="margin-top:0">当前会话与租户安全策略</h3>
          <div class="kv-list">
            <div class="kv-row"><span class="kv-k">登录账号</span><span class="kv-v mono">{{ store.currentUser?.username }}</span></div>
            <div class="kv-row"><span class="kv-k">显示名称</span><span class="kv-v">{{ store.currentUser?.displayName }}</span></div>
            <div class="kv-row"><span class="kv-k">权限角色</span><span class="kv-v"><span class="pill" :class="store.isAdmin ? 'pill-purple' : 'pill-cyan'">{{ store.isAdmin ? 'ADMIN（系统管理员）' : 'USER（普通用户）' }}</span></span></div>
            <div class="kv-row"><span class="kv-k">隔离策略</span><span class="kv-v" style="color:var(--text-secondary)">普通用户仅可查看和操作本人发起的测试批次、漏洞发现、账本与工作区文件，严格防水平越权（IDOR）与垂直越权。</span></div>
          </div>
        </div>
      </div>

      <div v-if="store.isAdmin" class="glass-card" style="overflow:hidden">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Users :size="15" /> 平台用户账号列表（{{ users.length }}）</h3>
        </div>
        <div style="overflow:auto">
          <table class="data-table">
            <thead>
              <tr><th>ID</th><th>用户名</th><th>姓名</th><th>角色</th><th>状态</th><th>失败次数/锁定</th><th>最近登录</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="u in users" :key="u.id">
                <td class="mono">{{ u.id }}</td>
                <td class="mono" style="font-weight:700">{{ u.username }}</td>
                <td>{{ u.displayName }}</td>
                <td><span class="pill" :class="u.role === 'ADMIN' ? 'pill-purple' : 'pill-cyan'">{{ u.role === 'ADMIN' ? '管理员' : '普通用户' }}</span></td>
                <td><span class="pill" :class="u.enabled ? 'pill-emerald' : 'pill-red'">{{ u.enabled ? '启用' : '停用' }}</span></td>
                <td class="mono">{{ u.failedLoginAttempts || 0 }} {{ u.lockedUntil ? '· 已锁定' : '' }}</td>
                <td class="mono" style="font-size:11.5px;color:var(--text-muted)">{{ u.lastLoginAt ? u.lastLoginAt.slice(0, 19).replace('T', ' ') : '从未登录' }}</td>
                <td style="display:flex;gap:6px;flex-wrap:wrap">
                  <button class="btn btn-sm" @click="toggleUserEnabled(u)">{{ u.enabled ? '停用' : '启用' }}</button>
                  <button v-if="u.lockedUntil || (u.failedLoginAttempts || 0) > 0" class="btn btn-sm btn-emerald" @click="unlockUser(u)">解锁</button>
                  <button v-if="u.id !== store.currentUser?.id" class="btn btn-sm btn-danger" @click="deleteUserAccount(u)">删除</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </template>

    <!-- ==================== Add / Edit Model Modal ==================== -->
    <div v-if="showModelModal" class="modal-backdrop" @click.self="showModelModal = false">
      <div class="modal-panel" style="max-width: 720px">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <Cpu :size="16" color="var(--accent-cyan)" />
            {{ editingModelId ? '编辑大模型接入配置' : '新增大模型接入配置' }}
          </h3>
          <button class="btn btn-sm" @click="showModelModal = false"><X :size="14" /></button>
        </div>

        <div class="modal-body">
          <div class="preset-mini-bar">
            <span style="font-size:11.5px;color:var(--text-secondary)">快速填充：</span>
            <button v-for="p in providerPresets" :key="p.provider" class="btn btn-sm" @click="applyPresetToForm(p)">{{ p.label }}</button>
          </div>
          <div class="grid-2">
            <div class="field"><label>配置展示名称 *</label><input class="input" v-model="modelForm.name" /></div>
            <div class="field">
              <label>模型厂商 / 协议类型 *</label>
              <select class="select" v-model="modelForm.provider">
                <option value="DEEPSEEK">深度求索 DeepSeek</option>
                <option value="QWEN">阿里云通义千问（百炼）</option>
                <option value="ZHIPU">智谱清言 GLM</option>
                <option value="OPENAI">OpenAI 官方/中转</option>
                <option value="ANTHROPIC">Anthropic Claude</option>
                <option value="GEMINI">Google Gemini</option>
                <option value="OLLAMA">本地 Ollama（免密钥）</option>
                <option value="OPENAI_COMPATIBLE">自建 OpenAI 兼容网关</option>
              </select>
            </div>
          </div>
          <div class="grid-2">
            <div class="field"><label>接口地址（Base URL）*</label><input class="input mono" v-model="modelForm.baseUrl" /></div>
            <div class="field"><label>模型标识（Model ID）*</label><input class="input mono" v-model="modelForm.modelId" /></div>
          </div>
          <div class="field">
            <label>API 密钥 <span v-if="editingModelId" style="color:var(--accent-cyan)">（留空保持原密钥）</span></label>
            <div style="display:flex;gap:8px">
              <input class="input mono" style="flex:1" :type="showApiKeyText ? 'text' : 'password'" v-model="modelForm.apiKey" placeholder="sk-..." />
              <button class="btn btn-sm" @click="showApiKeyText = !showApiKeyText" type="button">
                <EyeOff v-if="showApiKeyText" :size="14" /><Eye v-else :size="14" />
              </button>
            </div>
          </div>
          <div class="grid-3">
            <div class="field">
              <label>智能体角色绑定</label>
              <select class="select" v-model="modelForm.roleBinding">
                <option value="ALL">全局默认（所有智能体）</option>
                <option value="COMMANDER">总控编排与侦察（#1~#2）</option>
                <option value="DETECTION">并行安全检测组（#3~#18）</option>
                <option value="QA_REPORT">质量复核与报告（#19~#24）</option>
              </select>
            </div>
            <div class="field"><label>采样温度</label><input class="input mono" type="number" step="0.05" min="0" max="2" v-model.number="modelForm.temperature" /></div>
            <div class="field">
              <label>最大输出 / 超时(秒)</label>
              <div style="display:flex;gap:6px">
                <input class="input mono" type="number" v-model.number="modelForm.maxTokens" style="width:55%" />
                <input class="input mono" type="number" v-model.number="modelForm.timeoutSeconds" style="width:45%" />
              </div>
            </div>
          </div>
          <div class="field"><label>备注说明</label><input class="input" v-model="modelForm.notes" /></div>
          <div style="display:flex;gap:18px;align-items:center;flex-wrap:wrap">
            <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;cursor:pointer"><input type="checkbox" v-model="modelForm.enabled" /> 启用</label>
            <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;cursor:pointer"><input type="checkbox" v-model="modelForm.defaultConfig" /> 设为默认模型</label>
            <button class="btn btn-sm btn-emerald" style="margin-left:auto" :disabled="testingModelDraft" @click="testDraftModel">
              <Wifi :size="13" /> {{ testingModelDraft ? '测通中...' : '测试连通性' }}
            </button>
          </div>
          <div v-if="modelDraftTestRes" class="test-status-box" :class="modelDraftTestRes.success ? 'ok' : 'err'">
            <div><b>{{ modelDraftTestRes.success ? '✓ 测试通过' : '✕ 测试失败' }}</b>（{{ modelDraftTestRes.latencyMs }} ms）</div>
            <div class="test-msg">{{ modelDraftTestRes.message }}</div>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:6px">
            <button class="btn" @click="showModelModal = false">取消</button>
            <button class="btn btn-primary" @click="saveModel">保存大模型配置</button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== Add / Edit MCP Modal ==================== -->
    <div v-if="showMcpModal" class="modal-backdrop" @click.self="showMcpModal = false">
      <div class="modal-panel" style="max-width: 700px">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Plug :size="16" color="var(--accent-emerald)" /> {{ editingMcpId ? '编辑 MCP 工具服务' : '新增 MCP 工具服务' }}</h3>
          <button class="btn btn-sm" @click="showMcpModal = false"><X :size="14" /></button>
        </div>
        <div class="modal-body">
          <div class="grid-2">
            <div class="field"><label>MCP 服务名称 *</label><input class="input" v-model="mcpForm.name" /></div>
            <div class="field"><label>服务唯一编码 *</label><input class="input mono" v-model="mcpForm.code" :disabled="Boolean(editingMcpId)" /></div>
          </div>
          <div class="grid-2">
            <div class="field">
              <label>传输协议类型 *</label>
              <select class="select" v-model="mcpForm.transportType">
                <option value="STREAMABLE_HTTP">STREAMABLE_HTTP（推荐）</option>
                <option value="SSE">SSE（Server-Sent Events）</option>
                <option value="STDIO">STDIO（本机安全可执行程序）</option>
              </select>
            </div>
            <div class="field"><label>超时时间（秒）</label><input class="input mono" type="number" min="5" max="300" v-model.number="mcpForm.timeoutSeconds" /></div>
          </div>
          <div class="field">
            <label>{{ mcpForm.transportType === 'STDIO' ? '可执行程序名或绝对路径（禁止管道/元字符）*' : 'MCP HTTP/SSE 服务端点 URL *' }}</label>
            <input class="input mono" v-model="mcpForm.endpointOrCommand" :placeholder="mcpForm.transportType === 'STDIO' ? 'npx / python3 / uvx' : 'http://127.0.0.1:8081/mcp'" />
          </div>
          <div class="grid-2">
            <div class="field"><label>能力标签（逗号分隔）</label><input class="input mono" v-model="mcpForm.capabilitiesText" placeholder="http_probe, web_discovery, nuclei" /></div>
            <div class="field"><label>绑定智能体编号（逗号分隔，1~65）</label><input class="input mono" v-model="mcpForm.boundAgentIdsText" placeholder="2, 3, 4, 5, 10" /></div>
          </div>
          <div class="grid-2">
            <div class="field"><label>认证请求头名称</label><input class="input mono" v-model="mcpForm.authHeaderName" placeholder="Authorization" /></div>
            <div class="field">
              <label>认证令牌 <span v-if="editingMcpId" style="color:var(--accent-cyan)">（留空保持不变）</span></label>
              <div style="display:flex;gap:6px">
                <input class="input mono" style="flex:1" :type="showMcpToken ? 'text' : 'password'" v-model="mcpForm.authTokenSecret" placeholder="Bearer xxx（可选）" />
                <button class="btn btn-sm" type="button" @click="showMcpToken = !showMcpToken"><EyeOff v-if="showMcpToken" :size="14" /><Eye v-else :size="14" /></button>
              </div>
            </div>
          </div>
          <div class="field"><label>备注说明</label><input class="input" v-model="mcpForm.notes" /></div>
          <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;cursor:pointer"><input type="checkbox" v-model="mcpForm.enabled" /> 启用该 MCP 工具服务</label>
          <div style="display:flex;justify-content:flex-end;gap:10px">
            <button class="btn" @click="showMcpModal = false">取消</button>
            <button class="btn btn-primary" @click="saveMcp">保存 MCP 服务</button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== Add / Edit Proxy Modal ==================== -->
    <div v-if="showProxyModal" class="modal-backdrop" @click.self="showProxyModal = false">
      <div class="modal-panel" style="max-width: 660px">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Network :size="16" color="var(--accent-emerald)" /> {{ editingProxyId ? '编辑代理 IP 节点' : '新增代理 IP 节点' }}</h3>
          <button class="btn btn-sm" @click="showProxyModal = false"><X :size="14" /></button>
        </div>
        <div class="modal-body">
          <div class="grid-2">
            <div class="field"><label>代理节点名称 *</label><input class="input" v-model="proxyForm.name" /></div>
            <div class="field">
              <label>代理协议 *</label>
              <select class="select" v-model="proxyForm.protocol">
                <option value="HTTP">HTTP</option>
                <option value="HTTPS">HTTPS</option>
                <option value="SOCKS5">SOCKS5</option>
              </select>
            </div>
          </div>
          <div class="grid-2">
            <div class="field"><label>代理主机 / IP *</label><input class="input mono" v-model="proxyForm.host" /></div>
            <div class="field"><label>端口 *</label><input class="input mono" type="number" min="1" max="65535" v-model.number="proxyForm.port" /></div>
          </div>
          <div class="grid-2">
            <div class="field"><label>用户名（可选）</label><input class="input mono" v-model="proxyForm.username" /></div>
            <div class="field">
              <label>密码（可选）</label>
              <div style="display:flex;gap:8px">
                <input class="input mono" style="flex:1" :type="showProxyPwdText ? 'text' : 'password'" v-model="proxyForm.password" />
                <button class="btn btn-sm" @click="showProxyPwdText = !showProxyPwdText" type="button"><EyeOff v-if="showProxyPwdText" :size="14" /><Eye v-else :size="14" /></button>
              </div>
            </div>
          </div>
          <div class="grid-2">
            <div class="field"><label>出口地区</label><input class="input" v-model="proxyForm.exitRegion" /></div>
            <div class="field"><label>免代理白名单</label><input class="input mono" v-model="proxyForm.bypassHosts" /></div>
          </div>
          <div class="field"><label>备注说明</label><input class="input" v-model="proxyForm.notes" /></div>
          <div style="display:flex;gap:18px;align-items:center;flex-wrap:wrap">
            <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;cursor:pointer"><input type="checkbox" v-model="proxyForm.enabled" /> 启用</label>
            <label style="display:flex;align-items:center;gap:6px;font-size:12.5px;cursor:pointer"><input type="checkbox" v-model="proxyForm.defaultConfig" /> 设为默认推荐</label>
            <button class="btn btn-sm btn-emerald" style="margin-left:auto" :disabled="testingProxyDraft" @click="testDraftProxy">
              <Wifi :size="13" /> {{ testingProxyDraft ? '探测中...' : '检测连通性' }}
            </button>
          </div>
          <div v-if="proxyDraftTestRes" class="test-status-box" :class="proxyDraftTestRes.success ? 'ok' : 'err'">
            <div><b>{{ proxyDraftTestRes.success ? '✓ 端口可达' : '✕ 端口不可达' }}</b>（{{ proxyDraftTestRes.latencyMs }} ms）</div>
            <div class="test-msg">{{ proxyDraftTestRes.message }}</div>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px">
            <button class="btn" @click="showProxyModal = false">取消</button>
            <button class="btn btn-primary" @click="saveProxy">保存代理节点</button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== Register Client Node Modal ==================== -->
    <div v-if="showRegisterNodeModal" class="modal-backdrop" @click.self="showRegisterNodeModal = false">
      <div class="modal-panel" style="max-width: 540px">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Server :size="16" color="var(--accent-cyan)" /> 注册零信任受限客户端节点</h3>
          <button class="btn btn-sm" @click="showRegisterNodeModal = false"><X :size="14" /></button>
        </div>
        <div class="modal-body">
          <div class="field"><label>节点 ID（留空自动生成，3~64 位字母数字）</label><input class="input mono" v-model="newNodeForm.nodeId" placeholder="例如：kali-vm-01" /></div>
          <div class="field"><label>节点显示名称 *</label><input class="input" v-model="newNodeForm.name" /></div>
          <div class="field">
            <label>操作系统内核</label>
            <select class="select" v-model="newNodeForm.osType">
              <option value="LINUX">Linux（Kali / Ubuntu / Debian / Rocky）</option>
              <option value="WINDOWS">Windows</option>
            </select>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px">
            <button class="btn" @click="showRegisterNodeModal = false">取消</button>
            <button class="btn btn-primary" @click="registerNode">生成节点与一次性 HMAC 密钥</button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== Reveal One-Time HMAC Secret Modal ==================== -->
    <div v-if="revealedSecretModal" class="modal-backdrop" @click.self="revealedSecretModal = null">
      <div class="modal-panel" style="max-width: 640px">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><KeyRound :size="16" color="var(--sev-medium)" /> 请立即保存客户端一次性 HMAC 密钥</h3>
          <button class="btn btn-sm" @click="revealedSecretModal = null"><X :size="14" /></button>
        </div>
        <div class="modal-body">
          <div style="font-size:12.5px;color:var(--sev-medium)">
            出于零信任防反控安全原则，该密钥仅在此处明文展示一次，关闭后平台界面不再回显；若客户端泄露可随时一键隔离或轮换密钥。
          </div>
          <div class="field">
            <label>节点 ID</label>
            <div style="display:flex;gap:8px">
              <input class="input mono" style="flex:1" :value="revealedSecretModal.nodeId" readonly />
              <button class="btn btn-sm" @click="copyText(revealedSecretModal.nodeId, '节点 ID')"><Copy :size="13" /> 复制</button>
            </div>
          </div>
          <div class="field">
            <label>节点专属 HMAC-SHA256 密钥</label>
            <div style="display:flex;gap:8px">
              <input class="input mono" style="flex:1" :value="revealedSecretModal.secret" readonly />
              <button class="btn btn-sm btn-primary" @click="copyText(revealedSecretModal.secret, 'HMAC 密钥')"><Copy :size="13" /> 复制密钥</button>
            </div>
          </div>
          <div class="field">
            <label>Linux / Kali VM 启动命令示例（请将平台 IP 替换为宿主机可达地址）</label>
            <pre class="cmd-pre mono">python3 canjian_security_agent_client.py --server http://&lt;管理平台IP&gt;:18080 --node-id {{ revealedSecretModal.nodeId }} --secret {{ revealedSecretModal.secret }}</pre>
          </div>
          <div style="display:flex;justify-content:flex-end">
            <button class="btn btn-primary" @click="revealedSecretModal = null">我已妥善保存，关闭弹窗</button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== Create User Modal ==================== -->
    <div v-if="showCreateUserModal" class="modal-backdrop" @click.self="showCreateUserModal = false">
      <div class="modal-panel" style="max-width: 500px">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Users :size="16" color="var(--accent-cyan)" /> 新增平台用户账号</h3>
          <button class="btn btn-sm" @click="showCreateUserModal = false"><X :size="14" /></button>
        </div>
        <div class="modal-body">
          <div class="field"><label>登录用户名 *</label><input class="input mono" v-model="userForm.username" placeholder="3~40 位字母/数字/下划线" /></div>
          <div class="field"><label>显示名称</label><input class="input" v-model="userForm.displayName" placeholder="例如：安全测试工程师A" /></div>
          <div class="field"><label>初始密码（至少 8 位）*</label><input class="input" type="password" v-model="userForm.password" /></div>
          <div class="field">
            <label>角色权限</label>
            <select class="select" v-model="userForm.role">
              <option value="USER">USER（普通用户 · 仅限个人任务与发现）</option>
              <option value="ADMIN">ADMIN（系统管理员 · 全局配置与用户管理）</option>
            </select>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px">
            <button class="btn" @click="showCreateUserModal = false">取消</button>
            <button class="btn btn-primary" @click="createUserAccount">创建账号</button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.settings-page { display: flex; flex-direction: column; gap: 14px; }
.summary-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.stat-card { padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.stat-label { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--text-secondary); }
.stat-value { font-size: 24px; font-weight: 800; color: var(--text-primary); }
.stat-value-sm { font-size: 14px; font-weight: 700; color: var(--accent-cyan); overflow-wrap: break-word; line-height: 1.4; }
.stat-sub { font-size: 11.5px; color: var(--text-muted); }

.tab-header { padding: 12px 16px; display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.mode-tabs { display: flex; gap: 4px; flex-wrap: wrap; background: var(--bg-muted); padding: 4px; border-radius: 10px; border: 1px solid var(--border-subtle); }
.tab-btn { border: none; background: transparent; color: var(--text-secondary); padding: 7px 12px; border-radius: 7px; font-size: 12.5px; font-weight: 600; cursor: pointer; display: inline-flex; align-items: center; gap: 6px; }
.tab-btn:hover { color: var(--text-primary); }
.tab-btn.active { background: var(--bg-panel); color: var(--accent-cyan); box-shadow: 0 1px 2px rgba(0, 0, 0, 0.14); }

.quick-presets { padding: 11px 16px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.preset-chips { display: flex; gap: 6px; flex-wrap: wrap; }
.info-strip { padding: 11px 16px; display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: var(--accent-emerald); background: rgba(16, 185, 129, 0.08); line-height: 1.5; }

.notice-bar { padding: 10px 14px; border-radius: 10px; background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.35); color: var(--accent-emerald); font-size: 13px; }
.notice-err { background: rgba(239, 68, 68, 0.12); border-color: rgba(239, 68, 68, 0.4); color: var(--sev-critical); }

.card-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.item-card { padding: 16px; display: flex; flex-direction: column; gap: 11px; }
.item-card.is-default { border-color: var(--border-accent); }
.card-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
.badge-row { display: flex; gap: 6px; flex-wrap: wrap; }
.item-title { margin: 8px 0 0; font-size: 15.5px; font-weight: 700; color: var(--text-primary); }
.proxy-endpoint { font-size: 15px; font-weight: 700; color: var(--accent-emerald); padding: 8px 12px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid rgba(16, 185, 129, 0.28); }

.kv-list { display: flex; flex-direction: column; gap: 6px; }
.kv-row { display: flex; gap: 10px; align-items: baseline; font-size: 12.5px; }
.kv-k { width: 88px; flex-shrink: 0; color: var(--text-muted); font-size: 12px; }
.kv-v { flex: 1; word-break: break-all; color: var(--text-primary); }

.test-status-box { padding: 9px 11px; border-radius: 9px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); font-size: 12px; color: var(--text-secondary); }
.test-status-box.ok { background: rgba(16, 185, 129, 0.1); border-color: rgba(16, 185, 129, 0.35); color: var(--accent-emerald); }
.test-status-box.err { background: rgba(239, 68, 68, 0.1); border-color: rgba(239, 68, 68, 0.35); color: var(--sev-critical); }
.test-msg { margin-top: 4px; font-size: 11.5px; line-height: 1.45; opacity: 0.92; word-break: break-word; }

.item-notes { font-size: 12px; color: var(--text-secondary); line-height: 1.45; }
.card-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: auto; padding-top: 4px; }

.modal-body { padding: 16px 20px; display: flex; flex-direction: column; gap: 12px; }
.preset-mini-bar { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; padding-bottom: 6px; border-bottom: 1px solid var(--border-subtle); }
.grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.grid-3 { display: grid; grid-template-columns: 1.2fr 0.8fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); font-weight: 500; }
.cmd-pre {
  margin: 0;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  color: var(--text-primary);
  font-size: 11.5px;
  white-space: pre-wrap;
  word-break: break-all;
}

.spin { animation: spin 0.9s linear infinite; }
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }

@media (max-width: 1180px) {
  .summary-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .card-grid { grid-template-columns: 1fr; }
}
</style>
