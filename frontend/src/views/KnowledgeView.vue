<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { FileCode2, FileText, RefreshCw, Wrench } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'
import type {
  AgentSpec,
  ComplianceRegion,
  IntelSourceSpec,
  SchemaCatalogItem,
  SkillFileEntry,
  ToolchainProfileSpec,
  VulnClassSpec
} from '@/types'
import {
  agentNameZh,
  envConstraintZh,
  handoffEdgeZh,
  phaseZh,
  sideZh,
  teamZh,
  tierZh,
  toolchainProfileZh
} from '@/utils/zhMap'

const store = usePlatformStore()
const tab = ref<'agents' | 'matrix' | 'toolchains' | 'schemas' | 'vulns' | 'intel' | 'compliance' | 'files'>('agents')

const agents = ref<AgentSpec[]>([])
const toolchains = ref<ToolchainProfileSpec[]>([])
const schemas = ref<SchemaCatalogItem[]>([])
const vulnClasses = ref<VulnClassSpec[]>([])
const intelSources = ref<IntelSourceSpec[]>([])
const compliance = ref<ComplianceRegion[]>([])
const skillFiles = ref<SkillFileEntry[]>([])
const selectedFile = ref('')
const selectedContent = ref('')
const selectedFileMeta = computed(() => skillFiles.value.find((f) => f.relativePath === selectedFile.value))
const fileEditing = ref(false)
const fileDraft = ref('')
const fileCreating = ref(false)
const fileOnlyCustom = ref(false)
const newFileSlug = ref('')
const newFileTitle = ref('')
const newFileContent = ref('')
const compEditing = ref(false)
const compCreating = ref(false)
const emptyCompliance = (): ComplianceRegion => ({ code: '', name: '', laws: '', keyRules: '', disclosurePath: '', crossBorderRestricted: false, source: 'CUSTOM' })
const compDraft = ref<ComplianceRegion>(emptyCompliance())
const feedback = ref('')
const busy = ref(false)
const inspectedAgent = ref<AgentSpec | null>(null)
const search = ref('')

const templateFiles = computed(() => skillFiles.value.filter((f) => f.category === 'template'))

const structuralStats = computed(() => ({
  totalAgents: agents.value.length,
  requiresToolManifest: agents.value.filter((a) => a.requiresToolManifest).length,
  findingIndexProducers: agents.value.filter((a) => a.produces?.some((p) => p.type === 'finding_index')).length,
  footholdProducers: agents.value.filter((a) => a.footholdCandidateProducer).length,
  mutationAgents: agents.value.filter((a) => a.mutationCapable).length
}))

const coverageStates = [
  { code: 'DONE_FINDINGS', label: '已执行且有发现', pill: 'pill-emerald', desc: '已完成测试并产出可复现的结构化记录、工具运行日志与哈希证据。' },
  { code: 'DONE_ZERO', label: '已执行且为零结果', pill: 'pill-cyan', desc: '已完成完整覆盖且确认无异常，须附带运行参数、时间与零结果证明。' },
  { code: 'BLOCKED_SCOPE', label: '范围未授权阻断', pill: 'pill-amber', desc: '超出当前 scope.json 范围或修订版，须提交 replan/amendment 审批。' },
  { code: 'BLOCKED_SAFETY', label: '安全与健康熔断', pill: 'pill-red', desc: '触发错误率上限、账号锁定或目标健康退化等停止条件。' },
  { code: 'BLOCKED_TOOL', label: '工具能力缺失阻断', pill: 'pill-purple', desc: '必需工具能力不可用且降级链耗尽，严禁静默删项或伪造覆盖。' },
  { code: 'BLOCKED_ACCESS', label: '网络或凭证不可达', pill: 'pill-slate', desc: '目标网络路径、认证上下文或外部依赖不可达，须留存脱敏重放证据。' },
  { code: 'NOT_APPLICABLE', label: '确证不适用', pill: 'pill-slate', desc: '有明确信号与复核确认该技术栈/对象不存在。' },
  { code: 'DEFERRED_APPROVED', label: '客户书面豁免延期', pill: 'pill-amber', desc: '经授权方书面签批延期或豁免，须记录有效期、审批人与剩余风险。' }
]

