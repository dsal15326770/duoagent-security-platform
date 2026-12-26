export interface GeoPreset {
  key: string
  label: string
  countryCode: string
  countryName: string
  worldMapName: string
  province: string
  chinaMapName: string
  city: string
  regionName: string
  latitude: number
  longitude: number
  defaultJurisdiction: string
}

export interface AssessmentRun {
  id: number
  runCode: string
  name: string
  targetUrl: string
  targetHost: string
  targetIp: string
  countryCode: string
  countryName: string
  province: string
  city: string
  regionName: string
  latitude: number
  longitude: number
  complianceJurisdiction: string
  ciiTarget: boolean
  authorizationRef: string
  authorizedScope: string
  currentPhase: string
  status: string
  engagementMode?: 'BLACK_BOX' | 'GRAY_BOX' | 'WHITE_BOX' | 'PURPLE_TEAM' | 'CONFIG_REVIEW' | 'RETEST' | 'AUTHORIZED_RED_TEAM' | string
  executionMode?: 'MANUAL' | 'GUIDED_WAVE' | 'OBJECTIVE_DRIVEN' | string
  objectiveTitle?: string | null
  objectiveCriteria?: string | null
  objectiveStatus?: 'NOT_SET' | 'IN_PROGRESS' | 'ACHIEVED' | 'PAUSED' | 'STOPPED' | string | null
  objectiveProgress?: number | null
  objectivePlanJson?: string | null
  environmentReproductionRequired?: boolean
  environmentReverseAgentIdsJson?: string | null
  stopReason?: string | null
  pausedAt?: string | null
  stoppedAt?: string | null
  workspacePath: string
  activeSignalsJson: string
  notes: string
  modelConfigId?: number | null
  modelDisplayName?: string | null
  fallbackModelIdsJson?: string | null
  fallbackModelSummary?: string | null
  proxyEnabled?: boolean
  proxyProfileId?: number | null
  proxyMode?: 'DIRECT' | 'PROFILE' | 'CUSTOM' | string
  proxySummary?: string | null
  proxyProtocol?: string | null
  proxyHost?: string | null
  proxyPort?: number | null
  proxyUsername?: string | null
  proxyBypassHosts?: string | null
  mcpServerIdsJson?: string | null
  mcpSummary?: string | null
  ownerUserId?: number | null
  ownerUsername?: string | null
  sampleData: boolean
  startedAt: string
  completedAt?: string
  createdAt: string
  updatedAt: string
}

export interface ObjectivePlanRound {
  round: number
  ts: string
  stageName: string
  action: string
  reason: string
  recommendedAgentIds?: number[]
  dispatchedAgentIds?: number[]
  completedAgentIds?: number[]
  skippedSafetyLockedIds?: number[]
  progress: number
  objectiveStatus: string
  findingsCount?: number
}

export interface ObjectiveStepResult {
  runId: number
  status?: string
  currentPhase?: string
  objectiveTitle?: string
  objectiveStatus: string
  objectiveProgress: number
  stageName?: string
  action: string
  reason: string
  completedAgentIds: number[]
  dispatchedAgentIds: number[]
  skippedSafetyLockedIds: number[]
  findingsCount?: number
  planHistory?: ObjectivePlanRound[]
}

export interface RunListEntry {
  run: AssessmentRun
  findingCount: number
  criticalCount: number
  highCount: number
  mediumCount: number
  lowCount: number
  urlCount: number
  ledgerCount: number
  activatedAgents: number
  completedAgents: number
  runningAgents: number
  pausedAgents?: number
  stoppedAgents?: number
  customTaskAgents?: number
}

