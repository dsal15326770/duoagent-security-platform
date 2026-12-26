package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Durable operator/model conversation for one authorized run. */
@Entity
@Table(name = "mission_dialogue_messages", indexes = {
        @Index(name = "idx_mission_dialogue_run_created", columnList = "runId,createdAt")
})
public class MissionDialogueMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long runId;
    @Column(nullable = false, length = 16) private String role;
    @Column(nullable = false, columnDefinition = "CLOB") private String content;
    @Column(nullable = false, length = 20) private String status;
    @Column(nullable = false, length = 16) private String source = "RUN";
    @Column(length = 200) private String modelName;
    @Column(columnDefinition = "CLOB") private String agentIdsJson = "[]";
    @Column(length = 64) private String evidenceSha256;
    @Column(nullable = false) private Instant createdAt;

    @PrePersist public void onCreate() { if (createdAt == null) createdAt = Instant.now(); }
    public Long getId() { return id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public String getAgentIdsJson() { return agentIdsJson; }
    public void setAgentIdsJson(String agentIdsJson) { this.agentIdsJson = agentIdsJson; }
    public String getEvidenceSha256() { return evidenceSha256; }
    public void setEvidenceSha256(String evidenceSha256) { this.evidenceSha256 = evidenceSha256; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
