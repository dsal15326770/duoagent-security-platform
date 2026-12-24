package com.canjian.multiagent.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Durable model-call handoff state for one agent inside one assessment run.
 *
 * <p>The checkpoint intentionally stores no API key.  It preserves the task
 * context, progress cursor and provider response handle required to continue a
 * model-backed task after a timeout, provider outage or platform restart.</p>
 */
@Entity
@Table(name = "model_continuity_checkpoints", indexes = {
        @Index(name = "idx_continuity_run", columnList = "runId"),
        @Index(name = "idx_continuity_state", columnList = "state"),
        @Index(name = "idx_continuity_retry", columnList = "nextRetryAt"),
        @Index(name = "idx_continuity_run_agent", columnList = "runId,agentId", unique = true)
})
public class ModelContinuityCheckpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Database-level optimistic lock; separate from the customer-visible checkpoint version. */
    @Version
    private Long rowVersion;

    @Column(nullable = false)
    private Long runId;

    @Column(nullable = false)
    private Integer agentId;

    @Column(nullable = false, length = 128)
    private String agentCode;

    @Column(nullable = false, length = 32)
    private String state = "CHECKPOINTED";

    private Integer checkpointVersion = 0;

    @Column(length = 64)
    private String invocationId;

    @Column(length = 64)
    private String resumeToken;

    private Long activeModelConfigId;

    @Column(length = 240)
    private String activeModelName;

    @Column(columnDefinition = "CLOB")
    private String modelChainJson;

    private Integer modelCursor = 0;
    private Integer retryCount = 0;
    private Integer maxRetries = 6;
    private Integer resumeCount = 0;
    private Boolean automaticRecovery = Boolean.TRUE;

    private Instant nextRetryAt;
    private Instant lastHeartbeatAt;
    private Instant disconnectedAt;
    private Instant lastResumedAt;

    @Column(length = 80)
    private String lastErrorType;

    @Column(columnDefinition = "CLOB")
    private String lastErrorMessage;

    @Column(length = 500)
    private String providerResponseId;

    @Column(length = 2000)
    private String lastSafeStep;

    @Column(columnDefinition = "CLOB")
    private String completedStepsJson;

    @Column(columnDefinition = "CLOB")
    private String pendingStepsJson;

    @Column(columnDefinition = "CLOB")
    private String partialOutput;

    @Column(columnDefinition = "CLOB")
    private String contextJson;

    /** Monotonic model-worker protocol state for replay/gap detection. */
    private Long lastAcceptedSequence = 0L;

    @Column(length = 64)
    private String lastPayloadSha256;

    private Instant resumeAcknowledgedAt;

    @Column(columnDefinition = "CLOB")
    private String contextSummary;

    @Column(columnDefinition = "CLOB")
    private String conversationJournalJson;

    @Column(columnDefinition = "CLOB")
    private String toolCallJournalJson;

    @Column(columnDefinition = "CLOB")
    private String artifactManifestJson;

    @Column(length = 1000)
    private String checkpointPath;

    @Column(length = 64)
    private String checkpointSha256;

    @Column(length = 120)
    private String lastActor;

    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRowVersion() { return rowVersion; }
    public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public Integer getAgentId() { return agentId; }
    public void setAgentId(Integer agentId) { this.agentId = agentId; }
    public String getAgentCode() { return agentCode; }
    public void setAgentCode(String agentCode) { this.agentCode = agentCode; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public Integer getCheckpointVersion() { return checkpointVersion; }
    public void setCheckpointVersion(Integer checkpointVersion) { this.checkpointVersion = checkpointVersion; }
    public String getInvocationId() { return invocationId; }
    public void setInvocationId(String invocationId) { this.invocationId = invocationId; }
    public String getResumeToken() { return resumeToken; }
    public void setResumeToken(String resumeToken) { this.resumeToken = resumeToken; }
    public Long getActiveModelConfigId() { return activeModelConfigId; }
    public void setActiveModelConfigId(Long activeModelConfigId) { this.activeModelConfigId = activeModelConfigId; }
    public String getActiveModelName() { return activeModelName; }
    public void setActiveModelName(String activeModelName) { this.activeModelName = activeModelName; }
    public String getModelChainJson() { return modelChainJson; }
    public void setModelChainJson(String modelChainJson) { this.modelChainJson = modelChainJson; }
    public Integer getModelCursor() { return modelCursor; }
    public void setModelCursor(Integer modelCursor) { this.modelCursor = modelCursor; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public Integer getMaxRetries() { return maxRetries; }
    public void setMaxRetries(Integer maxRetries) { this.maxRetries = maxRetries; }
    public Integer getResumeCount() { return resumeCount; }
    public void setResumeCount(Integer resumeCount) { this.resumeCount = resumeCount; }
    public Boolean getAutomaticRecovery() { return automaticRecovery; }
    public boolean isAutomaticRecovery() { return !Boolean.FALSE.equals(automaticRecovery); }
    public void setAutomaticRecovery(Boolean automaticRecovery) { this.automaticRecovery = !Boolean.FALSE.equals(automaticRecovery); }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public void setNextRetryAt(Instant nextRetryAt) { this.nextRetryAt = nextRetryAt; }
    public Instant getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(Instant lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public Instant getDisconnectedAt() { return disconnectedAt; }
    public void setDisconnectedAt(Instant disconnectedAt) { this.disconnectedAt = disconnectedAt; }
    public Instant getLastResumedAt() { return lastResumedAt; }
    public void setLastResumedAt(Instant lastResumedAt) { this.lastResumedAt = lastResumedAt; }
    public String getLastErrorType() { return lastErrorType; }
    public void setLastErrorType(String lastErrorType) { this.lastErrorType = lastErrorType; }
    public String getLastErrorMessage() { return lastErrorMessage; }
    public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
    public String getProviderResponseId() { return providerResponseId; }
    public void setProviderResponseId(String providerResponseId) { this.providerResponseId = providerResponseId; }
    public String getLastSafeStep() { return lastSafeStep; }
    public void setLastSafeStep(String lastSafeStep) { this.lastSafeStep = lastSafeStep; }
    public String getCompletedStepsJson() { return completedStepsJson; }
    public void setCompletedStepsJson(String completedStepsJson) { this.completedStepsJson = completedStepsJson; }
    public String getPendingStepsJson() { return pendingStepsJson; }
    public void setPendingStepsJson(String pendingStepsJson) { this.pendingStepsJson = pendingStepsJson; }
    public String getPartialOutput() { return partialOutput; }
    public void setPartialOutput(String partialOutput) { this.partialOutput = partialOutput; }
    public String getContextJson() { return contextJson; }
    public void setContextJson(String contextJson) { this.contextJson = contextJson; }
    public Long getLastAcceptedSequence() { return lastAcceptedSequence; }
    public void setLastAcceptedSequence(Long lastAcceptedSequence) { this.lastAcceptedSequence = lastAcceptedSequence; }
    public String getLastPayloadSha256() { return lastPayloadSha256; }
    public void setLastPayloadSha256(String lastPayloadSha256) { this.lastPayloadSha256 = lastPayloadSha256; }
    public Instant getResumeAcknowledgedAt() { return resumeAcknowledgedAt; }
    public void setResumeAcknowledgedAt(Instant resumeAcknowledgedAt) { this.resumeAcknowledgedAt = resumeAcknowledgedAt; }
    public String getContextSummary() { return contextSummary; }
    public void setContextSummary(String contextSummary) { this.contextSummary = contextSummary; }
    public String getConversationJournalJson() { return conversationJournalJson; }
    public void setConversationJournalJson(String conversationJournalJson) { this.conversationJournalJson = conversationJournalJson; }
    public String getToolCallJournalJson() { return toolCallJournalJson; }
    public void setToolCallJournalJson(String toolCallJournalJson) { this.toolCallJournalJson = toolCallJournalJson; }
    public String getArtifactManifestJson() { return artifactManifestJson; }
    public void setArtifactManifestJson(String artifactManifestJson) { this.artifactManifestJson = artifactManifestJson; }
    public String getCheckpointPath() { return checkpointPath; }
    public void setCheckpointPath(String checkpointPath) { this.checkpointPath = checkpointPath; }
    public String getCheckpointSha256() { return checkpointSha256; }
    public void setCheckpointSha256(String checkpointSha256) { this.checkpointSha256 = checkpointSha256; }
    public String getLastActor() { return lastActor; }
    public void setLastActor(String lastActor) { this.lastActor = lastActor; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
