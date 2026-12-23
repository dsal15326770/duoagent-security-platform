<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { FolderInput, Pause, Play, Trash2, Eye, FileText, Network, Rocket, PlusCircle, Square } from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'
import { api } from '@/api/client'
import { cleanRunNameZh, executionModeZh, objectiveStatusZh, phaseZh, runStatusZh } from '@/utils/zhMap'
import LaunchTaskModal from '@/components/LaunchTaskModal.vue'
import QuickFindingModal from '@/components/QuickFindingModal.vue'

const store = usePlatformStore()
const router = useRouter()

const showLaunchModal = ref(false)
const showImportModal = ref(false)
const findingRunId = ref<number | null>(null)
const busy = ref(false)
const notice = ref('')
const statusFilter = ref('ALL')
const keyword = ref('')
const previewFiles = ref<{ runId: number; files: { path: string; name: string; size: number }[]; selectedContent: string; selectedPath: string } | null>(null)

const filteredRuns = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return store.runs.filter((e) => {
    if (statusFilter.value !== 'ALL' && e.run.status !== statusFilter.value) return false
    if (!q) return true
    return (`${e.run.runCode} ${cleanRunNameZh(e.run.name)} ${e.run.targetUrl} ${e.run.regionName}`).toLowerCase().includes(q)
  })
})

function runStatusPill(status: string) {
  if (status === 'COMPLETED') return 'pill-emerald'
  if (status === 'PAUSED') return 'pill-amber'
  if (status === 'STOPPED') return 'pill-red'
  if (status === 'READY') return 'pill-cyan'
  return 'pill-emerald'
}

const importForm = ref({
  workspaceDir: '',
  runName: '',
  regionKey: 'CN-BJ',
  targetUrl: ''
})

