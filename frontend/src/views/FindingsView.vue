<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Download, Search, Trash2 } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type { SecurityFinding, UrlAssetRiskItem } from '@/types'
import { agentNameZh, categoryZh, cleanRunNameZh, findingStatusZh, verificationStatusZh } from '@/utils/zhMap'
import SeverityBadge from '@/components/SeverityBadge.vue'
import FindingDetailDrawer from '@/components/FindingDetailDrawer.vue'
import PayloadReplayLab from '@/components/PayloadReplayLab.vue'

const store = usePlatformStore()
const route = useRoute()
const router = useRouter()
type FindingTab = 'findings' | 'urls' | 'payloads'
const initialTab = ['findings', 'urls', 'payloads'].includes(String(route.query.tab)) ? String(route.query.tab) as FindingTab : 'findings'
const tab = ref<FindingTab>(initialTab)
const findings = ref<SecurityFinding[]>([])
const urlAssets = ref<UrlAssetRiskItem[]>([])
const activeFinding = ref<SecurityFinding | null>(null)
const payloadCount = ref(0)

const routeRunId = Number(route.query.runId || 0)
const runId = ref<number | ''>(routeRunId > 0 ? routeRunId : '')
const initialPayloadFindingId = computed(() => {
  const value = Number(route.query.findingId || 0)
  return value > 0 ? value : null
})
const severity = ref('ALL')
const category = ref('ALL')
const region = ref('ALL')
const keyword = ref('')

async function loadData() {
  const params: Record<string, unknown> = {}
  if (runId.value !== '') params.runId = runId.value
  if (severity.value !== 'ALL') params.severity = severity.value
  if (category.value !== 'ALL') params.category = category.value
  if (region.value !== 'ALL') params.region = region.value
  if (keyword.value.trim()) params.keyword = keyword.value.trim()

  const [fList, uList] = await Promise.all([
    api.listFindings(params),
    api.getUrlSummary(runId.value === '' ? null : Number(runId.value))
  ])
  findings.value = fList
  urlAssets.value = uList
}

function exportReport(format: 'csv' | 'markdown') {
  const q = new URLSearchParams({ format })
  if (runId.value !== '') q.set('runId', String(runId.value))
  window.open(`/api/findings/export?${q.toString()}`, '_blank')
}

async function removeFinding(f: SecurityFinding, ev: Event) {
  ev.stopPropagation()
  if (!confirm(`确认删除安全问题 ${f.findingCode}？`)) return
  await api.deleteFinding(f.id)
  await loadData()
  await store.loadOverview()
}

function selectTab(next: FindingTab) {
  tab.value = next
  const query: Record<string, string> = { ...route.query as Record<string, string>, tab: next }
  if (runId.value === '') delete query.runId
  else query.runId = String(runId.value)
  router.replace({ query })
}

onMounted(loadData)
watch([runId, severity, category, region], loadData)
watch(runId, (value) => {
  const query: Record<string, string> = { ...route.query as Record<string, string>, tab: tab.value }
  if (value === '') delete query.runId
  else query.runId = String(value)
  router.replace({ query })
})
watch(() => route.query.tab, (value) => {
  if (['findings', 'urls', 'payloads'].includes(String(value))) tab.value = String(value) as FindingTab
})
watch(() => route.query.runId, (value) => {
  const id = Number(value || 0)
  const next = id > 0 ? id : ''
  if (runId.value !== next) runId.value = next
})
</script>

