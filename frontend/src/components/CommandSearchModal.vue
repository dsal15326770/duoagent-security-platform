<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Activity,
  BookOpen,
  Bot,
  Bug,
  Layers,
  Moon,
  Network,
  PlusCircle,
  Rocket,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Sun,
  Target,
  X
} from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'
import { AGENT_NAME_ZH, cleanRunNameZh, phaseZh } from '@/utils/zhMap'

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'launch-task'): void
  (e: 'quick-finding'): void
}>()

const store = usePlatformStore()
const router = useRouter()
const query = ref('')
const activeIdx = ref(0)
const inputRef = ref<HTMLInputElement | null>(null)

interface SearchItem {
  id: string
  group: string
  title: string
  sub?: string
  icon: any
  run: () => void
}

const navEntries: SearchItem[] = [
  { id: 'nav-dash', group: '页面导航', title: '安全态势感知大屏', sub: '数量、等级、URL 与地区分布', icon: Activity, run: () => go('/') },
  { id: 'nav-runs', group: '页面导航', title: '测试任务与批次中心', sub: '新建、导入或进入任务工作台', icon: Layers, run: () => go('/runs') },
  { id: 'nav-agents', group: '页面导航', title: '65 智能体编排调度台', sub: 'DAG 依赖图与单节点手动派发', icon: Network, run: () => go('/agents') },
  { id: 'nav-findings', group: '页面导航', title: '安全问题与网址资产', sub: '跨批次安全问题台账与筛选', icon: Bug, run: () => go('/findings') },
  { id: 'nav-ledger', group: '页面导航', title: '任务账本与确定性校验', sub: '账本闭环率与 42 项校验脚本', icon: ShieldCheck, run: () => go('/ledger') },
  { id: 'nav-kb', group: '页面导航', title: '技能知识库与合规治理', sub: '65 智能体 / 121 漏洞类 / 9 地区法规', icon: BookOpen, run: () => go('/knowledge') },
  { id: 'nav-settings', group: '页面导航', title: '模型接入与代理 IP 配置', sub: '管理大模型接口、密钥与代理池', icon: SlidersHorizontal, run: () => go('/settings') }
]

const actionEntries = computed<SearchItem[]>(() => [
  {
    id: 'act-launch',
    group: '快捷操作',
    title: '发起新测试任务（#1~#65 全量编排 + 模型/代理）',
    sub: '打开任务发起向导',
    icon: Rocket,
    run: () => {
      emit('close')
      emit('launch-task')
    }
  },
  {
    id: 'act-finding',
    group: '快捷操作',
    title: '录入新的安全问题并实时刷新态势',
    sub: '关联目标 URL、地区坐标与责任智能体',
    icon: PlusCircle,
    run: () => {
      emit('close')
      emit('quick-finding')
    }
  },
  {
    id: 'act-theme',
    group: '快捷操作',
    title: store.theme === 'dark' ? '切换为浅色工作室主题' : '切换为深色终端主题',
    sub: '即时切换全局明暗外观',
    icon: store.theme === 'dark' ? Sun : Moon,
    run: () => {
      store.toggleTheme()
      emit('close')
    }
  }
])

const allItems = computed<SearchItem[]>(() => {
  const q = query.value.trim().toLowerCase()
  const runEntries: SearchItem[] = store.runs.map((r) => ({
    id: `run-${r.run.id}`,
    group: '测试任务工作台',
    title: `${r.run.runCode} · ${cleanRunNameZh(r.run.name)}`,
    sub: `${r.run.targetUrl} · ${phaseZh(r.run.currentPhase)} · ${r.findingCount} 个问题`,
    icon: Target,
    run: () => go(`/runs/${r.run.id}`)
  }))

  const agentEntries: SearchItem[] = Object.entries(AGENT_NAME_ZH).map(([idStr, name]) => ({
    id: `ag-${idStr}`,
    group: '65 智能体速查 (#1 ~ #65)',
    title: `#${idStr} · ${name}`,
    sub: '直达该智能体的专属任务指派与启停控制台',
    icon: Bot,
    run: () => go(`/agents?agentId=${idStr}`)
  }))

  const combined = [...actionEntries.value, ...navEntries, ...runEntries, ...agentEntries]
  if (!q) {
    return [...actionEntries.value, ...navEntries, ...runEntries.slice(0, 6)]
  }
  return combined.filter((item) => (item.title + ' ' + (item.sub || '') + ' ' + item.group).toLowerCase().includes(q)).slice(0, 30)
})

function go(path: string) {
  emit('close')
  router.push(path)
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') {
    emit('close')
  } else if (e.key === 'ArrowDown') {
    e.preventDefault()
    if (allItems.value.length > 0) activeIdx.value = (activeIdx.value + 1) % allItems.value.length
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    if (allItems.value.length > 0) activeIdx.value = (activeIdx.value - 1 + allItems.value.length) % allItems.value.length
  } else if (e.key === 'Enter') {
    e.preventDefault()
    allItems.value[activeIdx.value]?.run()
  }
}

onMounted(() => {
  inputRef.value?.focus()
  window.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div class="modal-backdrop" @click.self="emit('close')">
    <div class="cmd-panel">
      <div class="cmd-input-row">
        <Search :size="16" style="color:var(--text-muted);flex-shrink:0" />
        <input
          ref="inputRef"
          v-model="query"
          class="cmd-input"
          placeholder="搜索页面、测试任务、网址，或输入 #1 ~ #65 检索智能体..."
          @input="activeIdx = 0"
        />
        <span class="kbd">ESC</span>
        <button class="btn btn-ghost btn-icon" @click="emit('close')"><X :size="15" /></button>
      </div>

      <div class="cmd-list">
        <div v-if="allItems.length === 0" class="cmd-empty">未找到匹配结果，请尝试输入任务名、页面名或 #1~#65 编号</div>
        <div
          v-for="(item, idx) in allItems"
          :key="item.id"
          class="cmd-item"
          :class="{ active: idx === activeIdx }"
          @mouseenter="activeIdx = idx"
          @click="item.run()"
        >
          <component :is="item.icon" :size="15" style="color:var(--accent-cyan);flex-shrink:0" />
          <div style="min-width:0;flex:1">
            <div class="cmd-title">{{ item.title }}</div>
            <div v-if="item.sub" class="cmd-sub">{{ item.sub }}</div>
          </div>
          <span class="pill pill-slate" style="font-size:10px">{{ item.group }}</span>
        </div>
      </div>

      <div class="cmd-footer">
        <span><span class="kbd">↑</span> <span class="kbd">↓</span> 切换</span>
        <span><span class="kbd">Enter</span> 打开</span>
        <span style="margin-left:auto">支持 #1 ~ #65 全量智能体与任务工作台秒级直达</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.cmd-panel {
  width: 100%;
  max-width: 620px;
  background: var(--bg-panel);
  border: 1px solid var(--border-bright);
  border-radius: 14px;
  box-shadow: var(--shadow-modal);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.cmd-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-subtle);
}
.cmd-input {
  flex: 1;
  background: transparent;
  border: none;
  outline: none;
  color: var(--text-primary);
  font-size: 13.5px;
}
.cmd-list {
  max-height: 390px;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.cmd-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.1s;
}
.cmd-item.active, .cmd-item:hover {
  background: var(--bg-hover);
}
.cmd-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cmd-sub {
  font-size: 11px;
  color: var(--text-muted);
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cmd-empty {
  padding: 28px;
  text-align: center;
  color: var(--text-muted);
  font-size: 12.5px;
}
.cmd-footer {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 14px;
  border-top: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
  font-size: 11px;
  color: var(--text-muted);
}
</style>
