<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '@/utils/echarts'
import { usePlatformStore } from '@/stores/platform'
import type { SeverityCountItem } from '@/types'
import { severityZh } from '@/utils/zhMap'

const props = defineProps<{
  items: SeverityCountItem[]
}>()

const emit = defineEmits<{
  (e: 'select-severity', severity: string): void
}>()

const store = usePlatformStore()
const chartRef = ref<HTMLDivElement | null>(null)
let chart: ReturnType<typeof echarts.init> | null = null
let ro: ResizeObserver | null = null

function renderChart() {
  if (!chartRef.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
    chart.on('click', (params: any) => {
      if (params?.data?.severity) {
        emit('select-severity', params.data.severity)
      }
    })
  }
  const light = store.theme === 'light'
  const colorMap: Record<string, string> = light
    ? { CRITICAL: '#e11d48', HIGH: '#ea580c', MEDIUM: '#d97706', LOW: '#0284c7', INFO: '#64748b' }
    : { CRITICAL: '#ef4444', HIGH: '#f97316', MEDIUM: '#eab308', LOW: '#38bdf8', INFO: '#64748b' }

  const total = props.items.reduce((sum, i) => sum + i.count, 0)
  chart.setOption({
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      backgroundColor: light ? 'rgba(255, 255, 255, 0.98)' : 'rgba(15, 23, 42, 0.96)',
      borderColor: light ? '#cbd5e1' : 'rgba(56, 189, 248, 0.4)',
      borderWidth: 1,
      textStyle: { color: light ? '#0f172a' : '#f1f5f9', fontSize: 12 },
      formatter: (p: any) =>
        `${p.name}：<b>${p.value}</b> 项（${p.percent}%）<br/><span style="color:${light ? '#047857' : '#6ee7b7'};font-size:11px">点击切片按等级筛选</span>`
    },
    title: {
      text: String(total),
      subtext: '总问题数',
      left: 'center',
      top: '39%',
      textStyle: { color: light ? '#0f172a' : '#f8fafc', fontSize: 28, fontWeight: 800 },
      subtextStyle: { color: light ? '#475569' : '#94a3b8', fontSize: 12 }
    },
    legend: {
      bottom: 4,
      textStyle: { color: light ? '#334155' : '#cbd5e1', fontSize: 11 },
      itemWidth: 10,
      itemHeight: 10
    },
    series: [
      {
        name: '安全等级',
        type: 'pie',
        radius: ['52%', '74%'],
        center: ['50%', '45%'],
        padAngle: 3,
        itemStyle: { borderRadius: 6, borderColor: light ? '#ffffff' : '#121216', borderWidth: 2 },
        label: { show: false },
        data: props.items.map((item) => ({
          name: severityZh(item.severity),
          value: item.count,
          severity: item.severity,
          itemStyle: { color: colorMap[item.severity] || '#94a3b8' }
        }))
      }
    ]
  }, true)
}

function handleResize() {
  chart?.resize()
}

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
  <div ref="chartRef" style="width: 100%; height: 295px;"></div>
</template>
