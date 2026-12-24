import axios from 'axios'
import type {
  AgentNode,
  AgentNodeAuditLog,
  AgentNodeTask,
  AgentSpec,
  AgentTaskExecution,
  AssessmentRun,
  AuthUser,
  C2BindingInput,
  C2OperatorGuide,
  C2OperatorResult,
  ComplianceRegion,
  ConnectivityTestResult,
  ControlPlaneActionResult,
  ControlPlaneStatus,
  DashboardOverview,
  GateManifestSummary,
  GateEvaluation,
  GatePolicy,
  GeoPreset,
  HandoffEdgeSpec,
  IntelSourceSpec,
  LedgerCell,
  LedgerStats,
  ModelContinuityCheckpoint,
  LlmModelConfig,
  McpServerConfig,
  ObjectiveStepResult,
  PayloadReplayHistoryItem,
  PayloadReplayRequest,
  ProxyProfile,
  RunListEntry,
  SchemaCatalogItem,
  SecurityFinding,
  SettingsSummary,
  SkillSummary,
  SkillFileEntry,
  SystemMetrics,
  ToolchainProfileSpec,
  UrlAssetRiskItem,
  VerifierExecution,
  VulnClassSpec
} from '@/types'

export const TOKEN_STORAGE_KEY = 'canjian-auth-token'
export const LEGACY_TOKEN_STORAGE_KEY = 'duoagent-auth-token'

if (!localStorage.getItem(TOKEN_STORAGE_KEY)) {
  const legacyToken = localStorage.getItem(LEGACY_TOKEN_STORAGE_KEY)
  if (legacyToken) localStorage.setItem(TOKEN_STORAGE_KEY, legacyToken)
}

