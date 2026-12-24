package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.UpdateLedgerCellRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.LedgerCell;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.LedgerCellRepository;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.DashboardService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.RealtimeEventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LedgerControllerEvidenceTest {

    @TempDir Path workspace;

    @Test
    void closingRequiresAnExistingNonemptyWorkspaceEvidenceFile() throws Exception {
        LedgerCellRepository ledger = mock(LedgerCellRepository.class);
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        AssessmentRun run = new AssessmentRun();
        run.setWorkspacePath(workspace.toString());
        LedgerCell cell = new LedgerCell();
        cell.setRunId(1L);
        cell.setCellId("C000001");
        when(ledger.findByRunIdAndCellId(1L, "C000001")).thenReturn(Optional.of(cell));
        when(runs.findById(1L)).thenReturn(Optional.of(run));
        when(ledger.save(any())).thenAnswer(inv -> inv.getArgument(0));
        LedgerController controller = new LedgerController(ledger, runs, mock(DashboardService.class),
                mock(OrchestratorService.class), mock(RealtimeEventService.class), mock(AuthService.class));

        UpdateLedgerCellRequest request = new UpdateLedgerCellRequest("CLOSED", 1, "CONFIRMED",
                "evidence/request.txt", null, "manual review");
        assertThrows(IllegalArgumentException.class, () -> controller.updateCell(1L, "C000001", request));
        verify(ledger, never()).save(any());

        Files.createDirectories(workspace.resolve("evidence"));
        Files.writeString(workspace.resolve("evidence/request.txt"), "reviewed evidence");
        Files.writeString(workspace.resolve("scope.json"), "not a request/response artifact");
        assertThrows(IllegalArgumentException.class, () -> controller.updateCell(1L, "C000001",
                new UpdateLedgerCellRequest("CLOSED", 1, "CONFIRMED", "scope.json", null, "manual review")));
        assertThrows(IllegalArgumentException.class, () -> controller.updateCell(1L, "C000001",
                new UpdateLedgerCellRequest("CLOSED", 1, "NO-RESULT", "evidence/request.txt", null, "manual review")));
        assertEquals("CLOSED", controller.updateCell(1L, "C000001", request).getStatus());
        verify(ledger).save(any());
    }
}
