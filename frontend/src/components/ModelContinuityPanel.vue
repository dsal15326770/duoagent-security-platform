<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { CloudOff, Copy, RefreshCw, RotateCcw, ShieldCheck } from 'lucide-vue-next'
import { api } from '@/api/client'
import type { ModelContinuityCheckpoint } from '@/types'

const props = defineProps<{ runId: number; agentId: number }>()

const checkpoint = ref<ModelContinuityCheckpoint | null>(null)
const envelope = ref<Record<string, any> | null>(null)
const integrity = ref<Record<string, any> | null>(null)
const busy = ref('')
const errorMsg = ref('')
const notice = ref('')
const disconnectReason = ref('模型连接中断或上游超时，保留当前进度并切换备用模型')
const lastSafeStep = ref('')
const partialOutput = ref('')
const contextSummary = ref('')
// disconnect() already advances to the first fallback; keep the current
// selected fallback unless the operator explicitly asks to skip it.
const switchModel = ref(false)
const forceRecovery = ref(false)
const copied = ref(false)
let timer: number | undefined

const active = computed(() => ['IN_FLIGHT', 'WAITING_RETRY', 'RESUMING'].includes(checkpoint.value?.state || ''))
const modelChain = computed<any[]>(() => parseList(checkpoint.value?.modelChainJson))
const completedSteps = computed<string[]>(() => parseList(checkpoint.value?.completedStepsJson))
const pendingSteps = computed<string[]>(() => parseList(checkpoint.value?.pendingStepsJson))
const conversationJournal = computed<any[]>(() => parseList(checkpoint.value?.conversationJournalJson))
const toolJournal = computed<any[]>(() => parseList(checkpoint.value?.toolCallJournalJson))
const artifactManifest = computed<any[]>(() => parseList(checkpoint.value?.artifactManifestJson))
const committedTools = computed(() => toolJournal.value.filter((item) => item?.sideEffectCommitted).length)

function parseList(raw?: string | null): any[] {
  if (!raw) return []
  try { const value = JSON.parse(raw); return Array.isArray(value) ? value : [] } catch { return [] }
}

function stateZh(state?: string | null) {
  const labels: Record<string, string> = {
    CHECKPOINTED: '断点已保存', IN_FLIGHT: '模型执行中', WAITING_RETRY: '等待自动重试',
    RESUMING: '正在续跑', PAUSED: '已暂停', STOPPED: '已停止', COMPLETED: '已完成', NEEDS_OPERATOR: '需要人工处理'
  }
  return labels[state || ''] || state || '尚未生成'
}

async function load(silent = false) {
  if (!props.runId || !props.agentId) return
  if (!silent) busy.value = 'load'
  try {
    checkpoint.value = await api.getModelContinuityCheckpoint(props.runId, props.agentId)
    errorMsg.value = ''
    if (!lastSafeStep.value) lastSafeStep.value = checkpoint.value.lastSafeStep || ''
    if (!partialOutput.value) partialOutput.value = checkpoint.value.partialOutput || ''
    if (!contextSummary.value) contextSummary.value = checkpoint.value.contextSummary || ''
  } catch (e: any) {
    checkpoint.value = null
    if (!silent) {
      const message = e?.response?.data?.error || e.message || ''
      errorMsg.value = message.includes('尚未生成') ? '该 Agent 启动时会自动创建连续性断点。' : message || '加载断点失败'
    }
  } finally { if (!silent) busy.value = '' }
}

