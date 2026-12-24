<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { api, http } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import GatePolicyC2Panel from '@/components/GatePolicyC2Panel.vue'
import type { AgentNode, AgentNodeTask, AssessmentRun, RunListEntry } from '@/types'

interface C2Plugin {
  id: number
  name: string
  version: string
  originalFilename: string
  sha256: string
  enabled: boolean
  uploadedBy: string
  uploadedAt: string
  manifestJson: string
}
interface PluginAction {
  id: string
  label: string
  kind: 'QUEUE' | 'NODE_SHELL'
  command: string
  shell?: string
  ttlSeconds?: number
  byteAllowance?: number
  sleepSeconds?: number
  timeoutSeconds?: number
  outputLimitBytes?: number
}
interface C2Operation {
  id: number
  runId: number
  actor: string
  operation: string
  status: string
  commandId?: string
  taskId?: string
  nodeId?: string
  pluginId?: number
  pluginActionId?: string
  inputJson?: string
  outputJson?: string
  errorMessage?: string
  startedAt: string
  completedAt?: string
}
interface C2OperationPage { items: C2Operation[]; hasMore: boolean; nextBefore: number }

const route = useRoute()
const store = usePlatformStore()
const runs = ref<RunListEntry[]>([])
const runId = ref<number | null>(null)
const run = ref<AssessmentRun | null>(null)
const plugins = ref<C2Plugin[]>([])
const operations = ref<C2Operation[]>([])
const hasMoreOperations = ref(false)
const nodes = ref<AgentNode[]>([])
const tasks = ref<AgentNodeTask[]>([])
const selectedPluginId = ref<number | null>(null)
const selectedActionId = ref('')
const file = ref<File | null>(null)
const reviewConfirmed = ref(false)
const executeConfirmed = ref(false)
const busy = ref('')
const error = ref('')
const notice = ref('')
const lastResult = ref<Record<string, unknown> | null>(null)
const expandedOperations = ref<Set<number>>(new Set())
const expandedTasks = ref<Set<string>>(new Set())
const binding = reactive({
  sessionPath: 'c2-session.json', sessionId: '', planPath: 'c2-build-plan.json',
  planId: '', attestationPath: 'c2-build-attestation.json', buildId: '', operatorId: ''
})
const operatorToken = ref('')
const nodeId = ref('')
const justification = ref('')
let timer: number | undefined
let polling = false

const selectedPlugin = computed(() => plugins.value.find(p => p.id === selectedPluginId.value) || null)
const selectedManifest = computed(() => {
  try { return selectedPlugin.value ? JSON.parse(selectedPlugin.value.manifestJson) : null }
  catch { return null }
})
const actions = computed<PluginAction[]>(() => Array.isArray(selectedManifest.value?.actions) ? selectedManifest.value.actions : [])
const selectedAction = computed(() => actions.value.find(a => a.id === selectedActionId.value) || null)
const modeAllowed = computed(() => ['AUTHORIZED_RED_TEAM', 'PURPLE_TEAM'].includes(String(run.value?.engagementMode || '').toUpperCase()))
const taskById = computed(() => new Map(tasks.value.map(task => [task.taskId, task])))
function linkedTask(op: C2Operation) { return op.taskId ? taskById.value.get(op.taskId) : undefined }

function humanError(e: any) { return e?.response?.data?.error || e?.response?.data?.message || e?.message || '请求失败' }
function formatJson(raw?: string | null) {
  if (!raw) return ''
  try { return JSON.stringify(JSON.parse(raw), null, 2) } catch { return raw }
}
function parseObject(raw?: string | null): Record<string, any> {
  try { return raw ? JSON.parse(raw) : {} } catch { return {} }
}
function taskResult(task: AgentNodeTask) { return parseObject(task.resultJson).data || {} }
function toggleOperation(event: Event, id: number) {
  const next = new Set(expandedOperations.value)
  if ((event.target as HTMLDetailsElement).open) next.add(id); else next.delete(id)
  expandedOperations.value = next
}
function toggleTask(event: Event, id: string) {
  const next = new Set(expandedTasks.value)
  if ((event.target as HTMLDetailsElement).open) next.add(id); else next.delete(id)
  expandedTasks.value = next
}

