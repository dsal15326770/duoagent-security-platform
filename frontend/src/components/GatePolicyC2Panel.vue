<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { CheckCircle2, Copy, Lock, Play, RefreshCw, Save, ShieldCheck, Terminal, XCircle } from 'lucide-vue-next'
import { api } from '@/api/client'
import AuthorizedShellPanel from '@/components/AuthorizedShellPanel.vue'
import type { C2BindingInput, C2OperatorGuide, C2OperatorResult, GateEvaluation, GatePolicy } from '@/types'

const props = defineProps<{ runId: number; engagementMode?: string | null }>()

const policy = ref<GatePolicy | null>(null)
const evaluation = ref<GateEvaluation | null>(null)
const guide = ref<C2OperatorGuide | null>(null)
const busy = ref('')
const errorMsg = ref('')
const notice = ref('')
const c2Result = ref<C2OperatorResult | null>(null)
const copied = ref('')

const form = reactive({
  strategy: 'STRICT',
  independentQaRequired: true,
  deliveryVerifierRequired: true,
  completedAgentEvidenceRequired: true,
  c2InteractiveEnabled: false,
  shellInteractiveEnabled: false,
  allowedC2Commands: ['PING', 'HOST_SUMMARY', 'SLEEP', 'EXIT'] as string[],
  c2CallbackLimit: 10,
  c2ByteLimit: 1048576,
  shellMaxTimeoutSeconds: 300,
  shellMaxOutputBytes: 131072
})

const binding = reactive<C2BindingInput>({
  sessionPath: 'c2-session.json',
  sessionId: '',
  planPath: 'c2-build-plan.json',
  planId: '',
  attestationPath: 'c2-build-attestation.json',
  buildId: '',
  operatorId: ''
})

const command = ref('PING')
const sleepSeconds = ref(60)
const ttlSeconds = ref(300)
const byteAllowance = ref(4096)
const operatorToken = ref('')
const commandId = ref('')
const commandNonce = ref('')
const ackStatus = ref('RECEIVED')
const callbackDelta = ref(0)
const requestBytes = ref(0)
const responseBytes = ref(0)
const killSwitchId = ref('ASSESSMENT_C2_STOP')

const c2ModeAllowed = computed(() => ['AUTHORIZED_RED_TEAM', 'PURPLE_TEAM'].includes(String(props.engagementMode || '').toUpperCase()))
const c2Enabled = computed(() => Boolean(policy.value?.rules?.c2InteractiveEnabled))
const shellEnabled = computed(() => Boolean(policy.value?.rules?.shellInteractiveEnabled))

function syncForm(p: GatePolicy) {
  form.strategy = p.strategy || 'STRICT'
  form.independentQaRequired = p.rules.independentQaRequired
  form.deliveryVerifierRequired = p.rules.deliveryVerifierRequired
  form.completedAgentEvidenceRequired = p.rules.completedAgentEvidenceRequired
  form.c2InteractiveEnabled = p.rules.c2InteractiveEnabled
  form.shellInteractiveEnabled = p.rules.shellInteractiveEnabled ?? false
  form.allowedC2Commands = [...(p.allowedC2Commands || [])]
  form.c2CallbackLimit = p.c2CallbackLimit
  form.c2ByteLimit = p.c2ByteLimit
  form.shellMaxTimeoutSeconds = p.shellMaxTimeoutSeconds ?? 300
  form.shellMaxOutputBytes = p.shellMaxOutputBytes ?? 131072
}

async function load() {
  if (!props.runId) return
  busy.value = 'load'
  errorMsg.value = ''
  try {
    const [p, e, g] = await Promise.all([
      api.getGatePolicy(props.runId),
      api.evaluateGatePolicy(props.runId),
      api.getC2OperatorGuide(props.runId)
    ])
    policy.value = p
    evaluation.value = e
    guide.value = g
    syncForm(p)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '加载门禁/C2 状态失败'
  } finally {
    busy.value = ''
  }
}

