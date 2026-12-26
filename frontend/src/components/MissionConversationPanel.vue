<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { MessageSquareText, PlusCircle, RefreshCw, Send, ShieldCheck } from 'lucide-vue-next'
import { customAgentsApi, type CustomAgentDefinition } from '@/api/customAgents'
import { missionDialogueApi, type EnvironmentReconstructionStatus, type RunConversationMessage, type RunConversationResponse } from '@/api/missionDialogue'
import { usePlatformStore } from '@/stores/platform'
import type { AgentTaskExecution, AssessmentRun } from '@/types'
import CustomAgentsPanel from '@/components/CustomAgentsPanel.vue'

const props = defineProps<{ run: AssessmentRun; agents: AgentTaskExecution[] }>()
const emit = defineEmits<{ (e: 'refresh'): void }>()
const store = usePlatformStore()
const messages = ref<RunConversationMessage[]>([])
const customDefinitions = ref<CustomAgentDefinition[]>([])
const draft = ref('')
const autoApply = ref(true)
const loading = ref(false)
const sending = ref(false)
const addingId = ref<number | null>(null)
const showCustomEditor = ref(false)
const error = ref('')
const notice = ref('')
const lastWarnings = ref<string[]>([])
const lastStatus = ref('')
const lastProposed = ref<number[]>([])
const lastApplied = ref<number[]>([])
const lastDispatched = ref<number[]>([])
const lastPlanStatus = ref('')
const environmentStatus = ref<EnvironmentReconstructionStatus | null>(null)
const environmentError = ref('')
const planningNext = ref(false)
const acceptingPlan = ref(false)
const proposedMessageId = ref<number | null>(null)

const presentAgentIds = computed(() => new Set(props.agents.map((agent) => agent.agentId)))
const addableDefinitions = computed(() => customDefinitions.value.filter((item) => item.enabled && !presentAgentIds.value.has(item.agentId)))
const runClosed = computed(() => props.run.status === 'STOPPED' || props.run.status === 'COMPLETED')
const canSend = computed(() => draft.value.trim().length > 0 && !sending.value && !runClosed.value)
const reconstructionPlanReady = computed(() => environmentStatus.value?.accepted
  && environmentStatus.value?.postReconstructionModelPlanStatus === 'READY'
  && environmentStatus.value?.postReconstructionModelPlanBoundToCurrentManifest !== false)

function statusLabel(status: string): string {
  if (status === 'RESPONDED') return '模型已回复'
  if (status === 'SENT') return '已记录用户输入'
  if (status === 'FAILED') return '模型调用失败'
  if (status === 'UNAVAILABLE') return '模型不可用'
  if (status === 'UNSUPPORTED') return '模型协议不支持'
  return status || '未确认'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [history, definitions] = await Promise.all([
      missionDialogueApi.listMessages(props.run.id),
      customAgentsApi.list()
    ])
    messages.value = history
    customDefinitions.value = definitions
    if (props.run.environmentReproductionRequired) {
      try {
        environmentStatus.value = await missionDialogueApi.getEnvironmentStatus(props.run.id)
        proposedMessageId.value = environmentStatus.value.proposedMessageId ?? proposedMessageId.value
        environmentError.value = ''
      } catch (e: any) {
        environmentStatus.value = null
        environmentError.value = e?.response?.data?.error || e?.message || '无法读取复刻验收状态'
      }
    } else {
      environmentStatus.value = null
      environmentError.value = ''
    }
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '读取对话记录失败'
  } finally {
    loading.value = false
  }
}

function recordResult(result: RunConversationResponse) {
  lastStatus.value = result.modelStatus
  lastWarnings.value = result.warnings || []
  lastProposed.value = result.proposedAgentIds || []
  lastApplied.value = result.appliedAgentIds || []
  lastDispatched.value = result.dispatchedAgentIds || []
  lastPlanStatus.value = result.planStatus || ''
  notice.value = result.modelStatus === 'RESPONDED'
    ? `模型已回复；建议 ${lastProposed.value.length} 个智能体，纳入调度 ${lastApplied.value.length} 个，已派发 ${lastDispatched.value.length} 个（不代表已执行或完成）。`
    : `用户指令已保存，但模型未成功回复（${statusLabel(result.modelStatus)}）；未将其伪装为测试完成。`
}