async function reportDisconnect() {
  if (!checkpoint.value?.invocationId || !checkpoint.value?.resumeToken) { errorMsg.value = '当前没有完整的 invocationId/resumeToken，需先生成新的续跑信封'; return }
  if (!confirm('确认当前模型已断联？平台会保存进度、切换备用模型并进入自动重试队列。')) return
  busy.value = 'disconnect'; errorMsg.value = ''; notice.value = ''
  try {
    checkpoint.value = await api.reportModelDisconnect(props.runId, props.agentId, {
      invocationId: checkpoint.value.invocationId,
      resumeToken: checkpoint.value.resumeToken,
      sequence: Number(checkpoint.value.lastAcceptedSequence || 0) + 1,
      providerResponseId: checkpoint.value.providerResponseId,
      errorType: 'OPERATOR_REPORTED_DISCONNECT',
      errorMessage: disconnectReason.value,
      retryable: true,
      partialOutput: partialOutput.value || checkpoint.value.partialOutput,
      lastSafeStep: lastSafeStep.value || checkpoint.value.lastSafeStep,
      completedSteps: completedSteps.value,
      pendingSteps: pendingSteps.value,
      contextSummary: contextSummary.value || checkpoint.value.contextSummary
    })
    notice.value = `断点已保存，状态：${stateZh(checkpoint.value.state)}；当前模型：${checkpoint.value.activeModelName || '-'}`
  } catch (e: any) { errorMsg.value = e?.response?.data?.error || e.message || '标记断联失败' }
  finally { busy.value = '' }
}

async function recoverNow() {
  if (!checkpoint.value) return
  busy.value = 'recover'; errorMsg.value = ''; notice.value = ''
  try {
    const result = await api.recoverModelCheckpoint(props.runId, props.agentId, {
      force: forceRecovery.value,
      switchModel: switchModel.value,
      automaticRecovery: true,
      maxRetries: checkpoint.value.maxRetries || 6,
      reason: '客户从 UI 要求立即读取最后持久化断点并继续未完成步骤'
    })
    checkpoint.value = result.checkpoint
    envelope.value = result.resumeEnvelope
    integrity.value = result.resumeEnvelope?.checkpointIntegrity || null
    notice.value = `续跑信封已生成：${checkpoint.value.invocationId}。旧模型迟到回执不会覆盖该断点。`
  } catch (e: any) { errorMsg.value = e?.response?.data?.error || e.message || '续跑失败' }
  finally { busy.value = '' }
}

async function showEnvelope() {
  if (!checkpoint.value) return
  busy.value = 'envelope'
  try {
    envelope.value = await api.getModelResumeEnvelope(props.runId, props.agentId)
    integrity.value = envelope.value?.checkpointIntegrity || null
  }
  catch (e: any) { errorMsg.value = e?.response?.data?.error || e.message || '读取续跑信封失败' }
  finally { busy.value = '' }
}

async function verifyCheckpoint() {
  if (!checkpoint.value) return
  busy.value = 'verify'; errorMsg.value = ''
  try {
    integrity.value = await api.verifyModelCheckpoint(props.runId, props.agentId)
    notice.value = integrity.value?.verified ? '断点文件 SHA-256 校验通过。' : `断点校验失败：${integrity.value?.error || '摘要不一致'}`
  } catch (e: any) { errorMsg.value = e?.response?.data?.error || e.message || '校验断点失败' }
  finally { busy.value = '' }
}

async function copyEnvelope() {
  if (!envelope.value) await showEnvelope()
  if (!envelope.value) return
  await navigator.clipboard.writeText(JSON.stringify(envelope.value, null, 2))
  copied.value = true
  window.setTimeout(() => { copied.value = false }, 1500)
}

function startPolling() {
  if (timer) window.clearInterval(timer)
  timer = window.setInterval(() => { if (active.value) load(true) }, 3000)
}

onMounted(async () => { await load(); startPolling() })
onBeforeUnmount(() => { if (timer) window.clearInterval(timer) })
watch(() => [props.runId, props.agentId], async () => {
  checkpoint.value = null; envelope.value = null; integrity.value = null
  lastSafeStep.value = ''; partialOutput.value = ''; contextSummary.value = ''
  await load(); startPolling()
})
</script>

