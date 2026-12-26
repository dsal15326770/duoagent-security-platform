<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ArrowRight,
  Crosshair,
  Eye,
  FileCode2,
  GitBranch,
  Layers,
  ListFilter,
  Lock,
  Maximize2,
  Minimize2,
  RotateCcw,
  Search,
  Sparkles,
  Wrench,
  ZoomIn,
  ZoomOut
} from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'
import type { AgentSpec, AgentTaskExecution } from '@/types'
import {
  agentNameZh,
  agentStatusZh,
  handoffEdgeZh,
  phaseZh,
  teamZh,
  toolchainProfileZh
} from '@/utils/zhMap'

interface EnrichedEdge {
  key: string
  source: number
  target: number
  edgeType: string
  artifacts: string[]
  acceptance: string
}

const props = defineProps<{
  agents: AgentTaskExecution[]
  agentSpecsMap: Record<number, AgentSpec>
  graphEdges: any[]
  focusedAgentId: number | null
  onlyActivated: boolean
}>()

const emit = defineEmits<{
  (e: 'update:focusedAgentId', id: number): void
  (e: 'update:onlyActivated', val: boolean): void
  (e: 'locate-workbench', id: number): void
}>()

type ViewMode = 'swimlane' | 'canvas' | 'routes'
type CanvasScope = 'focused' | 'track'
type TrackKey = 'all' | 'activated' | 'reproduction' | 'web' | 'zeroday' | 'internal' | 'cloud' | 'emerging' | 'hardware'

const store = usePlatformStore()
const viewMode = ref<ViewMode>('swimlane')
const canvasScope = ref<CanvasScope>('focused')
const trackFilter = ref<TrackKey>('all')
const edgeTypeFilter = ref<string>('ALL')
const searchText = ref('')
const hoveredAgentId = ref<number | null>(null)
const selectedEdgeKey = ref<string | null>(null)
const isFullscreen = ref(false)
const showOnlyRelatedEdges = ref(true)

// Pan & zoom state for SVG interactive canvas
const zoom = ref(1)
const panX = ref(24)
const panY = ref(20)
const isDragging = ref(false)
const dragStart = ref({ x: 0, y: 0, panX: 0, panY: 0 })
const svgContainerRef = ref<HTMLDivElement | null>(null)

// Sync external onlyActivated prop
watch(
  () => props.onlyActivated,
  (val) => {
    if (val && trackFilter.value !== 'activated') {
      trackFilter.value = 'activated'
    } else if (!val && trackFilter.value === 'activated') {
      trackFilter.value = 'all'
    }
  }
)

function selectTrack(key: TrackKey) {
  trackFilter.value = key
  if (key === 'activated' && !props.onlyActivated) {
    emit('update:onlyActivated', true)
  } else if (key !== 'activated' && props.onlyActivated) {
    emit('update:onlyActivated', false)
  }
  resetViewport()
}

// Effective focused agent: explicit prop, else first running, else #2 or #1
const effectiveFocusId = computed<number>(() => {
  if (props.focusedAgentId && agentMap.value[props.focusedAgentId]) {
    return props.focusedAgentId
  }
  const running = props.agents.find((a) => a.status === 'RUNNING')
  if (running) return running.agentId
  if (agentMap.value[2]) return 2
  return props.agents[0]?.agentId || 1
})

const activeHighlightId = computed<number>(() => hoveredAgentId.value ?? effectiveFocusId.value)

const agentMap = computed<Record<number, AgentTaskExecution>>(() => {
  const m: Record<number, AgentTaskExecution> = {}
  for (const a of props.agents) {
    m[a.agentId] = a
  }
  return m
})

// Build complete enriched handoff edge list combining spec handoffTo + graphEdges
const allEdges = computed<EnrichedEdge[]>(() => {
  const byKey = new Map<string, EnrichedEdge>()

  // 1) Primary source: AgentSpec.handoffTo (contains exact artifacts[] & acceptance)
  for (const spec of Object.values(props.agentSpecsMap)) {
    if (!spec?.handoffTo) continue
    for (const h of spec.handoffTo) {
      const key = `${spec.id}->${h.toAgentId}`
      byKey.set(key, {
        key,
        source: spec.id,
        target: h.toAgentId,
        edgeType: h.edgeType || 'required',
        artifacts: h.artifacts || [],
        acceptance: h.acceptance || ''
      })
    }
  }

  // 2) Supplement with any runtime/dependency edges returned by backend /graph
  for (const ge of props.graphEdges || []) {
    const src = Number(ge.source)
    const dst = Number(ge.target)
    if (!src || !dst) continue
    const key = `${src}->${dst}`
    if (!byKey.has(key)) {
      byKey.set(key, {
        key,
        source: src,
        target: dst,
        edgeType: ge.edgeType || 'required',
        artifacts: [],
        acceptance: ''
      })
    }
  }

  return Array.from(byKey.values()).sort((a, b) => a.source - b.source || a.target - b.target)
})

const TRACK_PRESETS: { key: TrackKey; label: string; desc: string; match: (a: AgentTaskExecution) => boolean }[] = [
  { key: 'all', label: '全部任务节点', desc: '内置、自定义与系统复刻节点全景', match: () => true },
  { key: 'activated', label: '仅已激活', desc: '当前测试批次已激活智能体', match: (a) => a.activated },
  { key: 'reproduction', label: '题目环境复刻', desc: '侦察 → 逆向分析 → 环境复刻与验收', match: (a) => a.agentId === 2 || a.agentId === 900 || a.agentId === 901 },
  {
    key: 'web',
    label: 'Web / API 链路',
    desc: '调度/侦察 → Web与API专项(#3~#12) → 链构建/QA/报告',
    match: (a) => a.agentId <= 12 || (a.agentId >= 19 && a.agentId <= 24)
  },
  {
    key: 'zeroday',
    label: '零日与白盒',
    desc: '调度/侦察 → 模糊测试/白盒/变种(#13~#18) → 零日QA/报告',
    match: (a) => a.agentId <= 2 || (a.agentId >= 13 && a.agentId <= 24)
  },
  {
    key: 'internal',
    label: '内网与域控',
    desc: '调度/侦察 → 域控/横向/云内网(#41~#44, #59~#64) → 汇总报告',
    match: (a) =>
      a.agentId <= 2 ||
      (a.agentId >= 41 && a.agentId <= 44) ||
      (a.agentId >= 59 && a.agentId <= 64) ||
      (a.agentId >= 19 && a.agentId <= 24)
  },
  {
    key: 'cloud',
    label: '云原生与供应链',
    desc: '调度/侦察 → 云IAM/K8s/CI-CD(#25~#28, #45~#47) → 汇总报告',
    match: (a) =>
      a.agentId <= 2 ||
      (a.agentId >= 25 && a.agentId <= 28) ||
      (a.agentId >= 45 && a.agentId <= 47) ||
      (a.agentId >= 19 && a.agentId <= 24)
  },
  {
    key: 'emerging',
    label: 'AI / 移动 / 小程序 / Web3',
    desc: '调度/侦察 → 移动/Web3/LLM/小程序(#29~#39, #65) → 汇总报告',
    match: (a) =>
      a.agentId <= 2 ||
      (a.agentId >= 29 && a.agentId <= 39) ||
      a.agentId === 65 ||
      (a.agentId >= 19 && a.agentId <= 24)
  },
  {
    key: 'hardware',
    label: '协议 / 内核 / 硬件工控',
    desc: '调度/侦察 → 传输协议/内核/硬件/工控(#40, #48~#58) → 汇总报告',
    match: (a) =>
      a.agentId <= 2 ||
      a.agentId === 40 ||
      (a.agentId >= 48 && a.agentId <= 58) ||
      (a.agentId >= 19 && a.agentId <= 24)
  }
]

const filteredAgents = computed<AgentTaskExecution[]>(() => {
  const preset = TRACK_PRESETS.find((p) => p.key === trackFilter.value) || TRACK_PRESETS[0]
  const q = searchText.value.trim().toLowerCase()
  return props.agents.filter((a) => {
    if (!preset.match(a)) return false
    if (!q) return true
    const zh = agentNameZh(a.agentId, a.agentCode).toLowerCase()
    const spec = props.agentSpecsMap[a.agentId]
    const out = (a.outputFile || spec?.output || '').toLowerCase()
    return (
      `#${a.agentId}`.includes(q) ||
      String(a.agentId) === q ||
      zh.includes(q) ||
      a.agentCode.toLowerCase().includes(q) ||
      teamZh(a.team).toLowerCase().includes(q) ||
      out.includes(q)
    )
  })
})