<template>
  <div class="findings-page">
    <div class="glass-card top-controls">
      <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
        <div class="mode-tabs">
          <button class="tab-btn" :class="{ active: tab === 'findings' }" @click="selectTab('findings')">安全问题明细（{{ findings.length }}）</button>
          <button class="tab-btn" :class="{ active: tab === 'urls' }" @click="selectTab('urls')">按受影响网址聚合（{{ urlAssets.length }}）</button>
          <button class="tab-btn" :class="{ active: tab === 'payloads' }" @click="selectTab('payloads')">确认 Payload 复现台（{{ payloadCount }}）</button>
        </div>

        <select class="select" v-model="runId">
          <option value="">全部测试批次</option>
          <option v-for="r in store.runs" :key="r.run.id" :value="r.run.id">{{ cleanRunNameZh(r.run.name) }}</option>
        </select>

        <select v-if="tab !== 'payloads'" class="select" v-model="severity">
          <option value="ALL">全部等级</option>
          <option value="CRITICAL">严重</option>
          <option value="HIGH">高危</option>
          <option value="MEDIUM">中危</option>
          <option value="LOW">低危</option>
          <option value="INFO">信息</option>
        </select>

        <select v-if="tab !== 'payloads'" class="select" v-model="category">
          <option value="ALL">全部类别</option>
          <option value="VULN">常规漏洞</option>
          <option value="ZDAY">零日发现</option>
          <option value="CHAIN">组合攻击链</option>
        </select>

        <div v-if="tab !== 'payloads'" style="display:flex;align-items:center;gap:6px">
          <input class="input" v-model="keyword" placeholder="搜索网址 / 漏洞类 / 标题 / 地区..." @keyup.enter="loadData" style="width:230px" />
          <button class="btn btn-sm" @click="loadData"><Search :size="14" /></button>
        </div>
      </div>

      <div v-if="tab !== 'payloads'" style="display:flex;gap:8px">
        <button class="btn btn-sm" @click="exportReport('csv')"><Download :size="13" /> 导出表格（CSV）</button>
        <button class="btn btn-sm btn-primary" @click="exportReport('markdown')"><Download :size="13" /> 导出文本报告</button>
      </div>
    </div>

    <div class="glass-card" v-if="tab === 'findings'">
      <div style="overflow-x:auto">
        <table class="data-table">
          <thead>
            <tr>
              <th>编号</th>
              <th>类别</th>
              <th>安全等级</th>
              <th>问题标题</th>
              <th>受影响网址</th>
              <th>地区分布</th>
              <th>漏洞类</th>
              <th>发现智能体</th>
              <th>复现细节</th>
              <th>所属测试批次</th>
              <th>处置状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="f in findings" :key="f.id" style="cursor:pointer" @click="activeFinding = f">
              <td class="mono" style="color:var(--accent-cyan);font-weight:700">{{ f.findingCode }}</td>
              <td><span class="pill pill-purple">{{ categoryZh(f.category) }}</span></td>
              <td><SeverityBadge :severity="f.severity" :cvss="f.cvssScore" /></td>
              <td style="max-width:240px">{{ f.title }}</td>
              <td class="mono url-cell" :title="f.targetUrl">{{ f.targetUrl }}</td>
              <td>
                <span class="pill pill-slate">{{ f.regionName }}</span>
                <div class="mono" style="font-size:10.5px;color:var(--text-muted)">{{ f.targetIp }}</div>
              </td>
              <td class="mono">{{ f.vulnClassId }}</td>
              <td style="white-space:nowrap">#{{ f.agentId }} {{ agentNameZh(f.agentId, f.agentCode) }}</td>
              <td style="white-space:nowrap">
                <span class="pill" :class="f.verificationPayload && f.reproductionSteps ? 'pill-emerald' : 'pill-amber'">
                  {{ verificationStatusZh(f.verificationStatus) }}
                </span>
              </td>
              <td style="font-size:12px;color:var(--text-secondary);max-width:170px">{{ cleanRunNameZh(f.runName) }}</td>
              <td>
                <span class="pill" :class="f.status === 'REMEDIATED' ? 'pill-emerald' : 'pill-cyan'">{{ findingStatusZh(f.status) }}</span>
              </td>
              <td>
                <button class="btn btn-sm btn-danger" @click="removeFinding(f, $event)"><Trash2 :size="12" /></button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="glass-card" v-else-if="tab === 'urls'">
      <div style="overflow-x:auto">
        <table class="data-table">
          <thead>
            <tr>
              <th>受影响完整网址</th>
              <th>最高风险等级</th>
              <th>检出问题数</th>
              <th>严重 / 高 / 中 / 低 / 信息</th>
              <th>地区与城市</th>
              <th>目标地址</th>
              <th>涉及漏洞类</th>
              <th>关联测试批次</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="u in urlAssets" :key="u.targetUrl">
              <td class="mono" style="color:var(--accent-cyan);word-break:break-all;max-width:300px">{{ u.targetUrl }}</td>
              <td><SeverityBadge :severity="u.highestSeverity" :cvss="u.maxCvss" /></td>
              <td class="mono" style="font-weight:800;font-size:15px">{{ u.totalCount }}</td>
              <td class="mono">
                <span style="color:var(--sev-critical)">{{ u.criticalCount }}</span> /
                <span style="color:var(--sev-high)">{{ u.highCount }}</span> /
                <span style="color:var(--sev-medium)">{{ u.mediumCount }}</span> /
                <span style="color:var(--sev-low)">{{ u.lowCount }}</span> /
                <span style="color:var(--text-muted)">{{ u.infoCount }}</span>
              </td>
              <td>{{ u.regionName }}（{{ u.city }}）</td>
              <td class="mono">{{ u.targetIp }}</td>
              <td>
                <span v-for="vc in u.vulnClasses" :key="vc" class="pill pill-slate mono" style="margin:2px">{{ vc }}</span>
              </td>
              <td style="font-size:12px;color:var(--text-secondary)">{{ u.runNames.map(cleanRunNameZh).join('、') }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="glass-card payload-card" v-else>
      <PayloadReplayLab
        :run-id="runId === '' ? null : Number(runId)"
        :initial-finding-id="initialPayloadFindingId"
        @count="payloadCount = $event"
      />
    </div>

    <FindingDetailDrawer
      v-if="activeFinding"
      :finding="activeFinding"
      @close="activeFinding = null"
      @updated="() => { loadData(); store.loadOverview() }"
    />
  </div>
</template>

<style scoped>
.findings-page { display: flex; flex-direction: column; gap: 14px; }
.top-controls { padding: 12px 16px; display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.mode-tabs { display: inline-flex; background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 8px; padding: 3px; }
.tab-btn { border: none; background: transparent; color: var(--text-secondary); padding: 5px 12px; border-radius: 6px; font-size: 12px; font-weight: 600; cursor: pointer; }
.tab-btn.active { background: rgba(14, 165, 233, 0.2); color: var(--accent-cyan); }
.url-cell { max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--accent-cyan); font-size: 12px; }
.payload-card { padding: 12px; min-width: 0; }
</style>