async function savePolicy() {
  busy.value = 'policy'
  errorMsg.value = ''
  notice.value = ''
  try {
    const p = await api.updateGatePolicy(props.runId, {
      strategy: form.strategy,
      rules: {
        independentQaRequired: form.independentQaRequired,
        deliveryVerifierRequired: form.deliveryVerifierRequired,
        completedAgentEvidenceRequired: form.completedAgentEvidenceRequired,
        c2InteractiveEnabled: form.c2InteractiveEnabled,
        shellInteractiveEnabled: form.shellInteractiveEnabled
      },
      allowedC2Commands: form.allowedC2Commands,
      c2CallbackLimit: Number(form.c2CallbackLimit),
      c2ByteLimit: Number(form.c2ByteLimit),
      shellMaxTimeoutSeconds: Number(form.shellMaxTimeoutSeconds),
      shellMaxOutputBytes: Number(form.shellMaxOutputBytes)
    })
    policy.value = p
    syncForm(p)
    evaluation.value = await api.evaluateGatePolicy(props.runId)
    guide.value = await api.getC2OperatorGuide(props.runId)
    notice.value = `门禁策略已保存：${p.strategy} · SHA-256 ${p.sha256.slice(0, 16)}...`
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '保存门禁策略失败'
  } finally {
    busy.value = ''
  }
}

async function evaluate() {
  busy.value = 'evaluate'
  errorMsg.value = ''
  try {
    evaluation.value = await api.evaluateGatePolicy(props.runId)
    notice.value = evaluation.value.overallPass ? '当前策略的全部必需门禁已通过' : `仍有阻断项：${evaluation.value.blockingGateIds.join(', ')}`
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '门禁评估失败'
  } finally {
    busy.value = ''
  }
}

function toggleCommand(value: string) {
  const set = new Set(form.allowedC2Commands)
  if (set.has(value)) set.delete(value)
  else set.add(value)
  form.allowedC2Commands = Array.from(set)
}

function validateBinding(): boolean {
  if (!binding.sessionId.trim() || !binding.planId.trim() || !binding.buildId.trim() || !binding.operatorId.trim()) {
    errorMsg.value = '请完整填写 sessionId、planId、buildId 和 approved operatorId'
    return false
  }
  return true
}

async function runC2(action: 'inspect' | 'enqueue' | 'status' | 'ack' | 'cancel' | 'stop' | 'export') {
  errorMsg.value = ''
  notice.value = ''
  if (!c2Enabled.value) {
    errorMsg.value = '请先保存门禁策略并显式启用 C2 交互'
    return
  }
  if (['inspect', 'enqueue'].includes(action) && !validateBinding()) return
  busy.value = `c2-${action}`
  try {
    let result: C2OperatorResult
    if (action === 'inspect') {
      result = await api.inspectC2Binding(props.runId, { ...binding })
    } else if (action === 'enqueue') {
      if (operatorToken.value.length < 16) throw new Error('瞬态操作员令牌至少 16 个字符')
      result = await api.enqueueC2Command(props.runId, {
        binding: { ...binding },
        command: command.value,
        sleepSeconds: command.value === 'SLEEP' ? Number(sleepSeconds.value) : undefined,
        ttlSeconds: Number(ttlSeconds.value),
        byteAllowance: Number(byteAllowance.value),
        operatorToken: operatorToken.value
      })
      commandId.value = String(result.command_id || result.commandId || commandId.value)
      commandNonce.value = String(result.nonce || commandNonce.value)
    } else if (action === 'ack') {
      if (operatorToken.value.length < 16) throw new Error('录入回执时仍需同一瞬态操作员令牌')
      result = await api.acknowledgeC2Command(props.runId, {
        commandId: commandId.value,
        operatorId: binding.operatorId,
        nonce: commandNonce.value,
        status: ackStatus.value,
        callbackDelta: Number(callbackDelta.value),
        requestBytes: Number(requestBytes.value),
        responseBytes: Number(responseBytes.value),
        operatorToken: operatorToken.value
      })
    } else if (action === 'cancel') {
      result = await api.c2QueueAction(props.runId, {
        action: 'CANCEL', commandId: commandId.value, operatorId: binding.operatorId, nonce: commandNonce.value
      })
    } else if (action === 'stop') {
      result = await api.c2QueueAction(props.runId, {
        action: 'STOP', sessionId: binding.sessionId, operatorId: binding.operatorId, killSwitchId: killSwitchId.value
      })
    } else if (action === 'export') {
      if (operatorToken.value.length < 16) throw new Error('导出认证信封时需重新输入同一瞬态操作员令牌')
      result = await api.c2QueueAction(props.runId, {
        action: 'EXPORT_NEXT', sessionId: binding.sessionId, commandId: commandId.value,
        operatorToken: operatorToken.value
      })
    } else {
      result = await api.c2QueueAction(props.runId, { action: 'STATUS', sessionId: binding.sessionId || undefined })
    }
    c2Result.value = result
    notice.value = `C2 ${action.toUpperCase()} 已完成；executionPerformed=${String(result.executionPerformed)}，networkListenerStarted=${String(result.networkListenerStarted)}`
    guide.value = await api.getC2OperatorGuide(props.runId)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || `C2 ${action} 操作失败`
  } finally {
    if (action === 'enqueue' || action === 'ack' || action === 'export') operatorToken.value = ''
    busy.value = ''
  }
}