async function loadRuns() {
  busy.value = 'runs'
  try {
    runs.value = await api.listRuns()
    const queryId = Number(route.query.runId)
    const preferred = Number.isInteger(queryId) && queryId > 0 && runs.value.some(r => r.run.id === queryId)
      ? queryId : runs.value[0]?.run.id
    runId.value = preferred || null
    await loadRun()
  } catch (e) { error.value = humanError(e) }
  finally { busy.value = '' }
}

async function loadRun() {
  run.value = null; operations.value = []; hasMoreOperations.value = false; tasks.value = []; nodes.value = []
  if (!runId.value) return
  try {
    run.value = await api.getRun(runId.value)
    await Promise.all([loadPlugins(), refreshEvidence()])
  } catch (e) { error.value = humanError(e) }
}

async function loadPlugins() {
  plugins.value = (await http.get<C2Plugin[]>('/c2-plugins')).data
  if (!plugins.value.some(p => p.id === selectedPluginId.value)) selectedPluginId.value = plugins.value[0]?.id || null
}

async function refreshEvidence() {
  if (!runId.value || polling) return
  polling = true
  try {
    const current = runId.value
    const [history, shellTasks, boundNodes] = await Promise.all([
      http.get<C2OperationPage>(`/runs/${current}/control-plane/c2/operations`, { params: { size: 50 } }),
      modeAllowed.value ? api.listAuthorizedShellTasks(current) : Promise.resolve([] as AgentNodeTask[]),
      modeAllowed.value ? api.listAuthorizedShellNodes(current) : Promise.resolve([] as AgentNode[])
    ])
    if (runId.value === current) {
      const wasEmpty = operations.value.length === 0
      const merged = new Map<number, C2Operation>()
      for (const op of [...history.data.items, ...operations.value]) merged.set(op.id, op)
      operations.value = [...merged.values()].sort((a, b) => b.id - a.id)
      if (wasEmpty) hasMoreOperations.value = history.data.hasMore
      tasks.value = shellTasks
      nodes.value = boundNodes
      if (!nodeId.value && boundNodes.length) nodeId.value = boundNodes[0].nodeId
    }
  } catch (e) { error.value = humanError(e) }
  finally { polling = false }
}

async function loadMoreOperations() {
  if (!runId.value || !hasMoreOperations.value || !operations.value.length) return
  busy.value = 'history'
  try {
    const before = operations.value[operations.value.length - 1].id
    const page = (await http.get<C2OperationPage>(`/runs/${runId.value}/control-plane/c2/operations`, { params: { size: 50, before } })).data
    const merged = new Map<number, C2Operation>()
    for (const op of [...operations.value, ...page.items]) merged.set(op.id, op)
    operations.value = [...merged.values()].sort((a, b) => b.id - a.id)
    hasMoreOperations.value = page.hasMore
  } catch (e) { error.value = humanError(e) }
  finally { busy.value = '' }
}

function fileSelected(event: Event) {
  const input = event.target as HTMLInputElement
  file.value = input.files?.[0] || null
}

async function uploadPlugin() {
  error.value = ''; notice.value = ''
  if (!file.value) { error.value = '请先选择 JSON 清单文件'; return }
  if (!file.value.name.endsWith('.json') || file.value.size > 65536) { error.value = '仅接受不超过 64 KiB 的 .json 清单'; return }
  busy.value = 'upload'
  try {
    const data = new FormData(); data.append('file', file.value)
    const plugin = (await http.post<C2Plugin>('/c2-plugins', data)).data
    await loadPlugins(); selectedPluginId.value = plugin.id
    file.value = null; reviewConfirmed.value = false
    notice.value = `已保存插件 #${plugin.id}；默认禁用。管理员须审阅清单及 SHA-256 后显式启用。`
  } catch (e) { error.value = humanError(e) }
  finally { busy.value = '' }
}

