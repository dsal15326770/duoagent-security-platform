<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { Ban, Link2, Play, RefreshCw, TerminalSquare, Unlink } from 'lucide-vue-next'
import { api } from '@/api/client'
import type { AgentNode, AgentNodeTask } from '@/types'

const props = defineProps<{
  runId: number
  enabled: boolean
  maxTimeoutSeconds: number
  maxOutputBytes: number
}>()

const guide = ref<Record<string, any> | null>(null)
const nodes = ref<AgentNode[]>([])
const tasks = ref<AgentNodeTask[]>([])
const busy = ref('')
const errorMsg = ref('')
const notice = ref('')
const bindNodeId = ref('')
let timer: number | undefined

const form = reactive({
  nodeId: '',
  shell: 'AUTO',
  cwd: '',
  stdin: '',
  timeoutSeconds: 300,
  outputLimitBytes: 131072,
  justification: '复现并验证当前授权任务目标，完整保留命令输出与退出码证据',
  command: '',
  authorizationConfirmed: false
})

const hasRunning = computed(() => tasks.value.some((t) => ['PENDING', 'DISPATCHED'].includes(t.status)))

function parseJson(raw?: string | null): Record<string, any> {
  if (!raw) return {}
  try { return JSON.parse(raw) } catch { return { raw } }
}

function resultData(task: AgentNodeTask) {
  return parseJson(task.resultJson).data || {}
}

async function load(silent = false) {
  if (!props.runId) return
  if (!silent) busy.value = 'load'
  try {
    const [g, n, t] = await Promise.all([
      api.getAuthorizedShellGuide(props.runId),
      api.listAuthorizedShellNodes(props.runId),
      api.listAuthorizedShellTasks(props.runId)
    ])
    guide.value = g
    nodes.value = n
    tasks.value = t
    if (!form.nodeId && n.length) form.nodeId = n[0].nodeId
  } catch (e: any) {
    if (!silent) errorMsg.value = e?.response?.data?.error || e.message || '加载授权 Shell 状态失败'
  } finally {
    if (!silent) busy.value = ''
  }
}

async function bindNode() {
  errorMsg.value = ''; notice.value = ''
  if (!bindNodeId.value.trim()) { errorMsg.value = '请输入已注册客户端节点 ID'; return }
  if (!confirm(`确认将节点 ${bindNodeId.value} 绑定到任务 ${props.runId}？绑定后该节点可拉取本任务的授权 Shell 命令。`)) return
  busy.value = 'bind'
  try {
    await api.bindAuthorizedShellNode(props.runId, bindNodeId.value.trim())
    notice.value = '节点已绑定到当前授权任务'
    bindNodeId.value = ''
    await load(true)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '绑定节点失败（绑定操作需要管理员权限）'
  } finally { busy.value = '' }
}

async function unbindNode(nodeId: string) {
  if (!confirm(`解除节点 ${nodeId} 与当前任务的 Shell 绑定？尚未下发的命令会被取消。`)) return
  busy.value = 'unbind'
  try {
    await api.unbindAuthorizedShellNode(props.runId, nodeId)
    notice.value = '节点已解绑'
    form.nodeId = ''
    await load(true)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '解绑失败'
  } finally { busy.value = '' }
}

async function dispatch() {
  errorMsg.value = ''; notice.value = ''
  if (!props.enabled) { errorMsg.value = '请先保存门禁策略并开启“授权交互式 Shell”'; return }
  if (!form.nodeId) { errorMsg.value = '请先选择已绑定节点'; return }
  if (!form.command.trim()) { errorMsg.value = '命令不能为空'; return }
  if (!form.justification.trim()) { errorMsg.value = '必须填写本次命令的操作理由'; return }
  if (!form.authorizationConfirmed) { errorMsg.value = '请勾选逐条命令授权确认'; return }
  busy.value = 'dispatch'
  try {
    const task = await api.dispatchAuthorizedShell(props.runId, {
      nodeId: form.nodeId,
      command: form.command,
      shell: form.shell,
      cwd: form.cwd || undefined,
      stdin: form.stdin || undefined,
      timeoutSeconds: Number(form.timeoutSeconds),
      outputLimitBytes: Number(form.outputLimitBytes),
      justification: form.justification,
      authorizationConfirmed: true
    })
    notice.value = `命令已下发为 ${task.taskId}。客户端节点下一次出站轮询后会执行并回传证据。`
    form.authorizationConfirmed = false
    await load(true)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '授权 Shell 命令下发失败'
  } finally { busy.value = '' }
}

