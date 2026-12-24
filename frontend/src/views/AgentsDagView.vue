<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ExternalLink, Pause, Play, Rocket, Square, Terminal } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type { AgentSpec, AgentTaskExecution, AssessmentRun } from '@/types'
import {
  agentNameZh,
  cleanRunNameZh,
  executionModeZh,
  phaseZh,
  runStatusZh
} from '@/utils/zhMap'
import LaunchTaskModal from '@/components/LaunchTaskModal.vue'
import QuickFindingModal from '@/components/QuickFindingModal.vue'
import AgentWorkbenchPanel from '@/components/AgentWorkbenchPanel.vue'
import AgentTopologyExplorer from '@/components/AgentTopologyExplorer.vue'
import CustomAgentsPanel from '@/components/CustomAgentsPanel.vue'

const store = usePlatformStore()
const route = useRoute()
const router = useRouter()

const queryRunId = route.query.runId ? Number(route.query.runId) : null
const queryAgentId = route.query.agentId ? Number(route.query.agentId) : null

const currentRunId = ref<number | null>(queryRunId || store.selectedRunId || store.runs[0]?.run.id || null)
const focusedAgentId = ref<number | null>(queryAgentId)
const currentRunDetail = ref<AssessmentRun | null>(null)
const agents = ref<AgentTaskExecution[]>([])
const agentSpecsMap = ref<Record<number, AgentSpec>>({})
const graphData = ref<{ nodes: any[]; edges: any[]; totalAgents: number; visibleAgents: number } | null>(null)
const commanderLog = ref('')

// 默认展示全部 65 个节点（#1 ~ #65 零隐藏！）
const onlyActivatedDag = ref(false)
const actionNotice = ref('')
const busy = ref(false)
const showLog = ref(false)
const showLaunchModal = ref(false)
const showStopConfirm = ref(false)
const stopReason = ref('')
const quickFindingAgentId = ref<number | null>(null)
const workbenchAnchorRef = ref<HTMLDivElement | null>(null)

