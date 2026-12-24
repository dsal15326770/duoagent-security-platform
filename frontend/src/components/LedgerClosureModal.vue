<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api } from '@/api/client'
import type { LedgerCell } from '@/types'

const props = defineProps<{
  runId: number
  cell: LedgerCell
  result: 'CONFIRMED' | 'NO-RESULT'
}>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'closed'): void
}>()

const workspaceFiles = ref<{ path: string; name: string; size: number }[]>([])
const evidencePath = ref('')
const encodingsTested = ref<number | null>(null)
const note = ref('')
const loadingFiles = ref(true)
const busy = ref(false)
const error = ref('')

onMounted(async () => {
  try {
    workspaceFiles.value = (await api.getWorkspaceFiles(props.runId))
      .filter((file) => file.path.startsWith('evidence/') && file.size > 0)
  } catch (e: any) {
    error.value = e?.response?.data?.error || e.message || '读取共享工作区文件失败'
  } finally {
    loadingFiles.value = false
  }
})

async function closeCell() {
  if (!evidencePath.value || !workspaceFiles.value.some((file) => file.path === evidencePath.value)) {
    error.value = '请从当前任务 evidence/ 目录中选择实际存在、非空且与此账本格对应的证据文件。'
    return
  }
  if (encodingsTested.value === null || !Number.isInteger(encodingsTested.value) ||
      encodingsTested.value < 0 || encodingsTested.value > props.cell.encodingsRequired) {
    error.value = `请填写实际已测编码数（0–${props.cell.encodingsRequired}），不会自动填满覆盖数。`
    return
  }
  if (props.result === 'CONFIRMED' && encodingsTested.value < 1) {
    error.value = '确认命中至少需要 1 个实际已测编码及对应的真实证据。'
    return
  }
  if (props.result === 'NO-RESULT' && encodingsTested.value < props.cell.encodingsRequired) {
    error.value = '无果闭合需要完成该格要求的全部编码测试；未完成时请保持待测状态。'
    return
  }
  if (!note.value.trim()) {
    error.value = '请说明测试过程、结论和所选证据的对应关系。'
    return
  }
  busy.value = true
  error.value = ''
  try {
    await api.updateLedgerCell(props.runId, props.cell.cellId, {
      status: 'CLOSED',
      encodingsTested: encodingsTested.value,
      result: props.result,
      evidencePath: evidencePath.value,
      note: note.value.trim()
    })
    emit('closed')
  } catch (e: any) {
    error.value = e?.response?.data?.error || e.message || '闭合账本格失败'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="ledger-overlay" @click.self="emit('close')">
    <div class="ledger-dialog glass-card" role="dialog" aria-modal="true" aria-label="核对实际证据后闭合任务账本格">
      <div class="glass-card-header">
        <h3 class="glass-card-title">{{ result === 'CONFIRMED' ? '确认命中' : '无果闭合' }} · {{ cell.cellId }}</h3>
        <button class="btn btn-sm" type="button" :disabled="busy" @click="emit('close')">关闭</button>
      </div>
      <div class="ledger-body">
        <p class="ledger-hint mono">{{ cell.endpoint }} · {{ cell.vulnClass }} · {{ cell.paramType }}</p>
        <p class="ledger-hint">本操作不会自动生成证据，也不会把编码覆盖数填满。请从当前任务 evidence/ 目录选择已存在的真实证据，核对内容后再提交。</p>
        <label>实际证据文件 *
          <select class="select mono" v-model="evidencePath" :disabled="loadingFiles || busy">
            <option value="">{{ loadingFiles ? '正在读取工作区...' : '选择与本格对应的真实证据文件' }}</option>
            <option v-for="file in workspaceFiles" :key="file.path" :value="file.path">{{ file.path }}（{{ file.size }} B）</option>
          </select>
        </label>
        <p v-if="!loadingFiles && !workspaceFiles.length" class="ledger-hint">当前任务 evidence/ 目录没有可选的非空文件。请先通过智能体、复现记录或人工核查保存真实证据。</p>
        <label>实际已测编码数 *（要求 {{ cell.encodingsRequired }}）
          <input class="input mono" type="number" :min="result === 'NO-RESULT' ? cell.encodingsRequired : 1" :max="cell.encodingsRequired" step="1" v-model.number="encodingsTested" :disabled="busy" />
        </label>
        <label>测试说明 *
          <textarea class="textarea" rows="3" v-model="note" :disabled="busy" placeholder="说明实际测试过程、结论及证据对应关系"></textarea>
        </label>
        <div v-if="error" class="ledger-error" role="alert">{{ error }}</div>
        <div class="ledger-actions">
          <button class="btn" type="button" :disabled="busy" @click="emit('close')">取消</button>
          <button class="btn btn-primary" type="button" :disabled="loadingFiles || busy || !workspaceFiles.length" @click="closeCell">{{ busy ? '正在提交...' : '核对后闭合' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ledger-overlay { position: fixed; inset: 0; z-index: 3000; display: flex; align-items: center; justify-content: center; padding: 20px; background: rgba(0, 0, 0, .65); }
.ledger-dialog { width: min(600px, 100%); max-height: 90vh; overflow-y: auto; }
.ledger-body { padding: 16px; display: grid; gap: 12px; }
.ledger-body label { display: grid; gap: 5px; color: var(--text-secondary); font-size: 12px; }
.ledger-hint { margin: 0; color: var(--text-secondary); font-size: 12px; line-height: 1.5; }
.ledger-error { padding: 8px 10px; border: 1px solid var(--sev-critical); border-radius: 8px; color: var(--sev-critical); font-size: 12px; }
.ledger-actions { display: flex; justify-content: flex-end; gap: 8px; }
</style>
