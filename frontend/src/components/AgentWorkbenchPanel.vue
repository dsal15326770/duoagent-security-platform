<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  CheckCircle,
  Clock,
  Cpu,
  FileCode2,
  GitBranch,
  Lock,
  Pause,
  Play,
  PlusCircle,
  RotateCcw,
  Save,
  Search,
  Send,
  SlidersHorizontal,
  Sparkles,
  Square,
  Terminal,
  Unlock,
  Wrench,
  XCircle
} from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type { AgentSpec, AgentTaskExecution, AgentTraceEntry, AssessmentRun } from '@/types'
import ModelContinuityPanel from '@/components/ModelContinuityPanel.vue'
import {
  agentNameZh,
  agentStatusZh,
  envConstraintZh,
  handoffEdgeZh,
  phaseZh,
  priorityZh,
  teamZh,
  toolchainProfileZh
} from '@/utils/zhMap'

const props = defineProps<{
  run: AssessmentRun
  agents: AgentTaskExecution[]
  agentSpecsMap: Record<number, AgentSpec>
  initialAgentId?: number | null
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'notice', msg: string): void
  (e: 'open-finding', agentId: number): void
}>()

const store = usePlatformStore()

type FilterBucket =
  | 'ALL'
  | 'ACTIVATED'
  | 'RUNNING'
  | 'PAUSED'
  | 'STOPPED'
  | 'READY'
  | 'COMPLETED'
  | 'CUSTOM'
  | 'SKIPPED'
  | 'LOCKED'

const bucket = ref<FilterBucket>('ALL')
const teamFilter = ref('ALL')
const search = ref('')
const selectedAgentId = ref<number>(props.initialAgentId || 1)
const checkedIds = ref<number[]>([])
const detailTab = ref<'directive' | 'continuity' | 'trace' | 'contract'>('directive')
const busy = ref(false)
const batchDirective = ref('')
const stopReasonInput = ref('')
const showStopPrompt = ref(false)
const showUnlockConfirm = ref(false)

// Editable directive form for currently selected agent
const editForm = ref({
  customTaskPrompt: '',
  customTargetScope: '',
  assignedModelConfigId: 0 as number,
  priority: 'NORMAL' as 'HIGH' | 'NORMAL' | 'LOW',
  bypassDependencies: false,
  activated: true
})

const sortedAllAgents = computed(() => [...props.agents].sort((a, b) => a.agentId - b.agentId))
const selectedIncludesReconstructionNode = computed(() => checkedIds.value.some((id) => id === 900 || id === 901))
const isReconstructionNode = (agentId: number) => agentId === 900 || agentId === 901

const counts = computed(() => {
  const all = sortedAllAgents.value
  return {
    all: all.length,
    activated: all.filter((a) => a.activated).length,
    running: all.filter((a) => a.status === 'RUNNING').length,
    paused: all.filter((a) => a.status === 'PAUSED').length,
    stopped: all.filter((a) => a.status === 'STOPPED').length,
    ready: all.filter((a) => a.status === 'READY').length,
    completed: all.filter((a) => a.status === 'COMPLETED').length,
    custom: all.filter((a) => !!(a.customTaskPrompt && a.customTaskPrompt.trim())).length,
    skipped: all.filter((a) => !a.activated && !a.safetyLocked).length,
    locked: all.filter((a) => a.safetyLocked).length
  }
})

const teams = computed(() => {
  const set = new Set<string>()
  for (const a of sortedAllAgents.value) set.add(a.team)
  return Array.from(set)
})

const filteredAgents = computed(() => {
  const q = search.value.trim().toLowerCase()
  return sortedAllAgents.value.filter((a) => {
    if (bucket.value === 'ACTIVATED' && !a.activated) return false
    if (bucket.value === 'RUNNING' && a.status !== 'RUNNING') return false
    if (bucket.value === 'PAUSED' && a.status !== 'PAUSED') return false
    if (bucket.value === 'STOPPED' && a.status !== 'STOPPED') return false
    if (bucket.value === 'READY' && a.status !== 'READY') return false
    if (bucket.value === 'COMPLETED' && a.status !== 'COMPLETED') return false
    if (bucket.value === 'CUSTOM' && !(a.customTaskPrompt && a.customTaskPrompt.trim())) return false
    if (bucket.value === 'SKIPPED' && (a.activated || a.safetyLocked)) return false
    if (bucket.value === 'LOCKED' && !a.safetyLocked) return false
    if (teamFilter.value !== 'ALL' && a.team !== teamFilter.value) return false
    if (!q) return true
    const spec = props.agentSpecsMap[a.agentId]
    const hay = `#${a.agentId} ${agentNameZh(a.agentId, a.agentCode)} ${a.agentCode} ${teamZh(a.team)} ${phaseZh(a.phase)} ${a.role || ''} ${a.customTaskPrompt || ''} ${a.customTargetScope || ''} ${toolchainProfileZh(spec?.toolchainProfile)}`.toLowerCase()
    return hay.includes(q)
  })
})

const selectedAgent = computed<AgentTaskExecution | null>(() => {
  return sortedAllAgents.value.find((a) => a.agentId === selectedAgentId.value) || sortedAllAgents.value[0] || null
})

const selectedSpec = computed<AgentSpec | null>(() => {
  if (!selectedAgent.value) return null
  return props.agentSpecsMap[selectedAgent.value.agentId] || null
})

const selectedToolchain = computed(() => {
  if (!selectedAgent.value) return null
  return store.getToolchainForAgent(selectedAgent.value.agentId, selectedSpec.value?.toolchainProfile)
})

const selectedMatchedMcps = computed(() => {
  if (!selectedAgent.value) return []
  return store.getMatchedMcpsForAgent(selectedAgent.value.agentId)
})

function briefToolsForAgent(agentId: number): string[] {
  const spec = props.agentSpecsMap[agentId]
  const tc = store.getToolchainForAgent(agentId, spec?.toolchainProfile)
  return tc?.candidateTools || []
}

const parsedTrace = computed<AgentTraceEntry[]>(() => {
  const raw = selectedAgent.value?.executionTraceJson
  if (!raw) return []
  try {
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? [...arr].reverse() : []
  } catch {
    return []
  }
})

const enabledModels = computed(() => store.models.filter((m) => m.enabled))

