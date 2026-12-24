package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.PayloadHeaderInput;
import com.canjian.multiagent.dto.RequestDtos.PayloadReplayRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.PayloadReplayRecord;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.PayloadReplayRecordRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PayloadReplayServiceTest {

    private static final long RUN_ID = 77L;
    private static final long FINDING_ID = 501L;

    @TempDir
    Path workspace;

    private final PayloadReplayRecordRepository replayRepo = mock(PayloadReplayRecordRepository.class);
    private final SecurityFindingRepository findingRepo = mock(SecurityFindingRepository.class);
    private final AssessmentRunRepository runRepo = mock(AssessmentRunRepository.class);
    private final AuthService authService = mock(AuthService.class);
    private final RealtimeEventService realtimeEvents = mock(RealtimeEventService.class);
    private final ConfigManagementService configManagementService = mock(ConfigManagementService.class);
    private final ControlPlaneBridgeService controlPlaneBridgeService = mock(ControlPlaneBridgeService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    private final AtomicLong replayIds = new AtomicLong(9_001L);
    private final AtomicReference<PayloadReplayRecord> persisted = new AtomicReference<>();
    private final AtomicReference<String> receivedAuthorization = new AtomicReference<>();
    private final AtomicReference<String> receivedCookie = new AtomicReference<>();
    private final AtomicReference<String> receivedBody = new AtomicReference<>();
    private final AtomicInteger echoHits = new AtomicInteger();
    private final AtomicInteger redirectHits = new AtomicInteger();
    private final AtomicInteger redirectSinkHits = new AtomicInteger();

    private HttpServer server;
    private String origin;
    private AssessmentRun run;
    private SecurityFinding finding;
    private PayloadReplayService service;

    @BeforeEach
    void setUp() throws Exception {
        mapper.findAndRegisterModules();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/echo", this::echo);
        server.createContext("/redirect", this::redirect);
        server.createContext("/redirect-sink", exchange -> {
            redirectSinkHits.incrementAndGet();
            writeResponse(exchange, 200, "text/plain; charset=UTF-8", "redirect-followed");
        });
        server.start();
        origin = "http://127.0.0.1:" + server.getAddress().getPort();

        run = new AssessmentRun();
        run.setId(RUN_ID);
        run.setRunCode("RUN-PAYLOAD-77");
        run.setName("Payload replay test");
        run.setEngagementMode("AUTHORIZED_RED_TEAM");
        run.setAuthorizationRef("AUTH-PAYLOAD-77");
        run.setAuthorizedScope(origin + "/");
        run.setWorkspacePath(workspace.toString());

        finding = new SecurityFinding();
        finding.setId(FINDING_ID);
        finding.setRunId(RUN_ID);
        finding.setFindingCode("FIND-501");
        finding.setTitle("Verified echo finding");
        finding.setStatus("CONFIRMED");
        finding.setQaStatus("APPROVED");
        finding.setQaReviewerUserId(22L);
        finding.setQaReviewerUsername("independent-reviewer");
        finding.setQaReviewedRunOwnerUserId(11L);
        finding.setQaReviewedAt(Instant.now());
        finding.setQaReviewComment("Independent replay evidence confirmed by reviewer account.");
        finding.setReproductionQualityStatus("COMPLETE");
        finding.setVerificationStatus("VERIFIED");
        finding.setHttpMethod("POST");
        finding.setTargetUrl(origin + "/echo");
        finding.setVerificationPayload("{\"name\":\"verified-payload\"}");
        finding.setRequestSnapshot("POST /echo HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n{}");
        finding.setResponseSnapshot("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{}");

        when(authService.requireRunAccess(RUN_ID)).thenReturn(run);
        when(findingRepo.findById(FINDING_ID)).thenReturn(Optional.of(finding));
        when(findingRepo.findByRunIdOrderByDetectedAtDesc(RUN_ID)).thenReturn(List.of(finding));
        when(replayRepo.findByRunIdOrderByCreatedAtDesc(RUN_ID)).thenReturn(List.of());
        when(configManagementService.validateSafeHttpUrl(anyString(), eq(true))).thenReturn(null);
        when(controlPlaneBridgeService.getControlPlaneStatus(RUN_ID)).thenReturn(Map.of(
                "scope", Map.of(
                        "exists", true,
                        "windowValid", true,
                        "maxParallel", 4,
                        "httpRps", 200.0d
                )
        ));
        when(replayRepo.save(any(PayloadReplayRecord.class))).thenAnswer(invocation -> {
            PayloadReplayRecord record = invocation.getArgument(0);
            if (record.getId() == null) record.setId(replayIds.getAndIncrement());
            if (record.getCreatedAt() == null) record.setCreatedAt(Instant.now());
            persisted.set(record);
            return record;
        });

        AuthContext.set(new AuthContext.AuthenticatedUser(11L, "payload-owner", "Payload Owner", "USER", "jti-11"));
        service = new PayloadReplayService(
                replayRepo,
                findingRepo,
                runRepo,
                authService,
                realtimeEvents,
                configManagementService,
                controlPlaneBridgeService,
                mapper
        );
    }

    @AfterEach
    void tearDown() {
        AuthContext.clear();
        if (server != null) server.stop(0);
    }

    @Test
    void realEchoSendsLiveSecretsButPersistsOnlyRedactedEvidenceWithValidHash() throws Exception {
        String requestSecret = "request-secret-501";
        PayloadReplayRequest request = request(
                "POST",
                origin + "/echo?token=url-secret-501",
                List.of(
                        new PayloadHeaderInput("Content-Type", "application/json"),
                        new PayloadHeaderInput("Authorization", "Bearer header-secret-501"),
                        new PayloadHeaderInput("Cookie", "sid=cookie-secret-501"),
                        new PayloadHeaderInput("X-Trace-Id", "trace-visible")
                ),
                "{\"token\":\"" + requestSecret + "\",\"name\":\"retest\"}",
                true
        );

        Map<String, Object> row = service.replay(RUN_ID, request);

        assertAll(
                () -> assertEquals(1, echoHits.get()),
                () -> assertEquals("Bearer header-secret-501", receivedAuthorization.get()),
                () -> assertEquals("sid=cookie-secret-501", receivedCookie.get()),
                () -> assertTrue(receivedBody.get().contains(requestSecret)),
                () -> assertEquals(200, row.get("statusCode")),
                () -> assertEquals("SUCCESS", row.get("outcome"))
        );

        PayloadReplayRecord record = persisted.get();
        assertNotNull(record);
        String persistedMaterial = String.join("\n",
                value(record.getUrl()),
                value(record.getRequestHeadersJson()),
                value(record.getRequestBody()),
                value(record.getResponseHeadersJson()),
                value(record.getResponseBody()),
                value(record.getResponseBodyBase64()),
                row.toString()
        );
        assertAll(
                () -> assertFalse(persistedMaterial.contains("url-secret-501")),
                () -> assertFalse(persistedMaterial.contains("header-secret-501")),
                () -> assertFalse(persistedMaterial.contains("cookie-secret-501")),
                () -> assertFalse(persistedMaterial.contains(requestSecret)),
                () -> assertFalse(persistedMaterial.contains("response-secret-501")),
                () -> assertTrue(persistedMaterial.contains("<REDACTED>")),
                () -> assertTrue(persistedMaterial.contains("trace-visible"))
        );
        String decodedStoredText = new String(
                Base64.getDecoder().decode(record.getResponseBodyBase64()),
                StandardCharsets.UTF_8
        );
        assertFalse(decodedStoredText.contains("response-secret-501"));
        assertTrue(decodedStoredText.contains("<REDACTED>"));

        Path evidence = workspace.resolve(record.getEvidencePath()).normalize();
        assertTrue(evidence.startsWith(workspace.toAbsolutePath().normalize()));
        assertTrue(Files.isRegularFile(evidence));
        byte[] evidenceBytes = Files.readAllBytes(evidence);
        String evidenceText = new String(evidenceBytes, StandardCharsets.UTF_8);
        String actualSha256 = HexFormat.of().withUpperCase().formatHex(
                MessageDigest.getInstance("SHA-256").digest(evidenceBytes)
        );
        assertAll(
                () -> assertEquals(actualSha256, record.getEvidenceSha256()),
                () -> assertEquals(actualSha256, row.get("evidenceSha256")),
                () -> assertFalse(evidenceText.contains("header-secret-501")),
                () -> assertFalse(evidenceText.contains("cookie-secret-501")),
                () -> assertFalse(evidenceText.contains(requestSecret)),
                () -> assertFalse(evidenceText.contains("response-secret-501")),
                () -> assertTrue(evidenceText.contains("\"liveSecretsPersisted\" : false"))
        );
    }

    @Test
    void unverifiedFindingIsBlockedBeforeAnyNetworkOrAuditWrite() {
        finding.setVerificationStatus("RECORDED");

        assertThrows(IllegalStateException.class, () -> service.replay(
                RUN_ID, request("GET", origin + "/echo", List.of(), "", false)
        ));

        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void incompleteReproductionPacketIsBlockedBeforeAnyNetworkOrAuditWrite() {
        finding.setReproductionQualityStatus("INCOMPLETE");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> service.replay(
                RUN_ID, request("GET", origin + "/echo", List.of(), "", false)
        ));

        assertTrue(error.getMessage().contains("COMPLETE"));
        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void approvedStringWithoutIndependentReviewerFactsIsBlocked() {
        finding.setQaReviewerUserId(null);
        finding.setQaReviewerUsername(null);
        finding.setQaReviewedRunOwnerUserId(null);
        finding.setQaReviewedAt(null);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> service.replay(
                RUN_ID, request("GET", origin + "/echo", List.of(), "", false)
        ));

        assertTrue(error.getMessage().contains("QA"));
        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void crossOriginTargetIsBlockedBeforeAnyNetworkOrAuditWrite() {
        String differentOrigin = "http://localhost:" + server.getAddress().getPort() + "/echo";

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.replay(
                RUN_ID, request("GET", differentOrigin, List.of(), "", false)
        ));

        assertTrue(error.getMessage().contains("同源"));
        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void crlfHeaderInjectionIsBlockedBeforeAnyNetworkOrAuditWrite() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.replay(
                RUN_ID,
                request(
                        "GET",
                        origin + "/echo",
                        List.of(new PayloadHeaderInput("X-Safe", "safe\r\nX-Injected: yes")),
                        "",
                        false
                )
        ));

        assertTrue(error.getMessage().contains("CR/LF"));
        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void stateChangingMethodNeedsSeparateDestructiveConfirmation() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.replay(
                RUN_ID,
                new PayloadReplayRequest(
                        FINDING_ID,
                        "POST",
                        origin + "/echo",
                        List.of(new PayloadHeaderInput("Content-Type", "application/json")),
                        "{}",
                        5,
                        16 * 1024,
                        true,
                        false,
                        "authorized state change retest"
                )
        ));

        assertTrue(error.getMessage().contains("destructiveConfirmed=true"));
        assertEquals(0, echoHits.get());
        verify(replayRepo, never()).save(any());
    }

    @Test
    void redirectIsRecordedButLocationIsNeverFollowed() {
        finding.setHttpMethod("GET");
        finding.setTargetUrl(origin + "/redirect");

        Map<String, Object> row = service.replay(
                RUN_ID, request("GET", origin + "/redirect", List.of(), "", false)
        );

        assertAll(
                () -> assertEquals(1, redirectHits.get()),
                () -> assertEquals(0, redirectSinkHits.get()),
                () -> assertEquals(302, row.get("statusCode")),
                () -> assertEquals("REDIRECT_BLOCKED", row.get("outcome")),
                () -> assertEquals("/redirect", row.get("path"))
        );
        assertNotNull(row.get("evidencePath"));
        assertNotNull(row.get("evidenceSha256"));
    }

    private PayloadReplayRequest request(
            String method,
            String url,
            List<PayloadHeaderInput> headers,
            String body,
            boolean destructiveConfirmed
    ) {
        return new PayloadReplayRequest(
                FINDING_ID,
                method,
                url,
                headers,
                body,
                5,
                16 * 1024,
                true,
                destructiveConfirmed,
                "authorized payload replay test"
        );
    }

    private void echo(HttpExchange exchange) throws IOException {
        echoHits.incrementAndGet();
        receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        receivedCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
        receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        exchange.getResponseHeaders().add("Set-Cookie", "sid=response-secret-501; HttpOnly");
        writeResponse(
                exchange,
                200,
                "application/json; charset=UTF-8",
                "{\"token\":\"response-secret-501\",\"result\":\"ok\"}"
        );
    }

    private void redirect(HttpExchange exchange) throws IOException {
        redirectHits.incrementAndGet();
        exchange.getResponseHeaders().add("Location", origin + "/redirect-sink");
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    private static void writeResponse(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
