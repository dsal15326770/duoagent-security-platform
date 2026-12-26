<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowLeft,
  Bug,
  CheckCircle,
  Copy,
  Cpu,
  Database,
  FileText,
  FolderOpen,
  Globe2,
  LayoutDashboard,
  Lock,
  MessageSquareText,
  Network,
  Pause,
  Play,
  PlusCircle,
  RotateCcw,
  Send,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Square,
  Target,
  Terminal,
  Wifi,
  Wrench,
  XCircle
} from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type {
  AgentSpec,
  AgentTaskExecution,
  AssessmentRun,
  ConnectivityTestResult,
  ControlPlaneActionResult,
  ControlPlaneStatus,
  LedgerCell,
  LedgerStats,
  ObjectivePlanRound,
  SecurityFinding,
  UrlAssetRiskItem,
  VerifierExecution
} from '@/types'
import {
  agentNameZh,
  agentStatusZh,
  categoryZh,
  cleanRunNameZh,
  discoveryTypeZh,
  engagementModeZh,
  executionModeZh,
  findingStatusZh,
  governanceStateZh,
  handoffEdgeZh,
  ledgerResultZh,
  ledgerStatusZh,
  objectiveStatusZh,
  phaseZh,
  reconCapabilityZh,
  reconStatusZh,
  runStatusZh,
  severityZh,
  teamZh,
  toolchainProfileZh,
  verificationStatusZh,
  verifierStageZh
} from '@/utils/zhMap'
import QuickFindingModal from '@/components/QuickFindingModal.vue'
import FindingDetailDrawer from '@/components/FindingDetailDrawer.vue'
import AgentWorkbenchPanel from '@/components/AgentWorkbenchPanel.vue'
import GatePolicyC2Panel from '@/components/GatePolicyC2Panel.vue'
import LedgerGenerateModal from '@/components/LedgerGenerateModal.vue'
import LedgerClosureModal from '@/components/LedgerClosureModal.vue'
import MissionConversationPanel from '@/components/MissionConversationPanel.vue'

const route = useRoute()
const router = useRouter()
const store = usePlatformStore()

const runId = computed(() => Number(route.params.id))
const validTabs = ['overview', 'conversation', 'agents', 'control', 'findings', 'ledger', 'files']
const activeTab = ref<'overview' | 'conversation' | 'agents' | 'control' | 'findings' | 'ledger' | 'files'>(
  validTabs.includes(String(route.query.tab)) ? (String(route.query.tab) as any) : 'overview'
)

const run = ref<AssessmentRun | null>(null)
const agents = ref<AgentTaskExecution[]>([])
const agentSpecsMap = ref<Record<number, AgentSpec>>({})
const controlPlane = ref<ControlPlaneStatus | null>(null)
const cpActionResult = ref<ControlPlaneActionResult | null>(null)
const cpBusy = ref('')
const showProfileMatrix = ref(false)

// Action Budget Broker Console state
const budgetTargetId = ref('TGT-001')
const budgetActionClass = ref('external_recon')
const budgetProtocol = ref('https')
const budgetPort = ref(443)
const budgetDns = ref(1)
const budgetHttp = ref(1)
const budgetTcp = ref(1)
const budgetSpecialistUnit = ref('')
const budgetTokens = ref<Record<string, string>>({})

// Scope Amendment & Replan forms
const showAmendmentForm = ref(false)
const amdChangeType = ref<'ADD' | 'MODIFY' | 'REMOVE'>('ADD')
const amdSelector = ref('')
const amdReason = ref('经授权方书面确认追加新测试目标至范围修订版')
const amdProposer = ref('commander-operator')

const showReplanForm = ref(false)
const replanDiscoveryType = ref('ASSET')
const replanAssetId = ref('ASSET-NEW-001')
const replanSelector = ref('')
const replanReason = ref('侦察发现范围外候选资产（DISCOVERED_UNSCOPED），申请重规划审批')

const findings = ref<SecurityFinding[]>([])
const urls = ref<UrlAssetRiskItem[]>([])
const ledgerCells = ref<LedgerCell[]>([])
const ledgerStats = ref<LedgerStats | null>(null)
const verifierHistory = ref<VerifierExecution[]>([])
const workspaceFiles = ref<{ path: string; name: string; size: number }[]>([])
const selectedFilePath = ref('')
const selectedFileContent = ref('')
const commanderLog = ref('')

const loading = ref(false)
const busy = ref(false)
const notice = ref('')
const showLedgerGenerate = ref(false)
const closingCell = ref<{ cell: LedgerCell; result: 'CONFIRMED' | 'NO-RESULT' } | null>(null)
const showStopRunBar = ref(false)
const stopRunReason = ref('')
const objectiveFocusHint = ref('')
const showObjectiveEditor = ref(false)
const editObjTitle = ref('')
const editObjCriteria = ref('')
const showObjectiveHistory = ref(false)
const initialAgentId = computed(() => (route.query.agentId ? Number(route.query.agentId) : null))
const showQuickFinding = ref(false)
const quickFindingAgentId = ref<number | null>(null)
const activeFinding = ref<SecurityFinding | null>(null)

// Inline Runtime Editor (Model Failover Chain + Proxy Route)
const showRuntimePanel = ref(false)
const editModelId = ref<number | null>(null)
const editFallbackModelId = ref<number | null>(null)
const editProxyMode = ref<'DIRECT' | 'PROFILE' | 'CUSTOM'>('DIRECT')
const editProxyProfileId = ref<number | null>(null)
const editProxyProtocol = ref('HTTP')
const editProxyHost = ref('127.0.0.1')
const editProxyPort = ref(8080)
const testingProxy = ref(false)
const proxyTestRes = ref<ConnectivityTestResult | null>(null)

const v2PhaseOrder = [
  'P0_CONTROL',
  'P1_RECON',
  'P1_REVERSE_ANALYSIS',
  'P1_REPRO_VALIDATION',
  'P2_SPECIALIST_VALIDATION',
  'P4_FOOTHOLD_RECON',
  'P5_HOST_PATHS',
  'P6_IDENTITY_PATHS',
  'P6_OPTIONAL_HIGH_RISK',
  'P7_PATH_MODEL',
  'P7_PATH_VALIDATE',
  'P8_QA',
  'P8_CHAIN_QA',
  'P9_REPORT'
]
const visiblePhaseOrder = computed(() => run.value?.environmentReproductionRequired
  ? v2PhaseOrder
  : v2PhaseOrder.filter((phase) => phase !== 'P1_REVERSE_ANALYSIS' && phase !== 'P1_REPRO_VALIDATION'))

const legacyToV2Phase: Record<string, string> = {
  T0: 'P0_CONTROL',
  T1: 'P0_CONTROL',
  T2: 'P1_RECON',
  T3: 'P2_SPECIALIST_VALIDATION',
  T4: 'P7_PATH_MODEL',
  'T4.5': 'P7_PATH_VALIDATE',
  T5: 'P8_QA',
  T6: 'P9_REPORT',
  T7: 'P9_REPORT',
  T8: 'P9_REPORT'
}

const currentPhaseIdx = computed(() => {
  const raw = run.value?.currentPhase || 'P0_CONTROL'
  const mapped = legacyToV2Phase[raw] || raw
  const idx = visiblePhaseOrder.value.indexOf(mapped)
  return idx >= 0 ? idx : 0
})

const agentStats = computed(() => {
  const all = agents.value
  return {
    total: all.length,
    activated: all.filter((a) => a.activated).length,
    completed: all.filter((a) => a.status === 'COMPLETED').length,
    running: all.filter((a) => a.status === 'RUNNING').length,
    paused: all.filter((a) => a.status === 'PAUSED').length,
    stopped: all.filter((a) => a.status === 'STOPPED').length,
    ready: all.filter((a) => a.status === 'READY').length,
    locked: all.filter((a) => a.safetyLocked).length
  }
})

const severityCounts = computed(() => {
  const list = findings.value
  return {
    critical: list.filter((f) => f.severity === 'CRITICAL').length,
    high: list.filter((f) => f.severity === 'HIGH').length,
    medium: list.filter((f) => f.severity === 'MEDIUM').length,
    low: list.filter((f) => f.severity === 'LOW' || f.severity === 'INFO').length
  }
})

const objectiveHistory = computed<ObjectivePlanRound[]>(() => {
  if (!run.value?.objectivePlanJson) return []
  try {
    const arr = JSON.parse(run.value.objectivePlanJson)
    return Array.isArray(arr) ? arr : []
  } catch {
    return []
  }
})

const hasObjectivePanel = computed(
  () => run.value?.executionMode === 'OBJECTIVE_DRIVEN' || Boolean(run.value?.objectiveTitle)
)

async function loadAll() {
  if (!runId.value) return
  loading.value = true
  try {
    const [r, ag, f, u, lc, ls, vh, wf, clog, cp, specs] = await Promise.all([
      api.getRun(runId.value),
      api.listRunAgents(runId.value),
      api.listFindings({ runId: runId.value }),
      api.getUrlSummary(runId.value),
      api.listLedgerCells(runId.value),
      api.getLedgerStats(runId.value),
      api.getVerifierHistory(runId.value),
      api.getWorkspaceFiles(runId.value),
      api.getCommanderLog(runId.value),
      api.getControlPlaneStatus(runId.value).catch(() => null),
      Object.keys(agentSpecsMap.value).length ? Promise.resolve(null) : api.getSkillAgents()
    ])
    run.value = r
    agents.value = ag
    findings.value = f
    urls.value = u
    ledgerCells.value = lc
    ledgerStats.value = ls
    verifierHistory.value = vh
    workspaceFiles.value = wf
    commanderLog.value = clog.content
    controlPlane.value = cp
    if (cp?.scope?.targets?.length) {
      if (!cp.scope.targets.some((t) => t.target_id === budgetTargetId.value)) {
        budgetTargetId.value = cp.scope.targets[0].target_id
      }
    }
    if (!amdSelector.value && r?.targetHost) {
      amdSelector.value = `api-v2.${r.targetHost}`
    }
    if (!replanSelector.value && r?.targetHost) {
      replanSelector.value = `staging.${r.targetHost}`
    }
    if (specs) {
      const m: Record<number, AgentSpec> = {}
      specs.forEach((s) => { m[s.id] = s })
      agentSpecsMap.value = m
    }
    if (wf.length > 0 && !selectedFilePath.value) {
      const preferred = wf.find((x) => x.path === 'scope.json') || wf.find((x) => x.path === 'runtime-config.json') || wf[0]
      await openFile(preferred.path)
    }
  } finally {
    loading.value = false
  }
}

async function openFile(path: string) {
  selectedFilePath.value = path
  const res = await api.getWorkspaceFileContent(runId.value, path)
  selectedFileContent.value = res.content
}

function copyFileContent() {
  if (selectedFileContent.value) {
    navigator.clipboard?.writeText(selectedFileContent.value)
    notice.value = `已复制 ${selectedFilePath.value} 的全文内容到剪贴板`
  }
}

function toggleRuntimePanel() {
  if (!run.value) return
  showRuntimePanel.value = !showRuntimePanel.value
  proxyTestRes.value = null
  if (showRuntimePanel.value) {
    editModelId.value = run.value.modelConfigId ?? null
    try {
      const fbs = JSON.parse(run.value.fallbackModelIdsJson || '[]')
      editFallbackModelId.value = Array.isArray(fbs) && fbs.length > 0 ? Number(fbs[0]) : null
    } catch {
      editFallbackModelId.value = null
    }
    const mode = (run.value.proxyMode || 'DIRECT').toUpperCase()
    editProxyMode.value = mode === 'PROFILE' || mode === 'CUSTOM' ? (mode as any) : 'DIRECT'
    editProxyProfileId.value = run.value.proxyProfileId ?? (store.proxies[0]?.id ?? null)
    editProxyProtocol.value = run.value.proxyProtocol || 'HTTP'
    editProxyHost.value = run.value.proxyHost || '127.0.0.1'
    editProxyPort.value = run.value.proxyPort || 8080
  }
}

async function testEditProxy() {
  testingProxy.value = true
  proxyTestRes.value = null
  try {
    if (editProxyMode.value === 'PROFILE' && editProxyProfileId.value) {
      proxyTestRes.value = await api.testProxy(editProxyProfileId.value)
    } else if (editProxyMode.value === 'CUSTOM') {
      proxyTestRes.value = await api.testProxyDraft({
        protocol: editProxyProtocol.value,
        host: editProxyHost.value,
        port: Number(editProxyPort.value)
      })
    }
  } finally {
    testingProxy.value = false
  }
}