async function send() {
  const content = draft.value.trim()
  if (!content || sending.value) return
  sending.value = true
  error.value = ''
  notice.value = ''
  lastWarnings.value = []
  try {
    const result = await missionDialogueApi.sendMessage(props.run.id, content, autoApply.value)
    draft.value = ''
    recordResult(result)
    await load()
    emit('refresh')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '发送任务指令失败'
    // The server can persist a failed model attempt. Reload the authoritative journal.
    await load()
  } finally {
    sending.value = false
  }
}

async function planNext() {
  if (!environmentStatus.value?.accepted || planningNext.value) return
  planningNext.value = true
  error.value = ''
  notice.value = ''
  lastWarnings.value = []
  try {
    const result = await missionDialogueApi.planNextAfterReconstruction(props.run.id, false)
    recordResult(result)
    proposedMessageId.value = result.assistantMessage?.id ?? null
    await load()
    emit('refresh')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '复刻后的模型规划失败'
    await load()
  } finally {
    planningNext.value = false
  }
}

async function acceptPlan() {
  const messageId = proposedMessageId.value
  if (!messageId || acceptingPlan.value || environmentStatus.value?.postReconstructionModelPlanStatus !== 'PROPOSED') return
  acceptingPlan.value = true
  error.value = ''
  try {
    await missionDialogueApi.acceptReconstructionPlan(props.run.id, messageId)
    notice.value = '已提交采纳真实模型建议；后端将重新核验授权范围、复刻证据和阶段门禁，纳入候选不等于已执行。'
    await load()
    emit('refresh')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '采纳模型建议失败'
    await load()
  } finally {
    acceptingPlan.value = false
  }
}

async function addCustom(definition: CustomAgentDefinition) {
  if (addingId.value !== null) return
  addingId.value = definition.id
  error.value = ''
  notice.value = ''
  try {
    await missionDialogueApi.addCustomAgent(props.run.id, definition.id)
    notice.value = `已将 #${definition.agentId} ${definition.name} 加入当前任务；依赖与授权门禁仍由后端执行。`
    emit('refresh')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '追加智能体失败'
  } finally {
    addingId.value = null
  }
}

onMounted(load)
watch(() => props.run.id, () => {
  messages.value = []
  environmentStatus.value = null
  proposedMessageId.value = null
  lastStatus.value = ''
  lastWarnings.value = []
  lastProposed.value = []
  lastApplied.value = []
  lastDispatched.value = []
  lastPlanStatus.value = ''
  notice.value = ''
  error.value = ''
  load()
})
</script>

