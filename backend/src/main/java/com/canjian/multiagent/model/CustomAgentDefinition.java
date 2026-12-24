package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Operator-authored agent definition. Runtime tasks retain a snapshot of these fields. */
@Entity
@Table(name = "custom_agent_definitions", indexes = @Index(name = "idx_custom_agent_code", columnList = "agentId", unique = true))
public class CustomAgentDefinition {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true)
    private Integer agentId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 64)
    private String team;
    @Column(nullable = false, length = 1000)
    private String role;
    @Column(nullable = false, length = 64)
    private String phase;
    @Column(nullable = false, columnDefinition = "CLOB")
    private String instructions;
    @Column(length = 128)
    private String knowledgePath;
    @Column(nullable = false, columnDefinition = "CLOB")
    private String dependsOnIdsJson = "[]";
    @Column(nullable = false, length = 200)
    private String outputFile;
    @Column(nullable = false)
    private boolean enabled = true;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist void created() { createdAt = Instant.now(); updatedAt = createdAt; }
    @PreUpdate void updated() { updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Integer getAgentId() { return agentId; }
    public void setAgentId(Integer agentId) { this.agentId = agentId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getTeam() { return team; }
    public void setTeam(String team) { this.team = team; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }
    public String getKnowledgePath() { return knowledgePath; }
    public void setKnowledgePath(String knowledgePath) { this.knowledgePath = knowledgePath; }
    public String getDependsOnIdsJson() { return dependsOnIdsJson; }
    public void setDependsOnIdsJson(String dependsOnIdsJson) { this.dependsOnIdsJson = dependsOnIdsJson; }
    public String getOutputFile() { return outputFile; }
    public void setOutputFile(String outputFile) { this.outputFile = outputFile; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
