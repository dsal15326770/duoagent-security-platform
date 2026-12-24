package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "agent_task_executions", indexes = {
        @Index(name = "idx_agent_task_run", columnList = "runId"),
        @Index(name = "idx_agent_task_run_agent", columnList = "runId,agentId", unique = true)
})
public class AgentTaskExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long runId;

    @Column(nullable = false)
    private Integer agentId;

    @Column(nullable = false, length = 128)
    private String agentCode;

    @Column(nullable = false, length = 64)
    private String team;

    @Column(length = 2000)
    private String role;

    @Column(length = 64)
    private String phase; // T1..T6 or P0_CONTROL..P9_REPORT

    @Column(length = 64)
    private String weight;

    private boolean conditionalAgent = false;
    private boolean activated = true;
    private boolean safetyLocked = false;

    @Column(length = 1000)
    private String triggerRule;

    @Column(length = 200)
    private String envConstraint;

    @Column(length = 200)
    private String legalRisk;

    @Column(columnDefinition = "CLOB")
    private String dependsOnJson;

    @Column(columnDefinition = "CLOB")
    private String inputFilesJson;

    @Column(length = 2000)
    private String outputFile;

    @Column(nullable = false, length = 32)
    private String status = "PENDING"; // PENDING | READY | RUNNING | PAUSED | STOPPED | COMPLETED | REJECTED | SKIPPED | BLOCKED_SAFETY

    private Integer findingsCount = 0;
    private Integer ledgerCellsClosed = 0;
    private Integer attemptCount = 0;
    private Long durationSeconds = 0L;

    @Column(columnDefinition = "CLOB")
    private String rejectReason;

    @Column(columnDefinition = "CLOB")
    private String executionNotes;

    @Column(columnDefinition = "CLOB")
    private String customTaskPrompt;

    /** Immutable provenance link: editing a definition never rewrites an existing run task. */
    private Long customDefinitionId;

    @Column(columnDefinition = "CLOB")
    private String customDefinitionPrompt;

    @Column(length = 128)
    private String customKnowledgePath;

    /** Untrusted reference material captured at task creation, never an executable policy. */
    @Column(columnDefinition = "CLOB")
    private String customKnowledgeSnapshot;

    @Column(length = 1000)
    private String customTargetScope;

    private Long assignedModelConfigId;

    @Column(length = 200)
    private String assignedModelName;

    @Column(length = 16)
    private String priority = "NORMAL"; // HIGH | NORMAL | LOW

    private Boolean bypassDependencies = Boolean.FALSE;

    @Column(columnDefinition = "CLOB")
    private String executionTraceJson;

    private Instant pausedAt;
    private Instant stoppedAt;
    private Instant startedAt;
    private Instant finishedAt;
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public Integer getAgentId() { return agentId; }
    public void setAgentId(Integer agentId) { this.agentId = agentId; }
    public String getAgentCode() { return agentCode; }
    public void setAgentCode(String agentCode) { this.agentCode = agentCode; }
    public String getTeam() { return team; }
    public void setTeam(String team) { this.team = team; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public String getWeight() { return weight; }
    public void setWeight(String weight) { this.weight = weight; }
    public boolean isConditionalAgent() { return conditionalAgent; }
    public void setConditionalAgent(boolean conditionalAgent) { this.conditionalAgent = conditionalAgent; }
    public boolean isActivated() { return activated; }
    public void setActivated(boolean activated) { this.activated = activated; }
    public boolean isSafetyLocked() { return safetyLocked; }
    public void setSafetyLocked(boolean safetyLocked) { this.safetyLocked = safetyLocked; }
    public String getTriggerRule() { return triggerRule; }
    public void setTriggerRule(String triggerRule) { this.triggerRule = triggerRule; }
    public String getEnvConstraint() { return envConstraint; }
    public void setEnvConstraint(String envConstraint) { this.envConstraint = envConstraint; }
    public String getLegalRisk() { return legalRisk; }
    public void setLegalRisk(String legalRisk) { this.legalRisk = legalRisk; }
    public String getDependsOnJson() { return dependsOnJson; }
    public void setDependsOnJson(String dependsOnJson) { this.dependsOnJson = dependsOnJson; }
    public String getInputFilesJson() { return inputFilesJson; }
    public void setInputFilesJson(String inputFilesJson) { this.inputFilesJson = inputFilesJson; }
    public String getOutputFile() { return outputFile; }
    public void setOutputFile(String outputFile) { this.outputFile = outputFile; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getFindingsCount() { return findingsCount; }
    public void setFindingsCount(Integer findingsCount) { this.findingsCount = findingsCount; }
    public Integer getLedgerCellsClosed() { return ledgerCellsClosed; }
    public void setLedgerCellsClosed(Integer ledgerCellsClosed) { this.ledgerCellsClosed = ledgerCellsClosed; }
    public Integer getAttemptCount() { return attemptCount; }
    public void setAttemptCount(Integer attemptCount) { this.attemptCount = attemptCount; }
    public Long getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(Long durationSeconds) { this.durationSeconds = durationSeconds; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public String getExecutionNotes() { return executionNotes; }
    public void setExecutionNotes(String executionNotes) { this.executionNotes = executionNotes; }
    public String getCustomTaskPrompt() { return customTaskPrompt; }
    public void setCustomTaskPrompt(String customTaskPrompt) { this.customTaskPrompt = customTaskPrompt; }
    public Long getCustomDefinitionId() { return customDefinitionId; }
    public void setCustomDefinitionId(Long customDefinitionId) { this.customDefinitionId = customDefinitionId; }
    public String getCustomDefinitionPrompt() { return customDefinitionPrompt; }
    public void setCustomDefinitionPrompt(String customDefinitionPrompt) { this.customDefinitionPrompt = customDefinitionPrompt; }
    public String getCustomKnowledgePath() { return customKnowledgePath; }
    public void setCustomKnowledgePath(String customKnowledgePath) { this.customKnowledgePath = customKnowledgePath; }
    public String getCustomKnowledgeSnapshot() { return customKnowledgeSnapshot; }
    public void setCustomKnowledgeSnapshot(String customKnowledgeSnapshot) { this.customKnowledgeSnapshot = customKnowledgeSnapshot; }
    public String getCustomTargetScope() { return customTargetScope; }
    public void setCustomTargetScope(String customTargetScope) { this.customTargetScope = customTargetScope; }
    public Long getAssignedModelConfigId() { return assignedModelConfigId; }
    public void setAssignedModelConfigId(Long assignedModelConfigId) { this.assignedModelConfigId = assignedModelConfigId; }
    public String getAssignedModelName() { return assignedModelName; }
    public void setAssignedModelName(String assignedModelName) { this.assignedModelName = assignedModelName; }
    public String getPriority() { return priority == null ? "NORMAL" : priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public boolean isBypassDependencies() { return Boolean.TRUE.equals(bypassDependencies); }
    public void setBypassDependencies(Boolean bypassDependencies) { this.bypassDependencies = Boolean.TRUE.equals(bypassDependencies); }
    public String getExecutionTraceJson() { return executionTraceJson; }
    public void setExecutionTraceJson(String executionTraceJson) { this.executionTraceJson = executionTraceJson; }
    public Instant getPausedAt() { return pausedAt; }
    public void setPausedAt(Instant pausedAt) { this.pausedAt = pausedAt; }
    public Instant getStoppedAt() { return stoppedAt; }
    public void setStoppedAt(Instant stoppedAt) { this.stoppedAt = stoppedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