function locateAgentInWorkbench(id: number) {
  focusedAgentId.value = id
  actionNotice.value = `已在下方工作台定位至智能体 #${id}（${agentNameZh(id, agentSpecsMap.value[id]?.code)}），可灵活指派任务或单独启停`
  workbenchAnchorRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

const currentRunObj = computed<AssessmentRun | null>(() => {
  return currentRunDetail.value || store.runs.find((r) => r.run.id === currentRunId.value)?.run || null
})

const statusStats = computed(() => {
  const all = agents.value
  return {
    total: all.length,
    activated: all.filter((a) => a.activated).length,
    completed: all.filter((a) => a.status === 'COMPLETED').length,
    running: all.filter((a) => a.status === 'RUNNING').length,
    paused: all.filter((a) => a.status === 'PAUSED').length,
    stopped: all.filter((a) => a.status === 'STOPPED').length,
    ready: all.filter((a) => a.status === 'READY').length,
    rejected: all.filter((a) => a.status === 'REJECTED').length,
    locked: all.filter((a) => a.safetyLocked).length
  }
})

const showRuntimeEdit = ref(false)
const runtimeModelId = ref<number | null>(null)
const runtimeProxyMode = ref<'DIRECT' | 'PROFILE'>('DIRECT')
const runtimeProxyProfileId = ref<number | null>(null)

function openRuntimeEdit() {
  if (!currentRunObj.value) return
  runtimeModelId.value = currentRunObj.value.modelConfigId ?? null
  runtimeProxyMode.value = currentRunObj.value.proxyEnabled && currentRunObj.value.proxyProfileId ? 'PROFILE' : 'DIRECT'
  runtimeProxyProfileId.value = currentRunObj.value.proxyProfileId ?? (store.proxies[0]?.id ?? null)
  showRuntimeEdit.value = !showRuntimeEdit.value
}

async function saveRuntimeEdit() {
  if (!currentRunId.value) return
  await api.updateRunRuntimeConfig(currentRunId.value, {
    modelConfigId: runtimeModelId.value,
    proxyMode: runtimeProxyMode.value,
    proxyProfileId: runtimeProxyMode.value === 'PROFILE' ? runtimeProxyProfileId.value : null
  })
  showRuntimeEdit.value = false
  actionNotice.value = '已更新当前测试批次的模型引擎与代理出口配置，并同步写入工作区 runtime-config.json'
  await Promise.all([store.loadRuns(), loadData()])
}

function runStatusPill(status?: string) {
  if (status === 'COMPLETED') return 'pill-emerald'
  if (status === 'PAUSED') return 'pill-amber'
  if (status === 'STOPPED') return 'pill-red'
  if (status === 'READY') return 'pill-cyan'
  return 'pill-emerald'
}

async function loadData() {
  if (!currentRunId.value && store.runs.length > 0) {
    currentRunId.value = store.runs[0].run.id
  }
  if (!currentRunId.value) return
  const [runObj, list, graph, cmdLog, specs] = await Promise.all([
    api.getRun(currentRunId.value),
    api.listRunAgents(currentRunId.value),
    api.getRunAgentGraph(currentRunId.value, onlyActivatedDag.value),
    api.getCommanderLog(currentRunId.value),
    Object.keys(agentSpecsMap.value).length ? Promise.resolve(null) : api.getSkillAgents()
  ])
  currentRunDetail.value = runObj
  agents.value = list
  graphData.value = graph
  commanderLog.value = cmdLog.content
  if (specs) {
    const m: Record<number, AgentSpec> = {}
    specs.forEach((s) => { m[s.id] = s })
    agentSpecsMap.value = m
  }
}

async function advanceWave() {
  if (!currentRunId.value) return
  busy.value = true
  try {
    const res = await api.advanceRunWave(currentRunId.value)
    actionNotice.value = `总控编排器已推进至「${phaseZh(res.currentPhase)}」，本次推进 ${res.transitioned.length} 个智能体节点`
    await Promise.all([loadData(), store.loadRuns()])
  } catch (e: any) {
    actionNotice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function pauseCurrentRun() {
  if (!currentRunId.value) return
  busy.value = true
  try {
    const res = await api.pauseRun(currentRunId.value, '操作员在智能体编排台暂停任务')
    actionNotice.value = `任务已暂停（共挂起 ${res.pausedAgents.length} 个执行中智能体），可随时恢复或单独调度任意节点`
    await Promise.all([loadData(), store.loadRuns()])
  } finally {
    busy.value = false
  }
}

async function resumeCurrentRun() {
  if (!currentRunId.value) return
  busy.value = true
  try {
    const res = await api.resumeRun(currentRunId.value, true, '操作员恢复任务调度')
    actionNotice.value = `任务已恢复调度（恢复 ${res.resumedAgents.length} 个暂停节点）`
    await Promise.all([loadData(), store.loadRuns()])
  } finally {
    busy.value = false
  }
}

async function stopCurrentRun() {
  if (!currentRunId.value) return
  busy.value = true
  try {
    const res = await api.stopRun(currentRunId.value, stopReason.value.trim() || '操作员在编排台主动停止任务')
    showStopConfirm.value = false
    stopReason.value = ''
    actionNotice.value = `任务已停止（中止 ${res.stoppedAgents.length} 个活跃智能体）`
    await Promise.all([loadData(), store.loadRuns()])
  } finally {
    busy.value = false
  }
}

function handleTaskLaunched(newRunId: number) {
  currentRunId.value = newRunId
  loadData()
}

onMounted(() => {
  loadData()
})

watch(() => route.query.runId, (val) => {
  if (val) currentRunId.value = Number(val)
})
watch(() => route.query.agentId, (val) => {
  if (val) focusedAgentId.value = Number(val)
})
watch(() => store.runs, () => {
  if (!currentRunId.value && store.runs.length > 0) {
    currentRunId.value = store.runs[0].run.id
  }
})
watch([currentRunId, onlyActivatedDag], loadData)
</script>

<template>
  <div class="dag-page">
    <!-- ARTEX Run Control Header -->
    <div class="glass-card toolbar">
      <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
        <label style="font-size:12px;color:var(--text-muted)">当前调度批次</label>
        <select class="select" v-model="currentRunId">
          <option v-for="r in store.runs" :key="r.run.id" :value="r.run.id">
            {{ cleanRunNameZh(r.run.name) }}（{{ runStatusZh(r.run.status) }} · {{ phaseZh(r.run.currentPhase) }}）
          </option>
        </select>
        <span v-if="currentRunObj" class="pill" :class="runStatusPill(currentRunObj.status)">
          <span
            class="pulse-dot"
            :class="currentRunObj.status === 'RUNNING' ? 'online' : currentRunObj.status === 'PAUSED' ? 'amber' : currentRunObj.status === 'STOPPED' ? 'offline' : 'cyan'"
          ></span>
          {{ runStatusZh(currentRunObj.status) }}
        </span>
        <span v-if="currentRunObj" class="pill pill-slate">{{ executionModeZh(currentRunObj.executionMode) }}</span>
      </div>

      <div style="display:flex;gap:7px;flex-wrap:wrap">
        <button
          v-if="currentRunObj && (currentRunObj.status === 'RUNNING' || currentRunObj.status === 'READY')"
          class="btn btn-sm btn-amber"
          :disabled="busy"
          @click="pauseCurrentRun"
        >
          <Pause :size="13" /> 暂停任务
        </button>
        <button
          v-if="currentRunObj && (currentRunObj.status === 'PAUSED' || currentRunObj.status === 'STOPPED')"
          class="btn btn-sm btn-emerald"
          :disabled="busy"
          @click="resumeCurrentRun"
        >
          <Play :size="13" /> 恢复执行
        </button>
        <button
          v-if="currentRunObj && currentRunObj.status !== 'STOPPED' && currentRunObj.status !== 'COMPLETED'"
          class="btn btn-sm btn-danger"
          :disabled="busy"
          @click="showStopConfirm = !showStopConfirm"
        >
          <Square :size="13" /> 停止任务
        </button>
        <button
          class="btn btn-sm btn-emerald"
          :disabled="busy || currentRunObj?.status === 'PAUSED' || currentRunObj?.status === 'STOPPED'"
          @click="advanceWave"
        >
          <Play :size="13" /> 推进下一波
        </button>
        <button class="btn btn-sm btn-primary" @click="showLaunchModal = true">
          <Rocket :size="13" /> 发起新任务
        </button>
        <button class="btn btn-sm" @click="showLog = !showLog">
          <Terminal :size="13" /> {{ showLog ? '隐藏' : '查看' }}总控日志
        </button>
        <button v-if="currentRunId" class="btn btn-sm" @click="router.push(`/runs/${currentRunId}`)">
          <ExternalLink :size="13" /> 进入任务详情
        </button>
      </div>
    </div>

    <div v-if="showStopConfirm" class="glass-card stop-strip">
      <span style="font-size:12px;font-weight:600;color:#fb7185">确认立即停止当前批次任务？</span>
      <input class="input" v-model="stopReason" placeholder="可选：输入停止原因..." style="flex:1;min-width:200px" />
      <button class="btn btn-sm btn-danger" :disabled="busy" @click="stopCurrentRun"><Square :size="12" /> 确认停止</button>
      <button class="btn btn-sm" @click="showStopConfirm = false">取消</button>
    </div>

    <div v-if="actionNotice" class="notice-bar">{{ actionNotice }}</div>

    <CustomAgentsPanel />

    <!-- Runtime Model / Proxy Bar -->
    <div v-if="currentRunObj" class="glass-card runtime-bar">
      <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap;font-size:12.5px">
        <span class="pill pill-cyan">主模型：{{ currentRunObj.modelDisplayName || '默认大模型' }}</span>
        <span class="pill" :class="currentRunObj.proxyEnabled ? 'pill-emerald' : 'pill-slate'">
          代理出口：{{ currentRunObj.proxySummary || '直连（未启用代理）' }}
        </span>
        <span class="mono" style="font-size:11.5px;color:var(--text-muted)">目标：{{ currentRunObj.targetUrl }}</span>
      </div>
      <div style="display:flex;gap:8px;align-items:center">
        <button class="btn btn-sm" @click="openRuntimeEdit">{{ showRuntimeEdit ? '收起调整' : '切换模型/代理' }}</button>
        <router-link to="/settings" class="btn btn-sm">模型与代理中心</router-link>
      </div>
    </div>

    <div v-if="showRuntimeEdit && currentRunObj" class="glass-card runtime-edit-box">
      <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap">
        <label style="font-size:12px;color:var(--text-muted)">绑定模型</label>
        <select class="select" v-model="runtimeModelId">
          <option :value="null">默认模型</option>
          <option v-for="m in store.models" :key="m.id" :value="m.id">{{ m.name }} ({{ m.modelId }})</option>
        </select>

        <label style="font-size:12px;color:var(--text-muted)">代理出口</label>
        <select class="select" v-model="runtimeProxyMode">
          <option value="DIRECT">直连（不走代理）</option>
          <option value="PROFILE">使用代理池节点</option>
        </select>

        <select v-if="runtimeProxyMode === 'PROFILE'" class="select" v-model="runtimeProxyProfileId">
          <option v-for="p in store.proxies" :key="p.id" :value="p.id">{{ p.name }} ({{ p.protocol }}://{{ p.host }}:{{ p.port }})</option>
        </select>

        <button class="btn btn-sm btn-primary" @click="saveRuntimeEdit">保存并应用到此批次</button>
      </div>
    </div>

    <!-- Live Summary Pills -->
    <div class="dag-stats">
      <span class="pill pill-slate mono">完整清单：#1~#{{ statusStats.total }}（共 {{ statusStats.total }} 个）</span>
      <span class="pill pill-cyan mono">已激活：{{ statusStats.activated }}</span>
      <span class="pill pill-emerald mono">已完成：{{ statusStats.completed }}</span>
      <span class="pill pill-cyan mono">执行中：{{ statusStats.running }}</span>
      <span class="pill pill-amber mono">已暂停：{{ statusStats.paused }}</span>
      <span class="pill pill-red mono">已停止：{{ statusStats.stopped }}</span>
      <span class="pill pill-amber mono">就绪待命：{{ statusStats.ready }}</span>
      <span class="pill pill-purple mono">门禁锁定：{{ statusStats.locked }}</span>
    </div>

    <!-- Spacious Multi-View Agent Topology & Route Explorer (Zero Overlap!) -->
    <AgentTopologyExplorer
      v-if="agents.length > 0"
      :agents="agents"
      :agent-specs-map="agentSpecsMap"
      :graph-edges="graphData?.edges || []"
      :focused-agent-id="focusedAgentId"
      :only-activated="onlyActivatedDag"
      @update:focused-agent-id="(id) => (focusedAgentId = id)"
      @update:only-activated="(v) => (onlyActivatedDag = v)"
      @locate-workbench="locateAgentInWorkbench"
    />

    <!-- Commander Log -->
    <div v-if="showLog" class="glass-card">
      <div class="glass-card-header">
        <h3 class="glass-card-title">共享存储 · 总控调度审计日志（commander-log.md）</h3>
      </div>
      <pre class="log-pre mono">{{ commanderLog }}</pre>
    </div>

    <!-- ARTEX Split-Pane #1 ~ #65 Flexible Agent Workbench -->
    <div ref="workbenchAnchorRef">
      <AgentWorkbenchPanel
        v-if="currentRunObj && agents.length > 0"
        :run="currentRunObj"
        :agents="agents"
        :agent-specs-map="agentSpecsMap"
        :initial-agent-id="focusedAgentId"
        @refresh="loadData(); store.loadRuns()"
        @notice="(msg) => (actionNotice = msg)"
        @open-finding="(aid) => (quickFindingAgentId = aid)"
      />
    </div>

    <LaunchTaskModal v-if="showLaunchModal" @close="showLaunchModal = false" @launched="handleTaskLaunched" />
    <QuickFindingModal
      v-if="quickFindingAgentId !== null"
      :default-run-id="currentRunId"
      :default-agent-id="quickFindingAgentId"
      @close="quickFindingAgentId = null"
      @created="loadData"
    />
  </div>
</template>

<style scoped>
.dag-page { display: flex; flex-direction: column; gap: 14px; }
.toolbar { padding: 12px 16px; display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; }
.stop-strip { padding: 10px 14px; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; border-color: rgba(244, 63, 94, 0.45); background: rgba(244, 63, 94, 0.08); }
.notice-bar { padding: 9px 14px; border-radius: 9px; background: rgba(14, 165, 233, 0.12); border: 1px solid rgba(14, 165, 233, 0.35); color: var(--accent-cyan); font-size: 13px; }
.runtime-bar { padding: 10px 14px; display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.runtime-edit-box { padding: 11px 14px; background: var(--bg-elevated); border-color: rgba(14, 165, 233, 0.35); }
.dag-stats { display: flex; gap: 8px; flex-wrap: wrap; }
.dag-view-switch { display: inline-flex; gap: 3px; background: var(--bg-muted); padding: 2px; border-radius: 7px; border: 1px solid var(--border-subtle); }
.dvs-btn { border: none; background: transparent; color: var(--text-secondary); padding: 3px 9px; border-radius: 5px; font-size: 11px; font-weight: 600; cursor: pointer; }
.dvs-btn.active { background: var(--bg-panel); color: var(--accent-cyan); }
.log-pre { margin: 0; padding: 14px 16px; max-height: 260px; overflow: auto; font-size: 12px; line-height: 1.55; color: var(--accent-emerald); background: var(--bg-elevated); }
</style>
