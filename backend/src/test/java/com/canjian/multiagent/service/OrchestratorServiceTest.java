package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.LedgerCellRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrchestratorServiceTest {

    @TempDir Path tempDir;

    @Test
    void postReconstructionPlanAppliesToSpecialistsAndCustomAgentsButNotQaOrReport() {
        for (int id : List.of(3, 18, 25, 65))
            assertTrue(OrchestratorService.requiresPostReconstructionModelSelection(
                    task(id, "SPECIALIST", "READY", true, "specialist.md")));
        for (int id : List.of(1, 2, 19, 20, 21, 22, 23, 24, 900, 901))
            assertFalse(OrchestratorService.requiresPostReconstructionModelSelection(
                    task(id, "CLOSURE", "READY", true, "closure.md")));
        AgentTaskExecution custom = task(1001, "CUSTOM", "READY", true, "custom.md");
        custom.setCustomDefinitionId(1L);
        custom.setPhase("P2_SPECIALIST_VALIDATION");
        assertTrue(OrchestratorService.requiresPostReconstructionModelSelection(custom));
        custom.setPhase("P8_QA");
        assertFalse(OrchestratorService.requiresPostReconstructionModelSelection(custom));
    }

    @Test
    void reconstructionClosureRequiresSelectedSpecialistEvidenceButNotEveryRegistryOption() {
        Fixture f = fixture();
        AssessmentRun run = objectiveRun();
        run.setEnvironmentReproductionRequired(true);
        run.setPostReconstructionModelPlanAgentIdsJson("[3]");
        run.setEnvironmentReverseAgentIdsJson("[]");
        AgentTaskExecution selected = task(3, "INJECTION", "COMPLETED", true, "injection.md");
        AgentTaskExecution unselected = task(4, "AUTH", "SKIPPED", false, "auth.md");
        AgentTaskExecution chain = task(19, "CHAIN", "READY", false, "chain.md");
        chain.setDependsOnJson("[3,4]");
        Map<Integer, AgentTaskExecution> byId = Map.of(3, selected, 4, unselected, 19, chain);

        when(f.gates.hasAgentCompletionEvidence(run, selected)).thenReturn(true);
        assertTrue(f.service.declaredDependenciesHaveEvidence(run, chain, byId));
        when(f.gates.hasAgentCompletionEvidence(run, selected)).thenReturn(false);
        assertFalse(f.service.declaredDependenciesHaveEvidence(run, chain, byId));
    }

    @Test
    void waveAdvanceNeverAutoCompletesRunningAgentOrWritesPlaceholder() {
        SkillRegistryService skills = mock(SkillRegistryService.class);
        GeoLocationService geo = mock(GeoLocationService.class);
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
        LedgerCellRepository ledger = mock(LedgerCellRepository.class);
        SecurityFindingRepository findings = mock(SecurityFindingRepository.class);
        RealtimeEventService events = mock(RealtimeEventService.class);
        ConfigManagementService config = mock(ConfigManagementService.class);
        ControlPlaneBridgeService bridge = mock(ControlPlaneBridgeService.class);
        GatePolicyService gates = mock(GatePolicyService.class);
        ModelContinuityService continuity = mock(ModelContinuityService.class);

        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-REAL-EVIDENCE");
        run.setStatus("RUNNING");
        run.setExecutionMode("GUIDED_WAVE");
        run.setCurrentPhase("P1_RECON");
        run.setWorkspacePath(tempDir.toString());
        AgentTaskExecution running = new AgentTaskExecution();
        running.setRunId(1L);
        running.setAgentId(2);
        running.setAgentCode("A02-RECON");
        running.setActivated(true);
        running.setStatus("RUNNING");
        running.setOutputFile("recon-report.md");

        when(runs.findById(1L)).thenReturn(Optional.of(run));
        when(runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(running));

        OrchestratorService service = new OrchestratorService(
                new PlatformProperties(), skills, geo, runs, tasks, ledger, findings,
                events, config, bridge, gates, continuity, mock(CustomAgentService.class), new ObjectMapper());

        var result = service.advanceNextWave(1L);
        assertEquals("RUNNING", running.getStatus());
        assertFalse(java.nio.file.Files.exists(tempDir.resolve("recon-report.md")));
        @SuppressWarnings("unchecked") List<String> transitioned = (List<String>) result.get("transitioned");
        assertTrue(transitioned.getFirst().startsWith("WAITING_FOR_EVIDENCE:"));
        verify(tasks, never()).saveAll(any());
        verify(continuity, never()).checkpointForDispatch(eq(run), eq(running), anyString());
    }

    @Test
    void guidedWaveDispatchCreatesContinuityCheckpointWithoutFabricatingModelCompletion() {
        Fixture f = fixture();
        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-GUIDED-CHECKPOINT");
        run.setStatus("RUNNING");
        run.setExecutionMode("GUIDED_WAVE");
        run.setCurrentPhase("P1_RECON");
        run.setWorkspacePath(tempDir.toString());

        AgentTaskExecution ready = task(2, "A02-RECON", "READY", true, "guided-recon-report.md");
        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(ready));

        Map<String, Object> result = f.service.advanceNextWave(1L);

        assertEquals("GUIDED_WAVE", run.getExecutionMode());
        assertEquals("RUNNING", ready.getStatus());
        assertNotNull(ready.getStartedAt());
        assertEquals(1, ready.getAttemptCount());
        assertFalse(Files.exists(tempDir.resolve("guided-recon-report.md")),
                "dispatch/checkpoint must not be represented as completed model output");
        @SuppressWarnings("unchecked") List<String> transitioned = (List<String>) result.get("transitioned");
        assertEquals(List.of("RUNNING:A02-RECON"), transitioned);
        verify(f.continuity).checkpointForDispatch(run, ready, "WAVE_SCHEDULER");
        verify(f.continuity, never()).markCompleted(run, ready, "WAVE_SCHEDULER");
    }

    @Test
    void manualDispatchCreatesContinuityCheckpointWithoutFabricatingModelCompletion() {
        Fixture f = fixture();
        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-MANUAL-CHECKPOINT");
        run.setStatus("READY");
        run.setExecutionMode("MANUAL");
        run.setCurrentPhase("P1_RECON");
        run.setWorkspacePath(tempDir.toString());

        AgentTaskExecution ready = task(2, "A02-RECON", "READY", true, "manual-recon-report.md");
        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.tasks.findByRunIdAndAgentId(1L, 2)).thenReturn(Optional.of(ready));
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(ready));
        when(f.tasks.save(any())).thenAnswer(inv -> inv.getArgument(0));

        f.service.handleAgentAction(1L, 2,
                new com.canjian.multiagent.dto.RequestDtos.AgentActionRequest(
                        "DISPATCH", null, null, null, null,
                        "operator dispatch", null, null, null, null, null, null));

        assertEquals("MANUAL", run.getExecutionMode());
        assertEquals("RUNNING", ready.getStatus());
        assertNotNull(ready.getStartedAt());
        assertEquals(1, ready.getAttemptCount());
        assertFalse(Files.exists(tempDir.resolve("manual-recon-report.md")),
                "dispatch/checkpoint must not be represented as completed model output");
        verify(f.continuity).checkpointForDispatch(run, ready, "OPERATOR");
        verify(f.continuity, never()).markCompleted(run, ready, "OPERATOR");
    }

    @Test
    void objectiveStepWaitsForCurrentStageAndNeverDispatchesFutureStage() throws Exception {
        Fixture f = fixture();
        AssessmentRun run = objectiveRun();

        AgentTaskExecution commander = task(1, "A01-COMMANDER", "COMPLETED", true, "commander-log.md");
        AgentTaskExecution recon = task(2, "A02-RECON", "RUNNING", true, "recon-report.md");
        AgentTaskExecution futureSpecialist = task(3, "A03-INJECTION", "READY", true, "injection-report.md");
        Files.writeString(tempDir.resolve("commander-log.md"), "real commander artifact ".repeat(8));

        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(commander, recon, futureSpecialist));
        when(f.gates.hasAgentCompletionEvidence(run, commander)).thenReturn(true);

        Map<String, Object> result = f.service.advanceObjectiveStep(1L,
                new com.canjian.multiagent.dto.RequestDtos.ObjectiveStepRequest(4, false, null));

        assertEquals("WAITING_FOR_AGENT_RESULTS", result.get("action"));
        assertEquals("READY", futureSpecialist.getStatus(), "stage 2 must not run before recon finishes");
        verify(f.continuity, never()).checkpointForDispatch(eq(run), eq(futureSpecialist), anyString());
    }

    @Test
    void realCompletionAutomaticallyReplenishesNextObjectiveStage() throws Exception {
        Fixture f = fixture();
        AssessmentRun run = objectiveRun();

        AgentTaskExecution commander = task(1, "A01-COMMANDER", "COMPLETED", true, "commander-log.md");
        AgentTaskExecution recon = task(2, "A02-RECON", "RUNNING", true, "recon-report.md");
        recon.setStartedAt(Instant.now().minusSeconds(30));
        AgentTaskExecution specialist = task(3, "A03-INJECTION", "SKIPPED", false, "injection-report.md");
        Files.writeString(tempDir.resolve("commander-log.md"), "real commander artifact ".repeat(8));
        Files.writeString(tempDir.resolve("recon-report.md"), "real reconnaissance evidence ".repeat(8));

        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.tasks.findByRunIdAndAgentId(1L, 2)).thenReturn(Optional.of(recon));
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(commander, recon, specialist));
        when(f.tasks.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.gates.evaluate(1L)).thenReturn(Map.of("overallPass", false, "blockingGateIds", List.of("NO_RUNNING_OR_PENDING_AGENTS")));
        when(f.gates.hasAgentCompletionEvidence(eq(run), any())).thenReturn(true);

        f.service.handleAgentAction(1L, 2,
                new com.canjian.multiagent.dto.RequestDtos.AgentActionRequest(
                        "COMPLETE", null, 0, 0, null, "real artifact submitted",
                        null, null, null, null, null, null));

        assertEquals("COMPLETED", recon.getStatus());
        assertEquals("RUNNING", specialist.getStatus(), "next stage should be filled automatically");
        assertEquals("OBJECTIVE_DRIVEN", run.getExecutionMode());
        assertFalse(Files.exists(tempDir.resolve("injection-report.md")),
                "objective dispatch/checkpoint must not be represented as completed model output");
        verify(f.gates).assertAgentCompletionEvidence(run, recon);
        verify(f.continuity).checkpointForDispatch(run, specialist, "OBJECTIVE_PLANNER");
        verify(f.continuity, never()).markCompleted(run, specialist, "OBJECTIVE_PLANNER");
    }

    @Test
    void genericAgentWordingDoesNotSelectAiSecuritySpecialists() throws Exception {
        Fixture f = fixture();
        AssessmentRun run = objectiveRun();
        run.setObjectiveCriteria("Web API 鉴权问题必须包含真实 Agent 产物、完整复现包、独立 QA 与交付门禁。");

        AgentTaskExecution commander = task(1, "A01-COMMANDER", "COMPLETED", true, "commander-log.md");
        AgentTaskExecution recon = task(2, "A02-RECON", "COMPLETED", true, "recon-report.md");
        List<AgentTaskExecution> all = new java.util.ArrayList<>(List.of(commander, recon));
        for (int id : List.of(3, 4, 5, 6, 8, 10, 12, 35)) {
            all.add(task(id, "A" + id, "SKIPPED", false, "agent-" + id + ".md"));
        }
        Files.writeString(tempDir.resolve("commander-log.md"), "real commander artifact ".repeat(8));
        Files.writeString(tempDir.resolve("recon-report.md"), "real reconnaissance artifact ".repeat(8));

        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(all);
        when(f.gates.hasAgentCompletionEvidence(eq(run), any())).thenReturn(true);

        f.service.advanceObjectiveStep(1L,
                new com.canjian.multiagent.dto.RequestDtos.ObjectiveStepRequest(8, false, null));

        AgentTaskExecution aiSpecialist = all.stream().filter(t -> t.getAgentId() == 35).findFirst().orElseThrow();
        assertEquals("SKIPPED", aiSpecialist.getStatus());
        verify(f.continuity, never()).checkpointForDispatch(run, aiSpecialist, "OBJECTIVE_PLANNER");
    }

    @Test
    void authorizedRedTeamCannotLeaveObjectiveDrivenExecutionMode() {
        Fixture f = fixture();
        AssessmentRun run = objectiveRun();
        when(f.runs.findById(1L)).thenReturn(Optional.of(run));

        for (String forbiddenMode : List.of("MANUAL", "GUIDED_WAVE")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> f.service.updateExecutionMode(1L, forbiddenMode));
            assertTrue(error.getMessage().contains("AUTHORIZED_RED_TEAM"));
            assertTrue(error.getMessage().contains("OBJECTIVE_DRIVEN"));
            assertEquals("OBJECTIVE_DRIVEN", run.getExecutionMode());
        }

        verify(f.runs, never()).save(any());
    }

    @Test
    void nonRedTeamEngagementModesCanSwitchBetweenAllExecutionModes() {
        Fixture f = fixture();
        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setExecutionMode("MANUAL");
        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));

        for (String engagementMode : List.of(
                "BLACK_BOX", "GRAY_BOX", "WHITE_BOX", "PURPLE_TEAM", "CONFIG_REVIEW", "RETEST")) {
            run.setEngagementMode(engagementMode);
            for (String executionMode : List.of("MANUAL", "GUIDED_WAVE", "OBJECTIVE_DRIVEN")) {
                AssessmentRun updated = f.service.updateExecutionMode(1L, executionMode);
                assertSame(run, updated);
                assertEquals(executionMode, updated.getExecutionMode());
            }
        }

        verify(f.runs, times(18)).save(run);
    }

    @Test
    void manualAndGuidedCompletionWithoutArtifactIsRejectedAndCannotUnlockDownstream() throws Exception {
        for (String executionMode : List.of("MANUAL", "GUIDED_WAVE")) {
            Fixture f = fixture();
            useRealCompletionEvidenceChecks(f);
            Path workspace = tempDir.resolve("missing-" + executionMode.toLowerCase());
            Files.createDirectories(workspace);
            AssessmentRun run = ordinaryRun(executionMode, workspace);
            AgentTaskExecution recon = task(2, "A02-RECON", "RUNNING", true, "recon-report.md");
            AgentTaskExecution downstream = task(3, "A03-INJECTION", "PENDING", true, "injection-report.md");
            downstream.setDependsOnJson("[2]");

            when(f.runs.findById(1L)).thenReturn(Optional.of(run));
            when(f.tasks.findByRunIdAndAgentId(1L, 2)).thenReturn(Optional.of(recon));
            when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(recon, downstream));

            IllegalStateException error = assertThrows(IllegalStateException.class, () ->
                    f.service.handleAgentAction(1L, 2, completeRequest()));

            assertTrue(error.getMessage().contains("尚未提交真实产物"));
            assertEquals("RUNNING", recon.getStatus());
            assertEquals("PENDING", downstream.getStatus());
            verify(f.tasks, never()).save(any());
            verify(f.tasks, never()).saveAll(any());
            verify(f.continuity, never()).markCompleted(any(), any(), anyString());
        }
    }

    @Test
    void realArtifactCompletesAndUnlocksDownstreamAcrossManualAndGuidedModes() throws Exception {
        for (String executionMode : List.of("MANUAL", "GUIDED_WAVE")) {
            Fixture f = fixture();
            useRealCompletionEvidenceChecks(f);
            Path workspace = tempDir.resolve("real-" + executionMode.toLowerCase());
            Files.createDirectories(workspace);
            AssessmentRun run = ordinaryRun(executionMode, workspace);
            AgentTaskExecution recon = task(2, "A02-RECON", "RUNNING", true, "recon-report.md");
            AgentTaskExecution skipped = task(4, "A04-XSS", "SKIPPED", false, "xss-report.md");
            AgentTaskExecution safetyLocked = task(41, "A41-IDENTITY", "BLOCKED_SAFETY", false, "identity-report.md");
            safetyLocked.setSafetyLocked(true);
            AgentTaskExecution downstream = task(3, "A03-INJECTION", "PENDING", true, "injection-report.md");
            downstream.setDependsOnJson("[2,4,41]");
            Files.writeString(workspace.resolve("recon-report.md"), "verified reconnaissance artifact ".repeat(8));

            List<AgentTaskExecution> tasks = List.of(recon, downstream, skipped, safetyLocked);
            when(f.runs.findById(1L)).thenReturn(Optional.of(run));
            when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(f.tasks.findByRunIdAndAgentId(1L, 2)).thenReturn(Optional.of(recon));
            when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(tasks);
            when(f.tasks.save(any())).thenAnswer(inv -> inv.getArgument(0));

            AgentTaskExecution completed = f.service.handleAgentAction(1L, 2, completeRequest());

            assertSame(recon, completed);
            assertEquals("COMPLETED", recon.getStatus());
            assertEquals("READY", downstream.getStatus());
            assertEquals("SKIPPED", skipped.getStatus());
            assertEquals("BLOCKED_SAFETY", safetyLocked.getStatus());
            verify(f.gates).assertAgentCompletionEvidence(run, recon);
            verify(f.tasks).save(recon);
            verify(f.tasks).saveAll(tasks);
            verify(f.continuity).markCompleted(run, recon, "OPERATOR");
        }
    }

    @Test
    void recomputeDoesNotTrustLegacyCompletedStatusWithoutArtifact() throws Exception {
        Fixture f = fixture();
        useRealCompletionEvidenceChecks(f);
        Path workspace = tempDir.resolve("legacy-artifactless-completion");
        Files.createDirectories(workspace);
        AssessmentRun run = ordinaryRun("MANUAL", workspace);
        AgentTaskExecution recon = task(2, "A02-RECON", "COMPLETED", true, "missing-recon-report.md");
        AgentTaskExecution downstream = task(3, "A03-INJECTION", "PENDING", true, "injection-report.md");
        downstream.setDependsOnJson("[2]");
        when(f.tasks.findByRunIdOrderByAgentIdAsc(1L)).thenReturn(List.of(recon, downstream));
        when(f.runs.save(any())).thenAnswer(inv -> inv.getArgument(0));

        f.service.recomputeDagReadinessAndPhase(run);

        assertEquals("PENDING", downstream.getStatus());
        assertEquals("P0_CONTROL", run.getCurrentPhase());
        assertEquals("READY", run.getStatus());
        verify(f.tasks, never()).saveAll(any());
    }

    @Test
    void safetyLockedAgentCannotCompleteEvenWhenAnArtifactAlreadyExists() throws Exception {
        Fixture f = fixture();
        Path workspace = tempDir.resolve("locked-completion");
        Files.createDirectories(workspace);
        AssessmentRun run = ordinaryRun("MANUAL", workspace);
        AgentTaskExecution locked = task(41, "A41-IDENTITY", "BLOCKED_SAFETY", false, "identity-report.md");
        locked.setSafetyLocked(true);
        Files.writeString(workspace.resolve("identity-report.md"), "pre-existing identity artifact ".repeat(8));
        when(f.runs.findById(1L)).thenReturn(Optional.of(run));
        when(f.tasks.findByRunIdAndAgentId(1L, 41)).thenReturn(Optional.of(locked));

        IllegalStateException error = assertThrows(IllegalStateException.class, () ->
                f.service.handleAgentAction(1L, 41, completeRequest()));

        assertTrue(error.getMessage().contains("尚未解锁"));
        assertEquals("BLOCKED_SAFETY", locked.getStatus());
        verify(f.gates, never()).assertAgentCompletionEvidence(any(), any());
        verify(f.tasks, never()).save(any());
    }

    @Test
    void emptyLedgerDimensionsDoNotGenerateExampleCells() {
        Fixture f = fixture();
        when(f.runs.findById(1L)).thenReturn(Optional.of(new AssessmentRun()));

        var error = assertThrows(IllegalArgumentException.class, () -> f.service.generateLedgerCells(1L,
                new com.canjian.multiagent.dto.RequestDtos.GenerateLedgerRequest(List.of(), List.of(), List.of(), null)));

        assertTrue(error.getMessage().contains("endpoints"));
        verify(f.ledger, never()).saveAll(any());
    }

    @Test
    void scopeValidationRejectsHostSuffixAndPathExpansion() {
        Fixture f = fixture();
        var suffixScope = new com.canjian.multiagent.dto.RequestDtos.CreateRunRequest(
                "Scope check", "https://target.example.local", null, null, null, null, null, null,
                null, null, null, false, "AUTH-REAL", "https://target.example.local.evil", List.of(), null);
        var pathScope = new com.canjian.multiagent.dto.RequestDtos.CreateRunRequest(
                "Scope check", "https://target.example.local", null, null, null, null, null, null,
                null, null, null, false, "AUTH-REAL", "https://target.example.local/api", List.of(), null);

        assertThrows(IllegalArgumentException.class, () -> f.service.createRun(suffixScope));
        assertThrows(IllegalArgumentException.class, () -> f.service.createRun(pathScope));
        verify(f.runs, never()).save(any());
    }

    private Fixture fixture() {
        SkillRegistryService skills = mock(SkillRegistryService.class);
        GeoLocationService geo = mock(GeoLocationService.class);
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
        LedgerCellRepository ledger = mock(LedgerCellRepository.class);
        SecurityFindingRepository findings = mock(SecurityFindingRepository.class);
        RealtimeEventService events = mock(RealtimeEventService.class);
        ConfigManagementService config = mock(ConfigManagementService.class);
        ControlPlaneBridgeService bridge = mock(ControlPlaneBridgeService.class);
        GatePolicyService gates = mock(GatePolicyService.class);
        ModelContinuityService continuity = mock(ModelContinuityService.class);
        OrchestratorService service = new OrchestratorService(
                new PlatformProperties(), skills, geo, runs, tasks, ledger, findings,
                events, config, bridge, gates, continuity, mock(CustomAgentService.class), new ObjectMapper());
        return new Fixture(service, runs, tasks, ledger, gates, continuity);
    }

    private void useRealCompletionEvidenceChecks(Fixture fixture) {
        doCallRealMethod().when(fixture.gates).hasAgentCompletionEvidence(any(), any());
        doCallRealMethod().when(fixture.gates).assertAgentCompletionEvidence(any(), any());
    }

    private AssessmentRun ordinaryRun(String executionMode, Path workspace) {
        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-" + executionMode + "-EVIDENCE");
        run.setStatus("RUNNING");
        run.setExecutionMode(executionMode);
        run.setEngagementMode("GRAY_BOX");
        run.setCurrentPhase("P1_RECON");
        run.setWorkspacePath(workspace.toString());
        return run;
    }

    private com.canjian.multiagent.dto.RequestDtos.AgentActionRequest completeRequest() {
        return new com.canjian.multiagent.dto.RequestDtos.AgentActionRequest(
                "COMPLETE", null, 0, 0, null, "real artifact submitted",
                null, null, null, null, null, null);
    }

    private AssessmentRun objectiveRun() {
        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setRunCode("RUN-OBJECTIVE-TEST");
        run.setTargetUrl("https://target.example.local");
        run.setTargetHost("target.example.local");
        run.setAuthorizedScope("https://target.example.local");
        run.setAuthorizationRef("AUTH-TEST-001");
        run.setStatus("RUNNING");
        run.setExecutionMode("OBJECTIVE_DRIVEN");
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setObjectiveTitle("完成授权 Web API 鉴权安全核查与复验闭环");
        run.setObjectiveCriteria("完成暴露面、鉴权风险、真实证据、独立 QA 与最终报告门禁核验。");
        run.setObjectiveStatus("IN_PROGRESS");
        run.setObjectiveProgress(10);
        run.setActiveSignalsJson("[\"web\"]");
        run.setObjectivePlanJson("[]");
        run.setWorkspacePath(tempDir.toString());
        return run;
    }

    private AgentTaskExecution task(int id, String code, String status, boolean activated, String output) {
        AgentTaskExecution task = new AgentTaskExecution();
        task.setRunId(1L);
        task.setAgentId(id);
        task.setAgentCode(code);
        task.setStatus(status);
        task.setActivated(activated);
        task.setOutputFile(output);
        return task;
    }

    private record Fixture(
            OrchestratorService service,
            AssessmentRunRepository runs,
            AgentTaskExecutionRepository tasks,
            LedgerCellRepository ledger,
            GatePolicyService gates,
            ModelContinuityService continuity
    ) {}
}
