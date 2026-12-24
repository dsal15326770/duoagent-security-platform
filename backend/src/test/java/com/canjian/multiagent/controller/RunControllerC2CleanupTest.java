package com.canjian.multiagent.controller;

import com.canjian.multiagent.repository.*;
import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.AuthorizedShellService;
import com.canjian.multiagent.service.RealtimeEventService;
import com.canjian.multiagent.service.WorkspaceImportService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class RunControllerC2CleanupTest {
    @Test void deletingRunAlsoDeletesDurableC2IoAndNodeTaskEvidence() {
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        SecurityFindingRepository findings = mock(SecurityFindingRepository.class);
        AgentTaskExecutionRepository agents = mock(AgentTaskExecutionRepository.class);
        LedgerCellRepository ledger = mock(LedgerCellRepository.class);
        VerifierExecutionRepository verifier = mock(VerifierExecutionRepository.class);
        ModelContinuityCheckpointRepository continuity = mock(ModelContinuityCheckpointRepository.class);
        PayloadReplayRecordRepository replays = mock(PayloadReplayRecordRepository.class);
        C2OperationRecordRepository c2Logs = mock(C2OperationRecordRepository.class);
        AgentNodeTaskRepository nodeTasks = mock(AgentNodeTaskRepository.class);
        AgentNodeRepository nodes = mock(AgentNodeRepository.class);
        AuthorizedShellService shell = mock(AuthorizedShellService.class);
        AgentNode bound = new AgentNode(); bound.setNodeId("NODE-1"); bound.setAuthorizedRunId(42L);
        when(nodes.findByAuthorizedRunIdOrderByUpdatedAtDesc(42L)).thenReturn(java.util.List.of(bound));
        RunController controller = new RunController(runs, findings, agents, ledger, verifier, continuity,
                replays, c2Logs, nodeTasks, nodes, shell, mock(OrchestratorService.class), mock(WorkspaceImportService.class),
                mock(RealtimeEventService.class), mock(AuthService.class));
        assertEquals(true, controller.deleteRun(42L).get("deleted"));
        verify(shell).unbindNode(42L, "NODE-1");
        verify(c2Logs).deleteByRunId(42L);
        verify(nodeTasks).deleteByRunId(42L);
        verify(runs).deleteById(42L);
        org.mockito.InOrder order = inOrder(shell, nodeTasks, runs);
        order.verify(shell).unbindNode(42L, "NODE-1");
        order.verify(nodeTasks).deleteByRunId(42L);
        order.verify(runs).deleteById(42L);
    }
}
