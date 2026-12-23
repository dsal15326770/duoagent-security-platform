<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { AlertTriangle, Copy, RefreshCw, Search, Send, ShieldCheck } from 'lucide-vue-next'
import { api } from '@/api/client'
import type { PayloadHeader, PayloadReplayHistoryItem } from '@/types'

const props = defineProps<{
  runId?: number | null
  initialFindingId?: number | null
}>()

const emit = defineEmits<{
  (e: 'count', count: number): void
}>()

const history = ref<PayloadReplayHistoryItem[]>([])
const selected = ref<PayloadReplayHistoryItem | null>(null)
const keyword = ref('')
const loading = ref(false)
const replaying = ref(false)
const errorMsg = ref('')
const notice = ref('')
const requestView = ref<'pretty' | 'raw' | 'hex'>('raw')
const responseView = ref<'pretty' | 'raw' | 'hex'>('pretty')
const repeaterMode = ref(false)
const requestEditor = ref('')
const authorizationConfirmed = ref(false)
const destructiveConfirmed = ref(false)
const justification = ref('经授权操作员确认，对已验证问题执行受控重新发包并保存回归证据')
const timeoutSeconds = ref(15)
const maxResponseBytes = ref(262_144)
const copied = ref('')

const BACKEND_MANAGED_HEADERS = new Set([
  'host',
  'content-length',
  'transfer-encoding',
  'connection',
  'proxy-connection',
  'upgrade',
  'te',
  'trailer',
  'accept-encoding',
  'content-encoding',
  'via',
  'forwarded'
])

const filteredHistory = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return history.value
  return history.value.filter((item) => [
    item.findingCode, item.title, item.method, item.host, item.path, item.url,
    item.statusCode == null ? '' : String(item.statusCode), item.mediaType || ''
  ].some((value) => String(value || '').toLowerCase().includes(q)))
})

const selectedRequestRaw = computed(() => selected.value?.requestRaw || '')
const selectedResponseRaw = computed(() => selected.value?.responseRaw || '')
const displayRequestRaw = computed(() => repeaterMode.value ? requestEditor.value : selectedRequestRaw.value)
const parsedEditor = computed(() => parseRawRequest(requestEditor.value, selected.value))
const mutatingRequest = computed(() => !['GET', 'HEAD', 'OPTIONS'].includes(parsedEditor.value.method.toUpperCase()))
const canReplay = computed(() => Boolean(
  selected.value?.replayable
    && repeaterMode.value
    && requestEditor.value.trim()
    && parsedEditor.value.url
    && authorizationConfirmed.value
    && (!mutatingRequest.value || destructiveConfirmed.value)
    && justification.value.trim().length >= 8
    && !replaying.value
))

function historyKey(item: PayloadReplayHistoryItem) {
  return `${item.sourceType}:${item.id}`
}

function statusClass(code?: number | null) {
  if (code == null) return 'status-empty'
  if (code >= 200 && code < 300) return 'status-ok'
  if (code >= 300 && code < 400) return 'status-warn'
  return 'status-err'
}

function methodClass(method?: string | null) {
  const value = String(method || '').toUpperCase()
  if (value === 'GET') return 'method-get'
  if (value === 'POST') return 'method-post'
  if (value === 'DELETE') return 'method-delete'
  return 'method-other'
}

function sourceLabel(source?: string | null) {
  return source === 'LIVE_REPLAY' ? '重放' : '证据'
}

