<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Activity,
  BookOpen,
  Bug,
  ChevronRight,
  Clock,
  Globe2,
  Layers,
  LayoutGrid,
  LogOut,
  Moon,
  Network,
  PanelLeft,
  Plus,
  PlusCircle,
  RefreshCw,
  Rocket,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Sun,
  UserCheck
} from 'lucide-vue-next'
import { usePlatformStore } from '@/stores/platform'
import QuickFindingModal from '@/components/QuickFindingModal.vue'
import LaunchTaskModal from '@/components/LaunchTaskModal.vue'
import CommandSearchModal from '@/components/CommandSearchModal.vue'

const store = usePlatformStore()
const route = useRoute()
const router = useRouter()

const showQuickFinding = ref(false)
const showLaunchTask = ref(false)
const showCommandSearch = ref(false)

// Live clock (ARTEX Studio Admin header touch)
const nowClock = ref('')
let clockTimer: number | null = null

function updateClock() {
  const d = new Date()
  nowClock.value = d.toTimeString().slice(0, 8)
}

function handleGlobalKeydown(e: KeyboardEvent) {
  if (!store.isAuthenticated) return
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    showCommandSearch.value = !showCommandSearch.value
  }
}

function handleUnauthorized() {
  store.clearAuthState()
  if (route.path !== '/login') {
    router.replace({ path: '/login', query: route.fullPath !== '/' ? { redirect: route.fullPath } : {} })
  }
}

async function handleLogout() {
  await store.logout()
  await router.replace('/login')
}

const activeRunsCount = computed(() => store.runs.filter((r) => r.run.status === 'RUNNING').length)
const criticalHighCount = computed(() => {
  const kpi = store.overview?.kpi
  return kpi ? kpi.criticalCount + kpi.highCount : 0
})

const navGroups = computed(() => [
  {
    label: '核心功能',
    items: [
      { to: '/', label: '安全态势大屏', icon: Activity, badge: null as number | null },
      { to: '/runs', label: '测试任务中心', icon: Layers, badge: activeRunsCount.value || null },
      { to: '/agents', label: '智能体编排台', icon: Network, badge: null as number | null },
      { to: '/findings', label: '安全问题台账', icon: Bug, badge: criticalHighCount.value || null },
      { to: '/ledger', label: '任务账本校验', icon: ShieldCheck, badge: null as number | null }
    ]
  },
  {
    label: '系统治理',
    items: [
      { to: '/knowledge', label: '技能知识合规', icon: BookOpen, badge: null as number | null },
      { to: '/settings', label: '模型/MCP/节点设置', icon: SlidersHorizontal, badge: null as number | null }
    ]
  }
])

function isNavActive(to: string) {
  if (to === '/') return route.path === '/'
  return route.path === to || route.path.startsWith(to + '/')
}

onMounted(async () => {
  store.applyPreferences()
  if (!store.authReady) {
    await store.restoreSession()
  }
  if (store.isAuthenticated) {
    await store.init()
  }
  updateClock()
  clockTimer = window.setInterval(updateClock, 1000)
  window.addEventListener('keydown', handleGlobalKeydown)
  window.addEventListener('canjian:unauthorized', handleUnauthorized)
})

onBeforeUnmount(() => {
  if (clockTimer) window.clearInterval(clockTimer)
  window.removeEventListener('keydown', handleGlobalKeydown)
  window.removeEventListener('canjian:unauthorized', handleUnauthorized)
})

async function handleManualRefresh() {
  await Promise.all([
    store.loadOverview(),
    store.loadRuns(),
    store.loadSkillSummary(),
    store.loadSettings(),
    store.loadSystemMetrics()
  ])
}

function openProxySettings() {
  router.push({ path: '/settings', query: { tab: 'proxies' } })
}
</script>