export const http = axios.create({
  baseURL: '/api',
  timeout: 120000
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  if (token) {
    config.headers = config.headers || {}
    config.headers['Authorization'] = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (resp) => resp,
  (err) => {
    const status = err?.response?.status
    const reqUrl: string = err?.config?.url || ''
    if (status === 401 && !reqUrl.includes('/auth/login') && !reqUrl.includes('/auth/status')) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      localStorage.removeItem(LEGACY_TOKEN_STORAGE_KEY)
      window.dispatchEvent(new CustomEvent('canjian:unauthorized'))
    }
    return Promise.reject(err)
  }
)

export const api = {
  // Authentication & RBAC Users
  getAuthStatus() {
    return http.get<{ loginRequired: boolean; version: string; osName?: string }>('/auth/status').then((r) => r.data)
  },
  login(username: string, password: string) {
    return http.post<{ token: string; tokenType: string; expiresInSeconds: number; user: AuthUser }>('/auth/login', { username, password }).then((r) => r.data)
  },
  logout() {
    return http.post<{ ok: boolean }>('/auth/logout').then((r) => r.data)
  },
  getCurrentUser() {
    return http.get<AuthUser>('/auth/me').then((r) => r.data)
  },
  changePassword(currentPassword: string, newPassword: string) {
    return http.post<{ ok: boolean; message: string }>('/auth/change-password', { currentPassword, newPassword }).then((r) => r.data)
  },
  listUsers() {
    return http.get<AuthUser[]>('/auth/users').then((r) => r.data)
  },
  createUser(payload: { username: string; password: string; displayName?: string; role?: string }) {
    return http.post<AuthUser>('/auth/users', payload).then((r) => r.data)
  },
  updateUser(id: number, payload: { displayName?: string; role?: string; enabled?: boolean; newPassword?: string; unlock?: boolean }) {
    return http.patch<AuthUser>(`/auth/users/${id}`, payload).then((r) => r.data)
  },
  deleteUser(id: number) {
    return http.delete<{ deleted: boolean; id: number }>(`/auth/users/${id}`).then((r) => r.data)
  },
  // Dashboard
  getDashboardOverview(params?: { runId?: number | null; severity?: string; region?: string; category?: string }) {
    const clean: Record<string, string | number> = {}
    if (params?.runId) clean.runId = params.runId
    if (params?.severity && params.severity !== 'ALL') clean.severity = params.severity
    if (params?.region && params.region !== 'ALL') clean.region = params.region
    if (params?.category && params.category !== 'ALL') clean.category = params.category
    return http.get<DashboardOverview>('/dashboard/overview', { params: clean }).then((r) => r.data)
  },
  getGeoPresets() {
    return http.get<GeoPreset[]>('/dashboard/geo-presets').then((r) => r.data)
  },

  // Runs
  listRuns() {
    return http.get<RunListEntry[]>('/runs').then((r) => r.data)
  },
  getRun(id: number) {
    return http.get<AssessmentRun>(`/runs/${id}`).then((r) => r.data)
  },
  createRun(payload: Record<string, unknown>) {
    return http.post<AssessmentRun>('/runs', payload).then((r) => r.data)
  },
  importWorkspace(payload: { workspaceDir: string; runName?: string; regionKey?: string; targetUrl?: string }) {
    return http.post<AssessmentRun>('/runs/import-workspace', payload).then((r) => r.data)
  },
  advanceRunWave(runId: number) {
    return http.post<{ runId: number; currentPhase: string; status: string; transitioned: string[] }>(`/runs/${runId}/advance`).then((r) => r.data)
  },
  pauseRun(runId: number, reason?: string) {
    return http.post<{ runId: number; status: string; pausedAgents: number[]; reason: string }>(`/runs/${runId}/pause`, { reason }).then((r) => r.data)
  },
  resumeRun(runId: number, resumePausedAgents = true, reason?: string) {
    return http.post<{ runId: number; status: string; resumedAgents: number[] }>(`/runs/${runId}/resume`, { resumePausedAgents, reason }).then((r) => r.data)
  },
  getModelContinuityGuide(runId: number) {
    return http.get<Record<string, any>>(`/runs/${runId}/continuity/guide`).then((r) => r.data)
  },
  getModelContinuityStatus(runId: number) {
    return http.get<{ runId: number; total: number; recoverable: number; counts: Record<string, number>; checkpoints: ModelContinuityCheckpoint[] }>(`/runs/${runId}/continuity/status`).then((r) => r.data)
  },
  getModelContinuityCheckpoint(runId: number, agentId: number) {
    return http.get<ModelContinuityCheckpoint>(`/runs/${runId}/continuity/agents/${agentId}`).then((r) => r.data)
  },
  getModelResumeEnvelope(runId: number, agentId: number) {
    return http.get<Record<string, any>>(`/runs/${runId}/continuity/agents/${agentId}/resume-envelope`).then((r) => r.data)
  },
  verifyModelCheckpoint(runId: number, agentId: number) {
    return http.get<Record<string, any>>(`/runs/${runId}/continuity/agents/${agentId}/verify`).then((r) => r.data)
  },
  reportModelHeartbeat(runId: number, agentId: number, payload: Record<string, unknown>) {
    return http.post<ModelContinuityCheckpoint>(`/runs/${runId}/continuity/agents/${agentId}/heartbeat`, payload).then((r) => r.data)
  },
  reportModelDisconnect(runId: number, agentId: number, payload: Record<string, unknown>) {
    return http.post<ModelContinuityCheckpoint>(`/runs/${runId}/continuity/agents/${agentId}/disconnect`, payload).then((r) => r.data)
  },
  recoverModelCheckpoint(runId: number, agentId: number, payload: Record<string, unknown> = {}) {
    return http.post<{ checkpoint: ModelContinuityCheckpoint; resumeEnvelope: Record<string, any> }>(`/runs/${runId}/continuity/agents/${agentId}/recover`, payload).then((r) => r.data)
  },
  recoverAllModelCheckpoints(runId: number, payload: Record<string, unknown> = {}) {
    return http.post<{ runId: number; resumedAgentIds: number[]; resumedCount: number; skipped: string[] }>(`/runs/${runId}/continuity/recover-all`, payload).then((r) => r.data)
  },
  stopRun(runId: number, reason?: string) {
    return http.post<{ runId: number; status: string; stoppedAgents: number[]; reason: string }>(`/runs/${runId}/stop`, { reason }).then((r) => r.data)
  },
  updateExecutionMode(runId: number, executionMode: 'MANUAL' | 'GUIDED_WAVE' | 'OBJECTIVE_DRIVEN') {
    return http.patch<AssessmentRun>(`/runs/${runId}/execution-mode`, { executionMode }).then((r) => r.data)
  },
  advanceObjectiveStep(runId: number, payload?: { maxBatchSize?: number; autoCompleteRunning?: boolean; focusHint?: string }) {
    return http.post<ObjectiveStepResult>(`/runs/${runId}/objective/next-step`, payload || {}).then((r) => r.data)
  },
  updateObjective(runId: number, payload: { objectiveTitle?: string; objectiveCriteria?: string; objectiveStatus?: string; objectiveProgress?: number; note?: string }) {
    return http.post<AssessmentRun>(`/runs/${runId}/objective/evaluate`, payload).then((r) => r.data)
  },
  updateRunSignals(runId: number, signals: string[]) {
    return http.post<AssessmentRun>(`/runs/${runId}/signals`, { signals }).then((r) => r.data)
  },
  updateRunRuntimeConfig(runId: number, payload: Record<string, unknown>) {
    return http.patch<AssessmentRun>(`/runs/${runId}/runtime-config`, payload).then((r) => r.data)
  },
  getCommanderLog(runId: number) {
    return http.get<{ content: string }>(`/runs/${runId}/commander-log`).then((r) => r.data)
  },
  getWorkspaceFiles(runId: number) {
    return http.get<{ path: string; name: string; size: number }[]>(`/runs/${runId}/workspace-files`).then((r) => r.data)
  },
  getWorkspaceFileContent(runId: number, path: string) {
    return http.get<{ path: string; content: string }>(`/runs/${runId}/workspace-file-content`, { params: { path } }).then((r) => r.data)
  },
  deleteRun(runId: number) {
    return http.delete(`/runs/${runId}`).then((r) => r.data)
  },

  // Agents DAG
  listRunAgents(runId: number, params?: { team?: string; status?: string; onlyActivated?: boolean }) {
    return http.get<AgentTaskExecution[]>(`/runs/${runId}/agents`, { params }).then((r) => r.data)
  },
  getRunAgentGraph(runId: number, onlyActivated = true) {
    return http.get<{ nodes: any[]; edges: any[]; totalAgents: number; visibleAgents: number }>(`/runs/${runId}/agents/graph`, {
      params: { onlyActivated }
    }).then((r) => r.data)
  },
  executeAgentAction(runId: number, agentId: number, payload: Record<string, unknown>) {
    return http.post<AgentTaskExecution>(`/runs/${runId}/agents/${agentId}/action`, payload).then((r) => r.data)
  },
  updateAgentTaskConfig(runId: number, agentId: number, payload: Record<string, unknown>) {
    return http.put<AgentTaskExecution>(`/runs/${runId}/agents/${agentId}/task-config`, payload).then((r) => r.data)
  },
  batchAgentAction(runId: number, payload: Record<string, unknown>) {
    return http.post<{
      runId: number
      action: string
      affectedCount: number
      affectedAgentIds: number[]
      skipped: string[]
      runStatus: string
    }>(`/runs/${runId}/agents/batch-action`, payload).then((r) => r.data)
  },

  // Findings
  listFindings(params?: Record<string, unknown>) {
    return http.get<SecurityFinding[]>('/findings', { params }).then((r) => r.data)
  },
  getUrlSummary(runId?: number | null) {
    return http.get<UrlAssetRiskItem[]>('/findings/url-summary', { params: runId ? { runId } : {} }).then((r) => r.data)
  },
  createFinding(payload: Record<string, unknown>) {
    return http.post<SecurityFinding>('/findings', payload).then((r) => r.data)
  },
  updateFinding(id: number, payload: Record<string, unknown>) {
    return http.patch<SecurityFinding>(`/findings/${id}`, payload).then((r) => r.data)
  },
  reviewFindingQa(id: number, payload: { decision: 'APPROVED' | 'REJECTED'; comment: string }) {
    return http.post<SecurityFinding>(`/findings/${id}/qa-review`, payload).then((r) => r.data)
  },
  deleteFinding(id: number) {
    return http.delete(`/findings/${id}`).then((r) => r.data)
  },
  listPayloadHistory(params?: { runId?: number | null }) {
    const clean = params?.runId ? { runId: params.runId } : {}
    return http.get<PayloadReplayHistoryItem[]>('/payload-lab/history', { params: clean }).then((r) => r.data)
  },
  replayFindingPayload(runId: number, payload: PayloadReplayRequest) {
    return http.post<PayloadReplayHistoryItem>(`/runs/${runId}/payload-lab/replay`, payload).then((r) => r.data)
  },

  // Ledger
  listLedgerCells(runId: number, params?: { status?: string; vulnClass?: string }) {
    return http.get<LedgerCell[]>(`/runs/${runId}/ledger`, { params }).then((r) => r.data)
  },
  getLedgerStats(runId: number) {
    return http.get<LedgerStats>(`/runs/${runId}/ledger/stats`).then((r) => r.data)
  },
  generateLedgerCells(runId: number, payload: Record<string, unknown>) {
    return http.post<LedgerCell[]>(`/runs/${runId}/ledger/generate`, payload).then((r) => r.data)
  },
  updateLedgerCell(runId: number, cellId: string, payload: Record<string, unknown>) {
    return http.patch<LedgerCell>(`/runs/${runId}/ledger/${cellId}`, payload).then((r) => r.data)
  },

  // Verifier
  runVerifier(payload: { runId?: number | null; stage: string; targetHost?: string }) {
    return http.post<VerifierExecution>('/verifier/run', payload).then((r) => r.data)
  },
  getVerifierHistory(runId?: number | null) {
    return http.get<VerifierExecution[]>('/verifier/history', { params: runId ? { runId } : {} }).then((r) => r.data)
  },
  getVerifierScripts() {
    return http.get<string[]>('/verifier/scripts').then((r) => r.data)
  },

  // Skill Registry
  getSkillSummary() {
    return http.get<SkillSummary>('/skill/summary').then((r) => r.data)
  },
  reloadSkill() {
    return http.post<SkillSummary>('/skill/reload').then((r) => r.data)
  },
  getSkillAgents(team?: string) {
    return http.get<AgentSpec[]>('/skill/agents', { params: team ? { team } : {} }).then((r) => r.data)
  },
  getSkillHandoffs(agentId?: number) {
    return http.get<HandoffEdgeSpec[]>('/skill/handoffs', { params: agentId ? { agentId } : {} }).then((r) => r.data)
  },
  getSkillToolchainProfiles() {
    return http.get<ToolchainProfileSpec[]>('/skill/toolchain-profiles').then((r) => r.data)
  },
  getSkillGateManifest() {
    return http.get<GateManifestSummary>('/skill/gate-manifest').then((r) => r.data)
  },
  getSkillSchemas() {
    return http.get<SchemaCatalogItem[]>('/skill/schemas').then((r) => r.data)
  },

  // Control Plane Bridge (v2026.12.3 SQLite WAL + Tool Preflight + Budget Broker + Scope Revision/Replan + Audits)
  getControlPlaneStatus(runId: number) {
    return http.get<ControlPlaneStatus>(`/runs/${runId}/control-plane/status`).then((r) => r.data)
  },
  bootstrapControlPlane(runId: number) {
    return http.post<ControlPlaneStatus>(`/runs/${runId}/control-plane/bootstrap`).then((r) => r.data)
  },
  acceptCommanderControlPlane(runId: number, reviewer?: string) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/commander-accept`, null, {
      params: reviewer ? { reviewer } : {}
    }).then((r) => r.data)
  },
  runControlPlaneToolPreflight(runId: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/tool-preflight`).then((r) => r.data)
  },
  verifyControlPlaneState(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/verify-state`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  reapControlPlaneLeases(runId: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/reap-expired`).then((r) => r.data)
  },
  runControlPlaneReconAudit(runId: number, finalMode = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/recon-audit`, null, {
      params: { finalMode }
    }).then((r) => r.data)
  },
  updateReconCapability(runId: number, payload: { capabilityId: string; status: string; observedCount?: number; reason?: string; finalized?: boolean }) {
    return http.patch<ControlPlaneStatus>(`/runs/${runId}/control-plane/recon-coverage`, payload).then((r) => r.data)
  },
  runControlPlaneInternalAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/internal-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneRollbackAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/rollback-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneSchemaAudit(runId: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/schema-audit`).then((r) => r.data)
  },
  runControlPlanePurpleTeamAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/purple-team-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneSpecialistValidationAudit(runId: number, deliveryGate = false, agentId?: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/specialist-validation-audit`, null, {
      params: { deliveryGate, ...(agentId ? { agentId } : {}) }
    }).then((r) => r.data)
  },
  runControlPlaneSpecialistDomainAudit(runId: number, deliveryGate = false, agentId?: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/specialist-domain-audit`, null, {
      params: { deliveryGate, ...(agentId ? { agentId } : {}) }
    }).then((r) => r.data)
  },
  runControlPlaneE2eVulnAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/e2e-vuln-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneContextFidelityAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/context-fidelity-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneAssessmentChainAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/assessment-chain-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneAdaptiveC2BuildAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/adaptive-c2-build-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneC2OperatorControlAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/c2-operator-control-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  runControlPlaneC2RuntimeReceiptAudit(runId: number, deliveryGate = false) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/c2-runtime-receipt-audit`, null, {
      params: { deliveryGate }
    }).then((r) => r.data)
  },
  getGatePolicy(runId: number) {
    return http.get<GatePolicy>(`/runs/${runId}/control-plane/gate-policy`).then((r) => r.data)
  },
  updateGatePolicy(runId: number, payload: Partial<GatePolicy> | Record<string, unknown>) {
    return http.put<GatePolicy>(`/runs/${runId}/control-plane/gate-policy`, payload).then((r) => r.data)
  },
  evaluateGatePolicy(runId: number) {
    return http.post<GateEvaluation>(`/runs/${runId}/control-plane/gate-policy/evaluate`).then((r) => r.data)
  },
  getC2OperatorGuide(runId: number) {
    return http.get<C2OperatorGuide>(`/runs/${runId}/control-plane/c2/operator-guide`).then((r) => r.data)
  },
  inspectC2Binding(runId: number, binding: C2BindingInput) {
    return http.post<C2OperatorResult>(`/runs/${runId}/control-plane/c2/inspect`, binding).then((r) => r.data)
  },
  enqueueC2Command(runId: number, payload: {
    binding: C2BindingInput
    command: string
    sleepSeconds?: number
    ttlSeconds?: number
    byteAllowance?: number
    operatorToken: string
  }) {
    return http.post<C2OperatorResult>(`/runs/${runId}/control-plane/c2/enqueue`, payload).then((r) => r.data)
  },
  acknowledgeC2Command(runId: number, payload: {
    commandId: string
    operatorId: string
    nonce: string
    status: string
    resultSummary?: string
    callbackDelta?: number
    requestBytes?: number
    responseBytes?: number
    operatorToken: string
  }) {
    return http.post<C2OperatorResult>(`/runs/${runId}/control-plane/c2/ack`, payload).then((r) => r.data)
  },
  c2QueueAction(runId: number, payload: {
    action: 'STATUS' | 'CANCEL' | 'STOP' | 'EXPORT_NEXT'
    sessionId?: string
    commandId?: string
    operatorId?: string
    nonce?: string
    killSwitchId?: string
    operatorToken?: string
  }) {
    return http.post<C2OperatorResult>(`/runs/${runId}/control-plane/c2/queue-action`, payload).then((r) => r.data)
  },
  getAuthorizedShellGuide(runId: number) {
    return http.get<Record<string, any>>(`/runs/${runId}/control-plane/c2/shell/guide`).then((r) => r.data)
  },
  listAuthorizedShellNodes(runId: number) {
    return http.get<AgentNode[]>(`/runs/${runId}/control-plane/c2/shell/nodes`).then((r) => r.data)
  },
  bindAuthorizedShellNode(runId: number, nodeId: string) {
    return http.post<AgentNode>(`/runs/${runId}/control-plane/c2/shell/nodes/${encodeURIComponent(nodeId)}/bind`, {
      authorizationConfirmed: true
    }).then((r) => r.data)
  },
  unbindAuthorizedShellNode(runId: number, nodeId: string) {
    return http.post<AgentNode>(`/runs/${runId}/control-plane/c2/shell/nodes/${encodeURIComponent(nodeId)}/unbind`).then((r) => r.data)
  },
  dispatchAuthorizedShell(runId: number, payload: {
    nodeId: string
    command: string
    shell: 'AUTO' | 'POWERSHELL' | 'CMD' | 'BASH' | 'SH' | string
    cwd?: string
    stdin?: string
    timeoutSeconds?: number
    outputLimitBytes?: number
    justification: string
    authorizationConfirmed: boolean
  }) {
    return http.post<AgentNodeTask>(`/runs/${runId}/control-plane/c2/shell/dispatch`, payload).then((r) => r.data)
  },
  listAuthorizedShellTasks(runId: number) {
    return http.get<AgentNodeTask[]>(`/runs/${runId}/control-plane/c2/shell/tasks`).then((r) => r.data)
  },
  cancelAuthorizedShellTask(runId: number, taskId: string) {
    return http.post<AgentNodeTask>(`/runs/${runId}/control-plane/c2/shell/tasks/${encodeURIComponent(taskId)}/cancel`).then((r) => r.data)
  },
  runControlPlaneCredentialScan(runId: number) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/credential-scan`).then((r) => r.data)
  },
  runControlPlanePurgePlan(runId: number, disposition: 'quarantine' | 'delete' = 'quarantine') {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/purge-plan`, null, {
      params: { disposition }
    }).then((r) => r.data)
  },
  reserveActionBudget(runId: number, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/budget/reserve`, payload).then((r) => r.data)
  },
  commitActionBudget(runId: number, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/budget/commit`, payload).then((r) => r.data)
  },
  releaseActionBudget(runId: number, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/budget/release`, payload).then((r) => r.data)
  },
  submitReplanRequest(runId: number, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/replan`, payload).then((r) => r.data)
  },
  decideReplanRequest(runId: number, requestId: string, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/replan/${encodeURIComponent(requestId)}/decide`, payload).then((r) => r.data)
  },
  proposeScopeAmendment(runId: number, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/amendment`, payload).then((r) => r.data)
  },
  decideScopeAmendment(runId: number, requestId: string, payload: Record<string, unknown>) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/amendment/${encodeURIComponent(requestId)}/decide`, payload).then((r) => r.data)
  },
  applyScopeAmendment(runId: number, requestId: string) {
    return http.post<ControlPlaneActionResult>(`/runs/${runId}/control-plane/amendment/${encodeURIComponent(requestId)}/apply`).then((r) => r.data)
  },
  getSkillVulnClasses(side?: string) {
    return http.get<VulnClassSpec[]>('/skill/vuln-classes', { params: side ? { side } : {} }).then((r) => r.data)
  },
  getSkillIntelSources(tier?: string) {
    return http.get<IntelSourceSpec[]>('/skill/intel-sources', { params: tier ? { tier } : {} }).then((r) => r.data)
  },
  getSkillFiles(category?: string) {
    return http.get<SkillFileEntry[]>('/skill/files', {
      params: category ? { category } : {}
    }).then((r) => r.data)
  },
  getSkillFileContent(path: string) {
    return http.get<{ path: string; content: string }>('/skill/file-content', { params: { path } }).then((r) => r.data)
  },
  saveSkillFile(path: string, content: string) {
    return http.put<SkillFileEntry>('/skill/files/content', { path, content }).then((r) => r.data)
  },
  createSkillFile(slug: string, title: string, content: string) {
    return http.post<SkillFileEntry>('/skill/files/custom', { slug, title, content }).then((r) => r.data)
  },
  deleteSkillFile(path: string) {
    return http.delete('/skill/files/content', { params: { path } }).then((r) => r.data)
  },
  getComplianceRegions() {
    return http.get<ComplianceRegion[]>('/skill/compliance-regions').then((r) => r.data)
  },
  createComplianceRegion(region: Omit<ComplianceRegion, 'source'>) {
    return http.post<ComplianceRegion>('/skill/compliance-regions', region).then((r) => r.data)
  },
  saveComplianceRegion(code: string, region: Omit<ComplianceRegion, 'source'>) {
    return http.put<ComplianceRegion>(`/skill/compliance-regions/${encodeURIComponent(code)}`, region).then((r) => r.data)
  },
  deleteComplianceRegion(code: string) {
    return http.delete(`/skill/compliance-regions/${encodeURIComponent(code)}`).then((r) => r.data)
  },

  // Settings: AI Models & Proxy IP Pool
  getSettingsSummary() {
    return http.get<SettingsSummary>('/settings/summary').then((r) => r.data)
  },
  listModels() {
    return http.get<LlmModelConfig[]>('/settings/models').then((r) => r.data)
  },
  createModel(payload: Record<string, unknown>) {
    return http.post<LlmModelConfig>('/settings/models', payload).then((r) => r.data)
  },
  updateModel(id: number, payload: Record<string, unknown>) {
    return http.put<LlmModelConfig>(`/settings/models/${id}`, payload).then((r) => r.data)
  },
  setDefaultModel(id: number) {
    return http.post<LlmModelConfig>(`/settings/models/${id}/set-default`).then((r) => r.data)
  },
  deleteModel(id: number) {
    return http.delete(`/settings/models/${id}`).then((r) => r.data)
  },
  testModel(id: number, proxyProfileId?: number | null) {
    return http.post<ConnectivityTestResult>(`/settings/models/${id}/test`, null, {
      params: proxyProfileId ? { proxyProfileId } : {}
    }).then((r) => r.data)
  },
  testModelDraft(payload: Record<string, unknown>) {
    return http.post<ConnectivityTestResult>('/settings/models/test-draft', payload).then((r) => r.data)
  },

  listProxies() {
    return http.get<ProxyProfile[]>('/settings/proxies').then((r) => r.data)
  },
  createProxy(payload: Record<string, unknown>) {
    return http.post<ProxyProfile>('/settings/proxies', payload).then((r) => r.data)
  },
  updateProxy(id: number, payload: Record<string, unknown>) {
    return http.put<ProxyProfile>(`/settings/proxies/${id}`, payload).then((r) => r.data)
  },
  setDefaultProxy(id: number) {
    return http.post<ProxyProfile>(`/settings/proxies/${id}/set-default`).then((r) => r.data)
  },
  deleteProxy(id: number) {
    return http.delete(`/settings/proxies/${id}`).then((r) => r.data)
  },
  testProxy(id: number) {
    return http.post<ConnectivityTestResult>(`/settings/proxies/${id}/test`).then((r) => r.data)
  },
  testProxyDraft(payload: { protocol?: string; host: string; port: number }) {
    return http.post<ConnectivityTestResult>('/settings/proxies/test-draft', payload).then((r) => r.data)
  },

  // MCP Tool Servers
  listMcpServers() {
    return http.get<McpServerConfig[]>('/settings/mcp').then((r) => r.data)
  },
  createMcpServer(payload: Record<string, unknown>) {
    return http.post<McpServerConfig>('/settings/mcp', payload).then((r) => r.data)
  },
  updateMcpServer(id: number, payload: Record<string, unknown>) {
    return http.put<McpServerConfig>(`/settings/mcp/${id}`, payload).then((r) => r.data)
  },
  deleteMcpServer(id: number) {
    return http.delete(`/settings/mcp/${id}`).then((r) => r.data)
  },
  testMcpServer(id: number) {
    return http.post<ConnectivityTestResult>(`/settings/mcp/${id}/test`).then((r) => r.data)
  },

  // Hardened Remote Client Agent Nodes (Admin only)
  listAgentNodes() {
    return http.get<AgentNode[]>('/agent-nodes/admin/nodes').then((r) => r.data)
  },
  registerAgentNode(payload: { nodeId?: string; name: string; osType: string }) {
    return http.post<{ node: AgentNode; nodeSecret: string }>('/agent-nodes/admin/nodes', payload).then((r) => r.data)
  },
  quarantineAgentNode(nodeId: string, reason?: string) {
    return http.post<AgentNode>(`/agent-nodes/admin/nodes/${encodeURIComponent(nodeId)}/quarantine`, { reason }).then((r) => r.data)
  },
  activateAgentNode(nodeId: string, reason?: string) {
    return http.post<AgentNode>(`/agent-nodes/admin/nodes/${encodeURIComponent(nodeId)}/activate`, { reason }).then((r) => r.data)
  },
  rotateAgentNodeSecret(nodeId: string) {
    return http.post<{ node: AgentNode; nodeSecret: string }>(`/agent-nodes/admin/nodes/${encodeURIComponent(nodeId)}/rotate-secret`).then((r) => r.data)
  },
  deleteAgentNode(nodeId: string) {
    return http.delete(`/agent-nodes/admin/nodes/${encodeURIComponent(nodeId)}`).then((r) => r.data)
  },
  dispatchAgentNodeTask(nodeId: string, payload: { actionType: string; runId?: number | null; paramsJson?: string }) {
    return http.post<AgentNodeTask>(`/agent-nodes/admin/nodes/${encodeURIComponent(nodeId)}/tasks`, payload).then((r) => r.data)
  },
  listAgentNodeTasks() {
    return http.get<AgentNodeTask[]>('/agent-nodes/admin/tasks').then((r) => r.data)
  },
  listAgentNodeAuditLogs() {
    return http.get<AgentNodeAuditLog[]>('/agent-nodes/admin/audit-logs').then((r) => r.data)
  },

  // System Host & Runtime Metrics
  getSystemMetrics() {
    return http.get<SystemMetrics>('/system/metrics').then((r) => r.data)
  }
}
