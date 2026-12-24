import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, LEGACY_TOKEN_STORAGE_KEY, TOKEN_STORAGE_KEY } from '@/api/client'
import type {
  AuthUser,
  DashboardOverview,
  GeoPreset,
  LlmModelConfig,
  McpServerConfig,
  ProxyProfile,
  RunListEntry,
  SettingsSummary,
  SkillSummary,
  SystemMetrics,
  ToolchainProfileSpec
} from '@/types'
import { agentNameZh, agentStatusZh, findingStatusZh, phaseZh, severityZh, sseEventZh, verifierStageZh } from '@/utils/zhMap'

function readMigratedPreference(canonicalKey: string, legacyKey: string, fallback: string): string {
  const canonical = localStorage.getItem(canonicalKey)
  if (canonical !== null) return canonical
  const legacy = localStorage.getItem(legacyKey)
  if (legacy !== null) {
    localStorage.setItem(canonicalKey, legacy)
    return legacy
  }
  return fallback
}

export const usePlatformStore = defineStore('platform', () => {
  // Authentication & Session State
  const token = ref<string>(localStorage.getItem(TOKEN_STORAGE_KEY) || '')
  const currentUser = ref<AuthUser | null>(null)
  const authReady = ref<boolean>(false)
  const isAuthenticated = computed(() => Boolean(token.value && currentUser.value))
  const isAdmin = computed(() => currentUser.value?.role?.toUpperCase() === 'ADMIN')

  const overview = ref<DashboardOverview | null>(null)
  const runs = ref<RunListEntry[]>([])
  const geoPresets = ref<GeoPreset[]>([])
  const skillSummary = ref<SkillSummary | null>(null)
  const toolchainProfiles = ref<ToolchainProfileSpec[]>([])
  const models = ref<LlmModelConfig[]>([])
  const proxies = ref<ProxyProfile[]>([])
  const mcpServers = ref<McpServerConfig[]>([])
  const settingsSummary = ref<SettingsSummary | null>(null)
  const systemMetrics = ref<SystemMetrics | null>(null)

  // UI Preferences (ARTEX Studio Admin style)
  const theme = ref<'dark' | 'light'>(readMigratedPreference('canjian-theme', 'duoagent-theme', 'dark') as 'dark' | 'light')
  const density = ref<'comfortable' | 'compact'>(readMigratedPreference('canjian-density', 'duoagent-density', 'comfortable') as 'comfortable' | 'compact')
  const sidebarCollapsed = ref<boolean>(readMigratedPreference('canjian-sidebar', 'duoagent-sidebar', '0') === '1')

  function applyPreferences() {
    document.documentElement.dataset.theme = theme.value
    document.documentElement.dataset.density = density.value
  }

  function toggleTheme() {
    theme.value = theme.value === 'dark' ? 'light' : 'dark'
    localStorage.setItem('canjian-theme', theme.value)
    applyPreferences()
  }

  function toggleDensity() {
    density.value = density.value === 'comfortable' ? 'compact' : 'comfortable'
    localStorage.setItem('canjian-density', density.value)
    applyPreferences()
  }

  function toggleSidebar() {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem('canjian-sidebar', sidebarCollapsed.value ? '1' : '0')
  }

  const selectedRunId = ref<number | null>(null)
  const selectedSeverity = ref<string>('ALL')
  const selectedRegion = ref<string>('ALL')
  const selectedCategory = ref<string>('ALL')

  const loading = ref(false)
  const initialized = ref(false)
  const sseConnected = ref(false)
  const lastEventTime = ref<string>('')
  const liveFeed = ref<{ id: number; type: string; typeLabel: string; summary: string; ts: string }[]>([])

  let eventSource: EventSource | null = null
  let refreshTimer: number | null = null
  let feedCounter = 1

  const toolchainProfilesMap = computed<Record<string, ToolchainProfileSpec>>(() => {
    const map: Record<string, ToolchainProfileSpec> = {}
    for (const p of toolchainProfiles.value) {
      map[p.id] = p
    }
    return map
  })

  function getToolchainForAgent(agentId: number, profileId?: string | null): ToolchainProfileSpec | null {
    if (profileId && toolchainProfilesMap.value[profileId]) {
      return toolchainProfilesMap.value[profileId]
    }
    return toolchainProfiles.value.find((p) => p.agentIds?.includes(agentId)) || null
  }

  function getMatchedMcpsForAgent(agentId: number): McpServerConfig[] {
    return mcpServers.value.filter((m) => {
      if (!m.enabled) return false
      try {
        const ids = JSON.parse(m.boundAgentIdsJson || '[]')
        return Array.isArray(ids) && ids.map(Number).includes(agentId)
      } catch {
        return false
      }
    })
  }

  async function restoreSession(): Promise<boolean> {
    applyPreferences()
    if (!token.value) {
      currentUser.value = null
      authReady.value = true
      return false
    }
    try {
      currentUser.value = await api.getCurrentUser()
      authReady.value = true
      return true
    } catch {
      clearAuthState()
      authReady.value = true
      return false
    }
  }

  async function login(username: string, password: string) {
    const res = await api.login(username, password)
    token.value = res.token
    currentUser.value = res.user
    authReady.value = true
    localStorage.setItem(TOKEN_STORAGE_KEY, res.token)
    initialized.value = false
    await init()
    return res.user
  }

  function disconnectSse() {
    if (eventSource) {
      eventSource.close()
      eventSource = null
    }
    sseConnected.value = false
  }

  function clearAuthState() {
    disconnectSse()
    token.value = ''
    currentUser.value = null
    initialized.value = false
    overview.value = null
    runs.value = []
    liveFeed.value = []
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    localStorage.removeItem(LEGACY_TOKEN_STORAGE_KEY)
  }

  async function logout() {
    try {
      if (token.value) {
        await api.logout()
      }
    } catch {
      // ignore error on logout
    } finally {
      clearAuthState()
    }
  }

  async function init() {
    applyPreferences()
    if (!isAuthenticated.value) return
    if (initialized.value && overview.value) return
    initialized.value = true
    await Promise.all([
      loadSkillSummary(),
      loadToolchainProfiles(),
      loadGeoPresets(),
      loadRuns(),
      loadSettings(),
      loadSystemMetrics()
    ])
    await loadOverview()
    connectSse()
  }

  async function loadSystemMetrics() {
    if (!isAuthenticated.value) return
    try {
      systemMetrics.value = await api.getSystemMetrics()
    } catch {
      // silent fallback
    }
  }

  async function loadToolchainProfiles() {
    if (!isAuthenticated.value) return
    try {
      toolchainProfiles.value = await api.getSkillToolchainProfiles()
    } catch (e) {
      console.error('加载工具链画像失败', e)
    }
  }

  async function loadSettings() {
    if (!isAuthenticated.value) return
    try {
      const [m, p, mcps, s] = await Promise.all([
        api.listModels(),
        api.listProxies(),
        api.listMcpServers(),
        api.getSettingsSummary()
      ])
      models.value = m
      proxies.value = p
      mcpServers.value = mcps
      settingsSummary.value = s
    } catch (e) {
      console.error('加载模型、代理与 MCP 配置失败', e)
    }
  }

  async function loadSkillSummary() {
    if (!isAuthenticated.value) return
    try {
      skillSummary.value = await api.getSkillSummary()
    } catch (e) {
      console.error('加载技能元数据失败', e)
    }
  }

  async function loadGeoPresets() {
    if (!isAuthenticated.value) return
    try {
      geoPresets.value = await api.getGeoPresets()
    } catch (e) {
      console.error('加载地区列表失败', e)
    }
  }

  async function loadRuns() {
    if (!isAuthenticated.value) return
    try {
      runs.value = await api.listRuns()
    } catch (e) {
      console.error('加载测试批次失败', e)
    }
  }

  async function loadOverview() {
    if (!isAuthenticated.value) return
    loading.value = true
    try {
      overview.value = await api.getDashboardOverview({
        runId: selectedRunId.value,
        severity: selectedSeverity.value,
        region: selectedRegion.value,
        category: selectedCategory.value
      })
    } finally {
      loading.value = false
    }
  }

  function scheduleRefresh() {
    if (!isAuthenticated.value) return
    if (refreshTimer) window.clearTimeout(refreshTimer)
    refreshTimer = window.setTimeout(async () => {
      await Promise.all([loadOverview(), loadRuns()])
    }, 250)
  }

  function pushLiveEvent(type: string, summary: string, ts: string) {
    lastEventTime.value = ts
    liveFeed.value.unshift({ id: feedCounter++, type, typeLabel: sseEventZh(type), summary, ts })
    if (liveFeed.value.length > 25) {
      liveFeed.value.pop()
    }
  }

  function connectSse() {
    disconnectSse()
    if (!token.value) return
    eventSource = new EventSource(`/api/dashboard/stream?access_token=${encodeURIComponent(token.value)}`)
    eventSource.onopen = () => {
      sseConnected.value = true
    }
    eventSource.onerror = () => {
      sseConnected.value = false
    }
    const handle = (eventName: string) => (ev: MessageEvent) => {
      try {
        const data = JSON.parse(ev.data)
        const p = data.payload || {}
        let desc = sseEventZh(eventName)
        if (eventName === 'finding-created') {
          desc = `新检出 ${p.findingCode} [${severityZh(p.severity)}] · ${p.regionName} (${p.targetUrl})`
        } else if (eventName === 'finding-updated') {
          desc = `安全问题 #${p.id} 状态变更为 ${findingStatusZh(p.status || '已更新')}`
        } else if (eventName === 'agent-updated') {
          desc = `智能体 #${p.agentId}（${agentNameZh(p.agentId, p.agentCode)}）→ ${agentStatusZh(p.status)} [${phaseZh(p.phase)}]`
        } else if (eventName === 'run-updated') {
          desc = `测试批次 #${p.runId} 已更新（${p.phase ? phaseZh(p.phase) : '同步完成'}）`
        } else if (eventName === 'verifier-completed') {
          desc = `校验门禁「${verifierStageZh(p.stage)}」${p.pass ? '通过' : '发现问题'}（${p.passedSteps}/${p.totalSteps}）`
        } else if (eventName === 'ledger-updated') {
          desc = `任务批次 #${p.runId} 的任务账本已同步`
        } else if (eventName === 'settings-updated') {
          desc =
            p.section === 'models'
              ? '大模型接入配置已更新'
              : p.section === 'mcp'
                ? 'MCP 工具服务配置已更新'
                : '代理 IP 节点配置已更新'
          loadSettings()
        }
        pushLiveEvent(eventName, desc, data.ts || new Date().toISOString())
        scheduleRefresh()
      } catch {
        scheduleRefresh()
      }
    }

    eventSource.addEventListener('connected', () => {
      sseConnected.value = true
    })
    eventSource.addEventListener('finding-created', handle('finding-created'))
    eventSource.addEventListener('finding-updated', handle('finding-updated'))
    eventSource.addEventListener('agent-updated', handle('agent-updated'))
    eventSource.addEventListener('run-updated', handle('run-updated'))
    eventSource.addEventListener('ledger-updated', handle('ledger-updated'))
    eventSource.addEventListener('verifier-completed', handle('verifier-completed'))
    eventSource.addEventListener('settings-updated', handle('settings-updated'))
  }

  function setRunFilter(runId: number | null) {
    selectedRunId.value = runId
    loadOverview()
  }

  function setSeverityFilter(sev: string) {
    selectedSeverity.value = sev
    loadOverview()
  }

  function setRegionFilter(reg: string) {
    selectedRegion.value = reg
    loadOverview()
  }

  function setCategoryFilter(cat: string) {
    selectedCategory.value = cat
    loadOverview()
  }

  function resetFilters() {
    selectedRunId.value = null
    selectedSeverity.value = 'ALL'
    selectedRegion.value = 'ALL'
    selectedCategory.value = 'ALL'
    loadOverview()
  }

  return {
    token,
    currentUser,
    authReady,
    isAuthenticated,
    isAdmin,
    overview,
    runs,
    geoPresets,
    skillSummary,
    toolchainProfiles,
    toolchainProfilesMap,
    models,
    proxies,
    mcpServers,
    settingsSummary,
    systemMetrics,
    theme,
    density,
    sidebarCollapsed,
    selectedRunId,
    selectedSeverity,
    selectedRegion,
    selectedCategory,
    loading,
    sseConnected,
    lastEventTime,
    liveFeed,
    applyPreferences,
    restoreSession,
    login,
    logout,
    clearAuthState,
    init,
    loadOverview,
    loadRuns,
    loadSkillSummary,
    loadToolchainProfiles,
    loadSettings,
    loadSystemMetrics,
    getToolchainForAgent,
    getMatchedMcpsForAgent,
    toggleTheme,
    toggleDensity,
    toggleSidebar,
    setRunFilter,
    setSeverityFilter,
    setRegionFilter,
    setCategoryFilter,
    resetFilters
  }
})