<template>
  <router-view v-if="route.meta.public || !store.isAuthenticated" />
  <div v-else class="studio-shell" :class="{ collapsed: store.sidebarCollapsed }">
    <!-- ARTEX-inspired Collapsible Grouped Sidebar -->
    <aside class="studio-sidebar">
      <div class="brand-row" @click="router.push('/')" title="返回安全态势大屏">
        <div class="brand-mark">残剑</div>
        <div v-if="!store.sidebarCollapsed" class="brand-text">
          <div class="brand-name">残剑多智能体安全检测平台</div>
          <div class="brand-sub">65 智能体安全协作平台</div>
        </div>
      </div>

      <button
        class="btn btn-primary quick-launch-btn"
        :title="store.sidebarCollapsed ? '任务发起' : ''"
        @click="showLaunchTask = true"
      >
        <Plus :size="15" />
        <span v-if="!store.sidebarCollapsed">任务发起</span>
      </button>

      <div class="nav-scroll">
        <div v-for="group in navGroups" :key="group.label" class="nav-group">
          <div v-if="!store.sidebarCollapsed" class="nav-group-label">{{ group.label }}</div>
          <router-link
            v-for="item in group.items"
            :key="item.to"
            :to="item.to"
            class="nav-item"
            :class="{ active: isNavActive(item.to) }"
            :title="store.sidebarCollapsed ? item.label : ''"
          >
            <component :is="item.icon" :size="16" class="nav-icon" />
            <span v-if="!store.sidebarCollapsed" class="nav-label">{{ item.label }}</span>
            <span v-if="!store.sidebarCollapsed && item.badge" class="nav-badge mono">{{ item.badge }}</span>
          </router-link>
        </div>
      </div>

      <div class="sidebar-footer" v-if="!store.sidebarCollapsed">
        <router-link to="/settings" class="footer-card" v-if="store.settingsSummary">
          <div class="fc-row">
            <span>默认模型配置</span>
            <strong class="truncate">{{ store.settingsSummary.defaultModelName }}</strong>
          </div>
          <div class="fc-row" style="margin-top:4px">
            <span>代理 / MCP 配置</span>
            <span class="mono" style="color:var(--text-secondary)">{{ store.settingsSummary.enabledProxies }} 已启用代理 · {{ store.settingsSummary.enabledMcpServers ?? store.mcpServers.filter((x) => x.enabled).length }} 已启用 MCP</span>
          </div>
        </router-link>

        <div class="footer-meta mono" v-if="store.skillSummary">
          <span class="pulse-dot" :class="store.skillSummary.skillAvailable ? 'online' : 'offline'"></span>
          <span>v{{ store.skillSummary.schemaVersion }} · {{ store.skillSummary.totalAgents }} 智能体 · {{ store.skillSummary.totalManifestGates || store.skillSummary.totalVerifierScripts }} 门禁</span>
        </div>
      </div>
    </aside>

    <!-- ARTEX-inspired Inset Rounded Main Workspace -->
    <div class="studio-inset">
      <header class="studio-topbar">
        <div class="tb-left">
          <button class="btn btn-ghost btn-icon" @click="store.toggleSidebar()" title="展开/收起侧边栏">
            <PanelLeft :size="16" />
          </button>
          <div class="tb-sep"></div>
          <nav class="breadcrumb">
            <span class="bc-group">{{ route.meta.group || '核心功能' }}</span>
            <ChevronRight :size="13" style="color:var(--text-muted)" />
            <span class="bc-title">{{ route.meta.title || '安全态势感知大屏' }}</span>
          </nav>
          <span class="sse-pill" :class="store.sseConnected ? 'ok' : 'err'" title="实时态势事件推送通道">
            <span class="pulse-dot" :class="store.sseConnected ? 'online' : 'offline'"></span>
            <span>{{ store.sseConnected ? '实时同步' : '重连中' }}</span>
          </span>
        </div>

        <div class="tb-right">
          <!-- Global Command Palette Search Trigger (Ctrl+K) -->
          <button class="search-trigger" @click="showCommandSearch = true" title="快捷检索页面、任务与 #1~#65 智能体">
            <Search :size="13" />
            <span>搜索任务 / #1~#65</span>
            <span class="kbd">Ctrl+K</span>
          </button>

          <!-- Live Proxy / Egress Indicator Pill -->
          <button
            class="egress-pill"
            v-if="store.settingsSummary"
            @click="openProxySettings"
            :title="'默认代理配置：' + store.settingsSummary.defaultProxyLabel + '（不代表已连通；点击查看检测状态）'"
          >
            <Globe2 :size="13" color="#38bdf8" />
            <span class="mono truncate" style="max-width:128px">{{ store.settingsSummary.defaultProxyLabel }}</span>
          </button>

          <!-- Live Clock -->
          <div class="clock-chip mono" title="本地实时时钟">
            <Clock :size="12" />
            <span>{{ nowClock }}</span>
          </div>

          <!-- Density Toggle -->
          <button
            class="btn btn-ghost btn-icon"
            @click="store.toggleDensity()"
            :title="store.density === 'compact' ? '当前：紧凑视图（点击切回舒适）' : '当前：舒适视图（点击切换紧凑）'"
          >
            <LayoutGrid :size="15" />
          </button>

          <!-- Theme Switcher (Dark / Light) -->
          <button
            class="btn btn-ghost btn-icon"
            @click="store.toggleTheme()"
            :title="store.theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
          >
            <Sun v-if="store.theme === 'dark'" :size="15" />
            <Moon v-else :size="15" />
          </button>

          <button class="btn btn-sm btn-primary" @click="showLaunchTask = true">
            <Rocket :size="13" />
            任务发起
          </button>
          <button class="btn btn-sm btn-emerald" @click="showQuickFinding = true">
            <PlusCircle :size="13" />
            录入问题
          </button>
          <button class="btn btn-ghost btn-icon" @click="handleManualRefresh" :disabled="store.loading" title="手动刷新全站数据">
            <RefreshCw :size="14" :class="{ spin: store.loading }" />
          </button>
          <div v-if="store.currentUser" class="user-chip" :title="`当前账号：${store.currentUser.username}（${store.isAdmin ? '系统管理员' : '普通用户'}）`">
            <UserCheck :size="13" />
            <span class="truncate" style="max-width:86px">{{ store.currentUser.displayName || store.currentUser.username }}</span>
            <span class="pill" :class="store.isAdmin ? 'pill-purple' : 'pill-cyan'" style="font-size:10px;padding:0 5px">
              {{ store.isAdmin ? '管理员' : '用户' }}
            </span>
          </div>
          <button class="btn btn-ghost btn-icon" @click="handleLogout" title="安全退出登录">
            <LogOut :size="14" />
          </button>
        </div>
      </header>

      <main class="content-scroll">
        <router-view />
      </main>
    </div>

    <LaunchTaskModal v-if="showLaunchTask" @close="showLaunchTask = false" />
    <QuickFindingModal v-if="showQuickFinding" @close="showQuickFinding = false" />
    <CommandSearchModal
      v-if="showCommandSearch"
      @close="showCommandSearch = false"
      @launch-task="showLaunchTask = true"
      @quick-finding="showQuickFinding = true"
    />
  </div>
