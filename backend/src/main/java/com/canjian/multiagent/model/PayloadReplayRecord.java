package com.canjian.multiagent.model;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Durable, sanitized HTTP replay evidence for one verified finding.
 *
 * <p>Live Authorization/Cookie values are intentionally never stored here.
 * Request/response headers and bodies are redacted before persistence.</p>
 */
@Entity
@Table(name = "payload_replay_records", indexes = {
        @Index(name = "idx_payload_replay_run", columnList = "runId"),
        @Index(name = "idx_payload_replay_finding", columnList = "findingId"),
        @Index(name = "idx_payload_replay_created", columnList = "createdAt")
})
public class PayloadReplayRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long rowVersion;

    @Column(nullable = false)
    private Long runId;

    @Column(nullable = false)
    private Long findingId;

    @Column(nullable = false, length = 64)
    private String findingCode;

    @Column(nullable = false, length = 120)
    private String actor;

    @Column(nullable = false, length = 16)
    private String method;

    @Column(nullable = false, length = 2000)
    private String url;

    @Column(columnDefinition = "CLOB")
    private String requestHeadersJson;

    @Column(columnDefinition = "CLOB")
    private String requestBody;

    @Column(length = 500)
    private String reason;

    private Integer timeoutSeconds;
    private Integer maxResponseBytes;
    private Boolean authorizationConfirmed = Boolean.FALSE;
    private Boolean destructiveConfirmed = Boolean.FALSE;

    @Column(nullable = false, length = 32)
    private String result = "RUNNING"; // RUNNING | SUCCESS | HTTP_ERROR | NETWORK_ERROR | REDIRECT_BLOCKED

    private Integer responseStatus;

    @Column(length = 300)
    private String responseContentType;

    private Long responseBytes;
    private Long latencyMs;

    @Column(columnDefinition = "CLOB")
    private String responseHeadersJson;

    @Column(columnDefinition = "CLOB")
    private String responseBody;

    @Column(columnDefinition = "CLOB")
    private String responseBodyBase64;

    @Column(length = 16)
    private String responseBodyEncoding;

    private Boolean responseTruncated = Boolean.FALSE;

    @Column(columnDefinition = "CLOB")
    private String errorMessage;

    @Column(length = 1000)
    private String evidencePath;

    @Column(length = 64)
    private String evidenceSha256;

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
    public Long getRowVersion() { return rowVersion; }
    public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public Long getFindingId() { return findingId; }
    public void setFindingId(Long findingId) { this.findingId = findingId; }
    public String getFindingCode() { return findingCode; }
    public void setFindingCode(String findingCode) { this.findingCode = findingCode; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getRequestHeadersJson() { return requestHeadersJson; }
    public void setRequestHeadersJson(String requestHeadersJson) { this.requestHeadersJson = requestHeadersJson; }
    public String getRequestBody() { return requestBody; }
    public void setRequestBody(String requestBody) { this.requestBody = requestBody; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Integer getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(Integer timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    public Integer getMaxResponseBytes() { return maxResponseBytes; }
    public void setMaxResponseBytes(Integer maxResponseBytes) { this.maxResponseBytes = maxResponseBytes; }
    public Boolean getAuthorizationConfirmed() { return authorizationConfirmed; }
    public boolean isAuthorizationConfirmed() { return Boolean.TRUE.equals(authorizationConfirmed); }
    public void setAuthorizationConfirmed(Boolean authorizationConfirmed) { this.authorizationConfirmed = Boolean.TRUE.equals(authorizationConfirmed); }
    public Boolean getDestructiveConfirmed() { return destructiveConfirmed; }
    public boolean isDestructiveConfirmed() { return Boolean.TRUE.equals(destructiveConfirmed); }
    public void setDestructiveConfirmed(Boolean destructiveConfirmed) { this.destructiveConfirmed = Boolean.TRUE.equals(destructiveConfirmed); }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public Integer getResponseStatus() { return responseStatus; }
    public void setResponseStatus(Integer responseStatus) { this.responseStatus = responseStatus; }
    public String getResponseContentType() { return responseContentType; }
    public void setResponseContentType(String responseContentType) { this.responseContentType = responseContentType; }
    public Long getResponseBytes() { return responseBytes; }
    public void setResponseBytes(Long responseBytes) { this.responseBytes = responseBytes; }
    public Long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Long latencyMs) { this.latencyMs = latencyMs; }
    public String getResponseHeadersJson() { return responseHeadersJson; }
    public void setResponseHeadersJson(String responseHeadersJson) { this.responseHeadersJson = responseHeadersJson; }
    public String getResponseBody() { return responseBody; }
    public void setResponseBody(String responseBody) { this.responseBody = responseBody; }
    public String getResponseBodyBase64() { return responseBodyBase64; }
    public void setResponseBodyBase64(String responseBodyBase64) { this.responseBodyBase64 = responseBodyBase64; }
    public String getResponseBodyEncoding() { return responseBodyEncoding; }
    public void setResponseBodyEncoding(String responseBodyEncoding) { this.responseBodyEncoding = responseBodyEncoding; }
    public Boolean getResponseTruncated() { return responseTruncated; }
    public boolean isResponseTruncated() { return Boolean.TRUE.equals(responseTruncated); }
    public void setResponseTruncated(Boolean responseTruncated) { this.responseTruncated = Boolean.TRUE.equals(responseTruncated); }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getEvidencePath() { return evidencePath; }
    public void setEvidencePath(String evidencePath) { this.evidencePath = evidencePath; }
    public String getEvidenceSha256() { return evidenceSha256; }
    public void setEvidenceSha256(String evidenceSha256) { this.evidenceSha256 = evidenceSha256; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
