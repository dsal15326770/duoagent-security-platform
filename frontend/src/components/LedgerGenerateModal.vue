<script setup lang="ts">
import { computed, ref } from 'vue'
import { api } from '@/api/client'

const props = defineProps<{ runId: number }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'generated', count: number): void
}>()

const endpointsText = ref('')
const vulnClassesText = ref('')
const paramTypesText = ref('')
const scope = ref('')
const busy = ref(false)
const error = ref('')

function lines(value: string): string[] {
  return [...new Set(value.split(/\r?\n/).map((line) => line.trim()).filter(Boolean))]
}

const projectedCount = computed(() => Math.min(200,
  lines(endpointsText.value).length * lines(vulnClassesText.value).length * lines(paramTypesText.value).length
))

async function generate() {
  const endpoints = lines(endpointsText.value)
  const vulnClasses = lines(vulnClassesText.value)
  const paramTypes = lines(paramTypesText.value)
  if (!endpoints.length || !vulnClasses.length || !paramTypes.length || !scope.value.trim()) {
    error.value = '请根据本次真实授权范围填全端点、漏洞分类、参数类型和测试边界；留空不会使用示例数据。'
    return
  }
  busy.value = true
  error.value = ''
  try {
    const created = await api.generateLedgerCells(props.runId, {
      endpoints,
      vulnClasses,
      paramTypes,
      scope: scope.value.trim()
    })
    emit('generated', created.length)
  } catch (e: any) {
    error.value = e?.response?.data?.error || e.message || '生成账本失败'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="ledger-overlay" @click.self="emit('close')">
    <div class="ledger-dialog glass-card" role="dialog" aria-modal="true" aria-label="按真实授权范围生成任务账本">
      <div class="glass-card-header">
        <h3 class="glass-card-title">按真实授权范围生成任务账本</h3>
        <button class="btn btn-sm" type="button" :disabled="busy" @click="emit('close')">关闭</button>
      </div>
      <div class="ledger-body">
        <p class="ledger-hint">输入本次实际要检测的内容；不会自动填充演示端点或分类。每行一项，组合生成最多 200 个待测格。</p>
        <div class="ledger-grid">
          <label>已授权端点 *<textarea class="textarea mono" rows="4" v-model="endpointsText"></textarea></label>
          <label>待核查漏洞分类 ID *<textarea class="textarea mono" rows="4" v-model="vulnClassesText"></textarea></label>
          <label>实际请求方式/参数类型 *<textarea class="textarea mono" rows="3" v-model="paramTypesText"></textarea></label>
          <label>测试边界 *<input class="input mono" v-model="scope" placeholder="填写本次真实边界名称" /></label>
        </div>
        <p class="ledger-hint">预计生成 {{ projectedCount }} 格；生成的是待测计划，不代表已执行检测或确认漏洞。</p>
        <div v-if="error" class="ledger-error" role="alert">{{ error }}</div>
        <div class="ledger-actions">
          <button class="btn" type="button" :disabled="busy" @click="emit('close')">取消</button>
          <button class="btn btn-primary" type="button" :disabled="busy" @click="generate">{{ busy ? '正在生成...' : '确认生成待测格' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ledger-overlay { position: fixed; inset: 0; z-index: 3000; display: flex; align-items: center; justify-content: center; padding: 20px; background: rgba(0, 0, 0, .65); }
.ledger-dialog { width: min(680px, 100%); max-height: 90vh; overflow-y: auto; }
.ledger-body { padding: 16px; display: grid; gap: 12px; }
.ledger-hint { margin: 0; color: var(--text-secondary); font-size: 12px; line-height: 1.5; }
.ledger-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.ledger-grid label { display: grid; gap: 5px; color: var(--text-secondary); font-size: 12px; }
.ledger-error { padding: 8px 10px; border: 1px solid var(--sev-critical); border-radius: 8px; color: var(--sev-critical); font-size: 12px; }
.ledger-actions { display: flex; justify-content: flex-end; gap: 8px; }
@media (max-width: 620px) { .ledger-grid { grid-template-columns: 1fr; } }
</style>
