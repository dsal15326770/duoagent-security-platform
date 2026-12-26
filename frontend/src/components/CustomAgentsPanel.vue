<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { customAgentsApi, type CustomAgentDefinition, type CustomAgentInput } from '@/api/customAgents'
import { http } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'

const emit = defineEmits<{ (e: 'changed'): void }>()
const store = usePlatformStore()
const items = ref<CustomAgentDefinition[]>([])
const customKnowledgeFiles = ref<{ relativePath: string; name: string }[]>([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const notice = ref('')
const editingId = ref<number | null>(null)
const dependencyText = ref('')
const form = ref<CustomAgentInput>(blank())

const phases = [
  ['P1_RECON', '资产侦察'], ['P1_REVERSE_ANALYSIS', '题目环境逆向分析'], ['P2_SPECIALIST_VALIDATION', '专项核查'],
  ['P4_FOOTHOLD_RECON', '路径侦察'], ['P5_HOST_PATHS', '主机路径'],
  ['P6_IDENTITY_PATHS', '身份路径'], ['P7_PATH_MODEL', '路径建模'],
  ['P7_PATH_VALIDATE', '路径验证'], ['P8_QA', '独立复核'],
  ['P8_CHAIN_QA', '链路复核'], ['P9_REPORT', '报告交付']
]

function blank(): CustomAgentInput {
  return { name: '', team: 'custom', role: '', phase: 'P2_SPECIALIST_VALIDATION',
    instructions: '', knowledgePath: null, dependsOnIds: [], enabled: true }
}

function reset() {
  editingId.value = null
  form.value = blank()
  dependencyText.value = ''
  error.value = ''
}

function edit(item: CustomAgentDefinition) {
  editingId.value = item.id
  form.value = { name: item.name, team: item.team, role: item.role, phase: item.phase,
    instructions: item.instructions, knowledgePath: item.knowledgePath, dependsOnIds: [...item.dependsOnIds], enabled: item.enabled }
  dependencyText.value = item.dependsOnIds.join(', ')
  error.value = ''
}

async function load() {
  loading.value = true
  try { items.value = await customAgentsApi.list() }
  catch (e: any) { error.value = e?.response?.data?.error || e?.message || '读取自定义智能体失败' }
  finally { loading.value = false }
}

async function loadKnowledge() {
  try {
    const response = await http.get<{ relativePath: string; name: string; source: string }[]>('/skill/files', { params: { category: 'custom' } })
    customKnowledgeFiles.value = response.data.filter((file) => file.source === 'CUSTOM')
  } catch { customKnowledgeFiles.value = [] }
}

async function save() {
  const raw = dependencyText.value.trim()
  const parts = raw ? raw.split(/[，,\s]+/).filter(Boolean) : []
  if (parts.some((part) => !/^[1-9]\d*$/.test(part))) {
    error.value = '上游依赖只能填写正整数编号，使用逗号或空格分隔'
    return
  }
  const dependsOnIds = parts.map(Number)
  if (new Set(dependsOnIds).size !== dependsOnIds.length) {
    error.value = '上游依赖编号不能重复'
    return
  }
  saving.value = true
  error.value = ''
  notice.value = ''
  try {
    const input = { ...form.value, dependsOnIds }
    const saved = editingId.value === null
      ? await customAgentsApi.create(input)
      : await customAgentsApi.update(editingId.value, input)
    notice.value = `已保存自定义智能体 #${saved.agentId}；仅发起任务时选中才会进入运行 DAG，历史任务保留原始定义快照。`
    reset()
    await load()
    emit('changed')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '保存失败'
  } finally { saving.value = false }
}

async function remove(item: CustomAgentDefinition) {
  if (!confirm(`删除自定义智能体 #${item.agentId}？已用于任务的定义不能删除，可改为停用。`)) return
  error.value = ''
  try {
    await customAgentsApi.remove(item.id)
    notice.value = `已删除未使用的自定义智能体 #${item.agentId}`
    if (editingId.value === item.id) reset()
    await load()
    emit('changed')
  } catch (e: any) { error.value = e?.response?.data?.error || e?.message || '删除失败' }
}

onMounted(() => { load(); loadKnowledge() })
</script>

<template>
  <section class="glass-card custom-agents-panel">
    <div class="panel-head">
      <div>
        <h3 class="glass-card-title">自定义智能体编排</h3>
        <p class="muted">管理员可定义角色、执行指令、阶段与上游依赖；普通用户可在发起授权任务时选择已启用节点。</p>
      </div>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="load">刷新定义</button>
    </div>
    <p v-if="error" class="custom-error">{{ error }}</p>
    <p v-if="notice" class="custom-notice">{{ notice }}</p>
    <p v-if="loading" class="muted">读取中…</p>
    <div v-else-if="items.length" class="custom-list">
      <div v-for="item in items" :key="item.id" class="custom-item">
        <div class="custom-item-top">
          <strong>#{{ item.agentId }} · {{ item.name }}</strong>
          <span class="pill" :class="item.enabled ? 'pill-emerald' : 'pill-slate'">{{ item.enabled ? '已启用' : '已停用' }}</span>
          <span class="mono muted">{{ item.phase }} · {{ item.team }}</span>
        </div>
        <div class="muted">职责：{{ item.role }}</div>
        <div class="muted">依赖：{{ item.dependsOnIds.length ? item.dependsOnIds.map(id => `#${id}`).join('、') : '无' }}；产出：<code>{{ item.outputFile }}</code></div>
        <div v-if="item.knowledgePath" class="muted">知识引用：<code>{{ item.knowledgePath }}</code>（任务创建时保存参考快照）</div>
        <div v-if="store.isAdmin" class="custom-actions">
          <button type="button" class="btn btn-sm" @click="edit(item)">编辑</button>
          <button type="button" class="btn btn-sm" @click="remove(item)">删除</button>
        </div>
      </div>
    </div>
    <p v-else class="muted">尚未创建自定义智能体；平台不会预填测试定义。</p>

    <form v-if="store.isAdmin" class="custom-form" @submit.prevent="save">
      <h4>{{ editingId === null ? '新增自定义智能体' : `编辑 #${items.find(i => i.id === editingId)?.agentId}` }}</h4>
      <div class="custom-fields">
        <label>名称<input class="input" v-model="form.name" maxlength="100" required placeholder="例如：业务鉴权复核员" /></label>
        <label>团队标识<input class="input mono" v-model="form.team" maxlength="64" required placeholder="custom" /></label>
        <label>编排阶段<select class="select" v-model="form.phase"><option v-for="[value, label] in phases" :key="value" :value="value">{{ label }}（{{ value }}）</option></select></label>
        <label>上游编号<input class="input mono" v-model="dependencyText" placeholder="可选；例如 2, 4；发起任务时须一并选中" /></label>
        <label>自定义知识文档<select class="select" v-model="form.knowledgePath">
          <option :value="null">不绑定</option>
          <option v-for="file in customKnowledgeFiles" :key="file.relativePath" :value="file.relativePath">{{ file.name }}（{{ file.relativePath }}）</option>
          <option v-if="form.knowledgePath && !customKnowledgeFiles.some(f => f.relativePath === form.knowledgePath)" :value="form.knowledgePath">{{ form.knowledgePath }}（当前不可用，保存将失败）</option>
        </select></label>
      </div>
      <label class="block-label">角色职责<textarea class="textarea" v-model="form.role" maxlength="1000" rows="2" required placeholder="描述该智能体负责的授权范围内核查职责" /></label>
      <label class="block-label">执行指令<textarea class="textarea" v-model="form.instructions" maxlength="8000" rows="4" required placeholder="填写可验证的任务步骤、产物要求与停止条件；不会自动视为已执行" /></label>
      <label class="enable-line"><input type="checkbox" v-model="form.enabled" /> 启用该定义，允许新任务选择</label>
      <p class="muted">知识文档来自「技能知识库」的自定义条目，仅作为不可信参考资料传入恢复上下文，不会执行其中内容。定义只作为任务指令快照；完成状态仍须真实产物证据。</p>
      <div class="custom-actions">
        <button type="submit" class="btn btn-sm btn-primary" :disabled="saving">{{ saving ? '保存中…' : '保存定义' }}</button>
        <button v-if="editingId !== null" type="button" class="btn btn-sm" @click="reset">取消编辑</button>
      </div>
    </form>
  </section>
</template>

<style scoped>
.custom-agents-panel { padding: 18px; margin: 14px 0; }
.panel-head, .custom-item-top, .custom-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.panel-head { justify-content: space-between; }
.muted { color: var(--text-muted); font-size: 12px; margin: 4px 0; }
.custom-list { display: grid; grid-template-columns: repeat(auto-fit,minmax(260px,1fr)); gap: 10px; margin: 12px 0; }
.custom-item { border: 1px solid var(--border-color, #334155); border-radius: 8px; padding: 12px; font-size: 12px; }
.custom-item-top { margin-bottom: 7px; }
.custom-actions { margin-top: 9px; }
.custom-form { border-top: 1px solid var(--border-color, #334155); padding-top: 12px; margin-top: 12px; }
.custom-form h4 { margin: 0 0 10px; }
.custom-fields { display: grid; grid-template-columns: repeat(auto-fit,minmax(220px,1fr)); gap: 10px; }
.custom-fields label, .block-label { display: flex; flex-direction: column; gap: 5px; font-size: 12px; margin-bottom: 9px; }
.enable-line { display: flex; gap: 7px; font-size: 12px; align-items: center; }
.custom-error { color: #f87171; font-size: 12px; }
.custom-notice { color: #34d399; font-size: 12px; }
</style>
