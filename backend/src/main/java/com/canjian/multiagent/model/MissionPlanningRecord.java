package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Server-issued proof that prelaunch assistant text came from a real model response. */
@Entity
@Table(name = "mission_planning_records")
public class MissionPlanningRecord {
    @Id @Column(length = 36) private String id;
    @Column(nullable = false) private Long ownerUserId;
    @Column(nullable = false, length = 64) private String contextSha256;
    @Column(nullable = false, columnDefinition = "CLOB") private String userMessage;
    @Column(nullable = false, columnDefinition = "CLOB") private String assistantMessage;
    @Column(nullable = false, columnDefinition = "CLOB") private String suggestedAgentIdsJson;
    @Column(length = 200) private String modelName;
    @Column(nullable = false) private Instant createdAt;
    @Column(length = 36) private String previousPlanId;
    private Long importedRunId;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getContextSha256() { return contextSha256; }
    public void setContextSha256(String contextSha256) { this.contextSha256 = contextSha256; }
    public String getUserMessage() { return userMessage; }
    public void setUserMessage(String userMessage) { this.userMessage = userMessage; }
    public String getAssistantMessage() { return assistantMessage; }
    public void setAssistantMessage(String assistantMessage) { this.assistantMessage = assistantMessage; }
    public String getSuggestedAgentIdsJson() { return suggestedAgentIdsJson; }
    public void setSuggestedAgentIdsJson(String suggestedAgentIdsJson) { this.suggestedAgentIdsJson = suggestedAgentIdsJson; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public String getPreviousPlanId() { return previousPlanId; }
    public void setPreviousPlanId(String previousPlanId) { this.previousPlanId = previousPlanId; }
    public Long getImportedRunId() { return importedRunId; }
    public void setImportedRunId(Long importedRunId) { this.importedRunId = importedRunId; }
}
