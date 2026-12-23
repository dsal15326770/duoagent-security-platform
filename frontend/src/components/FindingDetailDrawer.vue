<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Check, CheckCircle2, Copy, Edit3, FileCode2, Globe, Link2, Send, ShieldAlert, Terminal, X } from 'lucide-vue-next'
import type { SecurityFinding } from '@/types'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import SeverityBadge from './SeverityBadge.vue'
import { agentNameZh, categoryZh, cleanRunNameZh, qaStatusZh, teamZh, verificationStatusZh } from '@/utils/zhMap'

const props = defineProps<{
  finding: SecurityFinding
}>()
const router = useRouter()
const store = usePlatformStore()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'updated', finding: SecurityFinding): void
}>()

const saving = ref(false)
const errorMsg = ref('')
const editingRepro = ref(false)
const copiedKey = ref('')
const reviewingQa = ref(false)
const qaReviewComment = ref('')

const statusVal = ref(props.finding.status)
const qaVal = ref(props.finding.qaStatus)
const remediationVal = ref(props.finding.remediation || '')
const verificationStatusVal = ref(props.finding.verificationStatus || 'RECORDED')
const verificationPayloadVal = ref(props.finding.verificationPayload || '')
const reproductionStepsVal = ref(props.finding.reproductionSteps || '')
const requestSnapshotVal = ref(props.finding.requestSnapshot || '')
const responseSnapshotVal = ref(props.finding.responseSnapshot || '')
const reproductionCurlVal = ref(props.finding.reproductionCurl || '')
const reproductionPrerequisitesVal = ref(props.finding.reproductionPrerequisites || '')
const expectedResultVal = ref(props.finding.expectedResult || '')
const observedResultVal = ref(props.finding.observedResult || '')
const cleanupStepsVal = ref(props.finding.cleanupSteps || '')

watch(
  () => props.finding,
  (f) => {
    statusVal.value = f.status
    qaVal.value = f.qaStatus
    remediationVal.value = f.remediation || ''
    verificationStatusVal.value = f.verificationStatus || 'RECORDED'
    verificationPayloadVal.value = f.verificationPayload || ''
    reproductionStepsVal.value = f.reproductionSteps || ''
    requestSnapshotVal.value = f.requestSnapshot || ''
    responseSnapshotVal.value = f.responseSnapshot || ''
    reproductionCurlVal.value = f.reproductionCurl || ''
    reproductionPrerequisitesVal.value = f.reproductionPrerequisites || ''
    expectedResultVal.value = f.expectedResult || ''
    observedResultVal.value = f.observedResult || ''
    cleanupStepsVal.value = f.cleanupSteps || ''
    editingRepro.value = false
    qaReviewComment.value = ''
  }
)

const hasCompleteRepro = computed(
  () => props.finding.reproductionQualityStatus === 'COMPLETE' || Boolean(
    verificationPayloadVal.value.trim() && reproductionPrerequisitesVal.value.trim()
      && reproductionStepsVal.value.trim() && requestSnapshotVal.value.trim()
      && responseSnapshotVal.value.trim() && expectedResultVal.value.trim()
      && observedResultVal.value.trim() && cleanupStepsVal.value.trim()
  )
)

const replayEligible = computed(() => (
  props.finding.reproductionQualityStatus === 'COMPLETE'
    && props.finding.verificationStatus === 'VERIFIED'
    && props.finding.qaStatus === 'APPROVED'
    && Boolean(props.finding.qaReviewerUserId && props.finding.qaReviewedAt)
    && props.finding.qaReviewerUserId !== props.finding.qaReviewedRunOwnerUserId
    && props.finding.status !== 'FALSE_POSITIVE'
))

function copyBlock(key: string, text?: string | null) {
  if (!text) return
  navigator.clipboard?.writeText(text)
  copiedKey.value = key
  setTimeout(() => {
    if (copiedKey.value === key) copiedKey.value = ''
  }, 1800)
}

function openReplayLab() {
  router.push({
    path: '/findings',
    query: {
      tab: 'payloads',
      runId: String(props.finding.runId),
      findingId: String(props.finding.id)
    }
  })
  emit('close')
}