function copyText(key: string, value: string) {
  navigator.clipboard?.writeText(value)
  copied.value = key
  setTimeout(() => { if (copied.value === key) copied.value = '' }, 1500)
}

onMounted(load)
watch(() => props.runId, load)
watch(() => form.c2InteractiveEnabled, (enabled) => {
  if (!enabled) form.shellInteractiveEnabled = false
})
</script>

<template>
  <div class="policy-c2-wrap">
    <div v-if="errorMsg" class="msg err">{{ errorMsg }}</div>
    <div v-if="notice" class="msg ok">{{ notice }}</div>

    <div class="two-col">
      <section class="panel">
        <div class="panel-head">
          <div>
            <h3><ShieldCheck :size="15" /> 每任务门禁开放策略</h3>
            <p>可按需求调整 QA、Agent 产物和交付校验；授权范围、复现证据、非运行态与目标达成门禁不可绕过。</p>
          </div>
          <button class="btn btn-sm" :disabled="Boolean(busy)" @click="load"><RefreshCw :size="12" /> 刷新</button>
        </div>

        <div class="field-grid">
          <label class="field">策略模板
            <select class="select" v-model="form.strategy">
              <option value="STRICT">STRICT · QA + 产物 + Delivery 全阻断</option>
              <option value="BALANCED">BALANCED · 保留 QA/产物，Delivery 可选</option>
              <option value="CUSTOM">CUSTOM · 自定义可调门禁</option>
            </select>
          </label>
          <div class="field mono">策略文件
            <div class="readonly">{{ policy?.path || 'governance/gate-policy.json' }}</div>
          </div>
        </div>

        <div class="rule-list">
          <label v-for="item in [
            ['authorizationScopeRequired', '授权编号、范围与主目标匹配'],
            ['reproductionPacketRequired', '每个问题完整复现包与 SHA-256'],
            ['noRunningAgentsRequired', '无运行中/待执行 Agent'],
            ['objectiveAchievementRequiresPass', '目标达成必须通过门禁'],
            ['c2ApprovalRequired', 'C2 操作必须绑定授权任务与审批'],
            ['shellAuthorizationRequired', '每条 Shell 命令必须确认授权并留存证据']
          ]" :key="item[0]" class="rule protected">
            <input type="checkbox" checked disabled /><Lock :size="12" /> {{ item[1] }} <span>不可关闭</span>
          </label>
          <label class="rule"><input type="checkbox" v-model="form.completedAgentEvidenceRequired" /> 已完成 Agent 必须有非占位真实产物</label>
          <label class="rule"><input type="checkbox" v-model="form.independentQaRequired" /> 所有安全问题必须通过独立 QA</label>
          <label class="rule"><input type="checkbox" v-model="form.deliveryVerifierRequired" /> 最近一次 delivery / pre-report 校验必须通过</label>
          <label class="rule" :class="{ disabled: !c2ModeAllowed }">
            <input type="checkbox" v-model="form.c2InteractiveEnabled" :disabled="!c2ModeAllowed" />
            开放受控 C2 操作员交互（仅授权红队/紫队）
          </label>
          <label class="rule" :class="{ disabled: !c2ModeAllowed || !form.c2InteractiveEnabled }">
            <input type="checkbox" v-model="form.shellInteractiveEnabled" :disabled="!c2ModeAllowed || !form.c2InteractiveEnabled" />
            开放授权交互式 Shell（客户端节点真实执行，命令与输出持久化）
          </label>
        </div>

        <div class="c2-policy-mini" v-if="form.c2InteractiveEnabled">
          <div class="mono small">固定命令白名单</div>
          <div class="chips">
            <label v-for="cmd in ['PING', 'HOST_SUMMARY', 'SLEEP', 'EXIT']" :key="cmd" class="chip">
              <input type="checkbox" :checked="form.allowedC2Commands.includes(cmd)" @change="toggleCommand(cmd)" /> {{ cmd }}
            </label>
          </div>
          <div class="field-grid">
            <label class="field">Callback 预算<input class="input mono" type="number" min="1" max="50" v-model.number="form.c2CallbackLimit" /></label>
            <label class="field">字节预算<input class="input mono" type="number" min="1024" max="5242880" v-model.number="form.c2ByteLimit" /></label>
            <label class="field">Shell 最大超时（秒）<input class="input mono" type="number" min="1" max="1800" v-model.number="form.shellMaxTimeoutSeconds" /></label>
            <label class="field">Shell 最大输出（字节）<input class="input mono" type="number" min="1024" max="262144" v-model.number="form.shellMaxOutputBytes" /></label>
          </div>
        </div>

        <div class="actions">
          <button class="btn btn-primary" :disabled="Boolean(busy)" @click="savePolicy"><Save :size="12" /> 保存策略</button>
          <button class="btn" :disabled="Boolean(busy)" @click="evaluate"><Play :size="12" /> 立即评估</button>
          <span v-if="policy" class="mono hash">SHA-256 {{ policy.sha256?.slice(0, 20) }}...</span>
        </div>

        <div v-if="evaluation" class="gate-results">
          <div class="eval-head">
            <b>当前评估</b>
            <span class="pill" :class="evaluation.overallPass ? 'pill-emerald' : 'pill-amber'">{{ evaluation.overallPass ? '全部必需门禁通过' : '存在阻断项' }}</span>
          </div>
          <div v-for="g in evaluation.gates" :key="g.id" class="gate-row">
            <CheckCircle2 v-if="g.pass" :size="14" color="#10b981" />
            <XCircle v-else :size="14" color="#f59e0b" />
            <div><b class="mono">{{ g.id }}</b><small>{{ g.reason }}</small></div>
            <span>{{ g.required ? '阻断' : '观察' }}<template v-if="g.protected"> · 锁定</template></span>
          </div>
        </div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <div>
            <h3><Terminal :size="15" /> C2 交互操作台</h3>
            <p>上半部分保留可审计 canary 队列；下半部分提供绑定授权任务和 HMAC 客户端节点的真实命令级 Shell，可查看 stdout、stderr、退出码与证据哈希。</p>
          </div>
          <span class="pill" :class="c2Enabled ? 'pill-emerald' : 'pill-slate'">{{ c2Enabled ? '已开放' : '未开放' }}</span>
        </div>

        <div v-if="guide" class="guide">
          <div v-for="s in guide.steps" :key="s.step" class="guide-step"><b>{{ s.step }}. {{ s.title }}</b><span>{{ s.detail }}</span></div>
        </div>

        <div class="artifact-grid" v-if="guide">
          <span v-for="(exists, name) in guide.artifactPresence" :key="name" :class="exists ? 'present' : 'missing'" class="artifact mono">
            {{ exists ? '✓' : '○' }} {{ name }}
          </span>
        </div>

        <div class="binding-grid">
          <label>Session 文件<input class="input mono" v-model="binding.sessionPath" /></label>
          <label>Session ID<input class="input mono" v-model="binding.sessionId" placeholder="C2-..." /></label>
          <label>Plan 文件<input class="input mono" v-model="binding.planPath" /></label>
          <label>Plan ID<input class="input mono" v-model="binding.planId" placeholder="C2PLAN-..." /></label>
          <label>Attestation 文件<input class="input mono" v-model="binding.attestationPath" /></label>
          <label>Build ID<input class="input mono" v-model="binding.buildId" placeholder="C2BUILD-..." /></label>
          <label class="wide">Approved Operator ID<input class="input mono" v-model="binding.operatorId" placeholder="必须与 policy approved_by 完全一致" /></label>
        </div>

        <div class="command-box">
          <label>命令<select class="select" v-model="command"><option v-for="cmd in form.allowedC2Commands" :key="cmd">{{ cmd }}</option></select></label>
          <label v-if="command === 'SLEEP'">Sleep 秒数<input class="input mono" type="number" v-model.number="sleepSeconds" /></label>
          <label>TTL 秒<input class="input mono" type="number" min="1" max="900" v-model.number="ttlSeconds" /></label>
          <label>字节额度<input class="input mono" type="number" min="0" max="65536" v-model.number="byteAllowance" /></label>
          <label class="wide">瞬态操作员令牌（提交后立即清空，不持久化）<input class="input mono" type="password" v-model="operatorToken" autocomplete="new-password" /></label>
        </div>
        <p class="small">签名入队、导出认证信封和写入回执都需要重新输入同一令牌；令牌只进入本次子进程环境，不写入数据库、日志或响应。</p>

        <div class="actions">
          <button class="btn" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('inspect')">1. 只读 Inspect</button>
          <button class="btn btn-primary" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('enqueue')">2. 签名入队</button>
          <button class="btn" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('status')">查看状态</button>
          <button class="btn" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('export')">导出下一信封</button>
        </div>

        <div class="receipt-box">
          <div class="field-grid">
            <label class="field">Command ID<input class="input mono" v-model="commandId" /></label>
            <label class="field">Nonce<input class="input mono" v-model="commandNonce" /></label>
            <label class="field">回执状态<select class="select" v-model="ackStatus"><option>RECEIVED</option><option>COMPLETED</option><option>REJECTED</option><option>FAILED</option></select></label>
            <label class="field">Callback 增量<input class="input mono" type="number" min="0" max="2" v-model.number="callbackDelta" /></label>
            <label class="field">请求字节<input class="input mono" type="number" v-model.number="requestBytes" /></label>
            <label class="field">响应字节<input class="input mono" type="number" v-model.number="responseBytes" /></label>
          </div>
          <div class="actions">
            <button class="btn btn-emerald" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('ack')">3. 写入回执</button>
            <button class="btn" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('cancel')">取消命令</button>
            <input class="input mono kill" v-model="killSwitchId" />
            <button class="btn btn-danger" :disabled="Boolean(busy) || !c2Enabled" @click="runC2('stop')">STOP 冻结会话</button>
          </div>
        </div>

        <div v-if="c2Result" class="result-block">
          <div class="result-head"><b>最近一次结构化结果</b><button class="copy-btn" @click="copyText('result', JSON.stringify(c2Result, null, 2))"><Copy :size="11" /> {{ copied === 'result' ? '已复制' : '复制' }}</button></div>
          <pre class="mono">{{ JSON.stringify(c2Result, null, 2) }}</pre>
        </div>

        <AuthorizedShellPanel
          v-if="c2ModeAllowed"
          :run-id="runId"
          :enabled="shellEnabled"
          :max-timeout-seconds="policy?.shellMaxTimeoutSeconds || 300"
          :max-output-bytes="policy?.shellMaxOutputBytes || 131072"
        />
      </section>
    </div>
  </div>
