package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.DashboardDtos.LedgerStats;
import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.model.LedgerCell;
import com.canjian.multiagent.repository.LedgerCellRepository;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.DashboardService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.RealtimeEventService;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/runs/{runId}/ledger")
public class LedgerController {

    private final LedgerCellRepository ledgerRepo;
    private final DashboardService dashboardService;
    private final OrchestratorService orchestratorService;
    private final RealtimeEventService realtimeEvents;
    private final AuthService authService;

    public LedgerController(
            LedgerCellRepository ledgerRepo,
            DashboardService dashboardService,
            OrchestratorService orchestratorService,
            RealtimeEventService realtimeEvents,
            AuthService authService
    ) {
        this.ledgerRepo = ledgerRepo;
        this.dashboardService = dashboardService;
        this.orchestratorService = orchestratorService;
        this.realtimeEvents = realtimeEvents;
        this.authService = authService;
    }

    @GetMapping
    public List<LedgerCell> listCells(
            @PathVariable Long runId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String vulnClass
    ) {
        authService.requireRunAccess(runId);
        return ledgerRepo.findByRunIdOrderByCellIdAsc(runId).stream()
                .filter(c -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) || status.equalsIgnoreCase(c.getStatus()))
                .filter(c -> vulnClass == null || vulnClass.isBlank() || "ALL".equalsIgnoreCase(vulnClass) || vulnClass.equalsIgnoreCase(c.getVulnClass()))
                .toList();
    }

    @GetMapping("/stats")
    public LedgerStats stats(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return dashboardService.computeLedgerStats(runId);
    }

    @PostMapping("/generate")
    public List<LedgerCell> generate(@PathVariable Long runId, @RequestBody GenerateLedgerRequest req) {
        authService.requireRunAccess(runId);
        return orchestratorService.generateLedgerCells(runId, req);
    }

    @PatchMapping("/{cellId}")
    public LedgerCell updateCell(
            @PathVariable Long runId,
            @PathVariable String cellId,
            @RequestBody UpdateLedgerCellRequest req
    ) {
        authService.requireRunAccess(runId);
        LedgerCell cell = ledgerRepo.findByRunIdAndCellId(runId, cellId)
                .orElseThrow(() -> new IllegalArgumentException("Ledger cell not found: " + cellId));
        if (req.status() != null) cell.setStatus(req.status().toUpperCase());
        if (req.encodingsTested() != null) cell.setEncodingsTested(req.encodingsTested());
        if (req.result() != null) cell.setResult(req.result());
        if (req.evidencePath() != null) cell.setEvidencePath(req.evidencePath());
        if (req.agentRef() != null) cell.setAgentRef(req.agentRef());
        if (req.note() != null) cell.setNote(req.note());

        if ("CLOSED".equals(cell.getStatus()) && (cell.getEvidencePath() == null || cell.getEvidencePath().isBlank())) {
            throw new IllegalStateException("账本门禁约束: 关格 (CLOSED) 必须绑定证据路径 (evidencePath)");
        }
        LedgerCell saved = ledgerRepo.save(cell);
        realtimeEvents.broadcast("ledger-updated", Map.of("runId", runId, "cellId", cellId, "status", saved.getStatus()));
        return saved;
    }

    @GetMapping("/export-json")
    public Map<String, Object> exportLedgerJson(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        List<LedgerCell> cells = ledgerRepo.findByRunIdOrderByCellIdAsc(runId);
        List<Map<String, Object>> cellMaps = cells.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getCellId());
            m.put("endpoint", c.getEndpoint());
            m.put("vuln_class", c.getVulnClass());
            m.put("param_type", c.getParamType());
            m.put("scope", c.getScope());
            m.put("status", c.getStatus());
            m.put("encodings_required", c.getEncodingsRequired());
            m.put("encodings_tested", c.getEncodingsTested());
            m.put("result", c.getResult());
            m.put("evidence", c.getEvidencePath());
            m.put("agent", c.getAgentRef());
            m.put("ts", c.getUpdatedAt() != null ? c.getUpdatedAt().toString() : Instant.now().toString());
            m.put("note", c.getNote());
            return m;
        }).toList();

        return Map.of(
                "meta", Map.of(
                        "generated", Instant.now().toString(),
                        "total_cells", cells.size(),
                        "encodings_required", 40
                ),
                "cells", cellMaps
        );
    }
}
