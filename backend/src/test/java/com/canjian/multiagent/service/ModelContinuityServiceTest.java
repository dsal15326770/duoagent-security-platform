package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.ModelDisconnectRequest;
import com.canjian.multiagent.dto.RequestDtos.ModelHeartbeatRequest;
import com.canjian.multiagent.dto.RequestDtos.ModelRecoveryRequest;
import com.canjian.multiagent.dto.RequestDtos.ContinuityArtifactInput;
import com.canjian.multiagent.dto.RequestDtos.ContinuityMessageInput;
import com.canjian.multiagent.dto.RequestDtos.ContinuityToolCallInput;
import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.LlmModelConfig;
import com.canjian.multiagent.model.ModelContinuityCheckpoint;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.LlmModelConfigRepository;
import com.canjian.multiagent.repository.ModelContinuityCheckpointRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ModelContinuityServiceTest {

    @TempDir Path tempDir;
    ModelContinuityCheckpointRepository checkpoints = mock(ModelContinuityCheckpointRepository.class);
    AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
    AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
    LlmModelConfigRepository models = mock(LlmModelConfigRepository.class);
    RealtimeEventService events = mock(RealtimeEventService.class);
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    AtomicReference<ModelContinuityCheckpoint> saved = new AtomicReference<>();
    ModelContinuityService service;
    AssessmentRun run;
    AgentTaskExecution task;
    LlmModelConfig primary;
    LlmModelConfig fallback;

    @BeforeEach
    void setUp() {
        run = new AssessmentRun();
        run.setId(77L);
        run.setRunCode("RUN-CONTINUITY-77");
        run.setStatus("RUNNING");
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setExecutionMode("OBJECTIVE_DRIVEN");
        run.setAuthorizationRef("AUTH-CONT-77");
        run.setAuthorizedScope("target.example.local");
        run.setTargetUrl("https://target.example.local");
        run.setObjectiveTitle("完成授权目标并在模型断联后继续未完成步骤");
        run.setObjectiveCriteria("保留已完成进度、部分输出、模型切换与最终证据");
        run.setWorkspacePath(tempDir.toString());
        run.setModelConfigId(1L);
        run.setFallbackModelIdsJson("[2]");

        task = new AgentTaskExecution();
        task.setRunId(77L);
        task.setAgentId(12);
        task.setAgentCode("A12-WEB");
        task.setStatus("RUNNING");
        task.setRole("验证 Web 风险并保存复现证据");
        task.setCustomTaskPrompt("仅在授权范围继续测试，不重复已经完成的基线步骤");
        task.setCustomTargetScope("https://target.example.local/api");
        task.setDependsOnJson("[1,2]");
        task.setInputFilesJson("[\"recon.md\"]");
        task.setOutputFile("web-findings.md");

        primary = model(1L, "Primary", "primary-model");
        fallback = model(2L, "Fallback", "fallback-model");
        when(runs.findById(77L)).thenReturn(Optional.of(run));
        when(runs.save(any())).thenAnswer(i -> i.getArgument(0));
        when(tasks.findByRunIdAndAgentId(77L, 12)).thenReturn(Optional.of(task));
        when(tasks.save(any())).thenAnswer(i -> i.getArgument(0));
        when(models.findById(1L)).thenReturn(Optional.of(primary));
        when(models.findById(2L)).thenReturn(Optional.of(fallback));
        when(models.findFirstByDefaultConfigTrue()).thenReturn(Optional.of(primary));
        when(models.findAllByOrderByDefaultConfigDescUpdatedAtDesc()).thenReturn(List.of(primary, fallback));
        when(checkpoints.findByRunIdAndAgentId(77L, 12)).thenAnswer(i -> Optional.ofNullable(saved.get()));
        when(checkpoints.findByRunIdAndAgentIdForUpdate(77L, 12)).thenAnswer(i -> Optional.ofNullable(saved.get()));
        when(checkpoints.save(any())).thenAnswer(i -> {
            ModelContinuityCheckpoint cp = i.getArgument(0);
            saved.set(cp);
            return cp;
        });
        when(checkpoints.findByRunIdOrderByAgentIdAsc(77L)).thenAnswer(i -> saved.get() == null ? List.of() : List.of(saved.get()));
        when(checkpoints.findByStateIn(any())).thenAnswer(i -> saved.get() == null ? List.of() : List.of(saved.get()));
        when(checkpoints.findByStateInForUpdate(any())).thenAnswer(i -> saved.get() == null ? List.of() : List.of(saved.get()));

        service = new ModelContinuityService(checkpoints, runs, tasks, models, events, mapper);
    }

    @Test
    void disconnectSwitchesFallbackAndRecoveryPreservesExactProgress() throws Exception {
        ModelContinuityCheckpoint cp = service.checkpointForDispatch(run, task, "qa");
        assertEquals(ModelContinuityService.IN_FLIGHT, cp.getState());
        assertEquals(1L, cp.getActiveModelConfigId());
        String firstInvocation = cp.getInvocationId();
        String firstToken = cp.getResumeToken();

        service.heartbeat(77L, 12, new ModelHeartbeatRequest(
                firstInvocation, firstToken, 1L, "provider-response-1", "partial finding evidence",
                "已保存基线请求", List.of("资产确认", "基线请求"), List.of("变异请求", "清理验证"),
                "已确认目标和基线，下一步执行变异请求", null, null, null
        ));
        cp = service.disconnect(77L, 12, new ModelDisconnectRequest(
                firstInvocation, firstToken, 2L, "provider-response-1", "HTTP_503", "upstream disconnected",
                true, "partial finding evidence", "已保存基线请求",
                List.of("资产确认", "基线请求"), List.of("变异请求", "清理验证"),
                "已确认目标和基线，下一步执行变异请求", null, null, null
        ));
        assertEquals(ModelContinuityService.WAITING_RETRY, cp.getState());
        assertEquals(2L, cp.getActiveModelConfigId(), "first disconnect should select the configured fallback model");
        assertNotNull(cp.getNextRetryAt());

        @SuppressWarnings("unchecked")
        Map<String, Object> recovered = service.recover(77L, 12,
                new ModelRecoveryRequest(false, false, true, 6, "QA immediate recovery"));
        cp = (ModelContinuityCheckpoint) recovered.get("checkpoint");
        @SuppressWarnings("unchecked") Map<String, Object> envelope = (Map<String, Object>) recovered.get("resumeEnvelope");
        assertEquals(ModelContinuityService.RESUMING, cp.getState());
        assertNotEquals(firstInvocation, cp.getInvocationId());
        assertEquals("partial finding evidence", envelope.get("partialOutput"));
        assertEquals("已保存基线请求", envelope.get("lastSafeStep"));
        assertEquals(List.of("资产确认", "基线请求"), envelope.get("completedSteps"));
        assertEquals(List.of("变异请求", "清理验证"), envelope.get("pendingSteps"));
        assertEquals(1L, envelope.get("nextSequence"));

        assertThrows(IllegalStateException.class, () -> service.heartbeat(77L, 12,
                new ModelHeartbeatRequest(firstInvocation, firstToken, 3L, null, null, null,
                        null, null, null, null, null, null)));
        service.heartbeat(77L, 12,
                new ModelHeartbeatRequest(cp.getInvocationId(), cp.getResumeToken(), 1L,
                        "provider-response-2", "continued", "已续跑", null, null,
                        null, null, null, null));
        assertEquals(ModelContinuityService.IN_FLIGHT, saved.get().getState());

        Path checkpointFile = tempDir.resolve(saved.get().getCheckpointPath());
        assertTrue(Files.isRegularFile(checkpointFile));
        String raw = Files.readString(checkpointFile);
        assertTrue(raw.contains("partial finding evidence") || raw.contains("continued"));
        assertTrue(raw.contains("apiKeyPersisted"));
        assertFalse(raw.contains("secret-key-value"));
        assertFalse(raw.contains(cp.getResumeToken()), "checkpoint evidence must not contain a reusable resume token");
        assertEquals(64, saved.get().getCheckpointSha256().length());
    }

    @Test
    void v2EnvelopePreservesConversationToolsArtifactsAndRejectsReplay() throws Exception {
        ModelContinuityCheckpoint cp = service.checkpointForDispatch(run, task, "qa");
        String invocation = cp.getInvocationId();
        String token = cp.getResumeToken();
        ModelHeartbeatRequest first = new ModelHeartbeatRequest(
                invocation, token, 1L, "provider-ctx-1", "已得到一条可复现响应", "保存响应证据",
                List.of("确认授权范围"), List.of("验证修复", "生成报告"), "授权范围已确认，响应证据已保存",
                List.of(
                        new ContinuityMessageInput("msg-001", "user", "只在授权目标继续测试", "2026-12-23T00:00:00Z"),
                        new ContinuityMessageInput("msg-002", "assistant", "已保存响应，准备验证修复", "2026-12-23T00:00:01Z")
                ),
                List.of(new ContinuityToolCallInput("tool-001", "http_probe", "A".repeat(64), "SUCCEEDED", "HTTP 200，证据已保存", true)),
                List.of(new ContinuityArtifactInput("artifact-001", "evidence/response.json", "B".repeat(64), 42L, "原始响应"))
        );
        cp = service.heartbeat(77L, 12, first);
        int versionAfterFirst = cp.getCheckpointVersion();

        ModelContinuityCheckpoint replay = service.heartbeat(77L, 12, first);
        assertEquals(versionAfterFirst, replay.getCheckpointVersion(), "exact transport retry must be idempotent");
        assertThrows(IllegalStateException.class, () -> service.heartbeat(77L, 12,
                new ModelHeartbeatRequest(invocation, token, 1L, "different", null, null,
                        null, null, null, null, null, null)));
        assertThrows(IllegalStateException.class, () -> service.heartbeat(77L, 12,
                new ModelHeartbeatRequest(invocation, "wrong-token", 2L, null, null, null,
                        null, null, null, null, null, null)));
        assertThrows(IllegalStateException.class, () -> service.heartbeat(77L, 12,
                new ModelHeartbeatRequest(invocation, token, 3L, null, null, null,
                        null, null, null, null, null, null)));

        cp = service.heartbeat(77L, 12, new ModelHeartbeatRequest(
                invocation, token, 2L, "provider-ctx-2", "修复验证完成", "验证修复",
                List.of("验证修复"), List.of("生成报告"), "只剩报告步骤",
                null,
                List.of(new ContinuityToolCallInput("tool-001", "http_probe", "A".repeat(64), "SUCCEEDED", "HTTP 200，证据已保存", true)),
                null
        ));
        @SuppressWarnings("unchecked")
        List<String> completed = mapper.readValue(cp.getCompletedStepsJson(), List.class);
        assertEquals(List.of("确认授权范围", "验证修复"), completed, "completed steps must be monotonic");

        service.disconnect(77L, 12, new ModelDisconnectRequest(
                invocation, token, 3L, "provider-ctx-2", "NETWORK_RESET", "connection lost", true,
                "修复验证完成", "验证修复", null, List.of("生成报告"), "只剩报告步骤",
                null, null, null
        ));
        Map<String, Object> recovery = service.recover(77L, 12,
                new ModelRecoveryRequest(false, false, true, 6, "resume context test"));
        @SuppressWarnings("unchecked") Map<String, Object> envelope = (Map<String, Object>) recovery.get("resumeEnvelope");
        assertEquals("2.0", envelope.get("schemaVersion"));
        assertEquals(2, ((List<?>) envelope.get("conversationJournal")).size());
        assertEquals(1, ((List<?>) envelope.get("toolCallJournal")).size());
        assertEquals(1, ((List<?>) envelope.get("artifactManifest")).size());
        assertEquals(List.of("tool-001"), envelope.get("doNotRepeatToolCallIds"));
        assertEquals("只剩报告步骤", envelope.get("contextSummary"));
        @SuppressWarnings("unchecked") Map<String, Object> integrity = (Map<String, Object>) envelope.get("checkpointIntegrity");
        assertEquals(Boolean.TRUE, integrity.get("verified"));
    }

    @Test
    void platformRestartQueuesUnfinishedInvocationWithoutLosingCheckpoint() {
        ModelContinuityCheckpoint cp = service.checkpointForDispatch(run, task, "qa");
        String invocation = cp.getInvocationId();
        service.recoverInterruptedAfterRestart();
        cp = saved.get();
        assertEquals(ModelContinuityService.WAITING_RETRY, cp.getState());
        assertEquals("PLATFORM_RESTART", cp.getLastErrorType());
        assertNotEquals(invocation, cp.getInvocationId());
        assertNull(cp.getInvocationId(), "restart must invalidate the pre-restart worker lease");
        assertNull(cp.getResumeToken());
        assertNotNull(cp.getNextRetryAt());
        assertNotNull(cp.getCheckpointSha256());
    }

    @Test
    void automaticSweepPromotesDueRetryToNewResumableInvocation() {
        ModelContinuityCheckpoint cp = service.checkpointForDispatch(run, task, "qa");
        String oldInvocation = cp.getInvocationId();
        cp.setState(ModelContinuityService.WAITING_RETRY);
        cp.setNextRetryAt(Instant.now().minusSeconds(1));
        cp.setAutomaticRecovery(true);
        saved.set(cp);
        service.sweepAutomaticRecovery();
        assertEquals(ModelContinuityService.RESUMING, saved.get().getState());
        assertNotEquals(oldInvocation, saved.get().getInvocationId());
        assertEquals(1, saved.get().getResumeCount());
        assertEquals("RUNNING", task.getStatus());
    }

    private LlmModelConfig model(Long id, String name, String modelId) {
        LlmModelConfig model = new LlmModelConfig();
        model.setId(id);
        model.setName(name);
        model.setProvider("OPENAI_COMPATIBLE");
        model.setBaseUrl("https://model.example.local/v1");
        model.setModelId(modelId);
        model.setApiKey("secret-key-value");
        model.setEnabled(true);
        model.setDefaultConfig(id == 1L);
        model.setTimeoutSeconds(30);
        return model;
    }
}
