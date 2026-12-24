package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "proxy_profiles")
public class ProxyProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 16)
    private String protocol = "HTTP"; // HTTP | HTTPS | SOCKS5

    @Column(nullable = false, length = 255)
    private String host;

    @Column(nullable = false)
    private Integer port = 8080;

    @Column(length = 128)
    private String username;

    @Column(length = 256)
    private String password;

    @Column(length = 80)
    private String exitRegion;

    @Column(length = 500)
    private String bypassHosts = "localhost,127.0.0.1";

    private boolean enabled = true;

    @Column(name = "is_default")
    private boolean defaultConfig = false;

    @Column(length = 32)
    private String lastCheckStatus = "UNTESTED"; // UNTESTED | REACHABLE | UNREACHABLE

    @Column(length = 500)
    private String lastCheckMessage;

    private Long lastLatencyMs;

    private Instant lastCheckedAt;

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
    public String getProtocol() { return protocol; }
    public void setProtocol(String protocol) { this.protocol = protocol; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getExitRegion() { return exitRegion; }
    public void setExitRegion(String exitRegion) { this.exitRegion = exitRegion; }
    public String getBypassHosts() { return bypassHosts; }
    public void setBypassHosts(String bypassHosts) { this.bypassHosts = bypassHosts; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isDefaultConfig() { return defaultConfig; }
    public void setDefaultConfig(boolean defaultConfig) { this.defaultConfig = defaultConfig; }
    public String getLastCheckStatus() { return lastCheckStatus; }
    public void setLastCheckStatus(String lastCheckStatus) { this.lastCheckStatus = lastCheckStatus; }
    public String getLastCheckMessage() { return lastCheckMessage; }
    public void setLastCheckMessage(String lastCheckMessage) { this.lastCheckMessage = lastCheckMessage; }
    public Long getLastLatencyMs() { return lastLatencyMs; }
    public void setLastLatencyMs(Long lastLatencyMs) { this.lastLatencyMs = lastLatencyMs; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public void setLastCheckedAt(Instant lastCheckedAt) { this.lastCheckedAt = lastCheckedAt; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