function syncEditForm(agent: AgentTaskExecution | null) {
  if (!agent) return
  editForm.value = {
    customTaskPrompt: agent.customTaskPrompt || '',
    customTargetScope: agent.customTargetScope || props.run.targetUrl || '',
    assignedModelConfigId: agent.assignedModelConfigId || 0,
    priority: (agent.priority as any) || 'NORMAL',
    bypassDependencies: Boolean(agent.bypassDependencies),
    activated: Boolean(agent.activated)
  }
  showStopPrompt.value = false
  showUnlockConfirm.value = false
  stopReasonInput.value = ''
}

watch(
  () => [selectedAgent.value?.agentId, selectedAgent.value?.updatedAt],
  () => {
    syncEditForm(selectedAgent.value)
  },
  { immediate: true }
)

watch(
  () => props.initialAgentId,
  (val) => {
    if (val && props.agents.some((agent) => agent.agentId === val)) {
      selectedAgentId.value = val
    }
  }
)

function selectAgent(id: number) {
  selectedAgentId.value = id
}

function toggleCheck(id: number) {
  const set = new Set(checkedIds.value)
  if (set.has(id)) set.delete(id)
  else set.add(id)
  checkedIds.value = Array.from(set).sort((a, b) => a - b)
}

function selectAllFiltered() {
  checkedIds.value = filteredAgents.value.map((a) => a.agentId)
}

function clearChecked() {
  checkedIds.value = []
}

function quickPresetsForAgent(agent: AgentTaskExecution): { label: string; prompt: string; scope?: string }[] {
  const hostUrl = props.run.targetUrl?.trim()
  if (!hostUrl) return []
  const id = agent.agentId
  if (id === 1) {
    return [
      { label: '重算范围与预算检查', prompt: '核对当前 scope.json 授权边界、时间窗与 25 维预算，输出调度建议。' },
      { label: '汇总当前已检出风险', prompt: '读取所有已完成智能体的结构化发现，梳理下一步重点人工验证清单。' }
    ]
  }
  if (id === 2) {
    return [
      { label: '被动资产与子域测绘', prompt: '仅执行被动资产发现、DNS 归属画像与 HTTP/TLS 边缘架构识别，更新 recon-coverage.json。', scope: hostUrl },
      { label: 'API 契约与认证面测绘', prompt: '重点测绘 OpenAPI/GraphQL 端点、多角色认证上下文与核心业务状态机。', scope: `${hostUrl}/api` }
    ]
  }
  if (id >= 3 && id <= 18) {
    return [
      { label: '核心 API 接口定向深度核查', prompt: `仅针对 ${hostUrl}/api 核心接口，按本智能体（#${id} ${agentNameZh(id, agent.agentCode)}）职责执行非破坏性安全核查并记录证据路径。`, scope: `${hostUrl}/api` },
      { label: '高危漏洞修复回归验证', prompt: `对历史高危安全问题执行回归复测，核实修复补丁完整性并输出结构化结论。`, scope: hostUrl },
      { label: '仅审计关键认证与交易路径', prompt: `聚焦登录、会话签发与订单/资金状态流转路径，跳过静态资源页面，避免额外请求开销。`, scope: `${hostUrl}/api/auth` }
    ]
  }
  if (id >= 25 && id <= 39) {
    return [
      { label: '配置与权限最小化审计', prompt: `依据 ${agentNameZh(id, agent.agentCode)} 规范执行只读配置与权限边界核查，产出结构化索引与修复建议。`, scope: hostUrl },
      { label: '接口/协议暴露面专项复核', prompt: `针对授权范围内的关键服务端点执行专项暴露面检查，严禁越界或破坏性写入。`, scope: hostUrl }
    ]
  }
  if (id >= 41 && id <= 64) {
    return [
      { label: '只读事实层核查与基线盘点', prompt: `在已获书面专项授权与隔离环境下，对 ${agentNameZh(id, agent.agentCode)} 职责域执行只读基线与路径核查，严禁留存明文凭据。`, scope: hostUrl },
      { label: '变更影响与回滚就绪核验', prompt: `梳理潜在变更点并验证一对一目标回滚与遥测保留条件，输出审计记录。`, scope: hostUrl }
    ]
  }
  return [
    { label: '按默认专项任务定向执行', prompt: `围绕目标 ${hostUrl} 执行「${agentNameZh(id, agent.agentCode)}」专项分析任务，输出完整结构化证据。`, scope: hostUrl },
    { label: '快速抽样核验并汇总结论', prompt: `针对已确认的重点目标执行快速抽样复核，优先标注高风险项与整改建议。`, scope: hostUrl }
  ]
}

function applyQuickPreset(p: { label: string; prompt: string; scope?: string }) {
  editForm.value.customTaskPrompt = p.prompt
  if (p.scope) editForm.value.customTargetScope = p.scope
  editForm.value.bypassDependencies = true
}

function statusPillClass(status: string) {
  switch (status) {
    case 'COMPLETED': return 'pill-emerald'
    case 'RUNNING': return 'pill-cyan'
    case 'PAUSED': return 'pill-amber'
    case 'STOPPED': return 'pill-red'
    case 'READY': return 'pill-amber'
    case 'REJECTED': return 'pill-red'
    case 'BLOCKED_SAFETY': return 'pill-purple'
    default: return 'pill-slate'
  }
}

function statusDotColor(status: string) {
  switch (status) {
    case 'COMPLETED': return '#10b981'
    case 'RUNNING': return '#06b6d4'
    case 'PAUSED': return '#f59e0b'
    case 'STOPPED': return '#f43f5e'
    case 'READY': return '#fbbf24'
    case 'REJECTED': return '#ef4444'
    case 'BLOCKED_SAFETY': return '#a855f7'
    default: return '#64748b'
  }
}

