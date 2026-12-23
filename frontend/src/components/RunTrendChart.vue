<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '@/utils/echarts'
import { usePlatformStore } from '@/stores/platform'
import type { RunMetricItem } from '@/types'
import { cleanRunNameZh, phaseZh } from '@/utils/zhMap'

const props = defineProps<{
  runs: RunMetricItem[]
  selectedRunId?: number | null
}>()

const emit = defineEmits<{
  (e: 'select-run', runId: number): void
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
      const idx = params.dataIndex
      const item = props.runs[idx]
      if (item) emit('select-run', item.runId)
    })
  }

  const light = store.theme === 'light'
  const tooltipBg = light ? 'rgba(255, 255, 255, 0.98)' : 'rgba(15, 23, 42, 0.96)'
  const tooltipBorder = light ? '#cbd5e1' : 'rgba(56, 189, 248, 0.4)'
  const tooltipText = light ? '#0f172a' : '#f1f5f9'
  const titleColor = light ? '#0369a1' : '#38bdf8'
  const mutedColor = light ? '#475569' : '#94a3b8'
  const strongColor = light ? '#0f172a' : '#ffffff'
  const axisColor = light ? '#334155' : '#94a3b8'
  const lineColor = light ? '#0284c7' : '#22d3ee'
  const splitColor = light ? 'rgba(15, 23, 42, 0.08)' : 'rgba(148, 163, 184, 0.12)'

  const labels = props.runs.map((r, i) => {
    const clean = cleanRunNameZh(r.runName)
    const shortName = clean.length > 9 ? clean.slice(0, 9) + '…' : clean
    return `第${i + 1}次 ${shortName}`
  })

  const option = {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: tooltipBg,
      borderColor: tooltipBorder,
      borderWidth: 1,
      textStyle: { color: tooltipText, fontSize: 12 },
      formatter: (params: any) => {
        if (!Array.isArray(params) || !params.length) return ''
        const idx = params[0].dataIndex
        const r = props.runs[idx]
        if (!r) return ''
        return `
          <div style="font-weight:700;margin-bottom:6px;color:${titleColor}">${cleanRunNameZh(r.runName)}</div>
          <div style="font-size:11px;color:${mutedColor};margin-bottom:6px">
            目标网址：${r.targetUrl}<br/>
            所属地区：${r.regionName} · 当前阶段：${phaseZh(r.currentPhase)} · 受影响网址：${r.affectedUrls}
          </div>
          <div>检出安全问题总数：<b style="color:${strongColor}">${r.totalFindings}</b>（零日发现：${r.zdayCount}，组合链：${r.chainCount}）</div>
          <div style="margin-top:4px">
            <span style="color:${light ? '#be123c' : '#f87171'}">严重：${r.criticalCount}</span> ·
            <span style="color:${light ? '#c2410c' : '#fb923c'}">高危：${r.highCount}</span> ·
            <span style="color:${light ? '#b45309' : '#facc15'}">中危：${r.mediumCount}</span> ·
            <span style="color:${light ? '#0369a1' : '#38bdf8'}">低危：${r.lowCount}</span> ·
            <span style="color:${mutedColor}">信息：${r.infoCount}</span>
          </div>
          <div style="margin-top:5px;font-size:11px;color:${light ? '#047857' : '#6ee7b7'}">点击柱状条可联动筛选该测试批次</div>
        `
      }
    },
    legend: {
      top: 0,
      textStyle: { color: axisColor, fontSize: 11 },
      itemWidth: 10,
      itemHeight: 10
    },
    grid: { left: 42, right: 20, top: 38, bottom: 52 },
    xAxis: {
      type: 'category',
      data: labels,
      axisLine: { lineStyle: { color: light ? '#cbd5e1' : 'rgba(148,163,184,0.25)' } },
      axisLabel: { color: axisColor, fontSize: 11, rotate: 18 }
    },
    yAxis: [
      {
        type: 'value',
        name: '问题数量',
        nameTextStyle: { color: mutedColor, fontSize: 11 },
        splitLine: { lineStyle: { color: splitColor } },
        axisLabel: { color: axisColor, fontSize: 11 }
      }
    ],
    series: [
      { name: '严重', type: 'bar', stack: 'sev', barMaxWidth: 26, itemStyle: { color: light ? '#e11d48' : '#ef4444' }, data: props.runs.map((r) => r.criticalCount) },
      { name: '高危', type: 'bar', stack: 'sev', barMaxWidth: 26, itemStyle: { color: light ? '#ea580c' : '#f97316' }, data: props.runs.map((r) => r.highCount) },
      { name: '中危', type: 'bar', stack: 'sev', barMaxWidth: 26, itemStyle: { color: light ? '#d97706' : '#eab308' }, data: props.runs.map((r) => r.mediumCount) },
      { name: '低危', type: 'bar', stack: 'sev', barMaxWidth: 26, itemStyle: { color: light ? '#0284c7' : '#38bdf8' }, data: props.runs.map((r) => r.lowCount) },
      { name: '信息', type: 'bar', stack: 'sev', barMaxWidth: 26, itemStyle: { color: '#64748b', borderRadius: [4, 4, 0, 0] }, data: props.runs.map((r) => r.infoCount) },
      {
        name: '总问题趋势',
        type: 'line',
        smooth: true,
        symbolSize: 7,
        lineStyle: { color: lineColor, width: 2.5 },
        itemStyle: { color: lineColor },
        data: props.runs.map((r) => r.totalFindings)
      }
    ]
  }
  chart.setOption(option, true)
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

watch(() => [store.theme, props.runs, props.selectedRunId], renderChart, { deep: true })
</script>

<template>
  <div ref="chartRef" style="width: 100%; height: 295px;"></div>
</template>
