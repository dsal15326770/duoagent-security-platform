<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { CheckCircle2, Layers, Play, Plus, ShieldCheck, Terminal, XCircle } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type { GateManifestSummary, LedgerCell, LedgerStats, VerifierExecution } from '@/types'
import LedgerGenerateModal from '@/components/LedgerGenerateModal.vue'
import LedgerClosureModal from '@/components/LedgerClosureModal.vue'
import {
  agentNameZh,
  cleanRunNameZh,
  ledgerResultZh,
  ledgerStatusZh,
  verifierStageZh,
  verifierStepZh
} from '@/utils/zhMap'

const store = usePlatformStore()
const currentRunId = ref<number | null>(store.selectedRunId || store.runs[0]?.run.id || null)
const cells = ref<LedgerCell[]>([])
const stats = ref<LedgerStats | null>(null)
const verifierHistory = ref<VerifierExecution[]>([])
const verifierScripts = ref<string[]>([])
const gateManifest = ref<GateManifestSummary | null>(null)
const gateFilter = ref<'ALL' | 'delivery' | 'pre-report' | 'post-test' | 'conditional'>('ALL')
const statusFilter = ref('ALL')
const runningStage = ref('')
const activeLog = ref<VerifierExecution | null>(null)
const notice = ref('')
const showLedgerGenerate = ref(false)
const closingCell = ref<{ cell: LedgerCell; result: 'CONFIRMED' | 'NO-RESULT' } | null>(null)

const stages = computed(() => [
  {
    id: 'selfcheck',
    label: '技能包完整性自检',
    desc: `校验 65 智能体 / 121 漏洞类 / ${store.skillSummary?.totalSchemas || 62} Schema / ${verifierScripts.value.length || 61} 校验脚本静态不变量`
  },
  {
    id: 'sample',
    label: '确定性契约与单元测试回归',
    desc: '执行门禁等价审计、65 智能体契约与拓扑防漂移、反取证规范及全量正负例单元测试'
  },
  {
    id: 'pre-test',
    label: '测试前门禁（pre-test）',
    desc: '启动前全套仓库契约、拓扑、单元测试与自检离线核查'
  },
  {
    id: 'post-test',
    label: '测试后门禁（post-test）',
    desc: '账本审计、结构化 Schema、条目计数、覆盖率核对、证据哈希清单与越界审计'
  },
  {
    id: 'pre-report',
    label: '报告前门禁（pre-report）',
    desc: '控制面状态链、明文凭据防泄露、内网与专项事实层、遥测保留、回滚与跨智能体一致性'
  },
  {
    id: 'delivery',
    label: '最终交付硬门禁（delivery）',
    desc: 'Fail-Closed 全量超集校验：强制覆盖全部适用 post-test 与 pre-report 门禁并核验回滚闭环'
  },
  {
    id: 'schema-audit',
    label: '全量工件 Schema 审计（schema-audit）',
    desc: `按 ${store.skillSummary?.totalSchemas || 62} 份机器可读 JSON Schema 校验工作区全部结构化工件，捕获字段漂移与 ID 重复`
  },
  {
    id: 'specialist-validation-audit',
    label: 'Phase3 专家验证契约审计（#3~#18）',
    desc: '离线核验 reproduction-environment / research-campaign / vuln-validation 正反对照与预算闭环'
  },
  {
    id: 'specialist-domain-audit',
    label: 'Phase3 专项域安全边界审计（#25~#65）',
    desc: '离线核验云原生/移动/Web3/AI/协议/供应链/内核/硬件/工控的 domain-assessment 与 safety-envelope'
  },
  {
    id: 'internal-audit',
    label: '内网事实层审计（internal-audit）',
    desc: '交叉核验 network-context / host-baseline / tunnel / service-validation / impact-proof 引用与回滚状态'
  },
  {
    id: 'purple-team-audit',
    label: '紫队控制与遥测审计（purple-team-audit）',
    desc: '离线核验 control-validation / telemetry-observation / canary / c2-session / opsec-risk 契约与审批窗'
  },
  {
    id: 'e2e-vuln-audit',
    label: '端到端漏洞验证闭环审计（v2026.12.6）',
    desc: '校验 e2e-vulnerability-validation 与端到端复现验证证据链完整性'
  },
  {
    id: 'context-fidelity-audit',
    label: '上下文保真与重水合审计（v2026.12.6）',
    desc: '校验长程多智能体协作中的 context-rehydration-manifest 防漂移与状态还原'
  },
  {
    id: 'assessment-chain-audit',
    label: '评估链路全流程契约审计（v2026.12.6）',
    desc: '核验侦察→验证→复核→报告全链路 assessment-chain-contract 闭环'
  },
  {
    id: 'adaptive-c2-build-audit',
    label: '自适应 C2 构建规范审计（v2026.12.6）',
    desc: '核验 c2-build-plan / c2-capability-profile 与可回滚构建清单'
  },
  {
    id: 'c2-operator-control-audit',
    label: 'C2 操作员控制与终止开关审计（v2026.12.6）',
    desc: '校验 c2-operator-control 与 kill-switch 紧急终止开关合规证据'
  },
  {
    id: 'c2-runtime-receipt-audit',
    label: 'C2 运行时回执链审计（v2026.12.6）',
    desc: '核验 c2-runtime-receipt / c2-teardown-receipt 全程不可抵赖回执链'
  }
])