async function cancelTask(task: AgentNodeTask) {
  busy.value = 'cancel'
  try {
    await api.cancelAuthorizedShellTask(props.runId, task.taskId)
    notice.value = `${task.taskId} 已在节点拉取前取消`
    await load(true)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '取消失败'
  } finally { busy.value = '' }
}

function startPolling() {
  if (timer) window.clearInterval(timer)
  timer = window.setInterval(() => { if (hasRunning.value) load(true) }, 2000)
}

onMounted(async () => { await load(); startPolling() })
onBeforeUnmount(() => { if (timer) window.clearInterval(timer) })
watch(() => props.runId, async () => { await load(); startPolling() })
watch(() => props.maxTimeoutSeconds, (v) => { form.timeoutSeconds = Math.min(form.timeoutSeconds, v || 300) })
watch(() => props.maxOutputBytes, (v) => { form.outputLimitBytes = Math.min(form.outputLimitBytes, v || 131072) })
</script>

<template>
  <div class="shell-panel">
    <div class="shell-head">
      <div>
        <h4><TerminalSquare :size="15" /> 授权交互式 Shell（真实节点执行）</h4>
        <p>命令由绑定客户端通过 HMAC 出站轮询拉取并执行；平台保存命令、stdin 哈希、stdout、stderr、退出码、耗时和证据 SHA-256。不是模拟队列。</p>
      </div>
      <button class="btn btn-sm" :disabled="Boolean(busy)" @click="load()"><RefreshCw :size="12" />刷新</button>
    </div>

    <div v-if="errorMsg" class="msg err">{{ errorMsg }}</div>
    <div v-if="notice" class="msg ok">{{ notice }}</div>
    <div class="warning">
      任意 Shell 可能读取或修改目标节点数据。仅在书面授权范围内使用；命令与输出会作为客户复现证据持久化。
    </div>

    <div class="bind-row">
      <input class="input mono" v-model="bindNodeId" placeholder="已注册节点 ID（管理员绑定）" />
      <button class="btn" :disabled="Boolean(busy)" @click="bindNode"><Link2 :size="12" />绑定当前任务</button>
      <span class="small">绑定节点 {{ nodes.length }} 个</span>
    </div>
    <div v-if="nodes.length" class="node-chips">
      <span v-for="n in nodes" :key="n.nodeId" class="node-chip mono">
        {{ n.nodeId }} · {{ n.status }} · {{ n.hostname || n.osType }}
        <button @click="unbindNode(n.nodeId)" title="解绑"><Unlink :size="11" /></button>
      </span>
    </div>

    <div class="shell-form">
      <label>目标节点<select class="select mono" v-model="form.nodeId"><option value="">请选择</option><option v-for="n in nodes" :key="n.nodeId" :value="n.nodeId">{{ n.nodeId }} · {{ n.hostname || n.name }}</option></select></label>
      <label>Shell<select class="select mono" v-model="form.shell"><option>AUTO</option><option>POWERSHELL</option><option>CMD</option><option>BASH</option><option>SH</option></select></label>
      <label>超时秒数<input class="input mono" type="number" min="1" :max="maxTimeoutSeconds" v-model.number="form.timeoutSeconds" /></label>
      <label>输出上限<input class="input mono" type="number" min="1024" :max="maxOutputBytes" v-model.number="form.outputLimitBytes" /></label>
      <label class="wide">工作目录（留空使用客户端当前目录）<input class="input mono" v-model="form.cwd" placeholder="C:\\work 或 /opt/work" /></label>
      <label class="wide">命令<textarea class="textarea mono command" v-model="form.command" placeholder="输入需要在授权目标节点执行的完整命令"></textarea></label>
      <label class="wide">stdin（可选）<textarea class="textarea mono" v-model="form.stdin" placeholder="需要交互输入时填写；一次性传入标准输入"></textarea></label>
      <label class="wide">操作理由<input class="input" v-model="form.justification" /></label>
      <label class="confirm wide"><input type="checkbox" v-model="form.authorizationConfirmed" />我确认该命令、目标节点、工作目录及预期影响均在书面授权范围内，并同意完整证据留存。</label>
    </div>
    <div class="actions"><button class="btn btn-primary" :disabled="Boolean(busy) || !enabled" @click="dispatch"><Play :size="12" />执行并等待回传</button><span class="small">门禁：{{ enabled ? '已开放' : '未开放' }} · 最大 {{ maxTimeoutSeconds }} 秒 / {{ maxOutputBytes }} 字节</span></div>

    <div class="task-list">
      <article v-for="t in tasks" :key="t.taskId" class="task-card">
        <div class="task-title"><b class="mono">{{ t.taskId }}</b><span class="state" :class="t.status.toLowerCase()">{{ t.status }}</span><button v-if="t.status === 'PENDING'" class="btn btn-xs" @click="cancelTask(t)"><Ban :size="11" />取消</button></div>
        <div class="small mono">node={{ t.nodeId }} · commandSha256={{ t.commandSha256 }} · duration={{ t.durationMs ?? '-' }}ms</div>
        <pre class="command-preview mono">$ {{ parseJson(t.paramsJson).command }}</pre>
        <template v-if="t.resultJson">
          <div class="result-meta mono">exit={{ resultData(t).exitCode }} · timeout={{ resultData(t).timedOut }} · truncated={{ resultData(t).truncated }}</div>
          <div class="output-grid">
            <div><b>stdout</b><pre class="mono">{{ resultData(t).stdout || '(empty)' }}</pre></div>
            <div><b>stderr</b><pre class="mono stderr">{{ resultData(t).stderr || '(empty)' }}</pre></div>
          </div>
        </template>
        <div v-if="t.evidencePath" class="evidence mono">evidence={{ t.evidencePath }}<br />sha256={{ t.evidenceSha256 }}</div>
      </article>
      <div v-if="!tasks.length" class="empty">尚无授权 Shell 命令。</div>
    </div>
  </div>