<template>
  <div class="continuity-panel">
    <div class="cp-head">
      <div>
        <h4><CloudOff :size="15" /> 大模型断联续跑</h4>
        <p>v2 会持久化任务上下文、对话、工具调用和工件；用 invocationId + resumeToken + 严格序列拒绝旧模型回写。断联或平台重启后只继续未完成步骤，不重复已提交副作用。</p>
      </div>
      <button class="btn btn-sm" :disabled="Boolean(busy)" @click="load()"><RefreshCw :size="12" />刷新</button>
    </div>

    <div v-if="errorMsg" class="msg err">{{ errorMsg }}</div>
    <div v-if="notice" class="msg ok">{{ notice }}</div>

    <template v-if="checkpoint">
      <div class="cp-summary">
        <span class="state" :class="checkpoint.state.toLowerCase()">{{ stateZh(checkpoint.state) }}</span>
        <span>断点 v{{ checkpoint.checkpointVersion }}</span>
        <span>重试 {{ checkpoint.retryCount }}/{{ checkpoint.maxRetries }}</span>
        <span>续跑 {{ checkpoint.resumeCount }} 次</span>
        <span>已接收序列 {{ checkpoint.lastAcceptedSequence || 0 }}</span>
        <span>自动恢复：{{ checkpoint.automaticRecovery ? '开启' : '关闭' }}</span>
      </div>

      <div class="kv-grid">
        <div><b>当前模型</b><span>{{ checkpoint.activeModelName || '未配置可用模型' }}</span></div>
        <div><b>Invocation</b><span class="mono">{{ checkpoint.invocationId || '-' }}</span></div>
        <div><b>下次重试</b><span class="mono">{{ checkpoint.nextRetryAt || '-' }}</span></div>
        <div><b>最后心跳</b><span class="mono">{{ checkpoint.lastHeartbeatAt || '-' }}</span></div>
        <div><b>续跑接管确认</b><span class="mono">{{ checkpoint.resumeAcknowledgedAt || '尚未确认' }}</span></div>
        <div><b>上下文账本</b><span>对话 {{ conversationJournal.length }} · 工具 {{ toolJournal.length }}（副作用 {{ committedTools }}）· 工件 {{ artifactManifest.length }}</span></div>
        <div class="wide"><b>最后安全步骤</b><span>{{ checkpoint.lastSafeStep || '-' }}</span></div>
        <div class="wide"><b>续作摘要</b><span>{{ checkpoint.contextSummary || '尚未上报' }}</span></div>
        <div class="wide"><b>最近错误</b><span>{{ checkpoint.lastErrorType || '-' }} · {{ checkpoint.lastErrorMessage || '-' }}</span></div>
        <div class="wide"><b>证据</b><span class="mono">{{ checkpoint.checkpointPath || '-' }}<br />sha256={{ checkpoint.checkpointSha256 || '-' }}</span></div>
      </div>

      <div v-if="modelChain.length" class="chain">
        <b>模型接管链：</b>
        <span v-for="(m, i) in modelChain" :key="m.id" :class="{ current: i === checkpoint.modelCursor }">
          {{ i + 1 }}. {{ m.name }} [{{ m.modelId }}]
        </span>
      </div>

      <div class="progress-grid">
        <div><b>已完成步骤</b><ol><li v-for="s in completedSteps" :key="s">{{ s }}</li></ol><span v-if="!completedSteps.length">尚未上报</span></div>
        <div><b>待继续步骤</b><ol><li v-for="s in pendingSteps" :key="s">{{ s }}</li></ol><span v-if="!pendingSteps.length">尚未上报</span></div>
      </div>

      <div class="manual-box">
        <b><ShieldCheck :size="13" /> 紧急人工断联标记（正常情况下由模型适配器自动上报）</b>
        <label>最后安全步骤<input class="input" v-model="lastSafeStep" /></label>
        <label>已生成的部分输出<textarea class="textarea mono" v-model="partialOutput" rows="4"></textarea></label>
        <label>交接摘要<textarea class="textarea" v-model="contextSummary" rows="3" placeholder="写清已经确认的事实、当前判断和下一步，供备用模型直接接手"></textarea></label>
        <label>断联原因<input class="input" v-model="disconnectReason" /></label>
        <button class="btn btn-sm btn-amber" :disabled="Boolean(busy) || !checkpoint.invocationId || !checkpoint.resumeToken" @click="reportDisconnect"><CloudOff :size="12" />保存断点并进入重试</button>
      </div>

      <div class="actions">
        <label><input type="checkbox" v-model="switchModel" />立即切换下一备用模型</label>
        <label><input type="checkbox" v-model="forceRecovery" />强制恢复已暂停批次</label>
        <button class="btn btn-primary" :disabled="Boolean(busy)" @click="recoverNow"><RotateCcw :size="12" />立即从断点续跑</button>
        <button class="btn" :disabled="Boolean(busy)" @click="showEnvelope">查看续跑信封</button>
        <button class="btn" :disabled="Boolean(busy)" @click="verifyCheckpoint">校验断点 SHA-256</button>
        <button class="btn" :disabled="Boolean(busy)" @click="copyEnvelope"><Copy :size="12" />{{ copied ? '已复制' : '复制信封' }}</button>
      </div>

      <div v-if="integrity" class="msg" :class="integrity.verified ? 'ok' : 'err'">
        断点完整性：{{ integrity.verified ? '通过' : '失败' }} · expected={{ integrity.expectedSha256 || '-' }} · actual={{ integrity.actualSha256 || '-' }}
      </div>

      <pre v-if="envelope" class="envelope mono">{{ JSON.stringify(envelope, null, 2) }}</pre>
    </template>
  </div>
