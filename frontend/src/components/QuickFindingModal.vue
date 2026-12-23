<script setup lang="ts">
import { ref, watch } from 'vue'
import { FileCode2, Sparkles, X } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import { AGENT_NAME_ZH, PARAM_TYPE_ZH, cleanRunNameZh } from '@/utils/zhMap'

const props = defineProps<{
  defaultRunId?: number | null
  defaultAgentId?: number | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'created'): void
}>()

const store = usePlatformStore()
const submitting = ref(false)
const errorMsg = ref('')

const initialRunId = props.defaultRunId || store.selectedRunId || (store.runs[0]?.run.id ?? null)
const initialRun = store.runs.find((r) => r.run.id === initialRunId)?.run

const form = ref({
  runId: initialRunId,
  category: 'VULN',
  title: '',
  severity: 'HIGH',
  cvssScore: 8.2,
  vulnClassId: 'S01',
  cweId: 'CWE-89',
  targetUrl: initialRun?.targetUrl || '',
  httpMethod: 'POST',
  paramName: 'keyword',
  paramType: 'POST-JSON',
  regionKey: store.geoPresets.find((g) => g.regionName === initialRun?.regionName)?.key || 'CN-SH',
  targetIp: initialRun?.targetIp || '',
  agentId: props.defaultAgentId ?? null,
  description: '',
  remediation: '',
  verificationPayload: '',
  reproductionSteps: '',
  requestSnapshot: '',
  responseSnapshot: '',
  reproductionCurl: '',
  reproductionPrerequisites: '',
  expectedResult: '',
  observedResult: '',
  cleanupSteps: '',
  verificationStatus: 'RECORDED'
})

function fillSanitizedTemplate() {
  let host = 'target.authorized.local'
  let path = '/api/v1/endpoint'
  try {
    const u = new URL(form.value.targetUrl)
    host = u.host || host
    path = u.pathname || path
  } catch {
    // keep defaults
  }
  const method = form.value.httpMethod || 'POST'
  const param = form.value.paramName || 'inputParam'
  const paramType = form.value.paramType || 'POST-JSON'
  form.value.verificationPayload = `参数位置: ${paramType} -> \`${param}\`\n实际核验输入（必须替换下一行模板并保留必要转义）:\n${param}=<PASTE_ACTUAL_REDACTED_PAYLOAD>\n对照输入: ${param}=<PASTE_BASELINE_VALUE>`
  form.value.reproductionPrerequisites = `授权范围: ${host}${path}；测试账号角色: <PASTE_ROLE_NOT_SECRET>；所需状态/对象: <PASTE_OBJECT_STATE>；执行环境: 隔离复测环境。`
  form.value.reproductionSteps = `1. 核对 scope.json 的目标、时间窗和允许动作，确认 ${host}${path} 仍在授权范围。\n2. 准备所述角色与对象状态，先发送基线请求并记录响应状态、长度和关键字段。\n3. 将模板 Payload 替换为本次真实脱敏值，向 ${method} ${path} 发送核验请求并保存完整请求。\n4. 对比两次响应，记录可重复的差异、服务端行为与证据文件路径。\n5. 执行下方清理步骤，确认数据、会话和测试对象恢复到基线状态。`
  form.value.requestSnapshot =
    method === 'GET'
      ? `GET ${path}?${param}=<REDACTED_VERIFICATION_INPUT> HTTP/1.1\nHost: ${host}\nAuthorization: Bearer <VAULT_HANDLE_TOKEN>\nAccept: application/json`
      : `${method} ${path} HTTP/1.1\nHost: ${host}\nAuthorization: Bearer <VAULT_HANDLE_TOKEN>\nContent-Type: application/json\n\n{"${param}": "<REDACTED_VERIFICATION_INPUT>"}`
  form.value.responseSnapshot = `<PASTE_OBSERVED_RESPONSE_STATUS_AND_HEADERS>\n\n<PASTE_OBSERVED_REDACTED_BODY_OR_NON_HTTP_EVIDENCE>`
  form.value.expectedResult = `服务端应拒绝越权/异常输入，保持对象状态不变，并返回与安全基线一致的授权或输入校验结果。`
  form.value.observedResult = `<PASTE_OBSERVED_DIFFERENCE_WITH_STATUS_LENGTH_KEY_FIELDS_AND_REPEAT_COUNT>`
  form.value.cleanupSteps = `1. 删除本次创建的测试对象或恢复其原值；2. 注销临时会话并撤销临时令牌；3. 再次执行基线请求确认状态已恢复；4. 将清理证据写入工作区。`
  form.value.reproductionCurl =
    method === 'GET'
      ? `curl -sS -i -X GET \\\n  -H "Authorization: Bearer \${AUTH_TOKEN_HANDLE}" \\\n  "${form.value.targetUrl}?${param}=\${QA_MARKER}"`
      : `curl -sS -i -X ${method} \\\n  -H "Authorization: Bearer \${AUTH_TOKEN_HANDLE}" \\\n  -H "Content-Type: application/json" \\\n  -d '{"${param}":"<REDACTED_VERIFICATION_INPUT>"}' \\\n  "${form.value.targetUrl}"`
}

