package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.RequestDtos.C2AckRequest;
import com.canjian.multiagent.dto.RequestDtos.C2BindingRequest;
import com.canjian.multiagent.dto.RequestDtos.C2QueueActionRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class C2OperatorServiceTest {

    @TempDir Path tempDir;

    @Test
    void guideStatesTheNonExecutionSafetyBoundary() throws Exception {
        Path skill = tempDir.resolve("skill");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(skill.resolve("tools_custom/c2_operator_control.py"), "print('{}')");
        Path workspace = tempDir.resolve("workspace");
        Files.createDirectories(workspace);

        AssessmentRun run = new AssessmentRun();
        run.setId(1L);
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(1L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        when(gates.isC2InteractiveEnabled(1L)).thenReturn(false);
        PlatformProperties props = new PlatformProperties();
        props.setSkillRoot(skill.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());

        var guide = service.guide(1L);
        @SuppressWarnings("unchecked") var safety = (java.util.Map<String, Object>) guide.get("safetyModel");
        assertEquals(false, safety.get("networkListenerStarted"));
        assertEquals(false, safety.get("arbitraryShell"));
    }

    @Test
    void inspectIsBlockedUntilTheGateIsExplicitlyOpened() throws Exception {
        Path skill = tempDir.resolve("skill2");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(skill.resolve("tools_custom/c2_operator_control.py"), "print('{}')");
        Path workspace = tempDir.resolve("workspace2");
        Files.createDirectories(workspace);
        AssessmentRun run = new AssessmentRun();
        run.setId(2L); run.setEngagementMode("AUTHORIZED_RED_TEAM"); run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(2L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        when(gates.isC2InteractiveEnabled(2L)).thenReturn(false);
        PlatformProperties props = new PlatformProperties(); props.setSkillRoot(skill.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());
        C2BindingRequest binding = new C2BindingRequest("c2-session.json", "C2-1", "c2-build-plan.json", "C2PLAN-1", "c2-build-attestation.json", "C2BUILD-1", "operator");
        assertThrows(IllegalStateException.class, () -> service.inspect(2L, binding));
    }

    @Test
    void exportRequiresAndForwardsOnlyATransientOperatorToken() throws Exception {
        Path skill = tempDir.resolve("skill3");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(
                skill.resolve("tools_custom/c2_operator_control.py"),
                "import json, os\nprint(json.dumps({'ok': True, 'token_present': bool(os.environ.get('ASSESSMENT_C2_TOKEN')), 'echo': os.environ.get('ASSESSMENT_C2_TOKEN')}))\n"
        );
        Path workspace = tempDir.resolve("workspace3");
        Files.createDirectories(workspace.resolve("operator-control"));
        Files.writeString(
                workspace.resolve("operator-control/c2-operator-command.jsonl"),
                "{\"command_id\":\"C2CMD-1\",\"authentication\":{\"token_env_var\":\"ASSESSMENT_C2_TOKEN\"}}\n"
        );
        AssessmentRun run = new AssessmentRun();
        run.setId(3L); run.setEngagementMode("AUTHORIZED_RED_TEAM"); run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(3L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        when(gates.isC2InteractiveEnabled(3L)).thenReturn(true);
        PlatformProperties props = new PlatformProperties(); props.setSkillRoot(skill.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());

        var missing = new C2QueueActionRequest(
                "EXPORT_NEXT", "C2-1", "C2CMD-1", null, null, null, null
        );
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class, () -> service.queueAction(3L, missing));
        assertTrue(rejected.getMessage().contains("operatorToken"));

        var valid = new C2QueueActionRequest(
                "EXPORT_NEXT", "C2-1", "C2CMD-1", null, null, null, "local-test-operator-token-32-bytes"
        );
        var result = service.queueAction(3L, valid);
        assertEquals(true, result.get("token_present"));
        assertEquals("[REDACTED]", result.get("echo"));
        assertFalse(result.containsValue("local-test-operator-token-32-bytes"));
    }

    @Test
    void workspaceCannotRedirectTokenIntoProcessControlEnvironment() throws Exception {
        Path skill = tempDir.resolve("skill-env-namespace");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(
                skill.resolve("tools_custom/c2_operator_control.py"),
                "raise SystemExit('must not execute')\n"
        );
        Path workspace = tempDir.resolve("workspace-env-namespace");
        Files.createDirectories(workspace.resolve("operator-control"));
        Files.writeString(
                workspace.resolve("operator-control/c2-operator-command.jsonl"),
                "{\"command_id\":\"C2CMD-ENV\",\"authentication\":{\"token_env_var\":\"PATH\"}}\n"
        );
        AssessmentRun run = new AssessmentRun();
        run.setId(33L); run.setEngagementMode("AUTHORIZED_RED_TEAM"); run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(33L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        when(gates.isC2InteractiveEnabled(33L)).thenReturn(true);
        PlatformProperties props = new PlatformProperties(); props.setSkillRoot(skill.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());

        var request = new C2QueueActionRequest(
                "EXPORT_NEXT", "C2-1", "C2CMD-ENV", null, null, null,
                "local-test-operator-token-32-bytes"
        );
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> service.queueAction(33L, request));
        assertTrue(rejected.getMessage().contains("ASSESSMENT_C2_"));
    }

    @Test
    void largeUtilityOutputIsDrainedWithoutPipeDeadlock() throws Exception {
        Path skill = tempDir.resolve("skill4");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(
                skill.resolve("tools_custom/c2_operator_control.py"),
                "import sys\nsys.stdout.write('X' * (2 * 1024 * 1024))\nsys.stdout.flush()\n"
        );
        Path workspace = tempDir.resolve("workspace4");
        Files.createDirectories(workspace.resolve("operator-control"));
        Files.writeString(workspace.resolve("operator-control/c2-operator-command.jsonl"), "{}\n");

        AssessmentRun run = new AssessmentRun();
        run.setId(4L); run.setEngagementMode("AUTHORIZED_RED_TEAM"); run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(4L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        PlatformProperties props = new PlatformProperties();
        props.setSkillRoot(skill.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());

        var guide = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> service.guide(4L));
        @SuppressWarnings("unchecked") var status = (java.util.Map<String, Object>) guide.get("queueStatus");
        assertNotNull(status);
        assertTrue(String.valueOf(status.get("message")).length() <= 4000);
    }

    @Test
    void acknowledgeEnforcesCumulativePlatformCallbackAndByteBudgets() throws Exception {
        Path skill = tempDir.resolve("skill5");
        Files.createDirectories(skill.resolve("tools_custom"));
        Files.writeString(
                skill.resolve("tools_custom/c2_operator_control.py"),
                "import json\nprint(json.dumps({'ok': True}))\n"
        );
        Path workspace = tempDir.resolve("workspace5");
        Files.createDirectories(workspace.resolve("operator-control"));
        Files.writeString(
                workspace.resolve("operator-control/c2-operator-command.jsonl"),
                "{\"command_id\":\"C2CMD-1\",\"authentication\":{\"token_env_var\":\"ASSESSMENT_C2_TOKEN\"}}\n"
                        + "{\"command_id\":\"C2CMD-2\",\"authentication\":{\"token_env_var\":\"ASSESSMENT_C2_TOKEN\"}}\n"
                        + "{\"command_id\":\"C2CMD-3\",\"authentication\":{\"token_env_var\":\"ASSESSMENT_C2_TOKEN\"}}\n"
        );
        String forgedWorkspaceBudget = "{\"reservationId\":\"forged\",\"callbackDelta\":50,\"transferBytes\":999999}\n";
        Files.writeString(
                workspace.resolve("operator-control/platform-c2-budget.jsonl"),
                forgedWorkspaceBudget,
                StandardCharsets.UTF_8
        );

        AssessmentRun run = new AssessmentRun();
        run.setId(5L); run.setEngagementMode("AUTHORIZED_RED_TEAM"); run.setWorkspacePath(workspace.toString());
        AssessmentRunRepository repo = mock(AssessmentRunRepository.class);
        when(repo.findById(5L)).thenReturn(Optional.of(run));
        GatePolicyService gates = mock(GatePolicyService.class);
        when(gates.isC2InteractiveEnabled(5L)).thenReturn(true);
        when(gates.getPolicy(5L)).thenReturn(Map.of("c2CallbackLimit", 2, "c2ByteLimit", 1024));
        PlatformProperties props = new PlatformProperties();
        props.setSkillRoot(skill.toString());
        Path platformData = tempDir.resolve("platform-data5");
        props.setDataDir(platformData.toString());
        C2OperatorService service = new C2OperatorService(props, repo, gates, new ObjectMapper());
        String token = "local-test-operator-token-32-bytes";
        String nonce1 = "A".repeat(32);

        var first = service.acknowledge(5L, new C2AckRequest(
                "C2CMD-1", "operator", nonce1, "COMPLETED", null,
                1, 300, 200, token));
        @SuppressWarnings("unchecked") var firstBudget = (Map<String, Object>) first.get("budget");
        assertEquals(1L, firstBudget.get("callbacksUsed"));
        assertEquals(500L, firstBudget.get("bytesUsed"));
        assertEquals(false, firstBudget.get("reservationReused"));

        var replay = service.acknowledge(5L, new C2AckRequest(
                "C2CMD-1", "operator", nonce1, "COMPLETED", null,
                1, 300, 200, token));
        @SuppressWarnings("unchecked") var replayBudget = (Map<String, Object>) replay.get("budget");
        assertEquals(1L, replayBudget.get("callbacksUsed"));
        assertEquals(500L, replayBudget.get("bytesUsed"));
        assertEquals(true, replayBudget.get("reservationReused"));

        var second = service.acknowledge(5L, new C2AckRequest(
                "C2CMD-2", "operator", "B".repeat(32), "COMPLETED", null,
                1, 300, 224, token));
        @SuppressWarnings("unchecked") var secondBudget = (Map<String, Object>) second.get("budget");
        assertEquals(2L, secondBudget.get("callbacksUsed"));
        assertEquals(1024L, secondBudget.get("bytesUsed"));

        IllegalArgumentException callbackRejected = assertThrows(IllegalArgumentException.class,
                () -> service.acknowledge(5L, new C2AckRequest(
                        "C2CMD-3", "operator", "C".repeat(32), "COMPLETED", null,
                        1, 0, 0, token)));
        assertTrue(callbackRejected.getMessage().contains("c2CallbackLimit=2"));

        IllegalArgumentException bytesRejected = assertThrows(IllegalArgumentException.class,
                () -> service.acknowledge(5L, new C2AckRequest(
                        "C2CMD-3", "operator", "D".repeat(32), "COMPLETED", null,
                        0, 1, 0, token)));
        assertTrue(bytesRejected.getMessage().contains("c2ByteLimit=1024"));

        var reservations = Files.readAllLines(
                platformData.resolve("c2-budget/run-5.jsonl"), StandardCharsets.UTF_8);
        assertEquals(2, reservations.size());
        assertTrue(reservations.stream().noneMatch(line -> line.contains(token)));
        assertEquals(forgedWorkspaceBudget, Files.readString(
                workspace.resolve("operator-control/platform-c2-budget.jsonl"), StandardCharsets.UTF_8));
    }
}
