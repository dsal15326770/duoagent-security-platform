package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.repository.AgentNodeAuditLogRepository;
import com.canjian.multiagent.repository.AgentNodeRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.UnauthorizedException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentNodeSecurityServiceTest {

    private static final String SECRET = "a".repeat(64);
    private final AgentNodeRepository nodes = mock(AgentNodeRepository.class);
    private final AgentNodeTaskRepository tasks = mock(AgentNodeTaskRepository.class);
    private final AgentNodeAuditLogRepository audits = mock(AgentNodeAuditLogRepository.class);
    private final AuthorizedShellService shell = mock(AuthorizedShellService.class);
    private AgentNodeSecurityService service;
    private AgentNode node;

    @BeforeEach
    void setUp() {
        node = new AgentNode();
        node.setNodeId("node-a");
        node.setName("Node A");
        node.setStatus("ACTIVE");
        node.setNodeSecret(SECRET);
        when(nodes.findByNodeId("node-a")).thenReturn(Optional.of(node));
        when(nodes.save(any(AgentNode.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(tasks.save(any(AgentNodeTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(tasks.findByNodeIdAndStatusOrderByCreatedAtAsc("node-a", "PENDING")).thenReturn(List.of());
        service = new AgentNodeSecurityService(nodes, tasks, audits, new ObjectMapper(), shell);
    }

    @Test
    void forgedSignaturesCannotQuarantineGuessedNode() throws Exception {
        String path = "/api/agent-nodes/v1/heartbeat";
        String body = "{}";
        long ts = Instant.now().getEpochSecond();
        for (int i = 0; i < 5; i++) {
            String nonce = "badnonce" + i;
            assertThrows(UnauthorizedException.class, () -> service.handleHeartbeat(
                    "node-a", Long.toString(ts), nonce, "0".repeat(64), path, body, "127.0.0.1"));
        }
        assertEquals("ACTIVE", node.getStatus());
        assertEquals(0, node.getAnomalyCount());
        verify(audits, never()).save(any());

        String nonce = "validnonce1";
        Map<String, Object> response = service.handleHeartbeat(
                "node-a", Long.toString(ts), nonce, requestSignature("POST", path, ts, nonce, body),
                path, body, "127.0.0.1");
        assertEquals(true, response.get("ok"));
        assertEquals("ACTIVE", node.getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void polledTaskCarriesNodeBoundExpiringHmacEnvelope() throws Exception {
        AgentNodeTask pending = new AgentNodeTask();
        pending.setTaskId("NTASK-ABC123");
        pending.setNodeId("node-a");
        pending.setActionType("HEALTH_CHECK");
        pending.setParamsJson("{\"probe\":true}");
        pending.setStatus("PENDING");
        when(tasks.findByNodeIdAndStatusOrderByCreatedAtAsc("node-a", "PENDING")).thenReturn(List.of(pending));

        String path = "/api/agent-nodes/v1/poll";
        String body = "{}";
        long ts = Instant.now().getEpochSecond();
        String nonce = "pollnonce1";
        Map<String, Object> response = service.handlePollTasks(
                "node-a", Long.toString(ts), nonce, requestSignature("POST", path, ts, nonce, body),
                path, body, "127.0.0.1");
        List<Map<String, Object>> envelopes = (List<Map<String, Object>>) response.get("tasks");
        assertEquals(1, envelopes.size());
        Map<String, Object> envelope = envelopes.get(0);
        assertEquals("node-a", envelope.get("nodeId"));
        long issued = ((Number) envelope.get("issuedAtEpoch")).longValue();
        long expires = ((Number) envelope.get("expiresAtEpoch")).longValue();
        assertEquals(300L, expires - issued);
        String canonical = envelope.get("nodeId") + "\n" + envelope.get("taskId") + "\n"
                + envelope.get("actionType") + "\n" + issued + "\n" + expires + "\n"
                + envelope.get("envelopeNonce") + "\n" + sha256((String) envelope.get("paramsJson"));
        assertEquals(hmacHex(SECRET, canonical), envelope.get("taskSignature"));
    }

    private static String requestSignature(String method, String path, long ts, String nonce, String body) throws Exception {
        return hmacHex(SECRET, method + "\n" + path + "\n" + ts + "\n" + nonce + "\n" + sha256(body));
    }

    private static String sha256(String value) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hmacHex(String secret, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return hex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] value) {
        StringBuilder out = new StringBuilder();
        for (byte b : value) out.append(String.format("%02x", b));
        return out.toString();
    }
}
