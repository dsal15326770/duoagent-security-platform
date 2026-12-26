package com.canjian.multiagent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public class RequestDtos {

    public record AgentDirectiveInput(
            Integer agentId,
            String customTaskPrompt,
            String customTargetScope,
            Long assignedModelConfigId,
            String priority,
            Boolean bypassDependencies
    ) {}

    public record CreateRunRequest(
            @NotBlank String name,
            @NotBlank String targetUrl,
            String targetIp,
            String regionKey,
            String countryCode,
            String province,
            String city,
            String regionName,
            Double latitude,
            Double longitude,
            String complianceJurisdiction,
            boolean ciiTarget,
            String authorizationRef,
            String authorizedScope,
            List<String> activeSignals,
            String notes,
            Long modelConfigId,
            String proxyMode, // DIRECT | PROFILE | CUSTOM
            Long proxyProfileId,
            String proxyProtocol,
            String proxyHost,
            Integer proxyPort,
            String proxyUsername,
            String proxyPassword,
            String proxyBypassHosts,
            Boolean saveCustomProxy,
            String customProxyName,
            List<Integer> selectedAgentIds,
            Boolean authorizeSpecialAgents,
            Boolean authorizationConfirmed,
            List<Long> fallbackModelIds,
            String engagementMode, // BLACK_BOX | GRAY_BOX | WHITE_BOX | PURPLE_TEAM | CONFIG_REVIEW | RETEST | AUTHORIZED_RED_TEAM
            Integer maxParallel,
            Double httpRps,
            String executionMode, // MANUAL | GUIDED_WAVE | OBJECTIVE_DRIVEN
            List<AgentDirectiveInput> agentDirectives,
            String objectiveTitle,
            String objectiveCriteria,
            List<Long> mcpServerIds,
            Boolean environmentReproductionRequired
    ) {
        public CreateRunRequest(
                String name, String targetUrl, String targetIp, String regionKey,
                String countryCode, String province, String city, String regionName,
                Double latitude, Double longitude, String complianceJurisdiction,
                boolean ciiTarget, String authorizationRef, String authorizedScope,
                List<String> activeSignals, String notes
        ) {
            this(name, targetUrl, targetIp, regionKey, countryCode, province, city, regionName,
                    latitude, longitude, complianceJurisdiction, ciiTarget, authorizationRef,
                    authorizedScope, activeSignals, notes,
                    null, "DIRECT", null, null, null, null, null, null, null, false, null, null, false, false, null,
                    "GRAY_BOX", 6, 5.0, "MANUAL", null, null, null, null, null);
        }
    }

    public record CreateFindingRequest(
            Long runId,
            String findingCode,
            String category,
            @NotBlank String title,
            @NotBlank String severity,
            Double cvssScore,
            String vulnClassId,
            String cweId,
            @NotBlank String targetUrl,
            String endpoint,
            String httpMethod,
            String paramName,
            String paramType,
            String regionKey,
            String countryCode,
            String province,
            String city,
            String regionName,
            Double latitude,
            Double longitude,
            String targetIp,
            @NotNull Integer agentId,
            String status,
            String qaStatus,
            String evidencePaths,
            String description,
            String impact,
            String remediation,
            String verificationPayload,
            String reproductionSteps,
            String requestSnapshot,
            String responseSnapshot,
            String reproductionCurl,
            String reproductionPrerequisites,
            String expectedResult,
            String observedResult,
            String cleanupSteps,
            String verificationStatus
    ) {}

    public record UpdateFindingRequest(
            String title,
            String severity,
            Double cvssScore,
            String status,
            String qaStatus,
            String targetUrl,
            String endpoint,
            String regionKey,
            String description,
            String impact,
            String remediation,
            String verificationPayload,
            String reproductionSteps,
            String requestSnapshot,
            String responseSnapshot,
            String reproductionCurl,
            String reproductionPrerequisites,
            String expectedResult,
            String observedResult,
            String cleanupSteps,
            String verificationStatus
    ) {}

    /** Explicit independent QA decision; ordinary finding create/update APIs cannot set it. */
    public record FindingQaReviewRequest(
            @NotBlank String decision,
            @NotBlank @jakarta.validation.constraints.Size(min = 10, max = 4000) String comment
    ) {}

    /** One explicitly structured HTTP header; raw CR/LF header blobs are not accepted. */
    public record PayloadHeaderInput(
            String name,
            String value
    ) {}

    /**
     * Structured, auditable request for replaying a verified finding payload.
     * Live credentials may be supplied in headers for this one request, but
     * the replay service redacts them before persistence and broadcasting.
     */
    public record PayloadReplayRequest(
            Long findingId,
            String method,
            String url,
            List<PayloadHeaderInput> headers,
            String body,
            Integer timeoutSeconds,
            Integer maxResponseBytes,
            Boolean authorizationConfirmed,
            Boolean destructiveConfirmed,
            String justification
    ) {}

    public record AgentActionRequest(
            String action, // DISPATCH | PAUSE | RESUME | STOP | COMPLETE | REJECT | SKIP | RESET | TOGGLE_ACTIVATE | UNLOCK_SAFETY
            Boolean activated,
            Integer findingsCount,
            Integer ledgerCellsClosed,
            String rejectReason,
            String notes,
            String customTaskPrompt,
            String customTargetScope,
            Long assignedModelConfigId,
            String priority,
            Boolean bypassDependencies,
            String stopReason
    ) {}

    public record UpdateAgentTaskConfigRequest(
            String customTaskPrompt,
            String customTargetScope,
            Long assignedModelConfigId,
            String priority,
            Boolean bypassDependencies,
            Boolean activated
    ) {}

    public record BatchAgentActionRequest(
            List<Integer> agentIds,
            String action, // ACTIVATE | DEACTIVATE | DISPATCH | PAUSE | RESUME | STOP | SKIP | RESET | UNLOCK_SAFETY
            String customTaskPrompt,
            String customTargetScope,
            Boolean bypassDependencies,
            String reason
    ) {}

    public record RunControlRequest(
            String reason,
            Boolean resumePausedAgents
    ) {}

    public record UpdateExecutionModeRequest(
            String executionMode // MANUAL | GUIDED_WAVE | OBJECTIVE_DRIVEN
    ) {}

    public record ObjectiveStepRequest(
            Integer maxBatchSize,
            Boolean autoCompleteRunning,
            String focusHint
    ) {}

    public record UpdateObjectiveRequest(
            String objectiveTitle,
            String objectiveCriteria,
            String objectiveStatus, // IN_PROGRESS | ACHIEVED | PAUSED | STOPPED
            Integer objectiveProgress,
            String note
    ) {}

    public record C2BindingRequest(
            @NotBlank String sessionPath,
            @NotBlank String sessionId,
            @NotBlank String planPath,
            @NotBlank String planId,
            @NotBlank String attestationPath,
            @NotBlank String buildId,
            @NotBlank String operatorId
    ) {}

    public record C2EnqueueRequest(
            C2BindingRequest binding,
            @NotBlank String command,
            Integer sleepSeconds,
            Integer ttlSeconds,
            Integer byteAllowance,
            @NotBlank String operatorToken
    ) {}

    public record C2AckRequest(
            @NotBlank String commandId,
            @NotBlank String operatorId,
            @NotBlank String nonce,
            @NotBlank String status,
            String resultSummary,
            Integer callbackDelta,
            Integer requestBytes,
            Integer responseBytes,
            @NotBlank String operatorToken
    ) {}

    public record C2QueueActionRequest(
            @NotBlank String action, // STATUS | CANCEL | STOP | EXPORT_NEXT
            String sessionId,
            String commandId,
            String operatorId,
            String nonce,
            String killSwitchId,
            String operatorToken
    ) {}

    public record AuthorizedShellBindRequest(
            Boolean authorizationConfirmed
    ) {}

    public record AuthorizedShellDispatchRequest(
            @NotBlank String nodeId,
            @NotBlank String command,
            String shell,
            String cwd,
            String stdin,
            Integer timeoutSeconds,
            Integer outputLimitBytes,
            String justification,
            Boolean authorizationConfirmed
    ) {}

    /** One durable conversation item supplied by the model worker. */
    public record ContinuityMessageInput(
            String messageId,
            String role,
            String content,
            String timestamp
    ) {}

    /**
     * A stable tool-call identity is the idempotency boundary across model
     * reconnects.  Once sideEffectCommitted=true it can never be reverted.
     */
    public record ContinuityToolCallInput(
            String callId,
            String toolName,
            String argumentsSha256,
            String status,
            String resultSummary,
            Boolean sideEffectCommitted
    ) {}

    /** Immutable evidence/artifact version referenced by the resume envelope. */
    public record ContinuityArtifactInput(
            String artifactId,
            String path,
            String sha256,
            Long sizeBytes,
            String description
    ) {}

    public record ModelHeartbeatRequest(
            String invocationId,
            String resumeToken,
            Long sequence,
            String providerResponseId,
            String partialOutput,
            String lastSafeStep,
            List<String> completedSteps,
            List<String> pendingSteps,
            String contextSummary,
            List<ContinuityMessageInput> messages,
            List<ContinuityToolCallInput> toolCalls,
            List<ContinuityArtifactInput> artifacts
    ) {}

    public record ModelDisconnectRequest(
            String invocationId,
            String resumeToken,
            Long sequence,
            String providerResponseId,
            String errorType,
            String errorMessage,
            Boolean retryable,
            String partialOutput,
            String lastSafeStep,
            List<String> completedSteps,
            List<String> pendingSteps,
            String contextSummary,
            List<ContinuityMessageInput> messages,
            List<ContinuityToolCallInput> toolCalls,
            List<ContinuityArtifactInput> artifacts
    ) {}

    public record ModelRecoveryRequest(
            Boolean force,
            Boolean switchModel,
            Boolean automaticRecovery,
            Integer maxRetries,
            String reason
    ) {}

    public record UpdateLedgerCellRequest(
            String status,
            Integer encodingsTested,
            String result,
            String evidencePath,
            String agentRef,
            String note
    ) {}

    public record GenerateLedgerRequest(
            List<String> endpoints,
            List<String> vulnClasses,
            List<String> paramTypes,
            String scope
    ) {}

    public record RunVerifierRequest(
            Long runId,
            String stage, // selfcheck | pre-test | post-test | pre-report | regression | sample
            String targetHost
    ) {}

    public record ImportWorkspaceRequest(
            @NotBlank String workspaceDir,
            String runName,
            String regionKey,
            String targetUrl
    ) {}

    public record ActivateSignalsRequest(
            List<String> signals
    ) {}

    public record SaveModelConfigRequest(
            @NotBlank String name,
            @NotBlank String provider,
            @NotBlank String baseUrl,
            @NotBlank String modelId,
            String apiKey,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            String roleBinding,
            Boolean enabled,
            Boolean defaultConfig,
            String notes
    ) {}

    public record TestModelDraftRequest(
            @NotBlank String provider,
            @NotBlank String baseUrl,
            @NotBlank String modelId,
            String apiKey,
            Long existingId,
            Long proxyProfileId
    ) {}

    public record SaveProxyProfileRequest(
            @NotBlank String name,
            @NotBlank String protocol,
            @NotBlank String host,
            Integer port,
            String username,
            String password,
            String exitRegion,
            String bypassHosts,
            Boolean enabled,
            Boolean defaultConfig,
            String notes
    ) {}

    public record TestProxyDraftRequest(
            String protocol,
            @NotBlank String host,
            Integer port
    ) {}

    public record UpdateRunRuntimeConfigRequest(
            Long modelConfigId,
            List<Long> fallbackModelIds,
            String proxyMode,
            Long proxyProfileId,
            String proxyProtocol,
            String proxyHost,
            Integer proxyPort,
            String proxyUsername,
            String proxyPassword,
            String proxyBypassHosts,
            List<Long> mcpServerIds
    ) {}

    public record SaveMcpServerRequest(
            @NotBlank String name,
            @NotBlank String code,
            @NotBlank String transportType, // STDIO | SSE | STREAMABLE_HTTP
            @NotBlank String endpointOrCommand,
            String argsJson,
            String envKeysJson,
            String authHeaderName,
            String authTokenSecret,
            String capabilitiesJson,
            String boundAgentIdsJson,
            Integer timeoutSeconds,
            Boolean enabled,
            String notes
    ) {}
}