const filteredIdSet = computed<Set<number>>(() => new Set(filteredAgents.value.map((a) => a.agentId)))

// Upstream & downstream sets for the currently highlighted agent
const highlightIncomingEdges = computed<EnrichedEdge[]>(() =>
  allEdges.value.filter((e) => e.target === activeHighlightId.value && (edgeTypeFilter.value === 'ALL' || e.edgeType === edgeTypeFilter.value))
)
const highlightOutgoingEdges = computed<EnrichedEdge[]>(() =>
  allEdges.value.filter((e) => e.source === activeHighlightId.value && (edgeTypeFilter.value === 'ALL' || e.edgeType === edgeTypeFilter.value))
)
const upstreamIds = computed<Set<number>>(() => new Set(highlightIncomingEdges.value.map((e) => e.source)))
const downstreamIds = computed<Set<number>>(() => new Set(highlightOutgoingEdges.value.map((e) => e.target)))

// Focused inspector always tracks effectiveFocusId (stable on click, doesn't flicker on hover)
const focusedAgent = computed<AgentTaskExecution | null>(() => agentMap.value[effectiveFocusId.value] || null)
const focusedSpec = computed<AgentSpec | null>(() => props.agentSpecsMap[effectiveFocusId.value] || null)
const focusedToolchain = computed(() =>
  focusedAgent.value ? store.getToolchainForAgent(focusedAgent.value.agentId, focusedSpec.value?.toolchainProfile) : null
)
const focusedMcps = computed(() => (focusedAgent.value ? store.getMatchedMcpsForAgent(focusedAgent.value.agentId) : []))
const focusedIncomingEdges = computed<EnrichedEdge[]>(() =>
  allEdges.value.filter((e) => e.target === effectiveFocusId.value)
)
const focusedOutgoingEdges = computed<EnrichedEdge[]>(() =>
  allEdges.value.filter((e) => e.source === effectiveFocusId.value)
)
const selectedEdge = computed<EnrichedEdge | null>(() => {
  if (!selectedEdgeKey.value) return null
  return allEdges.value.find((e) => e.key === selectedEdgeKey.value) || null
})

// ==================== VIEW 1: PHASE SWIMLANE STRUCTURE ====================
interface LaneGroup {
  key: string
  title: string
  subtitle: string
  badgeColor: string
  subgroups?: { key: string; title: string; agents: AgentTaskExecution[] }[]
  agents: AgentTaskExecution[]
}

const PHASE_LANES_META: { key: string; phases: string[]; title: string; subtitle: string; color: string; splitByDomain?: boolean }[] = [
  { key: 'control', phases: ['P0_CONTROL', 'T1'], title: 'P0 · 总控治理与范围', subtitle: '授权范围/预算/任务调度总控', color: '#10b981' },
  { key: 'recon', phases: ['P1_RECON', 'T2'], title: 'P1 · 资产侦察与攻击面测绘', subtitle: '全量测绘与条件智能体激活决策', color: '#06b6d4' },
  { key: 'reverse', phases: ['P1_REVERSE_ANALYSIS'], title: 'P1.1 · 题目环境逆向分析', subtitle: '以真实侦察产物为输入，逆向服务、依赖与关键行为', color: '#f59e0b' },
  { key: 'reconstruction', phases: ['P1_REPRO_VALIDATION'], title: 'P1.2 · 环境复刻与独立验收', subtitle: '核对复刻清单与 SHA 证据，未通过不得进入后续专项', color: '#10b981' },
  { key: 'specialist', phases: ['P2_SPECIALIST_VALIDATION', 'T3'], title: 'P2 · 专项测试与深度验证', subtitle: '按专业安全域拆分为 6 条无遮挡并行泳道', color: '#38bdf8', splitByDomain: true },
  { key: 'internal_foothold', phases: ['P4_FOOTHOLD_RECON', 'P5_HOST_PATHS', 'P6_IDENTITY_PATHS', 'P6_OPTIONAL_HIGH_RISK'], title: 'P4~P6 · 内网立足点与权限路径', subtitle: '内网勘测/主机提权/域身份/高危门禁评估', color: '#a855f7' },
  { key: 'chain_model', phases: ['P7_PATH_MODEL', 'P7_PATH_VALIDATE', 'T4', 'T4.5'], title: 'P7 · 攻击路径建模与验证', subtitle: '风险组合建模与可控路径复验', color: '#f59e0b' },
  { key: 'qa_report', phases: ['P8_QA', 'P8_CHAIN_QA', 'P9_REPORT', 'T5', 'T6'], title: 'P8~P9 · 独立 QA 核验与报告交付', subtitle: '常规/零日/链条独立复核与三段式报告', color: '#10b981' }
]

function domainTrackForAgent(a: AgentTaskExecution): { key: string; title: string } {
  const id = a.agentId
  if ((id >= 3 && id <= 12) || id === 40) return { key: 'web', title: 'Web / API 与传输协议' }
  if (id >= 13 && id <= 18) return { key: 'zeroday', title: '零日挖掘与白盒代码审计' }
  if (id >= 25 && id <= 28) return { key: 'cloud', title: '云原生与容器集群' }
  if ((id >= 29 && id <= 31) || id === 65) return { key: 'mobile', title: '移动应用与微信小程序' }
  if ((id >= 32 && id <= 39)) return { key: 'ai_web3', title: 'AI 大模型与 Web3 区块链' }
  return { key: 'supply_hw', title: '供应链 / 底层内核 / 硬件与工控' }
}

const swimlanes = computed<LaneGroup[]>(() => {
  const list = filteredAgents.value
  return PHASE_LANES_META.map((meta) => {
    const matched = list.filter((a) => meta.phases.includes(a.phase || 'P2_SPECIALIST_VALIDATION'))
    if (!meta.splitByDomain) {
      return {
        key: meta.key,
        title: meta.title,
        subtitle: meta.subtitle,
        badgeColor: meta.color,
        agents: matched
      }
    }
    const order = ['web', 'zeroday', 'cloud', 'mobile', 'ai_web3', 'supply_hw']
    const grouped = new Map<string, { key: string; title: string; agents: AgentTaskExecution[] }>()
    for (const a of matched) {
      const dom = domainTrackForAgent(a)
      if (!grouped.has(dom.key)) grouped.set(dom.key, { key: dom.key, title: dom.title, agents: [] })
      grouped.get(dom.key)!.agents.push(a)
    }
    const subgroups = order.map((k) => grouped.get(k)).filter(Boolean) as { key: string; title: string; agents: AgentTaskExecution[] }[]
    return {
      key: meta.key,
      title: meta.title,
      subtitle: meta.subtitle,
      badgeColor: meta.color,
      subgroups,
      agents: matched
    }
  }).filter((lane) => lane.agents.length > 0)
})

// ==================== VIEW 2: SPACIOUS SVG FLOWCHART LAYOUT ====================
interface SvgNode {
  agent: AgentTaskExecution
  x: number
  y: number
  w: number
  h: number
  roleTag: 'focused' | 'upstream' | 'downstream' | 'normal'
  colTitle: string
}

interface SvgEdge {
  edge: EnrichedEdge
  path: string
  labelX: number
  labelY: number
  highlighted: boolean
  dimmed: boolean
  selected: boolean
}

const CARD_W = 216
const CARD_H = 62
const COL_GAP = 128
const ROW_GAP = 18

const PHASE_COL_ORDER: Record<string, number> = {
  P0_CONTROL: 0,
  T1: 0,
  P1_RECON: 1,
  T2: 1,
  P1_REVERSE_ANALYSIS: 1.2,
  P1_REPRO_VALIDATION: 1.5,
  P2_SPECIALIST_VALIDATION: 2,
  T3: 2,
  P4_FOOTHOLD_RECON: 4,
  P5_HOST_PATHS: 5,
  P6_IDENTITY_PATHS: 6,
  P6_OPTIONAL_HIGH_RISK: 6,
  P7_PATH_MODEL: 7,
  T4: 7,
  P7_PATH_VALIDATE: 8,
  T4_5: 8,
  'T4.5': 8,
  P8_QA: 9,
  T5: 9,
  P8_CHAIN_QA: 10,
  P9_REPORT: 11,
  T6: 11
}

