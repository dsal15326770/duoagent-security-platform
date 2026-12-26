package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.repository.*;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.AuthorizedShellService;
import com.canjian.multiagent.service.RealtimeEventService;
import com.canjian.multiagent.service.WorkspaceImportService;
import com.canjian.multiagent.service.MissionDialogueService;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final AgentTaskExecutionRepository agentTaskRepo;
    private final LedgerCellRepository ledgerRepo;
    private final VerifierExecutionRepository verifierRepo;
    private final ModelContinuityCheckpointRepository continuityRepo;
    private final PayloadReplayRecordRepository payloadReplayRepo;
    private final C2OperationRecordRepository c2OperationRepo;
    private final AgentNodeTaskRepository agentNodeTaskRepo;
    private final MissionDialogueMessageRepository dialogueRepo;
    private final MissionDialogueService dialogueService;
    private final AgentNodeRepository agentNodeRepo;
    private final AuthorizedShellService authorizedShellService;
    private final OrchestratorService orchestratorService;
    private final WorkspaceImportService workspaceImportService;
    private final RealtimeEventService realtimeEvents;
    private final AuthService authService;

    @org.springframework.beans.factory.annotation.Autowired
    public RunController(
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            AgentTaskExecutionRepository agentTaskRepo,
            LedgerCellRepository ledgerRepo,
            VerifierExecutionRepository verifierRepo,
            ModelContinuityCheckpointRepository continuityRepo,
            PayloadReplayRecordRepository payloadReplayRepo,
            C2OperationRecordRepository c2OperationRepo,
            AgentNodeTaskRepository agentNodeTaskRepo,
            AgentNodeRepository agentNodeRepo,
            AuthorizedShellService authorizedShellService,
            OrchestratorService orchestratorService,
            WorkspaceImportService workspaceImportService,
            RealtimeEventService realtimeEvents,
            AuthService authService,
            MissionDialogueMessageRepository dialogueRepo,
            MissionDialogueService dialogueService
    ) {
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.agentTaskRepo = agentTaskRepo;
        this.ledgerRepo = ledgerRepo;
        this.verifierRepo = verifierRepo;
        this.continuityRepo = continuityRepo;
        this.payloadReplayRepo = payloadReplayRepo;
        this.c2OperationRepo = c2OperationRepo;
        this.agentNodeTaskRepo = agentNodeTaskRepo;
        this.agentNodeRepo = agentNodeRepo;
        this.authorizedShellService = authorizedShellService;
        this.orchestratorService = orchestratorService;
        this.workspaceImportService = workspaceImportService;
        this.realtimeEvents = realtimeEvents;
        this.authService = authService;
        this.dialogueRepo = dialogueRepo;
        this.dialogueService = dialogueService;
    }

    /** Compatibility constructor for focused controller unit tests. */
    public RunController(AssessmentRunRepository runRepo, SecurityFindingRepository findingRepo,
            AgentTaskExecutionRepository agentTaskRepo, LedgerCellRepository ledgerRepo,
            VerifierExecutionRepository verifierRepo, ModelContinuityCheckpointRepository continuityRepo,
            PayloadReplayRecordRepository payloadReplayRepo, C2OperationRecordRepository c2OperationRepo,
            AgentNodeTaskRepository agentNodeTaskRepo, AgentNodeRepository agentNodeRepo,
            AuthorizedShellService authorizedShellService, OrchestratorService orchestratorService,
            WorkspaceImportService workspaceImportService, RealtimeEventService realtimeEvents,
            AuthService authService) {
        this(runRepo, findingRepo, agentTaskRepo, ledgerRepo, verifierRepo, continuityRepo,
                payloadReplayRepo, c2OperationRepo, agentNodeTaskRepo, agentNodeRepo,
                authorizedShellService, orchestratorService, workspaceImportService, realtimeEvents,
                authService, null, null);
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRuns() {
        var user = AuthContext.requireUser();
        List<AssessmentRun> runs = user.isAdmin()
                ? runRepo.findAllByOrderByCreatedAtDesc()
                : runRepo.findByOwnerUserIdOrderByCreatedAtDesc(user.id());
        if (runs.isEmpty()) {
            return List.of();
        }
        List<Long> runIds = runs.stream().map(AssessmentRun::getId).toList();
        var findingsByRun = findingRepo.findByRunIdIn(runIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(f -> f.getRunId()));
        var agentsByRun = agentTaskRepo.findByRunIdIn(runIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(a -> a.getRunId()));
        Map<Long, Long> ledgerCounts = new HashMap<>();
        for (Object[] pair : ledgerRepo.countGroupedByRunId(runIds)) {
            ledgerCounts.put(((Number) pair[0]).longValue(), ((Number) pair[1]).longValue());
        }

        return runs.stream().map(run -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("run", run);
            var findings = findingsByRun.getOrDefault(run.getId(), List.of());
            row.put("findingCount", findings.size());
            row.put("criticalCount", findings.stream().filter(f -> "CRITICAL".equalsIgnoreCase(f.getSeverity())).count());
            row.put("highCount", findings.stream().filter(f -> "HIGH".equalsIgnoreCase(f.getSeverity())).count());
            row.put("mediumCount", findings.stream().filter(f -> "MEDIUM".equalsIgnoreCase(f.getSeverity())).count());
            row.put("lowCount", findings.stream().filter(f -> "LOW".equalsIgnoreCase(f.getSeverity())).count());
            row.put("urlCount", findings.stream().map(f -> f.getTargetUrl()).filter(Objects::nonNull).distinct().count());
            row.put("ledgerCount", ledgerCounts.getOrDefault(run.getId(), 0L));
            var agents = agentsByRun.getOrDefault(run.getId(), List.of());
            row.put("activatedAgents", agents.stream().filter(a -> a.isActivated()).count());
            row.put("completedAgents", agents.stream().filter(a -> "COMPLETED".equals(a.getStatus())).count());
            row.put("runningAgents", agents.stream().filter(a -> "RUNNING".equals(a.getStatus())).count());
            row.put("pausedAgents", agents.stream().filter(a -> "PAUSED".equals(a.getStatus())).count());
            row.put("stoppedAgents", agents.stream().filter(a -> "STOPPED".equals(a.getStatus())).count());
            row.put("customTaskAgents", agents.stream().filter(a -> a.getCustomTaskPrompt() != null && !a.getCustomTaskPrompt().isBlank()).count());
            return row;
        }).toList();
    }

    @GetMapping("/{id}")
    public AssessmentRun getRun(@PathVariable Long id) {
        return authService.requireRunAccess(id);
    }

    @PostMapping
    public AssessmentRun createRun(@Valid @RequestBody CreateRunRequest req) {
        AuthContext.requireUser();
        return orchestratorService.createRun(req);
    }

    @PostMapping("/import-workspace")
    public AssessmentRun importWorkspace(@Valid @RequestBody ImportWorkspaceRequest req) {
        authService.requireAdmin();
        return workspaceImportService.importWorkspace(req.workspaceDir(), req.runName(), req.regionKey(), req.targetUrl());
    }

    @PostMapping("/{id}/advance")
    public Map<String, Object> advanceWave(@PathVariable Long id) {
        authService.requireRunAccess(id);
        return orchestratorService.advanceNextWave(id);
    }

    @PostMapping("/{id}/pause")
    public Map<String, Object> pauseRun(@PathVariable Long id, @RequestBody(required = false) RunControlRequest req) {
        authService.requireRunAccess(id);
        return orchestratorService.pauseRun(id, req != null ? req.reason() : null);
    }

    @PostMapping("/{id}/resume")
    public Map<String, Object> resumeRun(@PathVariable Long id, @RequestBody(required = false) RunControlRequest req) {
        authService.requireRunAccess(id);
        boolean resumePaused = req == null || !Boolean.FALSE.equals(req.resumePausedAgents());
        return orchestratorService.resumeRun(id, resumePaused, req != null ? req.reason() : null);
    }

    @PostMapping("/{id}/stop")
    public Map<String, Object> stopRun(@PathVariable Long id, @RequestBody(required = false) RunControlRequest req) {
        authService.requireRunAccess(id);
        return orchestratorService.stopRun(id, req != null ? req.reason() : null);
    }

    @PatchMapping("/{id}/execution-mode")
    public AssessmentRun updateExecutionMode(@PathVariable Long id, @RequestBody UpdateExecutionModeRequest req) {
        authService.requireRunAccess(id);
        return orchestratorService.updateExecutionMode(id, req != null ? req.executionMode() : "MANUAL");
    }

    @PostMapping("/{id}/objective/next-step")
    public Map<String, Object> advanceObjectiveStep(
            @PathVariable Long id,
            @RequestBody(required = false) ObjectiveStepRequest req
    ) {
        authService.requireRunAccess(id);
        return orchestratorService.advanceObjectiveStep(id, req);
    }

    @PostMapping("/{id}/objective/evaluate")
    public AssessmentRun updateObjective(
            @PathVariable Long id,
            @RequestBody UpdateObjectiveRequest req
    ) {
        authService.requireRunAccess(id);
        return orchestratorService.updateObjective(id, req);
    }

    @PostMapping("/{id}/signals")
    public AssessmentRun updateSignals(@PathVariable Long id, @RequestBody ActivateSignalsRequest req) {
        authService.requireRunAccess(id);
        return orchestratorService.updateActiveSignals(id, req.signals());
    }

    @PatchMapping("/{id}/runtime-config")
    public AssessmentRun updateRuntimeConfig(@PathVariable Long id, @RequestBody UpdateRunRuntimeConfigRequest req) {
        authService.requireRunAccess(id);
        return orchestratorService.updateRunRuntimeConfig(id, req);
    }

    @GetMapping("/{id}/commander-log")
    public Map<String, String> commanderLog(@PathVariable Long id) {
        authService.requireRunAccess(id);
        return Map.of("content", orchestratorService.readCommanderLog(id));
    }

    @GetMapping("/{id}/workspace-files")
    public List<Map<String, Object>> workspaceFiles(@PathVariable Long id) {
        AssessmentRun run = authService.requireRunAccess(id);
        if (run.getWorkspacePath() == null) return List.of();
        Path root = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) return List.of();
        List<Map<String, Object>> items = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, 6)) {
            Path realRoot = root.toRealPath();
            walk.filter(Files::isRegularFile).limit(2000).forEach(p -> {
                String rel = root.relativize(p).toString().replace("\\", "/");
                try {
                    if (!p.toRealPath().startsWith(realRoot)) return;
                    items.add(Map.of(
                            "path", rel,
                            "name", p.getFileName().toString(),
                            "size", Files.size(p)
                    ));
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
        items.sort(Comparator.comparing(m -> String.valueOf(m.get("path"))));
        return items;
    }

    @GetMapping("/{id}/workspace-file-content")
    public Map<String, String> workspaceFileContent(@PathVariable Long id, @RequestParam String path) throws IOException {
        if (path == null || path.isBlank() || path.contains("\0")) {
            throw new IllegalArgumentException("Invalid file path");
        }
        AssessmentRun run = authService.requireRunAccess(id);
        Path root = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
        Path target = root.resolve(path).toAbsolutePath().normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            throw new IllegalArgumentException("Workspace file not found: " + path);
        }
        Path realRoot = root.toRealPath();
        Path realTarget = target.toRealPath();
        if (!realTarget.startsWith(realRoot)) {
            throw new IllegalArgumentException("Symlink traversal denied: " + path);
        }
        long size = Files.size(realTarget);
        String content = size > 300_000
                ? new String(Files.readAllBytes(realTarget), 0, 300_000, StandardCharsets.UTF_8) + "\n\n... [Truncated at 300KB]"
                : Files.readString(realTarget, StandardCharsets.UTF_8);
        return Map.of("path", path, "content", content);
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, Object> deleteRun(@PathVariable Long id) {
        authService.requireRunAccess(id);
        // Remove the run-bound shell capability before deleting its tasks and run row.
        // This shares the deletion transaction; an unbind failure aborts the delete.
        for (AgentNode node : agentNodeRepo.findByAuthorizedRunIdOrderByUpdatedAtDesc(id)) {
            authorizedShellService.unbindNode(id, node.getNodeId());
        }
        findingRepo.deleteByRunId(id);
        agentTaskRepo.deleteByRunId(id);
        ledgerRepo.deleteByRunId(id);
        verifierRepo.deleteByRunId(id);
        continuityRepo.deleteByRunId(id);
        payloadReplayRepo.deleteByRunId(id);
        c2OperationRepo.deleteByRunId(id);
        agentNodeTaskRepo.deleteByRunId(id);
        if (dialogueRepo != null) dialogueRepo.deleteByRunId(id);
        runRepo.deleteById(id);
        if (dialogueService != null) dialogueService.forgetRun(id);
        realtimeEvents.broadcast("run-updated", Map.of("runId", id, "action", "deleted"));
        return Map.of("deleted", true, "id", id);
    }
}
