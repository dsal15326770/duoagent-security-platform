<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '@/utils/echarts'
import { usePlatformStore } from '@/stores/platform'
import type { VulnClassCountItem } from '@/types'

const props = defineProps<{
  items: VulnClassCountItem[]
}>()

const store = usePlatformStore()
const chartRef = ref<HTMLDivElement | null>(null)
let chart: ReturnType<typeof echarts.init> | null = null
let ro: ResizeObserver | null = null

function renderChart() {
  if (!chartRef.value) return
  if (!chart) chart = echarts.init(chartRef.value)
  const light = store.theme === 'light'
  const top = [...props.items].slice(0, 10).reverse()
  chart.setOption({
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: light ? 'rgba(255, 255, 255, 0.98)' : 'rgba(15, 23, 42, 0.96)',
      borderColor: light ? '#cbd5e1' : 'rgba(56, 189, 248, 0.4)',
      borderWidth: 1,
      textStyle: { color: light ? '#0f172a' : '#f1f5f9', fontSize: 12 }
    },
    grid: { left: 132, right: 24, top: 14, bottom: 24 },
    xAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: light ? 'rgba(15, 23, 42, 0.08)' : 'rgba(148,163,184,0.1)' } },
      axisLabel: { color: light ? '#334155' : '#94a3b8', fontSize: 11 }
    },
    yAxis: {
      type: 'category',
      data: top.map((t) => `${t.vulnClassId} ${t.vulnClassName}`),
      axisLabel: { color: light ? '#1e293b' : '#cbd5e1', fontSize: 11 }
    },
    series: [
      {
        name: '严重/高危',
        type: 'bar',
        stack: 'cls',
        barMaxWidth: 14,
        itemStyle: { color: light ? '#ea580c' : '#f97316' },
        data: top.map((t) => t.criticalHighCount)
      },
      {
        name: '其他等级',
        type: 'bar',
        stack: 'cls',
        barMaxWidth: 14,
        itemStyle: { color: light ? '#0284c7' : '#38bdf8', borderRadius: [0, 4, 4, 0] },
        data: top.map((t) => Math.max(0, t.count - t.criticalHighCount))
      }
    ]
  }, true)
}

function handleResize() { chart?.resize() }
onMounted(() => {
  renderChart()
  window.addEventListener('resize', handleResize)
  if (chartRef.value && typeof ResizeObserver !== 'undefined') {
    ro = new ResizeObserver(() => chart?.resize())
    ro.observe(chartRef.value)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  ro?.disconnect()
  chart?.dispose()
})
watch(() => [store.theme, props.items], renderChart, { deep: true })
</script>

<template>
  <div ref="chartRef" style="width: 100%; height: 340px;"></div>
</template>
