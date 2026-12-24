package com.canjian.multiagent.service;

import com.canjian.multiagent.model.SecurityFinding;

import java.util.Objects;

/** Central, fail-closed definition of an independently approved finding. */
public final class FindingQaPolicy {

    private FindingQaPolicy() {}

    public static boolean isIndependentlyApproved(SecurityFinding finding) {
        if (finding == null || !"APPROVED".equalsIgnoreCase(finding.getQaStatus())) return false;
        if (finding.getQaReviewerUserId() == null || finding.getQaReviewedAt() == null) return false;
        if (finding.getQaReviewerUsername() == null || finding.getQaReviewerUsername().isBlank()) return false;
        if (finding.getQaReviewedRunOwnerUserId() == null) return false;
        if (finding.getQaReviewComment() == null || finding.getQaReviewComment().trim().length() < 10) return false;
        return !Objects.equals(finding.getQaReviewerUserId(), finding.getQaReviewedRunOwnerUserId());
    }

    /** Reset the decision whenever the reviewed reproduction packet changes. */
    public static void resetToPending(SecurityFinding finding) {
        finding.setQaStatus("PENDING");
        finding.setQaReviewerUserId(null);
        finding.setQaReviewerUsername(null);
        finding.setQaReviewedRunOwnerUserId(null);
        finding.setQaReviewedAt(null);
        finding.setQaReviewComment(null);
        if ("QA_APPROVED".equalsIgnoreCase(finding.getStatus())) {
            finding.setStatus("CONFIRMED");
        }
    }
}
