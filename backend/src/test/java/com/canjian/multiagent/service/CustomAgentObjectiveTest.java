package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.RequestDtos.AgentActionRequest;
import com.canjian.multiagent.dto.RequestDtos.CreateRunRequest;
import com.canjian.multiagent.dto.RequestDtos.ObjectiveStepRequest;
import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.CustomAgentDefinition;
import com.canjian.multiagent.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomAgentObjectiveTest {
    @TempDir Path workspace;
    private final AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
    private final AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
    private final SkillRegistryService skills = mock(SkillRegistryService.class);
    private final GatePolicyService gates = mock(GatePolicyService.class);
    private final CustomAgentService custom = mock(CustomAgentService.class);
    private final ModelContinuityService continuity = mock(ModelContinuityService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    private OrchestratorService service() {
        return new OrchestratorService(new PlatformProperties(), skills, mock(GeoLocationService.class),
                runs, tasks, mock(LedgerCellRepository.class), mock(SecurityFindingRepository.class),
                mock(RealtimeEventService.class), mock(ConfigManagementService.class),
                mock(ControlPlaneBridgeService.class), gates, continuity, custom, mapper);
    }

    private AssessmentRun run() {
        AssessmentRun run = new AssessmentRun();
        run.setId(11L);
        run.setRunCode("RUN-OBJECTIVE-CUSTOM");
        run.setStatus("READY");
        run.setExecutionMode("OBJECTIVE_DRIVEN");
        run.setEngagementMode("GRAY_BOX");
        run.setObjectiveTitle("核验授权目标的真实鉴权风险");
        run.setObjectiveCriteria("提交真实请求响应和独立复核结果");
        run.setTargetUrl("https://authorized.test");
        run.setActiveSignalsJson("[\"web\"]");
        run.setWorkspacePath(workspace.toString());
        when(runs.findById(11L)).thenReturn(Optional.of(run));
        when(runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        return run;
    }

    private AgentTaskExecution task(int id, String status, String depends) {
        AgentTaskExecution task = new AgentTaskExecution();
        task.setRunId(11L);
        task.setAgentId(id);
        task.setAgentCode("A" + id);
        task.setTeam(id >= 1001 ? "custom" : "core");
        task.setRole("授权核查");
        task.setPhase("P2_SPECIALIST_VALIDATION");
        task.setOutputFile("agent-" + id + "-report.md");
        task.setStatus(status);
        task.setActivated(true);
        task.setDependsOnJson(depends);
        if (id >= 1001) task.setCustomDefinitionId(7L);
        return task;
    }

    @Test void objectivePlannerSchedulesLateUpstreamBeforeDependentCustomAgent() {
        AssessmentRun run = run();
        AgentTaskExecution upstream = task(20, "READY", "[]");
        AgentTaskExecution dependent = task(1007, "PENDING", "[20]");
        when(tasks.findByRunIdOrderByAgentIdAsc(11L)).thenReturn(List.of(upstream, dependent));
        var planner = service();

        var first = planner.advanceObjectiveStep(11L, new ObjectiveStepRequest(4, false, null));
        assertEquals(List.of(20), first.get("dispatchedAgentIds"));
        assertEquals("RUNNING", upstream.getStatus());
        assertEquals("PENDING", dependent.getStatus());
        verify(continuity, never()).checkpointForDispatch(run, dependent, "OBJECTIVE_PLANNER");

        upstream.setStatus("COMPLETED");
        when(gates.hasAgentCompletionEvidence(run, upstream)).thenReturn(true);
        var second = planner.advanceObjectiveStep(11L, new ObjectiveStepRequest(4, false, null));
        assertEquals(List.of(1007), second.get("dispatchedAgentIds"));
        assertEquals("RUNNING", dependent.getStatus());
        assertFalse(dependent.isBypassDependencies());
        verify(continuity).checkpointForDispatch(run, dependent, "OBJECTIVE_PLANNER");
    }

    @Test void reportDependencyCannotSwitchExistingRunToObjectiveMode() {
        AssessmentRun run = run();
        run.setExecutionMode("MANUAL");
        AgentTaskExecution dependent = task(1007, "PENDING", "[24]");
        when(tasks.findByRunIdOrderByAgentIdAsc(11L)).thenReturn(List.of(dependent));
        assertThrows(IllegalArgumentException.class, () -> service().updateExecutionMode(11L, "OBJECTIVE_DRIVEN"));
        assertEquals("MANUAL", run.getExecutionMode());
        verify(runs, never()).save(any());
    }

    @Test void reportDependencyRejectedBeforeNewObjectiveRunPersists() {
        CustomAgentDefinition definition = new CustomAgentDefinition();
        definition.setAgentId(1007);
        when(custom.validateSelected(Set.of(24, 1007))).thenReturn(List.of(definition));
        when(custom.dependencies(definition)).thenReturn(List.of(24));
        CreateRunRequest request = mapper.convertValue(Map.of(
                "name", "Authorized assessment",
                "targetUrl", "https://authorized.test",
                "authorizationRef", "AUTH-2026-REAL",
                "authorizedScope", "authorized.test",
                "authorizationConfirmed", true,
                "selectedAgentIds", List.of(24, 1007),
                "executionMode", "OBJECTIVE_DRIVEN"
        ), CreateRunRequest.class);
        assertThrows(IllegalArgumentException.class, () -> service().createRun(request));
        verify(runs, never()).save(any());
    }

    @Test void pendingOrBypassCustomAgentCannotBeManuallyDispatched() {
        AssessmentRun run = run();
        AgentTaskExecution dependent = task(1007, "PENDING", "[20]");
        when(tasks.findByRunIdAndAgentId(11L, 1007)).thenReturn(Optional.of(dependent));
        AgentActionRequest bypass = new AgentActionRequest("DISPATCH", null, null, null,
                null, null, null, null, null, null, true, null);
        AgentActionRequest direct = new AgentActionRequest("DISPATCH", null, null, null,
                null, null, null, null, null, null, false, null);
        assertThrows(IllegalArgumentException.class, () -> service().handleAgentAction(11L, 1007, bypass));
        assertThrows(IllegalStateException.class, () -> service().handleAgentAction(11L, 1007, direct));
        assertEquals("PENDING", dependent.getStatus());
        verify(continuity, never()).checkpointForDispatch(any(), any(), anyString());
    }

    @Test void deactivatedUpstreamCannotTurnCustomNodeReady() {
        AssessmentRun run = run();
        AgentTaskExecution upstream = task(20, "COMPLETED", "[]");
        upstream.setActivated(false);
        AgentTaskExecution dependent = task(1007, "PENDING", "[20]");
        when(tasks.findByRunIdOrderByAgentIdAsc(11L)).thenReturn(List.of(upstream, dependent));
        when(gates.hasAgentCompletionEvidence(run, upstream)).thenReturn(true);
        service().recomputeDagReadinessAndPhase(run);
        assertEquals("PENDING", dependent.getStatus());
    }
}
