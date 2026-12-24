package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.model.VerifierExecution;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.repository.VerifierExecutionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GatePolicyServiceTest {

    @TempDir Path tempDir;
    AssessmentRunRepository runRepo = mock(AssessmentRunRepository.class);
    SecurityFindingRepository findingRepo = mock(SecurityFindingRepository.class);
    AgentTaskExecutionRepository taskRepo = mock(AgentTaskExecutionRepository.class);
    AgentNodeTaskRepository nodeTaskRepo = mock(AgentNodeTaskRepository.class);
    VerifierExecutionRepository verifierRepo = mock(VerifierExecutionRepository.class);
    GatePolicyService service;
    AssessmentRun run;

    @BeforeEach
    void setUp() {
        service = new GatePolicyService(runRepo, findingRepo, taskRepo, nodeTaskRepo, verifierRepo, new ObjectMapper());
        run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-GATE");
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setAuthorizationRef("AUTH-123456");
        run.setAuthorizedScope("https://target.example.local");
        run.setTargetHost("target.example.local");
        run.setWorkspacePath(tempDir.toString());
        when(runRepo.findById(1L)).thenReturn(Optional.of(run));
        when(nodeTaskRepo.findByRunIdAndActionTypeOrderByCreatedAtDesc(1L, "AUTHORIZED_SHELL")).thenReturn(List.of());
    }

    @Test
    void protectedGateCannotBeDisabled() {
        service.getPolicy(1L);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                service.updatePolicy(1L, Map.of("rules", Map.of("reproductionPacketRequired", false))));
        assertTrue(error.getMessage().contains("不可绕过"));
    }

    @Test
    void completeEvidenceAndDeliveryPassTheStrictGate() throws Exception {
        SecurityFinding finding = new SecurityFinding();
        finding.setFindingCode("VULN-001");
        finding.setReproductionQualityStatus("COMPLETE");
        finding.setReproductionQualityScore(100);
        finding.setReproductionEvidencePath("evidence/findings/VULN-001/reproduction.json");
        byte[] packet = "independently reviewed reproduction evidence packet".getBytes(StandardCharsets.UTF_8);
        Path evidence = tempDir.resolve(finding.getReproductionEvidencePath());
        Files.createDirectories(evidence.getParent());
        Files.write(evidence, packet);
        finding.setReproductionEvidenceSha256(sha256Hex(packet));
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(22L);
        finding.setQaReviewerUsername("independent-reviewer");
        finding.setQaReviewedRunOwnerUserId(11L);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Independent evidence review completed for strict gate.");
        when(findingRepo.findByRunIdOrderByDetectedAtDesc(1L)).thenReturn(List.of(finding));
        when(taskRepo.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of());
        VerifierExecution verifier = new VerifierExecution();
        verifier.setStage("delivery");
        verifier.setOverallPass(true);
        verifier.setExecutedAt(Instant.now());
        when(verifierRepo.findByRunIdOrderByExecutedAtDesc(1L)).thenReturn(List.of(verifier));

        Map<String, Object> result = service.evaluate(1L);
        assertEquals(true, result.get("overallPass"));
        assertEquals(List.of(), result.get("blockingGateIds"));
    }

    @Test
    void tamperedReproductionPacketFailsTheProtectedGate() throws Exception {
        SecurityFinding finding = new SecurityFinding();
        finding.setFindingCode("VULN-TAMPERED");
        finding.setReproductionQualityStatus("COMPLETE");
        finding.setReproductionQualityScore(100);
        finding.setReproductionEvidencePath("evidence/findings/VULN-TAMPERED/reproduction.json");
        byte[] reviewed = "reviewed evidence packet".getBytes(StandardCharsets.UTF_8);
        finding.setReproductionEvidenceSha256(sha256Hex(reviewed));
        Path evidence = tempDir.resolve(finding.getReproductionEvidencePath());
        Files.createDirectories(evidence.getParent());
        Files.writeString(evidence, "changed after independent review", StandardCharsets.UTF_8);
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(22L);
        finding.setQaReviewerUsername("independent-reviewer");
        finding.setQaReviewedRunOwnerUserId(11L);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Independent evidence review completed before tampering.");
        when(findingRepo.findByRunIdOrderByDetectedAtDesc(1L)).thenReturn(List.of(finding));
        when(taskRepo.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of());
        VerifierExecution verifier = new VerifierExecution();
        verifier.setStage("delivery");
        verifier.setOverallPass(true);
        verifier.setExecutedAt(Instant.now());
        when(verifierRepo.findByRunIdOrderByExecutedAtDesc(1L)).thenReturn(List.of(verifier));

        Map<String, Object> result = service.evaluate(1L);

        assertEquals(false, result.get("overallPass"));
        assertTrue(((List<?>) result.get("blockingGateIds")).contains("REPRODUCTION_PACKET"));
    }

    @Test
    void c2CannotBeOpenedOutsideAuthorizedModes() {
        run.setEngagementMode("GRAY_BOX");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                service.updatePolicy(1L, Map.of("rules", Map.of("c2InteractiveEnabled", true))));
        assertTrue(error.getMessage().contains("AUTHORIZED_RED_TEAM"));
    }

    @Test
    void approvedStringWithoutReviewerAuditFactsDoesNotPassQaGate() {
        SecurityFinding finding = new SecurityFinding();
        finding.setFindingCode("VULN-LEGACY");
        finding.setReproductionQualityStatus("COMPLETE");
        finding.setReproductionQualityScore(100);
        finding.setReproductionEvidencePath("evidence/findings/VULN-LEGACY/reproduction.json");
        finding.setReproductionEvidenceSha256("B".repeat(64));
        finding.setQaStatus("APPROVED");
        when(findingRepo.findByRunIdOrderByDetectedAtDesc(1L)).thenReturn(List.of(finding));
        when(taskRepo.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of());

        Map<String, Object> result = service.evaluate(1L);

        assertEquals(false, result.get("overallPass"));
        assertTrue(((List<?>) result.get("blockingGateIds")).contains("INDEPENDENT_QA"));
    }

    private String sha256Hex(byte[] bytes) throws Exception {
        StringBuilder out = new StringBuilder(64);
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            out.append(String.format("%02X", value));
        }
        return out.toString();
    }
}