async function saveDirectiveOnly() {
  if (!selectedAgent.value) return
  busy.value = true
  try {
    await api.updateAgentTaskConfig(props.run.id, selectedAgent.value.agentId, {
      customTaskPrompt: editForm.value.customTaskPrompt,
      customTargetScope: editForm.value.customTargetScope,
      assignedModelConfigId: editForm.value.assignedModelConfigId,
      priority: editForm.value.priority,
      bypassDependencies: isReconstructionNode(selectedAgent.value.agentId) ? false : editForm.value.bypassDependencies,
      activated: selectedAgent.value.safetyLocked ? undefined : editForm.value.activated
    })
    emit('notice', `已保存智能体 #${selectedAgent.value.agentId}（${agentNameZh(selectedAgent.value.agentId, selectedAgent.value.agentCode)}）的专属任务配置，并同步 agent-directives.json`)
    emit('refresh')
  } catch (e: any) {
    emit('notice', '保存任务配置失败：' + (e?.response?.data?.error || e.message))
  } finally {
    busy.value = false
  }
}

async function saveAndDispatchSelected() {
  if (!selectedAgent.value) return
  busy.value = true
  try {
    const ag = selectedAgent.value
    await api.executeAgentAction(props.run.id, ag.agentId, {
      action: 'DISPATCH',
      customTaskPrompt: editForm.value.customTaskPrompt,
      customTargetScope: editForm.value.customTargetScope,
      assignedModelConfigId: editForm.value.assignedModelConfigId,
      priority: editForm.value.priority,
      bypassDependencies: isReconstructionNode(ag.agentId) ? false : true
    })
    emit('notice', `已按自定义任务指令单独启动智能体 #${ag.agentId}（${agentNameZh(ag.agentId, ag.agentCode)}），可随时暂停或停止`)
    emit('refresh')
  } catch (e: any) {
    emit('notice', e?.response?.data?.error || e.message)
  } finally {
    busy.value = false
  }
}

async function runSingleAction(
  agent: AgentTaskExecution,
  action: 'DISPATCH' | 'PAUSE' | 'RESUME' | 'STOP' | 'COMPLETE' | 'REJECT' | 'SKIP' | 'RESET' | 'TOGGLE_ACTIVATE' | 'UNLOCK_SAFETY',
  extra: Record<string, unknown> = {}
) {
  busy.value = true
  try {
    await api.executeAgentAction(props.run.id, agent.agentId, {
      action,
      ...extra
    })
    const labelMap: Record<string, string> = {
      DISPATCH: '单独启动执行',
      PAUSE: '已暂停挂起',
      RESUME: '已恢复执行',
      STOP: '已手动停止',
      COMPLETE: '已标记完成',
      REJECT: '已打回补测',
      SKIP: '已停用跳过',
      RESET: '已重置待命',
      TOGGLE_ACTIVATE: agent.activated ? '已停用' : '已激活',
      UNLOCK_SAFETY: '已解锁专项安全门禁并就绪'
    }
    showStopPrompt.value = false
    showUnlockConfirm.value = false
    stopReasonInput.value = ''
    emit('notice', `智能体 #${agent.agentId}（${agentNameZh(agent.agentId, agent.agentCode)}）：${labelMap[action] || action}`)
    emit('refresh')
  } catch (e: any) {
    emit('notice', e?.response?.data?.error || e.message)
  } finally {
    busy.value = false
  }
}

