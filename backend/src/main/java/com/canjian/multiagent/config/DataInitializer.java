package com.canjian.multiagent.config;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.model.UserAccount;
import com.canjian.multiagent.repository.*;
import com.canjian.multiagent.service.FindingReproductionService;
import com.canjian.multiagent.service.FindingQaPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final UserAccountRepository userRepo;
    private final FindingReproductionService reproductionService;
    private final JdbcTemplate jdbcTemplate;

    public DataInitializer(
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            UserAccountRepository userRepo,
            FindingReproductionService reproductionService,
            JdbcTemplate jdbcTemplate
    ) {
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.userRepo = userRepo;
        this.reproductionService = reproductionService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        ensureColumnWidths();
        reconcileFindingReproductionQuality();
        backfillRunOwners();
    }

    /**
     * Re-evaluates persisted findings without manufacturing payloads, responses or commands.
     * Historical/template records stay visible, but cannot retain a VERIFIED state until a user
     * supplies a real replayable packet and the independent QA gate approves it again.
     */
    private void reconcileFindingReproductionQuality() {
        List<SecurityFinding> all = findingRepo.findAll();
        if (all.isEmpty()) return;

        int complete = 0;
        int needsDetail = 0;
        int evidenceGenerated = 0;
        for (SecurityFinding finding : all) {
            // Legacy/imported rows that only contain the APPROVED string do not prove an
            // independent decision.  Fail closed and require a fresh authenticated review.
            if ("APPROVED".equalsIgnoreCase(finding.getQaStatus())
                    && !FindingQaPolicy.isIndependentlyApproved(finding)) {
                FindingQaPolicy.resetToPending(finding);
            }
            FindingReproductionService.Assessment assessment = reproductionService.assessAndApply(finding);
            if (!assessment.complete()) {
                needsDetail++;
                if ("APPROVED".equalsIgnoreCase(finding.getQaStatus())) {
                    FindingQaPolicy.resetToPending(finding);
                }
                continue;
            }

            complete++;
            boolean evidenceMissing = finding.getReproductionEvidencePath() == null
                    || finding.getReproductionEvidencePath().isBlank()
                    || finding.getReproductionEvidenceSha256() == null
                    || finding.getReproductionEvidenceSha256().isBlank();
            if (!evidenceMissing) continue;

            try {
                AssessmentRun run = runRepo.findById(finding.getRunId())
                        .orElseThrow(() -> new IllegalStateException("Run not found: " + finding.getRunId()));
                reproductionService.writeEvidencePackage(run, finding);
                evidenceGenerated++;
            } catch (Exception e) {
                finding.setReproductionQualityStatus("INCOMPLETE");
                finding.setVerificationStatus("NEEDS_DETAIL");
                FindingQaPolicy.resetToPending(finding);
                finding.setReproductionQualityIssues("reproductionEvidence: " + e.getMessage());
                needsDetail++;
                complete--;
            }
        }
        findingRepo.saveAll(all);
        log.info("Reconciled finding reproduction quality: total={}, complete={}, needsDetail={}, evidenceGenerated={}",
                all.size(), complete, needsDetail, evidenceGenerated);
    }

    private void ensureColumnWidths() {
        List<String> ddls = List.of(
                "ALTER TABLE agent_task_executions ALTER COLUMN agent_code VARCHAR(128)",
                "ALTER TABLE agent_task_executions ALTER COLUMN phase VARCHAR(64)",
                "ALTER TABLE agent_task_executions ALTER COLUMN weight VARCHAR(64)",
                "ALTER TABLE agent_task_executions ALTER COLUMN env_constraint VARCHAR(200)",
                "ALTER TABLE agent_task_executions ALTER COLUMN legal_risk VARCHAR(200)",
                "ALTER TABLE agent_task_executions ALTER COLUMN output_file VARCHAR(2000)",
                "ALTER TABLE agent_task_executions ALTER COLUMN role VARCHAR(2000)",
                "ALTER TABLE agent_task_executions ALTER COLUMN trigger_rule VARCHAR(1000)",
                "ALTER TABLE assessment_runs ALTER COLUMN current_phase VARCHAR(64)",
                "UPDATE security_findings SET row_version = 0 WHERE row_version IS NULL"
        );
        for (String sql : ddls) {
            try {
                jdbcTemplate.execute(sql);
            } catch (Exception ignored) {
            }
        }
    }

    private void backfillRunOwners() {
        UserAccount admin = userRepo.findByUsernameIgnoreCase("admin").orElse(null);
        if (admin == null) return;
        List<AssessmentRun> toSave = new ArrayList<>();
        for (AssessmentRun r : runRepo.findAll()) {
            if (r.getOwnerUserId() == null) {
                r.setOwnerUserId(admin.getId());
                r.setOwnerUsername(admin.getUsername());
                toSave.add(r);
            }
        }
        if (!toSave.isEmpty()) {
            runRepo.saveAll(toSave);
            log.info("Assigned {} legacy runs to default admin owner for tenant isolation", toSave.size());
        }
    }
}