const svgLayout = computed<{ nodes: SvgNode[]; edges: SvgEdge[]; width: number; height: number; colHeaders: { x: number; title: string; count: number }[] }>(() => {
  const focusId = effectiveFocusId.value
  const columns: { title: string; agents: AgentTaskExecution[] }[] = []

  if (canvasScope.value === 'focused') {
    // Ultra-clear 3~4 column ego-centric route flow: Upstream -> Focused -> Direct Downstream -> Terminal QA/Report
    const upIds = Array.from(new Set(allEdges.value.filter((e) => e.target === focusId).map((e) => e.source))).sort((a, b) => a - b)
    const downIds = Array.from(new Set(allEdges.value.filter((e) => e.source === focusId).map((e) => e.target))).sort((a, b) => a - b)

    // 2nd-hop upstream (only if small & useful, e.g. #1 when focusing #3)
    const up2Ids = Array.from(
      new Set(
        allEdges.value
          .filter((e) => upIds.includes(e.target) && e.source !== focusId && !upIds.includes(e.source))
          .map((e) => e.source)
      )
    )
      .sort((a, b) => a - b)
      .slice(0, 6)

    // 2nd-hop downstream (e.g. QA -> #24 Report when focusing #3)
    const down2Ids = Array.from(
      new Set(
        allEdges.value
          .filter((e) => downIds.includes(e.source) && e.target !== focusId && !downIds.includes(e.target) && !upIds.includes(e.target))
          .map((e) => e.target)
      )
    )
      .sort((a, b) => a - b)
      .slice(0, 8)

    if (up2Ids.length) {
      columns.push({ title: '源头前置阶段', agents: up2Ids.map((id) => agentMap.value[id]).filter(Boolean) })
    }
    if (upIds.length) {
      columns.push({ title: `直接上游输入 (${upIds.length})`, agents: upIds.map((id) => agentMap.value[id]).filter(Boolean) })
    }
    if (agentMap.value[focusId]) {
      columns.push({ title: '当前聚焦智能体', agents: [agentMap.value[focusId]] })
    }
    if (downIds.length) {
      // If direct downstream has > 10 items (e.g., Agent #2 hands off to ~30 specialists), split into 2 neat columns!
      const downAgents = downIds.map((id) => agentMap.value[id]).filter(Boolean)
      if (downAgents.length > 10) {
        const half = Math.ceil(downAgents.length / 2)
        columns.push({ title: `直接下游移交 · 组 A (${half})`, agents: downAgents.slice(0, half) })
        columns.push({ title: `直接下游移交 · 组 B (${downAgents.length - half})`, agents: downAgents.slice(half) })
      } else {
        columns.push({ title: `直接下游移交 (${downAgents.length})`, agents: downAgents })
      }
    }
    if (down2Ids.length && downIds.length <= 10) {
      columns.push({ title: `后续汇聚节点 (${down2Ids.length})`, agents: down2Ids.map((id) => agentMap.value[id]).filter(Boolean) })
    }
  } else {
    // Full / Track layered mode — split crowded P2 column into 3 balanced sub-columns so zero overlap!
    const colBuckets = new Map<number, { title: string; agents: AgentTaskExecution[] }>()
    const list = filteredAgents.value

    const p2List = list.filter((a) => (a.phase || 'P2_SPECIALIST_VALIDATION') === 'P2_SPECIALIST_VALIDATION' || a.phase === 'T3')
    const p2Split = p2List.length > 14 ? 3 : p2List.length > 7 ? 2 : 1

    for (const a of list) {
      const ph = a.phase || 'P2_SPECIALIST_VALIDATION'
      let idx = PHASE_COL_ORDER[ph] ?? 2
      let colTitle = phaseZh(ph)

      if (ph === 'P2_SPECIALIST_VALIDATION' || ph === 'T3') {
        const pos = p2List.findIndex((x) => x.agentId === a.agentId)
        const sub = Math.floor((pos * p2Split) / Math.max(1, p2List.length))
        idx = 2 + sub * 0.3
        colTitle = p2Split > 1 ? `P2 专项测试 (${sub + 1}/${p2Split})` : 'P2 专项测试'
      }

      if (!colBuckets.has(idx)) {
        colBuckets.set(idx, { title: colTitle, agents: [] })
      }
      colBuckets.get(idx)!.agents.push(a)
    }

    Array.from(colBuckets.entries())
      .sort((a, b) => a[0] - b[0])
      .forEach(([, bucket]) => columns.push(bucket))
  }

  // Compute tight bounding box with balanced vertical centering per column
  const maxRows = Math.max(1, ...columns.map((c) => c.agents.length))
  const contentHeight = maxRows * CARD_H + Math.max(0, maxRows - 1) * ROW_GAP
  const totalHeight = Math.max(320, 56 + contentHeight + 28)
  const totalWidth = Math.max(640, 32 + columns.length * CARD_W + Math.max(0, columns.length - 1) * COL_GAP + 32)

  const nodes: SvgNode[] = []
  const nodePos = new Map<number, SvgNode>()
  const colHeaders: { x: number; title: string; count: number }[] = []

  columns.forEach((col, cIdx) => {
    const x = 32 + cIdx * (CARD_W + COL_GAP)
    colHeaders.push({ x, title: col.title, count: col.agents.length })

    const colHeight = col.agents.length * CARD_H + Math.max(0, col.agents.length - 1) * ROW_GAP
    const startY = Math.max(58, Math.round((totalHeight - colHeight) / 2))

    col.agents.forEach((agent, rIdx) => {
      const y = startY + rIdx * (CARD_H + ROW_GAP)
      let roleTag: SvgNode['roleTag'] = 'normal'
      if (agent.agentId === activeHighlightId.value) roleTag = 'focused'
      else if (upstreamIds.value.has(agent.agentId)) roleTag = 'upstream'
      else if (downstreamIds.value.has(agent.agentId)) roleTag = 'downstream'

      const sn: SvgNode = {
        agent,
        x,
        y,
        w: CARD_W,
        h: CARD_H,
        roleTag,
        colTitle: col.title
      }
      nodes.push(sn)
      nodePos.set(agent.agentId, sn)
    })
  })

  // Build smooth cubic Bézier routes between visible nodes
  const edges: SvgEdge[] = []
  for (const edge of allEdges.value) {
    if (edgeTypeFilter.value !== 'ALL' && edge.edgeType !== edgeTypeFilter.value) continue
    const s = nodePos.get(edge.source)
    const t = nodePos.get(edge.target)
    if (!s || !t) continue

    const isDirectToFocus = edge.source === activeHighlightId.value || edge.target === activeHighlightId.value
    const isSelected = selectedEdgeKey.value === edge.key

    // In full track canvas mode, optionally hide non-focused edges to prevent clutter
    if (canvasScope.value === 'track' && showOnlyRelatedEdges.value && !isDirectToFocus && !isSelected) {
      continue
    }

    const sx = s.x + s.w
    const sy = s.y + s.h / 2
    const tx = t.x
    const ty = t.y + t.h / 2

    let path: string
    let labelX: number
    let labelY: number

    if (tx >= sx - 8) {
      // Standard left-to-right smooth S-curve
      const dx = Math.max(44, (tx - sx) * 0.5)
      path = `M ${sx} ${sy} C ${sx + dx} ${sy}, ${tx - dx} ${ty}, ${tx} ${ty}`
      labelX = (sx + tx) / 2
      labelY = (sy + ty) / 2 - 4
    } else {
      // Same-column or loopback gentle arc above/below
      const arch = Math.min(s.y, t.y) - 34
      path = `M ${sx} ${sy} C ${sx + 55} ${arch}, ${tx - 55} ${arch}, ${tx} ${ty}`
      labelX = (sx + tx) / 2
      labelY = arch + 6
    }

    edges.push({
      edge,
      path,
      labelX,
      labelY,
      highlighted: isDirectToFocus || isSelected,
      dimmed: !isDirectToFocus && !isSelected,
      selected: isSelected
    })
  }

  // Draw dimmed edges first, highlighted/selected edges on top
  edges.sort((a, b) => Number(a.highlighted) - Number(b.highlighted) || Number(a.selected) - Number(b.selected))

  return { nodes, edges, width: totalWidth, height: totalHeight, colHeaders }
})

