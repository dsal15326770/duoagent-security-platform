<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  Activity,
  AlertTriangle,
  Globe2,
  Link2,
  Radio,
  Rocket,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  Target
} from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'
import type { SecurityFinding } from '@/types'
import { agentNameZh, cleanRunNameZh, findingStatusZh, sseEventZh } from '@/utils/zhMap'
import SeverityBadge from '@/components/SeverityBadge.vue'
import RunTrendChart from '@/components/RunTrendChart.vue'
import SeverityPieChart from '@/components/SeverityPieChart.vue'
import GeoDistributionPanel from '@/components/GeoDistributionPanel.vue'
import VulnClassBarChart from '@/components/VulnClassBarChart.vue'
import FindingDetailDrawer from '@/components/FindingDetailDrawer.vue'
import LaunchTaskModal from '@/components/LaunchTaskModal.vue'
import SystemTelemetryBar from '@/components/SystemTelemetryBar.vue'

const store = usePlatformStore()
const activeFinding = ref<SecurityFinding | null>(null)
const showLaunchModal = ref(false)
const urlKeyword = ref('')

const ov = computed(() => store.overview)

const filteredRecentFindings = computed(() => {
  const list = ov.value?.recentFindings || []
  const q = urlKeyword.value.trim().toLowerCase()
  if (!q) return list
  return list.filter(
    (f) =>
      f.targetUrl.toLowerCase().includes(q) ||
      f.title.toLowerCase().includes(q) ||
      f.findingCode.toLowerCase().includes(q) ||
      (f.regionName || '').toLowerCase().includes(q)
  )
})

function onRunSelectChange(ev: Event) {
  const val = (ev.target as HTMLSelectElement).value
  store.setRunFilter(val ? Number(val) : null)
}

function handleFindingUpdated() {
  store.loadOverview()
  store.loadRuns()
}
</script>

