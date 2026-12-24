package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "security_findings", indexes = {
        @Index(name = "idx_finding_run", columnList = "runId"),
        @Index(name = "idx_finding_severity", columnList = "severity"),
        @Index(name = "idx_finding_region", columnList = "regionName"),
        @Index(name = "idx_finding_url", columnList = "targetUrl")
})
public class SecurityFinding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Prevent a QA decision from racing with an owner edit of the reviewed material. */
    @Version
    private Long rowVersion;

    @Column(nullable = false)
    private Long runId;

    @Column(length = 64)
    private String runCode;

    @Column(length = 200)
    private String runName;

    @Column(nullable = false, length = 64)
    private String findingCode;

    @Column(nullable = false, length = 16)
    private String category = "VULN"; // VULN | ZDAY | CHAIN

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, length = 16)
    private String severity = "MEDIUM"; // CRITICAL | HIGH | MEDIUM | LOW | INFO

    private Double cvssScore;

    @Column(length = 32)
    private String vulnClassId;

    @Column(length = 128)
    private String vulnClassName;

    @Column(length = 64)
    private String cweId;

    @Column(nullable = false, length = 600)
    private String targetUrl;

    @Column(length = 300)
    private String endpoint;

    @Column(length = 16)
    private String httpMethod;

    @Column(length = 128)
    private String paramName;

    @Column(length = 32)
    private String paramType;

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

    @Column(length = 64)
    private String targetIp;

    private Integer agentId;

    @Column(length = 64)
    private String agentCode;

    @Column(length = 64)
    private String agentTeam;

    @Column(length = 32)
    private String status = "CONFIRMED"; // CONFIRMED | QA_APPROVED | REMEDIATED | UNVERIFIED | FALSE_POSITIVE

    @Column(length = 32)
    private String qaStatus = "PENDING"; // PENDING | APPROVED | REJECTED

    /**
     * Immutable audit facts for the most recent explicit QA decision.  Merely setting
     * {@code qaStatus=APPROVED} is intentionally insufficient: the gate also requires
     * a reviewer identity, review time and the run owner captured at review time.
     */
    private Long qaReviewerUserId;

    @Column(length = 64)
    private String qaReviewerUsername;

    private Long qaReviewedRunOwnerUserId;

    private Instant qaReviewedAt;

    @Column(columnDefinition = "CLOB")
    private String qaReviewComment;

    @Column(columnDefinition = "CLOB")
    private String evidencePaths;

    @Column(columnDefinition = "CLOB")
    private String description;

    @Column(columnDefinition = "CLOB")
    private String impact;

    @Column(columnDefinition = "CLOB")
    private String remediation;

    @Column(columnDefinition = "CLOB")
    private String verificationPayload;

    @Column(columnDefinition = "CLOB")
    private String reproductionSteps;

    @Column(columnDefinition = "CLOB")
    private String requestSnapshot;

    @Column(columnDefinition = "CLOB")
    private String responseSnapshot;

    @Column(columnDefinition = "CLOB")
    private String reproductionCurl;

    @Column(columnDefinition = "CLOB")
    private String reproductionPrerequisites;

    @Column(columnDefinition = "CLOB")
    private String expectedResult;

    @Column(columnDefinition = "CLOB")
    private String observedResult;

    @Column(columnDefinition = "CLOB")
    private String cleanupSteps;

    private Integer reproductionQualityScore;

    @Column(length = 32)
    private String reproductionQualityStatus; // COMPLETE | INCOMPLETE

    @Column(columnDefinition = "CLOB")
    private String reproductionQualityIssues;

    @Column(length = 500)
    private String reproductionEvidencePath;

    @Column(length = 64)
    private String reproductionEvidenceSha256;

    @Column(length = 32)
    private String verificationStatus; // VERIFIED | RECORDED | NEEDS_DETAIL

    private Instant detectedAt;
    private Instant updatedAt;

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        if (detectedAt == null) detectedAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getRunCode() { return runCode; }
    public void setRunCode(String runCode) { this.runCode = runCode; }
    public String getRunName() { return runName; }
    public void setRunName(String runName) { this.runName = runName; }
    public String getFindingCode() { return findingCode; }
    public void setFindingCode(String findingCode) { this.findingCode = findingCode; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public Double getCvssScore() { return cvssScore; }
    public void setCvssScore(Double cvssScore) { this.cvssScore = cvssScore; }
    public String getVulnClassId() { return vulnClassId; }
    public void setVulnClassId(String vulnClassId) { this.vulnClassId = vulnClassId; }
    public String getVulnClassName() { return vulnClassName; }
    public void setVulnClassName(String vulnClassName) { this.vulnClassName = vulnClassName; }
    public String getCweId() { return cweId; }
    public void setCweId(String cweId) { this.cweId = cweId; }
    public String getTargetUrl() { return targetUrl; }
    public void setTargetUrl(String targetUrl) { this.targetUrl = targetUrl; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getHttpMethod() { return httpMethod; }
    public void setHttpMethod(String httpMethod) { this.httpMethod = httpMethod; }
    public String getParamName() { return paramName; }
    public void setParamName(String paramName) { this.paramName = paramName; }
    public String getParamType() { return paramType; }
    public void setParamType(String paramType) { this.paramType = paramType; }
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
    public String getTargetIp() { return targetIp; }
    public void setTargetIp(String targetIp) { this.targetIp = targetIp; }
    public Integer getAgentId() { return agentId; }
    public void setAgentId(Integer agentId) { this.agentId = agentId; }
    public String getAgentCode() { return agentCode; }
    public void setAgentCode(String agentCode) { this.agentCode = agentCode; }
    public String getAgentTeam() { return agentTeam; }
    public void setAgentTeam(String agentTeam) { this.agentTeam = agentTeam; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getQaStatus() { return qaStatus; }
    public void setQaStatus(String qaStatus) { this.qaStatus = qaStatus; }
    public Long getQaReviewerUserId() { return qaReviewerUserId; }
    public void setQaReviewerUserId(Long qaReviewerUserId) { this.qaReviewerUserId = qaReviewerUserId; }
    public String getQaReviewerUsername() { return qaReviewerUsername; }
    public void setQaReviewerUsername(String qaReviewerUsername) { this.qaReviewerUsername = qaReviewerUsername; }
    public Long getQaReviewedRunOwnerUserId() { return qaReviewedRunOwnerUserId; }
    public void setQaReviewedRunOwnerUserId(Long qaReviewedRunOwnerUserId) { this.qaReviewedRunOwnerUserId = qaReviewedRunOwnerUserId; }
    public Instant getQaReviewedAt() { return qaReviewedAt; }
    public void setQaReviewedAt(Instant qaReviewedAt) { this.qaReviewedAt = qaReviewedAt; }
    public String getQaReviewComment() { return qaReviewComment; }
    public void setQaReviewComment(String qaReviewComment) { this.qaReviewComment = qaReviewComment; }
    public String getEvidencePaths() { return evidencePaths; }
    public void setEvidencePaths(String evidencePaths) { this.evidencePaths = evidencePaths; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getImpact() { return impact; }
    public void setImpact(String impact) { this.impact = impact; }
    public String getRemediation() { return remediation; }
    public void setRemediation(String remediation) { this.remediation = remediation; }
    public String getVerificationPayload() { return verificationPayload; }
    public void setVerificationPayload(String verificationPayload) { this.verificationPayload = verificationPayload; }
    public String getReproductionSteps() { return reproductionSteps; }
    public void setReproductionSteps(String reproductionSteps) { this.reproductionSteps = reproductionSteps; }
    public String getRequestSnapshot() { return requestSnapshot; }
    public void setRequestSnapshot(String requestSnapshot) { this.requestSnapshot = requestSnapshot; }
    public String getResponseSnapshot() { return responseSnapshot; }
    public void setResponseSnapshot(String responseSnapshot) { this.responseSnapshot = responseSnapshot; }
    public String getReproductionCurl() { return reproductionCurl; }
    public void setReproductionCurl(String reproductionCurl) { this.reproductionCurl = reproductionCurl; }
    public String getReproductionPrerequisites() { return reproductionPrerequisites; }
    public void setReproductionPrerequisites(String reproductionPrerequisites) { this.reproductionPrerequisites = reproductionPrerequisites; }
    public String getExpectedResult() { return expectedResult; }
    public void setExpectedResult(String expectedResult) { this.expectedResult = expectedResult; }
    public String getObservedResult() { return observedResult; }
    public void setObservedResult(String observedResult) { this.observedResult = observedResult; }
    public String getCleanupSteps() { return cleanupSteps; }
    public void setCleanupSteps(String cleanupSteps) { this.cleanupSteps = cleanupSteps; }
    public Integer getReproductionQualityScore() { return reproductionQualityScore; }
    public void setReproductionQualityScore(Integer reproductionQualityScore) { this.reproductionQualityScore = reproductionQualityScore; }
    public String getReproductionQualityStatus() { return reproductionQualityStatus; }
    public void setReproductionQualityStatus(String reproductionQualityStatus) { this.reproductionQualityStatus = reproductionQualityStatus; }
    public String getReproductionQualityIssues() { return reproductionQualityIssues; }
    public void setReproductionQualityIssues(String reproductionQualityIssues) { this.reproductionQualityIssues = reproductionQualityIssues; }
    public String getReproductionEvidencePath() { return reproductionEvidencePath; }
    public void setReproductionEvidencePath(String reproductionEvidencePath) { this.reproductionEvidencePath = reproductionEvidencePath; }
    public String getReproductionEvidenceSha256() { return reproductionEvidenceSha256; }
    public void setReproductionEvidenceSha256(String reproductionEvidenceSha256) { this.reproductionEvidenceSha256 = reproductionEvidenceSha256; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public Instant getDetectedAt() { return detectedAt; }
    public void setDetectedAt(Instant detectedAt) { this.detectedAt = detectedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