// ==================== VIEW 3: ALL ROUTES TABLE ====================
const visibleRoutes = computed<EnrichedEdge[]>(() => {
  const idSet = filteredIdSet.value
  const q = searchText.value.trim().toLowerCase()
  return allEdges.value.filter((e) => {
    if (!idSet.has(e.source) && !idSet.has(e.target)) return false
    if (edgeTypeFilter.value !== 'ALL' && e.edgeType !== edgeTypeFilter.value) return false
    if (!q) return true
    const srcName = agentNameZh(e.source, agentMap.value[e.source]?.agentCode).toLowerCase()
    const dstName = agentNameZh(e.target, agentMap.value[e.target]?.agentCode).toLowerCase()
    const arts = e.artifacts.join(' ').toLowerCase()
    return (
      `#${e.source}`.includes(q) ||
      `#${e.target}`.includes(q) ||
      srcName.includes(q) ||
      dstName.includes(q) ||
      arts.includes(q) ||
      handoffEdgeZh(e.edgeType).toLowerCase().includes(q)
    )
  })
})

// ==================== INTERACTIONS & STYLING HELPERS ====================
function focusAgent(id: number, jumpToWorkbench = false) {
  selectedEdgeKey.value = null
  emit('update:focusedAgentId', id)
  if (jumpToWorkbench) {
    emit('locate-workbench', id)
  }
}

function inspectEdgeInCanvas(edge: EnrichedEdge) {
  emit('update:focusedAgentId', edge.source)
  selectedEdgeKey.value = edge.key
  viewMode.value = 'canvas'
  canvasScope.value = 'focused'
  resetViewport()
}

function openFocusedCanvasFor(id: number) {
  emit('update:focusedAgentId', id)
  selectedEdgeKey.value = null
  viewMode.value = 'canvas'
  canvasScope.value = 'focused'
  resetViewport()
}

function statusColor(status?: string) {
  switch (status) {
    case 'COMPLETED': return '#10b981'
    case 'RUNNING': return '#06b6d4'
    case 'PAUSED': return '#f59e0b'
    case 'STOPPED': return '#f43f5e'
    case 'READY': return '#fbbf24'
    case 'REJECTED': return '#ef4444'
    case 'BLOCKED_SAFETY': return '#a855f7'
    case 'SKIPPED': return '#475569'
    default: return '#64748b'
  }
}

function edgeColor(edgeType: string) {
  switch (edgeType) {
    case 'active_barrier': return '#f59e0b'
    case 'optional_context': return '#94a3b8'
    case 'replan_event': return '#a855f7'
    default: return '#38bdf8'
  }
}

function edgeDash(edgeType: string) {
  if (edgeType === 'active_barrier') return '6 4'
  if (edgeType === 'optional_context') return '3 4'
  if (edgeType === 'replan_event') return '8 3 2 3'
  return ''
}

function edgePillClass(edgeType: string) {
  if (edgeType === 'active_barrier') return 'pill-amber'
  if (edgeType === 'optional_context') return 'pill-slate'
  if (edgeType === 'replan_event') return 'pill-purple'
  return 'pill-cyan'
}

function nodeRelationState(id: number): 'focused' | 'upstream' | 'downstream' | 'dimmed' {
  if (id === activeHighlightId.value) return 'focused'
  if (upstreamIds.value.has(id)) return 'upstream'
  if (downstreamIds.value.has(id)) return 'downstream'
  return 'dimmed'
}

// Pan & zoom handlers
function zoomBy(delta: number) {
  zoom.value = Math.max(0.4, Math.min(1.65, Number((zoom.value + delta).toFixed(2))))
}

function resetViewport() {
  const containerW = svgContainerRef.value?.clientWidth || 1040
  const containerH = svgContainerRef.value?.clientHeight || 520
  const contentW = Math.max(640, svgLayout.value.width)
  const contentH = Math.max(320, svgLayout.value.height)
  const fitW = (containerW - 36) / contentW
  const fitH = (containerH - 44) / contentH
  const fit = Math.min(1.05, Math.max(0.38, Math.min(fitW, fitH)))
  zoom.value = Number(fit.toFixed(2))
  panX.value = Math.round(Math.max(14, (containerW - contentW * fit) / 2))
  panY.value = Math.round(Math.max(8, (containerH - contentH * fit) / 2 - 6))
}

function onWheel(e: WheelEvent) {
  if (!e.ctrlKey && !e.metaKey) return
  e.preventDefault()
  zoomBy(e.deltaY > 0 ? -0.08 : 0.08)
}

function onPointerDown(e: PointerEvent) {
  if ((e.target as HTMLElement)?.closest('[data-interactive="true"]')) return
  isDragging.value = true
  dragStart.value = { x: e.clientX, y: e.clientY, panX: panX.value, panY: panY.value }
}

function onPointerMove(e: PointerEvent) {
  if (!isDragging.value) return
  panX.value = dragStart.value.panX + (e.clientX - dragStart.value.x)
  panY.value = dragStart.value.panY + (e.clientY - dragStart.value.y)
}

function onPointerUp() {
  isDragging.value = false
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && isFullscreen.value) {
    isFullscreen.value = false
  }
}