const capabilityMatrixLanes = [
  { lane: 'P0A', title: '合同、范围、风险与停止条件', owner: '#1 总控调度官', method: '只读契约建模', artifacts: 'scope.json / scope-amendment / authorization-envelope', gate: '时间窗、目标、预算、SHA-256 与停止条件全过' },
  { lane: 'P0B', title: '工具与执行环境只读预检', owner: '控制平面 / 59 需工具角色', method: 'allow-list --version/--help', artifacts: 'tool-plan.json / tool-manifest.json', gate: 'Plan 哈希对齐，READY 工具能力覆盖 Profile 必需能力' },
  { lane: 'P1A', title: '被动外部种子与所有权画像', owner: '#2 资产侦察与测绘', method: '被动情报与归属核验', artifacts: 'asset-observations.jsonl / asset-inventory.json', gate: '区分 first-party/第三方/DISCOVERED_UNSCOPED，不自动扩权' },
  { lane: 'P1B', title: '主机、传输、服务与 TLS 边缘架构', owner: '#2 资产侦察与测绘', method: '预算受控只读探测', artifacts: 'service-inventory.json / actions-recon.jsonl', gate: '多信号交叉去误报，动作记录绑定预算回执' },
  { lane: 'P1C', title: 'Web 内容、浏览器运行时与客户端边界', owner: '#2 资产侦察与测绘', method: '浏览器运行时与前端资产测绘', artifacts: 'web-surface.json / client-surface.json', gate: 'HAR/存储自动脱敏，仅保存 vault_handle_only 引用' },
  { lane: 'P1D', title: 'API、参数、身份角色与业务流测绘', owner: '#2 资产侦察与测绘', method: 'OpenAPI/GraphQL/多角色对比', artifacts: 'api-surface.json / auth-contexts.json / business-flows.json', gate: '逐端点记录 provenance 与角色/租户可见性矩阵' },
  { lane: 'P1E', title: 'Recon 合并、冲突消解与激活决策', owner: '#2 → 独立复核', method: '规范化去重与激活裁决', artifacts: 'recon-coverage.json / activation-decisions.json', gate: 'recon_contract_audit --final 通过且绑定 recon SHA-256' },
  { lane: 'P2', title: '专项漏洞与配置验证（含 6 维 0day）', owner: '#3~#18, #25~#40, #65', method: '最小只读验证 + 任务账本闭环', artifacts: '58 份 *.index.json / ledger.json / evidence/', gate: '40 种编码覆盖、证据哈希绑定、入口候选标记' },
  { lane: 'P3', title: '初始访问与 Foothold 立足点确认', owner: '25 入口候选 → #61', method: 'ACTIVE Finding Barrier + 双授权', artifacts: 'footholds.json / actions-foothold.jsonl', gate: '至少 1 条 CONFIRMED 入口 + 立足点与内网双书面授权' },
  { lane: 'P4', title: '主机基线、内网测绘与隧道核算', owner: '#61 内网资产拓扑测绘', method: '被动邻居优先 + 授权网段测绘', artifacts: 'network-context.json / internal-assets.json / tunnel-sessions.json', gate: 'internal_scope_audit 硬阻断 + 逐跳隧道回滚记录' },
  { lane: 'P5A/B', title: '本地提权、凭据元数据与秘密生命周期', owner: '#62 / #63', method: '最小权限跃迁 + vault 引用', artifacts: 'host-baseline.json / host-context.json / credentials-inventory.json', gate: '严禁明文密码/票据/私钥落盘，账号锁定原子计数' },
  { lane: 'P5C/P6', title: '身份图、内部服务、授权横向与高危专项', owner: '#41~#60, #64', method: '授权路径缩小主 scope + 专项硬阻断', artifacts: 'identity-graph.json / service-validations.json / authorized_paths.json', gate: 'LOTO / 供应链公网投毒 / 隔离虚机硬阻断 + 变更回滚' },
  { lane: 'P7/P8', title: '组合攻击链建模、影响证明与独立 QA', owner: '#19~#23', method: '全量组合枚举 + 职责分离独立复核', artifacts: 'attack-chains / impact-proofs.json / qa-decision-*.json', gate: '独立复核人 ≠ 产出人，去重/抽检/影响证明闭环' },
  { lane: 'P9', title: '目标回滚、本地清理、三段式报告与交付', owner: '#24 / 19 变更智能体', method: '目标恢复与本地清理严格分离', artifacts: 'cleanup-manifest.json / report-index.json / data-purge-plan.json', gate: 'delivery 全量超集（46 门禁）+ Phase 3 专家验证/专项域审计 + 遥测保留' }
]

async function loadAll() {
  const [a, tp, sc, v, i, c, f] = await Promise.all([
    api.getSkillAgents(),
    api.getSkillToolchainProfiles(),
    api.getSkillSchemas(),
    api.getSkillVulnClasses(),
    api.getSkillIntelSources(),
    api.getComplianceRegions(),
    api.getSkillFiles()
  ])
  agents.value = a
  toolchains.value = tp
  schemas.value = sc
  vulnClasses.value = v
  intelSources.value = i
  compliance.value = c
  skillFiles.value = f
}

async function openFile(path: string) {
  try {
    const res = await api.getSkillFileContent(path)
    selectedFile.value = path
    selectedContent.value = res.content
    fileDraft.value = res.content
    fileEditing.value = false
    tab.value = 'files'
    feedback.value = ''
  } catch (error) { showError(error) }
}

function showError(error: unknown) {
  const response = error as { response?: { data?: { error?: string } }; message?: string }
  feedback.value = response?.response?.data?.error || response?.message || '操作失败'
}

async function saveFile() {
  if (!store.isAdmin || !selectedFile.value || !selectedFileMeta.value?.editable || busy.value) return
  busy.value = true
  try {
    await api.saveSkillFile(selectedFile.value, fileDraft.value)
    skillFiles.value = await api.getSkillFiles()
    selectedContent.value = fileDraft.value
    fileEditing.value = false
    feedback.value = '知识文档已保存至平台数据库；外置技能原件和执行器未修改。'
  } catch (error) { showError(error) } finally { busy.value = false }
}