async function handleImportWorkspace() {
  busy.value = true
  try {
    const run = await api.importWorkspace(importForm.value)
    notice.value = `已成功导入本地工作区批次 ${run.runCode}`
    showImportModal.value = false
    await Promise.all([store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = '导入失败：' + (e?.response?.data?.error || e.message)
  } finally {
    busy.value = false
  }
}

async function handleAdvance(runId: number) {
  busy.value = true
  try {
    const res = await api.advanceRunWave(runId)
    notice.value = `批次 #${runId} 已推进至「${phaseZh(res.currentPhase)}」，本次状态流转 ${res.transitioned.length} 个智能体`
    await Promise.all([store.loadRuns(), store.loadOverview()])
  } catch (e: any) {
    notice.value = e?.response?.data?.error || e.message
  } finally {
    busy.value = false
  }
}

async function handlePause(runId: number) {
  busy.value = true
  try {
    const res = await api.pauseRun(runId, '操作员从任务中心暂停任务')
    notice.value = `批次 #${runId} 已暂停（挂起 ${res.pausedAgents.length} 个执行中智能体）`
    await Promise.all([store.loadRuns(), store.loadOverview()])
  } finally {
    busy.value = false
  }
}

async function handleResume(runId: number) {
  busy.value = true
  try {
    const res = await api.resumeRun(runId, true, '操作员从任务中心恢复任务')
    notice.value = `批次 #${runId} 已恢复执行（恢复 ${res.resumedAgents.length} 个智能体）`
    await Promise.all([store.loadRuns(), store.loadOverview()])
  } finally {
    busy.value = false
  }
}

async function handleStop(runId: number) {
  if (!confirm('确认停止该测试批次？所有运行中与暂停中的智能体将立即中止。')) return
  busy.value = true
  try {
    const res = await api.stopRun(runId, '操作员从任务中心手动停止任务')
    notice.value = `批次 #${runId} 已停止（中止 ${res.stoppedAgents.length} 个活跃智能体）`
    await Promise.all([store.loadRuns(), store.loadOverview()])
  } finally {
    busy.value = false
  }
}

async function handleDelete(runId: number) {
  if (!confirm('确认删除该测试批次及其所有发现与账本记录？')) return
  await api.deleteRun(runId)
  await Promise.all([store.loadRuns(), store.loadOverview()])
}

function openDashboardForRun(runId: number) {
  store.setRunFilter(runId)
  router.push('/')
}

function openAgentsForRun(runId: number) {
  store.setRunFilter(runId)
  router.push({ path: '/agents', query: { runId: String(runId) } })
}

async function inspectWorkspace(runId: number) {
  const files = await api.getWorkspaceFiles(runId)
  previewFiles.value = { runId, files, selectedContent: '', selectedPath: '' }
  if (files.length > 0) {
    await loadWorkspaceFile(runId, files[0].path)
  }
}

async function loadWorkspaceFile(runId: number, path: string) {
  const res = await api.getWorkspaceFileContent(runId, path)
  if (previewFiles.value) {
    previewFiles.value.selectedPath = path
    previewFiles.value.selectedContent = res.content
  }
}
</script>

<template>
  <div class="runs-page">
    <!-- 操作引导卡片 -->
    <div class="glass-card guide-banner">
      <div class="guide-steps">
        <div class="g-step"><span class="g-num">1</span> 点击「手动发起新测试任务」填写目标网址、地区与激活模块</div>
        <div class="g-step"><span class="g-num">2</span> 进入「智能体编排调度」手动派发/推进 65 智能体协同执行</div>
        <div class="g-step"><span class="g-num">3</span> 手动录入安全问题或闭合账本格，执行确定性校验门禁</div>
        <div class="g-step"><span class="g-num">4</span> 态势感知大屏通过实时通道自动刷新数量、等级、网址与地区地图</div>
      </div>
    </div>

    <div class="runs-header">
      <div>
        <h2 style="margin:0;font-size:18px">测试任务发起与批次管理中心</h2>
        <p style="margin:4px 0 0;font-size:12.5px;color:var(--text-secondary)">
          所有批次工作区（授权书、调度日志、安全发现、任务账本、证据目录）均保存在 <span class="mono">data/workspaces/</span>（跨平台支持 Windows / Linux）
        </p>
      </div>
      <div style="display:flex;gap:10px;flex-wrap:wrap">
        <button class="btn btn-primary" @click="showLaunchModal = true">
          <Rocket :size="15" /> 任务发起
        </button>
        <button v-if="store.isAdmin" class="btn" @click="showImportModal = true">
          <FolderInput :size="15" /> 导入本地工作区目录
        </button>
      </div>
    </div>

    <div v-if="notice" class="notice-bar">{{ notice }}</div>

    <!-- ARTEX Filter Toolbar -->
    <div class="glass-card runs-filter-bar">
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'ALL' }" @click="statusFilter = 'ALL'">全部（{{ store.runs.length }}）</button>
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'READY' }" @click="statusFilter = 'READY'">待命可控</button>
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'RUNNING' }" @click="statusFilter = 'RUNNING'">进行中</button>
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'PAUSED' }" @click="statusFilter = 'PAUSED'">已暂停</button>
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'STOPPED' }" @click="statusFilter = 'STOPPED'">已停止</button>
        <button class="btn btn-sm" :class="{ 'btn-primary': statusFilter === 'COMPLETED' }" @click="statusFilter = 'COMPLETED'">已完成</button>
      </div>
      <input class="input" v-model="keyword" placeholder="搜索批次编号、名称、网址或地区..." style="width:260px" />
    </div>

    <div class="runs-grid">
      <div v-for="entry in filteredRuns" :key="entry.run.id" class="glass-card run-card">
        <div class="run-card-top">
          <div>
            <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">
              <span class="pill pill-cyan mono">{{ entry.run.runCode }}</span>
              <span class="pill" :class="runStatusPill(entry.run.status)">
                {{ phaseZh(entry.run.currentPhase) }} · {{ runStatusZh(entry.run.status) }}
              </span>
              <span class="pill pill-slate">{{ executionModeZh(entry.run.executionMode) }}</span>
              <span class="pill pill-slate">{{ entry.run.regionName }}</span>
              <span class="pill pill-purple">合规区：{{ entry.run.complianceJurisdiction }}</span>
              <span v-if="entry.pausedAgents" class="pill pill-amber mono">暂停 {{ entry.pausedAgents }}</span>
              <span v-if="entry.customTaskAgents" class="pill pill-cyan mono">定向指令 {{ entry.customTaskAgents }}</span>
            </div>
            <h3 style="margin:8px 0 4px;font-size:15.5px">{{ cleanRunNameZh(entry.run.name) }}</h3>
            <div v-if="entry.run.objectiveTitle" style="font-size:12px;color:var(--accent-emerald);margin-bottom:4px">
              🎯 {{ entry.run.objectiveTitle }}（{{ objectiveStatusZh(entry.run.objectiveStatus) }} · {{ entry.run.objectiveProgress ?? 0 }}%）
            </div>
            <div class="mono" style="font-size:12px;color:var(--accent-cyan)">{{ entry.run.targetUrl }} · 地址 {{ entry.run.targetIp }}</div>
            <div style="display:flex;gap:6px;flex-wrap:wrap;margin-top:6px">
              <span class="pill pill-cyan" style="font-size:11px">
                模型：{{ entry.run.modelDisplayName || '默认大模型' }}
              </span>
              <span v-if="entry.run.fallbackModelSummary" class="pill pill-purple" style="font-size:11px">
                备选链：{{ entry.run.fallbackModelSummary }}
              </span>
              <span v-if="entry.run.mcpSummary" class="pill pill-amber" style="font-size:11px">
                MCP：{{ entry.run.mcpSummary }}
              </span>
              <span class="pill" :class="entry.run.proxyEnabled ? 'pill-emerald' : 'pill-slate'" style="font-size:11px">
                出口：{{ entry.run.proxySummary || '直连（未启用代理）' }}
              </span>
            </div>
          </div>
          <button class="btn btn-danger btn-sm" @click="handleDelete(entry.run.id)" title="删除批次">
            <Trash2 :size="14" />
          </button>
        </div>

        <div class="run-metrics">
          <div class="m-box">
            <div class="m-label">安全问题总数</div>
            <div class="m-val mono">{{ entry.findingCount }}</div>
          </div>
          <div class="m-box">
            <div class="m-label">严重 / 高危</div>
            <div class="m-val mono">
              <span style="color:var(--sev-critical)">{{ entry.criticalCount }}</span> /
              <span style="color:var(--sev-high)">{{ entry.highCount }}</span>
            </div>
          </div>
          <div class="m-box">
            <div class="m-label">受影响网址</div>
            <div class="m-val mono">{{ entry.urlCount }}</div>
          </div>
          <div class="m-box">
            <div class="m-label">智能体进度</div>
            <div class="m-val mono" style="color:var(--accent-emerald)">{{ entry.completedAgents }}/{{ entry.activatedAgents }}</div>
          </div>
          <div class="m-box">
            <div class="m-label">任务账本格数</div>
            <div class="m-val mono">{{ entry.ledgerCount }}</div>
          </div>
        </div>

        <div class="run-actions">
          <button class="btn btn-sm btn-primary" @click="router.push({ path: `/runs/${entry.run.id}`, query: { tab: 'agents' } })">
            <Rocket :size="13" /> 65 智能体工作台
          </button>
          <button
            v-if="entry.run.status === 'RUNNING' || entry.run.status === 'READY'"
            class="btn btn-sm btn-amber"
            :disabled="busy"
            @click="handlePause(entry.run.id)"
          >
            <Pause :size="13" /> 暂停
          </button>
          <button
            v-if="entry.run.status === 'PAUSED' || entry.run.status === 'STOPPED'"
            class="btn btn-sm btn-emerald"
            :disabled="busy"
            @click="handleResume(entry.run.id)"
          >
            <Play :size="13" /> 恢复
          </button>
          <button
            v-if="entry.run.status !== 'STOPPED' && entry.run.status !== 'COMPLETED'"
            class="btn btn-sm btn-danger"
            :disabled="busy"
            @click="handleStop(entry.run.id)"
          >
            <Square :size="13" /> 停止
          </button>
          <button class="btn btn-sm" @click="openAgentsForRun(entry.run.id)">
            <Network :size="13" /> DAG 编排图
          </button>
          <button
            class="btn btn-sm btn-emerald"
            :disabled="busy || entry.run.status === 'PAUSED' || entry.run.status === 'STOPPED'"
            @click="handleAdvance(entry.run.id)"
          >
            <Play :size="13" /> 推进下一波
          </button>
          <button class="btn btn-sm" @click="findingRunId = entry.run.id">
            <PlusCircle :size="13" /> 录问题
          </button>
          <button class="btn btn-sm" @click="openDashboardForRun(entry.run.id)">
            <Eye :size="13" /> 态势
          </button>
          <button class="btn btn-sm" @click="inspectWorkspace(entry.run.id)">
            <FileText :size="13" /> 文件
          </button>
        </div>
      </div>
    </div>

    <!-- Shared Store File Preview -->
    <div v-if="previewFiles" class="modal-backdrop" @click.self="previewFiles = null">
      <div class="modal-panel" style="max-width: 900px">
        <div class="glass-card-header">
          <h3 class="glass-card-title">共享存储工作区文件（遵循原文文件级交接规范）</h3>
          <button class="btn btn-sm" @click="previewFiles = null">关闭</button>
        </div>
        <div style="display:grid;grid-template-columns:240px 1fr;min-height:420px">
          <div style="border-right:1px solid rgba(148,163,184,0.14);padding:12px;overflow-y:auto;max-height:520px">
            <div
              v-for="f in previewFiles.files"
              :key="f.path"
              class="file-item mono"
              :class="{ active: previewFiles.selectedPath === f.path }"
              @click="loadWorkspaceFile(previewFiles.runId, f.path)"
            >
              {{ f.path }}
            </div>
          </div>
          <pre class="code-viewer mono">{{ previewFiles.selectedContent }}</pre>
        </div>
      </div>
    </div>

    <!-- Import Workspace Modal -->
    <div v-if="showImportModal" class="modal-backdrop" @click.self="showImportModal = false">
      <div class="modal-panel">
        <div class="glass-card-header">
          <h3 class="glass-card-title">导入本地安全技能测试工作区目录</h3>
          <button class="btn btn-sm" @click="showImportModal = false">关闭</button>
        </div>
        <div class="modal-form">
          <div class="field">
            <label>本地工作区绝对路径 *</label>
            <input class="input mono" v-model="importForm.workspaceDir" placeholder="请输入服务器可访问的授权工作区路径" />
          </div>
          <div class="field">
            <label>授权目标网址（工作区无法自动识别时必填）</label>
            <input class="input mono" v-model="importForm.targetUrl" placeholder="https://authorized-target.example" />
          </div>
          <div class="grid-2">
            <div class="field">
              <label>任务批次名称</label>
              <input class="input" v-model="importForm.runName" />
            </div>
            <div class="field">
              <label>目标地区映射</label>
              <select class="select" v-model="importForm.regionKey">
                <option v-for="g in store.geoPresets" :key="g.key" :value="g.key">{{ g.label }}</option>
              </select>
            </div>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:8px">
            <button class="btn" @click="showImportModal = false">取消</button>
            <button class="btn btn-primary" :disabled="busy" @click="handleImportWorkspace">解析发现与账本并导入</button>
          </div>
        </div>
      </div>
    </div>

    <LaunchTaskModal v-if="showLaunchModal" @close="showLaunchModal = false" />
    <QuickFindingModal
      v-if="findingRunId !== null"
      :default-run-id="findingRunId"
      @close="findingRunId = null"
    />
  </div>
