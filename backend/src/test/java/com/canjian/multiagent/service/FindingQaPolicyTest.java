package com.canjian.multiagent.service;

import com.canjian.multiagent.model.SecurityFinding;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class FindingQaPolicyTest {

    @Test
    void approvedStringAloneFailsClosed() {
        SecurityFinding finding = new SecurityFinding();
        finding.setQaStatus("APPROVED");
        assertFalse(FindingQaPolicy.isIndependentlyApproved(finding));
    }

    @Test
    void sameIdentitySelfReviewFailsClosed() {
        SecurityFinding finding = approvedAuditFinding(11L, 11L);
        assertFalse(FindingQaPolicy.isIndependentlyApproved(finding));
    }

    @Test
    void differentReviewerWithCompleteAuditFactsPasses() {
        SecurityFinding finding = approvedAuditFinding(22L, 11L);
        assertTrue(FindingQaPolicy.isIndependentlyApproved(finding));
    }

    @Test
    void missingOrTrivialReviewRationaleFailsClosed() {
        SecurityFinding finding = approvedAuditFinding(22L, 11L);
        finding.setQaReviewComment("short");
        assertFalse(FindingQaPolicy.isIndependentlyApproved(finding));

        finding.setQaReviewComment("          ");
        assertFalse(FindingQaPolicy.isIndependentlyApproved(finding));
    }

    @Test
    void materialEditResetClearsDecisionAndBusinessApproval() {
        SecurityFinding finding = approvedAuditFinding(22L, 11L);
        finding.setStatus("QA_APPROVED");

        FindingQaPolicy.resetToPending(finding);

        assertAll(
                () -> assertEquals("PENDING", finding.getQaStatus()),
                () -> assertEquals("CONFIRMED", finding.getStatus()),
                () -> assertNull(finding.getQaReviewerUserId()),
                () -> assertNull(finding.getQaReviewerUsername()),
                () -> assertNull(finding.getQaReviewedRunOwnerUserId()),
                () -> assertNull(finding.getQaReviewedAt()),
                () -> assertNull(finding.getQaReviewComment())
        );
    }

    private SecurityFinding approvedAuditFinding(Long reviewerId, Long ownerId) {
        SecurityFinding finding = new SecurityFinding();
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(reviewerId);
        finding.setQaReviewerUsername("reviewer");
        finding.setQaReviewedRunOwnerUserId(ownerId);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Independent review notes.");
        return finding;
    }
}
