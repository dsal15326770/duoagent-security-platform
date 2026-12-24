package com.canjian.multiagent.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "agent_nodes")
public class AgentNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String nodeId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 32)
    private String osType = "LINUX"; // LINUX | WINDOWS | MACOS

    @Column(length = 160)
    private String osVersion;

    @Column(length = 120)
    private String hostname;

    @Column(length = 64)
    private String lastClientIp;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE"; // ACTIVE | QUARANTINED | REVOKED

    @JsonIgnore
    @Column(nullable = false, length = 128)
    private String nodeSecret;

    @Column(length = 500)
    private String allowedActionsJson = "[\"HEALTH_CHECK\",\"TOOL_INVENTORY\",\"WORKSPACE_SYNC_CHECK\",\"AUTHORIZED_DIAGNOSTIC\"]";

    @Column(columnDefinition = "CLOB")
    private String installedToolsJson;

    private int anomalyCount = 0;

    @Column(length = 300)
    private String lastAnomalyReason;

    private long totalTasksExecuted = 0;
    private Long lastHeartbeatLatencyMs;
    private Instant lastHeartbeatAt;

    private Long createdByUserId;
    private Long authorizedRunId;

    @Column(length = 120)
    private String shellBoundBy;

    private Instant shellBoundAt;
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
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getOsType() { return osType; }
    public void setOsType(String osType) { this.osType = osType; }
    public String getOsVersion() { return osVersion; }
    public void setOsVersion(String osVersion) { this.osVersion = osVersion; }
    public String getHostname() { return hostname; }
    public void setHostname(String hostname) { this.hostname = hostname; }
    public String getLastClientIp() { return lastClientIp; }
    public void setLastClientIp(String lastClientIp) { this.lastClientIp = lastClientIp; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNodeSecret() { return nodeSecret; }
    public void setNodeSecret(String nodeSecret) { this.nodeSecret = nodeSecret; }
    public String getAllowedActionsJson() { return allowedActionsJson; }
    public void setAllowedActionsJson(String allowedActionsJson) { this.allowedActionsJson = allowedActionsJson; }
    public String getInstalledToolsJson() { return installedToolsJson; }
    public void setInstalledToolsJson(String installedToolsJson) { this.installedToolsJson = installedToolsJson; }
    public int getAnomalyCount() { return anomalyCount; }
    public void setAnomalyCount(int anomalyCount) { this.anomalyCount = anomalyCount; }
    public String getLastAnomalyReason() { return lastAnomalyReason; }
    public void setLastAnomalyReason(String lastAnomalyReason) { this.lastAnomalyReason = lastAnomalyReason; }
    public long getTotalTasksExecuted() { return totalTasksExecuted; }
    public void setTotalTasksExecuted(long totalTasksExecuted) { this.totalTasksExecuted = totalTasksExecuted; }
    public Long getLastHeartbeatLatencyMs() { return lastHeartbeatLatencyMs; }
    public void setLastHeartbeatLatencyMs(Long lastHeartbeatLatencyMs) { this.lastHeartbeatLatencyMs = lastHeartbeatLatencyMs; }
    public Instant getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(Instant lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public Long getCreatedByUserId() { return createdByUserId; }
    public void setCreatedByUserId(Long createdByUserId) { this.createdByUserId = createdByUserId; }
    public Long getAuthorizedRunId() { return authorizedRunId; }
    public void setAuthorizedRunId(Long authorizedRunId) { this.authorizedRunId = authorizedRunId; }
    public String getShellBoundBy() { return shellBoundBy; }
    public void setShellBoundBy(String shellBoundBy) { this.shellBoundBy = shellBoundBy; }
    public Instant getShellBoundAt() { return shellBoundAt; }
    public void setShellBoundAt(Instant shellBoundAt) { this.shellBoundAt = shellBoundAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
