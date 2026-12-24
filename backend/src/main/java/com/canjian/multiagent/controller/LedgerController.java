package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.DashboardDtos.LedgerStats;
import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.model.LedgerCell;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.LedgerCellRepository;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.DashboardService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.RealtimeEventService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/runs/{runId}/ledger")
public class LedgerController {

    private final LedgerCellRepository ledgerRepo;
    private final AssessmentRunRepository runRepo;
    private final DashboardService dashboardService;
    private final OrchestratorService orchestratorService;
    private final RealtimeEventService realtimeEvents;
    private final AuthService authService;

    public LedgerController(
            LedgerCellRepository ledgerRepo,
            AssessmentRunRepository runRepo,
            DashboardService dashboardService,
            OrchestratorService orchestratorService,
            RealtimeEventService realtimeEvents,
            AuthService authService
    ) {
        this.ledgerRepo = ledgerRepo;
        this.runRepo = runRepo;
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
        String nextStatus = req.status() != null ? req.status().trim().toUpperCase(Locale.ROOT) : cell.getStatus();
        String nextEvidencePath = req.evidencePath() != null ? req.evidencePath().trim() : cell.getEvidencePath();
        if (req.encodingsTested() != null && (req.encodingsTested() < 0
                || (cell.getEncodingsRequired() != null && req.encodingsTested() > cell.getEncodingsRequired()))) {
            throw new IllegalArgumentException("encodingsTested 必须处于 0 到 encodingsRequired 之间");
        }
        if ("CLOSED".equals(nextStatus)) {
            String result = req.result() != null ? req.result().trim() : cell.getResult();
            Integer tested = req.encodingsTested() != null ? req.encodingsTested() : cell.getEncodingsTested();
            String note = req.note() != null ? req.note().trim() : cell.getNote();
            if (result == null || !Set.of("CONFIRMED", "NO-RESULT").contains(result)) {
                throw new IllegalArgumentException("关格必须明确 CONFIRMED 或 NO-RESULT 结论");
            }
            if (tested == null || tested < 1 || ("NO-RESULT".equals(result)
                    && cell.getEncodingsRequired() != null && tested < cell.getEncodingsRequired())) {
                throw new IllegalArgumentException("关格必须有实际编码测试；NO-RESULT 须完成全部要求的编码数");
            }
            if (note == null || note.isBlank()) {
                throw new IllegalArgumentException("关格必须记录实际测试过程与证据对应说明");
            }
            validateEvidencePath(runId, nextEvidencePath);
        }
        if (req.status() != null) cell.setStatus(req.status().toUpperCase());
        if (req.encodingsTested() != null) cell.setEncodingsTested(req.encodingsTested());
        if (req.result() != null) cell.setResult(req.result());
        if (req.evidencePath() != null) cell.setEvidencePath(req.evidencePath());
        if (req.agentRef() != null) cell.setAgentRef(req.agentRef());
        if (req.note() != null) cell.setNote(req.note());

        LedgerCell saved = ledgerRepo.save(cell);
        realtimeEvents.broadcast("ledger-updated", Map.of("runId", runId, "cellId", cellId, "status", saved.getStatus()));
        return saved;
    }

    private void validateEvidencePath(Long runId, String evidencePath) {
        if (evidencePath == null || evidencePath.isBlank()) {
            throw new IllegalStateException("账本门禁约束: 关格 (CLOSED) 必须绑定实际存在的证据文件");
        }
        AssessmentRun run = runRepo.findById(runId)
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
        if (run.getWorkspacePath() == null || run.getWorkspacePath().isBlank()) {
            throw new IllegalStateException("任务缺少工作区，无法验证证据文件");
        }
        try {
            Path relative = Path.of(evidencePath);
            if (relative.isAbsolute()) throw new IllegalArgumentException("证据路径必须相对任务工作区");
            Path workspace = Path.of(run.getWorkspacePath()).toRealPath();
            Path evidenceRoot = workspace.resolve("evidence").toRealPath();
            if (!evidenceRoot.startsWith(workspace)) throw new IllegalArgumentException("证据目录不得指向任务工作区外");
            Path file = workspace.resolve(relative).normalize();
            if (!file.startsWith(evidenceRoot) || !Files.isRegularFile(file)
                    || !file.toRealPath().startsWith(evidenceRoot) || Files.size(file) == 0) {
                throw new IllegalArgumentException("证据文件不存在、为空或不在任务 evidence/ 目录内");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("无法验证任务工作区中的证据文件", e);
        }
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