function formatSize(size?: number | null) {
  if (size == null || size < 0) return '-'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

function formatTime(value?: string | null) {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}

function shortMediaType(value?: string | null) {
  if (!value) return '-'
  const base = value.split(';')[0].trim().toLowerCase()
  if (base.includes('json')) return 'json'
  if (base.includes('html')) return 'html'
  if (base.startsWith('text/')) return base.slice(5)
  return base.replace('application/', '') || '-'
}

function prettifyHttp(raw: string) {
  if (!raw) return '尚无可显示内容。'
  const normalized = raw.replace(/\r\n/g, '\n')
  const splitAt = normalized.indexOf('\n\n')
  if (splitAt < 0) {
    try { return JSON.stringify(JSON.parse(normalized), null, 2) } catch { return normalized }
  }
  const head = normalized.slice(0, splitAt)
  const body = normalized.slice(splitAt + 2)
  if (!body.trim()) return head
  try { return `${head}\n\n${JSON.stringify(JSON.parse(body), null, 2)}` } catch { return normalized }
}

function toHex(raw: string) {
  if (!raw) return '尚无可显示内容。'
  const bytes = new TextEncoder().encode(raw)
  const limit = Math.min(bytes.length, 65_536)
  const lines: string[] = []
  for (let offset = 0; offset < limit; offset += 16) {
    const part = bytes.slice(offset, Math.min(offset + 16, limit))
    const hex = Array.from(part).map((b) => b.toString(16).padStart(2, '0')).join(' ').padEnd(47, ' ')
    const ascii = Array.from(part).map((b) => (b >= 32 && b <= 126 ? String.fromCharCode(b) : '.')).join('')
    lines.push(`${offset.toString(16).padStart(8, '0')}  ${hex}  |${ascii}|`)
  }
  if (bytes.length > limit) lines.push(`... 已在前端截断，仅显示前 ${limit} 字节；原始证据未被修改。`)
  return lines.join('\n')
}

function requestDisplay() {
  if (requestView.value === 'hex') return toHex(displayRequestRaw.value)
  if (requestView.value === 'pretty') return prettifyHttp(displayRequestRaw.value)
  return displayRequestRaw.value || '尚无请求快照。'
}

function responseDisplay() {
  if (responseView.value === 'hex') return toHex(selectedResponseRaw.value)
  if (responseView.value === 'pretty') return prettifyHttp(selectedResponseRaw.value)
  return selectedResponseRaw.value || '尚未执行实时重放；此处展示问题复现包中已有的脱敏响应证据。'
}

function buildRawRequest(item: PayloadReplayHistoryItem) {
  if (item.requestRaw?.trim()) return item.requestRaw
  const url = new URL(item.url)
  const target = `${url.pathname || '/'}${url.search}`
  const headers = (item.requestHeaders || []).map((header) => `${header.name}: ${header.value}`)
  if (!headers.some((line) => /^host\s*:/i.test(line))) headers.unshift(`Host: ${url.host}`)
  return `${item.method || 'GET'} ${target} HTTP/1.1\r\n${headers.join('\r\n')}\r\n\r\n${item.requestBody || ''}`
}

function parseRawRequest(raw: string, fallback: PayloadReplayHistoryItem | null): {
  method: string
  url: string
  headers: PayloadHeader[]
  body: string
} {
  const normalized = String(raw || '').replace(/\r\n/g, '\n')
  const splitAt = normalized.indexOf('\n\n')
  const head = splitAt >= 0 ? normalized.slice(0, splitAt) : normalized
  const body = splitAt >= 0 ? normalized.slice(splitAt + 2) : ''
  const lines = head.split('\n')
  const requestLine = (lines.shift() || '').trim()
  const match = requestLine.match(/^([A-Z]+)\s+(\S+)(?:\s+HTTP\/\d(?:\.\d)?)?$/i)
  const method = (match?.[1] || fallback?.method || 'GET').toUpperCase()
  const target = match?.[2] || fallback?.url || ''
  let url = target
  try {
    if (!/^https?:\/\//i.test(target) && fallback?.url) {
      const base = new URL(fallback.url)
      url = new URL(target || '/', base.origin).toString()
    } else if (target) {
      url = new URL(target).toString()
    }
  } catch {
    url = ''
  }
  const headers: PayloadHeader[] = []
  for (const line of lines) {
    const colon = line.indexOf(':')
    if (colon <= 0) continue
    const name = line.slice(0, colon).trim()
    const value = line.slice(colon + 1).trim()
    const lowerName = name.toLowerCase()
    if (name && !BACKEND_MANAGED_HEADERS.has(lowerName) && !lowerName.startsWith('proxy-')) headers.push({ name, value })
  }
  return { method, url, headers, body }
}

function selectItem(item: PayloadReplayHistoryItem) {
  selected.value = item
  repeaterMode.value = false
  requestEditor.value = buildRawRequest(item)
  authorizationConfirmed.value = false
  destructiveConfirmed.value = false
  notice.value = ''
  errorMsg.value = ''
}

function sendToRepeater() {
  if (!selected.value) return
  requestEditor.value = buildRawRequest(selected.value)
  repeaterMode.value = true
  requestView.value = 'raw'
  authorizationConfirmed.value = false
  destructiveConfirmed.value = false
  notice.value = '请求已复制到重放器，尚未发送。可在左侧 Raw 视图修改后再确认授权。'
}

function copyText(key: string, value: string) {
  if (!value) return
  navigator.clipboard?.writeText(value)
  copied.value = key
  window.setTimeout(() => { if (copied.value === key) copied.value = '' }, 1600)
}

async function loadHistory(preserveSelection = true) {
  loading.value = true
  errorMsg.value = ''
  const oldKey = preserveSelection && selected.value ? historyKey(selected.value) : ''
  try {
    const result = await api.listPayloadHistory({ runId: props.runId || null })
    history.value = Array.isArray(result) ? result : []
    emit('count', history.value.length)
    const wantedFindingId = Number(props.initialFindingId || 0)
    selected.value = history.value.find((item) => oldKey && historyKey(item) === oldKey)
      || history.value.find((item) => wantedFindingId > 0 && item.findingId === wantedFindingId && item.sourceType === 'FINDING_EVIDENCE')
      || history.value[0]
      || null
    if (selected.value && !repeaterMode.value) requestEditor.value = buildRawRequest(selected.value)
  } catch (error: any) {
    errorMsg.value = error?.response?.data?.error || error.message || '加载确认 Payload 历史失败'
  } finally {
    loading.value = false
  }
}

async function replay() {
  if (!selected.value || !canReplay.value) return
  const parsed = parsedEditor.value
  if (!confirm(`确认重新发送 ${parsed.method} ${parsed.url}？\n平台将再次执行授权请求并保存脱敏证据。`)) return
  replaying.value = true
  errorMsg.value = ''
  notice.value = ''
  try {
    const result = await api.replayFindingPayload(selected.value.runId, {
      findingId: selected.value.findingId,
      method: parsed.method,
      url: parsed.url,
      headers: parsed.headers,
      body: parsed.body,
      timeoutSeconds: Math.max(1, Math.min(30, Number(timeoutSeconds.value) || 15)),
      maxResponseBytes: Math.max(1024, Math.min(2_097_152, Number(maxResponseBytes.value) || 262_144)),
      authorizationConfirmed: authorizationConfirmed.value,
      destructiveConfirmed: destructiveConfirmed.value,
      justification: justification.value.trim()
    })
    history.value = [result, ...history.value.filter((item) => historyKey(item) !== historyKey(result))]
    selected.value = result
    requestEditor.value = buildRawRequest(result)
    emit('count', history.value.length)
    responseView.value = 'pretty'
    notice.value = `重放完成：HTTP ${result.statusCode ?? '-'} · ${result.latencyMs ?? '-'}ms · ${formatSize(result.sizeBytes)}`
  } catch (error: any) {
    errorMsg.value = error?.response?.data?.error || error.message || '重新发包失败'
  } finally {
    replaying.value = false
  }
}

onMounted(() => loadHistory(false))
watch(() => [props.runId, props.initialFindingId], () => loadHistory(false))
</script>

<template>
  <div class="payload-lab">
    <div class="lab-toolbar">
      <div class="toolbar-title">
        <div><strong>确认 Payload HTTP 历史</strong><span>展示全部已确认问题；只有 COMPLETE + VERIFIED + 独立 QA APPROVED 的记录可重新发包</span></div>
        <span class="count-pill">{{ filteredHistory.length }} / {{ history.length }}</span>
      </div>
      <div class="toolbar-actions">
        <div class="search-box"><Search :size="13" /><input v-model="keyword" placeholder="Filter: host, path, method, finding..." /></div>
        <button class="btn btn-sm" :disabled="loading" @click="loadHistory()"><RefreshCw :size="12" />{{ loading ? '加载中' : '刷新' }}</button>
      </div>
    </div>

    <div v-if="errorMsg" class="message err">{{ errorMsg }}</div>
    <div v-if="notice" class="message ok">{{ notice }}</div>

    <div class="history-wrap">
      <table class="history-table">
        <thead>
          <tr>
            <th>#</th><th>Method</th><th>Host</th><th>Path</th><th>Finding</th><th>Status</th><th>Type</th><th>Size</th><th>Latency</th><th>Time</th><th>Source</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(item, index) in filteredHistory"
            :key="historyKey(item)"
            :class="{ selected: selected && historyKey(selected) === historyKey(item) }"
            @click="selectItem(item)"
          >
            <td class="mono muted">{{ filteredHistory.length - index }}</td>
            <td class="mono method" :class="methodClass(item.method)">{{ item.method }}</td>
            <td class="mono host" :title="item.host">{{ item.host }}</td>
            <td class="mono path" :title="item.path">{{ item.path }}</td>
            <td class="mono finding" :title="item.title">{{ item.findingCode }}</td>
            <td><span class="status-code" :class="statusClass(item.statusCode)">{{ item.statusCode ?? '-' }}</span></td>
            <td class="mono muted">{{ shortMediaType(item.mediaType) }}</td>
            <td class="mono muted">{{ formatSize(item.sizeBytes) }}</td>
            <td class="mono muted">{{ item.latencyMs == null ? '-' : `${item.latencyMs} ms` }}</td>
            <td class="mono muted time">{{ formatTime(item.capturedAt) }}</td>
            <td><span class="source-pill" :class="{ live: item.sourceType === 'LIVE_REPLAY' }">{{ sourceLabel(item.sourceType) }}</span></td>
          </tr>
          <tr v-if="filteredHistory.length === 0"><td colspan="11" class="empty">{{ loading ? '正在读取历史...' : '暂无满足确认与复现门禁的 Payload' }}</td></tr>
        </tbody>
      </table>
    </div>

    <template v-if="selected">
      <div class="selection-bar">
        <div class="selection-summary">
          <b class="mono method" :class="methodClass(selected.method)">{{ selected.method }}</b>
          <span class="mono url">{{ selected.url }}</span>
          <span class="status-code" :class="statusClass(selected.statusCode)">{{ selected.statusCode ?? '证据' }}</span>
          <span class="mono muted">{{ selected.findingCode }}</span>
          <span v-if="selected.truncated" class="warning-pill">响应已截断</span>
        </div>
        <div class="selection-actions">
          <button class="btn btn-sm" @click="copyText('request', displayRequestRaw)"><Copy :size="12" />{{ copied === 'request' ? '已复制' : '复制请求' }}</button>
          <button class="btn btn-sm" @click="copyText('response', selectedResponseRaw)"><Copy :size="12" />{{ copied === 'response' ? '已复制' : '复制响应' }}</button>
          <button class="btn btn-sm btn-primary" :disabled="!selected.replayable" :title="selected.replayBlockReason || ''" @click="sendToRepeater"><Send :size="12" />发送到重放器</button>
        </div>
      </div>

      <div v-if="!selected.replayable" class="gate-block"><AlertTriangle :size="14" />该条记录当前不可重放：{{ selected.replayBlockReason || '未通过后端授权与证据门禁' }}</div>

      <div v-if="repeaterMode" class="replay-controls">
        <div class="control-row">
          <label class="check"><input type="checkbox" v-model="authorizationConfirmed" /><span><b>确认仍在书面授权范围内</b><small>目标、路径、方法与当前任务授权一致</small></span></label>
          <label class="check" :class="{ required: mutatingRequest }"><input type="checkbox" v-model="destructiveConfirmed" /><span><b>确认状态变更风险</b><small>{{ mutatingRequest ? '当前方法可能改变目标状态，必须确认' : 'GET/HEAD/OPTIONS 可选确认' }}</small></span></label>
          <label class="compact">超时（秒）<input class="input mono" type="number" min="1" max="30" v-model.number="timeoutSeconds" /></label>
          <label class="compact">最大响应<input class="input mono" type="number" min="1024" max="2097152" step="1024" v-model.number="maxResponseBytes" /></label>
        </div>
        <div class="managed-note">Host、Content-Length、Transfer-Encoding、Connection、Proxy-*、Upgrade、TE、Trailer、Via、Forwarded、Accept-Encoding、Content-Encoding 可保留在 Raw 编辑器中查看，但提交时会自动剔除并由后端 HTTP 客户端安全托管。</div>
        <div class="replay-submit">
          <label>操作理由<input class="input" v-model="justification" placeholder="说明本次重新发包的授权依据与验证目的（至少 8 字）" /></label>
          <button class="btn btn-primary" :disabled="!canReplay" @click="replay"><ShieldCheck :size="13" />{{ replaying ? '正在重放...' : '确认并重新发包' }}</button>
        </div>
      </div>

      <div class="message scope-note">
        <ShieldCheck :size="13" />后端会重新核验问题状态、独立 QA、授权模式、目标范围、重定向与响应上限；前端勾选不能绕过门禁。响应仅按文本展示，不执行 HTML/JavaScript。
      </div>

      <div class="http-panels">
        <section class="http-panel">
          <div class="panel-head">
            <b>Request</b>
            <div class="view-tabs">
              <button :class="{ active: requestView === 'pretty' }" @click="requestView = 'pretty'">Pretty</button>
              <button :class="{ active: requestView === 'raw' }" @click="requestView = 'raw'">Raw</button>
              <button :class="{ active: requestView === 'hex' }" @click="requestView = 'hex'">Hex</button>
            </div>
            <span v-if="repeaterMode" class="modified">{{ requestEditor !== selectedRequestRaw ? 'Modified' : 'Repeater' }}</span>
          </div>
          <textarea v-if="repeaterMode && requestView === 'raw'" class="raw-editor mono" v-model="requestEditor" spellcheck="false"></textarea>
          <pre v-else class="http-code mono">{{ requestDisplay() }}</pre>
        </section>

        <section class="http-panel">
          <div class="panel-head">
            <b>Response</b>
            <div class="view-tabs">
              <button :class="{ active: responseView === 'pretty' }" @click="responseView = 'pretty'">Pretty</button>
              <button :class="{ active: responseView === 'raw' }" @click="responseView = 'raw'">Raw</button>
              <button :class="{ active: responseView === 'hex' }" @click="responseView = 'hex'">Hex</button>
            </div>
            <span class="mono muted">{{ selected.latencyMs == null ? '-' : `${selected.latencyMs} ms` }} · {{ formatSize(selected.sizeBytes) }}</span>
          </div>
          <pre class="http-code mono">{{ responseDisplay() }}</pre>
        </section>
      </div>

      <div v-if="selected.evidencePath" class="evidence-line mono">
        evidence={{ selected.evidencePath }} · sha256={{ selected.evidenceSha256 || '-' }} · outcome={{ selected.outcome || '-' }}
      </div>
    </template>
  </div>
</template>

<style scoped>
.payload-lab{display:flex;flex-direction:column;gap:10px;min-width:0}.lab-toolbar{display:flex;justify-content:space-between;gap:12px;align-items:center;flex-wrap:wrap;padding:11px 13px;border:1px solid var(--border-subtle);border-radius:9px;background:var(--bg-panel)}.toolbar-title{display:flex;align-items:center;gap:9px}.toolbar-title>div{display:flex;flex-direction:column;gap:2px}.toolbar-title strong{font-size:13px;color:var(--text-primary)}.toolbar-title span{font-size:10.8px;color:var(--text-muted)}.count-pill{font:600 11px var(--font-mono);color:var(--accent-cyan);padding:3px 7px;border-radius:5px;background:rgba(14,165,233,.12)}.toolbar-actions{display:flex;gap:8px;align-items:center}.search-box{height:31px;min-width:320px;display:flex;align-items:center;gap:7px;padding:0 9px;border:1px solid var(--border-subtle);border-radius:6px;background:var(--bg-elevated);color:var(--text-muted)}.search-box input{width:100%;border:0;outline:0;background:transparent;color:var(--text-primary);font:11.5px var(--font-mono)}.message{padding:8px 10px;border-radius:7px;border:1px solid var(--border-subtle);font-size:11.5px}.message.err{color:var(--sev-critical);border-color:rgba(239,68,68,.35);background:rgba(239,68,68,.08)}.message.ok{color:var(--accent-emerald);border-color:rgba(16,185,129,.3);background:rgba(16,185,129,.07)}.scope-note{display:flex;align-items:center;gap:6px;color:var(--text-secondary);background:rgba(56,189,248,.05)}.history-wrap{max-height:34vh;min-height:210px;overflow:auto;border:1px solid var(--border-subtle);border-radius:8px;background:#070d17}.history-table{width:100%;border-collapse:collapse;font-size:11px;white-space:nowrap}.history-table th{position:sticky;top:0;z-index:2;padding:8px 9px;text-align:left;color:#7f8ea3;background:#0c1422;border-bottom:1px solid #1c2a3d;font-weight:600}.history-table td{padding:7px 9px;border-bottom:1px solid rgba(51,65,85,.45);color:#cbd5e1;max-width:300px;overflow:hidden;text-overflow:ellipsis}.history-table tbody tr{cursor:pointer}.history-table tbody tr:hover{background:rgba(56,189,248,.06)}.history-table tbody tr.selected{background:rgba(37,99,235,.2);box-shadow:inset 2px 0 #38bdf8}.history-table .host{max-width:190px}.history-table .path{max-width:300px}.history-table .finding{color:#93c5fd;max-width:130px}.history-table .time{max-width:150px}.muted{color:#7f8ea3!important}.method{font-weight:800}.method-get{color:#60a5fa!important}.method-post{color:#34d399!important}.method-delete{color:#f87171!important}.method-other{color:#fbbf24!important}.status-code{display:inline-flex;min-width:34px;justify-content:center;padding:2px 5px;border-radius:4px;font:700 10.5px var(--font-mono)}.status-ok{color:#34d399;background:rgba(16,185,129,.16)}.status-warn{color:#fbbf24;background:rgba(245,158,11,.14)}.status-err{color:#f87171;background:rgba(239,68,68,.15)}.status-empty{color:#94a3b8;background:rgba(100,116,139,.15)}.source-pill,.warning-pill{padding:2px 6px;border-radius:4px;font-size:10px;background:rgba(100,116,139,.15);color:#94a3b8}.source-pill.live{background:rgba(139,92,246,.15);color:#c4b5fd}.warning-pill{background:rgba(245,158,11,.14);color:#fbbf24}.empty{text-align:center!important;padding:35px!important;color:#64748b!important}.selection-bar{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;padding:9px 11px;border:1px solid var(--border-subtle);border-radius:8px;background:var(--bg-panel)}.selection-summary,.selection-actions{display:flex;align-items:center;gap:8px;min-width:0}.selection-summary .url{overflow:hidden;text-overflow:ellipsis;color:var(--accent-cyan);max-width:650px}.gate-block{display:flex;align-items:center;gap:6px;padding:8px 10px;border-radius:7px;border:1px solid rgba(245,158,11,.35);background:rgba(245,158,11,.08);color:#fbbf24;font-size:11.5px}.replay-controls{display:flex;flex-direction:column;gap:9px;padding:10px 12px;border:1px solid rgba(56,189,248,.3);border-radius:8px;background:rgba(14,165,233,.05)}.control-row{display:flex;gap:12px;align-items:center;flex-wrap:wrap}.check{display:flex;align-items:flex-start;gap:7px;padding:7px 9px;border:1px solid var(--border-subtle);border-radius:7px;color:var(--text-primary);font-size:11.5px}.check.required{border-color:rgba(245,158,11,.45)}.check span{display:flex;flex-direction:column}.check small{color:var(--text-muted);font-size:9.8px}.compact{display:flex;align-items:center;gap:6px;font-size:10.5px;color:var(--text-secondary)}.compact .input{width:104px;height:30px}.managed-note{font-size:10.5px;line-height:1.45;color:var(--text-muted)}.replay-submit{display:grid;grid-template-columns:1fr auto;gap:9px;align-items:end}.replay-submit label{display:flex;flex-direction:column;gap:4px;font-size:10.8px;color:var(--text-secondary)}.http-panels{display:grid;grid-template-columns:1fr 1fr;gap:8px;min-height:430px}.http-panel{min-width:0;display:flex;flex-direction:column;border:1px solid var(--border-subtle);border-radius:8px;overflow:hidden;background:#071017}.panel-head{height:39px;display:flex;align-items:center;gap:9px;padding:0 10px;border-bottom:1px solid #1e293b;background:#0c1420;color:#cbd5e1;font-size:11px}.panel-head>b{margin-right:auto}.view-tabs{display:flex;gap:2px}.view-tabs button{border:0;background:transparent;color:#7f8ea3;padding:4px 7px;border-radius:4px;font-size:10.5px;cursor:pointer}.view-tabs button.active{color:#e2e8f0;background:#172338}.modified{color:#60a5fa;font-size:10px}.http-code,.raw-editor{flex:1;min-height:390px;max-height:54vh;margin:0;padding:12px;border:0;outline:0;overflow:auto;white-space:pre-wrap;word-break:break-word;background:#071017;color:#b7c6d8;font-size:11.5px;line-height:1.55;resize:none}.raw-editor{width:100%;box-sizing:border-box;color:#d1fae5}.evidence-line{padding:7px 9px;border:1px solid var(--border-subtle);border-radius:6px;color:var(--text-muted);font-size:10.5px;word-break:break-all}
@media(max-width:1000px){.http-panels{grid-template-columns:1fr}.search-box{min-width:240px}.replay-submit{grid-template-columns:1fr}.selection-summary .url{max-width:420px}}
</style>