async function saveUpdate() {
  saving.value = true
  errorMsg.value = ''
  try {
    const updated = await api.updateFinding(props.finding.id, {
      status: statusVal.value,
      remediation: remediationVal.value,
      verificationPayload: verificationPayloadVal.value,
      reproductionSteps: reproductionStepsVal.value,
      requestSnapshot: requestSnapshotVal.value,
      responseSnapshot: responseSnapshotVal.value,
      reproductionCurl: reproductionCurlVal.value,
      reproductionPrerequisites: reproductionPrerequisitesVal.value,
      expectedResult: expectedResultVal.value,
      observedResult: observedResultVal.value,
      cleanupSteps: cleanupStepsVal.value
    })
    emit('updated', updated)
    emit('close')
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '保存失败'
  } finally {
    saving.value = false
  }
}

async function submitQaReview(decision: 'APPROVED' | 'REJECTED') {
  if (qaReviewComment.value.trim().length < 10) {
    errorMsg.value = '请填写至少 10 个字符的独立复核依据。'
    return
  }
  reviewingQa.value = true
  errorMsg.value = ''
  try {
    const updated = await api.reviewFindingQa(props.finding.id, {
      decision,
      comment: qaReviewComment.value.trim()
    })
    emit('updated', updated)
    qaReviewComment.value = ''
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '独立 QA 复核失败'
  } finally {
    reviewingQa.value = false
  }
}
</script>