async function runBatch(action: 'ACTIVATE' | 'DEACTIVATE' | 'DISPATCH' | 'PAUSE' | 'RESUME' | 'STOP' | 'RESET' | 'UNLOCK_SAFETY') {
  if (checkedIds.value.length === 0) return
  busy.value = true
  try {
    const res = await api.batchAgentAction(props.run.id, {
      agentIds: checkedIds.value,
      action,
      customTaskPrompt: batchDirective.value.trim() || undefined,
      bypassDependencies: action === 'DISPATCH' ? !selectedIncludesReconstructionNode.value : undefined,
      reason: `批量操作 ${action}（共 ${checkedIds.value.length} 个智能体）`
    })
    const skipHint = res.skipped?.length ? `，另有 ${res.skipped.length} 个被门禁跳过` : ''
    emit('notice', `批量「${action}」已完成：影响 ${res.affectedCount} 个智能体${skipHint}`)
    if (action !== 'ACTIVATE' && action !== 'UNLOCK_SAFETY') {
      batchDirective.value = ''
    }
    emit('refresh')
  } catch (e: any) {
    emit('notice', '批量操作失败：' + (e?.response?.data?.error || e.message))
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="workbench-wrap">
    <!-- Top Filter & Batch Control Bar (ARTEX Console Style) -->
    <div class="glass-card wb-topbar">
      <div class="wb-filter-pills">
        <button class="f-pill" :class="{ active: bucket === 'ALL' }" @click="bucket = 'ALL'">
          全部任务节点 <span class="mono">{{ counts.all }}</span>
        </button>
        <button class="f-pill" :class="{ active: bucket === 'ACTIVATED' }" @click="bucket = 'ACTIVATED'">
          已激活 <span class="mono">{{ counts.activated }}</span>
        </button>
        <button class="f-pill cyan" :class="{ active: bucket === 'RUNNING' }" @click="bucket = 'RUNNING'">
          执行中 <span class="mono">{{ counts.running }}</span>
        </button>
        <button class="f-pill amber" :class="{ active: bucket === 'PAUSED' }" @click="bucket = 'PAUSED'">
          已暂停 <span class="mono">{{ counts.paused }}</span>
        </button>
        <button class="f-pill red" :class="{ active: bucket === 'STOPPED' }" @click="bucket = 'STOPPED'">
          已停止 <span class="mono">{{ counts.stopped }}</span>
        </button>
        <button class="f-pill" :class="{ active: bucket === 'READY' }" @click="bucket = 'READY'">
          就绪 <span class="mono">{{ counts.ready }}</span>
        </button>
        <button class="f-pill emerald" :class="{ active: bucket === 'COMPLETED' }" @click="bucket = 'COMPLETED'">
          已完成 <span class="mono">{{ counts.completed }}</span>
        </button>
        <button class="f-pill" :class="{ active: bucket === 'CUSTOM' }" @click="bucket = 'CUSTOM'">
          已设指令 <span class="mono">{{ counts.custom }}</span>
        </button>
        <button class="f-pill" :class="{ active: bucket === 'SKIPPED' }" @click="bucket = 'SKIPPED'">
          未激活 <span class="mono">{{ counts.skipped }}</span>
        </button>
        <button class="f-pill purple" :class="{ active: bucket === 'LOCKED' }" @click="bucket = 'LOCKED'">
          门禁锁定 <span class="mono">{{ counts.locked }}</span>
        </button>
      </div>

      <div class="wb-search-row">
        <div class="search-input-wrap">
          <Search :size="13" style="color:var(--text-muted);flex-shrink:0" />
          <input
            v-model="search"
            class="search-raw"
            placeholder="按编号、中文名称、职责、工具画像或自定义任务搜索..."
          />
        </div>
        <select class="select" v-model="teamFilter" style="min-width:168px">
          <option value="ALL">全部专业团队（17 组）</option>
          <option v-for="t in teams" :key="t" :value="t">{{ teamZh(t) }}</option>
        </select>
        <span class="pill pill-slate mono">当前显示 {{ filteredAgents.length }} / {{ counts.all }}</span>
      </div>

      <!-- Batch Control Strip when any agent checkboxes are ticked -->
      <div v-if="checkedIds.length > 0" class="wb-batch-bar">
        <span class="pill pill-cyan mono">已勾选 {{ checkedIds.length }} 个智能体</span>
        <input
          class="input"
          v-model="batchDirective"
          placeholder="可选：为所选智能体统一附加一条共享任务指令..."
          style="flex:1;min-width:210px;padding:5px 10px"
        />
        <button class="btn btn-sm btn-primary" :disabled="busy" @click="runBatch('DISPATCH')"><Play :size="12" /> 批量启动</button>
        <button class="btn btn-sm btn-amber" :disabled="busy" @click="runBatch('PAUSE')"><Pause :size="12" /> 批量暂停</button>
        <button class="btn btn-sm btn-emerald" :disabled="busy" @click="runBatch('RESUME')"><Play :size="12" /> 批量恢复</button>
        <button class="btn btn-sm btn-danger" :disabled="busy" @click="runBatch('STOP')"><Square :size="12" /> 批量停止</button>
        <button class="btn btn-sm" :disabled="busy" @click="runBatch('ACTIVATE')">批量激活</button>
        <button class="btn btn-sm" :disabled="busy || selectedIncludesReconstructionNode" :title="selectedIncludesReconstructionNode ? '复刻系统节点不能停用绕过验收' : ''" @click="runBatch('DEACTIVATE')">批量停用</button>
        <button class="btn btn-sm" @click="clearChecked">清空勾选</button>
      </div>
    </div>

    <!-- ARTEX Master-Detail Split Pane -->
    <div class="wb-split">
      <!-- LEFT PANE: Full #1 ~ #65 Agent Roster -->
      <div class="glass-card wb-roster">
        <div class="roster-head">
          <div style="display:flex;align-items:center;gap:6px">
            <strong style="font-size:12.5px">任务智能体清单（内置 #1~#65、自定义及复刻系统节点）</strong>
          </div>
          <div style="display:flex;gap:6px">
            <button class="link-mini" @click="selectAllFiltered">全选当前</button>
            <button v-if="checkedIds.length > 0" class="link-mini" @click="clearChecked">取消全选</button>
          </div>
        </div>

        <div class="roster-list">
          <div
            v-for="ag in filteredAgents"
            :key="ag.agentId"
            class="roster-item"
            :class="{ selected: selectedAgent?.agentId === ag.agentId, running: ag.status === 'RUNNING', paused: ag.status === 'PAUSED' }"
            @click="selectAgent(ag.agentId)"
          >
            <input
              type="checkbox"
              :checked="checkedIds.includes(ag.agentId)"
              @click.stop="toggleCheck(ag.agentId)"
              title="勾选参与批量操作"
            />
            <span class="dot-status" :style="{ background: statusDotColor(ag.status) }"></span>
            <div class="ri-main">
              <div class="ri-top">
                <span class="mono ri-id">#{{ ag.agentId }}</span>
                <span class="ri-name">{{ agentNameZh(ag.agentId, ag.agentCode) }}</span>
                <span v-if="isReconstructionNode(ag.agentId)" class="mini-tag cyan" title="由环境复刻流程自动加入，不能跳过阶段验收">系统复刻</span>
                <span v-if="ag.customTaskPrompt" class="mini-tag cyan" title="已配置专属任务指令">定向</span>
                <Lock v-if="ag.safetyLocked" :size="11" color="#c084fc" title="专项安全门禁锁定" />
              </div>
              <div class="ri-sub">
                <span>{{ teamZh(ag.team) }}</span>
                <span>·</span>
                <span class="mono">{{ phaseZh(ag.phase) }}</span>
              </div>
              <div v-if="briefToolsForAgent(ag.agentId).length" class="ri-tools mono" :title="'所需工具：' + briefToolsForAgent(ag.agentId).join(', ')">
                <Wrench :size="10" style="flex-shrink:0" />
                <span class="truncate">{{ briefToolsForAgent(ag.agentId).slice(0, 3).join(' · ') }}<template v-if="briefToolsForAgent(ag.agentId).length > 3"> +{{ briefToolsForAgent(ag.agentId).length - 3 }}</template></span>
              </div>
            </div>
            <div class="ri-right" @click.stop>
              <span class="pill" :class="statusPillClass(ag.status)" style="font-size:10px;padding:1px 6px">
                {{ agentStatusZh(ag.status) }}
              </span>
              <button
                v-if="!ag.safetyLocked && ag.status !== 'RUNNING'"
                class="icon-mini play"
                title="立即单独启动此智能体"
                :disabled="busy"
                @click="runSingleAction(ag, ag.status === 'PAUSED' || ag.status === 'STOPPED' ? 'RESUME' : 'DISPATCH')"
              >
                <Play :size="11" />
              </button>
              <button
                v-if="ag.status === 'RUNNING'"
                class="icon-mini pause"
                title="暂停此智能体"
                :disabled="busy"
                @click="runSingleAction(ag, 'PAUSE')"
              >
                <Pause :size="11" />
              </button>
              <button
                v-if="ag.status === 'RUNNING' || ag.status === 'PAUSED'"
                class="icon-mini stop"
                title="停止此智能体"
                :disabled="busy"
                @click="runSingleAction(ag, 'STOP')"
              >
                <Square :size="11" />
              </button>
            </div>
          </div>

          <div v-if="filteredAgents.length === 0" class="roster-empty">
            当前筛选条件下无匹配智能体，可点击上方「全部任务节点」查看完整列表。
          </div>
        </div>
      </div>

      <!-- RIGHT PANE: Selected Agent Task Directive & Lifecycle Console -->
      <div class="glass-card wb-inspector" v-if="selectedAgent">
        <!-- Agent Header + Granular Lifecycle Controls -->
        <div class="insp-head">
          <div class="insp-title-row">
            <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">
              <span class="pill pill-cyan mono" style="font-size:12px">#{{ selectedAgent.agentId }}</span>
              <h3 class="insp-name">{{ agentNameZh(selectedAgent.agentId, selectedAgent.agentCode) }}</h3>
              <span v-if="isReconstructionNode(selectedAgent.agentId)" class="pill pill-amber">系统复刻节点 · 受证据门禁保护</span>
              <span class="pill" :class="statusPillClass(selectedAgent.status)">
                <span v-if="selectedAgent.status === 'RUNNING'" class="pulse-dot cyan"></span>
                <span v-else-if="selectedAgent.status === 'PAUSED'" class="pulse-dot amber"></span>
                {{ agentStatusZh(selectedAgent.status) }}
              </span>
              <span v-if="selectedAgent.bypassDependencies" class="pill pill-cyan">独立执行模式</span>
              <span v-if="selectedAgent.priority && selectedAgent.priority !== 'NORMAL'" class="pill pill-amber">
                {{ priorityZh(selectedAgent.priority) }}
              </span>
            </div>
            <div class="mono" style="font-size:11px;color:var(--text-muted)">
              尝试 {{ selectedAgent.attemptCount || 0 }} 次 · 发现 {{ selectedAgent.findingsCount || 0 }} 项 · 耗时 {{ selectedAgent.durationSeconds || 0 }}s
            </div>
          </div>

          <div class="insp-meta-line">
            <span class="pill pill-slate">{{ teamZh(selectedAgent.team) }}</span>
            <span class="pill pill-slate">{{ phaseZh(selectedAgent.phase) }}</span>
            <span v-if="selectedSpec?.toolchainProfile" class="pill pill-slate">
              工具画像：{{ toolchainProfileZh(selectedSpec.toolchainProfile) }}
            </span>
            <span v-if="selectedAgent.assignedModelName" class="pill pill-cyan">
              专属模型：{{ selectedAgent.assignedModelName }}
            </span>
            <span v-else class="pill pill-slate">沿用批次主模型</span>
          </div>

          <div class="insp-role-desc">{{ selectedAgent.role }}</div>

          <!-- Per-Agent Required Tools & Matched MCP Servers -->
          <div class="agent-tools-card" v-if="selectedToolchain || selectedMatchedMcps.length">
            <div class="atc-head">
              <span class="atc-title"><Wrench :size="13" /> 所需工具与 MCP 工具服务说明</span>
              <router-link to="/settings?tab=mcp" class="atc-link">配置 MCP 工具服务 →</router-link>
            </div>
            <div v-if="selectedToolchain?.candidateTools?.length" class="atc-row">
              <span class="atc-label">推荐/所需工具：</span>
              <div class="atc-chips">
                <span v-for="tool in selectedToolchain.candidateTools" :key="tool" class="tool-chip mono">{{ tool }}</span>
              </div>
            </div>
            <div v-if="selectedToolchain?.requiredCapabilities?.length" class="atc-row">
              <span class="atc-label">依赖能力：</span>
              <div class="atc-chips">
                <span v-for="cap in selectedToolchain.requiredCapabilities" :key="cap" class="pill pill-slate mono" style="font-size:10.5px;padding:1px 6px">{{ cap }}</span>
              </div>
            </div>
            <div class="atc-row">
              <span class="atc-label">已绑定 MCP：</span>
              <div class="atc-chips">
                <span v-for="m in selectedMatchedMcps" :key="m.id" class="pill pill-emerald" style="font-size:10.5px;padding:1px 7px">
                  {{ m.name }}（{{ m.transportType }}）
                </span>
                <span v-if="selectedMatchedMcps.length === 0" style="font-size:11.5px;color:var(--text-muted)">
                  暂未绑定专用 MCP 服务，可前往「设置 → MCP 工具服务」新增并绑定 #{{ selectedAgent.agentId }}
                </span>
              </div>
            </div>
          </div>

          <!-- Instant Single-Agent Lifecycle Controls (ARTEX Control Bar) -->
          <div class="insp-controls">
            <template v-if="selectedAgent.safetyLocked">
              <button class="btn btn-sm btn-amber" :disabled="busy" @click="showUnlockConfirm = !showUnlockConfirm">
                <Unlock :size="13" /> 解锁专项安全门禁（#{{ selectedAgent.agentId }}）
              </button>
              <span style="font-size:11.5px;color:var(--sev-medium)">
                {{ envConstraintZh(selectedAgent.envConstraint) || '需专项书面授权与隔离环境' }}
              </span>
            </template>

            <template v-else>
              <button
                v-if="selectedAgent.status !== 'RUNNING' && selectedAgent.status !== 'PAUSED'"
                class="btn btn-sm btn-primary"
                :disabled="busy"
                @click="saveAndDispatchSelected"
              >
                <Play :size="13" /> 单独启动执行
              </button>
              <button
                v-if="selectedAgent.status === 'RUNNING'"
                class="btn btn-sm btn-amber"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'PAUSE')"
              >
                <Pause :size="13" /> 暂停此智能体
              </button>
              <button
                v-if="selectedAgent.status === 'PAUSED' || selectedAgent.status === 'STOPPED'"
                class="btn btn-sm btn-emerald"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'RESUME')"
              >
                <Play :size="13" /> 恢复执行
              </button>
              <button
                v-if="selectedAgent.status === 'RUNNING' || selectedAgent.status === 'PAUSED'"
                class="btn btn-sm btn-danger"
                :disabled="busy"
                @click="showStopPrompt = !showStopPrompt"
              >
                <Square :size="13" /> 停止此智能体
              </button>
              <button
                v-if="selectedAgent.status === 'RUNNING' || selectedAgent.status === 'READY' || selectedAgent.status === 'PAUSED'"
                class="btn btn-sm btn-emerald"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'COMPLETE')"
              >
                <CheckCircle :size="13" /> {{ isReconstructionNode(selectedAgent.agentId) ? '提交完成并校验证据' : '标记完成' }}
              </button>
              <button
                v-if="selectedAgent.status === 'COMPLETED'"
                class="btn btn-sm btn-danger"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'REJECT', { rejectReason: '复核未通过，退回重新执行' })"
              >
                <XCircle :size="13" /> 复核打回
              </button>
              <button
                v-if="selectedAgent.status === 'STOPPED' || selectedAgent.status === 'COMPLETED' || selectedAgent.status === 'REJECTED' || selectedAgent.status === 'SKIPPED'"
                class="btn btn-sm"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'RESET')"
              >
                <RotateCcw :size="13" /> 重置待命
              </button>
              <button class="btn btn-sm" @click="emit('open-finding', selectedAgent.agentId)">
                <PlusCircle :size="13" /> 录入该节点问题
              </button>
            </template>
          </div>

          <!-- Inline Safety Unlock Confirmation (for #41~#44, #48~#64) -->
          <div v-if="showUnlockConfirm && selectedAgent.safetyLocked" class="confirm-strip amber">
            <div style="font-size:12px;line-height:1.5">
              <b>确认解锁专项门禁（#{{ selectedAgent.agentId }} {{ agentNameZh(selectedAgent.agentId, selectedAgent.agentCode) }}）：</b>
              请确认已持有对应书面授权文件并处于独立隔离/授权测试环境。解锁后该节点可随时单独派发、暂停或停止。
            </div>
            <div style="display:flex;gap:8px;margin-top:8px">
              <button class="btn btn-sm btn-amber" :disabled="busy" @click="runSingleAction(selectedAgent, 'UNLOCK_SAFETY')">
                <Unlock :size="12" /> 确认授权并解锁
              </button>
              <button class="btn btn-sm" @click="showUnlockConfirm = false">取消</button>
            </div>
          </div>

          <!-- Inline Stop Reason Prompt (ARTEX Stop Confirmation Pattern) -->
          <div v-if="showStopPrompt" class="confirm-strip red">
            <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
              <input
                class="input"
                v-model="stopReasonInput"
                placeholder="可选：填写停止原因（如：命中限流 / 调整测试目标 / 手动中止）..."
                style="flex:1;min-width:220px"
              />
              <button
                class="btn btn-sm btn-danger"
                :disabled="busy"
                @click="runSingleAction(selectedAgent, 'STOP', { stopReason: stopReasonInput.trim() || '操作员手动停止此智能体' })"
              >
                <Square :size="12" /> 确认立即停止
              </button>
              <button class="btn btn-sm" @click="showStopPrompt = false">取消</button>
            </div>
          </div>
        </div>

        <!-- Inspector Sub-Tabs -->
        <div class="insp-tabs">
          <button class="it-btn" :class="{ active: detailTab === 'directive' }" @click="detailTab = 'directive'">
            <SlidersHorizontal :size="13" /> 灵活任务指派与模型配置
          </button>
          <button class="it-btn" :class="{ active: detailTab === 'continuity' }" @click="detailTab = 'continuity'">
            <RotateCcw :size="13" /> 大模型断联续跑
          </button>
          <button class="it-btn" :class="{ active: detailTab === 'trace' }" @click="detailTab = 'trace'">
            <Terminal :size="13" /> 实时执行轨迹（{{ parsedTrace.length }}）
          </button>
          <button class="it-btn" :class="{ active: detailTab === 'contract' }" @click="detailTab = 'contract'">
            <GitBranch :size="13" /> 工件契约与上下游移交（{{ selectedSpec?.handoffTo?.length || 0 }}）
          </button>
        </div>

        <ModelContinuityPanel
          v-if="detailTab === 'continuity'"
          :run-id="run.id"
          :agent-id="selectedAgent.agentId"
        />

        <!-- Sub-Tab 1: Flexible Task Assignment -->
        <div v-if="detailTab === 'directive'" class="insp-body">
          <div class="preset-chips">
            <span style="font-size:11.5px;color:var(--text-muted);display:inline-flex;align-items:center;gap:4px">
              <Sparkles :size="12" color="#38bdf8" /> 快捷指令模板：
            </span>
            <button
              v-for="p in quickPresetsForAgent(selectedAgent)"
              :key="p.label"
              type="button"
              class="btn btn-sm"
              @click="applyQuickPreset(p)"
            >
              {{ p.label }}
            </button>
          </div>

          <div class="field">
            <label>专属任务指令（告诉 #{{ selectedAgent.agentId }} {{ agentNameZh(selectedAgent.agentId, selectedAgent.agentCode) }} 具体要做什么）</label>
            <textarea
              class="textarea"
              rows="4"
              v-model="editForm.customTaskPrompt"
              placeholder="例如：仅针对 /api/v1/orders 与 /api/v1/payment 接口进行越权与并发竞态核查，不触碰其他业务模块，完成后将证据写入工作区..."
            ></textarea>
          </div>

          <div class="form-grid-2">
            <div class="field">
              <label>聚焦测试目标 / 指定网址路径（留空则沿用批次默认目标）</label>
              <input class="input mono" v-model="editForm.customTargetScope" :placeholder="run.targetUrl" />
            </div>
            <div class="field">
              <label>该智能体专属大模型（可选，覆盖批次默认模型）</label>
              <select class="select" v-model.number="editForm.assignedModelConfigId">
                <option :value="0">沿用当前批次默认模型（{{ run.modelDisplayName || '默认' }}）</option>
                <option v-for="m in enabledModels" :key="m.id" :value="m.id">
                  {{ m.name }} ｜ {{ m.modelId }}
                </option>
              </select>
            </div>
          </div>

          <div class="form-grid-2">
            <div class="field">
              <label>任务执行优先级</label>
              <select class="select" v-model="editForm.priority">
                <option value="HIGH">高优先级（优先调度）</option>
                <option value="NORMAL">标准优先级</option>
                <option value="LOW">低优先级</option>
              </select>
            </div>
            <div class="field" style="justify-content:flex-end">
              <div class="toggle-stack">
                <label class="chk-row" v-if="!isReconstructionNode(selectedAgent.agentId)">
                  <input type="checkbox" v-model="editForm.bypassDependencies" />
                  <span><b>独立执行</b>（跳过上游依赖等待，随时可单独启动/暂停/停止）</span>
                </label>
                <label class="chk-row" v-if="!selectedAgent.safetyLocked && !isReconstructionNode(selectedAgent.agentId)">
                  <input type="checkbox" v-model="editForm.activated" />
                  <span>纳入当前测试批次激活集</span>
                </label>
              </div>
            </div>
          </div>

          <div class="insp-footer-actions">
            <button class="btn" :disabled="busy" @click="saveDirectiveOnly">
              <Save :size="13" /> 仅保存任务配置（不自动启动）
            </button>
            <button
              v-if="!selectedAgent.safetyLocked"
              class="btn btn-primary"
              :disabled="busy"
              @click="saveAndDispatchSelected"
            >
              <Send :size="13" /> 保存并立即启动 #{{ selectedAgent.agentId }}
            </button>
          </div>
        </div>

        <!-- Sub-Tab 2: Execution Trace Timeline (ARTEX Execution Trace Style) -->
        <div v-else-if="detailTab === 'trace'" class="insp-body">
          <div v-if="parsedTrace.length === 0" class="empty-box">
            暂无该智能体的指令与状态流转轨迹。保存任务指令或点击「单独启动执行 / 暂停 / 停止」后，所有操作都会按时间轴实时记录在此。
          </div>
          <div v-else class="trace-list">
            <div v-for="(tr, idx) in parsedTrace" :key="idx" class="trace-item">
              <div class="tr-head">
                <span class="pill pill-cyan mono" style="font-size:10.5px">{{ tr.action }}</span>
                <span class="pill" :class="statusPillClass(tr.status)" style="font-size:10.5px">{{ agentStatusZh(tr.status) }}</span>
                <span class="mono" style="font-size:11px;color:var(--text-muted)">{{ tr.actor }}</span>
                <span class="mono" style="margin-left:auto;font-size:11px;color:var(--text-muted);display:inline-flex;align-items:center;gap:4px">
                  <Clock :size="11" /> {{ (tr.ts || '').slice(0, 19).replace('T', ' ') }}
                </span>
              </div>
              <div class="tr-msg">{{ tr.message }}</div>
              <div v-if="tr.targetScope" class="tr-scope mono">目标范围：{{ tr.targetScope }}</div>
            </div>
          </div>
        </div>

        <!-- Sub-Tab 3: Contract Artifacts & Clickable Handoffs -->
        <div v-else class="insp-body">
          <div class="contract-grid">
            <div class="c-box">
              <div class="c-title"><FileCode2 :size="13" /> 产出文件与结构化契约（{{ selectedSpec?.produces?.length || 0 }}）</div>
              <div class="mono c-line" style="color:var(--accent-cyan)">主输出：{{ selectedAgent.outputFile || '-' }}</div>
              <div v-for="p in selectedSpec?.produces || []" :key="p.path" class="mono c-line">
                {{ p.path }} <span style="color:var(--text-muted)">({{ p.type }})</span>
              </div>
            </div>

            <div class="c-box">
              <div class="c-title"><GitBranch :size="13" /> 下游类型化移交（点击直达目标智能体）</div>
              <div v-if="!(selectedSpec?.handoffTo?.length)" class="c-line" style="color:var(--text-muted)">
                终态报告或独立归档节点
              </div>
              <button
                v-for="h in selectedSpec?.handoffTo || []"
                :key="`${h.toAgentId}-${h.edgeType}`"
                type="button"
                class="handoff-link"
                @click="selectAgent(h.toAgentId)"
              >
                <span>→ <b>#{{ h.toAgentId }} {{ agentNameZh(h.toAgentId) }}</b></span>
                <span class="pill pill-slate" style="font-size:10px">{{ handoffEdgeZh(h.edgeType) }}</span>
              </button>
            </div>
          </div>

          <div class="c-box" style="margin-top:10px">
            <div class="c-title"><Cpu :size="13" /> 依赖关系、授权边界与安全约束</div>
            <div class="c-line">依赖模式：<b class="mono">{{ selectedSpec?.dependencyMode || 'all' }}</b> · 前置节点：<span class="mono">{{ selectedSpec?.dependsOnRaw || '无' }}</span></div>
            <div class="c-line" v-if="selectedSpec?.requiresAuthorization?.length" style="color:var(--sev-medium)">
              需专项书面授权：{{ selectedSpec.requiresAuthorization.join('、') }}
            </div>
            <div class="c-line" v-else style="color:var(--text-secondary)">遵循当前任务 scope.json 主授权范围</div>
            <div class="c-line" style="color:var(--text-muted)">
              动作类别：<span class="mono">{{ selectedSpec?.actionClass || '-' }}</span> · 超时限制 {{ selectedSpec?.timeoutSeconds || 1800 }}s · 变更能力：{{ selectedSpec?.mutationCapable ? '是（交付前必验回滚）' : '否（只读验证）' }}
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.workbench-wrap { display: flex; flex-direction: column; gap: 12px; }
.wb-topbar { padding: 12px 14px; display: flex; flex-direction: column; gap: 10px; }
.wb-filter-pills { display: flex; gap: 6px; flex-wrap: wrap; }
.f-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 99px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s;
}
.f-pill:hover { border-color: var(--border-bright); color: var(--text-primary); }
.f-pill.active { background: var(--accent-brand); border-color: transparent; color: #fff; }
.f-pill.cyan.active { background: #0284c7; }
.f-pill.amber.active { background: #d97706; }
.f-pill.red.active { background: #e11d48; }
.f-pill.emerald.active { background: #059669; }
.f-pill.purple.active { background: #7c3aed; }

.wb-search-row { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.search-input-wrap {
  flex: 1;
  min-width: 240px;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 11px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
}
.search-raw {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font-size: 12.5px;
}

.wb-batch-bar {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  padding: 9px 11px;
  border-radius: 9px;
  background: rgba(14, 165, 233, 0.09);
  border: 1px solid rgba(56, 189, 248, 0.32);
}

.wb-split {
  display: grid;
  grid-template-columns: minmax(340px, 410px) minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.wb-roster { display: flex; flex-direction: column; overflow: hidden; }
.roster-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 13px;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
}
.link-mini {
  background: transparent;
  border: none;
  color: var(--accent-cyan);
  font-size: 11.5px;
  cursor: pointer;
  padding: 2px 4px;
}
.link-mini:hover { text-decoration: underline; }

.roster-list {
  max-height: 670px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
}
.roster-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 11px;
  border-bottom: 1px solid var(--border-subtle);
  cursor: pointer;
  transition: background 0.12s;
}
.roster-item:hover { background: var(--bg-hover); }
.roster-item.selected {
  background: rgba(14, 165, 233, 0.12);
  box-shadow: inset 3px 0 0 var(--accent-brand);
}
.roster-item.running { background: rgba(6, 182, 212, 0.06); }
.roster-item.paused { background: rgba(245, 158, 11, 0.06); }

.dot-status { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
.ri-main { flex: 1; min-width: 0; }
.ri-top { display: flex; align-items: center; gap: 5px; min-width: 0; }
.ri-id { font-size: 11.5px; font-weight: 700; color: var(--accent-cyan); flex-shrink: 0; }
.ri-name { font-size: 12.5px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ri-sub { display: flex; gap: 5px; font-size: 10.5px; color: var(--text-muted); margin-top: 2px; }
.ri-tools { display: flex; align-items: center; gap: 4px; font-size: 10.5px; color: var(--accent-cyan); margin-top: 2px; overflow: hidden; }
.ri-tools .truncate { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.agent-tools-card {
  padding: 9px 11px;
  border-radius: 9px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.atc-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.atc-title { display: inline-flex; align-items: center; gap: 5px; font-size: 12px; font-weight: 700; color: var(--text-primary); }
.atc-link { font-size: 11.5px; color: var(--accent-cyan); text-decoration: none; font-weight: 600; }
.atc-link:hover { text-decoration: underline; }
.atc-row { display: flex; align-items: flex-start; gap: 6px; font-size: 11.5px; }
.atc-label { color: var(--text-muted); white-space: nowrap; padding-top: 2px; min-width: 82px; }
.atc-chips { display: flex; flex-wrap: wrap; gap: 5px; flex: 1; }
.tool-chip {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 5px;
  background: rgba(14, 165, 233, 0.12);
  border: 1px solid var(--border-accent);
  color: var(--accent-cyan);
  font-weight: 600;
}
.ri-right { display: flex; align-items: center; gap: 4px; flex-shrink: 0; }

.mini-tag {
  font-size: 9.5px;
  padding: 0 5px;
  border-radius: 4px;
  font-weight: 700;
  flex-shrink: 0;
}
.mini-tag.cyan { background: rgba(56, 189, 248, 0.18); color: #38bdf8; }

.icon-mini {
  width: 22px;
  height: 22px;
  border-radius: 5px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
  color: var(--text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.icon-mini.play:hover { color: #10b981; border-color: rgba(16, 185, 129, 0.5); }
.icon-mini.pause:hover { color: #f59e0b; border-color: rgba(245, 158, 11, 0.5); }
.icon-mini.stop:hover { color: #f43f5e; border-color: rgba(244, 63, 94, 0.5); }

.roster-empty { padding: 28px 16px; text-align: center; font-size: 12px; color: var(--text-muted); }

/* Right Inspector */
.wb-inspector { display: flex; flex-direction: column; overflow: hidden; }
.insp-head {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.insp-title-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.insp-name { margin: 0; font-size: 15.5px; font-weight: 700; color: var(--text-primary); }
.insp-meta-line { display: flex; gap: 6px; flex-wrap: wrap; }
.insp-role-desc { font-size: 12.5px; color: var(--text-secondary); line-height: 1.5; }
.insp-controls { display: flex; gap: 7px; flex-wrap: wrap; align-items: center; padding-top: 4px; }

.confirm-strip {
  padding: 10px 12px;
  border-radius: 8px;
  margin-top: 4px;
}
.confirm-strip.amber { background: rgba(245, 158, 11, 0.11); border: 1px solid rgba(245, 158, 11, 0.4); color: var(--text-primary); }
.confirm-strip.red { background: rgba(244, 63, 94, 0.1); border: 1px solid rgba(244, 63, 94, 0.4); }

.insp-tabs {
  display: flex;
  gap: 4px;
  padding: 8px 14px 0;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
}
.it-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  border: none;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.it-btn:hover { color: var(--text-primary); }
.it-btn.active { color: var(--accent-cyan); border-bottom-color: var(--accent-cyan); }

.insp-body { padding: 14px 16px; display: flex; flex-direction: column; gap: 12px; }
.preset-chips { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); font-weight: 500; }
.form-grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.toggle-stack { display: flex; flex-direction: column; gap: 6px; padding: 4px 0; }
.chk-row { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--text-primary); cursor: pointer; }
.insp-footer-actions { display: flex; justify-content: flex-end; gap: 8px; flex-wrap: wrap; padding-top: 6px; border-top: 1px solid var(--border-subtle); }

.empty-box {
  padding: 24px 16px;
  text-align: center;
  border: 1px dashed var(--border-subtle);
  border-radius: 9px;
  color: var(--text-muted);
  font-size: 12.5px;
  line-height: 1.5;
}

.trace-list { display: flex; flex-direction: column; gap: 8px; max-height: 430px; overflow-y: auto; }
.trace-item {
  padding: 9px 11px;
  border-radius: 8px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
}
.tr-head { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.tr-msg { font-size: 12.5px; color: var(--text-primary); margin-top: 5px; line-height: 1.45; }
.tr-scope { font-size: 11px; color: var(--accent-cyan); margin-top: 3px; }

.contract-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.c-box {
  padding: 11px 12px;
  border-radius: 9px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.c-title { display: flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 700; color: var(--text-primary); margin-bottom: 2px; }
.c-line { font-size: 11.5px; color: var(--text-secondary); word-break: break-all; }
.handoff-link {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 6px;
  padding: 5px 8px;
  border-radius: 6px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  color: var(--text-primary);
  font-size: 11.5px;
  cursor: pointer;
  text-align: left;
}
.handoff-link:hover { border-color: var(--border-accent); color: var(--accent-cyan); }

@media (max-width: 1120px) {
  .wb-split, .form-grid-2, .contract-grid { grid-template-columns: 1fr; }
}
</style>
