package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "verifier_executions", indexes = {
        @Index(name = "idx_verifier_run", columnList = "runId")
})
public class VerifierExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long runId;

    @Column(nullable = false, length = 64)
    private String stage; // selfcheck | pre-test | post-test | pre-report | regression | sample

    private boolean overallPass;
    private Integer totalSteps = 0;
    private Integer passedSteps = 0;
    private Integer exitCode = 0;
    private Long durationMs = 0L;

    @Column(columnDefinition = "CLOB")
    private String resultsJson;

    @Column(columnDefinition = "CLOB")
    private String stdoutLog;

    private Instant executedAt;

    @PrePersist
    public void onCreate() {
        if (executedAt == null) executedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }
    public String getStage() { return stage; }
    public void setStage(String stage) { this.stage = stage; }
    public boolean isOverallPass() { return overallPass; }
    public void setOverallPass(boolean overallPass) { this.overallPass = overallPass; }
    public Integer getTotalSteps() { return totalSteps; }
    public void setTotalSteps(Integer totalSteps) { this.totalSteps = totalSteps; }
    public Integer getPassedSteps() { return passedSteps; }
    public void setPassedSteps(Integer passedSteps) { this.passedSteps = passedSteps; }
    public Integer getExitCode() { return exitCode; }
    public void setExitCode(Integer exitCode) { this.exitCode = exitCode; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public String getResultsJson() { return resultsJson; }
    public void setResultsJson(String resultsJson) { this.resultsJson = resultsJson; }
    public String getStdoutLog() { return stdoutLog; }
    public void setStdoutLog(String stdoutLog) { this.stdoutLog = stdoutLog; }
    public Instant getExecutedAt() { return executedAt; }
    public void setExecutedAt(Instant executedAt) { this.executedAt = executedAt; }
}