<template>
  <section v-if="run.environmentReproductionRequired" class="glass-card reproduction-panel">
    <div class="conversation-head">
      <div>
        <h3><ShieldCheck :size="16" /> 题目环境复刻与后续规划</h3>
        <p>真实流程：信息收集 → 逆向分析 → 环境还原与验收 → 根据复刻环境规划后续专项；未验收通过不得推进。</p>
      </div>
      <span class="pill" :class="environmentStatus?.accepted ? 'pill-emerald' : 'pill-amber'">{{ environmentStatus?.accepted ? '复刻验收通过' : '待复刻验收' }}</span>
    </div>
    <div class="reproduction-steps"><span>1 信息收集</span><span>2 逆向分析</span><span>3 环境复刻验收</span><span>4 后续专项</span></div>
    <div v-if="environmentError" class="conversation-error">{{ environmentError }}</div>
    <template v-if="environmentStatus">
      <div class="reproduction-fact">后端当前阶段：<b>{{ environmentStatus.stage }}</b>；验收结果：<b>{{ environmentStatus.accepted ? '通过' : '未通过' }}</b></div>
      <div v-if="environmentStatus.accepted" class="reproduction-fact">
        复刻后的模型规划：<b>{{ reconstructionPlanReady ? '真实模型建议已采纳且绑定当前复刻清单，可进入后续专项' : environmentStatus.postReconstructionModelPlanStatus === 'PROPOSED' ? '模型已给出建议，尚未采纳；专项仍阻断' : environmentStatus.postReconstructionModelPlanStatus === 'READY' ? '已采纳建议与当前复刻清单不匹配；专项仍阻断' : '待真实模型规划；专项仍阻断' }}</b>
      </div>
      <div v-if="environmentStatus.postReconstructionModelPlanAgentIds?.length" class="reproduction-fact">模型后续建议：{{ environmentStatus.postReconstructionModelPlanAgentIds.map((id) => `#${id}`).join('、') }}</div>
      <div v-if="environmentStatus.reason" class="reproduction-fact">依据 / 阻断原因：{{ environmentStatus.reason }}</div>
      <div v-if="environmentStatus.reverseAgentIds?.length" class="reproduction-fact">逆向与复刻节点：{{ environmentStatus.reverseAgentIds.map((id) => `#${id}`).join('、') }}</div>
      <div v-if="environmentStatus.manifestSha256" class="reproduction-fact mono">复刻清单 SHA-256：{{ environmentStatus.manifestSha256 }}</div>
      <button v-if="environmentStatus.accepted" type="button" class="btn btn-sm btn-emerald" :disabled="planningNext || !run.modelConfigId || runClosed" @click="planNext">
        {{ planningNext ? '模型规划中…' : environmentStatus.postReconstructionModelPlanStatus === 'READY' ? '根据当前复刻环境重新规划（可纳入新 Agent）' : '让模型根据复刻环境提出后续建议' }}
      </button>
      <button v-if="environmentStatus.accepted && environmentStatus.postReconstructionModelPlanStatus === 'PROPOSED'" type="button" class="btn btn-sm btn-primary" :disabled="acceptingPlan || !proposedMessageId || runClosed" @click="acceptPlan">
        {{ acceptingPlan ? '核验并采纳中…' : '核验门禁并采纳模型建议' }}
      </button>
      <p v-if="environmentStatus.postReconstructionModelPlanStatus === 'PROPOSED' && !proposedMessageId" class="conversation-warning">后端尚未返回可验证的建议消息编号；不能直接采纳，请刷新记录。</p>
      <p v-if="environmentStatus.accepted && !run.modelConfigId" class="conversation-warning">复刻已验收，但任务未绑定大模型，不能声称模型已完成后续规划。</p>
      <p v-if="!environmentStatus.accepted" class="conversation-warning">复刻尚未验收通过，后续专项模型规划被阻止；请先完成真实逆向产物和环境清单校验。</p>
    </template>
  </section>

  <section class="glass-card conversation-panel">
    <header class="conversation-head">
      <div>
        <h3><MessageSquareText :size="17" /> 与大模型对话并调配智能体</h3>
        <p>用自然语言补充任务方向。模型根据当前授权范围、已有 DAG 与真实状态提出建议；只有真实模型响应才标为“模型已回复”。</p>
      </div>
      <button type="button" class="btn btn-sm" :disabled="loading" @click="load"><RefreshCw :size="13" /> 刷新记录</button>
    </header>

    <div v-if="!run.modelConfigId" class="conversation-warning">本任务未绑定大模型。请先在任务顶部的“模型与代理”中选择并验证模型；仅录入文本不会产生模型回复。</div>
    <div v-if="error" class="conversation-error">{{ error }}</div>
    <div v-if="notice" class="conversation-notice">{{ notice }}</div>
    <div v-if="lastWarnings.length" class="conversation-warning"><div v-for="(warning, index) in lastWarnings" :key="index">{{ warning }}</div></div>

    <div class="conversation-history" aria-label="任务对话历史">
      <p v-if="loading" class="muted">正在读取持久化对话记录…</p>
      <p v-else-if="messages.length === 0" class="muted">暂无对话。输入本次任务的下一步要求，模型会在已有授权与门禁内提出智能体调配建议。</p>
      <article v-for="message in messages" :key="message.id" class="conversation-message" :class="message.role.toLowerCase()">
        <div class="message-meta">
          <b>{{ message.role === 'USER' ? '操作员' : message.role === 'ASSISTANT' ? '大模型' : '系统' }}</b>
          <span class="pill" :class="message.status === 'RESPONDED' ? 'pill-emerald' : message.status === 'FAILED' ? 'pill-red' : 'pill-cyan'">{{ statusLabel(message.status) }}</span>
          <span v-if="message.source === 'PRELAUNCH'" class="pill pill-slate">发起前规划 · 服务端验证</span>
          <span v-if="message.modelName" class="muted">{{ message.modelName }}</span>
          <time class="muted">{{ message.createdAt?.replace('T', ' ').slice(0, 19) }}</time>
        </div>
        <div class="message-content">{{ message.content }}</div>
        <div v-if="message.agentIds?.length" class="message-agent-ids">涉及：{{ message.agentIds.map((id) => `#${id}`).join('、') }}</div>
      </article>
    </div>

    <div v-if="lastStatus" class="last-result">
      <span :class="lastStatus === 'RESPONDED' ? 'ok' : 'failed'">{{ statusLabel(lastStatus) }}</span>
      <span v-if="lastProposed.length">建议 {{ lastProposed.map((id) => `#${id}`).join('、') }}</span>
      <span v-if="lastApplied.length">已加入候选 {{ lastApplied.map((id) => `#${id}`).join('、') }}</span>
      <span v-if="lastDispatched.length">已派发（未验收完成）{{ lastDispatched.map((id) => `#${id}`).join('、') }}</span>
      <span v-if="lastPlanStatus">规划状态：{{ lastPlanStatus }}</span>
    </div>

    <label class="draft-label" for="mission-conversation-input">向模型说明下一步任务</label>
    <textarea id="mission-conversation-input" v-model="draft" class="textarea" rows="4" maxlength="4000"
      placeholder="例如：先核对侦察产物；如为题目环境，按阶段复刻服务和依赖，记录真实复刻证据后再选择后续智能体。"
      :disabled="sending || runClosed"></textarea>
    <div class="conversation-send-row">
      <label class="auto-apply"><input type="checkbox" v-model="autoApply" :disabled="sending" /> 模型成功回复后，按现有范围和门禁加入调度候选（不等于执行）</label>
      <button type="button" class="btn btn-primary" :disabled="!canSend || !run.modelConfigId" @click="send"><Send :size="14" /> {{ sending ? '模型处理中…' : '发送给模型' }}</button>
    </div>
    <div class="conversation-guard"><ShieldCheck :size="13" /> 建议与实际执行分开记录；模型不能扩大授权范围、跳过依赖或替代真实产物和复刻验收。</div>
  </section>

  <section class="glass-card custom-runtime-panel">
    <header class="conversation-head">
      <div>
        <h3><PlusCircle :size="16" /> 运行中加入自定义智能体</h3>
        <p>从已保存的定义中选取，后端会把定义快照加入当前任务；不会因加入而自动认定其已执行。</p>
      </div>
      <button v-if="store.isAdmin" type="button" class="btn btn-sm" @click="showCustomEditor = !showCustomEditor">{{ showCustomEditor ? '收起定义编辑' : '创建/编辑智能体' }}</button>
    </header>
    <CustomAgentsPanel v-if="showCustomEditor && store.isAdmin" @changed="load" />
    <p v-if="addableDefinitions.length === 0" class="muted">没有可加入的已启用自定义智能体；可由管理员先创建定义。</p>
    <div v-else class="custom-runtime-grid">
      <div v-for="definition in addableDefinitions" :key="definition.id" class="custom-runtime-item">
        <strong>#{{ definition.agentId }} {{ definition.name }}</strong>
        <span class="muted">{{ definition.phase }} · {{ definition.role }}</span>
        <span class="muted">依赖：{{ definition.dependsOnIds.length ? definition.dependsOnIds.map((id) => `#${id}`).join('、') : '无' }}</span>
        <button type="button" class="btn btn-sm btn-emerald" :disabled="addingId !== null || runClosed" @click="addCustom(definition)">
          {{ addingId === definition.id ? '加入中…' : '加入当前任务' }}
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.conversation-panel, .custom-runtime-panel, .reproduction-panel { padding: 17px; margin-bottom: 14px; }
.conversation-head { display: flex; justify-content: space-between; align-items: start; gap: 12px; flex-wrap: wrap; }
.conversation-head h3 { display: flex; align-items: center; gap: 7px; margin: 0; font-size: 15px; color: var(--text-primary); }
.conversation-head p, .muted { margin: 5px 0; color: var(--text-muted); font-size: 12px; }
.conversation-warning, .conversation-error, .conversation-notice { padding: 9px 11px; margin: 10px 0; border-radius: 8px; font-size: 12px; white-space: pre-wrap; }
.conversation-warning { border: 1px solid rgba(245, 158, 11, .4); color: #fbbf24; background: rgba(245, 158, 11, .09); }
.conversation-error { border: 1px solid rgba(239, 68, 68, .4); color: #f87171; background: rgba(239, 68, 68, .08); }
.conversation-notice { border: 1px solid rgba(16, 185, 129, .4); color: #34d399; background: rgba(16, 185, 129, .08); }
.conversation-history { max-height: 380px; overflow: auto; margin: 12px 0; padding: 10px; border: 1px solid var(--border-subtle); border-radius: 9px; background: var(--bg-elevated); }
.conversation-message { margin: 9px 0; padding: 10px 12px; border-radius: 9px; border: 1px solid var(--border-subtle); max-width: 94%; }
.conversation-message.user { margin-left: auto; background: rgba(56, 189, 248, .08); }
.conversation-message.assistant { background: rgba(16, 185, 129, .07); }
.message-meta { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; font-size: 11px; }
.message-content { margin-top: 7px; white-space: pre-wrap; overflow-wrap: anywhere; font-size: 13px; line-height: 1.6; }
.message-agent-ids { margin-top: 6px; color: var(--accent-cyan); font-size: 11px; }
.last-result { display: flex; gap: 10px; flex-wrap: wrap; font-size: 12px; margin: 9px 0; }
.last-result .ok { color: #34d399; } .last-result .failed { color: #fbbf24; }
.draft-label { display: block; font-size: 12px; margin: 8px 0 5px; color: var(--text-secondary); }
.conversation-send-row { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-top: 9px; }
.auto-apply { display: flex; gap: 7px; align-items: center; color: var(--text-secondary); font-size: 12px; }
.conversation-guard { display: flex; gap: 6px; align-items: center; margin-top: 10px; color: var(--text-muted); font-size: 11px; }
.custom-runtime-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(250px, 1fr)); gap: 9px; margin-top: 12px; }
.custom-runtime-item { display: flex; flex-direction: column; gap: 5px; border: 1px solid var(--border-subtle); border-radius: 8px; padding: 11px; font-size: 12px; }
.custom-runtime-item .btn { align-self: flex-start; margin-top: 5px; }
.reproduction-steps { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 7px; margin: 12px 0; }
.reproduction-steps span { border: 1px solid var(--border-subtle); background: var(--bg-elevated); border-radius: 8px; padding: 8px; text-align: center; font-size: 11.5px; color: var(--text-secondary); }
.reproduction-fact { color: var(--text-secondary); font-size: 12px; line-height: 1.55; margin: 5px 0; overflow-wrap: anywhere; }
@media (max-width: 720px) { .reproduction-steps { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
