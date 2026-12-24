package com.canjian.multiagent.service;

import com.canjian.multiagent.model.C2OperationRecord;
import com.canjian.multiagent.repository.C2OperationRecordRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class C2OperationLogServiceTest {
    private C2OperationRecordRepository repository;
    private C2OperationLogService service;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach void setUp() {
        repository = mock(C2OperationRecordRepository.class);
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        service = new C2OperationLogService(repository, mapper);
        AuthContext.set(new AuthContext.AuthenticatedUser(1L, "operator", "Operator", "USER", "test"));
    }
    @AfterEach void cleanUp() { AuthContext.clear(); }

    @Test void recordsSuccessfulInputOutputAndNeverPersistsTransientToken() throws Exception {
        String token = "secret-token-value-12345";
        Map<String, Object> result = service.execute(3L, "ENQUEUE",
                Map.of("operatorToken", token, "command", "PING", "sessionId", "S1"),
                token, null, null,
                () -> Map.of("command_id", "CMD-42", "message", "echo " + token));
        assertEquals("CMD-42", result.get("command_id"));
        var captured = org.mockito.ArgumentCaptor.forClass(C2OperationRecord.class);
        verify(repository, atLeast(2)).saveAndFlush(captured.capture());
        C2OperationRecord record = captured.getValue();
        assertEquals("SUCCEEDED", record.getStatus());
        assertEquals("CMD-42", record.getCommandId());
        assertEquals("operator", record.getActor());
        assertFalse(record.getInputJson().contains(token));
        assertFalse(record.getOutputJson().contains(token));
        assertEquals("[REDACTED]", mapper.readTree(record.getInputJson()).get("operatorToken").asText());
        assertTrue(record.getOutputJson().contains("[REDACTED]"));
        assertNotNull(record.getCompletedAt());
    }

    @Test void recordsFailureWithoutLeakingToken() {
        String token = "secret-token-value-12345";
        assertThrows(IllegalStateException.class, () -> service.execute(3L, "ACK", Map.of("commandId", "C1"),
                token, null, null, () -> { throw new IllegalStateException("utility rejected " + token); }));
        var captured = org.mockito.ArgumentCaptor.forClass(C2OperationRecord.class);
        verify(repository, atLeast(2)).saveAndFlush(captured.capture());
        C2OperationRecord record = captured.getValue();
        assertEquals("FAILED", record.getStatus());
        assertEquals("C1", record.getCommandId());
        assertFalse(record.getErrorMessage().contains(token));
    }

    @Test void oversizedOutputRemainsValidJsonWithExplicitTruncationMarker() throws Exception {
        service.execute(3L, "STATUS", Map.of(), null, null, null,
                () -> Map.of("data", "x".repeat(1_300_000)));
        var captured = org.mockito.ArgumentCaptor.forClass(C2OperationRecord.class);
        verify(repository, atLeast(2)).saveAndFlush(captured.capture());
        var output = mapper.readTree(captured.getValue().getOutputJson());
        assertTrue(output.path("truncated").asBoolean());
        assertTrue(output.path("preview").asText().length() > 0);
    }

    @Test void redactsEmbeddedBasicPasswordAndApiKeyValues() throws Exception {
        service.execute(3L, "STATUS", Map.of("detail", "Authorization: Basic ZGVtbzpzZWNyZXQ= password=DemoSecret123 --api-key KeyValue123"),
                null, null, null, () -> Map.of("message", "token: Value123 secret=Hidden456"));
        var captured = org.mockito.ArgumentCaptor.forClass(C2OperationRecord.class);
        verify(repository, atLeast(2)).saveAndFlush(captured.capture());
        C2OperationRecord record = captured.getValue();
        assertFalse(record.getInputJson().contains("ZGVtbzpzZWNyZXQ="));
        assertFalse(record.getInputJson().contains("DemoSecret123"));
        assertFalse(record.getInputJson().contains("KeyValue123"));
        assertFalse(record.getOutputJson().contains("Value123"));
        assertFalse(record.getOutputJson().contains("Hidden456"));
        mapper.readTree(record.getInputJson());
    }

    @Test void pageSignalsMoreInsteadOfSilentlyDroppingHistory() {
        C2OperationRecord first = new C2OperationRecord();
        C2OperationRecord second = new C2OperationRecord();
        C2OperationRecord third = new C2OperationRecord();
        when(repository.findByRunIdOrderByIdDesc(eq(3L), any())).thenReturn(List.of(first, second, third));
        Map<String, Object> page = service.page(3L, null, 2);
        assertEquals(2, ((List<?>) page.get("items")).size());
        assertEquals(true, page.get("hasMore"));
        assertThrows(IllegalArgumentException.class, () -> service.page(3L, null, 101));
    }
}