</template>

<style scoped>
.runs-page { display: flex; flex-direction: column; gap: 16px; }
.guide-banner { padding: 12px 16px; background: linear-gradient(90deg, rgba(14, 165, 233, 0.1), rgba(99, 102, 241, 0.08)); }
.guide-steps { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.g-step { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--text-primary); line-height: 1.45; }
.g-num { width: 22px; height: 22px; border-radius: 50%; background: #0284c7; color: #fff; font-weight: 700; font-size: 11px; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.runs-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.notice-bar { padding: 10px 14px; border-radius: 10px; background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.35); color: var(--accent-emerald); font-size: 13px; }
.runs-filter-bar { padding: 10px 14px; display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.runs-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.run-card { padding: 16px; display: flex; flex-direction: column; gap: 14px; }
.run-card-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; }
.run-metrics { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; }
.m-box { background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 9px; padding: 8px 10px; }
.m-label { font-size: 11px; color: var(--text-secondary); }
.m-val { font-size: 17px; font-weight: 700; margin-top: 3px; color: var(--text-primary); }
.run-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.modal-form { padding: 18px 20px; display: flex; flex-direction: column; gap: 12px; }
.grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); }
.file-item { padding: 7px 9px; border-radius: 6px; font-size: 12px; cursor: pointer; color: var(--text-secondary); margin-bottom: 3px; word-break: break-all; }
.file-item:hover, .file-item.active { background: rgba(56, 189, 248, 0.16); color: var(--accent-cyan); font-weight: 600; }
.code-viewer { margin: 0; padding: 14px; font-size: 12px; line-height: 1.55; color: var(--text-primary); background: var(--bg-elevated); overflow: auto; max-height: 520px; white-space: pre-wrap; }
@media (max-width: 1100px) { .runs-grid, .guide-steps { grid-template-columns: 1fr; } }
</style>