async function saveRuntimeConfig() {
  busy.value = true
  try {
    await api.updateRunRuntimeConfig(runId.value, {
      modelConfigId: editModelId.value,
      fallbackModelIds: editFallbackModelId.value ? [editFallbackModelId.value] : [],
      proxyMode: editProxyMode.value,
      proxyProfileId: editProxyMode.value === 'PROFILE' ? editProxyProfileId.value : null,
      proxyProtocol: editProxyMode.value === 'CUSTOM' ? editProxyProtocol.value : null,
      proxyHost: editProxyMode.value === 'CUSTOM' ? editProxyHost.value : null,
      proxyPort: editProxyMode.value === 'CUSTOM' ? Number(editProxyPort.value) : null
    })
    showRuntimePanel.value = false
    notice.value = '已实时更新本任务的模型链与代理出口，并同步更新 runtime-config.json'
    await Promise.all([loadAll(), store.loadRuns()])
    if (selectedFilePath.value === 'runtime-config.json') {
      await openFile('runtime-config.json')
    }
  } finally {
    busy.value = false
  }
}

async function advanceWave() {
  busy.value = true
  try {
    const res = await api.advanceRunWave(runId.value)
    notice.value = `已推进至「${phaseZh(res.currentPhase)}」，本次流转 ${res.transitioned.length} 个智能体节点`
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function handlePauseRun() {
  busy.value = true
  try {
    const res = await api.pauseRun(runId.value, '操作员从工作台主动暂停任务')
    notice.value = `任务已暂停（共挂起 ${res.pausedAgents.length} 个执行中智能体），可随时恢复或单独调度任意节点`
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function handleResumeRun() {
  busy.value = true
  try {
    const res = await api.resumeRun(runId.value, true, '操作员恢复任务调度')
    notice.value = `任务已恢复调度（恢复 ${res.resumedAgents.length} 个暂停节点），当前状态：${runStatusZh(res.status)}`
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function handleStopRun() {
  busy.value = true
  try {
    const res = await api.stopRun(runId.value, stopRunReason.value.trim() || '操作员主动停止本次测试任务')
    showStopRunBar.value = false
    stopRunReason.value = ''
    notice.value = `任务已停止（共中止 ${res.stoppedAgents.length} 个活跃智能体），状态已持久化并写入总控日志`
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function toggleExecutionMode() {
  if (!run.value) return
  const order: ('MANUAL' | 'OBJECTIVE_DRIVEN' | 'GUIDED_WAVE')[] = ['MANUAL', 'OBJECTIVE_DRIVEN', 'GUIDED_WAVE']
  const idx = order.indexOf((run.value.executionMode || 'MANUAL') as any)
  const next = order[(idx + 1) % order.length]
  busy.value = true
  try {
    await api.updateExecutionMode(runId.value, next)
    notice.value = `调度模式已切换为「${executionModeZh(next)}」`
    await Promise.all([loadAll(), store.loadRuns()])
  } finally {
    busy.value = false
  }
}

function openObjectiveEditor() {
  editObjTitle.value = run.value?.objectiveTitle || ''
  editObjCriteria.value = run.value?.objectiveCriteria || ''
  showObjectiveEditor.value = !showObjectiveEditor.value
}

async function handleAdvanceObjective() {
  busy.value = true
  try {
    const res = await api.advanceObjectiveStep(runId.value, {
      maxBatchSize: 4,
      autoCompleteRunning: false,
      focusHint: objectiveFocusHint.value.trim() || undefined
    })
    objectiveFocusHint.value = ''
    notice.value = `[目标推进 · ${res.stageName || ''}] ${res.reason}（当前目标进度 ${res.objectiveProgress}%）`
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function handleSaveObjective(markAchieved = false) {
  busy.value = true
  try {
    await api.updateObjective(runId.value, {
      objectiveTitle: showObjectiveEditor.value ? editObjTitle.value.trim() : undefined,
      objectiveCriteria: showObjectiveEditor.value ? editObjCriteria.value.trim() : undefined,
      objectiveStatus: markAchieved ? 'ACHIEVED' : 'IN_PROGRESS',
      objectiveProgress: markAchieved ? 100 : undefined,
      note: markAchieved ? '操作员确认当前评估目标已达成并完成验收' : '操作员更新评估目标与判定标准'
    })
    showObjectiveEditor.value = false
    notice.value = markAchieved ? '最终门禁已通过，当前评估目标已达成（100%）' : '已更新评估目标与验收标准'
    await Promise.all([loadAll(), store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

function objectiveStatusPill(st?: string | null) {
  if (st === 'ACHIEVED') return 'pill-emerald'
  if (st === 'PAUSED') return 'pill-amber'
  if (st === 'STOPPED') return 'pill-red'
  if (st === 'IN_PROGRESS') return 'pill-cyan'
  return 'pill-slate'
}

function runStatusPillClass(status?: string) {
  if (status === 'COMPLETED') return 'pill-emerald'
  if (status === 'PAUSED') return 'pill-amber'
  if (status === 'STOPPED') return 'pill-red'
  if (status === 'READY') return 'pill-cyan'
  return 'pill-emerald'
}

// Control plane actions
async function runBootstrapControlPlane() {
  cpBusy.value = 'bootstrap'
  try {
    controlPlane.value = await api.bootstrapControlPlane(runId.value)
    notice.value = `已为当前批次初始化 v${store.skillSummary?.schemaVersion || '2026.12.4'} 控制面（scope.json、tool-plan.json、tool-manifest.json 与 run-state.db）`
    await loadAll()
  } catch (e: any) {
    notice.value = '初始化失败：' + (e?.response?.data?.error || e.message)
  } finally {
    cpBusy.value = ''
  }
}

async function runCpAction(
  kind:
    | 'commander-accept'
    | 'preflight'
    | 'verify'
    | 'verify-delivery'
    | 'reap'
    | 'recon-draft'
    | 'recon-final'
    | 'internal-audit'
    | 'rollback-audit'
    | 'schema-audit'
    | 'purple-team-audit'
    | 'specialist-validation-audit'
    | 'specialist-domain-audit'
    | 'e2e-vuln-audit'
    | 'context-fidelity-audit'
    | 'assessment-chain-audit'
    | 'adaptive-c2-build-audit'
    | 'c2-operator-control-audit'
    | 'c2-runtime-receipt-audit'
    | 'secret'
    | 'purge-plan'
) {
  cpBusy.value = kind
  try {
    let res: ControlPlaneActionResult
    if (kind === 'commander-accept') res = await api.acceptCommanderControlPlane(runId.value)
    else if (kind === 'preflight') res = await api.runControlPlaneToolPreflight(runId.value)
    else if (kind === 'verify') res = await api.verifyControlPlaneState(runId.value, false)
    else if (kind === 'verify-delivery') res = await api.verifyControlPlaneState(runId.value, true)
    else if (kind === 'reap') res = await api.reapControlPlaneLeases(runId.value)
    else if (kind === 'recon-draft') res = await api.runControlPlaneReconAudit(runId.value, false)
    else if (kind === 'recon-final') res = await api.runControlPlaneReconAudit(runId.value, true)
    else if (kind === 'internal-audit') res = await api.runControlPlaneInternalAudit(runId.value, false)
    else if (kind === 'rollback-audit') res = await api.runControlPlaneRollbackAudit(runId.value, false)
    else if (kind === 'schema-audit') res = await api.runControlPlaneSchemaAudit(runId.value)
    else if (kind === 'purple-team-audit') res = await api.runControlPlanePurpleTeamAudit(runId.value, false)
    else if (kind === 'specialist-validation-audit') res = await api.runControlPlaneSpecialistValidationAudit(runId.value, false)
    else if (kind === 'specialist-domain-audit') res = await api.runControlPlaneSpecialistDomainAudit(runId.value, false)
    else if (kind === 'e2e-vuln-audit') res = await api.runControlPlaneE2eVulnAudit(runId.value, false)
    else if (kind === 'context-fidelity-audit') res = await api.runControlPlaneContextFidelityAudit(runId.value, false)
    else if (kind === 'assessment-chain-audit') res = await api.runControlPlaneAssessmentChainAudit(runId.value, false)
    else if (kind === 'adaptive-c2-build-audit') res = await api.runControlPlaneAdaptiveC2BuildAudit(runId.value, false)
    else if (kind === 'c2-operator-control-audit') res = await api.runControlPlaneC2OperatorControlAudit(runId.value, false)
    else if (kind === 'c2-runtime-receipt-audit') res = await api.runControlPlaneC2RuntimeReceiptAudit(runId.value, false)
    else if (kind === 'secret') res = await api.runControlPlaneCredentialScan(runId.value)
    else res = await api.runControlPlanePurgePlan(runId.value, 'quarantine')

    cpActionResult.value = res
    notice.value = `控制面动作「${res.action}」执行完成：${res.pass ? '通过' : '发现阻断项（退出码 ' + res.exitCode + '）'}，耗时 ${res.durationMs}ms`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
    workspaceFiles.value = await api.getWorkspaceFiles(runId.value)
  } catch (e: any) {
    notice.value = '执行异常：' + (e?.response?.data?.error || e.message)
  } finally {
    cpBusy.value = ''
  }
}

async function handleReserveBudget() {
  cpBusy.value = 'budget-reserve'
  try {
    const res = await api.reserveActionBudget(runId.value, {
      targetId: budgetTargetId.value,
      actionClass: budgetActionClass.value,
      protocol: budgetProtocol.value,
      port: Number(budgetPort.value),
      dns: Number(budgetDns.value),
      http: Number(budgetHttp.value),
      tcp: Number(budgetTcp.value),
      specialistUnit: budgetSpecialistUnit.value || undefined,
      leaseSeconds: 180
    })
    cpActionResult.value = res
    if (res.pass && res.parsed?.reservation?.reservation_id && res.parsed?.lease_token) {
      budgetTokens.value[res.parsed.reservation.reservation_id] = res.parsed.lease_token
    }
    notice.value = res.pass
      ? `已原子预留动作预算：${res.parsed?.reservation?.reservation_id || ''}（一次性租约令牌已暂存，可执行结算或释放）`
      : `动作预算预留被拒绝（Fail-Closed）：${res.stdout.slice(0, 140)}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
  } catch (e: any) {
    notice.value = '预算预留失败：' + (e?.response?.data?.error || e.message)
  } finally {
    cpBusy.value = ''
  }
}

async function handleSettleBudget(reservationId: string, action: 'SUCCESS' | 'ERROR' | 'RELEASE') {
  const token = budgetTokens.value[reservationId]
  if (!token) {
    notice.value = '该预留记录缺少当前会话的一次性 lease_token（刷新页面后出于安全原因不持久化明文令牌，等待租约到期将自动回收）'
    return
  }
  cpBusy.value = 'budget-settle'
  try {
    const res =
      action === 'RELEASE'
        ? await api.releaseActionBudget(runId.value, { reservationId, leaseToken: token, note: '手动释放未消耗预算' })
        : await api.commitActionBudget(runId.value, { reservationId, leaseToken: token, outcome: action, note: `结算结果：${action}` })
    cpActionResult.value = res
    if (res.pass) delete budgetTokens.value[reservationId]
    notice.value = `预算记录 ${reservationId} 已执行「${action}」：${res.pass ? '成功' : '失败'}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleSubmitReplan() {
  cpBusy.value = 'replan-submit'
  try {
    const res = await api.submitReplanRequest(runId.value, {
      discoveryType: replanDiscoveryType.value,
      assetId: replanAssetId.value.trim(),
      candidateSelector: replanSelector.value.trim(),
      reason: replanReason.value.trim()
    })
    cpActionResult.value = res
    if (res.pass) showReplanForm.value = false
    notice.value = res.pass ? `发现重规划提案已写入 SQLite WAL 事件链（${res.parsed?.request_id || ''}）` : `重规划提交失败：${res.stdout}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
    workspaceFiles.value = await api.getWorkspaceFiles(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleDecideReplan(requestId: string, decision: 'APPROVE' | 'REJECT' | 'CANCEL') {
  cpBusy.value = 'replan-decide'
  try {
    const activeAmd = controlPlane.value?.orchestratorDb?.scopeAmendments?.find(
      (a) => a.state === 'PROPOSED' || a.state === 'APPROVED'
    )
    const res = await api.decideReplanRequest(runId.value, requestId, {
      decision,
      reviewer: 'security-governance-lead',
      scopeAmendmentRequestId: decision === 'APPROVE' ? activeAmd?.request_id : undefined,
      reason: decision === 'APPROVE' ? '关联范围修订提案批准重规划' : `治理审阅决定：${decision}`
    })
    cpActionResult.value = res
    notice.value = `重规划 ${requestId} 审阅完成（${decision}）：${res.pass ? '成功' : res.stdout}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleProposeAmendment() {
  cpBusy.value = 'amd-propose'
  try {
    const res = await api.proposeScopeAmendment(runId.value, {
      changeType: amdChangeType.value,
      selector: amdSelector.value.trim(),
      reason: amdReason.value.trim(),
      proposedBy: amdProposer.value.trim()
    })
    cpActionResult.value = res
    if (res.pass) showAmendmentForm.value = false
    notice.value = res.pass
      ? `范围修订提案已创建（${res.parsed?.request_id || ''}），等待独立审批人批准（职责分离校验）`
      : `范围修订提案失败：${res.stdout}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
    workspaceFiles.value = await api.getWorkspaceFiles(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleDecideAmendment(requestId: string, decision: 'APPROVE' | 'REJECT') {
  cpBusy.value = 'amd-decide'
  try {
    const res = await api.decideScopeAmendment(runId.value, requestId, {
      decision,
      reviewer: 'independent-scope-approver',
      reason: decision === 'APPROVE' ? '已核验书面范围变更授权，同意进入新修订版' : '未满足范围扩展条件，驳回修订'
    })
    cpActionResult.value = res
    notice.value = `范围修订 ${requestId} 独立审批（${decision}）：${res.pass ? '已批准，可点击「生效应用」切换至新版本' : res.stdout}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleApplyAmendment(requestId: string) {
  cpBusy.value = 'amd-apply'
  try {
    const res = await api.applyScopeAmendment(runId.value, requestId)
    cpActionResult.value = res
    notice.value = res.pass
      ? `范围修订 ${requestId} 已生效，当前授权范围推进至 Rev.${res.parsed?.scope_revision || ''}（已按契约记录父哈希连续性并写入事件链）`
      : `应用范围修订失败：${res.stdout}`
    controlPlane.value = await api.getControlPlaneStatus(runId.value)
    workspaceFiles.value = await api.getWorkspaceFiles(runId.value)
  } finally {
    cpBusy.value = ''
  }
}

async function handleUpdateReconCap(capId: string, status: string, observedCount: number) {
  cpBusy.value = 'recon-cap'
  try {
    controlPlane.value = await api.updateReconCapability(runId.value, {
      capabilityId: capId,
      status,
      observedCount,
      reason: `平台控制面更新为 ${reconStatusZh(status)}（观察数 ${observedCount}）`
    })
    notice.value = `Recon 能力「${reconCapabilityZh(capId)}」已更新为「${reconStatusZh(status)}」并写入 recon-coverage.json`
  } catch (e: any) {
    notice.value = '更新 Recon 覆盖状态失败：' + (e?.response?.data?.error || e.message)
  } finally {
    cpBusy.value = ''
  }
}

async function onLedgerGenerated(count: number) {
  showLedgerGenerate.value = false
  notice.value = `已根据输入的真实范围生成 ${count} 个待测任务账本格（尚未执行检测）`
  await loadAll()
}

async function onLedgerClosed() {
  const selected = closingCell.value
  closingCell.value = null
  if (!selected) return
  notice.value = `账本格 ${selected.cell.cellId} 已按所选真实证据闭合为「${ledgerResultZh(selected.result)}」`
  await loadAll()
}

async function runVerifierStage(stage: string) {
  busy.value = true
  try {
    const res = await api.runVerifier({ runId: runId.value, stage, targetHost: run.value?.targetHost })
    notice.value = `校验门禁「${verifierStageZh(stage)}」执行完成：${res.overallPass ? '全部通过' : '发现阻断缺口'}（${res.passedSteps}/${res.totalSteps}）`
    await loadAll()
  } finally {
    busy.value = false
  }
}

function sevPill(sev: string) {
  if (sev === 'CRITICAL') return 'pill-red'
  if (sev === 'HIGH') return 'pill-amber'
  if (sev === 'MEDIUM') return 'pill-purple'
  if (sev === 'LOW') return 'pill-cyan'
  return 'pill-slate'
}

function statusPill(st: string) {
  if (st === 'COMPLETED') return 'pill-emerald'
  if (st === 'RUNNING') return 'pill-cyan'
  if (st === 'READY') return 'pill-amber'
  if (st === 'REJECTED') return 'pill-red'
  if (st === 'BLOCKED_SAFETY') return 'pill-purple'
  return 'pill-slate'
}

function reconStatusPill(st: string) {
  if (st === 'COMPLETED' || st === 'DONE_FINDINGS' || st === 'DONE_ZERO') return 'pill-emerald'
  if (st === 'PARTIAL') return 'pill-amber'
  if (st === 'BLOCKED') return 'pill-red'
  return 'pill-slate'
}

watch(runId, () => {
  selectedFilePath.value = ''
  cpActionResult.value = null
  loadAll()
})

watch(
  () => route.query.tab,
  (t) => {
    if (t && validTabs.includes(String(t))) {
      activeTab.value = String(t) as any
    }
  }
)

function handleExternalFindingCreated(ev: Event) {
  const detail = (ev as CustomEvent<{ runId?: number }>).detail
  if (!detail?.runId || Number(detail.runId) === runId.value) {
    loadAll()
  }
}

onMounted(() => {
  const pendingNoticeKey = `canjian-run-notice-${runId.value}`
  const pendingNotice = sessionStorage.getItem(pendingNoticeKey)
  if (pendingNotice) {
    notice.value = pendingNotice
    sessionStorage.removeItem(pendingNoticeKey)
  }
  loadAll()
  window.addEventListener('canjian:finding-created', handleExternalFindingCreated)
})

onBeforeUnmount(() => {
  window.removeEventListener('canjian:finding-created', handleExternalFindingCreated)
})
</script>

<template>
  <div class="detail-page" v-if="run">
    <!-- ARTEX-inspired Sticky Task Header -->
    <div class="glass-card detail-header">
      <div class="dh-top">
        <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap;min-width:0">
          <button class="btn btn-sm" @click="router.push('/runs')"><ArrowLeft :size="13" /> 返回列表</button>
          <span class="pill pill-cyan mono">{{ run.runCode }}</span>
          <h2 class="dh-title">{{ cleanRunNameZh(run.name) }}</h2>
          <span class="pill" :class="runStatusPillClass(run.status)">
            <span
              class="pulse-dot"
              :class="run.status === 'RUNNING' ? 'online' : run.status === 'PAUSED' ? 'amber' : run.status === 'STOPPED' ? 'offline' : 'cyan'"
            ></span>
            {{ phaseZh(run.currentPhase) }} · {{ runStatusZh(run.status) }}
          </span>
          <button v-if="run.environmentReproductionRequired" type="button" class="pill pill-amber" style="cursor:pointer" title="查看信息收集、逆向分析、环境复刻验收与后续规划的真实状态" @click="activeTab = 'conversation'">
            题目环境复刻 · 查看阶段与验收
          </button>
          <button
            class="pill pill-slate"
            style="cursor:pointer"
            title="点击切换「灵活手动控制 / 授权目标驱动编排 / 波次辅助推进」模式"
            :disabled="busy"
            @click="toggleExecutionMode"
          >
            {{ executionModeZh(run.executionMode) }}
          </button>
        </div>

        <div style="display:flex;gap:7px;flex-wrap:wrap">
          <button
            v-if="run.status === 'RUNNING' || run.status === 'READY'"
            class="btn btn-sm btn-amber"
            :disabled="busy"
            @click="handlePauseRun"
          >
            <Pause :size="13" /> 暂停任务
          </button>
          <button
            v-if="run.status === 'PAUSED' || run.status === 'STOPPED'"
            class="btn btn-sm btn-emerald"
            :disabled="busy"
            @click="handleResumeRun"
          >
            <Play :size="13" /> 恢复执行
          </button>
          <button
            v-if="run.status !== 'STOPPED' && run.status !== 'COMPLETED'"
            class="btn btn-sm btn-danger"
            :disabled="busy"
            @click="showStopRunBar = !showStopRunBar"
          >
            <Square :size="13" /> 停止任务
          </button>
          <button
            class="btn btn-sm btn-emerald"
            :disabled="busy || run.status === 'PAUSED' || run.status === 'STOPPED'"
            :title="run.status === 'PAUSED' || run.status === 'STOPPED' ? '任务已暂停/停止，请先恢复执行' : '按波次推进下一批就绪智能体'"
            @click="advanceWave"
          >
            <Play :size="13" /> 推进下一波
          </button>
          <button class="btn btn-sm" @click="toggleRuntimePanel">
            <Cpu :size="13" /> 模型与代理
          </button>
          <button class="btn btn-sm btn-primary" @click="quickFindingAgentId = null; showQuickFinding = true">
            <PlusCircle :size="13" /> 录入问题
          </button>
        </div>
      </div>

      <!-- Inline ARTEX Stop Confirmation Bar -->
      <div v-if="showStopRunBar" class="stop-confirm-bar">
        <span style="font-size:12px;font-weight:600;color:#fb7185">确认停止当前任务？所有运行中与暂停中的智能体将立即中止。</span>
        <input
          class="input"
          v-model="stopRunReason"
          placeholder="可选：填写停止原因（如：已获取目标结果 / 临时中止测试）..."
          style="flex:1;min-width:220px"
        />
        <button class="btn btn-sm btn-danger" :disabled="busy" @click="handleStopRun">
          <Square :size="12" /> 确认停止任务
        </button>
        <button class="btn btn-sm" @click="showStopRunBar = false">取消</button>
      </div>

      <!-- Paused / Stopped Status Alert Banner -->
      <div v-if="(run.status === 'PAUSED' || run.status === 'STOPPED') && run.stopReason" class="lifecycle-banner" :class="run.status === 'PAUSED' ? 'amber' : 'red'">
        <b>{{ run.status === 'PAUSED' ? '⏸ 当前任务已暂停' : '⏹ 当前任务已停止' }}：</b>{{ run.stopReason }}
        <span style="margin-left:8px;opacity:0.85">（可点击右上角「恢复执行」继续，或在「65 智能体灵活编排」中按需单独启停某个智能体）</span>
      </div>

      <div class="dh-meta">
        <span class="mono" style="color:var(--accent-cyan)">{{ run.targetUrl }}</span>
        <span>·</span>
        <span class="mono">IP: {{ run.targetIp }}</span>
        <span>·</span>
        <span>地区: {{ run.regionName }}（{{ run.complianceJurisdiction }}）</span>
        <span>·</span>
        <span>主模型: <b>{{ run.modelDisplayName || '默认大模型' }}</b></span>
        <span v-if="run.fallbackModelSummary">· 备选链: {{ run.fallbackModelSummary }}</span>
        <span>·</span>
        <span>代理出口: <b :style="{ color: run.proxyEnabled ? '#10b981' : 'var(--text-secondary)' }">{{ run.proxySummary || '直连（未启用代理）' }}</b></span>
        <span v-if="controlPlane?.scope?.exists">·</span>
        <span v-if="controlPlane?.scope?.exists" class="pill pill-emerald" style="font-size:11px">
          控制面已绑定 · {{ controlPlane.toolchain?.ready ? '工具预检 READY' : '待预检' }}
        </span>
      </div>

      <!-- Inline Model Failover Chain & Proxy Route Popover Panel -->
      <div v-if="showRuntimePanel" class="runtime-drawer">
        <div class="rt-grid">
          <div class="field">
            <label>主执行大模型</label>
            <select class="select" v-model="editModelId">
              <option :value="null">平台默认模型</option>
              <option v-for="m in store.models" :key="m.id" :value="m.id">{{ m.name }} ({{ m.modelId }})</option>
            </select>
          </div>
          <div class="field">
            <label>备选降级模型（故障自动切换链）</label>
            <select class="select" v-model="editFallbackModelId">
              <option :value="null">不配置备选降级模型</option>
              <option v-for="m in store.models" :key="m.id" :value="m.id">{{ m.name }} ({{ m.modelId }})</option>
            </select>
          </div>
          <div class="field">
            <label>代理出口模式</label>
            <select class="select" v-model="editProxyMode">
              <option value="DIRECT">直连模式（不使用代理）</option>
              <option value="PROFILE">选用代理池节点</option>
              <option value="CUSTOM">自定义代理 IP</option>
            </select>
          </div>
        </div>

        <div v-if="editProxyMode === 'PROFILE'" class="rt-proxy-row">
          <select class="select" v-model="editProxyProfileId" style="flex:1">
            <option v-for="p in store.proxies" :key="p.id" :value="p.id">{{ p.name }} ({{ p.protocol }}://{{ p.host }}:{{ p.port }})</option>
          </select>
          <button class="btn btn-sm btn-emerald" :disabled="testingProxy" @click="testEditProxy">
            <Wifi :size="13" /> {{ testingProxy ? '测通中...' : '测通代理' }}
          </button>
        </div>

        <div v-if="editProxyMode === 'CUSTOM'" class="rt-proxy-row">
          <select class="select" v-model="editProxyProtocol" style="width:110px">
            <option value="HTTP">HTTP</option>
            <option value="HTTPS">HTTPS</option>
            <option value="SOCKS5">SOCKS5</option>
          </select>
          <input class="input mono" v-model="editProxyHost" placeholder="代理主机 IP" style="flex:1" />
          <input class="input mono" type="number" v-model.number="editProxyPort" placeholder="端口" style="width:100px" />
          <button class="btn btn-sm btn-emerald" :disabled="testingProxy" @click="testEditProxy">
            <Wifi :size="13" /> {{ testingProxy ? '测通中...' : '测通' }}
          </button>
        </div>

        <div v-if="proxyTestRes" class="notice-bar" :class="{ err: !proxyTestRes.success }" style="margin-top:8px">
          {{ proxyTestRes.message }}（{{ proxyTestRes.latencyMs }}ms）
        </div>

        <div style="display:flex;justify-content:flex-end;gap:8px;margin-top:10px">
          <button class="btn btn-sm" @click="showRuntimePanel = false">取消</button>
          <button class="btn btn-sm btn-primary" :disabled="busy" @click="saveRuntimeConfig">保存并同步工作区配置</button>
        </div>
      </div>

      <!-- Mission dialogue and workspace switcher -->
      <div class="ws-tabs">
        <button class="ws-tab" :class="{ active: activeTab === 'overview' }" @click="activeTab = 'overview'">
          <LayoutDashboard :size="14" /> 任务总览
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'conversation' }" @click="activeTab = 'conversation'">
          <MessageSquareText :size="14" /> 与模型对话 / 增补智能体
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'agents' }" @click="activeTab = 'agents'">
          <Network :size="14" /> 智能体编排（内置 65 + 扩展 · {{ agentStats.completed }}/{{ agentStats.activated }}）
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'control' }" @click="activeTab = 'control'">
          <Database :size="14" /> 控制面与合规门禁
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'findings' }" @click="activeTab = 'findings'">
          <Bug :size="14" /> 安全问题与网址（{{ findings.length }}）
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'ledger' }" @click="activeTab = 'ledger'">
          <ShieldCheck :size="14" /> 任务账本与校验（{{ ledgerStats?.closureRate != null ? Math.round(ledgerStats.closureRate) : 0 }}%）
        </button>
        <button class="ws-tab" :class="{ active: activeTab === 'files' }" @click="activeTab = 'files'">
          <FolderOpen :size="14" /> 共享工作区文件（{{ workspaceFiles.length }}）
        </button>
      </div>
    </div>

    <div v-if="notice" class="notice-bar">{{ notice }}</div>

    <!-- ==================== Authorized Objective-Driven Mission Control Card ==================== -->
    <div v-if="hasObjectivePanel" class="glass-card objective-card">
      <div class="obj-top">
        <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;min-width:0">
          <Target :size="16" color="#10b981" />
          <strong style="font-size:13.5px;color:var(--text-primary)">授权目标驱动编排中枢</strong>
          <span class="pill" :class="objectiveStatusPill(run.objectiveStatus)">
            {{ objectiveStatusZh(run.objectiveStatus) }} · {{ run.objectiveProgress ?? 0 }}%
          </span>
          <span class="mono" style="font-size:11.5px;color:var(--text-muted)">决策轮次 {{ objectiveHistory.length }} 轮</span>
        </div>
        <div style="display:flex;gap:7px;flex-wrap:wrap;align-items:center">
          <input
            v-if="run.objectiveStatus !== 'ACHIEVED'"
            class="input"
            v-model="objectiveFocusHint"
            placeholder="可选：补充本轮重点方向（如 鉴权/云/AI）..."
            style="width:230px;padding:4px 9px;font-size:12px"
          />
          <button
            v-if="run.objectiveStatus !== 'ACHIEVED'"
            class="btn btn-sm btn-emerald"
            :disabled="busy || run.status === 'PAUSED' || run.status === 'STOPPED'"
            :title="run.status === 'PAUSED' || run.status === 'STOPPED' ? '当前任务已暂停/停止，请先恢复执行' : '围绕当前评估目标动态挑选并调配下一批智能体'"
            @click="handleAdvanceObjective"
          >
            <Sparkles :size="12" /> 按目标自动调配下一步智能体
          </button>
          <button
            v-if="run.objectiveStatus !== 'ACHIEVED'"
            class="btn btn-sm btn-primary"
            :disabled="busy"
            title="后端将重新评估不可绕过门禁；任一阻断项未通过都会拒绝达成"
            @click="handleSaveObjective(true)"
          >
            <CheckCircle :size="12" /> 校验门禁并申请达成
          </button>
          <button class="btn btn-sm" @click="openObjectiveEditor">
            {{ showObjectiveEditor ? '收起编辑' : '调整目标' }}
          </button>
          <button v-if="objectiveHistory.length" class="btn btn-sm" @click="showObjectiveHistory = !showObjectiveHistory">
            {{ showObjectiveHistory ? '收起调配轨迹' : `调配决策轨迹 (${objectiveHistory.length})` }}
          </button>
        </div>
      </div>

      <div class="obj-goal-row">
        <div style="flex:1;min-width:240px">
          <div style="font-size:13px;font-weight:600;color:var(--text-primary)">🎯 {{ run.objectiveTitle }}</div>
          <div v-if="run.objectiveCriteria" style="font-size:12px;color:var(--text-secondary);margin-top:3px;white-space:pre-wrap">
            验收标准：{{ run.objectiveCriteria }}
          </div>
        </div>
        <div style="width:220px;flex-shrink:0">
          <div style="display:flex;justify-content:space-between;font-size:11px;color:var(--text-muted);margin-bottom:4px">
            <span>目标达成进度</span>
            <span class="mono" style="color:var(--accent-emerald);font-weight:700">{{ run.objectiveProgress ?? 0 }}%</span>
          </div>
          <div class="obj-progress-track">
            <div class="obj-progress-fill" :style="{ width: `${Math.min(100, Math.max(0, run.objectiveProgress ?? 0))}%` }"></div>
          </div>
        </div>
      </div>

      <div v-if="showObjectiveEditor" class="obj-editor-box">
        <div class="field">
          <label>评估目标</label>
          <input class="input" v-model="editObjTitle" />
        </div>
        <div class="field">
          <label>达成判定标准</label>
          <textarea class="textarea" rows="2" v-model="editObjCriteria"></textarea>
        </div>
        <div style="display:flex;justify-content:flex-end;gap:8px">
          <button class="btn btn-sm" @click="showObjectiveEditor = false">取消</button>
          <button class="btn btn-sm btn-primary" :disabled="busy" @click="handleSaveObjective(false)">保存目标配置</button>
        </div>
      </div>

      <div v-if="showObjectiveHistory && objectiveHistory.length" class="obj-history-list">
        <div v-for="h in objectiveHistory.slice().reverse()" :key="`${h.round}-${h.ts}`" class="obj-hist-item">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
            <span style="font-size:12px;font-weight:700;color:var(--accent-cyan)">
              第 {{ h.round }} 轮 · {{ h.stageName }}
            </span>
            <span class="mono" style="font-size:11px;color:var(--text-muted)">
              进度 {{ h.progress }}% · {{ h.ts?.slice(0, 19).replace('T', ' ') }}
            </span>
          </div>
          <div style="font-size:12px;color:var(--text-secondary);margin-top:3px">{{ h.reason }}</div>
          <div style="display:flex;gap:6px;flex-wrap:wrap;margin-top:5px" v-if="h.dispatchedAgentIds?.length || h.completedAgentIds?.length">
            <span v-for="id in h.dispatchedAgentIds || []" :key="`d-${id}`" class="pill pill-cyan mono" style="font-size:10.5px">
              调配 #{{ id }} {{ agentNameZh(id) }}
            </span>
            <span v-for="id in h.completedAgentIds || []" :key="`c-${id}`" class="pill pill-emerald mono" style="font-size:10.5px">
              完成 #{{ id }} {{ agentNameZh(id) }}
            </span>
          </div>
        </div>
      </div>
    </div>

    <!-- The conversation journal is persisted by the backend, not reconstructed from UI state. -->
    <template v-if="activeTab === 'conversation'">
      <MissionConversationPanel :run="run" :agents="agents" @refresh="loadAll(); store.loadRuns()" />
    </template>

    <!-- ==================== TAB 1: Overview ==================== -->
    <template v-else-if="activeTab === 'overview'">
      <div class="kpi-6">
        <div class="glass-card k-box">
          <div class="k-label">检出安全问题</div>
          <div class="k-val mono">{{ findings.length }}</div>
          <div class="k-sub">严重 {{ severityCounts.critical }} · 高危 {{ severityCounts.high }}</div>
        </div>
        <div class="glass-card k-box">
          <div class="k-label">受影响网址数</div>
          <div class="k-val mono">{{ urls.length }}</div>
          <div class="k-sub">地区：{{ run.regionName }}</div>
        </div>
        <div class="glass-card k-box">
          <div class="k-label">激活智能体进度</div>
          <div class="k-val mono" style="color:var(--accent-emerald)">{{ agentStats.completed }} / {{ agentStats.activated }}</div>
          <div class="k-sub">执行中 {{ agentStats.running }} · 就绪 {{ agentStats.ready }}</div>
        </div>
        <div class="glass-card k-box">
          <div class="k-label">任务账本闭环率</div>
          <div class="k-val mono" style="color:var(--accent-cyan)">{{ ledgerStats?.closureRate != null ? ledgerStats.closureRate.toFixed(1) : '0.0' }}%</div>
          <div class="k-sub">{{ ledgerStats?.closedCount || 0 }} / {{ ledgerStats?.totalCells || 0 }} 格已闭合</div>
        </div>
        <div class="glass-card k-box">
          <div class="k-label">控制面与工具预检</div>
          <div class="k-val mono" :style="{ color: controlPlane?.toolchain?.ready ? '#10b981' : '#f59e0b' }">
            {{ controlPlane?.toolchain?.ready ? 'READY' : '待预检' }}
          </div>
          <div class="k-sub">SQLite WAL: {{ controlPlane?.orchestratorDb?.exists ? '已初始化' : '未建库' }}</div>
        </div>
        <div class="glass-card k-box">
          <div class="k-label">安全门禁锁定</div>
          <div class="k-val mono" style="color:#a78bfa">{{ agentStats.locked }}</div>
          <div class="k-sub">校验记录 {{ verifierHistory.length }} 次</div>
        </div>
      </div>

      <!-- 12-Phase Collaboration Pipeline Stepper -->
      <div class="glass-card" style="padding:14px 16px">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;gap:8px;flex-wrap:wrap">
          <div style="font-size:12.5px;font-weight:600;color:var(--text-primary)">v{{ store.skillSummary?.schemaVersion || '2026.12.4' }} 十二阶段多智能体协作流水线（P0 → P9）</div>
          <span class="pill pill-cyan">当前阶段：{{ phaseZh(run.currentPhase) }}</span>
        </div>
          <div class="phase-stepper-12">
          <div
            v-for="(p, i) in visiblePhaseOrder"
            :key="p"
            class="phase-node"
            :class="{ done: i < currentPhaseIdx, active: i === currentPhaseIdx }"
          >
            <div class="pn-dot">{{ i < currentPhaseIdx ? '✓' : i + 1 }}</div>
            <div class="pn-label">{{ phaseZh(p) }}</div>
          </div>
        </div>
      </div>

      <div class="overview-split">
        <div class="glass-card">
          <div class="glass-card-header">
            <h3 class="glass-card-title"><Bug :size="15" /> 本批次最新安全问题</h3>
            <button class="btn btn-sm" @click="activeTab = 'findings'">查看全部</button>
          </div>
          <div style="overflow-x:auto">
            <table class="data-table">
              <thead>
                <tr><th>编号</th><th>等级</th><th>标题</th><th>接口路径</th><th>责任智能体</th></tr>
              </thead>
              <tbody>
                <tr v-for="f in findings.slice(0, 8)" :key="f.id" style="cursor:pointer" @click="activeFinding = f">
                  <td class="mono">{{ f.findingCode }}</td>
                  <td><span class="pill" :class="sevPill(f.severity)">{{ severityZh(f.severity) }}</span></td>
                  <td>{{ f.title }}</td>
                  <td class="mono" style="font-size:11.5px;color:var(--accent-cyan)">{{ f.endpoint || f.targetUrl }}</td>
                  <td style="font-size:12px">#{{ f.agentId }} {{ agentNameZh(f.agentId, f.agentCode) }}</td>
                </tr>
                <tr v-if="findings.length === 0">
                  <td colspan="5" style="text-align:center;color:var(--text-muted);padding:20px">暂无安全问题记录，可点击右上角「录入问题」手动上报（自动同步 *.index.json）</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="glass-card">
          <div class="glass-card-header">
            <h3 class="glass-card-title"><FileText :size="15" /> 总控调度日志（commander-log.md）</h3>
            <button class="btn btn-sm" @click="activeTab = 'files'">浏览全部文件</button>
          </div>
          <pre class="log-pre mono">{{ commanderLog }}</pre>
        </div>
      </div>
    </template>

    <!-- ==================== TAB 2: 65 Agents ARTEX Split-Pane Workbench ==================== -->
    <template v-else-if="activeTab === 'agents'">
      <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
        <div style="font-size:12px;color:var(--text-secondary)">
          展示当前任务的内置、自定义及复刻系统节点；可查看真实阶段、指派任务指令并在授权与证据门禁内调度。
        </div>
        <button class="btn btn-sm" @click="router.push({ path: '/agents', query: { runId: String(runId) } })">
          打开全屏 DAG 拓扑图
        </button>
      </div>
      <AgentWorkbenchPanel
        :run="run"
        :agents="agents"
        :agent-specs-map="agentSpecsMap"
        :initial-agent-id="initialAgentId"
        @refresh="loadAll(); store.loadRuns()"
        @notice="(msg) => (notice = msg)"
        @open-finding="(aid) => { quickFindingAgentId = aid; showQuickFinding = true }"
      />
    </template>

    <!-- ==================== TAB 3: v2026.12.4 Control Plane & Governance ==================== -->
    <template v-else-if="activeTab === 'control'">
      <div class="glass-card" style="padding:14px 16px;display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
        <div>
          <div style="font-size:13.5px;font-weight:700;color:var(--text-primary)">pentest-skill v{{ store.skillSummary?.schemaVersion || '2026.12.4' }} 真实控制平面与全闭环治理中枢</div>
          <div style="font-size:11.5px;color:var(--text-secondary);margin-top:2px">
            联动 SQLite WAL 控制面（agent_orchestrator.py）、原子动作预算（action_budget_broker.py）、只读工具预检（tool_preflight.py）、Phase 3 专家验证与专项域契约审计、范围修订/重规划及交付硬门禁
          </div>
        </div>
        <div style="display:flex;gap:6px;flex-wrap:wrap">
          <button class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="runBootstrapControlPlane">
            <Database :size="12" /> {{ cpBusy === 'bootstrap' ? '同步中...' : '初始化/同步控制面' }}
          </button>
          <button
            v-if="controlPlane?.orchestratorDb?.exists && !(controlPlane?.orchestratorDb?.startedWorkItems?.length)"
            class="btn btn-sm btn-emerald"
            :disabled="cpBusy !== ''"
            @click="runCpAction('commander-accept')"
          >
            <CheckCircle :size="12" /> {{ cpBusy === 'commander-accept' ? '受理中...' : '受理 #1 总控签名' }}
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('preflight')">
            <Wrench :size="12" /> 工具只读预检
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('verify')">
            <ShieldCheck :size="12" /> 校验事件链
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('schema-audit')">
            <FileText :size="12" /> 全量 Schema 审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('specialist-validation-audit')">
            <ShieldCheck :size="12" /> 专家验证审计 (#3~#18)
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('specialist-domain-audit')">
            <ShieldCheck :size="12" /> 专项域契约审计 (#25~#65)
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('internal-audit')">
            <Network :size="12" /> 内网事实层审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('purple-team-audit')">
            <ShieldCheck :size="12" /> 紫队事实层审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('e2e-vuln-audit')">
            <ShieldCheck :size="12" /> 端到端漏洞验证审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('context-fidelity-audit')">
            <ShieldCheck :size="12" /> 上下文保真审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('assessment-chain-audit')">
            <ShieldCheck :size="12" /> 评估链路契约审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('adaptive-c2-build-audit')">
            <ShieldCheck :size="12" /> 自适应 C2 构建审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('c2-operator-control-audit')">
            <ShieldCheck :size="12" /> C2 操作员控制审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('c2-runtime-receipt-audit')">
            <ShieldCheck :size="12" /> C2 运行时回执审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('rollback-audit')">
            <RotateCcw :size="12" /> 目标回滚审计
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('secret')">
            <ShieldAlert :size="12" /> 明文凭据扫描
          </button>
          <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('purge-plan')">
            <FileText :size="12" /> 清理处置计划
          </button>
          <button class="btn btn-sm btn-emerald" :disabled="busy" @click="runVerifierStage('delivery')">
            <Play :size="12" /> 执行 delivery 硬门禁
          </button>
        </div>
      </div>

      <GatePolicyC2Panel
        v-if="run"
        :run-id="runId"
        :engagement-mode="run.engagementMode"
      />

      <!-- 3 Core Status Cards -->
      <div class="cp-grid" v-if="controlPlane">
        <!-- Scope Contract Card -->
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>1. 授权范围契约（{{ controlPlane.scope.path || 'scope.json' }}）</span>
            <span class="pill" :class="controlPlane.scope.exists && controlPlane.scope.windowValid ? 'pill-emerald' : 'pill-amber'">
              {{ controlPlane.scope.exists ? (controlPlane.scope.windowValid ? '时间窗有效' : '待校准时间窗') : '未生成' }}
            </span>
          </div>
          <div class="cp-kv"><span>范围修订版</span><b class="mono">Rev.{{ controlPlane.scope.scopeRevision || 1 }} · {{ engagementModeZh(controlPlane.scope.engagementMode) }}</b></div>
          <div class="cp-kv"><span>授权目标数</span><b class="mono">{{ controlPlane.scope.targetCount || 0 }} 个</b></div>
          <div class="cp-kv"><span>流量并发预算</span><b class="mono">并发 {{ controlPlane.scope.maxParallel || '-' }} · HTTP {{ controlPlane.scope.httpRps || '-' }} RPS · DNS {{ controlPlane.scope.dnsQps || 2 }} QPS</b></div>
          <div class="cp-kv" v-if="controlPlane.scope.specialistBudget">
            <span>25 维专项预算</span>
            <b class="mono" style="color:var(--accent-cyan)">{{ Object.keys(controlPlane.scope.specialistBudget).length }} 维已声明（高危默认 0）</b>
          </div>
          <div class="cp-kv"><span>秘密存储策略</span><b class="mono" style="color:#10b981">{{ controlPlane.scope.secretStorage || 'vault_handle_only' }}</b></div>
          <div class="cp-kv"><span>当前 SHA-256</span><span class="mono cp-hash">{{ controlPlane.scope.sha256 ? controlPlane.scope.sha256.slice(0, 24) + '...' : '-' }}</span></div>
          <div v-if="controlPlane.scope.parentScopeSha256" class="cp-kv">
            <span>父修订 SHA-256</span><span class="mono" style="font-size:11px;color:var(--text-muted)">{{ controlPlane.scope.parentScopeSha256.slice(0, 24) }}...</span>
          </div>
        </div>

        <!-- Tool Preflight & 23 Toolchain Profile Readiness Card -->
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>2. 工具预检与画像覆盖（tool-manifest.json）</span>
            <span class="pill" :class="controlPlane.toolchain.ready && controlPlane.toolchain.planHashMatched ? 'pill-emerald' : 'pill-amber'">
              {{ controlPlane.toolchain.ready ? 'READY · 哈希对齐' : '未就绪' }}
            </span>
          </div>
          <div class="cp-kv"><span>计划工具 / 平台</span><b class="mono">{{ controlPlane.toolchain.plannedToolCount || 0 }} 个 · {{ (controlPlane.toolchain.platform || '-').slice(0, 18) }}</b></div>
          <div class="cp-kv"><span>Plan 哈希校验</span><b :style="{ color: controlPlane.toolchain.planHashMatched ? '#10b981' : '#f59e0b' }">{{ controlPlane.toolchain.planHashMatched ? '一致（无漂移）' : '未绑定/已漂移' }}</b></div>
          <div class="cp-kv">
            <span>{{ controlPlane.toolchain.totalProfileCount ?? 38 }} 套画像能力就绪</span>
            <b class="mono" style="color:var(--accent-cyan)">{{ controlPlane.toolchain.readyProfileCount ?? 0 }} / {{ controlPlane.toolchain.totalProfileCount ?? 38 }} 就绪</b>
          </div>
          <div v-for="t in controlPlane.toolchain.tools || []" :key="t.tool_id" class="tool-row">
            <span class="mono" style="font-weight:700">{{ t.tool_id }}</span>
            <span class="pill" :class="t.status === 'READY' ? 'pill-emerald' : 'pill-red'">{{ t.status }}</span>
            <span class="mono" style="font-size:11px;color:var(--text-muted)">{{ (t.version || '-').slice(0, 26) }}</span>
          </div>
          <button class="btn btn-sm" style="margin-top:4px;width:fit-content" @click="showProfileMatrix = !showProfileMatrix">
            {{ showProfileMatrix ? `收起 ${controlPlane.toolchain.totalProfileCount ?? 38} 套画像就绪明细` : `查看 ${controlPlane.toolchain.totalProfileCount ?? 38} 套工具画像就绪与缺口（BLOCKED_TOOL）` }}
          </button>
        </div>

        <!-- SQLite WAL Control Plane Card -->
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>3. SQLite WAL 控制面（run-state.db）</span>
            <span class="pill" :class="controlPlane.orchestratorDb.status?.state === 'SCOPE_CHANGE_PENDING' || controlPlane.orchestratorDb.status?.state === 'REPLAN_REQUIRED' ? 'pill-amber' : 'pill-cyan'">
              {{ controlPlane.orchestratorDb.exists ? governanceStateZh(controlPlane.orchestratorDb.status?.state || 'READY') : '未初始化' }}
            </span>
          </div>
          <div class="cp-kv"><span>激活集定稿</span><b>{{ controlPlane.orchestratorDb.status?.activation_finalized ? '已定稿' : '待 Agent #2 提交激活决策' }}</b></div>
          <div class="cp-kv"><span>事件链 / 工件 / 移交</span><b class="mono">{{ controlPlane.orchestratorDb.eventsCount ?? 0 }} 事件 · {{ controlPlane.orchestratorDb.artifactsCount ?? 0 }} 工件 · {{ controlPlane.orchestratorDb.handoffsCount ?? 0 }} 移交</b></div>
          <div class="cp-kv"><span>就绪节点 / 过期租约</span><b class="mono">{{ controlPlane.orchestratorDb.status?.ready?.length ?? 0 }} 可领取 · {{ controlPlane.orchestratorDb.status?.expired_leases ?? 0 }} 过期</b></div>
          <div class="cp-kv"><span>索引与 QA 记录</span><b class="mono">{{ controlPlane.governance.findingIndexCount }} 份索引 · {{ controlPlane.governance.qaDecisionCount ?? 0 }} 份 QA</b></div>
          <div style="display:flex;gap:6px;margin-top:6px;flex-wrap:wrap">
            <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('reap')">回收过期租约</button>
            <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('verify-delivery')">检查交付状态</button>
          </div>
        </div>
      </div>

      <!-- Collapsible Toolchain Profile Readiness Matrix -->
      <div class="glass-card" v-if="showProfileMatrix && controlPlane?.toolchain?.profileReadiness?.length" style="padding:14px 16px">
        <div style="font-size:12.5px;font-weight:700;margin-bottom:8px;color:var(--text-primary)">
          {{ controlPlane.toolchain.totalProfileCount ?? 38 }} 套工具能力画像实时就绪矩阵（含 v2026.12.4 Phase 3 画像 · 缺失能力自动标识为 BLOCKED_TOOL）
        </div>
        <div class="tp-ready-grid">
          <div v-for="pr in controlPlane.toolchain.profileReadiness" :key="pr.id" class="tp-ready-item">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
              <span style="font-size:12px;font-weight:600;color:var(--text-primary)">{{ toolchainProfileZh(pr.id) }}</span>
              <span class="pill" :class="pr.ready ? 'pill-emerald' : 'pill-amber'">
                {{ pr.ready ? 'READY' : `缺 ${pr.missingCapabilities.length} 项` }}
              </span>
            </div>
            <div class="mono" style="font-size:10.5px;color:var(--text-muted);margin-top:3px">
              {{ pr.id }} · 已覆盖 {{ pr.coveredCount }}/{{ pr.requiredCount }} · 绑定 {{ pr.agentCount }} 个智能体
            </div>
            <div v-if="pr.missingCapabilities.length" class="mono" style="font-size:10.5px;color:#f59e0b;margin-top:3px">
              待补齐：{{ pr.missingCapabilities.join(', ') }}
            </div>
          </div>
        </div>
      </div>

      <!-- Atomic Action Budget Broker (action-budget.db) -->
      <div class="glass-card" v-if="controlPlane" style="padding:14px 16px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:10px">
          <div>
            <div style="font-size:13px;font-weight:700;color:var(--text-primary)">
              原子动作预算仲裁器（action_budget_broker.py · action-budget.db）
            </div>
            <div style="font-size:11.5px;color:var(--text-secondary)">
              仅在本地 SQLite 绑定当前 scope SHA-256，校验精确 target/action/protocol/port 与速率/并发/错误率熔断（{{ Math.round((controlPlane.scope.stopOnErrorRate ?? 0.05) * 100) }}%），绝不发起真实网络探测
            </div>
          </div>
          <div style="display:flex;gap:6px;flex-wrap:wrap">
            <span class="pill pill-amber mono">预留中 {{ controlPlane.actionBudget?.reservedCount ?? 0 }}</span>
            <span class="pill pill-emerald mono">已结算 {{ controlPlane.actionBudget?.committedCount ?? 0 }}</span>
            <span class="pill pill-slate mono">已释放 {{ controlPlane.actionBudget?.releasedCount ?? 0 }}</span>
            <span class="pill pill-red mono">错误 {{ controlPlane.actionBudget?.errorCount ?? 0 }}</span>
          </div>
        </div>

        <div class="budget-form-row">
          <select class="select" v-model="budgetTargetId" title="授权目标 ID">
            <option v-for="t in controlPlane.scope.targets || [{ target_id: 'TGT-001', selector: run?.targetHost || '' }]" :key="t.target_id" :value="t.target_id">
              {{ t.target_id }}（{{ t.selector }}）
            </option>
          </select>
          <select class="select" v-model="budgetActionClass">
            <option value="external_recon">external_recon（外部侦察）</option>
            <option value="vulnerability_validation">vulnerability_validation（漏洞验证）</option>
          </select>
          <select class="select" v-model="budgetProtocol" @change="budgetPort = budgetProtocol === 'http' ? 80 : 443" style="width:92px">
            <option value="https">https</option>
            <option value="http">http</option>
          </select>
          <input class="input mono" type="number" v-model.number="budgetPort" style="width:76px" title="授权端口" />
          <label class="mini-num">DNS <input class="input mono" type="number" min="0" v-model.number="budgetDns" style="width:54px" /></label>
          <label class="mini-num">HTTP <input class="input mono" type="number" min="0" v-model.number="budgetHttp" style="width:54px" /></label>
          <label class="mini-num">TCP <input class="input mono" type="number" min="0" v-model.number="budgetTcp" style="width:54px" /></label>
          <select class="select" v-model="budgetSpecialistUnit" title="可选 25 维专项预算单元 (--specialist-unit)">
            <option value="">不额外扣专项维</option>
            <option value="validation_cases=1">+ validation_cases=1</option>
            <option value="research_queries=1">+ research_queries=1</option>
            <option value="analysis_units=1">+ analysis_units=1</option>
            <option value="reproduction_runs=1">+ reproduction_runs=1</option>
          </select>
          <button class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="handleReserveBudget">
            <Play :size="12" /> {{ cpBusy === 'budget-reserve' ? '预留中...' : '原子预留预算' }}
          </button>
        </div>

        <div v-if="controlPlane.actionBudget?.reservations?.length" style="overflow-x:auto;margin-top:10px">
          <table class="data-table">
            <thead>
              <tr><th>预留单号</th><th>目标 / 动作 / 协议端口</th><th>预留成本</th><th>状态 / 结算</th><th>操作（仅当前会话令牌可操作）</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in controlPlane.actionBudget.reservations.slice().reverse().slice(0, 8)" :key="r.reservation_id">
                <td class="mono" style="font-size:11.5px;color:var(--accent-cyan)">{{ r.reservation_id }}</td>
                <td class="mono" style="font-size:11.5px">{{ r.target_id }} · {{ r.action_class }} · {{ r.protocol }}:{{ r.port }}</td>
                <td class="mono" style="font-size:11px">
                  DNS {{ r.reserved_cost?.dns_queries ?? 0 }} / HTTP {{ r.reserved_cost?.http_requests ?? 0 }} / TCP {{ r.reserved_cost?.tcp_connections ?? 0 }}
                </td>
                <td>
                  <span class="pill" :class="r.state === 'COMMITTED' ? (r.outcome === 'ERROR' ? 'pill-red' : 'pill-emerald') : r.state === 'RESERVED' ? 'pill-amber' : 'pill-slate'">
                    {{ governanceStateZh(r.state) }}{{ r.outcome ? ' · ' + r.outcome : '' }}
                  </span>
                </td>
                <td>
                  <div v-if="r.state === 'RESERVED'" style="display:flex;gap:5px;flex-wrap:wrap">
                    <button class="btn btn-sm btn-emerald" :disabled="cpBusy !== ''" @click="handleSettleBudget(r.reservation_id, 'SUCCESS')">结算成功</button>
                    <button class="btn btn-sm btn-danger" :disabled="cpBusy !== ''" @click="handleSettleBudget(r.reservation_id, 'ERROR')">结算异常</button>
                    <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="handleSettleBudget(r.reservation_id, 'RELEASE')">释放租约</button>
                  </div>
                  <span v-else style="font-size:11px;color:var(--text-muted)">{{ r.finished_at?.slice(0, 19).replace('T', ' ') || '已完结' }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <!-- Scope Revision Chain & Discovery Replan Workflow -->
      <div class="cp-two-col" v-if="controlPlane">
        <!-- Scope Revision & Amendment -->
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>范围修订链与审批（Scope Revision & Amendment）</span>
            <button class="btn btn-sm btn-primary" @click="showAmendmentForm = !showAmendmentForm">
              {{ showAmendmentForm ? '收起提案' : '+ 发起范围修订' }}
            </button>
          </div>
          <div style="font-size:11.5px;color:var(--text-secondary)">
            严格校验父哈希连续性与职责分离（提案人 ≠ 审批人）；未决修订自动将控制面切为阻断状态，生效后按契约推进修订号
          </div>

          <!-- Revision Chain Pills -->
          <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center" v-if="controlPlane.orchestratorDb.scopeRevisions?.length">
            <span
              v-for="rev in controlPlane.orchestratorDb.scopeRevisions"
              :key="rev.revision"
              class="pill pill-cyan mono"
              :title="'SHA-256: ' + rev.scope_sha256"
            >
              Rev.{{ rev.revision }} ({{ rev.scope_sha256.slice(0, 8) }})
            </span>
          </div>

          <div v-if="showAmendmentForm" class="inline-subform">
            <div style="display:flex;gap:6px;flex-wrap:wrap">
              <select class="select" v-model="amdChangeType" style="width:110px">
                <option value="ADD">ADD 新增目标</option>
                <option value="MODIFY">MODIFY 修订</option>
                <option value="REMOVE">REMOVE 移除</option>
              </select>
              <input class="input mono" v-model="amdSelector" placeholder="追加授权域名或 IP" style="flex:1" />
            </div>
            <input class="input" v-model="amdReason" placeholder="书面范围修订原因（至少 3 字符）" />
            <div style="display:flex;gap:6px;align-items:center;justify-content:space-between">
              <span style="font-size:11px;color:var(--text-muted)">提案人：<b class="mono">{{ amdProposer }}</b>（审批将由独立角色执行）</span>
              <button class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="handleProposeAmendment">提交修订提案</button>
            </div>
          </div>

          <div v-for="a in controlPlane.orchestratorDb.scopeAmendments || []" :key="a.request_id" class="gov-item">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;flex-wrap:wrap">
              <span class="mono" style="font-weight:700;color:var(--accent-cyan)">{{ a.request_id }} · {{ a.change_type }}</span>
              <span class="pill" :class="a.state === 'APPLIED' ? 'pill-emerald' : a.state === 'APPROVED' ? 'pill-cyan' : a.state === 'REJECTED' ? 'pill-red' : 'pill-amber'">
                {{ governanceStateZh(a.state) }}
              </span>
            </div>
            <div class="mono" style="font-size:11px;color:var(--text-muted);margin-top:3px">
              提案人 {{ a.proposed_by }} · 新哈希 {{ a.proposed_scope_sha256.slice(0, 12) }}...{{ a.decided_by ? ' · 审批人 ' + a.decided_by : '' }}
            </div>
            <div style="display:flex;gap:6px;margin-top:6px;flex-wrap:wrap">
              <button v-if="a.state === 'PROPOSED'" class="btn btn-sm btn-emerald" :disabled="cpBusy !== ''" @click="handleDecideAmendment(a.request_id, 'APPROVE')">独立批准</button>
              <button v-if="a.state === 'PROPOSED'" class="btn btn-sm btn-danger" :disabled="cpBusy !== ''" @click="handleDecideAmendment(a.request_id, 'REJECT')">驳回</button>
              <button v-if="a.state === 'APPROVED'" class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="handleApplyAmendment(a.request_id)">应用生效至新版本</button>
            </div>
          </div>
          <div v-if="!(controlPlane.orchestratorDb.scopeAmendments?.length)" style="font-size:11.5px;color:var(--text-muted)">
            暂无范围修订记录，当前运行在初始授权范围 Rev.{{ controlPlane.scope.scopeRevision || 1 }}
          </div>
        </div>

        <!-- Discovery Replan Requests -->
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>发现重规划闭环（Discovery Replan · DISCOVERED_UNSCOPED）</span>
            <button class="btn btn-sm" @click="showReplanForm = !showReplanForm">
              {{ showReplanForm ? '收起表单' : '+ 提交重规划' }}
            </button>
          </div>
          <div style="font-size:11.5px;color:var(--text-secondary)">
            发现不自动扩权：新子域、新接口、云租户或立足点须先提交重规划请求并关联范围修订审批后方可主动验证
          </div>

          <div v-if="showReplanForm" class="inline-subform">
            <div style="display:flex;gap:6px;flex-wrap:wrap">
              <select class="select" v-model="replanDiscoveryType" style="width:140px">
                <option value="ASSET">新发现资产 (ASSET)</option>
                <option value="FOOTHOLD">新立足点 (FOOTHOLD)</option>
                <option value="IDENTITY">新身份租户 (IDENTITY)</option>
                <option value="SERVICE">新内部服务 (SERVICE)</option>
                <option value="TRUST_BOUNDARY">第三方信任边界</option>
              </select>
              <input class="input mono" v-model="replanAssetId" placeholder="资产 ID" style="width:130px" />
              <input class="input mono" v-model="replanSelector" placeholder="候选域名/服务" style="flex:1" />
            </div>
            <input class="input" v-model="replanReason" placeholder="重规划依据说明" />
            <div style="display:flex;justify-content:flex-end">
              <button class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="handleSubmitReplan">提交重规划请求</button>
            </div>
          </div>

          <div v-for="rp in controlPlane.orchestratorDb.replanRequests || []" :key="rp.request_id" class="gov-item">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;flex-wrap:wrap">
              <span class="mono" style="font-weight:700;color:var(--accent-cyan)">{{ rp.request_id }} · {{ discoveryTypeZh(rp.discovery_type) }}</span>
              <span class="pill" :class="rp.state === 'APPLIED' ? 'pill-emerald' : rp.state === 'APPROVED' ? 'pill-cyan' : rp.state === 'REJECTED' || rp.state === 'CANCELLED' ? 'pill-slate' : 'pill-amber'">
                {{ governanceStateZh(rp.state) }}
              </span>
            </div>
            <div class="mono" style="font-size:11px;color:var(--text-muted);margin-top:3px">
              来源 {{ rp.source_work_item_id }} (attempt {{ rp.source_attempt }}){{ rp.scope_amendment_request_id ? ' · 关联修订 ' + rp.scope_amendment_request_id : '' }}
            </div>
            <div v-if="rp.state === 'PROPOSED'" style="display:flex;gap:6px;margin-top:6px;flex-wrap:wrap">
              <button
                v-if="controlPlane.orchestratorDb.scopeAmendments?.some((a) => a.state === 'PROPOSED' || a.state === 'APPROVED')"
                class="btn btn-sm btn-emerald"
                :disabled="cpBusy !== ''"
                @click="handleDecideReplan(rp.request_id, 'APPROVE')"
              >关联修订批准</button>
              <button class="btn btn-sm btn-danger" :disabled="cpBusy !== ''" @click="handleDecideReplan(rp.request_id, 'REJECT')">驳回</button>
              <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="handleDecideReplan(rp.request_id, 'CANCEL')">取消</button>
            </div>
          </div>
          <div v-if="!(controlPlane.orchestratorDb.replanRequests?.length)" style="font-size:11.5px;color:var(--text-muted)">
            暂无待决发现重规划请求
          </div>
        </div>
      </div>

      <!-- Recon 12-Capability Truth Layer Matrix (Interactive Disposition) -->
      <div class="glass-card" v-if="controlPlane" style="padding:14px 16px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:10px">
          <div>
            <div style="font-size:13px;font-weight:700;color:var(--text-primary)">
              外部侦察事实层（Recon Truth Layer · {{ controlPlane.reconTruthLayer.presentCount }}/{{ controlPlane.reconTruthLayer.totalRequired }} 类产物）
            </div>
            <div style="font-size:11.5px;color:var(--text-secondary)">
              12 项核心能力覆盖处置矩阵（recon-coverage.json · 支持在线切换覆盖状态并写入 Schema 契约文件）· {{ controlPlane.reconTruthLayer.finalized ? '已终稿闭合' : '草稿状态（Draft）' }}
            </div>
          </div>
          <div style="display:flex;gap:8px">
            <button class="btn btn-sm" :disabled="cpBusy !== ''" @click="runCpAction('recon-draft')">草稿契约校验（Draft）</button>
            <button class="btn btn-sm btn-primary" :disabled="cpBusy !== ''" @click="runCpAction('recon-final')">最终交接门禁（Final）</button>
          </div>
        </div>

        <div class="recon-cap-grid">
          <div v-for="cap in controlPlane.reconTruthLayer.capabilities || []" :key="cap.capability_id || cap.capability" class="recon-cap-item">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
              <span style="font-size:12px;font-weight:600;color:var(--text-primary)">{{ reconCapabilityZh(cap.capability_id || cap.capability) }}</span>
              <span class="pill" :class="reconStatusPill(cap.status)">{{ reconStatusZh(cap.status) }}</span>
            </div>
            <div class="mono" style="font-size:10.5px;color:var(--text-muted);margin-top:3px">
              {{ cap.capability_id || cap.capability }} · 观察数 {{ cap.observed_count }}
            </div>
            <div style="display:flex;gap:5px;align-items:center;margin-top:6px">
              <select
                class="select"
                style="flex:1;padding:3px 6px;font-size:11px"
                :value="cap.status"
                :disabled="cpBusy !== ''"
                @change="handleUpdateReconCap(cap.capability_id || cap.capability, ($event.target as HTMLSelectElement).value, cap.observed_count || 0)"
              >
                <option value="NOT_ATTEMPTED">尚未执行</option>
                <option value="COMPLETED">已完成覆盖</option>
                <option value="PARTIAL">部分覆盖</option>
                <option value="BLOCKED">受阻待处理</option>
                <option value="NOT_APPLICABLE">不适用</option>
              </select>
            </div>
          </div>
        </div>
      </div>

      <!-- Internal Truth Layer (5+4 Artifacts) & Immutable Event Hash Chain -->
      <div class="cp-two-col" v-if="controlPlane">
        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>内网事实层与回滚门禁（Internal Truth Layer）</span>
            <span class="pill pill-purple mono">变更型智能体 {{ controlPlane.governance.mutationCapableTotal ?? 19 }} 个</span>
          </div>
          <div style="font-size:11.5px;color:var(--text-secondary)">
            v2026.12.3 新增 5 类内网机器可读事实工件 + 4 类上游立足点工件；任何含部分副作用（POSSIBLE/OBSERVED/UNKNOWN）的动作均强制一对一目标回滚验证
          </div>
          <div class="cp-kv">
            <span>新增内网事实层（5 类）</span>
            <b class="mono">{{ controlPlane.internalTruthLayer?.newPresentCount ?? 0 }} / {{ controlPlane.internalTruthLayer?.newTotal ?? 5 }}</b>
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:5px">
            <span
              v-for="a in controlPlane.internalTruthLayer?.newArtifacts || []"
              :key="a.name"
              class="pill mono"
              :class="a.exists ? 'pill-emerald' : 'pill-slate'"
            >{{ a.name }}</span>
          </div>
          <div class="cp-kv" style="margin-top:4px">
            <span>上游立足点与路径（4 类）</span>
            <b class="mono">{{ controlPlane.internalTruthLayer?.upstreamPresentCount ?? 0 }} / {{ controlPlane.internalTruthLayer?.upstreamTotal ?? 4 }}</b>
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:5px">
            <span
              v-for="a in controlPlane.internalTruthLayer?.upstreamArtifacts || []"
              :key="a.name"
              class="pill mono"
              :class="a.exists ? 'pill-cyan' : 'pill-slate'"
            >{{ a.name }}</span>
          </div>
          <div class="cp-kv" style="margin-top:6px;padding-top:6px;border-top:1px solid var(--border-subtle)">
            <span>Phase 3 专家验证契约（#3~#18）</span>
            <b class="mono">{{ controlPlane.specialistTruthLayer?.validationPresentCount ?? 0 }} / {{ controlPlane.specialistTruthLayer?.validationTotal ?? 3 }}</b>
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:5px">
            <span
              v-for="a in controlPlane.specialistTruthLayer?.validationArtifacts || []"
              :key="a.name"
              class="pill mono"
              :class="a.exists ? 'pill-emerald' : 'pill-slate'"
            >{{ a.name }}</span>
          </div>
          <div class="cp-kv" style="margin-top:4px">
            <span>Phase 3 专项域安全边界（#25~#65）</span>
            <b class="mono">{{ controlPlane.specialistTruthLayer?.domainPresentCount ?? 0 }} / {{ controlPlane.specialistTruthLayer?.domainTotal ?? 5 }}</b>
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:5px">
            <span
              v-for="a in controlPlane.specialistTruthLayer?.domainArtifacts || []"
              :key="a.name"
              class="pill mono"
              :class="a.exists ? 'pill-cyan' : 'pill-slate'"
            >{{ a.name }}</span>
          </div>
        </div>

        <div class="glass-card cp-card">
          <div class="cp-card-head">
            <span>不可篡改事件哈希链（run-state.db · events）</span>
            <span class="pill pill-emerald mono">共 {{ controlPlane.orchestratorDb.eventsCount ?? 0 }} 条</span>
          </div>
          <div style="max-height:210px;overflow-y:auto;display:flex;flex-direction:column;gap:5px">
            <div v-for="ev in controlPlane.orchestratorDb.recentEvents || []" :key="ev.seq" class="ev-row">
              <div style="display:flex;justify-content:space-between;gap:6px;align-items:center">
                <span class="mono" style="font-weight:700;color:var(--accent-cyan);font-size:11.5px">#{{ ev.seq }} {{ ev.event_type }}</span>
                <span class="mono" style="font-size:10.5px;color:var(--text-muted)">{{ ev.ts?.slice(0, 19).replace('T', ' ') }}</span>
              </div>
              <div class="mono" style="font-size:10.5px;color:var(--text-secondary)">
                {{ ev.work_item_id || 'ENGAGEMENT' }} · {{ ev.prev_hash?.slice(0, 8) }} → <b>{{ ev.event_hash?.slice(0, 12) }}</b>
              </div>
            </div>
            <div v-if="!(controlPlane.orchestratorDb.recentEvents?.length)" style="font-size:11.5px;color:var(--text-muted)">
              尚无事件记录，初始化控制面后自动建立 SHA-256 哈希链
            </div>
          </div>
        </div>
      </div>

      <!-- Live Control Plane Output Terminal -->
      <div class="glass-card" v-if="cpActionResult" style="padding:14px 16px">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px">
          <div style="display:flex;align-items:center;gap:8px;font-size:12.5px;font-weight:700">
            <Terminal :size="14" /> 控制面命令返回（{{ cpActionResult.action }}）
            <span class="pill" :class="cpActionResult.pass ? 'pill-emerald' : 'pill-red'">
              {{ cpActionResult.pass ? 'PASS' : 'BLOCKED' }} · exit {{ cpActionResult.exitCode }} · {{ cpActionResult.durationMs }}ms
            </span>
          </div>
          <button class="btn btn-sm" @click="cpActionResult = null">关闭输出</button>
        </div>
        <pre class="code-view mono" style="max-height:260px;background:var(--bg-elevated);border-radius:8px;border:1px solid var(--border-subtle)">{{ cpActionResult.stdout }}</pre>
      </div>
    </template>

    <!-- ==================== TAB 4: Findings & URLs ==================== -->
    <template v-else-if="activeTab === 'findings'">
      <div class="glass-card" style="overflow-x:auto">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><Bug :size="15" /> 本批次安全问题与受影响网址（{{ findings.length }}）</h3>
          <button class="btn btn-sm btn-primary" @click="quickFindingAgentId = null; showQuickFinding = true">
            <PlusCircle :size="13" /> 录入新问题
          </button>
        </div>
        <table class="data-table" style="min-width:1100px">
          <thead>
            <tr>
              <th style="white-space:nowrap">编号</th>
              <th style="white-space:nowrap">类别</th>
              <th style="white-space:nowrap">安全等级</th>
              <th style="white-space:nowrap">评分</th>
              <th style="min-width:220px">标题</th>
              <th style="min-width:200px">目标网址</th>
              <th style="white-space:nowrap">地区</th>
              <th style="white-space:nowrap">责任智能体</th>
              <th style="white-space:nowrap">复现细节</th>
              <th style="white-space:nowrap">状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="f in findings" :key="f.id" style="cursor:pointer" @click="activeFinding = f">
              <td class="mono" style="white-space:nowrap">{{ f.findingCode }}</td>
              <td style="white-space:nowrap"><span class="pill pill-slate">{{ categoryZh(f.category) }}</span></td>
              <td style="white-space:nowrap"><span class="pill" :class="sevPill(f.severity)">{{ severityZh(f.severity) }}</span></td>
              <td class="mono" style="white-space:nowrap">{{ f.cvssScore?.toFixed(1) }}</td>
              <td style="font-weight:500;min-width:220px">{{ f.title }}</td>
              <td class="mono" style="font-size:11.5px;color:var(--accent-cyan);word-break:break-all;min-width:200px">{{ f.targetUrl }}</td>
              <td style="white-space:nowrap">{{ f.regionName }}</td>
              <td style="white-space:nowrap">#{{ f.agentId }} {{ agentNameZh(f.agentId, f.agentCode) }}</td>
              <td style="white-space:nowrap">
                <span class="pill" :class="f.verificationPayload && f.reproductionSteps ? 'pill-emerald' : 'pill-amber'">
                  {{ verificationStatusZh(f.verificationStatus) }}
                </span>
              </td>
              <td style="white-space:nowrap"><span class="pill pill-slate">{{ findingStatusZh(f.status) }}</span></td>
            </tr>
            <tr v-if="findings.length === 0">
              <td colspan="10" style="text-align:center;color:var(--text-muted);padding:24px">本批次尚未录入安全问题</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <!-- ==================== TAB 5: Ledger & Verifier ==================== -->
    <template v-else-if="activeTab === 'ledger'">
      <div class="glass-card" style="padding:14px 16px;display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">
        <div style="display:flex;gap:8px;flex-wrap:wrap">
          <button class="btn btn-sm btn-primary" :disabled="busy" @click="showLedgerGenerate = true">按真实范围生成任务账本</button>
          <button class="btn btn-sm" :disabled="busy" @click="runVerifierStage('selfcheck')">技能自检</button>
          <button class="btn btn-sm" :disabled="busy" @click="runVerifierStage('pre-test')">测试前门禁</button>
          <button class="btn btn-sm" :disabled="busy" @click="runVerifierStage('post-test')">测试后校验</button>
          <button class="btn btn-sm" :disabled="busy" @click="runVerifierStage('pre-report')">报告前校验</button>
          <button class="btn btn-sm btn-emerald" :disabled="busy" @click="runVerifierStage('delivery')">最终交付硬门禁</button>
        </div>
        <span class="mono" style="font-size:12px;color:var(--text-secondary)">
          已闭合 {{ ledgerStats?.closedCount || 0 }} / {{ ledgerStats?.totalCells || 0 }}
        </span>
      </div>

      <div class="glass-card" style="overflow-x:auto">
        <table class="data-table">
          <thead>
            <tr><th>格编号</th><th>接口路径</th><th>漏洞类</th><th>参数类型</th><th>状态</th><th>编码覆盖</th><th>结果</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="c in ledgerCells.slice(0, 60)" :key="c.cellId">
              <td class="mono">{{ c.cellId }}</td>
              <td class="mono" style="color:var(--accent-cyan)">{{ c.endpoint }}</td>
              <td class="mono">{{ c.vulnClass }}</td>
              <td>{{ c.paramType }}</td>
              <td><span class="pill" :class="c.status === 'CLOSED' ? 'pill-emerald' : 'pill-amber'">{{ ledgerStatusZh(c.status) }}</span></td>
              <td class="mono">{{ c.encodingsTested }}/{{ c.encodingsRequired }}</td>
              <td>{{ ledgerResultZh(c.result) }}</td>
              <td>
                <div style="display:flex;gap:5px" v-if="c.status === 'OPEN'">
                  <button class="btn btn-sm btn-emerald" @click="closingCell = { cell: c, result: 'NO-RESULT' }">无果闭合</button>
                  <button class="btn btn-sm btn-danger" @click="closingCell = { cell: c, result: 'CONFIRMED' }">确认命中</button>
                </div>
              </td>
            </tr>
            <tr v-if="ledgerCells.length === 0">
              <td colspan="8" style="text-align:center;color:var(--text-muted);padding:24px">暂无账本格，请按本次真实授权范围输入端点和分类后生成待测计划</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <!-- ==================== TAB 6: Shared Workspace Files ==================== -->
    <template v-else-if="activeTab === 'files'">
      <div class="glass-card files-split">
        <div class="file-tree">
          <div style="font-size:12px;font-weight:600;color:var(--text-secondary);padding:6px 8px;border-bottom:1px solid var(--border-subtle);margin-bottom:6px">
            工作区文件目录（{{ workspaceFiles.length }}）
          </div>
          <div
            v-for="f in workspaceFiles"
            :key="f.path"
            class="file-node mono"
            :class="{ active: selectedFilePath === f.path }"
            @click="openFile(f.path)"
          >
            {{ f.path }}
          </div>
        </div>
        <div class="file-viewer">
          <div class="glass-card-header">
            <span class="mono" style="font-size:12.5px;font-weight:600">{{ selectedFilePath || '请选择左侧文件' }}</span>
            <button class="btn btn-sm" @click="copyFileContent"><Copy :size="12" /> 复制全文</button>
          </div>
          <pre class="code-view mono">{{ selectedFileContent }}</pre>
        </div>
      </div>
    </template>

    <LedgerGenerateModal v-if="showLedgerGenerate" :run-id="runId" @close="showLedgerGenerate = false" @generated="onLedgerGenerated" />
    <LedgerClosureModal v-if="closingCell" :run-id="runId" :cell="closingCell.cell" :result="closingCell.result" @close="closingCell = null" @closed="onLedgerClosed" />
    <QuickFindingModal
      v-if="showQuickFinding"
      :default-run-id="runId"
      :default-agent-id="quickFindingAgentId"
      @close="showQuickFinding = false"
      @created="loadAll"
    />
    <FindingDetailDrawer v-if="activeFinding" :finding="activeFinding" @close="activeFinding = null" @updated="loadAll" />
  </div>

  <div v-else class="glass-card" style="padding:40px;text-align:center;color:var(--text-muted)">
    {{ loading ? '正在加载任务详情工作台...' : '未找到该测试任务' }}
  </div>
</template>

<style scoped>
.detail-page { display: flex; flex-direction: column; gap: 14px; }
.detail-header { padding: 14px 16px 0; display: flex; flex-direction: column; gap: 10px; }
.dh-top { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.dh-title { margin: 0; font-size: 16px; font-weight: 700; color: var(--text-primary); }
.dh-meta { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; font-size: 12px; color: var(--text-secondary); }

.runtime-drawer { padding: 12px 14px; border-radius: 9px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.rt-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.rt-proxy-row { display: flex; gap: 8px; align-items: center; margin-top: 8px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 11.5px; color: var(--text-secondary); }

.ws-tabs { display: flex; gap: 4px; border-top: 1px solid var(--border-subtle); padding-top: 8px; overflow-x: auto; }
.ws-tab { display: inline-flex; align-items: center; gap: 6px; padding: 8px 13px; background: transparent; border: none; border-bottom: 2px solid transparent; color: var(--text-secondary); font-size: 12.5px; font-weight: 600; cursor: pointer; white-space: nowrap; }
.ws-tab:hover { color: var(--text-primary); }
.ws-tab.active { color: var(--accent-cyan); border-bottom-color: var(--accent-brand); }

.notice-bar { padding: 9px 13px; border-radius: 9px; background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.3); color: var(--accent-emerald); font-size: 12.5px; }
.notice-bar.err { background: rgba(239, 68, 68, 0.12); border-color: rgba(239, 68, 68, 0.35); color: var(--sev-critical); }

.kpi-6 { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; }
.k-box { padding: 12px 14px; }
.k-label { font-size: 11.5px; color: var(--text-secondary); }
.k-val { font-size: 21px; font-weight: 800; margin-top: 4px; color: var(--text-primary); }
.k-sub { font-size: 11px; color: var(--text-muted); margin-top: 3px; }

.phase-stepper-12 { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 6px; }
.phase-node { display: flex; align-items: center; gap: 7px; padding: 7px 9px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.phase-node.done { border-color: rgba(16, 185, 129, 0.35); }
.phase-node.active { border-color: var(--accent-brand); background: rgba(14, 165, 233, 0.12); }
.pn-dot { width: 20px; height: 20px; flex-shrink: 0; border-radius: 50%; background: var(--bg-muted); color: var(--text-secondary); font-size: 10.5px; font-weight: 700; display: flex; align-items: center; justify-content: center; }
.phase-node.done .pn-dot { background: #10b981; color: #fff; }
.phase-node.active .pn-dot { background: var(--accent-brand); color: #fff; }
.pn-label { font-size: 11px; color: var(--text-secondary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.phase-node.active .pn-label { color: var(--text-primary); font-weight: 600; }

.overview-split { display: grid; grid-template-columns: 1.35fr 1fr; gap: 14px; }
.log-pre { margin: 0; padding: 14px; max-height: 360px; overflow: auto; font-size: 12px; line-height: 1.55; color: var(--accent-emerald); white-space: pre-wrap; }

.contract-drawer { padding: 12px 16px; border-bottom: 1px solid var(--border-subtle); background: var(--bg-elevated); }
.cd-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.cd-col { background: var(--bg-surface); border: 1px solid var(--border-subtle); border-radius: 8px; padding: 10px 12px; }
.cd-h { font-size: 11.5px; font-weight: 700; color: var(--text-secondary); margin-bottom: 6px; }
.cd-item { font-size: 11.5px; color: var(--text-primary); padding: 2px 0; line-height: 1.45; }
.link-btn { border: none; background: transparent; padding: 0; color: var(--accent-cyan); font-weight: 600; font-size: 12.5px; cursor: pointer; text-align: left; }
.link-btn:hover { text-decoration: underline; }

.cp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.cp-card { padding: 14px 16px; display: flex; flex-direction: column; gap: 7px; }
.cp-card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 12.5px; font-weight: 700; color: var(--text-primary); padding-bottom: 6px; border-bottom: 1px solid var(--border-subtle); }
.cp-kv { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 12px; color: var(--text-secondary); }
.cp-kv b { color: var(--text-primary); font-weight: 600; }
.cp-hash { font-size: 11px; color: var(--accent-cyan); }
.tool-row { display: flex; align-items: center; gap: 6px; padding: 6px 8px; border-radius: 7px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); font-size: 11.5px; margin-top: 2px; flex-wrap: wrap; }

.recon-cap-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; }
.recon-cap-item { padding: 9px 11px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.cp-two-col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.tp-ready-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; }
.tp-ready-item { padding: 8px 10px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.budget-form-row { display: flex; gap: 7px; align-items: center; flex-wrap: wrap; }
.mini-num { display: inline-flex; align-items: center; gap: 4px; font-size: 11.5px; color: var(--text-secondary); }
.inline-subform { display: flex; flex-direction: column; gap: 7px; padding: 10px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.gov-item { padding: 8px 10px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.ev-row { padding: 6px 9px; border-radius: 7px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }

.files-split { display: grid; grid-template-columns: 260px 1fr; min-height: 480px; overflow: hidden; }
.file-tree { border-right: 1px solid var(--border-subtle); padding: 10px; overflow-y: auto; max-height: 580px; background: var(--bg-elevated); }
.file-node { padding: 7px 9px; border-radius: 6px; font-size: 12px; color: var(--text-secondary); cursor: pointer; word-break: break-all; margin-bottom: 2px; }
.file-node:hover, .file-node.active { background: var(--bg-hover); color: var(--accent-cyan); font-weight: 600; }
.file-viewer { display: flex; flex-direction: column; min-width: 0; }
.code-view { margin: 0; padding: 14px 16px; font-size: 12px; line-height: 1.58; color: var(--text-primary); overflow: auto; max-height: 530px; white-space: pre-wrap; }
.nowrap-cell { white-space: nowrap; }
.out-file-cell { max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 11.5px; color: var(--text-muted); }
.agent-actions-row { display: inline-flex; gap: 5px; flex-wrap: nowrap; align-items: center; }
.agent-actions-row .btn { white-space: nowrap; }

.stop-confirm-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 9px 12px;
  border-radius: 9px;
  background: rgba(244, 63, 94, 0.11);
  border: 1px solid rgba(244, 63, 94, 0.38);
}

.lifecycle-banner {
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.5;
}
.lifecycle-banner.amber {
  background: rgba(245, 158, 11, 0.12);
  border: 1px solid rgba(245, 158, 11, 0.38);
  color: #fbbf24;
}
.lifecycle-banner.red {
  background: rgba(244, 63, 94, 0.12);
  border: 1px solid rgba(244, 63, 94, 0.38);
  color: #fb7185;
}
html[data-theme='light'] .lifecycle-banner.amber { color: #b45309; }
html[data-theme='light'] .lifecycle-banner.red { color: #be123c; }

.objective-card {
  padding: 13px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  border-color: rgba(16, 185, 129, 0.36);
}
.obj-top { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.obj-goal-row { display: flex; justify-content: space-between; align-items: center; gap: 16px; flex-wrap: wrap; }
.obj-progress-track { height: 7px; border-radius: 999px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); overflow: hidden; }
.obj-progress-fill { height: 100%; background: linear-gradient(90deg, #0ea5e9, #10b981); border-radius: 999px; transition: width 0.25s ease; }
.obj-editor-box { padding: 10px 12px; border-radius: 9px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); display: flex; flex-direction: column; gap: 8px; }
.obj-history-list { display: flex; flex-direction: column; gap: 7px; max-height: 220px; overflow-y: auto; padding-top: 6px; border-top: 1px solid var(--border-subtle); }
.obj-hist-item { padding: 8px 10px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }

@media (max-width: 1200px) {
  .kpi-6 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .phase-stepper-12 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .cp-grid, .cp-two-col, .cd-grid, .overview-split, .files-split, .rt-grid { grid-template-columns: 1fr; }
  .recon-cap-grid, .tp-ready-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
