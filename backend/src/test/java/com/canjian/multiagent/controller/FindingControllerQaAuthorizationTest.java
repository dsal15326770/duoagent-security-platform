package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.CreateFindingRequest;
import com.canjian.multiagent.dto.RequestDtos.FindingQaReviewRequest;
import com.canjian.multiagent.dto.RequestDtos.UpdateFindingRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FindingControllerQaAuthorizationTest {

    private final SecurityFindingRepository findingRepo = mock(SecurityFindingRepository.class);
    private final AssessmentRunRepository runRepo = mock(AssessmentRunRepository.class);
    private final AgentTaskExecutionRepository agentTaskRepo = mock(AgentTaskExecutionRepository.class);
    private final SkillRegistryService skillRegistry = mock(SkillRegistryService.class);
    private final GeoLocationService geoLocation = mock(GeoLocationService.class);
    private final DashboardService dashboard = mock(DashboardService.class);
    private final ControlPlaneBridgeService controlPlane = mock(ControlPlaneBridgeService.class);
    private final FindingReproductionService reproduction = mock(FindingReproductionService.class);
    private final RealtimeEventService realtime = mock(RealtimeEventService.class);
    private final AuthService auth = mock(AuthService.class);

    private final FindingController controller = new FindingController(
            findingRepo, runRepo, agentTaskRepo, skillRegistry, geoLocation, dashboard,
            controlPlane, reproduction, realtime, auth
    );

    private SecurityFinding finding;
    private AssessmentRun run;

    @BeforeEach
    void setUp() {
        finding = new SecurityFinding();
        finding.setId(91L);
        finding.setRunId(7L);
        finding.setFindingCode("VULN-091");
        finding.setTitle("Object authorization finding");
        finding.setTargetUrl("https://target.invalid/api/object/2");
        finding.setEndpoint("/api/object/2");
        finding.setStatus("CONFIRMED");
        finding.setQaStatus("PENDING");

        run = new AssessmentRun();
        run.setId(7L);
        run.setRunCode("RUN-007");
        run.setOwnerUserId(11L);
        run.setWorkspacePath("test-workspace");

        when(findingRepo.findById(91L)).thenReturn(Optional.of(finding));
        when(runRepo.findById(7L)).thenReturn(Optional.of(run));
        when(findingRepo.saveAndFlush(any(SecurityFinding.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(reproduction.enforceAndApply(any(SecurityFinding.class), any()))
                .thenReturn(new FindingReproductionService.Assessment(true, 100, List.of()));
    }

    @AfterEach
    void clearContext() {
        AuthContext.clear();
    }

    @Test
    void createApiCannotSmuggleApprovedQaStatus() {
        AuthContext.set(new AuthContext.AuthenticatedUser(11L, "owner", "Owner", "USER", "jti"));
        CreateFindingRequest request = mock(CreateFindingRequest.class);
        when(request.qaStatus()).thenReturn("APPROVED");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> controller.createFinding(request));

        assertTrue(error.getMessage().contains("QA"));
        verifyNoInteractions(runRepo);
    }

    @Test
    void ordinaryPatchCannotSmuggleQaDecision() {
        UpdateFindingRequest request = updateRequest("APPROVED", null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> controller.updateFinding(91L, request));

        assertTrue(error.getMessage().contains("qaStatus"));
        verify(reproduction, never()).enforceAndApply(any(), any());
    }

    @Test
    void ordinaryUserCannotCallIndependentReviewEndpoint() {
        AuthContext.set(new AuthContext.AuthenticatedUser(33L, "ordinary-reviewer", "Reviewer", "USER", "jti"));

        assertThrows(ForbiddenException.class, () -> controller.reviewFinding(
                91L, new FindingQaReviewRequest("APPROVED", "Independent evidence was reviewed.")));

        verifyNoInteractions(findingRepo);
    }

    @Test
    void adminRunOwnerCannotSelfApprove() {
        AuthContext.set(new AuthContext.AuthenticatedUser(11L, "owner-admin", "Owner", "ADMIN", "jti"));

        assertThrows(ForbiddenException.class, () -> controller.reviewFinding(
                91L, new FindingQaReviewRequest("APPROVED", "Attempted self review is forbidden.")));

        verify(reproduction, never()).enforceAndApply(any(), any());
    }

    @Test
    void distinctAdminApprovalRecordsAuditFactsAndUnlocksVerified() {
        AuthContext.set(new AuthContext.AuthenticatedUser(22L, "qa-admin", "QA", "ADMIN", "jti"));

        SecurityFinding reviewed = controller.reviewFinding(
                91L,
                new FindingQaReviewRequest("APPROVED", "Request, response and cleanup evidence independently confirmed."));

        assertAll(
                () -> assertEquals("APPROVED", reviewed.getQaStatus()),
                () -> assertEquals("QA_APPROVED", reviewed.getStatus()),
                () -> assertEquals(22L, reviewed.getQaReviewerUserId()),
                () -> assertEquals("qa-admin", reviewed.getQaReviewerUsername()),
                () -> assertEquals(11L, reviewed.getQaReviewedRunOwnerUserId()),
                () -> assertNotNull(reviewed.getQaReviewedAt()),
                () -> assertTrue(reviewed.getQaReviewComment().contains("independently"))
        );
        verify(reproduction).enforceAndApply(finding, "VERIFIED");
        verify(reproduction).writeEvidencePackage(run, finding);
    }

    @Test
    void reviewRationaleLengthIsCheckedAfterTrimmingWithoutMutatingDecision() {
        AuthContext.set(new AuthContext.AuthenticatedUser(22L, "qa-admin", "QA", "ADMIN", "jti"));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> controller.reviewFinding(
                        91L, new FindingQaReviewRequest("APPROVED", "123456789 ")));

        assertTrue(error.getMessage().contains("10"));
        assertEquals("PENDING", finding.getQaStatus());
        assertNull(finding.getQaReviewerUserId());
        verify(reproduction, never()).enforceAndApply(any(), any());
    }

    @Test
    void materialReproductionEditResetsExistingApproval() {
        markFindingApproved();
        UpdateFindingRequest request = updateRequest(null, "changed sanitized payload material");

        SecurityFinding updated = controller.updateFinding(91L, request);

        assertAll(
                () -> assertEquals("PENDING", updated.getQaStatus()),
                () -> assertEquals("CONFIRMED", updated.getStatus()),
                () -> assertNull(updated.getQaReviewerUserId()),
                () -> assertNull(updated.getQaReviewedAt()),
                () -> assertNull(updated.getQaReviewComment())
        );
    }

    @Test
    void securityClaimEditAlsoResetsExistingApproval() {
        markFindingApproved();
        UpdateFindingRequest request = mock(UpdateFindingRequest.class);
        when(request.title()).thenReturn("Changed vulnerability claim after approval");

        SecurityFinding updated = controller.updateFinding(91L, request);

        assertAll(
                () -> assertEquals("PENDING", updated.getQaStatus()),
                () -> assertEquals("CONFIRMED", updated.getStatus()),
                () -> assertNull(updated.getQaReviewerUserId()),
                () -> assertNull(updated.getQaReviewedAt()),
                () -> assertEquals("Changed vulnerability claim after approval", updated.getTitle())
        );
    }

    private void markFindingApproved() {
        finding.setStatus("QA_APPROVED");
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(22L);
        finding.setQaReviewerUsername("qa-admin");
        finding.setQaReviewedRunOwnerUserId(11L);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Previously approved packet.");
    }

    private UpdateFindingRequest updateRequest(String qaStatus, String verificationPayload) {
        return new UpdateFindingRequest(
                null, null, null, null, qaStatus, null, null, null, null, null, null,
                verificationPayload, null, null, null, null, null, null, null, null, null
        );
    }
}