export interface SecurityFinding {
  id: number
  runId: number
  runCode: string
  runName: string
  findingCode: string
  category: 'VULN' | 'ZDAY' | 'CHAIN' | string
  title: string
  severity: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW' | 'INFO' | string
  cvssScore: number
  vulnClassId: string
  vulnClassName?: string
  cweId?: string
  targetUrl: string
  endpoint: string
  httpMethod: string
  paramName?: string
  paramType?: string
  countryCode: string
  countryName: string
  province: string
  city: string
  regionName: string
  latitude: number
  longitude: number
  targetIp?: string
  agentId?: number
  agentCode?: string
  agentTeam?: string
  status: string
  qaStatus: string
  qaReviewerUserId?: number | null
  qaReviewerUsername?: string | null
  qaReviewedRunOwnerUserId?: number | null
  qaReviewedAt?: string | null
  qaReviewComment?: string | null
  evidencePaths?: string
  description?: string
  impact?: string
  remediation?: string
  verificationPayload?: string | null
  reproductionSteps?: string | null
  requestSnapshot?: string | null
  responseSnapshot?: string | null
  reproductionCurl?: string | null
  reproductionPrerequisites?: string | null
  expectedResult?: string | null
  observedResult?: string | null
  cleanupSteps?: string | null
  reproductionQualityScore?: number | null
  reproductionQualityStatus?: 'COMPLETE' | 'INCOMPLETE' | string | null
  reproductionQualityIssues?: string | null
  reproductionEvidencePath?: string | null
  reproductionEvidenceSha256?: string | null
  verificationStatus?: 'VERIFIED' | 'RECORDED' | 'NEEDS_DETAIL' | string | null
  detectedAt: string
  updatedAt: string
}

export interface PayloadHeader {
  name: string
  value: string
}

export interface PayloadReplayHistoryItem {
  id: string
  sourceType: 'FINDING_EVIDENCE' | 'LIVE_REPLAY' | string
  runId: number
  findingId: number
  findingCode: string
  title: string
  method: string
  url: string
  host: string
  path: string
  statusCode?: number | null
  mediaType?: string | null
  sizeBytes?: number | null
  latencyMs?: number | null
  capturedAt?: string | null
  requestRaw: string
  responseRaw?: string | null
  requestHeaders?: PayloadHeader[] | null
  requestBody?: string | null
  replayable: boolean
  replayBlockReason?: string | null
  outcome?: string | null
  truncated?: boolean
  evidencePath?: string | null
  evidenceSha256?: string | null
}

export interface PayloadReplayRequest {
  findingId: number
  method: string
  url: string
  headers: PayloadHeader[]
  body: string
  timeoutSeconds: number
  maxResponseBytes: number
  authorizationConfirmed: boolean
  destructiveConfirmed: boolean
  justification: string
}

export interface AgentTaskExecution {
  id: number
  runId: number
  agentId: number
  agentCode: string
  team: string
  role: string
  phase: string
  weight: string
  conditionalAgent: boolean
  activated: boolean
  safetyLocked: boolean
  triggerRule?: string
  envConstraint?: string
  legalRisk?: string
  dependsOnJson: string
  inputFilesJson: string
  outputFile?: string
  status: string
  findingsCount: number
  ledgerCellsClosed: number
  attemptCount: number
  durationSeconds: number
  rejectReason?: string
  executionNotes?: string
  customTaskPrompt?: string | null
  customTargetScope?: string | null
  assignedModelConfigId?: number | null
  assignedModelName?: string | null
  priority?: 'HIGH' | 'NORMAL' | 'LOW' | string
  bypassDependencies?: boolean
  executionTraceJson?: string | null
  pausedAt?: string | null
  stoppedAt?: string | null
  startedAt?: string
  finishedAt?: string
  updatedAt: string
}

export interface AgentTraceEntry {
  ts: string
  action: string
  actor: string
  status: string
  message: string
  targetScope?: string
}

export type ModelContinuityState =
  | 'CHECKPOINTED'
  | 'IN_FLIGHT'
  | 'WAITING_RETRY'
  | 'RESUMING'
  | 'PAUSED'
  | 'STOPPED'
  | 'COMPLETED'
  | 'NEEDS_OPERATOR'

