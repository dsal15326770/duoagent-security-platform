package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.AuthorizedShellDispatchRequest;
import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AgentNodeAuditLogRepository;
import com.canjian.multiagent.repository.AgentNodeRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthorizedShellServiceTest {

    @TempDir Path tempDir;
    AgentNodeRepository nodeRepo = mock(AgentNodeRepository.class);
    AgentNodeTaskRepository taskRepo = mock(AgentNodeTaskRepository.class);
    AgentNodeAuditLogRepository auditRepo = mock(AgentNodeAuditLogRepository.class);
    AssessmentRunRepository runRepo = mock(AssessmentRunRepository.class);
    GatePolicyService gates = mock(GatePolicyService.class);
    ObjectMapper mapper = new ObjectMapper();
    AuthorizedShellService service;
    AssessmentRun run;
    AgentNode node;

    @BeforeEach
    void setUp() {
        run = new AssessmentRun();
        run.setId(9L);
        run.setRunCode("RUN-SHELL-9");
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setAuthorizationRef("AUTH-SHELL-9");
        run.setAuthorizedScope("node-shell-9");
        run.setObjectiveTitle("验证授权命令执行与证据闭环");
        run.setWorkspacePath(tempDir.toString());
        node = new AgentNode();
        node.setNodeId("node-shell-9");
        node.setName("QA shell node");
        node.setStatus("ACTIVE");
        node.setAuthorizedRunId(9L);
        when(runRepo.findById(9L)).thenReturn(Optional.of(run));
        when(nodeRepo.findByNodeId("node-shell-9")).thenReturn(Optional.of(node));
        when(gates.isC2InteractiveEnabled(9L)).thenReturn(true);
        when(gates.isShellInteractiveEnabled(9L)).thenReturn(true);
        when(gates.getPolicy(9L)).thenReturn(Map.of("shellMaxTimeoutSeconds", 300, "shellMaxOutputBytes", 131072));
        when(taskRepo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(auditRepo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        service = new AuthorizedShellService(nodeRepo, taskRepo, auditRepo, runRepo, gates, mapper);
    }

    @Test
    void dispatchRequiresPerCommandAuthorizationConfirmation() {
        var request = new AuthorizedShellDispatchRequest(
                "node-shell-9", "Write-Output QA", "POWERSHELL", null, null,
                30, 4096, "复现授权目标并记录输出", false
        );
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.dispatch(9L, request));
        assertTrue(error.getMessage().contains("显式确认"));
        verify(taskRepo, never()).save(any());
    }

    @Test
    void dispatchBindsCommandAndEvidenceToRunAndNode() throws Exception {
        var request = new AuthorizedShellDispatchRequest(
                "node-shell-9", "Write-Output CANJIAN_SHELL_OK", "POWERSHELL", "", "",
                30, 4096, "复现授权目标并记录输出", true
        );
        AgentNodeTask task = service.dispatch(9L, request);
        assertEquals("AUTHORIZED_SHELL", task.getActionType());
        assertEquals("PENDING", task.getStatus());
        assertEquals(64, task.getCommandSha256().length());
        assertTrue(task.getParamsJson().contains("CANJIAN_SHELL_OK"));
        assertTrue(service.canDispatch(task));

        String result = mapper.writeValueAsString(Map.of(
                "success", true,
                "summary", "Authorized shell completed",
                "durationMs", 12,
                "data", Map.of(
                        "commandSha256", task.getCommandSha256(),
                        "stdout", "CANJIAN_SHELL_OK\n",
                        "stderr", "",
                        "exitCode", 0,
                        "timedOut", false
                )
        ));
        service.validateAndPersistEvidence(task, result);
        assertNotNull(task.getEvidencePath());
        assertNotNull(task.getEvidenceSha256());
        assertEquals(64, task.getEvidenceSha256().length());
        assertTrue(Files.isRegularFile(tempDir.resolve(task.getEvidencePath())));
        String evidence = Files.readString(tempDir.resolve(task.getEvidencePath()));
        assertTrue(evidence.contains("CANJIAN_SHELL_OK"));
        assertTrue(evidence.contains("AUTH-SHELL-9"));
    }

    @Test
    void closedGatePreventsDispatch() {
        when(gates.isShellInteractiveEnabled(9L)).thenReturn(false);
        var request = new AuthorizedShellDispatchRequest(
                "node-shell-9", "whoami", "AUTO", null, null,
                30, 4096, "复现授权目标并记录输出", true
        );
        assertThrows(IllegalStateException.class, () -> service.dispatch(9L, request));
    }

    @Test
    void unbindRevokesRunReferenceAndShellActionBeforeRunDeletion() {
        node.setAllowedActionsJson("[\"HEALTH_CHECK\",\"AUTHORIZED_SHELL\"]");
        node.setShellBoundBy("admin");
        node.setShellBoundAt(java.time.Instant.now());
        when(nodeRepo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskRepo.findByRunIdAndActionTypeOrderByCreatedAtDesc(9L, "AUTHORIZED_SHELL"))
                .thenReturn(List.of());
        AgentNode result = service.unbindNode(9L, node.getNodeId());
        assertNull(result.getAuthorizedRunId());
        assertNull(result.getShellBoundBy());
        assertNull(result.getShellBoundAt());
        assertFalse(result.getAllowedActionsJson().contains("AUTHORIZED_SHELL"));
        verify(nodeRepo).save(node);
    }
}