<template>
  <div class="drawer-overlay" @click.self="emit('close')">
    <div class="drawer-panel">
      <div class="drawer-header">
        <div>
          <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">
            <span class="pill pill-cyan mono">{{ finding.findingCode }}</span>
            <span class="pill pill-purple">{{ categoryZh(finding.category) }}</span>
            <SeverityBadge :severity="finding.severity" :cvss="finding.cvssScore" />
            <span class="pill" :class="hasCompleteRepro ? 'pill-emerald' : 'pill-amber'">
              {{ verificationStatusZh(verificationStatusVal) }}
            </span>
          </div>
          <h3 style="margin:8px 0 0;font-size:16px;color:var(--text-primary)">{{ finding.title }}</h3>
        </div>
        <button class="btn btn-sm" @click="emit('close')"><X :size="15" /></button>
      </div>

      <div class="drawer-body">
        <div v-if="errorMsg" class="err-box">{{ errorMsg }}</div>
        <div class="kv-grid">
          <div class="kv-item">
            <label><Link2 :size="13" /> 受影响网址</label>
            <div class="mono val-break" style="color:var(--accent-cyan)">{{ finding.targetUrl }}</div>
          </div>
          <div class="kv-item">
            <label><Globe :size="13" /> 地区分布与地址</label>
            <div>{{ finding.regionName }}（{{ finding.countryName }} · {{ finding.province }} · {{ finding.city }}）· <span class="mono">{{ finding.targetIp || '-' }}</span></div>
          </div>
          <div class="kv-item">
            <label>所属测试批次</label>
            <div>{{ cleanRunNameZh(finding.runName) }} <span class="mono" style="color:var(--text-muted)">({{ finding.runCode }})</span></div>
          </div>
          <div class="kv-item">
            <label>漏洞分类与弱点编号</label>
            <div><span class="pill pill-slate mono">{{ finding.vulnClassId }}</span> {{ finding.vulnClassName }} · <span class="mono">{{ finding.cweId || '-' }}</span></div>
          </div>
          <div class="kv-item">
            <label>接口路径与传参</label>
            <div class="mono">{{ finding.httpMethod }} {{ finding.endpoint }} · {{ finding.paramName || '-' }} [{{ finding.paramType || '-' }}]</div>
          </div>
          <div class="kv-item">
            <label>发现智能体</label>
            <div>#{{ finding.agentId }} {{ agentNameZh(finding.agentId, finding.agentCode) }} <span class="pill pill-slate">{{ teamZh(finding.agentTeam) }}</span></div>
          </div>
          <div class="kv-item">
            <label>共享存储证据路径</label>
            <div class="mono" style="color:var(--accent-emerald)">{{ finding.evidencePaths || 'evidence/' }}</div>
          </div>
          <div class="kv-item">
            <label>检出时间</label>
            <div class="mono">{{ finding.detectedAt?.slice(0, 19).replace('T', ' ') }}</div>
          </div>
        </div>

        <!-- Structured Verification & Reproduction Details (Sanitized QA Evidence) -->
        <div class="section-box repro-section">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:10px;flex-wrap:wrap">
            <div class="section-title" style="margin-bottom:0">
              <FileCode2 :size="14" /> 复现与核验细节（脱敏参数、请求/响应快照与验证步骤）
            </div>
            <div style="display:flex;gap:7px;flex-wrap:wrap">
              <button
                class="btn btn-sm btn-primary"
                :title="replayEligible ? '打开确认 Payload 复现台；不会自动发送' : '可进入复现台查看；未通过 COMPLETE、VERIFIED 与独立 QA APPROVED 门禁时不能发包'"
                @click="openReplayLab"
              >
                <Send :size="12" /> 在 Payload 复现台查看
              </button>
              <button class="btn btn-sm" @click="editingRepro = !editingRepro">
                <Edit3 :size="12" /> {{ editingRepro ? '完成预览' : '编辑复现细节' }}
              </button>
            </div>
          </div>

          <template v-if="!editingRepro">
            <div class="quality-banner" :class="hasCompleteRepro ? 'ok' : 'warn'">
              复现质量：{{ finding.reproductionQualityStatus || '待重新评估' }} · {{ finding.reproductionQualityScore ?? 0 }} 分
              <span v-if="finding.reproductionEvidencePath" class="mono"> · {{ finding.reproductionEvidencePath }} · SHA-256 {{ finding.reproductionEvidenceSha256?.slice(0, 16) }}...</span>
            </div>
            <div class="repro-block">
              <div class="rb-head">
                <span>校验参数与验证样例（脱敏）</span>
                <button v-if="verificationPayloadVal" class="copy-mini" @click="copyBlock('payload', verificationPayloadVal)">
                  <Check v-if="copiedKey === 'payload'" :size="11" />
                  <Copy v-else :size="11" />
                  {{ copiedKey === 'payload' ? '已复制' : '复制' }}
                </button>
              </div>
              <pre class="code-pre mono">{{ verificationPayloadVal || '尚未填写，点击右上角「编辑复现细节」补充脱敏验证参数。' }}</pre>
            </div>

            <div class="repro-block">
              <div class="rb-head"><span>复现前置条件</span></div>
              <pre class="step-pre">{{ reproductionPrerequisitesVal || '尚未填写账号角色、对象状态、版本与环境前置条件。' }}</pre>
            </div>

            <div class="repro-block">
              <div class="rb-head">
                <span>复现与核验步骤</span>
                <button v-if="reproductionStepsVal" class="copy-mini" @click="copyBlock('steps', reproductionStepsVal)">
                  <Check v-if="copiedKey === 'steps'" :size="11" />
                  <Copy v-else :size="11" />
                  {{ copiedKey === 'steps' ? '已复制' : '复制' }}
                </button>
              </div>
              <pre class="step-pre">{{ reproductionStepsVal || '尚未填写复现与核验步骤。' }}</pre>
            </div>

            <div class="repro-block">
              <div class="rb-head">
                <span>脱敏请求快照（Request Snapshot）</span>
                <button v-if="requestSnapshotVal" class="copy-mini" @click="copyBlock('req', requestSnapshotVal)">
                  <Check v-if="copiedKey === 'req'" :size="11" />
                  <Copy v-else :size="11" />
                  {{ copiedKey === 'req' ? '已复制' : '复制' }}
                </button>
              </div>
              <pre class="code-pre mono">{{ requestSnapshotVal || '尚未留存脱敏请求快照。' }}</pre>
            </div>

            <div class="repro-block">
              <div class="rb-head">
                <span>脱敏响应证据（Response Evidence）</span>
                <button v-if="responseSnapshotVal" class="copy-mini" @click="copyBlock('resp', responseSnapshotVal)">
                  <Check v-if="copiedKey === 'resp'" :size="11" />
                  <Copy v-else :size="11" />
                  {{ copiedKey === 'resp' ? '已复制' : '复制' }}
                </button>
              </div>
              <pre class="code-pre mono">{{ responseSnapshotVal || '尚未留存脱敏响应证据。' }}</pre>
            </div>

            <div class="repro-block" v-if="reproductionCurlVal">
              <div class="rb-head">
                <span style="display:flex;align-items:center;gap:4px"><Terminal :size="11" /> 授权复核命令</span>
                <button class="copy-mini" @click="copyBlock('curl', reproductionCurlVal)">
                  <Check v-if="copiedKey === 'curl'" :size="11" />
                  <Copy v-else :size="11" />
                  {{ copiedKey === 'curl' ? '已复制' : '复制命令' }}
                </button>
              </div>
              <pre class="code-pre mono" style="color:var(--accent-emerald)">{{ reproductionCurlVal }}</pre>
            </div>

            <div class="repro-grid">
              <div class="repro-block">
                <div class="rb-head"><span>预期安全结果</span></div>
                <pre class="step-pre">{{ expectedResultVal || '尚未填写。' }}</pre>
              </div>
              <div class="repro-block">
                <div class="rb-head"><span>实际观察结果</span></div>
                <pre class="step-pre">{{ observedResultVal || '尚未填写。' }}</pre>
              </div>
            </div>
            <div class="repro-block">
              <div class="rb-head"><span>清理 / 回滚步骤与清理后验证</span></div>
              <pre class="step-pre">{{ cleanupStepsVal || '尚未填写。' }}</pre>
            </div>
          </template>

          <template v-else>
            <div style="display:flex;flex-direction:column;gap:9px">
              <div class="quality-banner">核验状态由后端完整性检查与独立 QA 自动判定，不能手工跳过。</div>
              <div class="field">
                <label>校验参数与验证样例（脱敏）</label>
                <textarea class="textarea mono" rows="3" v-model="verificationPayloadVal"></textarea>
              </div>
              <div class="field">
                <label>复现前置条件</label>
                <textarea class="textarea" rows="3" v-model="reproductionPrerequisitesVal"></textarea>
              </div>
              <div class="field">
                <label>复现与核验步骤</label>
                <textarea class="textarea" rows="4" v-model="reproductionStepsVal"></textarea>
              </div>
              <div class="field">
                <label>脱敏请求快照</label>
                <textarea class="textarea mono" rows="4" v-model="requestSnapshotVal"></textarea>
              </div>
              <div class="field">
                <label>脱敏响应证据</label>
                <textarea class="textarea mono" rows="4" v-model="responseSnapshotVal"></textarea>
              </div>
              <div class="field">
                <label>授权复核命令（完整复现包必填）</label>
                <textarea class="textarea mono" rows="2" v-model="reproductionCurlVal"></textarea>
              </div>
              <div class="field">
                <label>预期安全结果</label>
                <textarea class="textarea" rows="2" v-model="expectedResultVal"></textarea>
              </div>
              <div class="field">
                <label>实际观察结果</label>
                <textarea class="textarea" rows="2" v-model="observedResultVal"></textarea>
              </div>
              <div class="field">
                <label>清理 / 回滚步骤与清理后验证</label>
                <textarea class="textarea" rows="2" v-model="cleanupStepsVal"></textarea>
              </div>
            </div>
          </template>
        </div>

        <div class="section-box">
          <div class="section-title"><ShieldAlert :size="14" /> 问题描述与风险影响</div>
          <p class="desc-text">{{ finding.description || '无详细描述' }}</p>
          <p v-if="finding.impact" class="impact-text"><strong>业务影响：</strong>{{ finding.impact }}</p>
        </div>

        <div class="section-box">
          <div class="section-title"><CheckCircle2 :size="14" /> 质量复核与整改状态流转</div>
          <div class="form-row">
            <div class="field">
              <label>处置状态</label>
              <select class="select" v-model="statusVal">
                <option value="CONFIRMED">已确认</option>
                <option value="QA_APPROVED">复核通过</option>
                <option value="REMEDIATED">已修复</option>
                <option value="UNVERIFIED">待核实</option>
                <option value="FALSE_POSITIVE">误报排除</option>
              </select>
            </div>
            <div class="field">
              <label>质量复核结论（只读审计状态）</label>
              <div class="quality-banner" :class="qaVal === 'APPROVED' ? 'ok' : 'warn'">
                {{ qaStatusZh(qaVal) }}
                <span v-if="finding.qaReviewerUsername">
                  · 复核人 {{ finding.qaReviewerUsername }}
                  · {{ finding.qaReviewedAt?.slice(0, 19).replace('T', ' ') }}
                </span>
              </div>
            </div>
          </div>
          <div v-if="finding.qaReviewComment" class="field" style="margin-top:10px">
            <label>最近一次独立复核意见</label>
            <div class="quality-banner">{{ finding.qaReviewComment }}</div>
          </div>
          <div v-if="store.isAdmin" class="field" style="margin-top:10px">
            <label>独立 QA 决策（复核账号必须不同于任务所有者）</label>
            <textarea
              class="textarea"
              rows="3"
              v-model="qaReviewComment"
              placeholder="填写证据核对范围、关键响应与同原结论一致/不一致的依据（至少 10 个字符）"
            ></textarea>
            <div style="display:flex;gap:8px;margin-top:8px;flex-wrap:wrap">
              <button class="btn btn-primary" :disabled="reviewingQa" @click="submitQaReview('APPROVED')">
                批准并生成 VERIFIED
              </button>
              <button class="btn" :disabled="reviewingQa" @click="submitQaReview('REJECTED')">
                打回补测
              </button>
            </div>
          </div>
          <div class="field" style="margin-top:10px">
            <label>修复整改建议</label>
            <textarea class="textarea" rows="3" v-model="remediationVal" style="width:100%"></textarea>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:14px">
            <button class="btn" @click="emit('close')">取消</button>
            <button class="btn btn-primary" :disabled="saving" @click="saveUpdate">
              {{ saving ? '保存中...' : '保存修改并同步态势面板' }}
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.drawer-overlay { position: fixed; inset: 0; background: rgba(2, 6, 23, 0.72); backdrop-filter: blur(4px); display: flex; justify-content: flex-end; z-index: 120; }
.drawer-panel { width: 660px; max-width: 96vw; height: 100%; background: var(--bg-panel); border-left: 1px solid var(--border-accent); display: flex; flex-direction: column; }
.drawer-header { display: flex; justify-content: space-between; align-items: flex-start; padding: 16px 20px; border-bottom: 1px solid var(--border-subtle); }
.drawer-body { padding: 16px 20px; overflow-y: auto; display: flex; flex-direction: column; gap: 14px; }
.kv-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.kv-item { background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 10px; padding: 10px 12px; font-size: 12.5px; color: var(--text-primary); }
.kv-item label { display: flex; align-items: center; gap: 5px; color: var(--text-secondary); font-size: 11px; margin-bottom: 4px; }
.val-break { word-break: break-all; }
.section-box { background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 12px; padding: 14px; }
.repro-section { border-color: var(--border-accent); }
.quality-banner { margin-bottom: 10px; padding: 8px 10px; border-radius: 8px; background: rgba(56,189,248,.08); border: 1px solid rgba(56,189,248,.25); color: var(--text-secondary); font-size: 11.5px; }
.quality-banner.ok { background: rgba(16,185,129,.08); border-color: rgba(16,185,129,.35); color: var(--accent-emerald); }
.quality-banner.warn { background: rgba(245,158,11,.08); border-color: rgba(245,158,11,.35); color: var(--sev-medium); }
.repro-grid { display:grid; grid-template-columns:1fr 1fr; gap:10px; }
.err-box { background: rgba(239,68,68,.12); border: 1px solid rgba(239,68,68,.4); color: var(--sev-critical); padding: 8px 10px; border-radius: 8px; font-size: 12px; }
.section-title { display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 700; color: var(--accent-cyan); margin-bottom: 10px; }
.repro-block { margin-bottom: 10px; }
.repro-block:last-child { margin-bottom: 0; }
.rb-head { display: flex; justify-content: space-between; align-items: center; font-size: 11.5px; font-weight: 600; color: var(--text-secondary); margin-bottom: 5px; }
.copy-mini { display: inline-flex; align-items: center; gap: 4px; border: 1px solid var(--border-subtle); background: var(--bg-panel); color: var(--text-secondary); border-radius: 6px; padding: 2px 8px; font-size: 11px; cursor: pointer; }
.copy-mini:hover { border-color: var(--accent-brand); color: var(--accent-cyan); }
.code-pre, .step-pre { margin: 0; padding: 10px 12px; border-radius: 8px; background: var(--bg-panel); border: 1px solid var(--border-subtle); font-size: 11.5px; line-height: 1.55; color: var(--text-primary); white-space: pre-wrap; word-break: break-word; max-height: 180px; overflow: auto; }
.desc-text, .impact-text { font-size: 13px; line-height: 1.6; color: var(--text-secondary); margin: 0 0 8px; white-space: pre-wrap; }
.form-row { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); }
</style>