watch([viewMode, canvasScope, effectiveFocusId], () => {
  if (viewMode.value === 'canvas') {
    setTimeout(resetViewport, 30)
  }
})

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div class="topo-shell glass-card" :class="{ fullscreen: isFullscreen }">
    <!-- Header Bar -->
    <div class="topo-head">
      <div class="topo-title-group">
        <h3 class="glass-card-title">
          <GitBranch :size="15" />
          智能体协作路线与契约拓扑浏览器
        </h3>
        <span class="pill pill-cyan mono">
          展示 {{ filteredAgents.length }} / {{ agents.length }} 节点 · {{ allEdges.length }} 条契约路线
        </span>
      </div>

      <div class="topo-actions">
        <!-- 3-Mode View Switcher -->
        <div class="mode-switch">
          <button type="button" class="ms-btn" :class="{ active: viewMode === 'swimlane' }" @click="viewMode = 'swimlane'">
            <Layers :size="13" /> 分阶段泳道
          </button>
          <button type="button" class="ms-btn" :class="{ active: viewMode === 'canvas' }" @click="viewMode = 'canvas'">
            <Crosshair :size="13" /> 单链聚焦图谱
          </button>
          <button type="button" class="ms-btn" :class="{ active: viewMode === 'routes' }" @click="viewMode = 'routes'">
            <ListFilter :size="13" /> 路线明细 ({{ visibleRoutes.length }})
          </button>
        </div>

        <button
          type="button"
          class="btn btn-sm"
          :title="isFullscreen ? '退出全屏 (Esc)' : '全屏展开查看'"
          @click="isFullscreen = !isFullscreen"
        >
          <Minimize2 v-if="isFullscreen" :size="13" />
          <Maximize2 v-else :size="13" />
          {{ isFullscreen ? '退出全屏' : '全屏展开' }}
        </button>
      </div>
    </div>

    <!-- Filter & Search Bar -->
    <div class="topo-filter-bar">
      <div class="track-chips">
        <button
          v-for="preset in TRACK_PRESETS"
          :key="preset.key"
          type="button"
          class="track-chip"
          :class="{ active: trackFilter === preset.key }"
          :title="preset.desc"
          @click="selectTrack(preset.key)"
        >
          {{ preset.label }}
        </button>
      </div>

      <div class="filter-right">
        <select class="select filter-select" v-model="edgeTypeFilter" title="按移交边类型筛选">
          <option value="ALL">全部路线类型</option>
          <option value="required">硬依赖（必须前置）</option>
          <option value="active_barrier">主动屏障（阶段闸口）</option>
          <option value="optional_context">可选上下文</option>
          <option value="replan_event">重规划事件</option>
        </select>

        <div class="search-box">
          <Search :size="13" class="search-icon" />
          <input
            class="input search-input"
            v-model="searchText"
            placeholder="搜 #编号 / 中文名 / 工件..."
          />
        </div>
      </div>
    </div>

    <!-- Legend Strip -->
    <div class="topo-legend">
      <div class="legend-group">
        <span class="legend-label">节点状态：</span>
        <span><i class="dot" style="background:#10b981"></i> 已完成</span>
        <span><i class="dot" style="background:#06b6d4"></i> 执行中</span>
        <span><i class="dot" style="background:#fbbf24"></i> 暂停/就绪</span>
        <span><i class="dot" style="background:#f43f5e"></i> 停止/打回</span>
        <span><i class="dot" style="background:#a855f7"></i> 门禁锁定</span>
        <span><i class="dot" style="background:#64748b"></i> 未激活</span>
      </div>
      <div class="legend-group">
        <span class="legend-label">聚焦关系：</span>
        <span class="rel-badge rel-up">上游输入</span>
        <span class="rel-badge rel-cur">当前聚焦 #{{ activeHighlightId }}</span>
        <span class="rel-badge rel-down">下游移交</span>
      </div>
      <div class="legend-group">
        <span class="legend-label">路线类型：</span>
        <span><i class="line-sample" style="border-color:#38bdf8"></i> 硬依赖</span>
        <span><i class="line-sample dashed" style="border-color:#f59e0b"></i> 主动屏障</span>
        <span><i class="line-sample dotted" style="border-color:#94a3b8"></i> 可选上下文</span>
        <span><i class="line-sample dashed" style="border-color:#a855f7"></i> 重规划事件</span>
      </div>
    </div>

    <!-- ==================== MODE 1: PHASE SWIMLANE (ZERO OVERLAP) ==================== -->
    <div v-if="viewMode === 'swimlane'" class="swimlane-area">
      <div class="swimlane-tip">
        <Sparkles :size="13" />
        <span>悬停或点击任意智能体卡片，即可实时高亮其 <b>上游输入（绿）→ 当前节点（青）→ 下游移交（蓝/琥珀）</b> 完整路线，并在下方透视每条路线的契约工件与验收规则。</span>
      </div>

      <div class="lanes-stack">
        <div v-for="lane in swimlanes" :key="lane.key" class="phase-lane">
          <div class="lane-header">
            <div class="lane-title-row">
              <span class="lane-accent" :style="{ background: lane.badgeColor }"></span>
              <strong class="lane-title">{{ lane.title }}</strong>
              <span class="pill pill-slate mono">{{ lane.agents.length }} 个</span>
            </div>
            <span class="lane-sub">{{ lane.subtitle }}</span>
          </div>

          <!-- P2 Specialist subdivided into 6 domain tracks -->
          <div v-if="lane.subgroups && lane.subgroups.length" class="domain-tracks-grid">
            <div v-for="sub in lane.subgroups" :key="sub.key" class="domain-subtrack">
              <div class="subtrack-head">
                <span>{{ sub.title }}</span>
                <span class="mono subtrack-count">{{ sub.agents.length }}</span>
              </div>
              <div class="node-cards-wrap">
                <button
                  v-for="a in sub.agents"
                  :key="a.agentId"
                  type="button"
                  class="agent-node-card"
                  :class="[`rel-${nodeRelationState(a.agentId)}`, { locked: a.safetyLocked }]"
                  @mouseenter="hoveredAgentId = a.agentId"
                  @mouseleave="hoveredAgentId = null"
                  @click="focusAgent(a.agentId)"
                  @dblclick="openFocusedCanvasFor(a.agentId)"
                >
                  <span class="anc-bar" :style="{ background: statusColor(a.status) }"></span>
                  <div class="anc-body">
                    <div class="anc-top">
                      <span class="anc-id mono">#{{ a.agentId }}</span>
                      <span class="anc-name">{{ agentNameZh(a.agentId, a.agentCode) }}</span>
                      <Lock v-if="a.safetyLocked" :size="11" class="anc-lock" />
                    </div>
                    <div class="anc-meta">
                      <span class="anc-status" :style="{ color: statusColor(a.status) }">{{ agentStatusZh(a.status) }}</span>
                      <span v-if="a.findingsCount > 0" class="anc-findings mono">{{ a.findingsCount }} 问题</span>
                      <span v-else-if="nodeRelationState(a.agentId) === 'upstream'" class="anc-rel-tag up">← 上游</span>
                      <span v-else-if="nodeRelationState(a.agentId) === 'downstream'" class="anc-rel-tag down">下游 →</span>
                    </div>
                  </div>
                </button>
              </div>
            </div>
          </div>

          <!-- Standard Phase Row -->
          <div v-else class="node-cards-row">
            <button
              v-for="a in lane.agents"
              :key="a.agentId"
              type="button"
              class="agent-node-card wide"
              :class="[`rel-${nodeRelationState(a.agentId)}`, { locked: a.safetyLocked }]"
              @mouseenter="hoveredAgentId = a.agentId"
              @mouseleave="hoveredAgentId = null"
              @click="focusAgent(a.agentId)"
              @dblclick="openFocusedCanvasFor(a.agentId)"
            >
              <span class="anc-bar" :style="{ background: statusColor(a.status) }"></span>
              <div class="anc-body">
                <div class="anc-top">
                  <span class="anc-id mono">#{{ a.agentId }}</span>
                  <span class="anc-name">{{ agentNameZh(a.agentId, a.agentCode) }}</span>
                  <Lock v-if="a.safetyLocked" :size="11" class="anc-lock" />
                </div>
                <div class="anc-meta">
                  <span class="anc-status" :style="{ color: statusColor(a.status) }">{{ agentStatusZh(a.status) }}</span>
                  <span class="anc-team">{{ teamZh(a.team) }}</span>
                  <span v-if="a.findingsCount > 0" class="anc-findings mono">{{ a.findingsCount }} 问题</span>
                </div>
              </div>
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== MODE 2: SPACIOUS INTERACTIVE SVG FLOWCHART ==================== -->
    <div v-else-if="viewMode === 'canvas'" class="canvas-area">
      <div class="canvas-toolbar">
        <div class="canvas-scope-switch">
          <button
            type="button"
            class="ms-btn"
            :class="{ active: canvasScope === 'focused' }"
            @click="canvasScope = 'focused'"
          >
            聚焦 #{{ effectiveFocusId }} 上下游单链路（最清晰）
          </button>
          <button
            type="button"
            class="ms-btn"
            :class="{ active: canvasScope === 'track' }"
            @click="canvasScope = 'track'"
          >
            分层全览图谱（{{ filteredAgents.length }} 节点）
          </button>
        </div>

        <div class="canvas-tools-right">
          <label v-if="canvasScope === 'track'" class="edge-toggle">
            <input type="checkbox" v-model="showOnlyRelatedEdges" />
            <span>仅显示聚焦节点连线（防密集遮挡）</span>
          </label>
          <div class="zoom-controls">
            <button type="button" class="btn btn-sm" title="缩小" @click="zoomBy(-0.12)"><ZoomOut :size="13" /></button>
            <span class="mono zoom-val">{{ Math.round(zoom * 100) }}%</span>
            <button type="button" class="btn btn-sm" title="放大" @click="zoomBy(0.12)"><ZoomIn :size="13" /></button>
            <button type="button" class="btn btn-sm" title="适应画布" @click="resetViewport"><RotateCcw :size="13" /> 适配</button>
          </div>
        </div>
      </div>

      <div
        ref="svgContainerRef"
        class="svg-viewport"
        :class="{ grabbing: isDragging }"
        @wheel="onWheel"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointerleave="onPointerUp"
      >
        <svg class="flow-svg" :width="'100%'" :height="'100%'">
          <defs>
            <marker id="arrow-cyan" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#38bdf8" />
            </marker>
            <marker id="arrow-amber" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#f59e0b" />
            </marker>
            <marker id="arrow-purple" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#a855f7" />
            </marker>
            <marker id="arrow-slate" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#94a3b8" />
            </marker>
          </defs>

          <g :transform="`translate(${panX}, ${panY}) scale(${zoom})`">
            <!-- Column Headers -->
            <g v-for="hdr in svgLayout.colHeaders" :key="hdr.x">
              <rect
                :x="hdr.x"
                :y="12"
                :width="CARD_W"
                height="28"
                rx="7"
                class="svg-col-hdr-bg"
              />
              <text :x="hdr.x + 12" :y="30" class="svg-col-hdr-text">
                {{ hdr.title }}
              </text>
            </g>

            <!-- Curved Route Edges -->
            <g
              v-for="se in svgLayout.edges"
              :key="se.edge.key"
              data-interactive="true"
              class="svg-edge-group"
              @click="selectedEdgeKey = se.edge.key"
            >
              <!-- Invisible wider hit target for effortless clicking -->
              <path :d="se.path" fill="none" stroke="transparent" stroke-width="14" style="cursor:pointer" />
              <path
                :d="se.path"
                fill="none"
                :stroke="edgeColor(se.edge.edgeType)"
                :stroke-width="se.selected ? 3.2 : se.highlighted ? 2.2 : 1.1"
                :stroke-dasharray="edgeDash(se.edge.edgeType)"
                :opacity="se.selected ? 1 : se.highlighted ? 0.92 : 0.16"
                :marker-end="
                  se.edge.edgeType === 'active_barrier'
                    ? 'url(#arrow-amber)'
                    : se.edge.edgeType === 'replan_event'
                    ? 'url(#arrow-purple)'
                    : se.edge.edgeType === 'optional_context'
                    ? 'url(#arrow-slate)'
                    : 'url(#arrow-cyan)'
                "
                style="cursor:pointer;transition:opacity 0.15s"
              />
              <!-- Readable edge artifact label in Focused mode or when selected -->
              <g v-if="(canvasScope === 'focused' && se.highlighted && svgLayout.edges.length <= 24) || se.selected">
                <rect
                  :x="se.labelX - 54"
                  :y="se.labelY - 10"
                  width="108"
                  height="19"
                  rx="9"
                  class="svg-edge-pill-bg"
                  :stroke="edgeColor(se.edge.edgeType)"
                />
                <text :x="se.labelX" :y="se.labelY + 3" text-anchor="middle" class="svg-edge-pill-text">
                  {{ se.edge.artifacts.length ? `${handoffEdgeZh(se.edge.edgeType).slice(0, 3)}·${se.edge.artifacts.length}工件` : handoffEdgeZh(se.edge.edgeType).slice(0, 4) }}
                </text>
              </g>
            </g>

            <!-- Crisp Card Nodes -->
            <g
              v-for="sn in svgLayout.nodes"
              :key="sn.agent.agentId"
              data-interactive="true"
              :transform="`translate(${sn.x}, ${sn.y})`"
              class="svg-node-group"
              @click="focusAgent(sn.agent.agentId)"
              @mouseenter="hoveredAgentId = sn.agent.agentId"
              @mouseleave="hoveredAgentId = null"
            >
              <rect
                :width="sn.w"
                :height="sn.h"
                rx="10"
                class="svg-node-card"
                :class="[`role-${sn.roleTag}`]"
              />
              <!-- Left Status Color Accent Bar -->
              <rect
                x="0"
                y="0"
                width="5"
                :height="sn.h"
                rx="3"
                :fill="statusColor(sn.agent.status)"
              />
              <!-- Agent ID + Name -->
              <text x="14" y="23" class="svg-node-title">
                #{{ sn.agent.agentId }} {{ agentNameZh(sn.agent.agentId, sn.agent.agentCode).slice(0, 12) }}
              </text>
              <!-- Status + Output/Findings -->
              <circle cx="18" cy="43" r="4" :fill="statusColor(sn.agent.status)" />
              <text x="27" y="47" class="svg-node-sub">
                {{ agentStatusZh(sn.agent.status) }} · {{ sn.agent.findingsCount > 0 ? `${sn.agent.findingsCount} 问题` : teamZh(sn.agent.team).slice(0, 8) }}
              </text>
              <!-- Relation Indicator Pill on top-right -->
              <g v-if="sn.roleTag !== 'normal'" :transform="`translate(${sn.w - 46}, 8)`">
                <rect width="38" height="16" rx="8" :fill="sn.roleTag === 'focused' ? '#0ea5e9' : sn.roleTag === 'upstream' ? '#10b981' : '#f59e0b'" opacity="0.22" />
                <text x="19" y="11.5" text-anchor="middle" font-size="9.5" font-weight="700" :fill="sn.roleTag === 'focused' ? '#38bdf8' : sn.roleTag === 'upstream' ? '#34d399' : '#fbbf24'">
                  {{ sn.roleTag === 'focused' ? '聚焦' : sn.roleTag === 'upstream' ? '上游' : '下游' }}
                </text>
              </g>
            </g>
          </g>
        </svg>

        <div class="svg-hint">拖拽空白处平移 · Ctrl+滚轮或右上角按钮缩放 · 点击节点切换聚焦链路 · 点击连线查看契约工件</div>
      </div>
    </div>

    <!-- ==================== MODE 3: COMPLETE HANDOFF ROUTES MATRIX ==================== -->
    <div v-else class="routes-area">
      <div class="routes-table-wrap">
        <table class="data-table" style="min-width:960px">
          <thead>
            <tr>
              <th style="width:210px">上游源智能体</th>
              <th style="width:125px">移交路线类型</th>
              <th style="width:210px">下游目标智能体</th>
              <th>传递契约工件（Artifacts）</th>
              <th style="width:190px">验收规则（Acceptance）</th>
              <th style="width:110px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="r in visibleRoutes.slice(0, 150)"
              :key="r.key"
              :class="{ 'row-highlight': r.source === effectiveFocusId || r.target === effectiveFocusId || selectedEdgeKey === r.key }"
            >
              <td>
                <button type="button" class="link-agent-btn" @click="focusAgent(r.source)">
                  <i class="dot" :style="{ background: statusColor(agentMap[r.source]?.status) }"></i>
                  <span class="mono">#{{ r.source }}</span>
                  <span>{{ agentNameZh(r.source, agentMap[r.source]?.agentCode) }}</span>
                </button>
              </td>
              <td>
                <span class="pill" :class="edgePillClass(r.edgeType)">{{ handoffEdgeZh(r.edgeType) }}</span>
              </td>
              <td>
                <button type="button" class="link-agent-btn" @click="focusAgent(r.target)">
                  <i class="dot" :style="{ background: statusColor(agentMap[r.target]?.status) }"></i>
                  <span class="mono">#{{ r.target }}</span>
                  <span>{{ agentNameZh(r.target, agentMap[r.target]?.agentCode) }}</span>
                </button>
              </td>
              <td>
                <div class="art-pills" v-if="r.artifacts.length">
                  <span v-for="art in r.artifacts" :key="art" class="art-chip mono">{{ art }}</span>
                </div>
                <span v-else style="font-size:11.5px;color:var(--text-muted)">任务依赖触发</span>
              </td>
              <td style="font-size:11.5px;color:var(--text-secondary)">{{ r.acceptance || '前置门禁与工件校验通过' }}</td>
              <td>
                <button type="button" class="btn btn-sm" @click="inspectEdgeInCanvas(r)">
                  <Eye :size="12" /> 追踪路线
                </button>
              </td>
            </tr>
            <tr v-if="visibleRoutes.length === 0">
              <td colspan="6" style="text-align:center;color:var(--text-muted);padding:24px">当前筛选条件下无匹配移交路线</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- ==================== ROUTE & HANDOFF DETAIL INSPECTOR ==================== -->
    <div v-if="focusedAgent" class="route-inspector">
      <!-- Selected Edge Contract Callout -->
      <div v-if="selectedEdge" class="selected-edge-banner">
        <div class="seb-left">
          <span class="pill" :class="edgePillClass(selectedEdge.edgeType)">{{ handoffEdgeZh(selectedEdge.edgeType) }}</span>
          <strong class="mono">#{{ selectedEdge.source }} {{ agentNameZh(selectedEdge.source) }}</strong>
          <ArrowRight :size="14" />
          <strong class="mono">#{{ selectedEdge.target }} {{ agentNameZh(selectedEdge.target) }}</strong>
          <span v-if="selectedEdge.acceptance" class="seb-acc">· 验收：{{ selectedEdge.acceptance }}</span>
        </div>
        <div class="art-pills">
          <span v-for="art in selectedEdge.artifacts" :key="art" class="art-chip mono">{{ art }}</span>
          <button type="button" class="btn btn-sm" @click="selectedEdgeKey = null">清除选中边</button>
        </div>
      </div>

      <div class="inspector-grid">
        <!-- Upstream Column -->
        <div class="insp-col">
          <div class="insp-col-head">
            <span class="rel-badge rel-up">上游输入路线（{{ focusedIncomingEdges.length }}）</span>
            <span class="insp-hint">点击跳转溯源</span>
          </div>
          <div class="edge-cards-list">
            <div
              v-for="e in focusedIncomingEdges"
              :key="e.key"
              class="route-edge-card"
              :class="{ active: selectedEdgeKey === e.key }"
              @click="focusAgent(e.source)"
            >
              <div class="rec-top">
                <span class="rec-node">
                  <i class="dot" :style="{ background: statusColor(agentMap[e.source]?.status) }"></i>
                  <b class="mono">#{{ e.source }}</b> {{ agentNameZh(e.source, agentMap[e.source]?.agentCode) }}
                </span>
                <span class="pill" :class="edgePillClass(e.edgeType)">{{ handoffEdgeZh(e.edgeType) }}</span>
              </div>
              <div v-if="e.artifacts.length" class="art-pills" style="margin-top:5px">
                <span v-for="art in e.artifacts" :key="art" class="art-chip mono">{{ art }}</span>
              </div>
              <div v-if="e.acceptance" class="rec-acc">验收：{{ e.acceptance }}</div>
            </div>
            <div v-if="focusedIncomingEdges.length === 0" class="insp-empty">起点节点，无上游前置输入</div>
          </div>
        </div>

        <!-- Center Focused Agent Summary -->
        <div class="insp-col center-col">
          <div class="insp-col-head">
            <span class="rel-badge rel-cur">当前聚焦节点详情</span>
            <span class="pill pill-slate mono">{{ phaseZh(focusedAgent.phase) }}</span>
          </div>
          <div class="center-node-box">
            <div class="cnb-title-row">
              <span class="cnb-id mono">#{{ focusedAgent.agentId }}</span>
              <strong class="cnb-name">{{ agentNameZh(focusedAgent.agentId, focusedAgent.agentCode) }}</strong>
              <span class="pill" :style="{ color: statusColor(focusedAgent.status), borderColor: statusColor(focusedAgent.status) }">
                {{ agentStatusZh(focusedAgent.status) }}
              </span>
            </div>
            <div class="cnb-kv-grid">
              <div><span>所属团队：</span><b>{{ teamZh(focusedAgent.team) }}</b></div>
              <div><span>工具链画像：</span><b>{{ toolchainProfileZh(focusedSpec?.toolchainProfile || '') }}</b></div>
              <div><span>主产出文件：</span><b class="mono">{{ focusedAgent.outputFile || focusedSpec?.output || '-' }}</b></div>
              <div><span>检出问题：</span><b class="mono">{{ focusedAgent.findingsCount }} 项</b></div>
            </div>
            <div v-if="focusedToolchain?.candidateTools?.length" class="cnb-arts">
              <span class="cnb-sub-label"><Wrench :size="12" /> 所需检测工具（{{ focusedToolchain.candidateTools.length }}）：</span>
              <div class="art-pills">
                <span v-for="t in focusedToolchain.candidateTools" :key="t" class="art-chip mono" style="color:var(--accent-cyan)">{{ t }}</span>
              </div>
            </div>
            <div v-if="focusedMcps.length" class="cnb-arts">
              <span class="cnb-sub-label">已绑定 MCP 服务：</span>
              <div class="art-pills">
                <span v-for="m in focusedMcps" :key="m.id" class="pill pill-emerald" style="font-size:10.5px;padding:1px 6px">{{ m.name }}</span>
              </div>
            </div>
            <div v-if="focusedSpec?.produces?.length" class="cnb-arts">
              <span class="cnb-sub-label"><FileCode2 :size="12" /> 产出工件契约：</span>
              <div class="art-pills">
                <span v-for="p in focusedSpec.produces" :key="p.path" class="art-chip mono">{{ p.path }}</span>
              </div>
            </div>
            <div v-if="focusedAgent.customTaskPrompt" class="cnb-prompt">
              当前指派任务：{{ focusedAgent.customTaskPrompt }}
            </div>
            <div class="cnb-actions">
              <button type="button" class="btn btn-sm btn-primary" @click="openFocusedCanvasFor(focusedAgent.agentId)">
                <Crosshair :size="12" /> 在画布单链追踪
              </button>
              <button type="button" class="btn btn-sm btn-emerald" @click="emit('locate-workbench', focusedAgent.agentId)">
                在下方工作台精准调度
              </button>
            </div>
          </div>
        </div>

        <!-- Downstream Column -->
        <div class="insp-col">
          <div class="insp-col-head">
            <span class="rel-badge rel-down">下游移交路线（{{ focusedOutgoingEdges.length }}）</span>
            <span class="insp-hint">点击沿路线追踪</span>
          </div>
          <div class="edge-cards-list">
            <div
              v-for="e in focusedOutgoingEdges"
              :key="e.key"
              class="route-edge-card"
              :class="{ active: selectedEdgeKey === e.key }"
              @click="focusAgent(e.target)"
            >
              <div class="rec-top">
                <span class="rec-node">
                  <ArrowRight :size="12" style="color:var(--accent-cyan);flex-shrink:0" />
                  <i class="dot" :style="{ background: statusColor(agentMap[e.target]?.status) }"></i>
                  <b class="mono">#{{ e.target }}</b> {{ agentNameZh(e.target, agentMap[e.target]?.agentCode) }}
                </span>
                <span class="pill" :class="edgePillClass(e.edgeType)">{{ handoffEdgeZh(e.edgeType) }}</span>
              </div>
              <div v-if="e.artifacts.length" class="art-pills" style="margin-top:5px">
                <span v-for="art in e.artifacts" :key="art" class="art-chip mono">{{ art }}</span>
              </div>
              <div v-if="e.acceptance" class="rec-acc">验收：{{ e.acceptance }}</div>
            </div>
            <div v-if="focusedOutgoingEdges.length === 0" class="insp-empty">终态交付节点，无后续下游移交</div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.topo-shell {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.topo-shell.fullscreen {
  position: fixed;
  inset: 14px;
  z-index: 1000;
  background: var(--bg-panel);
  box-shadow: 0 24px 80px rgba(0, 0, 0, 0.55);
  overflow-y: auto;
}
.topo-head {
  padding: 12px 16px;
  border-bottom: 1px solid var(--border-subtle);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.topo-title-group { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.topo-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }

.mode-switch,
.canvas-scope-switch {
  display: inline-flex;
  gap: 3px;
  background: var(--bg-muted);
  padding: 3px;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
}
.ms-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  padding: 5px 10px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s ease;
}
.ms-btn:hover { color: var(--text-primary); }
.ms-btn.active {
  background: var(--bg-panel);
  color: var(--accent-cyan);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.16);
}

