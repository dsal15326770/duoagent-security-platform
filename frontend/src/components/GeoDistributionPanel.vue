<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '@/utils/echarts'
import { feature } from 'topojson-client'
import worldAtlas from 'world-atlas/countries-110m.json'
import { usePlatformStore } from '@/stores/platform'
import type { GeoPointItem, RegionDistributionItem } from '@/types'

const props = defineProps<{
  chinaRegions: RegionDistributionItem[]
  globalRegions: RegionDistributionItem[]
  geoPoints: GeoPointItem[]
  selectedRegion?: string
}>()

const emit = defineEmits<{
  (e: 'select-region', region: string): void
}>()

const store = usePlatformStore()
const isLight = computed(() => store.theme === 'light')

const mode = ref<'china' | 'world' | 'bar'>('china')
const chartRef = ref<HTMLDivElement | null>(null)
let chart: ReturnType<typeof echarts.init> | null = null
let ro: ResizeObserver | null = null
let chinaMapReady = false
let worldMapReady = false

const chinaPoints = computed(() => props.geoPoints.filter((p) => p.countryCode === 'CN'))

async function ensureMapsRegistered() {
  if (!worldMapReady) {
    try {
      const worldGeo = feature(worldAtlas as any, (worldAtlas as any).objects.countries)
      echarts.registerMap('world', worldGeo as any)
      worldMapReady = true
    } catch (e) {
      console.warn('世界地图注册异常:', e)
    }
  }
  if (!chinaMapReady) {
    try {
      const mod = await import('@/assets/china.json')
      const geoData = (mod as any).default || mod
      if (geoData && geoData.features && geoData.features.length > 0) {
        echarts.registerMap('china', geoData)
        chinaMapReady = true
      }
    } catch {
      chinaMapReady = false
    }
  }
}

function severityColor(sev: string) {
  const light = isLight.value
  switch ((sev || '').toUpperCase()) {
    case 'CRITICAL': return light ? '#e11d48' : '#ef4444'
    case 'HIGH': return light ? '#ea580c' : '#f97316'
    case 'MEDIUM': return light ? '#d97706' : '#eab308'
    default: return light ? '#0284c7' : '#38bdf8'
  }
}

function palette() {
  if (isLight.value) {
    return {
      tooltipBg: 'rgba(255, 255, 255, 0.98)',
      tooltipBorder: '#cbd5e1',
      tooltipText: '#0f172a',
      titleColor: '#0369a1',
      mutedColor: '#475569',
      critColor: '#be123c',
      highColor: '#c2410c',
      medColor: '#b45309',
      lowColor: '#0284c7',
      areaColor: '#e2e8f0',
      borderColor: '#94a3b8',
      emphasisArea: '#bae6fd',
      emphasisLabel: '#0f172a',
      visualText: '#334155',
      visualRange: ['#dbeafe', '#38bdf8', '#f59e0b', '#e11d48'],
      axisLabel: '#334155',
      splitLine: 'rgba(15, 23, 42, 0.08)'
    }
  }
  return {
    tooltipBg: 'rgba(15, 23, 42, 0.96)',
    tooltipBorder: 'rgba(56, 189, 248, 0.45)',
    tooltipText: '#f1f5f9',
    titleColor: '#38bdf8',
    mutedColor: '#94a3b8',
    critColor: '#f87171',
    highColor: '#fb923c',
    medColor: '#facc15',
    lowColor: '#38bdf8',
    areaColor: '#0c1b33',
    borderColor: 'rgba(56, 189, 248, 0.38)',
    emphasisArea: '#1e3a5f',
    emphasisLabel: '#ffffff',
    visualText: '#94a3b8',
    visualRange: ['#0f2942', '#0369a1', '#f59e0b', '#ef4444'],
    axisLabel: '#cbd5e1',
    splitLine: 'rgba(148, 163, 184, 0.12)'
  }
}

