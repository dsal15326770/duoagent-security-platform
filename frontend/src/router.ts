import { createRouter, createWebHistory } from 'vue-router'
import { usePlatformStore } from '@/stores/platform'
import LoginView from '@/views/LoginView.vue'

// Keep the login route in the initial bundle, but load authenticated workspaces
// on demand. This avoids forcing every chart, map and administration panel into
// the first paint while preserving the same route and authorization behavior.
const DashboardView = () => import('@/views/DashboardView.vue')
const RunsView = () => import('@/views/RunsView.vue')
const RunDetailView = () => import('@/views/RunDetailView.vue')
const AgentsDagView = () => import('@/views/AgentsDagView.vue')
const C2ConsoleView = () => import('@/views/C2ConsoleView.vue')
const LedgerVerifierView = () => import('@/views/LedgerVerifierView.vue')
const FindingsView = () => import('@/views/FindingsView.vue')
const KnowledgeView = () => import('@/views/KnowledgeView.vue')
const SettingsView = () => import('@/views/SettingsView.vue')

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView, meta: { title: '平台安全登录', public: true } },
    { path: '/', name: 'dashboard', component: DashboardView, meta: { title: '安全态势感知大屏', group: '核心功能' } },
    { path: '/runs', name: 'runs', component: RunsView, meta: { title: '测试任务与批次中心', group: '核心功能' } },
    { path: '/runs/:id', name: 'run-detail', component: RunDetailView, meta: { title: '任务详情工作台', group: '核心功能' } },
    { path: '/agents', name: 'agents', component: AgentsDagView, meta: { title: '智能体编排调度台', group: '核心功能' } },
    { path: '/c2', name: 'c2-console', component: C2ConsoleView, meta: { title: 'C2 操作台', group: '核心功能' } },
    { path: '/ledger', name: 'ledger', component: LedgerVerifierView, meta: { title: '任务账本与确定性校验', group: '核心功能' } },
    { path: '/findings', name: 'findings', component: FindingsView, meta: { title: '安全问题与网址资产', group: '核心功能' } },
    { path: '/knowledge', name: 'knowledge', component: KnowledgeView, meta: { title: '技能知识库与合规治理', group: '系统治理' } },
    { path: '/settings', name: 'settings', component: SettingsView, meta: { title: '模型、MCP、客户端与权限配置', group: '系统治理' } }
  ]
})

router.beforeEach(async (to) => {
  const store = usePlatformStore()
  if (!store.authReady) {
    await store.restoreSession()
  }

  if (to.meta.public) {
    if (store.isAuthenticated) {
      return { path: '/' }
    }
    return true
  }

  if (!store.isAuthenticated) {
    return { path: '/login', query: to.fullPath && to.fullPath !== '/' ? { redirect: to.fullPath } : {} }
  }

  return true
})