.topo-filter-bar {
  padding: 10px 16px;
  border-bottom: 1px solid var(--border-subtle);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  background: var(--bg-elevated);
}
.track-chips { display: flex; gap: 6px; flex-wrap: wrap; }
.track-chip {
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.14s ease;
}
.track-chip:hover { border-color: var(--accent-cyan); color: var(--text-primary); }
.track-chip.active {
  background: rgba(14, 165, 233, 0.15);
  border-color: rgba(56, 189, 248, 0.65);
  color: var(--accent-cyan);
}

.filter-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.filter-select { padding: 5px 10px; font-size: 12px; min-width: 145px; }
.search-box { position: relative; display: flex; align-items: center; }
.search-icon { position: absolute; left: 9px; color: var(--text-muted); pointer-events: none; }
.search-input { padding: 5px 10px 5px 28px; font-size: 12px; width: 205px; }

.topo-legend {
  padding: 7px 16px;
  border-bottom: 1px solid var(--border-subtle);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 11px;
  color: var(--text-secondary);
}
.legend-group { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.legend-label { color: var(--text-muted); font-weight: 600; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 4px; vertical-align: middle; }
.line-sample {
  display: inline-block;
  width: 18px;
  border-top: 2px solid #38bdf8;
  vertical-align: middle;
  margin-right: 4px;
}
.line-sample.dashed { border-top-style: dashed; }
.line-sample.dotted { border-top-style: dotted; }

.rel-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
}
.rel-badge.rel-up { background: rgba(16, 185, 129, 0.14); color: var(--accent-emerald); border: 1px solid rgba(16, 185, 129, 0.42); }
.rel-badge.rel-cur { background: rgba(14, 165, 233, 0.16); color: var(--accent-cyan); border: 1px solid rgba(56, 189, 248, 0.5); }
.rel-badge.rel-down { background: rgba(245, 158, 11, 0.14); color: var(--sev-medium); border: 1px solid rgba(245, 158, 11, 0.42); }

