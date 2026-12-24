package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.C2BindingRequest;
import com.canjian.multiagent.dto.RequestDtos.C2EnqueueRequest;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.model.C2PluginManifest;
import com.canjian.multiagent.repository.C2PluginManifestRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class C2PluginServiceTest {
    private static final String QUEUE_JSON = """
            {"schemaVersion":1,"name":"queue preset","version":"1.0","actions":[
              {"id":"ping","label":"Ping","kind":"QUEUE","command":"PING","ttlSeconds":30,"byteAllowance":4096}]}
            """;
    private static final String SHELL_JSON = """
            {"schemaVersion":1,"name":"node preset","version":"1.0","actions":[
              {"id":"host","label":"Host summary","kind":"NODE_SHELL","command":"hostname","shell":"AUTO","timeoutSeconds":30,"outputLimitBytes":4096}]}
            """;
    private C2PluginManifestRepository repository;
    private C2OperatorService c2;
    private AuthorizedShellService shell;
    private C2OperationLogService audit;
    private AuthService auth;
    private C2PluginService service;

    @BeforeEach void setUp() {
        repository = mock(C2PluginManifestRepository.class);
        c2 = mock(C2OperatorService.class);
        shell = mock(AuthorizedShellService.class);
        audit = mock(C2OperationLogService.class);
        auth = mock(AuthService.class);
        service = new C2PluginService(repository, c2, shell, audit, auth, new ObjectMapper());
        AuthContext.set(new AuthContext.AuthenticatedUser(1L, "admin", "Admin", "ADMIN", "test"));
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(audit.execute(anyLong(), anyString(), any(), nullable(String.class), nullable(Long.class), nullable(String.class), any()))
                .thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(6)).get());
    }
    @AfterEach void cleanUp() { AuthContext.clear(); }

    @Test void uploadPersistsDisabledJsonAndExactDigest() throws Exception {
        var file = file("preset.json", QUEUE_JSON);
        C2PluginManifest result = service.upload(file);
        assertFalse(result.isEnabled());
        assertEquals(QUEUE_JSON, result.getManifestJson());
        assertEquals(digest(QUEUE_JSON), result.getSha256());
        assertEquals("admin", result.getUploadedBy());
        verify(repository).saveAndFlush(any());
    }

    @Test void rejectsExecutableArchiveTraversalUnknownFieldsAndDuplicates() {
        assertThrows(IllegalArgumentException.class, () -> service.upload(file("plugin.py", QUEUE_JSON)));
        assertThrows(IllegalArgumentException.class, () -> service.upload(file("../plugin.json", QUEUE_JSON)));
        assertThrows(IllegalArgumentException.class, () -> service.upload(file("plugin.json", QUEUE_JSON.replace("\"actions\"", "\"script\":\"rm -rf /\",\"actions\""))));
        assertThrows(IllegalArgumentException.class, () -> service.upload(file("plugin.json", QUEUE_JSON.replace("\"name\":\"queue preset\"", "\"name\":\"one\",\"name\":\"two\""))));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test void enablingRequiresAdminReviewAndMatchingHash() throws Exception {
        C2PluginManifest plugin = plugin(QUEUE_JSON, false);
        when(repository.findById(7L)).thenReturn(Optional.of(plugin));
        assertThrows(IllegalArgumentException.class, () -> service.setEnabled(7L, true, plugin.getSha256(), false));
        assertThrows(IllegalArgumentException.class, () -> service.setEnabled(7L, true, "bad", true));
        assertTrue(service.setEnabled(7L, true, plugin.getSha256(), true).isEnabled());
    }

    @Test void queueActionMapsToExistingBoundedC2ServiceAndAudit() throws Exception {
        C2PluginManifest plugin = plugin(QUEUE_JSON, true);
        when(repository.findById(7L)).thenReturn(Optional.of(plugin));
        when(c2.enqueue(eq(2L), any())).thenReturn(Map.of("command_id", "C-1", "ok", true));
        C2BindingRequest binding = new C2BindingRequest("c2-session.json", "S1", "c2-build-plan.json", "P1", "c2-build-attestation.json", "B1", "operator");
        var request = new C2PluginService.ExecuteRequest(binding, "secret-token-value-12345", null, null, true);
        assertEquals("C-1", service.execute(2L, 7L, "ping", request).get("command_id"));
        var capture = org.mockito.ArgumentCaptor.forClass(C2EnqueueRequest.class);
        verify(c2).enqueue(eq(2L), capture.capture());
        assertEquals("PING", capture.getValue().command());
        assertEquals(30, capture.getValue().ttlSeconds());
        verify(audit).execute(eq(2L), eq("PLUGIN_QUEUE"), any(), eq("secret-token-value-12345"), eq(7L), eq("ping"), any());
    }

    @Test void nodeActionDispatchesOnlyToBoundNodeServiceAndReturnsTaskLink() throws Exception {
        C2PluginManifest plugin = plugin(SHELL_JSON, true);
        when(repository.findById(7L)).thenReturn(Optional.of(plugin));
        AgentNodeTask task = new AgentNodeTask(); task.setTaskId("SHELL-1"); task.setNodeId("NODE-1"); task.setStatus("PENDING");
        when(shell.dispatch(eq(2L), any())).thenReturn(task);
        var request = new C2PluginService.ExecuteRequest(null, null, "NODE-1", "approved host check", true);
        assertEquals("SHELL-1", service.execute(2L, 7L, "host", request).get("taskId"));
        verify(shell).dispatch(eq(2L), argThat(input -> "hostname".equals(input.command()) &&
                "NODE-1".equals(input.nodeId()) && Boolean.TRUE.equals(input.authorizationConfirmed())));
    }

    @Test void deniedRunOrDisabledPluginCannotDispatchAnything() throws Exception {
        doThrow(new ForbiddenException("not owner")).when(auth).requireRunAccess(2L);
        C2PluginManifest plugin = plugin(QUEUE_JSON, true);
        when(repository.findById(7L)).thenReturn(Optional.of(plugin));
        assertThrows(ForbiddenException.class, () -> service.execute(2L, 7L, "ping", new C2PluginService.ExecuteRequest(null, null, null, null, true)));
        verifyNoInteractions(c2, shell, audit);
        reset(auth);
        plugin.setEnabled(false);
        assertThrows(IllegalStateException.class, () -> service.execute(2L, 7L, "ping", new C2PluginService.ExecuteRequest(null, null, null, null, true)));
        verifyNoInteractions(c2, shell, audit);
    }

    private static MockMultipartFile file(String name, String json) {
        return new MockMultipartFile("file", name, "application/json", json.getBytes(StandardCharsets.UTF_8));
    }
    private static String digest(String raw) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }
    private static C2PluginManifest plugin(String raw, boolean enabled) throws Exception {
        C2PluginManifest plugin = new C2PluginManifest();
        plugin.setManifestJson(raw); plugin.setSha256(digest(raw)); plugin.setEnabled(enabled);
        return plugin;
    }
}