</template>

<style scoped>
.shell-panel{margin-top:14px;padding-top:13px;border-top:1px solid var(--border-subtle)}.shell-head{display:flex;justify-content:space-between;gap:12px}.shell-head h4{display:flex;align-items:center;gap:6px;margin:0;color:var(--accent-cyan);font-size:13px}.shell-head p{font-size:10.8px;color:var(--text-muted);line-height:1.55}.warning{margin:9px 0;padding:8px;border:1px solid rgba(245,158,11,.45);background:rgba(245,158,11,.08);border-radius:7px;color:#f59e0b;font-size:10.8px}.bind-row{display:flex;gap:7px;align-items:center}.bind-row .input{flex:1}.node-chips{display:flex;gap:6px;flex-wrap:wrap;margin:8px 0}.node-chip{display:flex;align-items:center;gap:5px;padding:4px 6px;border:1px solid var(--border-subtle);border-radius:6px;font-size:10px}.node-chip button{border:0;background:transparent;color:var(--text-muted);cursor:pointer}.shell-form{display:grid;grid-template-columns:repeat(4,1fr);gap:7px;margin-top:10px}.shell-form label{display:flex;flex-direction:column;gap:4px;font-size:10.8px;color:var(--text-secondary)}.wide{grid-column:1/-1}.textarea{min-height:62px;resize:vertical}.command{min-height:90px}.confirm{flex-direction:row!important;align-items:flex-start;color:#f59e0b!important}.task-list{display:flex;flex-direction:column;gap:8px;margin-top:12px}.task-card{padding:9px;border:1px solid var(--border-subtle);border-radius:8px;background:var(--bg-panel)}.task-title{display:flex;gap:7px;align-items:center}.task-title .btn{margin-left:auto}.state{font-size:9px;padding:2px 5px;border-radius:4px;background:rgba(148,163,184,.15)}.state.completed{color:#10b981}.state.failed,.state.rejected{color:#ef4444}.state.pending,.state.dispatched{color:#f59e0b}.command-preview{padding:7px;margin:7px 0;background:var(--bg-elevated);white-space:pre-wrap;word-break:break-word}.result-meta,.evidence{font-size:9.8px;color:var(--text-muted);margin:5px 0}.output-grid{display:grid;grid-template-columns:1fr 1fr;gap:7px}.output-grid b{font-size:10px}.output-grid pre{max-height:220px;overflow:auto;padding:7px;background:#071017;color:#cbd5e1;white-space:pre-wrap;word-break:break-word}.output-grid .stderr{color:#fca5a5}.small,.empty{font-size:10px;color:var(--text-muted)}.msg{padding:7px;border-radius:6px;margin:6px 0;font-size:10.8px}.msg.err{color:#ef4444;background:rgba(239,68,68,.08)}.msg.ok{color:#10b981;background:rgba(16,185,129,.08)}
@media(max-width:900px){.shell-form{grid-template-columns:1fr 1fr}.output-grid{grid-template-columns:1fr}}@media(max-width:600px){.shell-form{grid-template-columns:1fr}.wide{grid-column:auto}.bind-row{align-items:stretch;flex-direction:column}}
</style>