watch(() => form.value.runId, (newId) => {
  const r = store.runs.find((x) => x.run.id === newId)?.run
  if (r) {
    form.value.targetUrl = r.targetUrl
    form.value.targetIp = r.targetIp || ''
    const matchedGeo = store.geoPresets.find((g) => g.regionName === r.regionName)
    if (matchedGeo) form.value.regionKey = matchedGeo.key
  }
})

const agentOptions = Object.entries(AGENT_NAME_ZH).map(([id, name]) => ({
  id: Number(id),
  label: `#${id} ${name}`
}))

async function submit() {
  if (!form.value.title.trim() || !form.value.targetUrl.trim() || form.value.agentId == null) {
    errorMsg.value = '请填写安全问题标题、受影响网址并选择实际发现智能体'
    return
  }
  const requiredRepro = [
    ['校验 Payload', form.value.verificationPayload, 20],
    ['前置条件', form.value.reproductionPrerequisites, 20],
    ['复现步骤', form.value.reproductionSteps, 80],
    ['请求快照', form.value.requestSnapshot, 30],
    ['响应证据', form.value.responseSnapshot, 30],
    ['授权复核命令', form.value.reproductionCurl, 20],
    ['预期结果', form.value.expectedResult, 20],
    ['实际结果', form.value.observedResult, 20],
    ['清理步骤', form.value.cleanupSteps, 15]
  ] as const
  const missing = requiredRepro.find(([, value, min]) => value.trim().length < min)
  if (missing) {
    errorMsg.value = `${missing[0]}不完整（至少 ${missing[2]} 个字符），所有安全问题必须具备可复验材料`
    return
  }
  if (Object.values(form.value).some((value) => typeof value === 'string' && value.includes('<PASTE_'))) {
    errorMsg.value = '复现材料仍含 <PASTE_...> 模板标记，请替换为本次实际观察并完成脱敏后再提交'
    return
  }
  submitting.value = true
  errorMsg.value = ''
  try {
    await api.createFinding(form.value)
    await Promise.all([store.loadOverview(), store.loadRuns()])
    window.dispatchEvent(new CustomEvent('duoagent:finding-created', { detail: { runId: form.value.runId } }))
    emit('created')
    emit('close')
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e.message || '提交失败'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="modal-backdrop" @click.self="emit('close')">
    <div class="modal-panel">
      <div class="glass-card-header">
        <h3 class="glass-card-title">录入新安全问题（提交后立即实时刷新态势大屏）</h3>
        <button class="btn btn-sm" @click="emit('close')"><X :size="15" /></button>
      </div>
      <div class="modal-body">
        <div v-if="errorMsg" class="err-box">{{ errorMsg }}</div>

        <div class="grid-2">
          <div class="field">
            <label>所属测试任务批次</label>
            <select class="select" v-model="form.runId">
              <option v-for="r in store.runs" :key="r.run.id" :value="r.run.id">
                {{ cleanRunNameZh(r.run.name) }}（{{ r.run.regionName }}）
              </option>
            </select>
          </div>
          <div class="field">
            <label>问题类别 / 安全等级</label>
            <div style="display:flex;gap:8px">
              <select class="select" v-model="form.category" style="flex:1">
                <option value="VULN">常规漏洞</option>
                <option value="ZDAY">零日发现</option>
                <option value="CHAIN">组合攻击链</option>
              </select>
              <select class="select" v-model="form.severity" style="flex:1">
                <option value="CRITICAL">严重</option>
                <option value="HIGH">高危</option>
                <option value="MEDIUM">中危</option>
                <option value="LOW">低危</option>
                <option value="INFO">信息</option>
              </select>
            </div>
          </div>
        </div>

        <div class="field">
          <label>安全问题标题 *</label>
          <input class="input" v-model="form.title" placeholder="例如：订单导出接口缺少水平越权校验" />
        </div>

        <div class="grid-2">
          <div class="field">
            <label>受影响完整网址 *</label>
            <input class="input mono" v-model="form.targetUrl" placeholder="https://example.local/api/orders" />
          </div>
          <div class="field">
            <label>目标所属地区（自动映射态势地图）</label>
            <select class="select" v-model="form.regionKey">
              <option v-for="g in store.geoPresets" :key="g.key" :value="g.key">
                {{ g.label }}
              </option>
            </select>
          </div>
        </div>

        <div class="grid-3">
          <div class="field">
            <label>漏洞类别编号</label>
            <input class="input mono" v-model="form.vulnClassId" placeholder="如 S01 / S07 / AI01" />
          </div>
          <div class="field">
            <label>风险评分（0-10）</label>
            <input class="input mono" type="number" step="0.1" min="0" max="10" v-model.number="form.cvssScore" />
          </div>
          <div class="field">
            <label>发现智能体</label>
            <select class="select" v-model.number="form.agentId">
              <option :value="null" disabled>请选择实际发现智能体</option>
              <option v-for="ag in agentOptions" :key="ag.id" :value="ag.id">{{ ag.label }}</option>
            </select>
          </div>
        </div>

        <div class="grid-2">
          <div class="field">
            <label>请求方法 / 目标服务器地址</label>
            <div style="display:flex;gap:8px">
              <select class="select" v-model="form.httpMethod" style="width:110px;flex-shrink:0">
                <option>GET</option>
                <option>POST</option>
                <option>PUT</option>
                <option>PATCH</option>
              </select>
              <input class="input mono" v-model="form.targetIp" style="flex:1;min-width:0" />
            </div>
          </div>
          <div class="field">
            <label>触发参数名 / 传参类型</label>
            <div style="display:flex;gap:8px">
              <input class="input mono" v-model="form.paramName" placeholder="参数名" style="flex:1;min-width:0" />
              <select class="select" v-model="form.paramType" style="flex:1.25;min-width:165px">
                <option v-for="(label, key) in PARAM_TYPE_ZH" :key="key" :value="key">{{ label }}</option>
              </select>
            </div>
          </div>
        </div>

        <!-- 复现与验证细节（脱敏记录） -->
        <div class="repro-box">
          <div class="repro-head">
            <div style="display:flex;align-items:center;gap:6px;font-weight:700;font-size:12.5px;color:var(--text-primary)">
              <FileCode2 :size="14" color="#38bdf8" />
              复现与核验细节（脱敏验证参数、请求/响应快照与复核步骤，严禁填明文凭据）
            </div>
            <button type="button" class="btn btn-sm btn-emerald" @click="fillSanitizedTemplate">
              <Sparkles :size="12" /> 填充待完善的脱敏复现骨架
            </button>
          </div>

          <div class="field">
            <label>校验参数与真实 Payload 细节（必填；保留编码、转义、位置和对照值）</label>
            <textarea class="textarea mono" rows="2" v-model="form.verificationPayload" placeholder="记录参数位置、脱敏验证样例占位与正/反对照组判定依据..."></textarea>
          </div>

          <div class="field">
            <label>复现前置条件（必填：账号角色、对象状态、配置、版本、环境）</label>
            <textarea class="textarea" rows="2" v-model="form.reproductionPrerequisites"></textarea>
          </div>

          <div class="field">
            <label>复现与核验步骤（编号清单，方便 QA 与研发逐项复核）</label>
            <textarea class="textarea" rows="3" v-model="form.reproductionSteps" placeholder="1. 前置权限与环境说明&#10;2. 对照请求与核验请求操作步骤&#10;3. 预期异常表现与证据路径"></textarea>
          </div>

          <div class="grid-2">
            <div class="field">
              <label>预期安全结果（必填）</label>
              <textarea class="textarea" rows="2" v-model="form.expectedResult"></textarea>
            </div>
            <div class="field">
              <label>实际观察结果（必填：状态、长度、关键字段、重复次数）</label>
              <textarea class="textarea" rows="2" v-model="form.observedResult"></textarea>
            </div>
          </div>

          <div class="field">
            <label>清理 / 回滚步骤与清理后验证（必填）</label>
            <textarea class="textarea" rows="2" v-model="form.cleanupSteps"></textarea>
          </div>

          <div class="grid-2">
            <div class="field">
              <label>脱敏请求快照（HTTP / API Request）</label>
              <textarea class="textarea mono" rows="4" v-model="form.requestSnapshot" placeholder="POST /api/v1/endpoint HTTP/1.1&#10;Authorization: Bearer <VAULT_HANDLE_TOKEN>"></textarea>
            </div>
            <div class="field">
              <label>脱敏响应证据片段（HTTP / API Response）</label>
              <textarea class="textarea mono" rows="4" v-model="form.responseSnapshot" placeholder="HTTP/1.1 200 OK&#10;{&quot;status&quot;: &quot;verified_anomaly_observed&quot;}"></textarea>
            </div>
          </div>

          <div class="field">
            <label>授权复核命令（必填；供本地受控环境直接复验，令牌须使用变量/脱敏句柄）</label>
            <textarea class="textarea mono" rows="2" v-model="form.reproductionCurl" placeholder="curl -sS -i -H &quot;Authorization: Bearer ${AUTH_TOKEN_HANDLE}&quot; &quot;https://...&quot;"></textarea>
          </div>
        </div>

        <div class="field">
          <label>问题描述与证据摘要</label>
          <textarea class="textarea" rows="2" v-model="form.description" placeholder="说明触发条件、影响范围与证据路径等"></textarea>
        </div>

        <div class="field">
          <label>修复整改建议</label>
          <textarea class="textarea" rows="2" v-model="form.remediation" placeholder="建议的加固方案与回归复测要点"></textarea>
        </div>

        <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:8px">
          <button class="btn" @click="emit('close')">取消</button>
          <button class="btn btn-primary" :disabled="submitting" @click="submit">
            {{ submitting ? '正在上报...' : '提交并实时刷新态势面板' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.modal-body { padding: 18px 20px; display: flex; flex-direction: column; gap: 12px; }
.grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.grid-3 { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; }
.field label { font-size: 12px; color: var(--text-secondary); }
.repro-box { padding: 12px 14px; border-radius: 10px; background: var(--bg-elevated); border: 1px solid var(--border-accent); display: flex; flex-direction: column; gap: 10px; }
.repro-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.err-box { background: rgba(239, 68, 68, 0.14); border: 1px solid rgba(239, 68, 68, 0.45); color: var(--sev-critical); padding: 8px 12px; border-radius: 8px; font-size: 12.5px; }
</style>