const filteredGates = computed(() => {
  const list = gateManifest.value?.gates || []
  if (gateFilter.value === 'ALL') return list
  if (gateFilter.value === 'conditional') return list.filter((g) => g.conditionalSpecialist)
  return list.filter((g) => g.stages.includes(gateFilter.value))
})

async function loadAll() {
  if (!currentRunId.value && store.runs.length > 0) {
    currentRunId.value = store.runs[0].run.id
  }
  const [hist, scripts, manifest] = await Promise.all([
    api.getVerifierHistory(null),
    api.getVerifierScripts(),
    api.getSkillGateManifest()
  ])
  verifierHistory.value = hist
  verifierScripts.value = scripts
  gateManifest.value = manifest
  if (hist.length > 0 && !activeLog.value) activeLog.value = hist[0]

  if (currentRunId.value) {
    const [cList, cStats] = await Promise.all([
      api.listLedgerCells(currentRunId.value, { status: statusFilter.value }),
      api.getLedgerStats(currentRunId.value)
    ])
    cells.value = cList
    stats.value = cStats
  }
}

async function onLedgerGenerated(count: number) {
  showLedgerGenerate.value = false
  notice.value = `已根据输入的真实范围生成 ${count} 个新的待测任务账本格（尚未执行检测）`
  await loadAll()
  await store.loadOverview()
}

async function onLedgerClosed() {
  const selected = closingCell.value
  closingCell.value = null
  if (!selected) return
  notice.value = `账本格 ${selected.cell.cellId} 已按所选真实证据闭合（结论：${ledgerResultZh(selected.result)}）`
  await loadAll()
  await store.loadOverview()
}

async function triggerVerifier(stage: string) {
  runningStage.value = stage
  notice.value = `正在调用 pentest-skill v${store.skillSummary?.schemaVersion || '2026.12.6'} 确定性校验器执行「${verifierStageZh(stage)}」...`
  try {
    const res = await api.runVerifier({ runId: currentRunId.value, stage })
    activeLog.value = res
    notice.value = `校验「${verifierStageZh(stage)}」执行完成：${res.overallPass ? '全部通过' : '发现阻断项（退出码 ' + res.exitCode + '）'}，通过 ${res.passedSteps}/${res.totalSteps} 步，耗时 ${res.durationMs} 毫秒`
    await loadAll()
    await store.loadOverview()
  } catch (e: any) {
    notice.value = '执行失败：' + (e?.response?.data?.error || e.message)
  } finally {
    runningStage.value = ''
  }
}

function parseSteps(jsonStr: string) {
  try {
    return JSON.parse(jsonStr || '[]')
  } catch {
    return []
  }
}

onMounted(loadAll)
watch([currentRunId, statusFilter], loadAll)
</script>