async function createFile() {
  if (!store.isAdmin || busy.value) return
  busy.value = true
  try {
    const created = await api.createSkillFile(newFileSlug.value.trim(), newFileTitle.value.trim(), newFileContent.value)
    skillFiles.value = await api.getSkillFiles()
    fileCreating.value = false
    newFileSlug.value = ''
    newFileTitle.value = ''
    newFileContent.value = ''
    await openFile(created.relativePath)
    feedback.value = '自定义知识文档已保存至平台数据库。'
  } catch (error) { showError(error) } finally { busy.value = false }
}

async function removeFile() {
  if (!store.isAdmin || !selectedFileMeta.value || selectedFileMeta.value.source === 'UPSTREAM' || busy.value) return
  const path = selectedFile.value
  const wasCustom = selectedFileMeta.value.source === 'CUSTOM'
  busy.value = true
  try {
    await api.deleteSkillFile(path)
    skillFiles.value = await api.getSkillFiles()
    if (wasCustom) {
      selectedFile.value = ''
      selectedContent.value = ''
      fileDraft.value = ''
    } else {
      await openFile(path)
    }
    feedback.value = wasCustom ? '自定义知识文档已删除。' : '已撤销覆盖，恢复展示外置技能包原文。'
  } catch (error) { showError(error) } finally { busy.value = false }
}

function beginCompliance(region?: ComplianceRegion) {
  compDraft.value = region ? { ...region } : emptyCompliance()
  compCreating.value = !region
  compEditing.value = true
  feedback.value = ''
}

async function saveCompliance() {
  if (!store.isAdmin || busy.value) return
  busy.value = true
  try {
    const { source: _source, ...payload } = compDraft.value
    if (compCreating.value) await api.createComplianceRegion(payload)
    else await api.saveComplianceRegion(compDraft.value.code, payload)
    compliance.value = await api.getComplianceRegions()
    compEditing.value = false
    feedback.value = '合规资料已保存至平台数据库。此资料供参考，不会放宽任务授权门禁。'
  } catch (error) { showError(error) } finally { busy.value = false }
}

async function removeCompliance(region: ComplianceRegion) {
  if (!store.isAdmin || region.source === 'UPSTREAM' || busy.value) return
  busy.value = true
  try {
    await api.deleteComplianceRegion(region.code)
    compliance.value = await api.getComplianceRegions()
    feedback.value = region.source === 'CUSTOM' ? '自定义地区合规资料已删除。' : '已撤销覆盖，恢复平台原始合规资料。'
  } catch (error) { showError(error) } finally { busy.value = false }
}

async function reloadFromDisk() {
  await api.reloadSkill()
  await store.loadSkillSummary()
  await loadAll()
}

onMounted(loadAll)
</script>

