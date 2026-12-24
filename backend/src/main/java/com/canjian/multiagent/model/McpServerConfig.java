package com.canjian.multiagent.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "mcp_server_configs")
public class McpServerConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 64)
    private String code;

    @Column(nullable = false, length = 24)
    private String transportType = "STREAMABLE_HTTP"; // STDIO | SSE | STREAMABLE_HTTP

    @Column(nullable = false, length = 500)
    private String endpointOrCommand;

    @Column(columnDefinition = "CLOB")
    private String argsJson;

    @Column(columnDefinition = "CLOB")
    private String envKeysJson; // Non-secret env variable names/hints

    @JsonIgnore
    @Column(length = 512)
    private String authTokenSecret;

    @Column(length = 64)
    private String authHeaderName = "Authorization";

    @Column(length = 500)
    private String capabilitiesJson; // e.g. ["web_recon","browser_automation","sast","binary_re"]

    @Column(length = 500)
    private String boundAgentIdsJson; // e.g. [2,3,6,10]

    private Integer timeoutSeconds = 30;
    private boolean enabled = true;

    @Column(length = 32)
    private String lastTestStatus = "UNTESTED"; // UNTESTED | OK | FAILED

    @Column(length = 500)
    private String lastTestMessage;

    private Long lastLatencyMs;
    private Instant lastTestedAt;

    @Column(length = 500)
    private String notes;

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
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getTransportType() { return transportType; }
    public void setTransportType(String transportType) { this.transportType = transportType; }
    public String getEndpointOrCommand() { return endpointOrCommand; }
    public void setEndpointOrCommand(String endpointOrCommand) { this.endpointOrCommand = endpointOrCommand; }
    public String getArgsJson() { return argsJson; }
    public void setArgsJson(String argsJson) { this.argsJson = argsJson; }
    public String getEnvKeysJson() { return envKeysJson; }
    public void setEnvKeysJson(String envKeysJson) { this.envKeysJson = envKeysJson; }
    public String getAuthTokenSecret() { return authTokenSecret; }
    public void setAuthTokenSecret(String authTokenSecret) { this.authTokenSecret = authTokenSecret; }
    public String getAuthHeaderName() { return authHeaderName; }
    public void setAuthHeaderName(String authHeaderName) { this.authHeaderName = authHeaderName; }
    public String getCapabilitiesJson() { return capabilitiesJson; }
    public void setCapabilitiesJson(String capabilitiesJson) { this.capabilitiesJson = capabilitiesJson; }
    public String getBoundAgentIdsJson() { return boundAgentIdsJson; }
    public void setBoundAgentIdsJson(String boundAgentIdsJson) { this.boundAgentIdsJson = boundAgentIdsJson; }
    public Integer getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(Integer timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getLastTestStatus() { return lastTestStatus; }
    public void setLastTestStatus(String lastTestStatus) { this.lastTestStatus = lastTestStatus; }
    public String getLastTestMessage() { return lastTestMessage; }
    public void setLastTestMessage(String lastTestMessage) { this.lastTestMessage = lastTestMessage; }
    public Long getLastLatencyMs() { return lastLatencyMs; }
    public void setLastLatencyMs(Long lastLatencyMs) { this.lastLatencyMs = lastLatencyMs; }
    public Instant getLastTestedAt() { return lastTestedAt; }
    public void setLastTestedAt(Instant lastTestedAt) { this.lastTestedAt = lastTestedAt; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