<template>
  <div class="dashboard-page">
    <!-- ARTEX-style System Host & Runtime Telemetry Bar -->
    <SystemTelemetryBar />

    <!-- Filter Bar + Quick Launch -->
    <section class="glass-card filter-bar">
      <div class="filter-group">
        <label>测试批次</label>
        <select class="select" :value="store.selectedRunId ?? ''" @change="onRunSelectChange">
          <option value="">全部测试批次（共 {{ store.runs.length }} 次）</option>
          <option v-for="r in store.runs" :key="r.run.id" :value="r.run.id">
            {{ cleanRunNameZh(r.run.name) }} · [{{ r.findingCount }} 项]
          </option>
        </select>
      </div>

      <div class="filter-group">
        <label>安全等级</label>
        <select class="select" :value="store.selectedSeverity" @change="store.setSeverityFilter(($event.target as HTMLSelectElement).value)">
          <option value="ALL">全部等级</option>
          <option value="CRITICAL">严重</option>
          <option value="HIGH">高危</option>
          <option value="MEDIUM">中危</option>
          <option value="LOW">低危</option>
          <option value="INFO">信息</option>
        </select>
      </div>

      <div class="filter-group">
        <label>发现类型</label>
        <select class="select" :value="store.selectedCategory" @change="store.setCategoryFilter(($event.target as HTMLSelectElement).value)">
          <option value="ALL">全部类型</option>
          <option value="VULN">常规漏洞</option>
          <option value="ZDAY">零日发现</option>
          <option value="CHAIN">组合攻击链</option>
        </select>
      </div>

      <div class="filter-group">
        <label>地区筛选</label>
        <select class="select" :value="store.selectedRegion" @change="store.setRegionFilter(($event.target as HTMLSelectElement).value)">
          <option value="ALL">全部地区</option>
          <option v-for="pt in ov?.geoPoints || []" :key="pt.name" :value="pt.name">
            {{ pt.name }}（{{ pt.totalCount }}）
          </option>
        </select>
      </div>

      <button class="btn btn-sm" @click="store.resetFilters()">
        <RotateCcw :size="13" />
        重置筛选
      </button>

      <button class="btn btn-sm btn-primary" style="margin-left:auto" @click="showLaunchModal = true">
        <Rocket :size="13" />
        任务发起
      </button>
    </section>

    <!-- KPI Row -->
    <section class="kpi-grid" v-if="ov">
      <div class="glass-card kpi-card accent-cyan">
        <div class="kpi-top">
          <span>安全问题总数</span>
          <ShieldAlert :size="18" color="#38bdf8" />
        </div>
        <div class="kpi-value mono">{{ ov.kpi.totalFindings }}</div>
        <div class="kpi-foot">
          <span>覆盖 {{ ov.kpi.totalRuns }} 次测试</span>
          <span class="mono">均分 {{ ov.kpi.avgCvss }}</span>
        </div>
      </div>

      <div class="glass-card kpi-card accent-red">
        <div class="kpi-top">
          <span>严重 / 高危问题</span>
          <AlertTriangle :size="18" color="#f87171" />
        </div>
        <div class="kpi-value mono" style="color:var(--sev-critical)">
          {{ ov.kpi.criticalCount + ov.kpi.highCount }}
        </div>
        <div class="kpi-foot">
          <span style="color:var(--sev-critical);font-weight:600">严重 {{ ov.kpi.criticalCount }}</span>
          <span style="color:var(--sev-high);font-weight:600">高危 {{ ov.kpi.highCount }}</span>
          <span style="color:var(--accent-indigo);font-weight:600">零日 {{ ov.kpi.zdayCount }} / 攻击链 {{ ov.kpi.chainCount }}</span>
        </div>
      </div>

      <div class="glass-card kpi-card accent-indigo">
        <div class="kpi-top">
          <span>受影响网址资产</span>
          <Link2 :size="18" color="#818cf8" />
        </div>
        <div class="kpi-value mono">{{ ov.kpi.affectedUrlCount }}</div>
        <div class="kpi-foot">
          <span>中危 {{ ov.kpi.mediumCount }} · 低危 {{ ov.kpi.lowCount }}</span>
        </div>
      </div>

      <div class="glass-card kpi-card accent-amber">
        <div class="kpi-top">
          <span>涉及地区节点</span>
          <Globe2 :size="18" color="#fbbf24" />
        </div>
        <div class="kpi-value mono">{{ ov.kpi.affectedRegionCount }}</div>
        <div class="kpi-foot">
          <span>中国省市 {{ ov.chinaRegionDistribution.length }} · 国家 {{ ov.globalRegionDistribution.length }}</span>
        </div>
      </div>

      <div class="glass-card kpi-card accent-emerald">
        <div class="kpi-top">
          <span>任务账本闭环率</span>
          <Target :size="18" color="#34d399" />
        </div>
        <div class="kpi-value mono" style="color:var(--accent-emerald)">{{ ov.kpi.ledgerClosureRate }}%</div>
        <div class="kpi-foot">
          <span class="mono">{{ ov.kpi.closedLedgerCells }} / {{ ov.kpi.totalLedgerCells }} 格已闭合</span>
        </div>
      </div>

      <div class="glass-card kpi-card accent-purple">
        <div class="kpi-top">
          <span>活跃智能体 / 校验通过</span>
          <ShieldCheck :size="18" color="#c084fc" />
        </div>
        <div class="kpi-value mono">{{ ov.kpi.activeAgentsCount }}</div>
        <div class="kpi-foot">
          <span>进行中批次 {{ ov.kpi.activeRuns }}</span>
          <span class="mono">校验 {{ ov.kpi.verifierPassRate }}%</span>
        </div>
      </div>
    </section>

    <!-- Charts Row 1 -->
    <section class="grid-2-wide" v-if="ov">
      <div class="glass-card">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <Activity :size="15" color="#38bdf8" />
            每次测试安全问题数量与等级分布趋势
          </h3>
          <span class="pill pill-cyan">点击柱条按批次下钻</span>
        </div>
        <div class="card-body">
          <RunTrendChart
            :runs="ov.perRunTrend"
            :selected-run-id="store.selectedRunId"
            @select-run="(id) => store.setRunFilter(store.selectedRunId === id ? null : id)"
          />
        </div>
      </div>

      <div class="glass-card">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <ShieldAlert :size="15" color="#f97316" />
            安全问题等级占比
          </h3>
          <span class="pill pill-amber">按风险评分分级</span>
        </div>
        <div class="card-body">
          <SeverityPieChart
            :items="ov.severityDistribution"
            @select-severity="(s) => store.setSeverityFilter(store.selectedSeverity === s ? 'ALL' : s)"
          />
        </div>
      </div>
    </section>

    <!-- Charts Row 2 -->
    <section class="grid-2-geo" v-if="ov">
      <div class="glass-card">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <Globe2 :size="15" color="#38bdf8" />
            安全问题地区分布态势（中国省市 / 全球节点动态地图）
          </h3>
          <span class="pill pill-emerald">支持缩放与点击联动筛选</span>
        </div>
        <div class="card-body">
          <GeoDistributionPanel
            :china-regions="ov.chinaRegionDistribution"
            :global-regions="ov.globalRegionDistribution"
            :geo-points="ov.geoPoints"
            :selected-region="store.selectedRegion"
            @select-region="(r) => store.setRegionFilter(r)"
          />
        </div>
      </div>

      <div class="right-stack">
        <div class="glass-card">
          <div class="glass-card-header">
            <h3 class="glass-card-title">高发漏洞类别前十排行（121 类矩阵）</h3>
          </div>
          <div class="card-body" style="padding-top:6px">
            <VulnClassBarChart :items="ov.topVulnClasses" />
          </div>
        </div>
      </div>
    </section>

    <!-- Row 3 -->
    <section class="grid-url-feed" v-if="ov">
      <div class="glass-card">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <Link2 :size="15" color="#818cf8" />
            受影响网址资产风险排行（含地区、等级与数量）
          </h3>
          <span class="pill pill-slate mono">共 {{ ov.topAffectedUrls.length }} 个网址</span>
        </div>
        <div class="table-wrap" style="max-height: 310px; overflow: auto">
          <table class="data-table">
            <thead>
              <tr>
                <th>受影响网址</th>
                <th>最高等级</th>
                <th>问题数</th>
                <th>严重 / 高 / 中 / 低</th>
                <th>地区分布</th>
                <th>目标地址</th>
                <th>漏洞类</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="u in ov.topAffectedUrls.slice(0, 15)" :key="u.targetUrl">
                <td class="mono url-cell" :title="u.targetUrl">{{ u.targetUrl }}</td>
                <td><SeverityBadge :severity="u.highestSeverity" :cvss="u.maxCvss" /></td>
                <td class="mono" style="font-weight:700;color:var(--accent-cyan)">{{ u.totalCount }}</td>
                <td class="mono">
                  <span style="color:var(--sev-critical);font-weight:600">{{ u.criticalCount }}</span> /
                  <span style="color:var(--sev-high);font-weight:600">{{ u.highCount }}</span> /
                  <span style="color:var(--sev-medium);font-weight:600">{{ u.mediumCount }}</span> /
                  <span style="color:var(--sev-low);font-weight:600">{{ u.lowCount }}</span>
                </td>
                <td>{{ u.regionName }}</td>
                <td class="mono" style="color:var(--text-secondary)">{{ u.targetIp || '-' }}</td>
                <td>
                  <span v-for="vc in u.vulnClasses.slice(0, 3)" :key="vc" class="pill pill-slate mono" style="margin-right:4px">
                    {{ vc }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="glass-card">
        <div class="glass-card-header">
          <h3 class="glass-card-title">
            <Radio :size="15" color="#10b981" />
            多智能体实时协作动态
          </h3>
          <span class="pill pill-emerald">实时推送</span>
        </div>
        <div class="live-feed-list">
          <div v-if="store.liveFeed.length === 0" class="feed-empty">
            等待实时事件推送… 您可以点击左上角「手动发起新测试任务」，或在「智能体编排调度」手动派发智能体并录入问题，这里会实时联动刷新。
          </div>
          <div v-for="ev in store.liveFeed" :key="ev.id" class="feed-item">
            <div class="feed-type">{{ ev.typeLabel || sseEventZh(ev.type) }}</div>
            <div class="feed-msg">{{ ev.summary }}</div>
            <div class="feed-ts mono">{{ ev.ts.slice(11, 19) }}</div>
          </div>

          <div class="team-mini-title">各智能体团队产出概览（全部 {{ ov.agentTeamOutputs.length }} 组 · 覆盖 #1~#65）</div>
          <div v-for="team in ov.agentTeamOutputs" :key="team.team" class="team-mini-row">
            <span>{{ team.teamLabel }}</span>
            <span class="mono" style="color:var(--accent-cyan);font-weight:600">{{ team.findingsCount }} 发现 · {{ team.completedAgents }}/{{ team.activeAgents }}/{{ team.totalAgents }}</span>
          </div>
        </div>
      </div>
    </section>

    <!-- Row 4: Security Findings Detail Table -->
    <section class="glass-card" v-if="ov">
      <div class="glass-card-header">
        <h3 class="glass-card-title">每次测试检出安全问题明细（点击任意行查看证据与处置流转）</h3>
        <input
          class="input"
          v-model="urlKeyword"
          placeholder="快速搜索网址 / 编号 / 标题 / 地区..."
          style="width: 280px"
        />
      </div>
      <div class="table-wrap" style="max-height: 400px; overflow: auto">
        <table class="data-table">
          <thead>
            <tr>
              <th>编号</th>
              <th>安全等级</th>
              <th>安全问题标题</th>
              <th>受影响网址</th>
              <th>地区分布</th>
              <th>漏洞类</th>
              <th>发现智能体</th>
              <th>所属测试批次</th>
              <th>处置状态</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="f in filteredRecentFindings"
              :key="f.id"
              style="cursor:pointer"
              @click="activeFinding = f"
            >
              <td class="mono" style="color:var(--accent-cyan);font-weight:600">{{ f.findingCode }}</td>
              <td><SeverityBadge :severity="f.severity" :cvss="f.cvssScore" /></td>
              <td style="max-width:240px">{{ f.title }}</td>
              <td class="mono url-cell" :title="f.targetUrl">{{ f.targetUrl }}</td>
              <td>
                <span class="pill pill-slate">{{ f.regionName }}</span>
              </td>
              <td class="mono">{{ f.vulnClassId }}</td>
              <td style="white-space:nowrap">
                <span style="color:var(--text-secondary)">#{{ f.agentId }} {{ agentNameZh(f.agentId, f.agentCode) }}</span>
              </td>
              <td style="max-width:180px;font-size:12px" @click.stop>
                <router-link :to="`/runs/${f.runId}`" style="color:var(--accent-cyan);text-decoration:none">
                  {{ cleanRunNameZh(f.runName) }}
                </router-link>
              </td>
              <td>
                <span class="pill" :class="f.status === 'REMEDIATED' ? 'pill-emerald' : f.qaStatus === 'APPROVED' ? 'pill-cyan' : 'pill-amber'">
                  {{ findingStatusZh(f.status) }}
                </span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <LaunchTaskModal v-if="showLaunchModal" @close="showLaunchModal = false" />
    <FindingDetailDrawer
      v-if="activeFinding"
      :finding="activeFinding"
      @close="activeFinding = null"
      @updated="handleFindingUpdated"
    />
  </div>
</template>

<style scoped>
.dashboard-page { display: flex; flex-direction: column; gap: 16px; }
.filter-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 12px 16px; }
.filter-group { display: flex; align-items: center; gap: 8px; }
.filter-group label { font-size: 12px; color: var(--text-secondary); white-space: nowrap; }
.kpi-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 12px; }
.kpi-card { padding: 14px 16px; position: relative; overflow: hidden; }
.kpi-card::before { content: ''; position: absolute; top: 0; left: 0; right: 0; height: 2px; }
.accent-cyan::before { background: linear-gradient(90deg, #06b6d4, transparent); }
.accent-red::before { background: linear-gradient(90deg, #ef4444, transparent); }
.accent-indigo::before { background: linear-gradient(90deg, #6366f1, transparent); }
.accent-amber::before { background: linear-gradient(90deg, #f59e0b, transparent); }
.accent-emerald::before { background: linear-gradient(90deg, #10b981, transparent); }
.accent-purple::before { background: linear-gradient(90deg, #a855f7, transparent); }
.kpi-top { display: flex; align-items: center; justify-content: space-between; font-size: 12px; color: var(--text-secondary); }
.kpi-value { font-size: 28px; font-weight: 800; margin: 8px 0 6px; letter-spacing: -0.02em; }
.kpi-foot { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 6px; font-size: 11px; color: var(--text-secondary); }
.grid-2-wide { display: grid; grid-template-columns: minmax(0, 1.75fr) minmax(0, 1fr); gap: 16px; }
.grid-2-geo { display: grid; grid-template-columns: minmax(0, 1.65fr) minmax(0, 1fr); gap: 16px; }
.grid-url-feed { display: grid; grid-template-columns: minmax(0, 1.75fr) minmax(0, 1fr); gap: 16px; }
.card-body { padding: 14px 16px; }
.url-cell { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--accent-cyan); font-size: 12px; }
.live-feed-list { padding: 12px 14px; max-height: 310px; overflow-y: auto; display: flex; flex-direction: column; gap: 8px; }
.feed-empty { font-size: 12px; color: var(--text-secondary); background: var(--bg-elevated); border: 1px dashed var(--border-subtle); border-radius: 8px; padding: 10px 12px; line-height: 1.5; }
.feed-item { padding: 8px 10px; border-radius: 8px; background: rgba(16, 185, 129, 0.08); border: 1px solid rgba(16, 185, 129, 0.24); }
.feed-type { font-size: 11px; color: var(--accent-emerald); font-weight: 700; }
.feed-msg { font-size: 12px; margin-top: 2px; color: var(--text-primary); }
.feed-ts { font-size: 10.5px; color: var(--text-muted); margin-top: 2px; }
.team-mini-title { margin-top: 6px; font-size: 11.5px; font-weight: 600; color: var(--text-secondary); border-top: 1px solid var(--border-subtle); padding-top: 8px; }
.team-mini-row { display: flex; justify-content: space-between; align-items: center; font-size: 12px; padding: 4px 0; color: var(--text-secondary); }
@media (max-width: 1280px) {
  .kpi-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .grid-2-wide, .grid-2-geo, .grid-url-feed { grid-template-columns: 1fr; }
}
</style>
