package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.DashboardDtos.UrlAssetRiskItem;
import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.service.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/findings")
public class FindingController {

    private final SecurityFindingRepository findingRepo;
    private final AssessmentRunRepository runRepo;
    private final AgentTaskExecutionRepository agentTaskRepo;
    private final SkillRegistryService skillRegistry;
    private final GeoLocationService geoLocationService;
    private final DashboardService dashboardService;
    private final ControlPlaneBridgeService controlPlaneBridge;
    private final FindingReproductionService reproductionService;
    private final RealtimeEventService realtimeEvents;
    private final AuthService authService;

    public FindingController(
            SecurityFindingRepository findingRepo,
            AssessmentRunRepository runRepo,
            AgentTaskExecutionRepository agentTaskRepo,
            SkillRegistryService skillRegistry,
            GeoLocationService geoLocationService,
            DashboardService dashboardService,
            ControlPlaneBridgeService controlPlaneBridge,
            FindingReproductionService reproductionService,
            RealtimeEventService realtimeEvents,
            AuthService authService
    ) {
        this.findingRepo = findingRepo;
        this.runRepo = runRepo;
        this.agentTaskRepo = agentTaskRepo;
        this.skillRegistry = skillRegistry;
        this.geoLocationService = geoLocationService;
        this.dashboardService = dashboardService;
        this.controlPlaneBridge = controlPlaneBridge;
        this.reproductionService = reproductionService;
        this.realtimeEvents = realtimeEvents;
        this.authService = authService;
    }

