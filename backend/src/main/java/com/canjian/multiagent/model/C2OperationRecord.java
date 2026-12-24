package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Durable, secret-redacted console I/O for one authorized C2 action. */
@Entity
@Table(name = "c2_operation_records", indexes = {
        @Index(name = "idx_c2_operation_run_time", columnList = "runId,startedAt"),
        @Index(name = "idx_c2_operation_command", columnList = "commandId")
})
public class C2OperationRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long runId;
    @Column(nullable = false, length = 120) private String actor;
    @Column(nullable = false, length = 48) private String operation;
    @Column(nullable = false, length = 24) private String status;
    @Column(length = 120) private String commandId;
    @Column(length = 64) private String taskId;
    @Column(length = 64) private String nodeId;
    private Long pluginId;
    @Column(length = 80) private String pluginActionId;
    @Column(columnDefinition = "CLOB") private String inputJson;
    @Column(columnDefinition = "CLOB") private String outputJson;
    @Column(length = 2000) private String errorMessage;
    @Column(nullable = false) private Instant startedAt;
    private Instant completedAt;
    public Long getId() { return id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCommandId() { return commandId; }
    public void setCommandId(String commandId) { this.commandId = commandId; }
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public Long getPluginId() { return pluginId; }
    public void setPluginId(Long pluginId) { this.pluginId = pluginId; }
    public String getPluginActionId() { return pluginActionId; }
    public void setPluginActionId(String pluginActionId) { this.pluginActionId = pluginActionId; }
    public String getInputJson() { return inputJson; }
    public void setInputJson(String inputJson) { this.inputJson = inputJson; }
    public String getOutputJson() { return outputJson; }
    public void setOutputJson(String outputJson) { this.outputJson = outputJson; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