</template>

<style scoped>
.studio-shell {
  display: flex;
  height: 100vh;
  overflow: hidden;
  background: var(--bg-frame);
  padding: 8px 8px 8px 0;
}

.studio-sidebar {
  width: 238px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  padding: 10px 10px 8px 12px;
  transition: width 0.18s ease;
  user-select: none;
}

.studio-shell.collapsed .studio-sidebar {
  width: 64px;
  padding: 10px 8px;
  align-items: center;
}

.brand-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 6px 12px;
  cursor: pointer;
}

.brand-mark {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: linear-gradient(135deg, #0ea5e9, #4f46e5);
  color: #ffffff;
  font-weight: 800;
  font-size: 12.5px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.brand-name {
  font-size: 14px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: 0.01em;
}

.brand-sub {
  font-size: 11px;
  color: var(--text-muted);
  margin-top: 1px;
}

.quick-launch-btn {
  width: 100%;
  margin-bottom: 12px;
  padding: 8px 10px;
  font-weight: 600;
}

.studio-shell.collapsed .quick-launch-btn {
  width: 38px;
  height: 38px;
  padding: 0;
}

.nav-scroll {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
  width: 100%;
}

.nav-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nav-group-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  padding: 4px 10px 4px;
  letter-spacing: 0.04em;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 8px 10px;
  border-radius: 8px;
  color: var(--text-secondary);
  text-decoration: none;
  font-size: 13px;
  font-weight: 500;
  transition: background 0.14s, color 0.14s;
  position: relative;
}

.studio-shell.collapsed .nav-item {
  justify-content: center;
  padding: 9px;
}

.nav-item:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}