async function togglePlugin(plugin: C2Plugin) {
  error.value = ''; notice.value = ''
  if (!plugin.enabled && !reviewConfirmed.value) { error.value = '启用前请审阅清单并勾选确认'; return }
  busy.value = 'toggle'
  try {
    const updated = (await http.put<C2Plugin>(`/c2-plugins/${plugin.id}/enabled`, {
      enabled: !plugin.enabled, sha256: plugin.sha256, reviewConfirmed: reviewConfirmed.value
    })).data
    await loadPlugins(); selectedPluginId.value = updated.id
    reviewConfirmed.value = false
    notice.value = updated.enabled ? '插件已启用；每次使用仍需任务授权、门禁和节点绑定。' : '插件已禁用。'
  } catch (e) { error.value = humanError(e) }
  finally { busy.value = '' }
}

async function executePlugin() {
  error.value = ''; notice.value = ''; lastResult.value = null
  if (!runId.value || !selectedPlugin.value || !selectedAction.value) { error.value = '请选择任务、插件和动作'; return }
  if (!selectedPlugin.value.enabled) { error.value = '插件尚未审核启用'; return }
  if (!modeAllowed.value) { error.value = '仅授权红队/紫队任务可使用 C2'; return }
  if (!executeConfirmed.value) { error.value = '请逐次确认书面授权范围'; return }
  const action = selectedAction.value
  if (action.kind === 'QUEUE' && (!binding.sessionId || !binding.planId || !binding.buildId || !binding.operatorId || operatorToken.value.length < 16)) {
    error.value = '队列动作需要完整绑定以及至少 16 字符的瞬态操作员令牌'; return
  }
  if (action.kind === 'NODE_SHELL' && (!nodeId.value || !justification.value.trim())) {
    error.value = '节点动作需要已绑定 Agent 节点与操作理由'; return
  }
  busy.value = 'execute'
  try {
    const payload = action.kind === 'QUEUE'
      ? { binding: { ...binding }, operatorToken: operatorToken.value, authorizationConfirmed: true }
      : { nodeId: nodeId.value, justification: justification.value.trim(), authorizationConfirmed: true }
    const url = `/runs/${runId.value}/control-plane/c2/plugins/${selectedPlugin.value.id}/actions/${encodeURIComponent(action.id)}/execute`
    lastResult.value = (await http.post<Record<string, unknown>>(url, payload)).data
    notice.value = action.kind === 'QUEUE'
      ? '签名队列操作已提交；请在队列状态和回执中确认后续执行。'
      : '任务已下发；PENDING/DISPATCHED 不代表执行完成，请等待节点回传 stdout/stderr/退出码。'
    executeConfirmed.value = false
    await refreshEvidence()
  } catch (e) { error.value = humanError(e); await refreshEvidence() }
  finally { operatorToken.value = ''; busy.value = '' }
}

onMounted(async () => {
  await loadRuns()
  timer = window.setInterval(() => { void refreshEvidence() }, 4000)
})
onBeforeUnmount(() => { if (timer) window.clearInterval(timer) })
watch(runId, async () => {
  executeConfirmed.value = false; operatorToken.value = ''; error.value = ''; notice.value = ''
  if (!busy.value) await loadRun()
})
watch(selectedPluginId, () => {
  selectedActionId.value = actions.value[0]?.id || ''
  reviewConfirmed.value = false; executeConfirmed.value = false; operatorToken.value = ''
})
watch(selectedActionId, () => { executeConfirmed.value = false; operatorToken.value = '' })
watch(nodeId, () => { executeConfirmed.value = false })
</script>