<template>
  <div class="kb-page">
    <div class="glass-card kb-header">
      <div class="mode-tabs">
        <button class="tab-btn" :class="{ active: tab === 'agents' }" @click="tab = 'agents'">65 智能体契约（{{ agents.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'matrix' }" @click="tab = 'matrix'">P0~P9 能力矩阵</button>
        <button class="tab-btn" :class="{ active: tab === 'toolchains' }" @click="tab = 'toolchains'">工具能力画像（{{ toolchains.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'schemas' }" @click="tab = 'schemas'">Schema 与模板（{{ schemas.length }}/{{ templateFiles.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'vulns' }" @click="tab = 'vulns'">121 漏洞类（{{ vulnClasses.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'intel' }" @click="tab = 'intel'">情报源（{{ intelSources.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'compliance' }" @click="tab = 'compliance'">地区合规（{{ compliance.length }}）</button>
        <button class="tab-btn" :class="{ active: tab === 'files' }" @click="tab = 'files'">技能包全量文件（{{ skillFiles.length }}）</button>
      </div>
      <div style="display:flex;gap:8px;align-items:center">
        <input class="input" v-model="search" placeholder="输入关键字检索..." style="width:200px" />
        <button v-if="store.isAdmin" class="btn btn-sm btn-primary" @click="reloadFromDisk"><RefreshCw :size="13" /> 重载本地技能包</button>
      </div>
    </div>
    <div v-if="feedback" class="glass-card kb-feedback" role="status">{{ feedback }}</div>
    <div class="glass-card kb-boundary">知识文档与地区合规可在平台数据库中编辑或新增；外置 pentest-skill 原件、Agent 执行契约、Verifier、Schema 和门禁不因这里的编辑而变化。执行性配置请使用相应专用模块。</div>

    <!-- 65 Agent Contracts -->
    <div class="glass-card" v-if="tab === 'agents'" style="overflow-x:auto">
      <div v-if="inspectedAgent" class="inspect-box">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;margin-bottom:8px;flex-wrap:wrap">
          <div style="display:flex;gap:7px;align-items:center;flex-wrap:wrap">
            <span class="pill pill-cyan mono">#{{ inspectedAgent.id }} {{ agentNameZh(inspectedAgent.id, inspectedAgent.code) }}</span>
            <span class="pill pill-slate">{{ toolchainProfileZh(inspectedAgent.toolchainProfile) }}</span>
            <span v-if="inspectedAgent.footholdCandidateProducer" class="pill pill-emerald">立足点入口候选</span>
            <span v-if="inspectedAgent.mutationCapable" class="pill pill-amber">含目标变更 · 需回滚证明</span>
          </div>
          <button class="btn btn-sm" @click="inspectedAgent = null">收起详情</button>
        </div>
        <div class="inspect-grid">
          <div class="inspect-col">
            <div class="ic-title">结构化产出工件（{{ inspectedAgent.produces?.length || 0 }}）</div>
            <div v-for="p in inspectedAgent.produces || []" :key="p.path" class="ic-row mono">{{ p.path }} · {{ p.type }}</div>
          </div>
          <div class="inspect-col">
            <div class="ic-title">显式移交下游（{{ inspectedAgent.handoffTo?.length || 0 }}）</div>
            <div v-for="h in inspectedAgent.handoffTo || []" :key="`${h.toAgentId}-${h.edgeType}`" class="ic-row">
              → #{{ h.toAgentId }} {{ agentNameZh(h.toAgentId) }}
              <span class="pill pill-slate" style="margin-left:4px">{{ handoffEdgeZh(h.edgeType) }}</span>
            </div>
          </div>
          <div class="inspect-col">
            <div class="ic-title">必读参考手册与授权要求</div>
            <div v-for="r in inspectedAgent.references || []" :key="r" class="ic-row mono" style="color:var(--accent-cyan);cursor:pointer" @click="openFile('references/' + r)">
              references/{{ r }}
            </div>
            <div v-if="inspectedAgent.requiresAuthorization?.length" class="ic-row" style="color:#f59e0b;margin-top:4px">
              需书面授权：{{ inspectedAgent.requiresAuthorization.join('、') }}
            </div>
          </div>
        </div>
      </div>

      <table class="data-table">
        <thead>
          <tr>
            <th>编号</th>
            <th>智能体名称（点击看契约）</th>
            <th>所属团队</th>
            <th>阶段</th>
            <th>工具画像</th>
            <th>契约属性</th>
            <th>风险</th>
            <th>移交边</th>
            <th>核心职责说明</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="a in agents.filter((x) => !search || (agentNameZh(x.id, x.code) + x.code + x.role + teamZh(x.team) + toolchainProfileZh(x.toolchainProfile)).toLowerCase().includes(search.toLowerCase()))" :key="a.id">
            <td class="mono" style="font-weight:700;white-space:nowrap">#{{ a.id }}</td>
            <td style="white-space:nowrap">
              <button class="link-btn" @click="inspectedAgent = a">{{ agentNameZh(a.id, a.code) }}</button>
            </td>
            <td style="white-space:nowrap"><span class="pill pill-slate">{{ teamZh(a.team) }}</span></td>
            <td style="white-space:nowrap">{{ phaseZh(a.phase) }}</td>
            <td style="white-space:nowrap"><span class="pill pill-cyan">{{ toolchainProfileZh(a.toolchainProfile) }}</span></td>
            <td style="white-space:nowrap">
              <span class="pill" :class="a.isConditional ? 'pill-purple' : 'pill-emerald'">{{ a.isConditional ? '条件' : '常驻' }}</span>
              <span v-if="a.footholdCandidateProducer" class="pill pill-emerald" style="margin-left:4px">入口</span>
              <span v-if="a.mutationCapable" class="pill pill-amber" style="margin-left:4px">变更</span>
            </td>
            <td style="white-space:nowrap">
              <span class="pill" :class="a.riskScore >= 5 ? 'pill-red' : a.riskScore >= 4 ? 'pill-amber' : 'pill-cyan'">
                {{ a.riskScore }}/5
              </span>
            </td>
            <td class="mono" style="white-space:nowrap">{{ a.handoffTo?.length || 0 }} 条</td>
            <td style="min-width:220px;max-width:300px;font-size:12px">{{ a.role }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- P0~P9 End-to-End Capability Matrix & Unified Coverage States -->
    <template v-else-if="tab === 'matrix'">
      <div class="glass-card" style="padding:14px 16px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:10px">
          <div>
            <div style="font-size:14px;font-weight:700;color:var(--text-primary)">
              pentest-skill v{{ store.skillSummary?.schemaVersion || '2026.12.4' }} 端到端能力矩阵与结构不变量（能力优先、工具可替换）
            </div>
            <div style="font-size:12px;color:var(--text-secondary);margin-top:2px">
              以统一覆盖状态替代“无发现即空白”，强制所有网络/认证/变更动作先经 scope.json、tool-manifest 与原子预算仲裁
            </div>
          </div>
          <div style="display:flex;gap:6px;flex-wrap:wrap">
            <button class="btn btn-sm" @click="openFile('references/methodologies/end-to-end-capability-matrix.md')">查阅能力矩阵原文</button>
            <button class="btn btn-sm" @click="openFile('docs/agent-handoff-topology.md')">查阅 65 角色移交拓扑</button>
            <button class="btn btn-sm" @click="openFile('references/post-exploitation/internal-truth-layer.md')">查阅内网事实层规范</button>
          </div>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap">
          <span class="pill pill-cyan mono">独立角色契约：{{ structuralStats.totalAgents }}</span>
          <span class="pill pill-emerald mono">需工具预检：{{ structuralStats.requiresToolManifest }}</span>
          <span class="pill pill-cyan mono">Finding Index 生产方：{{ structuralStats.findingIndexProducers }}</span>
          <span class="pill pill-emerald mono">立足点入口候选：{{ structuralStats.footholdProducers }}</span>
          <span class="pill pill-amber mono">变更/强制回滚角色：{{ structuralStats.mutationAgents }}</span>
        </div>
      </div>

      <div class="glass-card" style="padding:14px 16px">
        <div style="font-size:13px;font-weight:700;color:var(--text-primary);margin-bottom:10px">
          8 类统一覆盖状态契约（严禁将未执行、被拦截或解析失败伪装为空发现数组）
        </div>
        <div class="cov-grid">
          <div v-for="cs in coverageStates" :key="cs.code" class="cov-card">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:6px">
              <span style="font-size:12px;font-weight:700;color:var(--text-primary)">{{ cs.label }}</span>
              <span class="pill mono" :class="cs.pill">{{ cs.code }}</span>
            </div>
            <div style="font-size:11.5px;color:var(--text-secondary);margin-top:5px;line-height:1.45">{{ cs.desc }}</div>
          </div>
        </div>
      </div>

      <div class="glass-card" style="overflow-x:auto">
        <div class="glass-card-header">
          <h3 class="glass-card-title">P0A → P9 全生命周期 14 条能力泳道与验收门禁</h3>
        </div>
        <table class="data-table">
          <thead>
            <tr><th>阶段泳道</th><th>核心能力域</th><th>责任智能体</th><th>执行方式</th><th>机器可读产物</th><th>阶段进入/交付门禁</th></tr>
          </thead>
          <tbody>
            <tr v-for="l in capabilityMatrixLanes.filter((x) => !search || (x.lane + x.title + x.owner + x.artifacts + x.gate).toLowerCase().includes(search.toLowerCase()))" :key="l.lane">
              <td class="mono" style="font-weight:700;color:var(--accent-cyan);white-space:nowrap">{{ l.lane }}</td>
              <td style="font-weight:600;white-space:nowrap">{{ l.title }}</td>
              <td style="white-space:nowrap"><span class="pill pill-slate">{{ l.owner }}</span></td>
              <td style="font-size:12px;color:var(--text-secondary)">{{ l.method }}</td>
              <td class="mono" style="font-size:11px;color:var(--accent-cyan)">{{ l.artifacts }}</td>
              <td style="font-size:12px;color:var(--text-primary)">{{ l.gate }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <!-- 23 Toolchain Profiles -->
    <div class="tp-grid" v-else-if="tab === 'toolchains'">
      <div
        v-for="tp in toolchains.filter((x) => !search || (x.id + toolchainProfileZh(x.id) + x.requiredCapabilities.join(' ') + x.candidateTools.join(' ')).toLowerCase().includes(search.toLowerCase()))"
        :key="tp.id"
        class="glass-card tp-card"
      >
        <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
          <div style="display:flex;align-items:center;gap:7px">
            <Wrench :size="14" color="#38bdf8" />
            <span style="font-weight:700;font-size:13.5px;color:var(--text-primary)">{{ toolchainProfileZh(tp.id) }}</span>
          </div>
          <span class="pill pill-cyan mono">{{ tp.id }}</span>
        </div>
        <div class="tp-sec">
          <div class="tp-label">必需能力契约（{{ tp.requiredCapabilities.length }}）</div>
          <div style="display:flex;flex-wrap:wrap;gap:4px">
            <span v-for="c in tp.requiredCapabilities" :key="c" class="pill pill-emerald mono">{{ c }}</span>
          </div>
        </div>
        <div class="tp-sec">
          <div class="tp-label">参考候选工具（能力优先、可替换）</div>
          <div style="display:flex;flex-wrap:wrap;gap:4px">
            <span v-for="t in tp.candidateTools" :key="t" class="pill pill-slate">{{ t }}</span>
          </div>
        </div>
        <div class="tp-sec">
          <div class="tp-label">降级策略</div>
          <div style="font-size:11.5px;color:var(--text-secondary)">{{ tp.fallbackPolicy }}</div>
        </div>
        <div class="tp-sec">
          <div class="tp-label">绑定智能体（{{ tp.agentIds.length }} 个）</div>
          <div style="font-size:11.5px;color:var(--text-muted)">
            {{ tp.agentIds.map((id) => `#${id} ${agentNameZh(id)}`).join('、') }}
          </div>
        </div>
      </div>
    </div>

    <!-- 38 JSON Schemas & 45 Templates -->
    <div class="schema-split" v-else-if="tab === 'schemas'">
      <div class="glass-card" style="overflow-x:auto">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><FileCode2 :size="15" color="#38bdf8" /> 机器可读 JSON Schema 契约（{{ schemas.length }} 份）</h3>
        </div>
        <table class="data-table">
          <thead>
            <tr><th>Schema 文件名</th><th>契约说明</th><th>必填字段</th><th>属性数</th><th>查看</th></tr>
          </thead>
          <tbody>
            <tr v-for="s in schemas.filter((x) => !search || (x.fileName + x.title + x.requiredFields.join(' ')).toLowerCase().includes(search.toLowerCase()))" :key="s.fileName">
              <td class="mono" style="color:var(--accent-cyan);font-weight:600;white-space:nowrap">{{ s.fileName }}</td>
              <td style="font-size:12px">{{ s.title }}</td>
              <td class="mono" style="font-size:11px;color:var(--text-secondary)">{{ s.requiredFields.slice(0, 5).join(', ') }}{{ s.requiredFields.length > 5 ? ' ...' : '' }}</td>
              <td class="mono">{{ s.propertyCount }}</td>
              <td><button class="btn btn-sm" @click="openFile(s.relativePath)">源码</button></td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="glass-card" style="overflow-x:auto">
        <div class="glass-card-header">
          <h3 class="glass-card-title"><FileText :size="15" color="#10b981" /> 标准 Case 工件模板库（{{ templateFiles.length }} 份）</h3>
        </div>
        <div class="tpl-list">
          <div
            v-for="t in templateFiles.filter((x) => !search || x.name.toLowerCase().includes(search.toLowerCase()))"
            :key="t.relativePath"
            class="tpl-item mono"
            @click="openFile(t.relativePath)"
          >
            <span>{{ t.name }}</span>
            <span style="color:var(--text-muted);font-size:11px">{{ t.sizeBytes }} B</span>
          </div>
        </div>
      </div>
    </div>

    <!-- 121 Vuln Classes -->
    <div class="glass-card" v-else-if="tab === 'vulns'" style="overflow-x:auto">
      <table class="data-table">
        <thead>
          <tr>
            <th>编号</th>
            <th>漏洞类名称</th>
            <th>所属分类</th>
            <th>变型数量</th>
            <th>责任智能体</th>
            <th>弱点编号 / 标签</th>
            <th>参考规范文件</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="v in vulnClasses.filter((x) => !search || (x.id + x.name + sideZh(x.side)).toLowerCase().includes(search.toLowerCase()))" :key="v.id">
            <td class="mono" style="color:var(--accent-cyan);font-weight:700">{{ v.id }}</td>
            <td>{{ v.name }}</td>
            <td><span class="pill pill-cyan">{{ sideZh(v.side) }}</span></td>
            <td class="mono">{{ v.variantsCount }}</td>
            <td>#{{ v.ownerAgent }} {{ agentNameZh(v.ownerAgent) }}</td>
            <td class="mono" style="font-size:11.5px">{{ v.cwe?.join(', ') || v.extraTag || '-' }}</td>
            <td class="mono" style="font-size:11.5px;color:var(--text-muted)">{{ v.refFile }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Intel Sources -->
    <div class="glass-card" v-else-if="tab === 'intel'" style="overflow-x:auto">
      <table class="data-table">
        <thead>
          <tr>
            <th>标识</th>
            <th>情报源名称</th>
            <th>优先级</th>
            <th>拉取方式</th>
            <th>国家/地区</th>
            <th>分类标签</th>
            <th>网址</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="s in intelSources.filter((x) => !search || (x.name + tierZh(x.tier) + x.country).toLowerCase().includes(search.toLowerCase()))" :key="s.id">
            <td class="mono">{{ s.id }}</td>
            <td>{{ s.name }}</td>
            <td><span class="pill" :class="s.tier === 'tier1' ? 'pill-red' : s.tier === 'tier2' ? 'pill-amber' : 'pill-slate'">{{ tierZh(s.tier) }}</span></td>
            <td class="mono">{{ s.apiType }}</td>
            <td class="mono">{{ s.country }}</td>
            <td><span v-for="c in s.categories" :key="c" class="pill pill-slate" style="margin-right:4px">{{ c }}</span></td>
            <td class="mono" style="font-size:11.5px;color:var(--accent-cyan)">{{ s.web }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Compliance Regions -->
    <div v-else-if="tab === 'compliance'">
      <div class="kb-toolbar">
        <span>来源：原始 / 平台覆盖 / 自定义。合规资料仅供评估参考，不会扩大授权范围。</span>
        <button v-if="store.isAdmin" class="btn btn-sm btn-primary" @click="beginCompliance()">新增地区合规</button>
      </div>
      <form v-if="compEditing && store.isAdmin" class="glass-card kb-editor" @submit.prevent="saveCompliance">
        <h3>{{ compCreating ? '新增地区合规' : `编辑 ${compDraft.code}` }}</h3>
        <div class="kb-form-grid">
          <label>地区代码<input v-model="compDraft.code" class="input" :disabled="!compCreating" required maxlength="16" placeholder="例如 APAC" /></label>
          <label>地区名称<input v-model="compDraft.name" class="input" required maxlength="120" /></label>
          <label>核心法规<textarea v-model="compDraft.laws" class="input" required maxlength="4000" rows="3" /></label>
          <label>合规要点<textarea v-model="compDraft.keyRules" class="input" required maxlength="8000" rows="3" /></label>
          <label>协调披露<input v-model="compDraft.disclosurePath" class="input" required maxlength="500" /></label>
          <label class="kb-check"><input v-model="compDraft.crossBorderRestricted" type="checkbox" /> 跨境数据受限</label>
        </div>
        <div class="kb-actions"><button class="btn btn-sm btn-primary" type="submit" :disabled="busy">保存</button><button class="btn btn-sm" type="button" @click="compEditing = false">取消</button></div>
      </form>
      <div class="comp-grid">
      <div v-for="r in compliance" :key="r.code" class="glass-card comp-card">
        <div style="display:flex;justify-content:space-between;align-items:center">
          <h3 style="margin:0;font-size:15px;color:var(--text-primary)">{{ r.name }}（{{ r.code }}）</h3>
          <span class="pill" :class="r.crossBorderRestricted ? 'pill-amber' : 'pill-emerald'">
            {{ r.crossBorderRestricted ? '跨境数据受限' : '遵循授权边界' }}
          </span>
        </div>
        <div class="kb-source">{{ r.source === 'CUSTOM' ? '自定义' : r.source === 'OVERRIDE' ? '平台覆盖' : '原始' }}</div>
        <div class="comp-row"><strong>核心法规：</strong>{{ r.laws }}</div>
        <div class="comp-row"><strong>合规要点：</strong>{{ r.keyRules }}</div>
        <div class="comp-row"><strong>协调披露：</strong><span class="pill pill-cyan">{{ r.disclosurePath }}</span></div>
        <div v-if="store.isAdmin" class="kb-actions"><button class="btn btn-sm" @click="beginCompliance(r)">编辑</button><button v-if="r.source !== 'UPSTREAM'" class="btn btn-sm" @click="removeCompliance(r)">{{ r.source === 'CUSTOM' ? '删除' : '恢复原始' }}</button></div>
      </div>
      </div>
    </div>

    <!-- Skill Files Viewer -->
    <div v-else-if="tab === 'files'">
      <div class="kb-toolbar"><span>自定义知识文档存入数据库，可供引用；只读执行脚本不可编辑。保存现有文档仅覆盖平台显示，不改外置原件。</span><div class="kb-actions"><button class="btn btn-sm" @click="fileOnlyCustom = !fileOnlyCustom">{{ fileOnlyCustom ? '显示全部文件' : '只看自定义知识' }}</button><button v-if="store.isAdmin" class="btn btn-sm btn-primary" @click="fileCreating = !fileCreating">新增知识文档</button></div></div>
      <form v-if="fileCreating && store.isAdmin" class="glass-card kb-editor" @submit.prevent="createFile">
        <h3>新增自定义知识文档</h3>
        <div class="kb-form-grid"><label>文档标识<input v-model="newFileSlug" class="input" required maxlength="80" pattern="[a-zA-Z0-9][a-zA-Z0-9_-]*" placeholder="例如 web-audit-notes" /></label><label>标题<input v-model="newFileTitle" class="input" required maxlength="120" /></label></div>
        <label>内容（Markdown，最多 500 KB）<textarea v-model="newFileContent" class="input kb-textarea" rows="8" /></label>
        <div class="kb-actions"><button class="btn btn-sm btn-primary" type="submit" :disabled="busy">保存</button><button class="btn btn-sm" type="button" @click="fileCreating = false">取消</button></div>
      </form>
    <div class="glass-card file-browser">
      <div class="file-list">
        <div
          v-for="f in skillFiles.filter((x) => (!fileOnlyCustom || x.source === 'CUSTOM') && (!search || (x.relativePath + x.name).toLowerCase().includes(search.toLowerCase())))"
          :key="f.relativePath"
          class="file-row mono"
          :class="{ active: selectedFile === f.relativePath }"
          @click="openFile(f.relativePath)"
        >
          <FileText :size="13" />
          <span>{{ f.relativePath }}</span>
          <span v-if="f.source !== 'UPSTREAM'" class="kb-source">{{ f.source === 'CUSTOM' ? '自定义' : '覆盖' }}</span>
        </div>
      </div>
      <div class="kb-preview-wrap">
        <div v-if="selectedFileMeta" class="kb-preview-head">
          <span class="mono">{{ selectedFileMeta.relativePath }}</span>
          <span class="kb-source">{{ selectedFileMeta.source === 'CUSTOM' ? '自定义' : selectedFileMeta.source === 'OVERRIDE' ? '平台覆盖' : '外置原始' }}</span>
          <div v-if="store.isAdmin" class="kb-actions">
            <button v-if="selectedFileMeta.editable && !fileEditing" class="btn btn-sm" @click="fileDraft = selectedContent; fileEditing = true">编辑</button>
            <button v-if="fileEditing" class="btn btn-sm btn-primary" :disabled="busy" @click="saveFile">保存</button>
            <button v-if="fileEditing" class="btn btn-sm" @click="fileEditing = false">取消</button>
            <button v-if="selectedFileMeta.source !== 'UPSTREAM'" class="btn btn-sm" :disabled="busy" @click="removeFile">{{ selectedFileMeta.source === 'CUSTOM' ? '删除' : '恢复原始' }}</button>
          </div>
        </div>
        <textarea v-if="fileEditing" v-model="fileDraft" class="input kb-textarea kb-full-editor" maxlength="500000" aria-label="编辑知识文档内容" />
        <pre v-else class="file-preview mono">{{ selectedFile ? selectedContent : '点击左侧任意技能包文件即可在线查阅内容...' }}</pre>
      </div>
    </div>
    </div>
  </div>
</template>

<style scoped>
.kb-page { display: flex; flex-direction: column; gap: 14px; }
.kb-header { padding: 12px 16px; display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.kb-feedback { padding: 10px 14px; font-size: 12px; color: var(--accent-cyan); }
.kb-boundary { padding: 9px 14px; font-size: 11.5px; line-height: 1.5; color: var(--text-muted); }
.kb-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin: 0 0 10px; color: var(--text-muted); font-size: 12px; }
.kb-editor { padding: 15px; margin-bottom: 12px; display: flex; flex-direction: column; gap: 10px; }
.kb-editor h3 { margin: 0 0 4px; font-size: 14px; }
.kb-editor label { display: flex; flex-direction: column; gap: 5px; font-size: 12px; color: var(--text-secondary); }
.kb-form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.kb-editor .kb-check { flex-direction: row; align-items: center; }
.kb-actions { display: inline-flex; gap: 6px; align-items: center; flex-wrap: wrap; }
.kb-source { color: var(--accent-cyan); font-size: 10px; white-space: nowrap; }
.kb-textarea { width: 100%; min-height: 140px; font-family: ui-monospace, SFMono-Regular, Consolas, monospace; resize: vertical; }
.kb-full-editor { height: 520px; min-height: 300px; border: 0; border-radius: 0; }
.kb-preview-wrap { display: flex; flex-direction: column; min-width: 0; }
.kb-preview-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 8px 12px; border-bottom: 1px solid var(--border-subtle); flex-wrap: wrap; font-size: 11px; }
.mode-tabs { display: inline-flex; background: var(--bg-elevated); border: 1px solid var(--border-subtle); border-radius: 8px; padding: 3px; flex-wrap: wrap; gap: 2px; }
.tab-btn { border: none; background: transparent; color: var(--text-secondary); padding: 5px 11px; border-radius: 6px; font-size: 12px; font-weight: 600; cursor: pointer; }
.tab-btn.active { background: rgba(14, 165, 233, 0.16); color: var(--accent-cyan); }
.link-btn { border: none; background: transparent; padding: 0; color: var(--accent-cyan); font-weight: 600; font-size: 12.5px; cursor: pointer; }
.link-btn:hover { text-decoration: underline; }
.inspect-box { padding: 12px 16px; border-bottom: 1px solid var(--border-subtle); background: var(--bg-elevated); }
.inspect-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.inspect-col { background: var(--bg-surface); border: 1px solid var(--border-subtle); border-radius: 8px; padding: 10px 12px; }
.ic-title { font-size: 11.5px; font-weight: 700; color: var(--text-secondary); margin-bottom: 6px; }
.ic-row { font-size: 11.5px; color: var(--text-primary); padding: 2px 0; line-height: 1.45; }

.tp-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.tp-card { padding: 14px 16px; display: flex; flex-direction: column; gap: 10px; }
.tp-sec { display: flex; flex-direction: column; gap: 5px; }
.tp-label { font-size: 11px; font-weight: 600; color: var(--text-muted); text-transform: uppercase; letter-spacing: 0.03em; }

.schema-split { display: grid; grid-template-columns: 1.6fr 1fr; gap: 12px; align-items: start; }
.tpl-list { padding: 10px 12px; max-height: 560px; overflow-y: auto; display: flex; flex-direction: column; gap: 4px; }
.tpl-item { display: flex; justify-content: space-between; align-items: center; padding: 7px 10px; border-radius: 7px; font-size: 11.5px; color: var(--text-primary); background: var(--bg-elevated); border: 1px solid var(--border-subtle); cursor: pointer; }
.tpl-item:hover { border-color: var(--accent-brand); color: var(--accent-cyan); }

.comp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.cov-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 9px; }
.cov-card { padding: 10px 12px; border-radius: 8px; background: var(--bg-elevated); border: 1px solid var(--border-subtle); }
.comp-card { padding: 16px; display: flex; flex-direction: column; gap: 8px; }
.comp-row { font-size: 12.5px; color: var(--text-secondary); line-height: 1.55; }
.file-browser { display: grid; grid-template-columns: 320px minmax(0, 1fr); min-height: 540px; overflow: hidden; }
.file-list { border-right: 1px solid var(--border-subtle); max-height: 600px; overflow-y: auto; padding: 10px; background: var(--bg-elevated); }
.file-row { display: flex; align-items: center; gap: 7px; padding: 6px 8px; border-radius: 6px; font-size: 11.5px; color: var(--text-secondary); cursor: pointer; }
.file-row:hover, .file-row.active { background: var(--bg-hover); color: var(--accent-cyan); font-weight: 600; }
.file-preview { margin: 0; padding: 16px; max-height: 600px; overflow: auto; font-size: 12px; line-height: 1.55; color: var(--text-primary); white-space: pre-wrap; }
@media (max-width: 1100px) { .tp-grid, .schema-split, .comp-grid, .cov-grid, .inspect-grid, .file-browser, .kb-form-grid { grid-template-columns: 1fr; } }
</style>
