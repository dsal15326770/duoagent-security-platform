package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces a replayable, redacted reproduction packet for every newly-created or edited finding.
 * A finding can only become VERIFIED after independent QA approval; merely filling the fields is
 * recorded as RECORDED.  The same packet is also persisted as a hashed workspace artifact.
 */
@Service
public class FindingReproductionService {

    private static final Pattern NUMBERED_STEP = Pattern.compile("(?m)^\\s*(?:\\d+[.、)]|[-*])\\s+\\S+");
    private static final Pattern LIVE_AUTH = Pattern.compile(
            "(?im)^\\s*Authorization\\s*:\\s*(?:Bearer|Basic)\\s+(?!<|\\$\\{|REDACTED|VAULT)[A-Za-z0-9._~+/=-]{12,}\\s*$");
    private static final Pattern LIVE_COOKIE = Pattern.compile(
            "(?im)^\\s*(?:Cookie|Set-Cookie)\\s*:\\s*(?!<|\\$\\{|REDACTED)[^\\r\\n]{12,}$");
    private static final List<String> UNRESOLVED_MARKERS = List.of(
            "<PASTE_", "CHANGE-ME", "AUTHORIZED_QA_MARKER", "verified_anomaly_observed",
            "待粘贴真实", "待替换实际", "TODO_REPRO"
    );

    private final ObjectMapper objectMapper;

    public FindingReproductionService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Assessment assess(SecurityFinding finding) {
        List<String> issues = new ArrayList<>();
        checkText(issues, "verificationPayload", "校验参数/Payload", finding.getVerificationPayload(), 30);
        checkText(issues, "reproductionPrerequisites", "复现前置条件", finding.getReproductionPrerequisites(), 20);
        checkText(issues, "reproductionSteps", "编号复现步骤", finding.getReproductionSteps(), 80);
        checkText(issues, "requestSnapshot", "脱敏请求快照", finding.getRequestSnapshot(), 30);
        checkText(issues, "responseSnapshot", "脱敏响应证据", finding.getResponseSnapshot(), 30);
        checkText(issues, "reproductionCurl", "可直接执行的授权复核命令", finding.getReproductionCurl(), 20);
        checkText(issues, "expectedResult", "预期安全结果", finding.getExpectedResult(), 20);
        checkText(issues, "observedResult", "实际观察结果", finding.getObservedResult(), 20);
        checkText(issues, "cleanupSteps", "清理/回滚步骤", finding.getCleanupSteps(), 15);

        String steps = value(finding.getReproductionSteps());
        if (!steps.isBlank()) {
            Matcher matcher = NUMBERED_STEP.matcher(steps);
            int count = 0;
            while (matcher.find()) count++;
            if (count < 3) {
                issues.add("reproductionSteps: 至少提供 3 条编号步骤，覆盖前置检查、发送请求和证据确认");
            }
        }

        // Scan the complete packet rather than only the HTTP snippets.  Otherwise a user could
        // replace the response marker but accidentally leave <PASTE_...> in prerequisites,
        // observed results or cleanup instructions and still receive a COMPLETE status.
        String combined = String.join("\n",
                value(finding.getVerificationPayload()), value(finding.getReproductionPrerequisites()),
                value(finding.getReproductionSteps()), value(finding.getRequestSnapshot()),
                value(finding.getResponseSnapshot()), value(finding.getReproductionCurl()),
                value(finding.getExpectedResult()), value(finding.getObservedResult()),
                value(finding.getCleanupSteps()));
        for (String marker : UNRESOLVED_MARKERS) {
            if (combined.toUpperCase().contains(marker.toUpperCase())) {
                issues.add("reproductionPacket: 仍包含模板占位标记 " + marker + "，请替换为本次真实脱敏观察");
            }
        }
        if (LIVE_AUTH.matcher(combined).find() || LIVE_COOKIE.matcher(combined).find()) {
            issues.add("reproductionPacket: 检测到疑似明文 Authorization/Cookie，请改为 <REDACTED_TOKEN> 或 ${AUTH_TOKEN_HANDLE}");
        }
        if (finding.getExpectedResult() != null && finding.getObservedResult() != null
                && normalize(finding.getExpectedResult()).equals(normalize(finding.getObservedResult()))) {
            issues.add("observedResult: 实际结果不能与预期安全结果完全相同，请明确记录差异或说明为何属于风险");
        }

        int totalChecks = 12;
        int score = Math.max(0, 100 - issues.size() * (100 / totalChecks));
        return new Assessment(issues.isEmpty(), score, List.copyOf(issues));
    }