.nav-item.active {
  background: var(--bg-panel);
  color: var(--text-primary);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.16);
}

.nav-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 7px;
  bottom: 7px;
  width: 3px;
  border-radius: 99px;
  background: var(--accent-brand);
}

.nav-icon {
  flex-shrink: 0;
}

.nav-label {
  flex: 1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.nav-badge {
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 99px;
  background: rgba(14, 165, 233, 0.18);
  color: var(--accent-cyan);
}

.sidebar-footer {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.footer-card {
  display: block;
  text-decoration: none;
  padding: 8px 10px;
  border-radius: 9px;
  background: var(--bg-panel);
  border: 1px solid var(--border-subtle);
  transition: border-color 0.14s;
}

.footer-card:hover {
  border-color: var(--border-bright);
}

.fc-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: 11px;
  color: var(--text-muted);
}

.fc-row strong {
  color: var(--text-primary);
  font-weight: 600;
  max-width: 132px;
}

.footer-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 10.5px;
  color: var(--text-muted);
  padding: 2px 4px;
}

.studio-inset {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: var(--bg-canvas);
  border: 1px solid var(--border-subtle);
  border-radius: 13px;
  overflow: hidden;
}

.studio-topbar {
  min-height: 48px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 6px 16px;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-panel);
}

.tb-left, .tb-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.tb-sep {
  width: 1px;
  height: 16px;
  background: var(--border-subtle);
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.bc-group {
  color: var(--text-muted);
  font-size: 12px;
}

.bc-title {
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
}

.sse-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 99px;
  border: 1px solid rgba(16, 185, 129, 0.3);
  background: rgba(16, 185, 129, 0.1);
  color: #10b981;
  white-space: nowrap;
}

.sse-pill.err {
  border-color: rgba(239, 68, 68, 0.35);
  background: rgba(239, 68, 68, 0.1);
  color: #ef4444;
}

.search-trigger {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 4px 9px;
  border-radius: 7px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
  color: var(--text-muted);
  font-size: 12px;
  cursor: pointer;
  transition: border-color 0.14s, color 0.14s;
}

.search-trigger:hover {
  border-color: var(--border-bright);
  color: var(--text-primary);
}

.egress-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 9px;
  border-radius: 7px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated);
  color: var(--text-secondary);
  font-size: 11.5px;
  cursor: pointer;
}

.egress-pill:hover {
  border-color: var(--border-bright);
  color: var(--text-primary);
}

.clock-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 8px;
  border-radius: 7px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  color: var(--text-secondary);
  font-size: 11.5px;
}

.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 7px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  color: var(--text-primary);
  font-size: 11.5px;
  font-weight: 600;
}

.truncate {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.content-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 16px 18px 28px;
}

.spin {
  animation: spin 0.9s linear infinite;
}

@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

@media (max-width: 1240px) {
  .egress-pill, .clock-chip { display: none; }
}
</style>
