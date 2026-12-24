package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class FindingReproductionServiceTest {

    @TempDir Path tempDir;
    private final FindingReproductionService service = new FindingReproductionService(new ObjectMapper());

    @Test
    void completePacketIsRecordedAndWrittenAsHashedArtifact() throws Exception {
        SecurityFinding finding = completeFinding();
        finding.setId(7L);
        finding.setFindingCode("VULN-007");
        finding.setQaStatus("PENDING");
        FindingReproductionService.Assessment result = service.enforceAndApply(finding, "RECORDED");

        assertTrue(result.complete());
        assertEquals(100, finding.getReproductionQualityScore());
        assertEquals("RECORDED", finding.getVerificationStatus());

        AssessmentRun run = new AssessmentRun();
        run.setRunCode("RUN-TEST");
        run.setWorkspacePath(tempDir.toString());
        var artifact = service.writeEvidencePackage(run, finding);
        assertTrue(Files.isRegularFile(tempDir.resolve(artifact.path())));
        assertEquals(64, artifact.sha256().length());
        assertEquals(artifact.sha256(), finding.getReproductionEvidenceSha256());
    }

    @Test
    void incompleteOrTemplatePacketIsRejected() {
        SecurityFinding finding = completeFinding();
        finding.setResponseSnapshot("<PASTE_OBSERVED_RESPONSE_STATUS_AND_HEADERS>");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.enforceAndApply(finding, "RECORDED"));
        assertTrue(error.getMessage().contains("模板占位"));
    }

    @Test
    void placeholderInAnyReproductionFieldIsRejected() {
        SecurityFinding finding = completeFinding();
        finding.setReproductionPrerequisites("测试角色已准备，但对象状态仍为 <PASTE_OBJECT_STATE>，等待后续补充完整环境细节。");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.enforceAndApply(finding, "RECORDED"));
        assertTrue(error.getMessage().contains("模板占位"));
    }

    @Test
    void executableReproductionCommandIsMandatory() {
        SecurityFinding finding = completeFinding();
        finding.setReproductionCurl(null);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.enforceAndApply(finding, "RECORDED"));
        assertTrue(error.getMessage().contains("reproductionCurl"));
    }

    @Test
    void legacyIncompletePacketCanNeverRemainVerified() {
        SecurityFinding finding = completeFinding();
        finding.setQaStatus("APPROVED");
        finding.setVerificationStatus("VERIFIED");
        finding.setObservedResult("<PASTE_OBSERVED_RESULT>");

        FindingReproductionService.Assessment result = service.assessAndApply(finding);

        assertFalse(result.complete());
        assertEquals("INCOMPLETE", finding.getReproductionQualityStatus());
        assertEquals("NEEDS_DETAIL", finding.getVerificationStatus());
    }

    @Test
    void verifiedRequiresIndependentQaApproval() {
        SecurityFinding finding = completeFinding();
        finding.setQaStatus("PENDING");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.enforceAndApply(finding, "VERIFIED"));
        assertTrue(error.getMessage().contains("QA"));
    }

    @Test
    void approvedStringWithoutReviewerAuditFactsCannotBecomeVerified() {
        SecurityFinding finding = completeFinding();
        finding.setQaStatus("APPROVED");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.enforceAndApply(finding, "VERIFIED"));

        assertTrue(error.getMessage().contains("QA"));
        assertEquals("RECORDED", finding.getVerificationStatus());
    }

    @Test
    void differentAuthenticatedReviewerCanUnlockVerified() {
        SecurityFinding finding = completeFinding();
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(22L);
        finding.setQaReviewerUsername("reviewer-b");
        finding.setQaReviewedRunOwnerUserId(11L);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Reviewed the complete request and response evidence independently.");

        FindingReproductionService.Assessment result = service.enforceAndApply(finding, "VERIFIED");

        assertTrue(result.complete());
        assertEquals("VERIFIED", finding.getVerificationStatus());
    }

    private SecurityFinding completeFinding() {
        SecurityFinding finding = new SecurityFinding();
        finding.setTitle("订单详情接口缺少对象级权限校验");
        finding.setTargetUrl("https://target.example.local/api/orders/1002");
        finding.setEndpoint("/api/orders/1002");
        finding.setHttpMethod("GET");
        finding.setVerificationPayload("path.id=1002；基线对象=1001；核验对象=1002；编码方式为十进制原值");
        finding.setReproductionPrerequisites("测试账号角色为普通用户A，预置用户B订单1002，隔离环境版本2026.12");
        finding.setReproductionSteps("1. 核对授权范围和测试时间窗并登录普通用户A。\n2. 请求用户A自己的订单1001并保存基线响应。\n3. 将路径对象替换为用户B订单1002并保存完整请求。\n4. 对比响应状态、长度、ownerId和订单字段。\n5. 注销会话并删除测试订单，确认恢复基线。");
        finding.setRequestSnapshot("GET /api/orders/1002 HTTP/1.1\nHost: target.example.local\nAuthorization: Bearer <REDACTED_TOKEN>\nAccept: application/json");
        finding.setResponseSnapshot("HTTP/1.1 200 OK\nContent-Type: application/json\nContent-Length: 128\n\n{\"id\":1002,\"ownerId\":\"user-b\",\"amount\":\"<REDACTED>\"}");
        finding.setExpectedResult("服务端应返回 403 或 404，并且不得返回其他用户的订单字段。");
        finding.setObservedResult("连续三次均返回 200，响应 ownerId 为 user-b，响应长度稳定为 128 字节。");
        finding.setCleanupSteps("注销临时会话，删除测试订单并重新发送基线请求确认对象状态恢复且临时令牌失效。");
        finding.setReproductionCurl("curl -i -H \"Authorization: Bearer ${AUTH_TOKEN_HANDLE}\" https://target.example.local/api/orders/1002");
        return finding;
    }
}
