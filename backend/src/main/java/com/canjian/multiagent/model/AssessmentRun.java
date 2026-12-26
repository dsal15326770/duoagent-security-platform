package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "assessment_runs")
public class AssessmentRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String runCode;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 500)
    private String targetUrl;

    @Column(length = 255)
    private String targetHost;

    @Column(length = 64)
    private String targetIp;

    @Column(length = 16)
    private String countryCode;

    @Column(length = 64)
    private String countryName;

    @Column(length = 64)
    private String province;

    @Column(length = 64)
    private String city;

    @Column(length = 100)
    private String regionName;

    private Double latitude;
    private Double longitude;

    @Column(length = 32)
    private String complianceJurisdiction;

    private boolean ciiTarget = false;

    @Column(length = 128)
    private String authorizationRef;

    @Column(columnDefinition = "CLOB")
    private String authorizedScope;

    @Column(length = 64)
    private String currentPhase = "P0_CONTROL";

    @Column(length = 32)
    private String status = "READY"; // INITIALIZED | READY | RUNNING | PAUSED | STOPPED | COMPLETED

    @Column(length = 32)
    private String engagementMode = "GRAY_BOX"; // BLACK_BOX | GRAY_BOX | WHITE_BOX | PURPLE_TEAM | CONFIG_REVIEW | RETEST | AUTHORIZED_RED_TEAM

    @Column(length = 32)
    private String executionMode = "MANUAL"; // MANUAL | GUIDED_WAVE | OBJECTIVE_DRIVEN

    @Column(length = 300)
    private String objectiveTitle;

    @Column(columnDefinition = "CLOB")
    private String objectiveCriteria;

    @Column(length = 32)
    private String objectiveStatus; // NOT_SET | IN_PROGRESS | ACHIEVED | PAUSED | STOPPED

    private Integer objectiveProgress;

    @Column(columnDefinition = "CLOB")
    private String objectivePlanJson;

    /** Fixed at launch: challenge/lab runs must pass reverse-analysis and reproduction evidence gates. */
    private boolean environmentReproductionRequired = false;

    @Column(length = 300)
    private String environmentReverseAgentIdsJson;

    /** Only operator/model-approved built-ins, not every default-activated registry node. */
    @Column(length = 1000)
    private String objectiveSelectedAgentIdsJson;

    @Column(length = 24)
    private String postReconstructionModelPlanStatus = "PENDING"; // PENDING | PROPOSED | READY

    @Column(length = 1000)
    private String postReconstructionModelPlanAgentIdsJson;

    @Column(length = 64)
    private String postReconstructionManifestSha256;

    @Column(length = 500)
    private String stopReason;

    private Instant pausedAt;
    private Instant stoppedAt;

    @Column(length = 500)
    private String workspacePath;

    @Column(columnDefinition = "CLOB")
    private String activeSignalsJson;

    @Column(columnDefinition = "CLOB")
    private String notes;

    // 大模型接入与代理出口运行配置
    private Long modelConfigId;

    @Column(length = 200)
    private String modelDisplayName;

    @Column(length = 200)
    private String fallbackModelIdsJson;

    @Column(length = 300)
    private String fallbackModelSummary;

    private Boolean proxyEnabled = Boolean.FALSE;

    private Long proxyProfileId;

    @Column(length = 24)
    private String proxyMode = "DIRECT"; // DIRECT | PROFILE | CUSTOM

    @Column(length = 240)
    private String proxySummary;

    @Column(length = 16)
    private String proxyProtocol;

    @Column(length = 255)
    private String proxyHost;

    private Integer proxyPort;

    @Column(length = 128)
    private String proxyUsername;

    @Column(length = 256)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String proxyPassword;

    @Column(length = 500)
    private String proxyBypassHosts;

    private boolean sampleData = false;

    private Long ownerUserId;

    @Column(length = 64)
    private String ownerUsername;

    @Column(length = 500)
    private String mcpServerIdsJson;

    @Column(length = 500)
    private String mcpServerSummary;

    private Instant startedAt;
    private Instant completedAt;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (startedAt == null) startedAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRunCode() { return runCode; }
    public void setRunCode(String runCode) { this.runCode = runCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getTargetUrl() { return targetUrl; }
    public void setTargetUrl(String targetUrl) { this.targetUrl = targetUrl; }
    public String getTargetHost() { return targetHost; }
    public void setTargetHost(String targetHost) { this.targetHost = targetHost; }
    public String getTargetIp() { return targetIp; }
    public void setTargetIp(String targetIp) { this.targetIp = targetIp; }
    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public String getCountryName() { return countryName; }
    public void setCountryName(String countryName) { this.countryName = countryName; }
    public String getProvince() { return province; }
    public void setProvince(String province) { this.province = province; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getRegionName() { return regionName; }
    public void setRegionName(String regionName) { this.regionName = regionName; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public String getComplianceJurisdiction() { return complianceJurisdiction; }
    public void setComplianceJurisdiction(String complianceJurisdiction) { this.complianceJurisdiction = complianceJurisdiction; }
    public boolean isCiiTarget() { return ciiTarget; }
    public void setCiiTarget(boolean ciiTarget) { this.ciiTarget = ciiTarget; }
    public String getAuthorizationRef() { return authorizationRef; }
    public void setAuthorizationRef(String authorizationRef) { this.authorizationRef = authorizationRef; }
    public String getAuthorizedScope() { return authorizedScope; }
    public void setAuthorizedScope(String authorizedScope) { this.authorizedScope = authorizedScope; }
    public String getCurrentPhase() { return currentPhase; }
    public void setCurrentPhase(String currentPhase) { this.currentPhase = currentPhase; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getEngagementMode() { return engagementMode == null ? "GRAY_BOX" : engagementMode; }
    public void setEngagementMode(String engagementMode) { this.engagementMode = engagementMode; }
    public String getExecutionMode() { return executionMode == null ? "MANUAL" : executionMode; }
    public void setExecutionMode(String executionMode) { this.executionMode = executionMode; }
    public String getObjectiveTitle() { return objectiveTitle; }
    public void setObjectiveTitle(String objectiveTitle) { this.objectiveTitle = objectiveTitle; }
    public String getObjectiveCriteria() { return objectiveCriteria; }
    public void setObjectiveCriteria(String objectiveCriteria) { this.objectiveCriteria = objectiveCriteria; }
    public String getObjectiveStatus() { return objectiveStatus; }
    public void setObjectiveStatus(String objectiveStatus) { this.objectiveStatus = objectiveStatus; }
    public Integer getObjectiveProgress() { return objectiveProgress; }
    public void setObjectiveProgress(Integer objectiveProgress) { this.objectiveProgress = objectiveProgress; }
    public String getObjectivePlanJson() { return objectivePlanJson; }
    public void setObjectivePlanJson(String objectivePlanJson) { this.objectivePlanJson = objectivePlanJson; }
    public boolean isEnvironmentReproductionRequired() { return environmentReproductionRequired; }
    public void setEnvironmentReproductionRequired(boolean environmentReproductionRequired) { this.environmentReproductionRequired = environmentReproductionRequired; }
    public String getEnvironmentReverseAgentIdsJson() { return environmentReverseAgentIdsJson; }
    public void setEnvironmentReverseAgentIdsJson(String environmentReverseAgentIdsJson) { this.environmentReverseAgentIdsJson = environmentReverseAgentIdsJson; }
    public String getObjectiveSelectedAgentIdsJson() { return objectiveSelectedAgentIdsJson; }
    public void setObjectiveSelectedAgentIdsJson(String objectiveSelectedAgentIdsJson) { this.objectiveSelectedAgentIdsJson = objectiveSelectedAgentIdsJson; }
    public String getPostReconstructionModelPlanStatus() { return postReconstructionModelPlanStatus == null ? "PENDING" : postReconstructionModelPlanStatus; }
    public void setPostReconstructionModelPlanStatus(String postReconstructionModelPlanStatus) { this.postReconstructionModelPlanStatus = postReconstructionModelPlanStatus; }
    public String getPostReconstructionModelPlanAgentIdsJson() { return postReconstructionModelPlanAgentIdsJson; }
    public void setPostReconstructionModelPlanAgentIdsJson(String postReconstructionModelPlanAgentIdsJson) { this.postReconstructionModelPlanAgentIdsJson = postReconstructionModelPlanAgentIdsJson; }
    public String getPostReconstructionManifestSha256() { return postReconstructionManifestSha256; }
    public void setPostReconstructionManifestSha256(String postReconstructionManifestSha256) { this.postReconstructionManifestSha256 = postReconstructionManifestSha256; }
    public String getStopReason() { return stopReason; }
    public void setStopReason(String stopReason) { this.stopReason = stopReason; }
    public Instant getPausedAt() { return pausedAt; }
    public void setPausedAt(Instant pausedAt) { this.pausedAt = pausedAt; }
    public Instant getStoppedAt() { return stoppedAt; }
    public void setStoppedAt(Instant stoppedAt) { this.stoppedAt = stoppedAt; }
    public String getWorkspacePath() { return workspacePath; }
    public void setWorkspacePath(String workspacePath) { this.workspacePath = workspacePath; }
    public String getActiveSignalsJson() { return activeSignalsJson; }
    public void setActiveSignalsJson(String activeSignalsJson) { this.activeSignalsJson = activeSignalsJson; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Long getModelConfigId() { return modelConfigId; }
    public void setModelConfigId(Long modelConfigId) { this.modelConfigId = modelConfigId; }
    public String getModelDisplayName() { return modelDisplayName; }
    public void setModelDisplayName(String modelDisplayName) { this.modelDisplayName = modelDisplayName; }
    public String getFallbackModelIdsJson() { return fallbackModelIdsJson; }
    public void setFallbackModelIdsJson(String fallbackModelIdsJson) { this.fallbackModelIdsJson = fallbackModelIdsJson; }
    public String getFallbackModelSummary() { return fallbackModelSummary; }
    public void setFallbackModelSummary(String fallbackModelSummary) { this.fallbackModelSummary = fallbackModelSummary; }
    public boolean isProxyEnabled() { return Boolean.TRUE.equals(proxyEnabled); }
    public void setProxyEnabled(Boolean proxyEnabled) { this.proxyEnabled = Boolean.TRUE.equals(proxyEnabled); }
    public Long getProxyProfileId() { return proxyProfileId; }
    public void setProxyProfileId(Long proxyProfileId) { this.proxyProfileId = proxyProfileId; }
    public String getProxyMode() { return proxyMode; }
    public void setProxyMode(String proxyMode) { this.proxyMode = proxyMode; }
    public String getProxySummary() { return proxySummary; }
    public void setProxySummary(String proxySummary) { this.proxySummary = proxySummary; }
    public String getProxyProtocol() { return proxyProtocol; }
    public void setProxyProtocol(String proxyProtocol) { this.proxyProtocol = proxyProtocol; }
    public String getProxyHost() { return proxyHost; }
    public void setProxyHost(String proxyHost) { this.proxyHost = proxyHost; }
    public Integer getProxyPort() { return proxyPort; }
    public void setProxyPort(Integer proxyPort) { this.proxyPort = proxyPort; }
    public String getProxyUsername() { return proxyUsername; }
    public void setProxyUsername(String proxyUsername) { this.proxyUsername = proxyUsername; }
    public String getProxyPassword() { return proxyPassword; }
    public void setProxyPassword(String proxyPassword) { this.proxyPassword = proxyPassword; }
    public String getProxyBypassHosts() { return proxyBypassHosts; }
    public void setProxyBypassHosts(String proxyBypassHosts) { this.proxyBypassHosts = proxyBypassHosts; }
    public boolean isSampleData() { return sampleData; }
    public void setSampleData(boolean sampleData) { this.sampleData = sampleData; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getOwnerUsername() { return ownerUsername; }
    public void setOwnerUsername(String ownerUsername) { this.ownerUsername = ownerUsername; }
    public String getMcpServerIdsJson() { return mcpServerIdsJson; }
    public void setMcpServerIdsJson(String mcpServerIdsJson) { this.mcpServerIdsJson = mcpServerIdsJson; }
    public String getMcpServerSummary() { return mcpServerSummary; }
    public void setMcpServerSummary(String mcpServerSummary) { this.mcpServerSummary = mcpServerSummary; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