    /** Apply the quality result without inventing or accepting missing evidence. */
    public Assessment assessAndApply(SecurityFinding finding) {
        Assessment result = assess(finding);
        finding.setReproductionQualityScore(result.score());
        finding.setReproductionQualityStatus(result.complete() ? "COMPLETE" : "INCOMPLETE");
        try {
            finding.setReproductionQualityIssues(objectMapper.writeValueAsString(result.issues()));
        } catch (Exception e) {
            finding.setReproductionQualityIssues(String.join(" | ", result.issues()));
        }
        boolean qaApproved = FindingQaPolicy.isIndependentlyApproved(finding);
        finding.setVerificationStatus(result.complete()
                ? (qaApproved ? "VERIFIED" : "RECORDED")
                : "NEEDS_DETAIL");
        return result;
    }

    public Assessment enforceAndApply(SecurityFinding finding, String requestedVerificationStatus) {
        Assessment result = assessAndApply(finding);
        if (!result.complete()) {
            throw new IllegalArgumentException("复现材料未达到可复验门禁：" + String.join("；", result.issues()));
        }

        boolean qaApproved = FindingQaPolicy.isIndependentlyApproved(finding);
        String requested = value(requestedVerificationStatus).toUpperCase();
        if ("VERIFIED".equals(requested) && !qaApproved) {
            throw new IllegalArgumentException("verificationStatus: 只有独立 QA 状态为 APPROVED 后才能标记 VERIFIED");
        }
        return result;
    }

    public EvidenceArtifact writeEvidencePackage(AssessmentRun run, SecurityFinding finding) {
        if (run.getWorkspacePath() == null || run.getWorkspacePath().isBlank()) {
            throw new IllegalStateException("任务工作区不存在，无法持久化复现证据包");
        }
        try {
            Path workspace = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
            String safeCode = value(finding.getFindingCode()).replaceAll("[^A-Za-z0-9._-]", "_");
            if (safeCode.isBlank()) safeCode = "finding-" + finding.getId();
            Path directory = workspace.resolve("evidence").resolve("findings").resolve(safeCode).normalize();
            if (!directory.startsWith(workspace)) {
                throw new IllegalArgumentException("非法 findingCode 导致证据路径越界");
            }
            Files.createDirectories(directory);
            Path output = directory.resolve("reproduction.json");

            Map<String, Object> packet = new LinkedHashMap<>();
            packet.put("schemaVersion", "1.0");
            packet.put("generatedAt", Instant.now().toString());
            packet.put("runCode", run.getRunCode());
            packet.put("findingId", finding.getId());
            packet.put("findingCode", finding.getFindingCode());
            packet.put("title", finding.getTitle());
            packet.put("targetUrl", finding.getTargetUrl());
            packet.put("endpoint", finding.getEndpoint());
            packet.put("httpMethod", finding.getHttpMethod());
            packet.put("payload", finding.getVerificationPayload());
            packet.put("prerequisites", finding.getReproductionPrerequisites());
            packet.put("steps", finding.getReproductionSteps());
            packet.put("requestSnapshot", finding.getRequestSnapshot());
            packet.put("responseSnapshot", finding.getResponseSnapshot());
            packet.put("expectedResult", finding.getExpectedResult());
            packet.put("observedResult", finding.getObservedResult());
            packet.put("cleanupSteps", finding.getCleanupSteps());
            packet.put("reproductionCommand", finding.getReproductionCurl());
            packet.put("qualityScore", finding.getReproductionQualityScore());
            packet.put("qualityStatus", finding.getReproductionQualityStatus());
            packet.put("verificationStatus", finding.getVerificationStatus());
            packet.put("qaStatus", finding.getQaStatus());
            packet.put("qaReviewerUserId", finding.getQaReviewerUserId());
            packet.put("qaReviewerUsername", finding.getQaReviewerUsername());
            packet.put("qaReviewedRunOwnerUserId", finding.getQaReviewedRunOwnerUserId());
            packet.put("qaReviewedAt", finding.getQaReviewedAt());
            packet.put("qaReviewComment", finding.getQaReviewComment());

            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(packet);
            Path temporary = directory.resolve("reproduction.json.tmp");
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicMoveUnavailable) {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            }
            String relative = workspace.relativize(output).toString().replace('\\', '/');
            String sha256 = sha256Hex(bytes);
            finding.setReproductionEvidencePath(relative);
            finding.setReproductionEvidenceSha256(sha256);
            return new EvidenceArtifact(relative, sha256);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("写入复现证据包失败：" + e.getMessage());
        }
    }

    private void checkText(List<String> issues, String field, String label, String raw, int minLength) {
        String text = value(raw);
        if (text.isBlank()) {
            issues.add(field + ": 缺少" + label);
        } else if (text.length() < minLength) {
            issues.add(field + ": " + label + "过短（至少 " + minLength + " 个字符）");
        }
    }

    private String value(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalize(String value) {
        return value(value).replaceAll("\\s+", " ").toLowerCase();
    }

    private String sha256Hex(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder(64);
        for (byte b : digest) out.append(String.format("%02X", b));
        return out.toString();
    }

    public record Assessment(boolean complete, int score, List<String> issues) {}
    public record EvidenceArtifact(String path, String sha256) {}
}