</template>

<style scoped>
.policy-c2-wrap{display:flex;flex-direction:column;gap:10px}.two-col{display:grid;grid-template-columns:1fr 1fr;gap:12px}.panel{background:var(--bg-elevated);border:1px solid var(--border-subtle);border-radius:12px;padding:14px;min-width:0}.panel-head{display:flex;justify-content:space-between;gap:10px;align-items:flex-start;margin-bottom:12px}.panel h3{display:flex;align-items:center;gap:6px;margin:0;color:var(--accent-cyan);font-size:13px}.panel p{margin:4px 0 0;color:var(--text-muted);font-size:11.5px;line-height:1.5}.field-grid,.binding-grid,.command-box{display:grid;grid-template-columns:1fr 1fr;gap:8px}.field,.binding-grid label,.command-box label{display:flex;flex-direction:column;gap:4px;color:var(--text-secondary);font-size:11.5px}.wide{grid-column:1/-1}.readonly{padding:8px;border:1px solid var(--border-subtle);border-radius:7px;color:var(--text-muted)}.rule-list{display:flex;flex-direction:column;gap:6px;margin:10px 0}.rule{display:flex;align-items:center;gap:7px;padding:7px 8px;border:1px solid var(--border-subtle);border-radius:8px;font-size:11.5px;color:var(--text-secondary)}.rule.protected{background:rgba(56,189,248,.05)}.rule span{margin-left:auto;color:var(--text-muted);font-size:10.5px}.rule.disabled{opacity:.55}.actions{display:flex;align-items:center;gap:7px;flex-wrap:wrap;margin-top:10px}.hash{margin-left:auto;font-size:10.5px;color:var(--text-muted)}.msg{padding:8px 10px;border-radius:8px;font-size:12px}.msg.err{background:rgba(239,68,68,.12);border:1px solid rgba(239,68,68,.4);color:var(--sev-critical)}.msg.ok{background:rgba(16,185,129,.1);border:1px solid rgba(16,185,129,.35);color:var(--accent-emerald)}.c2-policy-mini,.receipt-box{margin-top:10px;padding:10px;border-radius:9px;background:var(--bg-panel);border:1px solid var(--border-subtle)}.chips{display:flex;gap:6px;flex-wrap:wrap;margin:6px 0}.chip{padding:4px 7px;border:1px solid var(--border-subtle);border-radius:6px;font-size:10.5px}.small{font-size:10.5px;color:var(--text-muted)}.eval-head{display:flex;justify-content:space-between;align-items:center;margin:12px 0 6px}.gate-row{display:grid;grid-template-columns:16px 1fr auto;gap:7px;align-items:start;padding:7px;border-top:1px solid var(--border-subtle);font-size:10.5px}.gate-row small{display:block;color:var(--text-muted);margin-top:2px}.gate-row>span{color:var(--text-muted)}.guide{display:flex;flex-direction:column;gap:5px}.guide-step{display:grid;grid-template-columns:120px 1fr;gap:8px;font-size:10.8px}.guide-step b{color:var(--text-primary)}.guide-step span{color:var(--text-muted)}.artifact-grid{display:flex;gap:5px;flex-wrap:wrap;margin:10px 0}.artifact{font-size:9.5px;padding:3px 5px;border-radius:5px;border:1px solid var(--border-subtle)}.artifact.present{color:var(--accent-emerald)}.artifact.missing{color:var(--text-muted)}.command-box{grid-template-columns:repeat(4,1fr);margin-top:10px}.kill{max-width:180px}.result-block{margin-top:10px;border:1px solid var(--border-subtle);border-radius:9px;overflow:hidden}.result-head{display:flex;justify-content:space-between;padding:7px 9px;background:var(--bg-panel);font-size:11px}.result-block pre{margin:0;padding:9px;max-height:240px;overflow:auto;font-size:10.5px;white-space:pre-wrap;word-break:break-word}.copy-btn{display:flex;align-items:center;gap:3px;border:0;background:transparent;color:var(--accent-cyan);cursor:pointer;font-size:10px}.btn-danger{color:var(--sev-critical);border-color:rgba(239,68,68,.4)}
@media(max-width:1200px){.two-col{grid-template-columns:1fr}}@media(max-width:700px){.field-grid,.binding-grid,.command-box{grid-template-columns:1fr}.wide{grid-column:auto}.guide-step{grid-template-columns:1fr}}
</style>