<template>
  <main class="c2-page">
    <header class="head">
      <div><h1>C2 交互操作台</h1><p>授权任务 → 门禁 → 审核插件/固定队列或绑定 Agent 节点 → 实时状态与完整脱敏审计</p></div>
      <button class="btn" :disabled="Boolean(busy)" @click="refreshEvidence">刷新输入输出</button>
    </header>
    <div v-if="error" class="banner error" role="alert">{{ error }}</div>
    <div v-if="notice" class="banner success">{{ notice }}</div>
    <section class="card selector">
      <label>选择授权任务
        <select class="select" v-model.number="runId">
          <option :value="null">请选择</option>
          <option v-for="item in runs" :key="item.run.id" :value="item.run.id">#{{ item.run.id }} · {{ item.run.name }} · {{ item.run.engagementMode }}</option>
        </select>
      </label>
      <span v-if="run" class="scope">授权编号：{{ run.authorizationRef || '未填写' }}<br>目标：{{ run.targetUrl }}<br>模式：{{ run.engagementMode }} · 状态：{{ run.status }}</span>
    </section>

    <template v-if="run && runId">
      <div v-if="!modeAllowed" class="banner warning">该任务不是授权红队/紫队模式；C2 执行保持关闭。</div>
      <GatePolicyC2Panel :key="runId" :run-id="runId" :engagement-mode="run.engagementMode" />

      <section class="card plugins">
        <div class="section-head"><div><h2>自定义 C2 插件</h2><p>仅支持声明式 JSON 清单；上传内容不会在管理平台执行。QUEUE 映射固定安全命令；NODE_SHELL 仅由已绑定 Agent 节点执行，保留任务证据。</p></div><button class="btn" @click="loadPlugins">刷新插件</button></div>
        <div v-if="store.isAdmin" class="upload-row">
          <input type="file" accept=".json,application/json" aria-label="上传 C2 JSON 插件" @change="fileSelected">
          <button class="btn btn-primary" :disabled="Boolean(busy) || !file" @click="uploadPlugin">上传并保存（默认禁用）</button>
        </div>
        <p v-else class="muted">只有管理员可以上传和审核启用插件；你可使用已启用插件。</p>
        <div class="plugin-grid">
          <label>插件<select class="select" v-model.number="selectedPluginId"><option :value="null">请选择</option><option v-for="plugin in plugins" :key="plugin.id" :value="plugin.id">#{{ plugin.id }} {{ plugin.name }} v{{ plugin.version }} {{ plugin.enabled ? '已启用' : '待审核' }}</option></select></label>
          <label>动作<select class="select" v-model="selectedActionId"><option value="">请选择</option><option v-for="action in actions" :key="action.id" :value="action.id">{{ action.label }} · {{ action.kind }}</option></select></label>
        </div>
        <template v-if="selectedPlugin">
          <div class="meta">SHA-256 <code>{{ selectedPlugin.sha256 }}</code> · 上传人 {{ selectedPlugin.uploadedBy }} · {{ selectedPlugin.uploadedAt }}</div>
          <details><summary>查看原始插件清单（启用前请审阅）</summary><pre>{{ formatJson(selectedPlugin.manifestJson) }}</pre></details>
          <div v-if="store.isAdmin" class="review"><label><input type="checkbox" v-model="reviewConfirmed"> 已核对清单与 SHA-256，不含未经审核的命令</label><button class="btn" :disabled="Boolean(busy)" @click="togglePlugin(selectedPlugin)">{{ selectedPlugin.enabled ? '禁用插件' : '审核并启用' }}</button></div>
        </template>
        <div v-if="selectedAction" class="action-form">
          <div class="action-title">{{ selectedAction.label }} <code>{{ selectedAction.kind }}</code><pre>{{ selectedAction.command }}</pre></div>
          <template v-if="selectedAction.kind === 'QUEUE'">
            <div class="form-grid">
              <label>Session 文件<input class="input" v-model="binding.sessionPath"></label><label>Session ID<input class="input" v-model="binding.sessionId"></label>
              <label>Plan 文件<input class="input" v-model="binding.planPath"></label><label>Plan ID<input class="input" v-model="binding.planId"></label>
              <label>Attestation 文件<input class="input" v-model="binding.attestationPath"></label><label>Build ID<input class="input" v-model="binding.buildId"></label>
              <label>Approved Operator ID<input class="input" v-model="binding.operatorId"></label><label>瞬态操作员令牌<input class="input" type="password" autocomplete="new-password" v-model="operatorToken"></label>
            </div>
            <p class="muted">令牌仅随本次请求传递，提交后清空；审计记录不会保存它。</p>
          </template>
          <template v-else>
            <div class="form-grid"><label>绑定 Agent 节点<select class="select" v-model="nodeId"><option value="">请选择</option><option v-for="node in nodes" :key="node.nodeId" :value="node.nodeId">{{ node.nodeId }} · {{ node.hostname || node.name }} · {{ node.status }}</option></select></label><label>操作理由<input class="input" v-model="justification" placeholder="说明书面授权与预期影响"></label></div>
          </template>
          <div class="execute-row"><label><input type="checkbox" v-model="executeConfirmed"> 我确认本次动作及目标节点均在书面授权范围内</label><button class="btn btn-primary" :disabled="Boolean(busy) || !selectedPlugin?.enabled || !modeAllowed" @click="executePlugin">执行所选动作</button></div>
          <div v-if="lastResult" class="result"><b>本次响应（不是最终执行证明）</b><pre>{{ JSON.stringify(lastResult, null, 2) }}</pre></div>
        </div>
      </section>

      <section class="card audit">
        <div class="section-head"><div><h2>C2 操作审计时间线</h2><p>可逐页查看所有历史操作的输入、输出、错误与时间；审计请求中的瞬态令牌已脱敏。节点原始命令和回传证据可能敏感，仅授权任务成员可见。记录重启后仍在数据库。</p></div><span>已加载 {{ operations.length }} 条</span></div>
        <article v-for="op in operations" :key="op.id" class="operation">
          <div class="operation-title"><b>{{ op.operation }}</b><span :class="op.status === 'FAILED' ? 'failed' : 'state'">{{ op.status }}</span><code>#{{ op.id }}</code><small>{{ op.startedAt }} → {{ op.completedAt || '处理中' }}</small></div>
          <div class="meta">actor={{ op.actor }} · plugin={{ op.pluginId || '-' }}/{{ op.pluginActionId || '-' }} · command={{ op.commandId || '-' }} · task={{ op.taskId || '-' }} · node={{ op.nodeId || '-' }}</div>
          <details @toggle="toggleOperation($event, op.id)"><summary>展开输入、输出与关联节点回传</summary>
            <template v-if="expandedOperations.has(op.id)">
              <div class="io-grid"><div><b>输入（脱敏）</b><pre>{{ formatJson(op.inputJson) }}</pre></div><div><b>输出/错误（脱敏）</b><pre>{{ op.errorMessage || formatJson(op.outputJson) || '(尚无输出)' }}</pre></div></div>
              <div v-if="linkedTask(op)" class="linked-result"><b>关联 Agent 节点实际回传 · {{ linkedTask(op)?.status }}</b><pre>exit={{ taskResult(linkedTask(op)!).exitCode ?? '-' }} · truncated={{ taskResult(linkedTask(op)!).truncated ?? '-' }} · evidenceSha256={{ linkedTask(op)?.evidenceSha256 || '-' }}\nstdout:\n{{ taskResult(linkedTask(op)!).stdout || '(empty)' }}\nstderr:\n{{ taskResult(linkedTask(op)!).stderr || '(empty)' }}</pre></div>
            </template>
          </details>
        </article>
        <p v-if="!operations.length" class="muted">当前任务尚无 C2 操作记录。</p>
        <button v-if="hasMoreOperations" class="btn" :disabled="Boolean(busy)" @click="loadMoreOperations">继续加载更早的操作</button>
      </section>

      <section class="card audit">
        <div class="section-head"><div><h2>Agent 节点执行回传</h2><p>只有 COMPLETED/FAILED 且带实际回传/证据的任务才代表节点执行过；PENDING/DISPATCHED 只是下发状态。</p></div><span>{{ tasks.length }} 条</span></div>
        <article v-for="task in tasks" :key="task.taskId" class="operation">
          <div class="operation-title"><b>{{ task.taskId }}</b><span :class="task.status === 'FAILED' ? 'failed' : 'state'">{{ task.status }}</span><small>node={{ task.nodeId }} · {{ task.createdAt }}</small></div>
          <div class="meta">commandSha256={{ task.commandSha256 || '-' }} · evidenceSha256={{ task.evidenceSha256 || '-' }} · duration={{ task.durationMs ?? '-' }}ms</div>
          <details @toggle="toggleTask($event, task.taskId)"><summary>展开命令、stdout、stderr 与退出码</summary>
            <div v-if="expandedTasks.has(task.taskId)" class="io-grid"><div><b>命令与参数</b><pre>{{ parseObject(task.paramsJson).command || '(none)' }}</pre></div><div><b>stdout / stderr / 退出码</b><pre>exit={{ taskResult(task).exitCode ?? '-' }} · timeout={{ taskResult(task).timedOut ?? '-' }} · truncated={{ taskResult(task).truncated ?? '-' }}\nstdout:\n{{ taskResult(task).stdout || '(empty)' }}\nstderr:\n{{ taskResult(task).stderr || '(empty)' }}</pre></div></div>
          </details>
          <p v-if="task.evidencePath" class="meta">evidence={{ task.evidencePath }}</p>
        </article>
        <p v-if="!tasks.length" class="muted">当前任务尚无绑定节点执行回传。</p>
      </section>
    </template>
    <p v-else-if="!runs.length" class="muted">暂无可访问的任务。请先创建并授权红队/紫队任务。</p>
  </main>
