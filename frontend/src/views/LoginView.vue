<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Eye, EyeOff, Lock, Moon, ShieldCheck, Sun, User } from 'lucide-vue-next'
import { api } from '@/api/client'
import { usePlatformStore } from '@/stores/platform'

const store = usePlatformStore()
const route = useRoute()
const router = useRouter()

const username = ref('')
const password = ref('')
const showPassword = ref(false)
const submitting = ref(false)
const errorMsg = ref('')
const platformMeta = ref<{ version: string; osName: string }>({ version: '2026.12.6', osName: '' })

onMounted(async () => {
  store.applyPreferences()
  try {
    const st = await api.getAuthStatus()
    platformMeta.value = { version: st.version || '2026.12.6', osName: st.osName || '' }
  } catch {
    // ignore
  }
})

async function handleSubmit() {
  if (!username.value.trim() || !password.value) {
    errorMsg.value = '请输入用户名和密码'
    return
  }
  submitting.value = true
  errorMsg.value = ''
  try {
    await store.login(username.value.trim(), password.value)
    const rawRedirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    const redirect = rawRedirect.startsWith('/') && !rawRedirect.startsWith('//') && !rawRedirect.startsWith('/\\')
      ? rawRedirect
      : '/'
    await router.replace(redirect === '/login' ? '/' : redirect)
  } catch (e: any) {
    errorMsg.value = e?.response?.data?.error || e?.message || '登录失败，请检查账号和密码'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-topbar">
      <div class="lt-brand">
        <div class="brand-mark">多智</div>
        <div>
          <div class="lt-title">多智能体安全协作治理平台</div>
          <div class="lt-sub mono">pentest-skill v{{ platformMeta.version }} · Windows & Linux 跨平台</div>
        </div>
      </div>
      <button class="btn btn-sm" @click="store.toggleTheme()" :title="store.theme === 'dark' ? '切换浅色模式' : '切换深色模式'">
        <Sun v-if="store.theme === 'dark'" :size="14" />
        <Moon v-else :size="14" />
        {{ store.theme === 'dark' ? '浅色模式' : '深色模式' }}
      </button>
    </div>

    <div class="login-center">
      <div class="glass-card login-card">
        <div class="lc-head">
          <div class="lc-shield">
            <ShieldCheck :size="24" />
          </div>
          <h1>平台安全登录入口</h1>
          <p>本平台已启用强制身份认证、基于角色的权限控制（RBAC）与多租户数据隔离，未登录禁止访问任何态势或任务接口。</p>
        </div>

        <form class="lc-form" @submit.prevent="handleSubmit">
          <div v-if="errorMsg" class="lc-error">{{ errorMsg }}</div>

          <div class="field">
            <label for="login-username">账号用户名</label>
            <div class="input-icon-wrap">
              <User :size="15" class="ii-ico" />
              <input
                id="login-username"
                v-model="username"
                type="text"
                autocomplete="username"
                class="input ii-input"
                placeholder="请输入用户名（如 admin）"
                :disabled="submitting"
                required
              />
            </div>
          </div>

          <div class="field">
            <label for="login-password">登录密码</label>
            <div class="input-icon-wrap">
              <Lock :size="15" class="ii-ico" />
              <input
                id="login-password"
                v-model="password"
                :type="showPassword ? 'text' : 'password'"
                autocomplete="current-password"
                class="input ii-input"
                placeholder="请输入登录密码"
                :disabled="submitting"
                required
              />
              <button
                type="button"
                class="pwd-eye"
                @click="showPassword = !showPassword"
                :title="showPassword ? '隐藏密码' : '显示密码'"
              >
                <EyeOff v-if="showPassword" :size="15" />
                <Eye v-else :size="15" />
              </button>
            </div>
          </div>

          <button type="submit" class="btn btn-primary lc-submit" :disabled="submitting">
            <ShieldCheck :size="16" />
            {{ submitting ? '正在验证身份凭证...' : '安全登录进入平台' }}
          </button>
        </form>

        <div class="lc-footer">
          <p class="lc-hint">
            首次部署请使用管理员账号登录后及时修改默认密码，并可在「系统治理 → 用户与权限管理」中为成员创建独立的普通用户账号。
          </p>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--bg-frame);
  color: var(--text-primary);
}
.login-topbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 24px;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-panel);
}
.lt-brand {
  display: flex;
  align-items: center;
  gap: 10px;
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
}
.lt-title {
  font-size: 14.5px;
  font-weight: 700;
  color: var(--text-primary);
}
.lt-sub {
  font-size: 11px;
  color: var(--text-muted);
}
.login-center {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px 16px;
}
.login-card {
  width: 100%;
  max-width: 440px;
  padding: 28px 28px 24px;
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.lc-head {
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}
.lc-shield {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: linear-gradient(135deg, rgba(14, 165, 233, 0.2), rgba(79, 70, 229, 0.2));
  border: 1px solid var(--border-accent);
  color: var(--accent-cyan);
  display: flex;
  align-items: center;
  justify-content: center;
}
.lc-head h1 {
  margin: 4px 0 0;
  font-size: 20px;
  font-weight: 800;
  color: var(--text-primary);
}
.lc-head p {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-secondary);
  line-height: 1.55;
}
.lc-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.lc-error {
  padding: 9px 12px;
  border-radius: 8px;
  background: rgba(239, 68, 68, 0.12);
  border: 1px solid rgba(239, 68, 68, 0.4);
  color: var(--sev-critical);
  font-size: 12.5px;
  font-weight: 500;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.field label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-secondary);
}
.input-icon-wrap {
  position: relative;
  display: flex;
  align-items: center;
}
.ii-ico {
  position: absolute;
  left: 11px;
  color: var(--text-muted);
  pointer-events: none;
}
.ii-input {
  width: 100%;
  padding: 9px 36px 9px 34px;
  font-size: 13px;
}
.pwd-eye {
  position: absolute;
  right: 8px;
  background: transparent;
  border: none;
  color: var(--text-muted);
  cursor: pointer;
  padding: 4px;
  display: inline-flex;
  align-items: center;
}
.pwd-eye:hover {
  color: var(--text-primary);
}
.lc-submit {
  width: 100%;
  padding: 10px 14px;
  font-size: 13.5px;
  font-weight: 700;
  margin-top: 4px;
}
.lc-footer {
  border-top: 1px solid var(--border-subtle);
  padding-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.lc-hint {
  margin: 0;
  font-size: 11.5px;
  color: var(--text-muted);
  text-align: center;
  line-height: 1.5;
}
</style>
