package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.AgentActionRequest;
import com.canjian.multiagent.dto.RequestDtos.BatchAgentActionRequest;
import com.canjian.multiagent.dto.RequestDtos.UpdateAgentTaskConfigRequest;
import com.canjian.multiagent.dto.SkillRegistryDtos.AgentSpec;
import com.canjian.multiagent.dto.SkillRegistryDtos.HandoffEdgeSpec;
import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.OrchestratorService;
import com.canjian.multiagent.service.SkillRegistryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/runs/{runId}/agents")
public class AgentController {

    private final AgentTaskExecutionRepository agentTaskRepo;
    private final OrchestratorService orchestratorService;
    private final SkillRegistryService skillRegistry;
    private final ObjectMapper objectMapper;
    private final AuthService authService;

    public AgentController(
            AgentTaskExecutionRepository agentTaskRepo,
            OrchestratorService orchestratorService,
            SkillRegistryService skillRegistry,
            ObjectMapper objectMapper,
            AuthService authService
    ) {
        this.agentTaskRepo = agentTaskRepo;
        this.orchestratorService = orchestratorService;
        this.skillRegistry = skillRegistry;
        this.objectMapper = objectMapper;
        this.authService = authService;
    }

    @GetMapping
    public List<AgentTaskExecution> listAgents(
            @PathVariable Long runId,
            @RequestParam(required = false) String team,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean onlyActivated
    ) {
        authService.requireRunAccess(runId);
        return agentTaskRepo.findByRunIdOrderByAgentIdAsc(runId).stream()
                .filter(a -> team == null || team.isBlank() || "ALL".equalsIgnoreCase(team) || team.equalsIgnoreCase(a.getTeam()))
                .filter(a -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) || status.equalsIgnoreCase(a.getStatus()))
                .filter(a -> onlyActivated == null || !onlyActivated || a.isActivated())
                .toList();
    }

    @GetMapping("/graph")
    public Map<String, Object> dagGraph(@PathVariable Long runId, @RequestParam(defaultValue = "true") boolean onlyActivated) {
        authService.requireRunAccess(runId);
        List<AgentTaskExecution> all = agentTaskRepo.findByRunIdOrderByAgentIdAsc(runId);
        List<AgentTaskExecution> visible = onlyActivated
                ? all.stream().filter(AgentTaskExecution::isActivated).toList()
                : all;
        Set<Integer> visibleIds = new HashSet<>();
        visible.forEach(a -> visibleIds.add(a.getAgentId()));

        List<Map<String, Object>> nodes = new ArrayList<>();
        List<Map<String, Object>> edges = new ArrayList<>();

        Map<String, Integer> phaseX = new HashMap<>();
        phaseX.put("P0_CONTROL", 0);
        phaseX.put("P1_RECON", 1);
        phaseX.put("P1_REVERSE_ANALYSIS", 2);
        phaseX.put("P1_REPRO_VALIDATION", 3);
        phaseX.put("P2_SPECIALIST_VALIDATION", 4);
        phaseX.put("P4_FOOTHOLD_RECON", 5);
        phaseX.put("P5_HOST_PATHS", 6);
        phaseX.put("P6_IDENTITY_PATHS", 7);
        phaseX.put("P6_OPTIONAL_HIGH_RISK", 7);
        phaseX.put("P7_PATH_MODEL", 8);
        phaseX.put("P7_PATH_VALIDATE", 9);
        phaseX.put("P8_QA", 10);
        phaseX.put("P8_CHAIN_QA", 11);
        phaseX.put("P9_REPORT", 12);
        // Legacy T1..T6 fallback
        phaseX.put("T1", 0);
        phaseX.put("T2", 1);
        phaseX.put("T3", 2);
        phaseX.put("T4", 6);
        phaseX.put("T4.5", 7);
        phaseX.put("T5", 8);
        phaseX.put("T6", 10);

        Map<String, Integer> phaseCounters = new HashMap<>();
        Set<String> seenEdges = new HashSet<>();

        for (AgentTaskExecution a : visible) {
            Optional<AgentSpec> specOpt = skillRegistry.getAgent(a.getAgentId());
            String phase = a.getPhase() != null ? a.getPhase() : specOpt.map(AgentSpec::phase).orElse("P2_SPECIALIST_VALIDATION");
            int col = phaseX.getOrDefault(phase, 4);
            int row = phaseCounters.merge(phase, 1, Integer::sum);

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", String.valueOf(a.getAgentId()));
            node.put("agentId", a.getAgentId());
            node.put("name", a.getAgentId() + " · " + a.getAgentCode());
            node.put("code", a.getAgentCode());
            node.put("team", a.getTeam());
            node.put("phase", phase);
            node.put("status", a.getStatus());
            node.put("activated", a.isActivated());
            node.put("safetyLocked", a.isSafetyLocked());
            node.put("findingsCount", a.getFindingsCount());
            node.put("outputFile", a.getOutputFile());
            node.put("customTaskPrompt", a.getCustomTaskPrompt());
            node.put("customTargetScope", a.getCustomTargetScope());
            node.put("assignedModelName", a.getAssignedModelName());
            node.put("priority", a.getPriority());
            node.put("bypassDependencies", a.isBypassDependencies());
            node.put("toolchainProfile", specOpt.map(AgentSpec::toolchainProfile).orElse(""));
            node.put("footholdProducer", specOpt.map(AgentSpec::footholdCandidateProducer).orElse(false));
            node.put("mutationCapable", specOpt.map(AgentSpec::mutationCapable).orElse(false));
            node.put("cleanupRequired", specOpt.map(AgentSpec::cleanupRequired).orElse(false));
            node.put("dependencyMode", specOpt.map(AgentSpec::dependencyMode).orElse("all"));
            node.put("producesCount", specOpt.map(s -> s.produces().size()).orElse(0));
            node.put("handoffsCount", specOpt.map(s -> s.handoffTo().size()).orElse(0));
            node.put("x", col * 230);
            node.put("y", row * 68);
            nodes.add(node);

            // Prefer explicit v2026.12.3 typed handoff edges when available
            if (specOpt.isPresent() && !specOpt.get().handoffTo().isEmpty()) {
                for (HandoffEdgeSpec h : specOpt.get().handoffTo()) {
                    if (visibleIds.contains(h.toAgentId())) {
                        String key = a.getAgentId() + "->" + h.toAgentId();
                        if (seenEdges.add(key)) {
                            Map<String, Object> edge = new LinkedHashMap<>();
                            edge.put("source", String.valueOf(a.getAgentId()));
                            edge.put("target", String.valueOf(h.toAgentId()));
                            edge.put("edgeType", h.edgeType());
                            edge.put("artifactsCount", h.artifacts().size());
                            edges.add(edge);
                        }
                    }
                }
            }
            // Also include any dependency edges not yet represented
            List<Integer> deps = parseDeps(a.getDependsOnJson());
            for (Integer dep : deps) {
                if (visibleIds.contains(dep)) {
                    String key = dep + "->" + a.getAgentId();
                    if (seenEdges.add(key)) {
                        Map<String, Object> edge = new LinkedHashMap<>();
                        edge.put("source", String.valueOf(dep));
                        edge.put("target", String.valueOf(a.getAgentId()));
                        edge.put("edgeType", "required");
                        edge.put("artifactsCount", 0);
                        edges.add(edge);
                    }
                }
            }
        }
        return Map.of("nodes", nodes, "edges", edges, "totalAgents", all.size(), "visibleAgents", visible.size());
    }

    @PostMapping("/{agentId}/action")
    public AgentTaskExecution executeAction(
            @PathVariable Long runId,
            @PathVariable Integer agentId,
            @RequestBody AgentActionRequest req
    ) {
        authService.requireRunAccess(runId);
        return orchestratorService.handleAgentAction(runId, agentId, req);
    }

    @PutMapping("/{agentId}/task-config")
    public AgentTaskExecution updateTaskConfig(
            @PathVariable Long runId,
            @PathVariable Integer agentId,
            @RequestBody UpdateAgentTaskConfigRequest req
    ) {
        authService.requireRunAccess(runId);
        return orchestratorService.updateAgentTaskConfig(runId, agentId, req);
    }

    @PostMapping("/batch-action")
    public Map<String, Object> batchAction(
            @PathVariable Long runId,
            @RequestBody BatchAgentActionRequest req
    ) {
        authService.requireRunAccess(runId);
        return orchestratorService.handleBatchAgentAction(runId, req);
    }

    private List<Integer> parseDeps(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, objectMapper.getTypeFactory().constructCollectionType(List.class, Integer.class));
        } catch (Exception e) {
            return List.of();
        }
    }
}