export interface ModelContinuityCheckpoint {
  id?: number
  rowVersion?: number | null
  runId: number
  agentId: number
  agentCode: string
  state: ModelContinuityState | string
  checkpointVersion: number
  invocationId?: string | null
  resumeToken?: string | null
  activeModelConfigId?: number | null
  activeModelName?: string | null
  modelChainJson?: string | null
  modelCursor: number
  retryCount: number
  maxRetries: number
  resumeCount: number
  automaticRecovery: boolean
  nextRetryAt?: string | null
  lastHeartbeatAt?: string | null
  disconnectedAt?: string | null
  lastResumedAt?: string | null
  lastErrorType?: string | null
  lastErrorMessage?: string | null
  providerResponseId?: string | null
  lastSafeStep?: string | null
  completedStepsJson?: string | null
  pendingStepsJson?: string | null
  partialOutput?: string | null
  contextJson?: string | null
  lastAcceptedSequence?: number | null
  lastPayloadSha256?: string | null
  resumeAcknowledgedAt?: string | null
  contextSummary?: string | null
  conversationJournalJson?: string | null
  toolCallJournalJson?: string | null
  artifactManifestJson?: string | null
  checkpointPath?: string | null
  checkpointSha256?: string | null
  lastActor?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

export interface LedgerCell {
  id: number
  runId: number
  cellId: string
  endpoint: string
  vulnClass: string
  paramType: string
  scope: string
  status: string
  encodingsRequired: number
  encodingsTested: number
  result?: string | null
  evidencePath?: string | null
  agentRef?: string | null
  note?: string | null
  updatedAt: string
}

export interface LedgerStats {
  totalCells: number
  openCount: number
  closedCount: number
  skipDestructiveCount: number
  skipNoToolCount: number
  naCount: number
  confirmedCount: number
  noResultCount: number
  closureRate: number
  byVulnClass: Record<string, number>
}

export interface VerifierExecution {
  id: number
  runId?: number | null
  stage: string
  overallPass: boolean
  totalSteps: number
  passedSteps: number
  exitCode: number
  durationMs: number
  resultsJson: string
  stdoutLog: string
  executedAt: string
}

export interface KpiSummary {
  totalRuns: number
  activeRuns: number
  totalFindings: number
  criticalCount: number
  highCount: number
  mediumCount: number
  lowCount: number
  infoCount: number
  zdayCount: number
  chainCount: number
  affectedUrlCount: number
  affectedRegionCount: number
  avgCvss: number
  ledgerClosureRate: number
  totalLedgerCells: number
  closedLedgerCells: number
  verifierPassRate: number
  activeAgentsCount: number
}

export interface RunMetricItem {
  runId: number
  runCode: string
  runName: string
  targetUrl: string
  regionName: string
  countryCode: string
  province: string
  city: string
  currentPhase: string
  status: string
  startedAt: string
  totalFindings: number
  criticalCount: number
  highCount: number
  mediumCount: number
  lowCount: number
  infoCount: number
  zdayCount: number
  chainCount: number
  affectedUrls: number
}

export interface SeverityCountItem {
  severity: string
  label: string
  count: number
  percentage: number
}

export interface RegionDistributionItem {
  name: string
  province: string
  countryCode: string
  countryName: string
  totalCount: number
  criticalCount: number
  highCount: number
  mediumCount: number
  lowCount: number
  infoCount: number
  urlCount: number
  latitude: number
  longitude: number
}

export interface GeoPointItem {
  name: string
  city: string
  province: string
  countryCode: string
  countryName: string
  longitude: number
  latitude: number
  totalCount: number
  criticalCount: number
  highCount: number
  highestSeverity: string
  sampleUrls: string[]
}

export interface UrlAssetRiskItem {
  targetUrl: string
  host: string
  regionName: string
  province: string
  city: string
  countryCode: string
  targetIp: string
  totalCount: number
  criticalCount: number
  highCount: number
  mediumCount: number
  lowCount: number
  infoCount: number
  highestSeverity: string
  maxCvss: number
  vulnClasses: string[]
  runNames: string[]
}

export interface VulnClassCountItem {
  vulnClassId: string
  vulnClassName: string
  count: number
  criticalHighCount: number
}

export interface TeamOutputItem {
  team: string
  teamLabel: string
  totalAgents: number
  activeAgents: number
  completedAgents: number
  findingsCount: number
}

export interface DashboardOverview {
  kpi: KpiSummary
  perRunTrend: RunMetricItem[]
  severityDistribution: SeverityCountItem[]
  categoryDistribution: { category: string; count: number }[]
  chinaRegionDistribution: RegionDistributionItem[]
  globalRegionDistribution: RegionDistributionItem[]
  geoPoints: GeoPointItem[]
  topAffectedUrls: UrlAssetRiskItem[]
  topVulnClasses: VulnClassCountItem[]
  agentTeamOutputs: TeamOutputItem[]
  recentFindings: SecurityFinding[]
  generatedAt: string
}

export interface SkillSummary {
  skillRoot: string
  skillAvailable: boolean
  schemaVersion: string
  orchestrationContractVersion?: string
  totalAgents: number
  baselineAgents: number
  conditionalAgents: number
  footholdProducerCount?: number
  mutationAgentCount?: number
  totalHandoffEdges?: number
  peakParallel: number
  totalTeams: number
  totalVulnClasses: number
  baselineVulnClasses: number
  paramTypesTotal: number
  encodingsTotal: number
  totalIntelSources: number
  totalVerifierScripts: number
  totalManifestGates?: number
  totalToolchainProfiles?: number
  totalSchemas?: number
  totalTemplates?: number
  totalDocsFiles: number
  totalReferenceFiles: number
  phaseOrder?: string[]
  phases: { phase: string; description: string; agents: string[] }[]
  teams: Record<string, number[]>
}

export interface ArtifactProduceSpec {
  type: string
  path: string
}

export interface HandoffEdgeSpec {
  fromAgentId: number
  fromAgentCode: string
  toAgentId: number
  edgeType: string
  artifacts: string[]
  acceptance: string
}

export interface AgentSpec {
  id: number
  code: string
  team: string
  role: string
  output: string
  dependsOnRaw: string
  dependsOnIds: number[]
  dependencyMode?: string
  optionalContextFrom?: number[]
  trigger: string
  isConditional: boolean
  weight: string
  actionClass?: string
  riskLevel?: string
  mutationCapable?: boolean
  cleanupRequired?: boolean
  footholdCandidateProducer?: boolean
  toolchainProfile?: string
  requiresToolManifest?: boolean
  timeoutSeconds?: number
  references: string[]
  activationSignals: string[]
  requiresAuthorization: string[]
  produces?: ArtifactProduceSpec[]
  consumes?: string[]
  handoffTo?: HandoffEdgeSpec[]
  safetyConstraint?: string | null
  envConstraint?: string | null
  legalRisk?: string | null
  phase: string
  riskScore: number
}

export interface ToolchainProfileSpec {
  id: string
  requiredCapabilities: string[]
  candidateTools: string[]
  selectionPolicy: string
  fallbackPolicy: string
  agentIds: number[]
}

export interface GateManifestItem {
  id: string
  description: string
  script: string
  builder: string
  stages: string[]
  parityRequired: boolean
  conditionalSpecialist: boolean
  applicabilityType: string
  triggerAgentIds: number[]
  triggerPaths: string[]
}

export interface GateManifestSummary {
  schemaVersion: string
  description: string
  sourceStages: string[]
  deliveryStage: string
  totalGates: number
  parityRequiredCount: number
  conditionalSpecialistCount: number
  gates: GateManifestItem[]
}

export interface SchemaCatalogItem {
  fileName: string
  relativePath: string
  title: string
  requiredFields: string[]
  propertyCount: number
  sizeBytes: number
}

export interface ControlPlaneStatus {
  runId: number
  runCode: string
  workspacePath: string
  scope: {
    exists: boolean
    path?: string
    sha256?: string
    engagementId?: string
    scopeRevision?: number
    parentScopeSha256?: string | null
    engagementMode?: string
    validFrom?: string
    validUntil?: string
    targetCount?: number
    targets?: {
      target_id: string
      selector: string
      kind: string
      scope_status?: string
      allowed_actions?: string[]
      allowed_protocols?: string[]
      allowed_ports?: number[]
    }[]
    maxParallel?: number
    httpRps?: number
    dnsQps?: number
    tcpPerMin?: number
    stopOnErrorRate?: number
    specialistBudget?: Record<string, number>
    secretStorage?: string
    windowValid?: boolean
    error?: string
  }
  toolchain: {
    planExists: boolean
    manifestExists: boolean
    planSha256?: string
    plannedToolCount?: number
    ready: boolean
    generatedAt?: string
    platform?: string
    manifestPlanSha256?: string
    planHashMatched: boolean
    tools: any[]
    readyCapabilities?: string[]
    readyProfileCount?: number
    totalProfileCount?: number
    profileReadiness?: {
      id: string
      ready: boolean
      coveredCount: number
      requiredCount: number
      coveredCapabilities: string[]
      missingCapabilities: string[]
      agentCount: number
    }[]
  }
  orchestratorDb: {
    exists: boolean
    exitCode?: number
    status?: {
      engagement_id: string
      state: string
      activation_finalized: boolean
      expired_leases: number
      counts: Record<string, number>
      cleanup: Record<string, number>
      ready: { agent_id: number; code: string; phase: string; attempt: number }[]
    }
    scopeRevisions?: {
      revision: number
      scope_path: string
      scope_sha256: string
      parent_scope_sha256?: string | null
      change_request_id?: string | null
      approved_by: string
      applied_at: string
    }[]
    scopeAmendments?: {
      request_id: string
      change_type: string
      state: string
      proposed_by: string
      proposed_at: string
      proposed_scope_path: string
      parent_scope_sha256: string
      proposed_scope_sha256: string
      decided_by?: string | null
      decided_at?: string | null
      decision_reason?: string | null
      applied_at?: string | null
    }[]
    replanRequests?: {
      request_id: string
      source_work_item_id: string
      source_attempt: number
      discovery_type: string
      state: string
      scope_amendment_request_id?: string | null
      created_at: string
      decided_by?: string | null
      decided_at?: string | null
      decision_reason?: string | null
    }[]
    authorizations?: any[]
    artifactsCount?: number
    handoffsCount?: number
    eventsCount?: number
    recentEvents?: {
      seq: number
      work_item_id?: string | null
      event_type: string
      prev_hash: string
      event_hash: string
      ts: string
      payload_json: string
    }[]
    startedWorkItems?: {
      id: string
      agent_id: number
      code: string
      phase: string
      state: string
      attempt: number
      cleanup_state: string
    }[]
    error?: string
  }
  actionBudget?: {
    exists: boolean
    reservedCount: number
    committedCount: number
    releasedCount: number
    errorCount: number
    reservations: {
      reservation_id: string
      target_id: string
      action_class: string
      protocol: string
      port: number
      state: string
      outcome?: string | null
      reserved_at?: string
      expires_at?: string
      finished_at?: string | null
      reserved_cost?: { dns_queries: number; http_requests: number; tcp_connections: number; auth_failures: number }
      actual_cost?: { dns_queries: number; http_requests: number; tcp_connections: number; auth_failures: number } | null
    }[]
    error?: string
  }
  reconTruthLayer: {
    presentCount: number
    totalRequired: number
    finalized: boolean
    scopeHashMatched?: boolean
    files: { name: string; exists: boolean }[]
    capabilities: { capability_id?: string; capability: string; status: string; observed_count: number; reason?: string }[]
  }
  internalTruthLayer?: {
    newPresentCount: number
    newTotal: number
    newArtifacts: { name: string; exists: boolean }[]
    upstreamPresentCount: number
    upstreamTotal: number
    upstreamArtifacts: { name: string; exists: boolean }[]
  }
  specialistTruthLayer?: {
    validationPresentCount: number
    validationTotal: number
    validationArtifacts: { name: string; exists: boolean }[]
    domainPresentCount: number
    domainTotal: number
    domainArtifacts: { name: string; exists: boolean }[]
  }
  e2eTruthLayer?: {
    e2ePresentCount: number
    e2eTotal: number
    e2eArtifacts: { name: string; exists: boolean }[]
    c2PresentCount: number
    c2Total: number
    c2Artifacts: { name: string; exists: boolean }[]
  }
  governance: {
    evidenceManifestExists: boolean
    cleanupManifestExists: boolean
    activationDecisionsExists: boolean
    ledgerExists: boolean
    reportIndexExists?: boolean
    purgePlanExists: boolean
    purgePlanSha256?: string
    findingIndexCount: number
    qaDecisionCount?: number
    mutationCapableTotal?: number
    footholdProducerTotal?: number
  }
}

export interface ControlPlaneActionResult {
  action: string
  exitCode: number
  pass: boolean
  durationMs: number
  stdout: string
  parsed?: Record<string, any>
}

export interface GatePolicy {
  schemaVersion: string
  runId: number
  runCode: string
  engagementMode: string
  strategy: 'STRICT' | 'BALANCED' | 'CUSTOM' | string
  rules: {
    authorizationScopeRequired: boolean
    reproductionPacketRequired: boolean
    noRunningAgentsRequired: boolean
    objectiveAchievementRequiresPass: boolean
    completedAgentEvidenceRequired: boolean
    independentQaRequired: boolean
    deliveryVerifierRequired: boolean
    c2InteractiveEnabled: boolean
    c2ApprovalRequired: boolean
    shellInteractiveEnabled: boolean
    shellAuthorizationRequired: boolean
  }
  allowedC2Commands: string[]
  c2CallbackLimit: number
  c2ByteLimit: number
  shellMaxTimeoutSeconds: number
  shellMaxOutputBytes: number
  protectedRules: string[]
  updatedAt: string
  updatedBy: string
  sha256: string
  path: string
}

export interface GateEvaluation {
  runId: number
  runCode: string
  strategy: string
  evaluatedAt: string
  overallPass: boolean
  blockingGateIds: string[]
  gates: { id: string; required: boolean; pass: boolean; protected: boolean; reason: string }[]
}

export interface C2BindingInput {
  sessionPath: string
  sessionId: string
  planPath: string
  planId: string
  attestationPath: string
  buildId: string
  operatorId: string
}

export interface C2OperatorGuide {
  runId: number
  engagementMode: string
  enabled: boolean
  safetyModel: Record<string, unknown>
  steps: { step: number; title: string; detail: string }[]
  artifactPresence: Record<string, boolean>
  examplePowerShell: string[]
  operatorTool: string
  workspacePath: string
  queueStatus?: Record<string, any>
}

export interface C2OperatorResult {
  ok: boolean
  action: string
  exitCode?: number
  command_id?: string
  commandId?: string
  sequence?: number
  nonce?: string
  expires_at?: string
  status?: string
  executionPerformed: boolean
  networkListenerStarted: boolean
  [key: string]: any
}

export interface VulnClassSpec {
  id: string
  name: string
  side: string
  variantsCount: number
  ownerAgent: number
  refFile: string
  cwe: string[]
  extraTag?: string | null
}

export interface IntelSourceSpec {
  id: string
  name: string
  url: string
  web: string
  apiType: string
  tier: string
  authRequired: boolean
  country: string
  categories: string[]
}

export interface ComplianceRegion {
  code: string
  name: string
  laws: string
  keyRules: string
  disclosurePath: string
  crossBorderRestricted: boolean
    source: 'UPSTREAM' | 'OVERRIDE' | 'CUSTOM'
}

export interface SkillFileEntry {
  relativePath: string
  name: string
  category: string
  sizeBytes: number
  source: 'UPSTREAM' | 'OVERRIDE' | 'CUSTOM'
  editable: boolean
}

export interface LlmModelConfig {
  id: number
  name: string
  provider: string
  baseUrl: string
  modelId: string
  hasApiKey: boolean
  apiKeyMasked: string
  temperature: number
  maxTokens: number
  timeoutSeconds: number
  roleBinding: string
  enabled: boolean
  defaultConfig: boolean
  lastTestStatus: 'UNTESTED' | 'SUCCESS' | 'FAILED' | string
  lastTestMessage?: string | null
  lastLatencyMs?: number | null
  lastTestedAt?: string | null
  notes?: string | null
  createdAt: string
  updatedAt: string
}

export interface ProxyProfile {
  id: number
  name: string
  protocol: 'HTTP' | 'HTTPS' | 'SOCKS5' | string
  host: string
  port: number
  username?: string | null
  hasPassword: boolean
  exitRegion?: string | null
  bypassHosts?: string | null
  enabled: boolean
  defaultConfig: boolean
  lastCheckStatus: 'UNTESTED' | 'REACHABLE' | 'UNREACHABLE' | string
  lastCheckMessage?: string | null
  lastLatencyMs?: number | null
  lastCheckedAt?: string | null
  notes?: string | null
  createdAt: string
  updatedAt: string
}

export interface ConnectivityTestResult {
  success: boolean
  status: string
  httpStatus?: number | null
  latencyMs: number
  message: string
  endpointTested: string
  testedAt: string
}

export interface SettingsSummary {
  totalModels: number
  enabledModels: number
  configuredKeyModels: number
  defaultModelId?: number | null
  defaultModelName: string
  totalProxies: number
  enabledProxies: number
  defaultProxyId?: number | null
  defaultProxyLabel: string
  totalMcpServers?: number
  enabledMcpServers?: number
}

export interface AuthUser {
  id: number
  username: string
  displayName: string
  role: 'ADMIN' | 'USER' | string
  enabled?: boolean
  failedLoginAttempts?: number
  lockedUntil?: string | null
  lastLoginAt?: string | null
  createdAt?: string
}

export interface McpServerConfig {
  id: number
  name: string
  code: string
  transportType: 'STDIO' | 'SSE' | 'STREAMABLE_HTTP' | string
  endpointOrCommand: string
  argsJson: string
  envKeysJson: string
  authHeaderName: string
  hasAuthToken: boolean
  authTokenMasked: string
  capabilitiesJson: string
  boundAgentIdsJson: string
  timeoutSeconds: number
  enabled: boolean
  lastTestStatus: 'UNTESTED' | 'SUCCESS' | 'FAILED' | string
  lastTestMessage?: string | null
  lastLatencyMs?: number | null
  lastTestedAt?: string | null
  notes?: string | null
  createdAt: string
  updatedAt: string
}

export interface AgentNode {
  id: number
  nodeId: string
  name: string
  osType: string
  osVersion?: string | null
  hostname?: string | null
  status: 'ACTIVE' | 'QUARANTINED' | 'REVOKED' | string
  allowedActionsJson: string
  installedToolsJson: string
  lastClientIp?: string | null
  lastHeartbeatAt?: string | null
  lastHeartbeatLatencyMs?: number | null
  totalTasksExecuted: number
  anomalyCount: number
  lastAnomalyReason?: string | null
  authorizedRunId?: number | null
  shellBoundBy?: string | null
  shellBoundAt?: string | null
  createdAt: string
  updatedAt: string
}

export interface AgentNodeTask {
  id: number
  taskId: string
  nodeId: string
  runId?: number | null
  actionType: string
  paramsJson: string
  status: 'PENDING' | 'DISPATCHED' | 'COMPLETED' | 'FAILED' | 'REJECTED' | 'CANCELLED' | string
  resultSummary?: string | null
  resultJson?: string | null
  evidencePath?: string | null
  evidenceSha256?: string | null
  commandSha256?: string | null
  durationMs?: number | null
  createdAt: string
  dispatchedAt?: string | null
  completedAt?: string | null
}

export interface AgentNodeAuditLog {
  id: number
  nodeId: string
  eventType: string
  severity: 'INFO' | 'WARN' | 'CRITICAL' | string
  clientIp?: string | null
  detail: string
  createdAt: string
}

export interface SystemMetrics {
  cpuPercent: number
  cpuCores?: number
  jvmUsedMb?: number
  jvmMaxMb?: number
  jvmUsagePercent: number
  diskPath?: string
  diskFreeGb?: number
  diskTotalGb?: number
  diskUsagePercent: number
  uptimeSeconds?: number
  sseClients?: number
  totalRuns: number
  totalFindings: number
  totalModels?: number
  totalProxies?: number
  totalMcpServers?: number
  totalAgentNodes?: number
  telemetryScope: 'ADMIN' | 'SCOPED'
  timestamp: string
}
