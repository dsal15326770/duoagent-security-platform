package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "ledger_cells", indexes = {
        @Index(name = "idx_ledger_run", columnList = "runId"),
        @Index(name = "idx_ledger_run_cell", columnList = "runId,cellId", unique = true)
})
public class LedgerCell {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long runId;

    @Column(nullable = false, length = 32)
    private String cellId; // C000001

    @Column(nullable = false, length = 400)
    private String endpoint;

    @Column(nullable = false, length = 32)
    private String vulnClass;

    @Column(nullable = false, length = 32)
    private String paramType;

    @Column(length = 32)
    private String scope = "external"; // external | internal

    @Column(nullable = false, length = 32)
    private String status = "OPEN"; // OPEN | CLOSED | SKIP-DESTRUCTIVE | SKIP-NO-TOOL | N/A

    private Integer encodingsRequired = 40;
    private Integer encodingsTested = 0;

    @Column(length = 32)
    private String result; // CONFIRMED | NO-RESULT | null

    @Column(length = 500)
    private String evidencePath;

    @Column(length = 32)
    private String agentRef;

    @Column(columnDefinition = "CLOB")
    private String note;

    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getCellId() { return cellId; }
    public void setCellId(String cellId) { this.cellId = cellId; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getVulnClass() { return vulnClass; }
    public void setVulnClass(String vulnClass) { this.vulnClass = vulnClass; }
    public String getParamType() { return paramType; }
    public void setParamType(String paramType) { this.paramType = paramType; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getEncodingsRequired() { return encodingsRequired; }
    public void setEncodingsRequired(Integer encodingsRequired) { this.encodingsRequired = encodingsRequired; }
    public Integer getEncodingsTested() { return encodingsTested; }
    public void setEncodingsTested(Integer encodingsTested) { this.encodingsTested = encodingsTested; }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public String getEvidencePath() { return evidencePath; }
    public void setEvidencePath(String evidencePath) { this.evidencePath = evidencePath; }
    public String getAgentRef() { return agentRef; }
    public void setAgentRef(String agentRef) { this.agentRef = agentRef; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