/* ==================== MODE 1: SWIMLANES ==================== */
.swimlane-area {
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 540px;
  overflow-y: auto;
}
.topo-shell.fullscreen .swimlane-area { max-height: none; flex: 1; }
.swimlane-tip {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 12px;
  border-radius: 8px;
  background: rgba(14, 165, 233, 0.08);
  border: 1px solid rgba(56, 189, 248, 0.25);
  font-size: 12px;
  color: var(--text-secondary);
}
.lanes-stack { display: flex; flex-direction: column; gap: 10px; }
.phase-lane {
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  background: var(--bg-elevated);
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 9px;
}
.lane-header { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.lane-title-row { display: flex; align-items: center; gap: 8px; }
.lane-accent { width: 4px; height: 15px; border-radius: 3px; }
.lane-title { font-size: 13px; color: var(--text-primary); }
.lane-sub { font-size: 11.5px; color: var(--text-muted); }

.domain-tracks-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 10px;
}
.domain-subtrack {
  border: 1px solid var(--border-subtle);
  border-radius: 9px;
  background: var(--bg-panel);
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.subtrack-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--accent-cyan);
  padding-bottom: 4px;
  border-bottom: 1px dashed var(--border-subtle);
}
.subtrack-count {
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--bg-muted);
  color: var(--text-secondary);
  font-size: 10.5px;
}

