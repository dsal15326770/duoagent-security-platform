package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "agent_node_tasks")
public class AgentNodeTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String taskId;

    @Column(nullable = false, length = 64)
    private String nodeId;

    private Long runId;

    @Column(nullable = false, length = 48)
    private String actionType; // HEALTH_CHECK | TOOL_INVENTORY | WORKSPACE_SYNC_CHECK | AUTHORIZED_DIAGNOSTIC | AUTHORIZED_SHELL

    @Column(columnDefinition = "CLOB")
    private String paramsJson;

    @Column(nullable = false, length = 24)
    private String status = "PENDING"; // PENDING | DISPATCHED | COMPLETED | FAILED | REJECTED

    @Column(length = 500)
    private String resultSummary;

    @Column(columnDefinition = "CLOB")
    private String resultJson;

    @Column(length = 1024)
    private String evidencePath;

    @Column(length = 64)
    private String evidenceSha256;

    @Column(length = 64)
    private String commandSha256;

    private Long durationMs;
    private Instant createdAt;
    private Instant dispatchedAt;
    private Instant completedAt;

    @PrePersist
    public void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }
    public String getParamsJson() { return paramsJson; }
    public void setParamsJson(String paramsJson) { this.paramsJson = paramsJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getResultSummary() { return resultSummary; }
    public void setResultSummary(String resultSummary) { this.resultSummary = resultSummary; }
    public String getResultJson() { return resultJson; }
    public void setResultJson(String resultJson) { this.resultJson = resultJson; }
    public String getEvidencePath() { return evidencePath; }
    public void setEvidencePath(String evidencePath) { this.evidencePath = evidencePath; }
    public String getEvidenceSha256() { return evidenceSha256; }
    public void setEvidenceSha256(String evidenceSha256) { this.evidenceSha256 = evidenceSha256; }
    public String getCommandSha256() { return commandSha256; }
    public void setCommandSha256(String commandSha256) { this.commandSha256 = commandSha256; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getDispatchedAt() { return dispatchedAt; }
    public void setDispatchedAt(Instant dispatchedAt) { this.dispatchedAt = dispatchedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
