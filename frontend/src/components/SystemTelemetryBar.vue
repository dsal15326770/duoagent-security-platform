<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { Cpu, HardDrive, MemoryStick, Radio, Server } from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'

const store = usePlatformStore()
let timer: number | null = null

const uptimeText = computed(() => {
  const sec = store.systemMetrics?.uptimeSeconds || 0
  const h = Math.floor(sec / 3600)
  const m = Math.floor((sec % 3600) / 60)
  const s = sec % 60
  if (h > 0) return `${h}时${m}分`
  if (m > 0) return `${m}分${s}秒`
  return `${s}秒`
})

onMounted(() => {
  store.loadSystemMetrics()
  timer = window.setInterval(() => {
    store.loadSystemMetrics()
  }, 15000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="glass-card telemetry-strip" v-if="store.systemMetrics">
    <div class="t-item">
      <Cpu :size="14" color="#38bdf8" />
      <span class="t-label">处理器负载</span>
      <span class="t-val mono">{{ store.systemMetrics.cpuPercent }}%</span>
      <div class="t-bar"><div class="t-fill" :style="{ width: Math.min(100, store.systemMetrics.cpuPercent) + '%', background: '#38bdf8' }"></div></div>
    </div>

    <div class="t-sep"></div>

    <div class="t-item">
      <MemoryStick :size="14" color="#a78bfa" />
      <span class="t-label">引擎内存</span>
      <span class="t-val mono" v-if="store.systemMetrics.jvmUsedMb !== undefined">{{ store.systemMetrics.jvmUsedMb }} / {{ store.systemMetrics.jvmMaxMb }} MB</span>
      <span class="t-val mono" v-else>{{ store.systemMetrics.jvmUsagePercent }}%</span>
      <div class="t-bar"><div class="t-fill" :style="{ width: Math.min(100, store.systemMetrics.jvmUsagePercent) + '%', background: '#a78bfa' }"></div></div>
    </div>

    <div class="t-sep"></div>

    <div class="t-item">
      <HardDrive :size="14" color="#10b981" />
      <span class="t-label">I 盘工作区余量</span>
      <span class="t-val mono" v-if="store.systemMetrics.diskFreeGb !== undefined">{{ store.systemMetrics.diskFreeGb }} GB</span>
      <span class="t-val mono" v-else>{{ store.systemMetrics.diskUsagePercent }}%</span>
      <div class="t-bar"><div class="t-fill" :style="{ width: Math.min(100, store.systemMetrics.diskUsagePercent) + '%', background: '#10b981' }"></div></div>
    </div>

    <div class="t-sep"></div>

    <div class="t-item" v-if="store.systemMetrics.sseClients !== undefined">
      <Radio :size="14" color="#10b981" />
      <span class="t-label">实时推送</span>
      <span class="t-val mono">{{ store.systemMetrics.sseClients }} 在线</span>
    </div>

    <div class="t-sep"></div>

    <div class="t-item" v-if="store.systemMetrics.uptimeSeconds !== undefined">
      <Server :size="14" color="#f59e0b" />
      <span class="t-label">后端运行</span>
      <span class="t-val mono">{{ uptimeText }}</span>
    </div>
  </div>
</template>

<style scoped>
.telemetry-strip {
  padding: 9px 14px;
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}
.t-item {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
}
.t-label {
  color: var(--text-secondary);
}
.t-val {
  color: var(--text-primary);
  font-weight: 600;
  font-size: 12px;
}
.t-bar {
  width: 48px;
  height: 5px;
  border-radius: 99px;
  background: var(--bg-muted);
  overflow: hidden;
}
.t-fill {
  height: 100%;
  border-radius: 99px;
  transition: width 0.35s ease;
}
.t-sep {
  width: 1px;
  height: 16px;
  background: var(--border-subtle);
}
@media (max-width: 1100px) {
  .t-sep { display: none; }
}
</style>