.node-cards-wrap {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(156px, 1fr));
  gap: 7px;
}
.node-cards-row {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(195px, 1fr));
  gap: 8px;
}

.agent-node-card {
  position: relative;
  display: flex;
  align-items: stretch;
  text-align: left;
  padding: 0;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  color: var(--text-primary);
  cursor: pointer;
  overflow: hidden;
  transition: transform 0.12s ease, border-color 0.14s ease, opacity 0.14s ease, box-shadow 0.14s ease;
}
.agent-node-card:hover {
  transform: translateY(-1px);
  border-color: var(--accent-cyan);
  opacity: 1 !important;
}
.agent-node-card.rel-focused {
  border-color: #38bdf8;
  background: rgba(14, 165, 233, 0.14);
  box-shadow: 0 0 0 2px rgba(56, 189, 248, 0.25);
  opacity: 1;
}
.agent-node-card.rel-upstream {
  border-color: rgba(16, 185, 129, 0.72);
  background: rgba(16, 185, 129, 0.1);
  opacity: 1;
}
.agent-node-card.rel-downstream {
  border-color: rgba(245, 158, 11, 0.72);
  background: rgba(245, 158, 11, 0.1);
  opacity: 1;
}
.agent-node-card.rel-dimmed {
  opacity: 0.45;
}
.anc-bar { width: 4px; flex-shrink: 0; }
.anc-body { padding: 6px 8px; flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.anc-top { display: flex; align-items: center; gap: 5px; min-width: 0; }
.anc-id { font-size: 11px; font-weight: 700; color: var(--accent-cyan); flex-shrink: 0; }
.anc-name {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.anc-lock { color: #a855f7; flex-shrink: 0; margin-left: auto; }
.anc-meta { display: flex; align-items: center; justify-content: space-between; gap: 6px; font-size: 10.5px; }
.anc-status { font-weight: 600; }
.anc-team { color: var(--text-muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.anc-findings {
  padding: 0 5px;
  border-radius: 999px;
  background: rgba(244, 63, 94, 0.18);
  color: #fb7185;
  font-weight: 700;
}
.anc-rel-tag { font-weight: 700; font-size: 10px; }
.anc-rel-tag.up { color: var(--accent-emerald); }
.anc-rel-tag.down { color: var(--sev-medium); }

/* ==================== MODE 2: SVG INTERACTIVE FLOWCHART ==================== */
.canvas-area { display: flex; flex-direction: column; }
.canvas-toolbar {
  padding: 8px 16px;
  border-bottom: 1px solid var(--border-subtle);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.canvas-tools-right { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.edge-toggle { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; color: var(--text-secondary); cursor: pointer; }
.zoom-controls { display: inline-flex; align-items: center; gap: 5px; }
.zoom-val { min-width: 44px; text-align: center; font-size: 11.5px; color: var(--text-secondary); }

.svg-viewport {
  position: relative;
  width: 100%;
  height: 520px;
  background: var(--bg-elevated);
  overflow: hidden;
  cursor: grab;
  user-select: none;
}
.topo-shell.fullscreen .svg-viewport { height: 58vh; }
.svg-viewport.grabbing { cursor: grabbing; }
.flow-svg { display: block; }

.svg-col-hdr-bg {
  fill: var(--bg-muted);
  stroke: var(--border-subtle);
  stroke-width: 1;
}
.svg-col-hdr-text {
  fill: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 700;
}
.svg-node-group { cursor: pointer; }
.svg-node-card {
  fill: var(--bg-panel);
  stroke: var(--border-subtle);
  stroke-width: 1.4;
  transition: stroke 0.14s ease;
}
.svg-node-group:hover .svg-node-card { stroke: #38bdf8; stroke-width: 2; }
.svg-node-card.role-focused { stroke: #38bdf8; stroke-width: 2.5; }
.svg-node-card.role-upstream { stroke: #10b981; stroke-width: 2; }
.svg-node-card.role-downstream { stroke: #f59e0b; stroke-width: 2; }
.svg-node-title { fill: var(--text-primary); font-size: 12px; font-weight: 700; }
.svg-node-sub { fill: var(--text-secondary); font-size: 10.5px; }

.svg-edge-pill-bg {
  fill: var(--bg-panel);
  stroke-width: 1;
}
.svg-edge-pill-text {
  fill: var(--text-primary);
  font-size: 10px;
  font-weight: 600;
}
.svg-hint {
  position: absolute;
  bottom: 10px;
  left: 14px;
  padding: 4px 10px;
  border-radius: 6px;
  background: var(--bg-panel);
  border: 1px solid var(--border-subtle);
  font-size: 11px;
  color: var(--text-muted);
  pointer-events: none;
}

/* ==================== MODE 3: ROUTES MATRIX ==================== */
.routes-area { padding: 10px 16px; }
.routes-table-wrap { max-height: 480px; overflow: auto; }
.link-agent-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: none;
  background: transparent;
  color: var(--text-primary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  padding: 2px 4px;
  border-radius: 5px;
}
.link-agent-btn:hover { background: var(--bg-muted); color: var(--accent-cyan); }
.row-highlight { background: rgba(14, 165, 233, 0.08); }

/* ==================== ROUTE & HANDOFF DETAIL INSPECTOR ==================== */
.route-inspector {
  border-top: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.selected-edge-banner {
  padding: 8px 12px;
  border-radius: 8px;
  background: rgba(14, 165, 233, 0.12);
  border: 1px solid rgba(56, 189, 248, 0.45);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.seb-left { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 12.5px; color: var(--text-primary); }
.seb-acc { font-size: 12px; color: var(--text-secondary); }

.inspector-grid {
  display: grid;
  grid-template-columns: 1fr 1.15fr 1fr;
  gap: 12px;
}
@media (max-width: 1120px) {
  .inspector-grid { grid-template-columns: 1fr; }
}
.insp-col {
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  background: var(--bg-elevated);
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.insp-col.center-col {
  border-color: rgba(56, 189, 248, 0.45);
  background: var(--bg-panel);
}
.insp-col-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.insp-hint { font-size: 11px; color: var(--text-muted); }

.edge-cards-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 220px;
  overflow-y: auto;
  padding-right: 2px;
}
.route-edge-card {
  padding: 7px 9px;
  border-radius: 7px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-panel);
  cursor: pointer;
  transition: border-color 0.14s ease, background 0.14s ease;
}
.route-edge-card:hover,
.route-edge-card.active {
  border-color: var(--accent-cyan);
  background: rgba(14, 165, 233, 0.08);
}
.rec-top { display: flex; justify-content: space-between; align-items: center; gap: 6px; flex-wrap: wrap; }
.rec-node { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: var(--text-primary); }
.rec-acc { margin-top: 4px; font-size: 11px; color: var(--text-muted); }
.insp-empty { padding: 18px 8px; text-align: center; font-size: 12px; color: var(--text-muted); }

.center-node-box { display: flex; flex-direction: column; gap: 8px; }
.cnb-title-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.cnb-id {
  padding: 2px 7px;
  border-radius: 6px;
  background: rgba(14, 165, 233, 0.16);
  color: var(--accent-cyan);
  font-weight: 700;
  font-size: 12px;
}
.cnb-name { font-size: 14px; color: var(--text-primary); }
.cnb-kv-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px 10px;
  font-size: 11.5px;
  color: var(--text-secondary);
}
.cnb-kv-grid span { color: var(--text-muted); }
.cnb-kv-grid b { color: var(--text-primary); word-break: break-all; }
.cnb-arts { display: flex; flex-direction: column; gap: 4px; }
.cnb-sub-label { display: inline-flex; align-items: center; gap: 4px; font-size: 11px; color: var(--text-muted); font-weight: 600; }
.cnb-prompt {
  padding: 6px 9px;
  border-radius: 7px;
  background: rgba(14, 165, 233, 0.1);
  border: 1px solid rgba(56, 189, 248, 0.3);
  font-size: 11.5px;
  color: var(--accent-cyan);
}
.cnb-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 2px; }

.art-pills { display: flex; gap: 5px; flex-wrap: wrap; }
.art-chip {
  padding: 2px 6px;
  border-radius: 5px;
  font-size: 10.5px;
  background: var(--bg-muted);
  border: 1px solid var(--border-subtle);
  color: var(--accent-emerald);
}
</style>