async function renderChart() {
  await ensureMapsRegistered()
  if (!chartRef.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
    chart.on('click', (params: any) => {
      if (params?.data?.regionFilter) {
        emit('select-region', params.data.regionFilter)
      } else if (params?.name) {
        emit('select-region', params.name)
      }
    })
  }

  const pal = palette()

  if (mode.value === 'china' && chinaMapReady) {
    const maxVal = Math.max(5, ...props.chinaRegions.map((r) => r.totalCount))
    chart.setOption({
      backgroundColor: 'transparent',
      tooltip: {
        trigger: 'item',
        backgroundColor: pal.tooltipBg,
        borderColor: pal.tooltipBorder,
        borderWidth: 1,
        textStyle: { color: pal.tooltipText, fontSize: 12 },
        formatter: (p: any) => {
          const d = p.data
          if (!d) return `${p.name}：暂无安全问题`
          if (d.sampleUrls) {
            return `
              <div style="font-weight:700;color:${pal.titleColor};margin-bottom:4px">${d.name}（${d.city}）</div>
              <div>安全问题总数：<b>${d.totalCount}</b></div>
              <div><span style="color:${pal.critColor}">严重：${d.criticalCount}</span> · <span style="color:${pal.highColor}">高危：${d.highCount}</span></div>
              <div style="font-size:11px;color:${pal.mutedColor};margin-top:4px">受影响网址：<br/>${d.sampleUrls.join('<br/>')}</div>
            `
          }
          return `
            <div style="font-weight:700;color:${pal.titleColor};margin-bottom:4px">${p.name}</div>
            <div>问题总数：<b>${d.value}</b> · 受影响网址：${d.urlCount || 0}</div>
            <div><span style="color:${pal.critColor}">严重：${d.criticalCount || 0}</span> · <span style="color:${pal.highColor}">高危：${d.highCount || 0}</span> · <span style="color:${pal.medColor}">中危：${d.mediumCount || 0}</span></div>
          `
        }
      },
      visualMap: {
        min: 0,
        max: maxVal,
        left: 14,
        bottom: 14,
        calculable: false,
        text: ['高风险', '低'],
        textStyle: { color: pal.visualText, fontSize: 11 },
        inRange: { color: pal.visualRange }
      },
      geo: {
        map: 'china',
        roam: true,
        zoom: 1.2,
        center: [105, 35.5],
        itemStyle: {
          areaColor: pal.areaColor,
          borderColor: pal.borderColor,
          borderWidth: 1
        },
        emphasis: {
          label: { color: pal.emphasisLabel, fontSize: 11 },
          itemStyle: { areaColor: pal.emphasisArea }
        }
      },
      series: [
        {
          name: '省份问题数',
          type: 'map',
          geoIndex: 0,
          data: props.chinaRegions.map((r) => ({
            name: r.province,
            value: r.totalCount,
            criticalCount: r.criticalCount,
            highCount: r.highCount,
            mediumCount: r.mediumCount,
            urlCount: r.urlCount,
            regionFilter: r.province
          }))
        },
        {
          name: '实时测试热点',
          type: 'effectScatter',
          coordinateSystem: 'geo',
          rippleEffect: { brushType: 'stroke', scale: 3.4 },
          symbolSize: (val: number[]) => Math.min(24, Math.max(10, (val[2] || 1) * 2.2 + 7)),
          data: chinaPoints.value.map((pt) => ({
            name: pt.name,
            city: pt.city,
            value: [pt.longitude, pt.latitude, pt.totalCount],
            totalCount: pt.totalCount,
            criticalCount: pt.criticalCount,
            highCount: pt.highCount,
            sampleUrls: pt.sampleUrls,
            regionFilter: pt.name,
            itemStyle: { color: severityColor(pt.highestSeverity) }
          }))
        }
      ]
    }, true)
    return
  }

  if (mode.value === 'world' && worldMapReady) {
    const maxVal = Math.max(5, ...props.globalRegions.map((r) => r.totalCount))
    chart.setOption({
      backgroundColor: 'transparent',
      tooltip: {
        trigger: 'item',
        backgroundColor: pal.tooltipBg,
        borderColor: pal.tooltipBorder,
        borderWidth: 1,
        textStyle: { color: pal.tooltipText, fontSize: 12 },
        formatter: (p: any) => {
          const d = p.data
          if (!d) return `${p.name}：暂无问题`
          if (d.sampleUrls) {
            return `
              <div style="font-weight:700;color:${pal.titleColor};margin-bottom:4px">${d.name} · ${d.countryName}</div>
              <div>问题总数：<b>${d.totalCount}</b>（严重 ${d.criticalCount} / 高危 ${d.highCount}）</div>
              <div style="font-size:11px;color:${pal.mutedColor};margin-top:4px">${d.sampleUrls.join('<br/>')}</div>
            `
          }
          return `<b>${d.countryName || p.name}</b><br/>安全问题数：<b>${d.value}</b>（严重 ${d.criticalCount} / 高危 ${d.highCount}）`
        }
      },
      visualMap: {
        min: 0,
        max: maxVal,
        left: 14,
        bottom: 14,
        text: ['高风险', '低'],
        textStyle: { color: pal.visualText, fontSize: 11 },
        inRange: { color: pal.visualRange }
      },
      geo: {
        map: 'world',
        roam: true,
        zoom: 1.15,
        itemStyle: {
          areaColor: pal.areaColor,
          borderColor: pal.borderColor,
          borderWidth: 0.85
        },
        emphasis: {
          label: { show: false },
          itemStyle: { areaColor: pal.emphasisArea }
        }
      },
      series: [
        {
          name: '国家/地区问题数',
          type: 'map',
          geoIndex: 0,
          data: props.globalRegions.map((r) => ({
            name: r.name,
            countryName: r.countryName,
            value: r.totalCount,
            criticalCount: r.criticalCount,
            highCount: r.highCount,
            regionFilter: r.countryCode
          }))
        },
        {
          name: '全球节点态势',
          type: 'effectScatter',
          coordinateSystem: 'geo',
          rippleEffect: { brushType: 'stroke', scale: 3.5 },
          symbolSize: (val: number[]) => Math.min(22, Math.max(9, (val[2] || 1) * 1.8 + 7)),
          data: props.geoPoints.map((pt) => ({
            name: pt.name,
            countryName: pt.countryName,
            value: [pt.longitude, pt.latitude, pt.totalCount],
            totalCount: pt.totalCount,
            criticalCount: pt.criticalCount,
            highCount: pt.highCount,
            sampleUrls: pt.sampleUrls,
            regionFilter: pt.name,
            itemStyle: { color: severityColor(pt.highestSeverity) }
          }))
        }
      ]
    }, true)
    return
  }

  const sorted = [...props.geoPoints].sort((a, b) => a.totalCount - b.totalCount)
  chart.setOption({
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: pal.tooltipBg,
      borderColor: pal.tooltipBorder,
      borderWidth: 1,
      textStyle: { color: pal.tooltipText, fontSize: 12 }
    },
    grid: { left: 108, right: 26, top: 18, bottom: 28 },
    xAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: pal.splitLine } },
      axisLabel: { color: pal.axisLabel, fontSize: 11 }
    },
    yAxis: {
      type: 'category',
      data: sorted.map((s) => s.name),
      axisLabel: { color: pal.axisLabel, fontSize: 11.5 }
    },
    series: [
      {
        name: '严重',
        type: 'bar',
        stack: 'reg',
        barMaxWidth: 16,
        itemStyle: { color: pal.critColor },
        data: sorted.map((s) => ({ value: s.criticalCount, regionFilter: s.name }))
      },
      {
        name: '高危',
        type: 'bar',
        stack: 'reg',
        barMaxWidth: 16,
        itemStyle: { color: pal.highColor },
        data: sorted.map((s) => ({ value: s.highCount, regionFilter: s.name }))
      },
      {
        name: '中/低/信息',
        type: 'bar',
        stack: 'reg',
        barMaxWidth: 16,
        itemStyle: { color: pal.lowColor, borderRadius: [0, 4, 4, 0] },
        data: sorted.map((s) => ({
          value: Math.max(0, s.totalCount - s.criticalCount - s.highCount),
          regionFilter: s.name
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

watch(() => [mode.value, store.theme, props.chinaRegions, props.globalRegions, props.geoPoints], renderChart, { deep: true })
</script>

<template>
  <div class="geo-wrapper">
    <div class="geo-toolbar">
      <div class="mode-tabs">
        <button class="tab-btn" :class="{ active: mode === 'china' }" @click="mode = 'china'">中国省市分布</button>
        <button class="tab-btn" :class="{ active: mode === 'world' }" @click="mode = 'world'">全球地区态势</button>
        <button class="tab-btn" :class="{ active: mode === 'bar' }" @click="mode = 'bar'">地区排行对比</button>
      </div>
      <div class="geo-summary-pills">
        <span class="pill pill-cyan">覆盖区域 {{ geoPoints.length }}</span>
        <span v-if="selectedRegion && selectedRegion !== 'ALL'" class="pill pill-amber" style="cursor:pointer" @click="emit('select-region', 'ALL')">
          已选：{{ selectedRegion }} ×
        </span>
      </div>
    </div>

    <div class="geo-body">
      <div ref="chartRef" class="geo-canvas"></div>
      <div class="region-rank-list">
        <div class="rank-header">各地区安全问题统计</div>
        <div
          v-for="pt in geoPoints"
          :key="pt.name"
          class="rank-item"
          :class="{ active: selectedRegion === pt.name }"
          @click="emit('select-region', selectedRegion === pt.name ? 'ALL' : pt.name)"
        >
          <div class="rank-top">
            <span class="rank-name">{{ pt.name }}</span>
            <span class="mono rank-count">{{ pt.totalCount }} 项</span>
          </div>
          <div class="rank-sub">
            <span class="sub-crit">严重 {{ pt.criticalCount }}</span>
            <span class="sub-high">高危 {{ pt.highCount }}</span>
            <span class="sub-country">{{ pt.countryName }}</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.geo-wrapper { display: flex; flex-direction: column; gap: 10px; }
.geo-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; }
.mode-tabs { display: inline-flex; background: var(--bg-muted); border: 1px solid var(--border-subtle); border-radius: 8px; padding: 3px; }
.tab-btn { border: none; background: transparent; color: var(--text-secondary); padding: 5px 12px; border-radius: 6px; font-size: 12px; font-weight: 600; cursor: pointer; transition: all 0.14s; }
.tab-btn:hover { color: var(--text-primary); }
.tab-btn.active { background: var(--bg-panel); color: var(--accent-cyan); box-shadow: 0 1px 2px rgba(0, 0, 0, 0.12); }
.geo-summary-pills { display: flex; gap: 8px; align-items: center; }
.geo-body { display: grid; grid-template-columns: minmax(0, 1fr) 230px; gap: 14px; align-items: stretch; }
.geo-canvas { width: 100%; height: 360px; border-radius: 10px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.region-rank-list { height: 360px; overflow-y: auto; display: flex; flex-direction: column; gap: 7px; padding-right: 4px; }
.rank-header { font-size: 12px; font-weight: 600; color: var(--text-secondary); padding-bottom: 4px; }
.rank-item { padding: 9px 11px; border-radius: 9px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); cursor: pointer; transition: all 0.14s; }
.rank-item:hover, .rank-item.active { border-color: var(--border-accent); background: rgba(14, 165, 233, 0.12); }
.rank-top { display: flex; justify-content: space-between; align-items: center; font-size: 12.5px; font-weight: 600; color: var(--text-primary); }
.rank-count { color: var(--accent-cyan); }
.rank-sub { display: flex; gap: 10px; font-size: 11px; margin-top: 4px; }
.sub-crit { color: var(--sev-critical); font-weight: 600; }
.sub-high { color: var(--sev-high); font-weight: 600; }
.sub-country { color: var(--text-muted); }
@media (max-width: 960px) { .geo-body { grid-template-columns: 1fr; } .region-rank-list { height: auto; max-height: 220px; } }
</style>