</template>

<style scoped>
.c2-page{padding:20px;display:flex;flex-direction:column;gap:14px}.head,.section-head{display:flex;justify-content:space-between;align-items:flex-start;gap:14px}.head h1{margin:0;font-size:23px;color:var(--text-primary)}.head p,.section-head p,.muted{color:var(--text-muted);font-size:12px;line-height:1.5}.card{background:var(--bg-elevated);border:1px solid var(--border-subtle);border-radius:12px;padding:15px;min-width:0}.card h2{margin:0;font-size:15px;color:var(--accent-cyan)}.selector{display:flex;gap:16px;align-items:center}.selector label{min-width:320px;display:flex;flex-direction:column;gap:5px;color:var(--text-secondary);font-size:12px}.scope{font-size:11px;color:var(--text-muted);line-height:1.6}.banner{padding:9px 12px;border-radius:7px;font-size:12px}.banner.error{color:#ef4444;background:rgba(239,68,68,.1)}.banner.success{color:#10b981;background:rgba(16,185,129,.1)}.banner.warning{color:#f59e0b;background:rgba(245,158,11,.1)}.upload-row,.review,.execute-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:12px 0}.plugin-grid,.form-grid,.io-grid{display:grid;grid-template-columns:1fr 1fr;gap:10px}.plugin-grid label,.form-grid label{display:flex;flex-direction:column;gap:5px;color:var(--text-secondary);font-size:12px}.meta{font-size:10px;color:var(--text-muted);overflow-wrap:anywhere;margin:9px 0}.meta code{color:var(--accent-cyan)}details{margin:10px 0;border:1px solid var(--border-subtle);border-radius:7px;padding:8px}summary{cursor:pointer;color:var(--text-secondary);font-size:11px}.action-form{padding:12px;border:1px solid var(--border-subtle);border-radius:9px;margin-top:14px}.action-title{font-size:12px;color:var(--text-primary);margin-bottom:10px}.action-title code{color:var(--accent-cyan);margin-left:8px}.action-title pre{white-space:pre-wrap;overflow-wrap:anywhere;background:var(--bg-panel);padding:8px}.result,.operation{border:1px solid var(--border-subtle);border-radius:8px;margin-top:10px;padding:10px;background:var(--bg-panel)}pre{max-height:250px;overflow:auto;white-space:pre-wrap;overflow-wrap:anywhere;font-size:10px;color:var(--text-secondary)}.operation-title{display:flex;gap:8px;align-items:center;font-size:12px}.operation-title small{margin-left:auto;color:var(--text-muted)}.state{color:#10b981}.failed{color:#ef4444}.io-grid>div{min-width:0}.io-grid b,.linked-result b{font-size:11px;color:var(--text-primary)}.io-grid pre,.linked-result pre{padding:8px;background:var(--bg-elevated)}.linked-result{margin-top:8px;border-top:1px solid var(--border-subtle);padding-top:8px}@media(max-width:800px){.selector,.head,.section-head{flex-direction:column}.selector label{min-width:0;width:100%}.plugin-grid,.form-grid,.io-grid{grid-template-columns:1fr}}
</style>
