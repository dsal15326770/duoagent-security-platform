<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  severity: string
  cvss?: number | null
}>()

const meta = computed(() => {
  const s = (props.severity || 'INFO').toUpperCase()
  switch (s) {
    case 'CRITICAL':
      return { label: '严重', cls: 'sev-critical' }
    case 'HIGH':
      return { label: '高危', cls: 'sev-high' }
    case 'MEDIUM':
      return { label: '中危', cls: 'sev-medium' }
    case 'LOW':
      return { label: '低危', cls: 'sev-low' }
    default:
      return { label: '信息', cls: 'sev-info' }
  }
})
</script>

<template>
  <span class="sev-badge" :class="meta.cls">
    <span class="sev-dot"></span>
    <span>{{ meta.label }}</span>
    <span v-if="cvss !== undefined && cvss !== null" class="mono sev-cvss">{{ cvss.toFixed(1) }}</span>
  </span>
</template>

<style scoped>
.sev-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}
.sev-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.sev-cvss {
  opacity: 0.9;
  font-size: 11px;
  padding-left: 3px;
  border-left: 1px solid currentColor;
}
.sev-critical { background: rgba(239, 68, 68, 0.18); color: #f87171; border: 1px solid rgba(239, 68, 68, 0.45); }
.sev-high { background: rgba(249, 115, 22, 0.18); color: #fb923c; border: 1px solid rgba(249, 115, 22, 0.45); }
.sev-medium { background: rgba(234, 179, 8, 0.16); color: #facc15; border: 1px solid rgba(234, 179, 8, 0.42); }
.sev-low { background: rgba(56, 189, 248, 0.16); color: #38bdf8; border: 1px solid rgba(56, 189, 248, 0.4); }
.sev-info { background: rgba(148, 163, 184, 0.16); color: #cbd5e1; border: 1px solid rgba(148, 163, 184, 0.35); }

:global(html[data-theme='light']) .sev-critical { background: rgba(225, 29, 72, 0.11); color: #be123c; border-color: rgba(225, 29, 72, 0.35); }
:global(html[data-theme='light']) .sev-high { background: rgba(234, 88, 12, 0.11); color: #c2410c; border-color: rgba(234, 88, 12, 0.35); }
:global(html[data-theme='light']) .sev-medium { background: rgba(217, 119, 6, 0.12); color: #b45309; border-color: rgba(217, 119, 6, 0.38); }
:global(html[data-theme='light']) .sev-low { background: rgba(2, 132, 199, 0.11); color: #0369a1; border-color: rgba(2, 132, 199, 0.35); }
:global(html[data-theme='light']) .sev-info { background: rgba(71, 85, 105, 0.12); color: #334155; border-color: rgba(71, 85, 105, 0.32); }
</style>
