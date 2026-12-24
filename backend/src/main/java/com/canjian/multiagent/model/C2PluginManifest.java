package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Reviewed, declarative C2 command preset; never executable code. */
@Entity
@Table(name = "c2_plugin_manifests")
public class C2PluginManifest {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 120) private String name;
    @Column(nullable = false, length = 40) private String version;
    @Column(nullable = false, length = 100) private String originalFilename;
    @Column(nullable = false, length = 64) private String sha256;
    @Column(nullable = false) private boolean enabled;
    @Column(nullable = false, length = 120) private String uploadedBy;
    @Column(nullable = false) private Instant uploadedAt;
    @Column(columnDefinition = "CLOB", nullable = false) private String manifestJson;
    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public String getSha256() { return sha256; }
    public void setSha256(String sha256) { this.sha256 = sha256; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String uploadedBy) { this.uploadedBy = uploadedBy; }
    public Instant getUploadedAt() { return uploadedAt; }
    public void setUploadedAt(Instant uploadedAt) { this.uploadedAt = uploadedAt; }
    public String getManifestJson() { return manifestJson; }
    public void setManifestJson(String manifestJson) { this.manifestJson = manifestJson; }
}