<template>
  <div class="lv-page">
    <div v-if="notice" class="notice-bar">{{ notice }}</div>

    <!-- Verifier Runner Panel -->
    <section class="glass-card">
      <div class="glass-card-header" style="flex-wrap:wrap">
        <h3 class="glass-card-title">
          <ShieldCheck :size="16" color="#10b981" />
          确定性机械校验门禁（清单驱动 · {{ gateManifest?.totalGates || 0 }} 项门禁 / {{ verifierScripts.length }} 个脚本）
        </h3>
        <div style="display:flex;align-items:center;gap:8px">
          <span style="font-size:12px;color:var(--text-secondary)">目标批次工作区</span>
          <select class="select" v-model="currentRunId">
            <option v-for="r in store.runs" :key="r.run.id" :value="r.run.id">{{ cleanRunNameZh(r.run.name) }}</option>
          </select>
        </div>
      </div>

      <div class="verifier-grid">
        <div v-for="s in stages" :key="s.id" class="stage-card" :class="{ delivery: s.id === 'delivery' }">
          <div>
            <div class="stage-name">{{ s.label }}</div>
            <div class="stage-desc">{{ s.desc }}</div>
          </div>
          <button
            class="btn btn-sm"
            :class="s.id === 'delivery' ? 'btn-emerald' : 'btn-primary'"
            style="margin-top:10px;width:fit-content"
            :disabled="runningStage !== ''"
            @click="triggerVerifier(s.id)"
          >
            <Play :size="12" /> {{ runningStage === s.id ? '校验执行中...' : '立即执行校验' }}
          </button>
        </div>
      </div>

      <!-- Verifier Results & Log -->
      <div class="verifier-split" v-if="verifierHistory.length > 0">
        <div class="hist-list">
          <div class="sub-head">校验历史记录（最新 {{ verifierHistory.length }} 条）</div>
          <div
            v-for="h in verifierHistory"
            :key="h.id"
            class="hist-item"
            :class="{ active: activeLog?.id === h.id }"
            @click="activeLog = h"
          >
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
              <span style="font-weight:700;font-size:12px;color:var(--text-primary)">{{ verifierStageZh(h.stage) }}</span>
              <span class="pill" :class="h.overallPass ? 'pill-emerald' : 'pill-red'">
                {{ h.overallPass ? '通过' : '阻断' }} {{ h.passedSteps }}/{{ h.totalSteps }}
              </span>
            </div>
            <div class="mono" style="font-size:11px;color:var(--text-muted);margin-top:4px">
              退出码={{ h.exitCode }} · {{ h.durationMs }}毫秒 · {{ h.executedAt?.slice(0, 19).replace('T', ' ') }}
            </div>
          </div>
        </div>

        <div class="log-detail" v-if="activeLog">
          <div class="sub-head"><Terminal :size="13" /> 各步骤结果与终端输出（{{ verifierStageZh(activeLog.stage) }}）</div>
          <div class="step-pills">
            <span
              v-for="st in parseSteps(activeLog.resultsJson)"
              :key="st.name"
              class="pill"
              :class="st.ok ? 'pill-emerald' : 'pill-red'"
            >
              <CheckCircle2 v-if="st.ok" :size="11" />
              <XCircle v-else :size="11" />
              {{ verifierStepZh(st.name) }}（退出码 {{ st.exit_code }}）
            </span>
          </div>
          <pre class="stdout-box mono">{{ activeLog.stdoutLog }}</pre>
        </div>
      </div>
    </section>

    <!-- Gate Manifest Parity Matrix (gate-manifest.json) -->
    <section class="glass-card" v-if="gateManifest && gateManifest.totalGates > 0">
      <div class="glass-card-header" style="flex-wrap:wrap">
        <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
          <h3 class="glass-card-title">
            <Layers :size="15" color="#38bdf8" />
            统一门禁清单与交付等价矩阵（gate-manifest.json · 共 {{ gateManifest.totalGates }} 项）
          </h3>
          <span class="pill pill-emerald">交付等价必检 {{ gateManifest.parityRequiredCount }} 项</span>
          <span class="pill pill-purple">条件专项门禁 {{ gateManifest.conditionalSpecialistCount }} 项</span>
        </div>
        <div class="filter-pills">
          <button class="f-btn" :class="{ active: gateFilter === 'ALL' }" @click="gateFilter = 'ALL'">全部（{{ gateManifest.totalGates }}）</button>
          <button class="f-btn" :class="{ active: gateFilter === 'delivery' }" @click="gateFilter = 'delivery'">delivery 交付门禁</button>
          <button class="f-btn" :class="{ active: gateFilter === 'pre-report' }" @click="gateFilter = 'pre-report'">pre-report</button>
          <button class="f-btn" :class="{ active: gateFilter === 'post-test' }" @click="gateFilter = 'post-test'">post-test</button>
          <button class="f-btn" :class="{ active: gateFilter === 'conditional' }" @click="gateFilter = 'conditional'">条件高危专项</button>
        </div>
      </div>

      <div style="overflow:auto;max-height:340px">
        <table class="data-table">
          <thead>
            <tr>
              <th>门禁项</th>
              <th>脚本 / 构建器</th>
              <th>适用阶段</th>
              <th>交付等价</th>
              <th>触发条件（智能体 / 产物）</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="g in filteredGates" :key="g.id">
              <td style="white-space:nowrap">
                <div style="font-weight:600;color:var(--text-primary)">{{ verifierStepZh(g.id) }}</div>
                <div class="mono" style="font-size:11px;color:var(--text-muted)">{{ g.id }}</div>
              </td>
              <td class="mono" style="font-size:11.5px;color:var(--accent-cyan);white-space:nowrap">{{ g.script || g.builder }}</td>
              <td style="white-space:nowrap">
                <span
                  v-for="st in g.stages"
                  :key="st"
                  class="pill"
                  :class="st === 'delivery' ? 'pill-emerald' : 'pill-slate'"
                  style="margin-right:4px"
                >{{ st }}</span>
              </td>
              <td style="white-space:nowrap">
                <span class="pill" :class="g.parityRequired ? 'pill-cyan' : 'pill-slate'">
                  {{ g.parityRequired ? '强制超集' : '阶段专属' }}
                </span>
              </td>
              <td style="font-size:11.5px;color:var(--text-secondary)">
                <span v-if="g.applicabilityType === 'always'">始终执行</span>
                <span v-else-if="g.triggerAgentIds?.length">
                  智能体 {{ g.triggerAgentIds.map((id) => `#${id} ${agentNameZh(id)}`).join('、') }}
                </span>
                <span v-else>{{ g.applicabilityType || '-' }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- Ledger Matrix Panel -->
    <section class="glass-card">
      <div class="glass-card-header" style="flex-wrap:wrap">
        <div style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
          <h3 class="glass-card-title">任务账本强制层（接口端点 × 漏洞类别 × 参数类型）</h3>
          <select class="select" v-model="statusFilter">
            <option value="ALL">全部状态</option>
            <option value="OPEN">待测试</option>
            <option value="CLOSED">已闭合</option>
            <option value="SKIP-DESTRUCTIVE">红线跳过</option>
          </select>
        </div>
        <button class="btn btn-sm btn-emerald" :disabled="!currentRunId" @click="showLedgerGenerate = true">
          <Plus :size="13" /> 生成账本任务格
        </button>
      </div>

      <div class="ledger-kpis" v-if="stats">
        <span class="pill pill-slate mono">总格数：{{ stats.totalCells }}</span>
        <span class="pill pill-amber mono">待测试：{{ stats.openCount }}</span>
        <span class="pill pill-emerald mono">已闭合：{{ stats.closedCount }}</span>
        <span class="pill pill-red mono">确认命中：{{ stats.confirmedCount }}</span>
        <span class="pill pill-cyan mono">闭环率：{{ stats.closureRate }}%</span>
      </div>

      <div style="overflow:auto;max-height:420px">
        <table class="data-table">
          <thead>
            <tr>
              <th>账本编号</th>
              <th>接口端点</th>
              <th>漏洞类</th>
              <th>参数类型</th>
              <th>状态</th>
              <th>编码覆盖</th>
              <th>测试结论</th>
              <th>证据路径</th>
              <th>手动关格</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in cells" :key="c.id">
              <td class="mono" style="color:var(--accent-cyan);font-weight:700">{{ c.cellId }}</td>
              <td class="mono">{{ c.endpoint }}</td>
              <td><span class="pill pill-slate mono">{{ c.vulnClass }}</span></td>
              <td class="mono">{{ c.paramType }}</td>
              <td>
                <span class="pill" :class="c.status === 'CLOSED' ? 'pill-emerald' : c.status === 'OPEN' ? 'pill-amber' : 'pill-purple'">
                  {{ ledgerStatusZh(c.status) }}
                </span>
              </td>
              <td class="mono">{{ c.encodingsTested }}/{{ c.encodingsRequired }}</td>
              <td>
                <span v-if="c.result" class="pill" :class="c.result === 'CONFIRMED' ? 'pill-red' : 'pill-slate'">{{ ledgerResultZh(c.result) }}</span>
                <span v-else style="color:var(--text-muted)">-</span>
              </td>
              <td class="mono" style="font-size:11.5px;color:var(--text-muted)">{{ c.evidencePath || '-' }}</td>
              <td style="white-space:nowrap">
                <div v-if="c.status === 'OPEN'" style="display:flex;gap:5px">
                  <button class="btn btn-sm btn-emerald" @click="closingCell = { cell: c, result: 'NO-RESULT' }">无果闭合</button>
                  <button class="btn btn-sm btn-danger" @click="closingCell = { cell: c, result: 'CONFIRMED' }">确认命中</button>
                </div>
                <span v-else style="font-size:11.5px;color:var(--text-muted)">已闭环</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
    <LedgerGenerateModal v-if="showLedgerGenerate && currentRunId" :run-id="currentRunId" @close="showLedgerGenerate = false" @generated="onLedgerGenerated" />
    <LedgerClosureModal v-if="closingCell && currentRunId" :run-id="currentRunId" :cell="closingCell.cell" :result="closingCell.result" @close="closingCell = null" @closed="onLedgerClosed" />
  </div>
</template>

<style scoped>
.lv-page { display: flex; flex-direction: column; gap: 14px; }
.notice-bar { padding: 10px 14px; border-radius: 10px; background: rgba(16, 185, 129, 0.12); border: 1px solid rgba(16, 185, 129, 0.32); color: var(--accent-emerald); font-size: 13px; }
.verifier-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; padding: 14px 16px; }
.stage-card { background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 10px; padding: 12px 14px; display: flex; flex-direction: column; justify-content: space-between; }
.stage-card.delivery { border-color: rgba(16, 185, 129, 0.38); background: rgba(16, 185, 129, 0.06); }
.stage-name { font-size: 12.5px; font-weight: 700; color: var(--text-primary); }
.stage-desc { font-size: 11.5px; color: var(--text-secondary); margin-top: 5px; line-height: 1.48; }
.verifier-split { display: grid; grid-template-columns: 300px minmax(0, 1fr); border-top: 1px solid var(--border-subtle); }
.hist-list { border-right: 1px solid var(--border-subtle); padding: 12px; max-height: 320px; overflow-y: auto; display: flex; flex-direction: column; gap: 7px; background: var(--bg-elevated); }
.hist-item { padding: 9px 10px; border-radius: 8px; background: var(--bg-surface); border: 1px solid var(--border-subtle); cursor: pointer; }
.hist-item.active, .hist-item:hover { border-color: var(--accent-brand); background: var(--bg-hover); }
.log-detail { padding: 12px 16px; min-width: 0; }
.sub-head { display: flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 600; color: var(--text-secondary); margin-bottom: 8px; }
.step-pills { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 10px; }
.stdout-box { margin: 0; padding: 12px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 8px; max-height: 220px; overflow: auto; font-size: 11.5px; line-height: 1.5; color: var(--text-primary); white-space: pre-wrap; }
.ledger-kpis { display: flex; gap: 8px; flex-wrap: wrap; padding: 10px 16px; border-bottom: 1px solid var(--border-subtle); }
.filter-pills { display: flex; gap: 5px; flex-wrap: wrap; }
.f-btn { border: 1px solid var(--border-subtle); background: var(--bg-elevated); color: var(--text-secondary); border-radius: 7px; padding: 4px 10px; font-size: 11.5px; cursor: pointer; }
.f-btn.active { border-color: var(--accent-brand); color: var(--accent-cyan); background: rgba(14, 165, 233, 0.12); font-weight: 600; }
@media (max-width: 1180px) { .verifier-grid { grid-template-columns: repeat(2, 1fr); } .verifier-split { grid-template-columns: 1fr; } }
</style>