    @GetMapping
    public List<SecurityFinding> listFindings(
            @RequestParam(required = false) Long runId,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword
    ) {
        if (runId != null) {
            authService.requireRunAccess(runId);
        }
        Set<Long> allowedRunIds = authService.getAccessibleRunIds();
        return findingRepo.findAllByOrderByDetectedAtDesc().stream()
                .filter(f -> allowedRunIds == null || (f.getRunId() != null && allowedRunIds.contains(f.getRunId())))
                .filter(f -> runId == null || Objects.equals(f.getRunId(), runId))
                .filter(f -> severity == null || severity.isBlank() || "ALL".equalsIgnoreCase(severity) || severity.equalsIgnoreCase(f.getSeverity()))
                .filter(f -> category == null || category.isBlank() || "ALL".equalsIgnoreCase(category) || category.equalsIgnoreCase(f.getCategory()))
                .filter(f -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) || status.equalsIgnoreCase(f.getStatus()))
                .filter(f -> region == null || region.isBlank() || "ALL".equalsIgnoreCase(region) || matchText(region, f.getRegionName(), f.getProvince(), f.getCity(), f.getCountryName(), f.getCountryCode()))
                .filter(f -> keyword == null || keyword.isBlank() || matchText(keyword, f.getFindingCode(), f.getTitle(), f.getTargetUrl(), f.getEndpoint(), f.getVulnClassId(), f.getVulnClassName(), f.getAgentCode()))
                .toList();
    }

    @GetMapping("/url-summary")
    public List<UrlAssetRiskItem> urlSummary(@RequestParam(required = false) Long runId) {
        if (runId != null) {
            authService.requireRunAccess(runId);
        }
        Set<Long> allowedRunIds = authService.getAccessibleRunIds();
        List<SecurityFinding> findings = findingRepo.findAllByOrderByDetectedAtDesc().stream()
                .filter(f -> allowedRunIds == null || (f.getRunId() != null && allowedRunIds.contains(f.getRunId())))
                .filter(f -> !"FALSE_POSITIVE".equalsIgnoreCase(f.getStatus()))
                .filter(f -> runId == null || Objects.equals(f.getRunId(), runId))
                .toList();
        return dashboardService.computeTopAffectedUrls(findings);
    }

    @PostMapping
    @Transactional
    public SecurityFinding createFinding(@Valid @RequestBody CreateFindingRequest req) {
        var user = AuthContext.requireUser();
        if (req.qaStatus() != null && !req.qaStatus().isBlank()
                && !"PENDING".equalsIgnoreCase(req.qaStatus())) {
            throw new IllegalArgumentException("qaStatus 只能通过独立 QA 复核接口变更；新问题必须从 PENDING 开始");
        }
        if ("QA_APPROVED".equalsIgnoreCase(req.status())) {
            throw new IllegalArgumentException("status=QA_APPROVED 只能由独立 QA 复核接口产生");
        }
        AssessmentRun run;
        if (req.runId() != null) {
            run = authService.requireRunAccess(req.runId());
        } else {
            List<AssessmentRun> owned = user.isAdmin()
                    ? runRepo.findAllByOrderByCreatedAtDesc()
                    : runRepo.findByOwnerUserIdOrderByCreatedAtDesc(user.id());
            run = owned.stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("请先创建属于您的测试任务批次后再录入安全问题"));
        }

        SecurityFinding f = new SecurityFinding();
        f.setRunId(run.getId());
        f.setRunCode(run.getRunCode());
        f.setRunName(run.getName());

        String cat = (req.category() != null && !req.category().isBlank()) ? req.category().toUpperCase() : "VULN";
        f.setCategory(cat);
        if (req.findingCode() != null && !req.findingCode().isBlank()) {
            f.setFindingCode(req.findingCode().trim().toUpperCase());
        } else {
            long seq = findingRepo.countByRunId(run.getId()) + 1;
            f.setFindingCode(cat + "-" + String.format("%03d", seq));
        }
        f.setTitle(req.title().trim());
        String sev = req.severity().trim().toUpperCase();
        f.setSeverity(sev);
        f.setCvssScore(req.cvssScore() != null ? req.cvssScore() : defaultCvss(sev));

        String vcId = req.vulnClassId() != null && !req.vulnClassId().isBlank() ? req.vulnClassId().trim() : "S01";
        f.setVulnClassId(vcId);
        skillRegistry.getVulnClass(vcId).ifPresent(vc -> f.setVulnClassName(vc.name()));
        f.setCweId(req.cweId());

        f.setTargetUrl(req.targetUrl().trim());
        f.setEndpoint(req.endpoint() != null && !req.endpoint().isBlank() ? req.endpoint().trim() : extractPath(req.targetUrl()));
        f.setHttpMethod(req.httpMethod() != null && !req.httpMethod().isBlank() ? req.httpMethod().toUpperCase() : "GET");
        f.setParamName(req.paramName());
        f.setParamType(req.paramType() != null && !req.paramType().isBlank() ? req.paramType() : "GET");

        if (req.regionKey() != null && !req.regionKey().isBlank()) {
            var geo = geoLocationService.resolve(req.regionKey(), req.countryCode(), req.province(), req.city(), req.regionName());
            f.setCountryCode(geo.countryCode());
            f.setCountryName(geo.countryName());
            f.setProvince(geo.province());
            f.setCity(geo.city());
            f.setRegionName(geo.regionName());
            f.setLatitude(req.latitude() != null ? req.latitude() : geo.latitude());
            f.setLongitude(req.longitude() != null ? req.longitude() : geo.longitude());
        } else {
            f.setCountryCode(req.countryCode() != null ? req.countryCode() : run.getCountryCode());
            f.setCountryName(run.getCountryName());
            f.setProvince(req.province() != null ? req.province() : run.getProvince());
            f.setCity(req.city() != null ? req.city() : run.getCity());
            f.setRegionName(req.regionName() != null ? req.regionName() : run.getRegionName());
            f.setLatitude(req.latitude() != null ? req.latitude() : run.getLatitude());
            f.setLongitude(req.longitude() != null ? req.longitude() : run.getLongitude());
        }
        f.setTargetIp(req.targetIp() != null && !req.targetIp().isBlank() ? req.targetIp() : run.getTargetIp());

        int agentId = req.agentId();
        f.setAgentId(agentId);
        skillRegistry.getAgent(agentId).ifPresent(a -> {
            f.setAgentCode(a.code());
            f.setAgentTeam(a.team());
        });

        f.setStatus(req.status() != null && !req.status().isBlank() ? req.status().toUpperCase() : "CONFIRMED");
        FindingQaPolicy.resetToPending(f);
        f.setEvidencePaths(req.evidencePaths() != null ? req.evidencePaths() : "evidence/" + f.getFindingCode() + "/");
        f.setDescription(req.description());
        f.setImpact(req.impact());
        f.setRemediation(req.remediation());
        f.setVerificationPayload(blankToNull(req.verificationPayload()));
        f.setReproductionSteps(blankToNull(req.reproductionSteps()));
        f.setRequestSnapshot(blankToNull(req.requestSnapshot()));
        f.setResponseSnapshot(blankToNull(req.responseSnapshot()));
        f.setReproductionCurl(blankToNull(req.reproductionCurl()));
        f.setReproductionPrerequisites(blankToNull(req.reproductionPrerequisites()));
        f.setExpectedResult(blankToNull(req.expectedResult()));
        f.setObservedResult(blankToNull(req.observedResult()));
        f.setCleanupSteps(blankToNull(req.cleanupSteps()));
        reproductionService.enforceAndApply(f, req.verificationStatus());
        f.setDetectedAt(Instant.now());

        SecurityFinding saved = findingRepo.saveAndFlush(f);
        reproductionService.writeEvidencePackage(run, saved);
        saved = findingRepo.saveAndFlush(saved);

        agentTaskRepo.findByRunIdAndAgentId(run.getId(), agentId).ifPresent(t -> {
            t.setFindingsCount((t.getFindingsCount() == null ? 0 : t.getFindingsCount()) + 1);
            agentTaskRepo.save(t);
        });

        List<SecurityFinding> agentFindings = findingRepo.findByRunIdOrderByDetectedAtDesc(run.getId()).stream()
                .filter(item -> Objects.equals(item.getAgentId(), agentId))
                .toList();
        controlPlaneBridge.syncFindingIndex(run, agentId, agentFindings);

        realtimeEvents.broadcast("finding-created", Map.of(
                "id", saved.getId(),
                "runId", saved.getRunId(),
                "findingCode", saved.getFindingCode(),
                "severity", saved.getSeverity(),
                "targetUrl", saved.getTargetUrl(),
                "regionName", String.valueOf(saved.getRegionName())
        ));
        return saved;
    }

    @PatchMapping("/{id}")
    @Transactional
    public SecurityFinding updateFinding(@PathVariable Long id, @RequestBody UpdateFindingRequest req) {
        SecurityFinding f = findingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Finding not found: " + id));
        authService.enforceFindingAccess(f);
        if (req.qaStatus() != null) {
            throw new IllegalArgumentException("qaStatus 不能通过普通编辑接口变更，请使用独立 QA 复核接口");
        }
        if ("QA_APPROVED".equalsIgnoreCase(req.status())
                && !FindingQaPolicy.isIndependentlyApproved(f)) {
            throw new IllegalArgumentException("status=QA_APPROVED 需要不同于任务所有者的已认证复核人批准");
        }
        boolean qaReviewedMaterialChanged = hasQaReviewedMaterialChange(f, req);
        if (req.title() != null) f.setTitle(req.title());
        if (req.severity() != null) f.setSeverity(req.severity().toUpperCase());
        if (req.cvssScore() != null) f.setCvssScore(req.cvssScore());
        if (req.status() != null) f.setStatus(req.status().toUpperCase());
        if (req.targetUrl() != null) f.setTargetUrl(req.targetUrl());
        if (req.endpoint() != null) f.setEndpoint(req.endpoint());
        if (req.description() != null) f.setDescription(req.description());
        if (req.impact() != null) f.setImpact(req.impact());
        if (req.remediation() != null) f.setRemediation(req.remediation());
        if (req.verificationPayload() != null) f.setVerificationPayload(blankToNull(req.verificationPayload()));
        if (req.reproductionSteps() != null) f.setReproductionSteps(blankToNull(req.reproductionSteps()));
        if (req.requestSnapshot() != null) f.setRequestSnapshot(blankToNull(req.requestSnapshot()));
        if (req.responseSnapshot() != null) f.setResponseSnapshot(blankToNull(req.responseSnapshot()));
        if (req.reproductionCurl() != null) f.setReproductionCurl(blankToNull(req.reproductionCurl()));
        if (req.reproductionPrerequisites() != null) f.setReproductionPrerequisites(blankToNull(req.reproductionPrerequisites()));
        if (req.expectedResult() != null) f.setExpectedResult(blankToNull(req.expectedResult()));
        if (req.observedResult() != null) f.setObservedResult(blankToNull(req.observedResult()));
        if (req.cleanupSteps() != null) f.setCleanupSteps(blankToNull(req.cleanupSteps()));
        if (req.regionKey() != null && !req.regionKey().isBlank()) {
            var geo = geoLocationService.resolve(req.regionKey(), null, null, null, null);
            f.setCountryCode(geo.countryCode());
            f.setCountryName(geo.countryName());
            f.setProvince(geo.province());
            f.setCity(geo.city());
            f.setRegionName(geo.regionName());
            f.setLatitude(geo.latitude());
            f.setLongitude(geo.longitude());
        }
        if (qaReviewedMaterialChanged) {
            FindingQaPolicy.resetToPending(f);
        }
        reproductionService.enforceAndApply(f, req.verificationStatus());
        // Flush the optimistic row version before replacing the durable evidence packet.
        // A concurrent QA/edit request therefore fails before it can publish stale evidence.
        SecurityFinding saved = findingRepo.saveAndFlush(f);
        Long savedRunId = saved.getRunId();
        AssessmentRun run = runRepo.findById(savedRunId)
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + savedRunId));
        reproductionService.writeEvidencePackage(run, saved);
        saved = findingRepo.saveAndFlush(saved);
        if (saved.getAgentId() != null) {
            Integer savedAgentId = saved.getAgentId();
            List<SecurityFinding> agentFindings = findingRepo.findByRunIdOrderByDetectedAtDesc(run.getId()).stream()
                    .filter(item -> Objects.equals(item.getAgentId(), savedAgentId))
                    .toList();
            controlPlaneBridge.syncFindingIndex(run, savedAgentId, agentFindings);
        }
        realtimeEvents.broadcast("finding-updated", Map.of("id", saved.getId(), "runId", saved.getRunId(), "status", saved.getStatus()));
        return saved;
    }

    /**
     * Records an explicit QA decision.  Cross-tenant read/write remains admin-only, and an
     * administrator may not approve a run they own.  This prevents both API field smuggling
     * and same-identity self approval.
     */
    @PostMapping("/{id}/qa-review")
    @Transactional
    public SecurityFinding reviewFinding(
            @PathVariable Long id,
            @Valid @RequestBody FindingQaReviewRequest req
    ) {
        var reviewer = AuthContext.requireAdmin();
        SecurityFinding finding = findingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Finding not found: " + id));
        AssessmentRun run = runRepo.findById(finding.getRunId())
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + finding.getRunId()));
        if (run.getOwnerUserId() == null) {
            throw new IllegalStateException("任务缺少所有者，无法证明 QA 职责分离");
        }
        if (Objects.equals(reviewer.id(), run.getOwnerUserId())) {
            throw new ForbiddenException("独立 QA 拒绝自审：复核人必须与任务所有者使用不同账号");
        }

        String decision = req.decision().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("APPROVED", "REJECTED").contains(decision)) {
            throw new IllegalArgumentException("QA decision 仅支持 APPROVED 或 REJECTED");
        }
        String reviewComment = req.comment().trim();
        if (reviewComment.length() < 10) {
            throw new IllegalArgumentException("QA comment 去除首尾空白后至少需要 10 个字符");
        }
        if ("APPROVED".equals(decision) && "FALSE_POSITIVE".equalsIgnoreCase(finding.getStatus())) {
            throw new IllegalArgumentException("FALSE_POSITIVE 问题不能批准为可复现 Finding");
        }

        finding.setQaStatus(decision);
        finding.setQaReviewerUserId(reviewer.id());
        finding.setQaReviewerUsername(reviewer.username());
        finding.setQaReviewedRunOwnerUserId(run.getOwnerUserId());
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment(reviewComment);

        if ("APPROVED".equals(decision)) {
            reproductionService.enforceAndApply(finding, "VERIFIED");
            if (!"REMEDIATED".equalsIgnoreCase(finding.getStatus())) {
                finding.setStatus("QA_APPROVED");
            }
        } else {
            reproductionService.assessAndApply(finding);
            if ("QA_APPROVED".equalsIgnoreCase(finding.getStatus())) {
                finding.setStatus("UNVERIFIED");
            }
        }

        // Establish the optimistic-lock decision before writing the corresponding evidence file.
        SecurityFinding saved = findingRepo.saveAndFlush(finding);
        reproductionService.writeEvidencePackage(run, saved);
        saved = findingRepo.saveAndFlush(saved);
        if (saved.getAgentId() != null) {
            Integer savedAgentId = saved.getAgentId();
            List<SecurityFinding> agentFindings = findingRepo.findByRunIdOrderByDetectedAtDesc(run.getId()).stream()
                    .filter(item -> Objects.equals(item.getAgentId(), savedAgentId))
                    .toList();
            controlPlaneBridge.syncFindingIndex(run, savedAgentId, agentFindings);
        }
        realtimeEvents.broadcast("finding-qa-reviewed", Map.of(
                "id", saved.getId(),
                "runId", saved.getRunId(),
                "decision", saved.getQaStatus(),
                "reviewer", saved.getQaReviewerUsername()
        ));
        return saved;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> deleteFinding(@PathVariable Long id) {
        SecurityFinding f = findingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Finding not found: " + id));
        authService.enforceFindingAccess(f);
        Long runId = f.getRunId();
        findingRepo.deleteById(id);
        realtimeEvents.broadcast("finding-updated", Map.of("id", id, "runId", runId, "action", "deleted"));
        return Map.of("deleted", true, "id", id);
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> exportFindings(
            @RequestParam(required = false) Long runId,
            @RequestParam(defaultValue = "csv") String format
    ) {
        List<SecurityFinding> list = listFindings(runId, null, null, null, null, null);
        if ("markdown".equalsIgnoreCase(format) || "md".equalsIgnoreCase(format)) {
            StringBuilder md = new StringBuilder("# 安全问题汇总报告\n\n");
            md.append("| 编号 | 等级 | CVSS | 漏洞类 | 标题 | 受影响 URL | 地区 | 发现 Agent | 状态 |\n");
            md.append("|------|------|------|--------|------|------------|------|------------|------|\n");
            for (SecurityFinding f : list) {
                md.append(String.format("| %s | %s | %.1f | %s | %s | %s | %s | %s | %s |\n",
                        safe(f.getFindingCode()), safe(f.getSeverity()),
                        f.getCvssScore() == null ? 0.0 : f.getCvssScore(),
                        safe(f.getVulnClassId()), safe(f.getTitle()), safe(f.getTargetUrl()),
                        safe(f.getRegionName()), safe(f.getAgentCode()), safe(f.getStatus())));
            }
            md.append("\n## 复现与核验明细（脱敏记录）\n\n");
            for (SecurityFinding f : list) {
                md.append("### ").append(safe(f.getFindingCode())).append(" · ").append(safe(f.getTitle())).append("\n\n");
                md.append("- 严重等级: ").append(safe(f.getSeverity())).append(" | 端点: `")
                        .append(safe(f.getHttpMethod())).append(" ").append(safe(f.getTargetUrl())).append("` | 核验状态: ")
                        .append(safe(f.getVerificationStatus())).append("\n");
                if (f.getVerificationPayload() != null && !f.getVerificationPayload().isBlank()) {
                    md.append("- 校验参数/验证样例（脱敏）:\n```\n").append(f.getVerificationPayload()).append("\n```\n");
                }
                if (f.getReproductionSteps() != null && !f.getReproductionSteps().isBlank()) {
                    md.append("- 复现与验证步骤:\n").append(f.getReproductionSteps()).append("\n");
                }
                if (f.getRequestSnapshot() != null && !f.getRequestSnapshot().isBlank()) {
                    md.append("- 脱敏请求快照:\n```http\n").append(f.getRequestSnapshot()).append("\n```\n");
                }
                if (f.getResponseSnapshot() != null && !f.getResponseSnapshot().isBlank()) {
                    md.append("- 脱敏响应证据:\n```http\n").append(f.getResponseSnapshot()).append("\n```\n");
                }
                if (f.getReproductionCurl() != null && !f.getReproductionCurl().isBlank()) {
                    md.append("- 授权复核命令模板:\n```bash\n").append(f.getReproductionCurl()).append("\n```\n");
                }
                md.append("- 复现前置条件:\n").append(safe(f.getReproductionPrerequisites())).append("\n");
                md.append("- 预期安全结果:\n").append(safe(f.getExpectedResult())).append("\n");
                md.append("- 实际观察结果:\n").append(safe(f.getObservedResult())).append("\n");
                md.append("- 清理/回滚步骤:\n").append(safe(f.getCleanupSteps())).append("\n");
                md.append("- 复现质量: ").append(safe(f.getReproductionQualityStatus())).append(" / ")
                        .append(f.getReproductionQualityScore() == null ? 0 : f.getReproductionQualityScore()).append(" 分");
                if (f.getQaReviewerUsername() != null && f.getQaReviewedAt() != null) {
                    md.append(" | QA reviewer: ").append(safe(f.getQaReviewerUsername()))
                            .append(" @ ").append(f.getQaReviewedAt());
                }
                if (f.getReproductionEvidencePath() != null) {
                    md.append(" | 证据包: `").append(safe(f.getReproductionEvidencePath())).append("` | SHA-256: `")
                            .append(safe(f.getReproductionEvidenceSha256())).append("`");
                }
                md.append("\n");
                md.append("\n");
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"security-findings.md\"")
                    .contentType(MediaType.TEXT_MARKDOWN)
                    .body(md.toString().getBytes(StandardCharsets.UTF_8));
        }

        StringBuilder csv = new StringBuilder("\uFEFFFindingCode,Category,Severity,CVSS,VulnClass,Title,TargetURL,Endpoint,Region,Country,Province,City,IP,Agent,Status,QAStatus,QAReviewer,QAReviewedAt,QAReviewComment,VerificationStatus,VerificationPayload,Prerequisites,ReproductionSteps,RequestSnapshot,ResponseSnapshot,ExpectedResult,ObservedResult,CleanupSteps,ReproductionCommand,QualityScore,EvidencePath,EvidenceSHA256,RunName,DetectedAt\n");
        for (SecurityFinding f : list) {
            csv.append(String.join(",",
                    csvEsc(f.getFindingCode()), csvEsc(f.getCategory()), csvEsc(f.getSeverity()),
                    String.valueOf(f.getCvssScore() == null ? "" : f.getCvssScore()),
                    csvEsc(f.getVulnClassId()), csvEsc(f.getTitle()), csvEsc(f.getTargetUrl()),
                    csvEsc(f.getEndpoint()), csvEsc(f.getRegionName()), csvEsc(f.getCountryCode()),
                    csvEsc(f.getProvince()), csvEsc(f.getCity()), csvEsc(f.getTargetIp()),
                    csvEsc(f.getAgentCode()), csvEsc(f.getStatus()), csvEsc(f.getQaStatus()),
                    csvEsc(f.getQaReviewerUsername()), csvEsc(f.getQaReviewedAt() == null ? "" : f.getQaReviewedAt().toString()),
                    csvEsc(f.getQaReviewComment()),
                    csvEsc(f.getVerificationStatus()), csvEsc(f.getVerificationPayload()), csvEsc(f.getReproductionPrerequisites()),
                    csvEsc(f.getReproductionSteps()), csvEsc(f.getRequestSnapshot()), csvEsc(f.getResponseSnapshot()),
                    csvEsc(f.getExpectedResult()), csvEsc(f.getObservedResult()), csvEsc(f.getCleanupSteps()),
                    csvEsc(f.getReproductionCurl()), String.valueOf(f.getReproductionQualityScore() == null ? "" : f.getReproductionQualityScore()),
                    csvEsc(f.getReproductionEvidencePath()), csvEsc(f.getReproductionEvidenceSha256()),
                    csvEsc(f.getRunName()), csvEsc(f.getDetectedAt() == null ? "" : f.getDetectedAt().toString())
            )).append("\n");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"security-findings.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private boolean matchText(String query, String... fields) {
        String q = query.toLowerCase();
        for (String f : fields) {
            if (f != null && f.toLowerCase().contains(q)) return true;
        }
        return false;
    }

    private double defaultCvss(String sev) {
        return switch (sev) {
            case "CRITICAL" -> 9.4;
            case "HIGH" -> 7.8;
            case "MEDIUM" -> 5.8;
            case "LOW" -> 3.4;
            default -> 1.5;
        };
    }

    private String extractPath(String url) {
        try {
            String p = URI.create(url).getPath();
            return (p == null || p.isBlank()) ? "/" : p;
        } catch (Exception e) {
            return "/";
        }
    }

    private String safe(String s) {
        return s == null ? "" : s.replace("|", "\\|");
    }

    private String csvEsc(String s) {
        if (s == null) return "\"\"";
        String val = s;
        // Mitigate CSV formula injection (=, +, -, @, tab, CR)
        if (!val.isEmpty()) {
            char c = val.charAt(0);
            if (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r') {
                val = "'" + val;
            }
        }
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private boolean hasQaReviewedMaterialChange(SecurityFinding finding, UpdateFindingRequest req) {
        return changed(finding.getTitle(), req.title())
                || changed(finding.getSeverity(), req.severity())
                || changed(finding.getCvssScore(), req.cvssScore())
                || changed(finding.getDescription(), req.description())
                || changed(finding.getImpact(), req.impact())
                || changed(finding.getTargetUrl(), req.targetUrl())
                || changed(finding.getEndpoint(), req.endpoint())
                || changed(finding.getVerificationPayload(), req.verificationPayload())
                || changed(finding.getReproductionSteps(), req.reproductionSteps())
                || changed(finding.getRequestSnapshot(), req.requestSnapshot())
                || changed(finding.getResponseSnapshot(), req.responseSnapshot())
                || changed(finding.getReproductionCurl(), req.reproductionCurl())
                || changed(finding.getReproductionPrerequisites(), req.reproductionPrerequisites())
                || changed(finding.getExpectedResult(), req.expectedResult())
                || changed(finding.getObservedResult(), req.observedResult())
                || changed(finding.getCleanupSteps(), req.cleanupSteps());
    }

    /** A null patch member means "not supplied"; blank and null evidence are equivalent. */
    private boolean changed(String current, String requested) {
        return requested != null && !Objects.equals(blankToNull(current), blankToNull(requested));
    }

    private boolean changed(Double current, Double requested) {
        return requested != null && !Objects.equals(current, requested);
    }

}