</template>

<style scoped>
.continuity-panel{padding:14px}.cp-head{display:flex;justify-content:space-between;gap:12px}.cp-head h4{display:flex;align-items:center;gap:6px;margin:0;color:var(--accent-cyan)}.cp-head p{font-size:11.5px;color:var(--text-muted);line-height:1.6}.cp-summary{display:flex;gap:8px;flex-wrap:wrap;align-items:center;padding:9px;border:1px solid var(--border-subtle);border-radius:8px;font-size:11px}.state{padding:3px 7px;border-radius:5px;background:rgba(56,189,248,.12);color:#38bdf8}.state.waiting_retry,.state.needs_operator{color:#f59e0b;background:rgba(245,158,11,.12)}.state.completed{color:#10b981;background:rgba(16,185,129,.12)}.kv-grid{display:grid;grid-template-columns:1fr 1fr;gap:7px;margin-top:10px}.kv-grid>div{padding:7px;background:var(--bg-elevated);border-radius:6px;display:flex;flex-direction:column;gap:3px;font-size:10.8px}.kv-grid b,.progress-grid b{color:var(--text-secondary)}.wide{grid-column:1/-1}.chain{display:flex;gap:6px;flex-wrap:wrap;margin:10px 0;font-size:10.8px}.chain span{padding:4px 6px;border:1px solid var(--border-subtle);border-radius:5px}.chain .current{border-color:#38bdf8;color:#38bdf8}.progress-grid{display:grid;grid-template-columns:1fr 1fr;gap:8px}.progress-grid>div{padding:8px;border:1px solid var(--border-subtle);border-radius:7px;font-size:10.8px}.manual-box{display:flex;flex-direction:column;gap:6px;margin-top:10px;padding:9px;border:1px solid rgba(245,158,11,.35);border-radius:7px}.manual-box>b{display:flex;gap:5px;align-items:center;color:#f59e0b;font-size:11.5px}.manual-box label{font-size:10.8px;color:var(--text-secondary)}.actions{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-top:10px}.actions label{font-size:10.8px}.envelope{max-height:360px;overflow:auto;padding:9px;background:#071017;color:#cbd5e1;white-space:pre-wrap;word-break:break-word}.msg{padding:7px;border-radius:6px;margin:6px 0;font-size:10.8px}.msg.err{color:#ef4444;background:rgba(239,68,68,.08)}.msg.ok{color:#10b981;background:rgba(16,185,129,.08)}
@media(max-width:700px){.kv-grid,.progress-grid{grid-template-columns:1fr}.wide{grid-column:auto}}
</style>
