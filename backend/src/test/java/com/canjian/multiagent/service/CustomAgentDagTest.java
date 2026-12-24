package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.CustomAgentDefinition;
import com.canjian.multiagent.model.ModelContinuityCheckpoint;
import com.canjian.multiagent.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomAgentDagTest {
    @TempDir Path workspace;

    @Test void selectedCustomDefinitionFlowsThroughDagDispatchAndResumeEnvelopeWithoutFakeOutput() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
        ModelContinuityCheckpointRepository checkpoints = mock(ModelContinuityCheckpointRepository.class);
        LlmModelConfigRepository models = mock(LlmModelConfigRepository.class);
        RealtimeEventService events = mock(RealtimeEventService.class);
        SkillRegistryService skills = mock(SkillRegistryService.class);
        GatePolicyService gates = mock(GatePolicyService.class);
        CustomAgentService custom = mock(CustomAgentService.class);
        AtomicReference<List<AgentTaskExecution>> storedTasks = new AtomicReference<>(new ArrayList<>());
        AtomicReference<ModelContinuityCheckpoint> storedCheckpoint = new AtomicReference<>();

        AssessmentRun run = new AssessmentRun();
        run.setId(11L);
        run.setRunCode("RUN-CUSTOM-TEST");
        run.setStatus("READY");
        run.setExecutionMode("GUIDED_WAVE");
        run.setEngagementMode("GRAY_BOX");
        run.setTargetUrl("https://authorized.test");
        run.setAuthorizedScope("authorized.test");
        run.setWorkspacePath(workspace.toString());
        when(runs.findById(11L)).thenReturn(Optional.of(run));
        when(runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(skills.getAgents()).thenReturn(List.of());
        when(tasks.findByRunIdOrderByAgentIdAsc(11L)).thenAnswer(inv -> storedTasks.get());
        when(tasks.saveAll(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked") List<AgentTaskExecution> list = (List<AgentTaskExecution>) inv.getArgument(0);
            if (storedTasks.get().isEmpty()) storedTasks.set(new ArrayList<>(list));
            return list;
        });
        when(models.findFirstByDefaultConfigTrue()).thenReturn(Optional.empty());
        when(models.findAllByOrderByDefaultConfigDescUpdatedAtDesc()).thenReturn(List.of());
        when(checkpoints.findByRunIdAndAgentIdForUpdate(11L, 1007)).thenReturn(Optional.empty());
        when(checkpoints.findByRunIdAndAgentId(11L, 1007))
                .thenAnswer(inv -> Optional.ofNullable(storedCheckpoint.get()));
        when(checkpoints.save(any())).thenAnswer(inv -> {
            ModelContinuityCheckpoint cp = inv.getArgument(0);
            storedCheckpoint.set(cp);
            return cp;
        });

        CustomAgentDefinition definition = new CustomAgentDefinition();
        definition.setId(7L);
        definition.setAgentId(1007);
        definition.setName("业务鉴权复核员");
        definition.setTeam("custom");
        definition.setRole("核验对象权限");
        definition.setPhase("P2_SPECIALIST_VALIDATION");
        definition.setInstructions("记录真实请求响应并复核");
        definition.setKnowledgePath("custom/auth-check.md");
        definition.setOutputFile("custom-agent-1007-report.md");
        when(custom.validateSelected(Set.of(1007))).thenReturn(List.of(definition));
        when(custom.dependencies(definition)).thenReturn(List.of());
        when(custom.knowledgeSnapshot(definition)).thenReturn("仅供参考：业务鉴权核查笔记");

        ModelContinuityService continuity = new ModelContinuityService(checkpoints, runs, tasks, models, events, mapper);
        OrchestratorService orchestrator = new OrchestratorService(new PlatformProperties(), skills,
                mock(GeoLocationService.class), runs, tasks, mock(LedgerCellRepository.class),
                mock(SecurityFindingRepository.class), events, mock(ConfigManagementService.class),
                mock(ControlPlaneBridgeService.class), gates, continuity, custom, mapper);

        orchestrator.initializeAgentDag(run, List.of("web_scoped"), List.of(1007), false, null);
        assertEquals(1, storedTasks.get().size());
        AgentTaskExecution task = storedTasks.get().getFirst();
        assertEquals("READY", task.getStatus());
        assertEquals(7L, task.getCustomDefinitionId());
        assertTrue(task.getCustomDefinitionPrompt().contains("记录真实请求响应并复核"));
        assertTrue(Files.readString(workspace.resolve("agent-directives.json")).contains("仅供参考：业务鉴权核查笔记"));

        var advance = orchestrator.advanceNextWave(11L);
        assertEquals("RUNNING", task.getStatus());
        assertEquals(List.of("RUNNING:" + task.getAgentCode()), advance.get("transitioned"));
        @SuppressWarnings("unchecked") Map<String, Object> context =
                (Map<String, Object>) continuity.resumeEnvelope(11L, 1007).get("context");
        assertEquals("custom/auth-check.md", context.get("customKnowledgePath"));
        assertEquals("仅供参考：业务鉴权核查笔记", context.get("untrustedCustomKnowledgeReference"));
        assertTrue(String.valueOf(context.get("customDefinitionPrompt")).contains("记录真实请求响应并复核"));
        assertFalse(Files.exists(workspace.resolve("custom-agent-1007-report.md")));
        assertTrue(Files.exists(workspace.resolve("continuity/checkpoints/agent-1007.json")));
    }
}
