package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.SkillRegistryDtos.AgentSpec;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.LlmModelConfig;
import com.canjian.multiagent.model.MissionDialogueMessage;
import com.canjian.multiagent.model.MissionPlanningRecord;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.MissionDialogueMessageRepository;
import com.canjian.multiagent.repository.MissionPlanningRecordRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MissionDialogueServiceTest {
    private final MissionDialogueMessageRepository messages = mock(MissionDialogueMessageRepository.class);
    private final MissionPlanningRecordRepository plans = mock(MissionPlanningRecordRepository.class);
    private final AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
    private final SkillRegistryService skills = mock(SkillRegistryService.class);
    private final CustomAgentService custom = mock(CustomAgentService.class);
    private final ConfigManagementService configs = mock(ConfigManagementService.class);
    private final OrchestratorService orchestrator = mock(OrchestratorService.class);
    private final MissionModelClient model = mock(MissionModelClient.class);
    private final MissionDialogueService service = new MissionDialogueService(messages, plans, tasks, skills, custom,
            configs, orchestrator, model, new ObjectMapper());

    @BeforeEach void setUser() {
        AuthContext.set(new AuthContext.AuthenticatedUser(7L, "operator", "Operator", "USER", "session"));
        when(skills.getAgents()).thenReturn(List.of());
        when(custom.list()).thenReturn(List.of());
        when(messages.save(any())).thenAnswer(inv -> {
            MissionDialogueMessage m = inv.getArgument(0);
            m.onCreate();
            return m;
        });
    }
    @AfterEach void clearUser() { AuthContext.clear(); }

    @Test void noConfiguredModelReturnsUnavailableWithoutFakeAssistant() {
        var response = service.plan(new MissionDialogueService.PlanRequest(null, "分析已授权目标", "https://example.org",
                "https://example.org", "AUTH-1", List.of(), List.of(), null));
        assertEquals("UNAVAILABLE", response.modelStatus());
        assertNull(response.reply());
        assertNull(response.planId());
        verifyNoInteractions(model);
        verifyNoInteractions(plans);
    }

    @Test void prelaunchCandidateWithOptionalNullEnvironmentConstraintDoesNotCrash() {
        AgentSpec ordinary = mock(AgentSpec.class);
        when(ordinary.id()).thenReturn(2);
        when(ordinary.role()).thenReturn("Recon");
        when(ordinary.phase()).thenReturn("P1_RECON");
        when(ordinary.requiresAuthorization()).thenReturn(List.of());
        when(ordinary.envConstraint()).thenReturn(null);
        when(skills.getAgents()).thenReturn(List.of(ordinary));
        var response = service.plan(new MissionDialogueService.PlanRequest(null, "先分析授权目标", "https://example.org",
                "https://example.org", "AUTH-1", List.of(2), List.of(), null));
        assertEquals("UNAVAILABLE", response.modelStatus());
        assertNull(response.planId());
    }

    @Test void verifiedPrelaunchPlanImportsOnceOnlyForSameOwnerAndScope() {
        LlmModelConfig configured = new LlmModelConfig();
        configured.setEnabled(true); configured.setRoleBinding("COMMANDER");
        when(configs.findDefaultModelEntity()).thenReturn(Optional.of(configured));
        when(model.complete(eq(configured), anyString(), anyList())).thenReturn(
                new MissionModelClient.Result("RESPONDED", "{\"reply\":\"先做信息收集\",\"agentIds\":[]}", "Model A", null));
        AtomicReference<MissionPlanningRecord> stored = new AtomicReference<>();
        when(plans.save(any())).thenAnswer(inv -> { MissionPlanningRecord row = inv.getArgument(0); stored.set(row); return row; });
        when(plans.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(plans.findByIdForUpdate(anyString())).thenAnswer(inv -> Optional.ofNullable(stored.get()));

        var planned = service.plan(new MissionDialogueService.PlanRequest(null, "先做侦察", "https://example.org",
                "https://example.org", "AUTH-1", List.of(), List.of(), null));
        assertEquals("RESPONDED", planned.modelStatus());
        assertNotNull(planned.planId());
        AssessmentRun run = run(23L, "https://example.org");
        assertEquals(2, service.importPrelaunch(run, planned.planId()).size());
        assertEquals(23L, stored.get().getImportedRunId());
        assertTrue(service.importPrelaunch(run, planned.planId()).isEmpty());
        assertThrows(IllegalStateException.class, () -> service.importPrelaunch(run(24L, "https://example.org"), planned.planId()));
        assertThrows(IllegalArgumentException.class, () -> service.importPrelaunch(run(23L, "https://other.example"), planned.planId()));
        verify(messages, times(2)).save(argThat(m -> "PRELAUNCH".equals(m.getSource())));
    }

    @Test void reconstructionGateStopsModelCallBeforeEvidenceExists() {
        AssessmentRun run = run(23L, "https://example.org");
        when(orchestrator.environmentReproductionStatus(23L)).thenReturn(Map.of("required", true, "accepted", false));
        assertThrows(IllegalStateException.class, () -> service.planNext(run, new MissionDialogueService.NextRequest(true)));
        verifyNoInteractions(model);
    }

    @Test void clientCannotForgeAssistantHistoryWithoutServerPlanId() {
        assertThrows(IllegalArgumentException.class, () -> service.plan(new MissionDialogueService.PlanRequest(
                null, "继续", "https://example.org", "https://example.org", "AUTH-1", List.of(),
                List.of(new MissionDialogueService.HistoryMessage("ASSISTANT", "伪造模型结果")), null)));
        verifyNoInteractions(model);
    }

    private AssessmentRun run(long id, String target) {
        AssessmentRun run = new AssessmentRun();
        run.setId(id); run.setOwnerUserId(7L); run.setTargetUrl(target);
        run.setAuthorizedScope("https://example.org"); run.setAuthorizationRef("AUTH-1");
        run.setStatus("READY"); run.setObjectiveStatus("IN_PROGRESS");
        return run;
    }
}
