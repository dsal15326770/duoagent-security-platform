package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.PayloadHeaderInput;
import com.canjian.multiagent.dto.RequestDtos.PayloadReplayRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.PayloadReplayRecord;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.PayloadReplayRecordRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.TooManyRequestsException;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.IDN;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Run-owner-scoped, Burp-like HTTP history and bounded repeater for findings
 * that have passed the reproduction and independent-QA gates.
 */
@Service
public class PayloadReplayService {

    private static final int MAX_REQUEST_BODY_BYTES = 256 * 1024;
    private static final int MIN_RESPONSE_BYTES = 1024;
    private static final int DEFAULT_RESPONSE_BYTES = 256 * 1024;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_HEADERS = 64;
    private static final int MAX_HEADER_BYTES = 64 * 1024;
    private static final int MAX_URL_LENGTH = 2_000;
    private static final int MAX_JUSTIFICATION_LENGTH = 500;
    private static final int MAX_TIMEOUT_SECONDS = 30;
    private static final long HISTORY_TRAFFIC_CACHE_NANOS = Duration.ofSeconds(5).toNanos();

    private static final Set<String> ALLOWED_METHODS = Set.of(
            "GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"
    );
    private static final Set<String> STATE_CHANGING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final Set<String> ALLOWED_ENGAGEMENT_MODES = Set.of(
            "AUTHORIZED_RED_TEAM", "PURPLE_TEAM", "RETEST"
    );
    private static final Set<String> CONFIRMED_FINDING_STATES = Set.of(
            "CONFIRMED", "QA_APPROVED", "REMEDIATED"
    );
    private static final Set<String> FORBIDDEN_REQUEST_HEADERS = Set.of(
            "host", "content-length", "connection", "transfer-encoding", "upgrade",
            "keep-alive", "te", "trailer", "via", "forwarded", "accept-encoding", "content-encoding"
    );
    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie",
            "x-api-key", "api-key", "apikey", "x-auth-token", "x-csrf-token"
    );

    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}");
    private static final Pattern RESPONSE_STATUS = Pattern.compile("(?im)^HTTP/\\d(?:\\.\\d)?\\s+(\\d{3})\\b");
    private static final Pattern CONTENT_TYPE = Pattern.compile("(?im)^Content-Type\\s*:\\s*([^\\r\\n]+)");
    private static final Pattern URL_SECRET = Pattern.compile(
            "(?i)([?&](?:access_token|token|api_key|apikey|key|secret|password|session|sig|signature|auth)=)[^&#\\s]*"
    );
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(['\\\"](?:password|passwd|token|access_token|refresh_token|secret|api[_-]?key|authorization|cookie)['\\\"]\\s*:\\s*['\\\"])([^'\\\"]*)(['\\\"])"
    );
    private static final Pattern FORM_SECRET = Pattern.compile(
            "(?i)((?:^|[&;])(?:password|passwd|token|access_token|refresh_token|secret|api[_-]?key|authorization|cookie)=)[^&;\\r\\n]*"
    );
    private static final Pattern BEARER_SECRET = Pattern.compile(
            "(?i)(Bearer\\s+)[A-Za-z0-9._~+\\/=-]+"
    );
    private static final Pattern BASIC_SECRET = Pattern.compile(
            "(?i)(Basic\\s+)[A-Za-z0-9+\\/=-]+"
    );
    private static final Pattern XML_SECRET = Pattern.compile(
            "(?is)(<(password|passwd|token|access_token|refresh_token|secret|api[_-]?key|authorization|cookie)[^>]*>)(.*?)(</\\2\\s*>)"
    );

    private final PayloadReplayRecordRepository replayRepo;
    private final SecurityFindingRepository findingRepo;
    private final AssessmentRunRepository runRepo;
    private final AuthService authService;
    private final RealtimeEventService realtimeEvents;
    private final ConfigManagementService configManagementService;
    private final ControlPlaneBridgeService controlPlaneBridgeService;
    private final ObjectMapper mapper;

    private final ConcurrentHashMap<Long, AtomicInteger> inFlightByRun = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, AtomicLong> nextRequestNanosByRun = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CachedTrafficBudget> historyTrafficCache = new ConcurrentHashMap<>();

    public PayloadReplayService(
            PayloadReplayRecordRepository replayRepo,
            SecurityFindingRepository findingRepo,
            AssessmentRunRepository runRepo,
            AuthService authService,
            RealtimeEventService realtimeEvents,
            ConfigManagementService configManagementService,
            ControlPlaneBridgeService controlPlaneBridgeService,
            ObjectMapper mapper
    ) {
        this.replayRepo = replayRepo;
        this.findingRepo = findingRepo;
        this.runRepo = runRepo;
        this.authService = authService;
        this.realtimeEvents = realtimeEvents;
        this.configManagementService = configManagementService;
        this.controlPlaneBridgeService = controlPlaneBridgeService;
        this.mapper = mapper;
    }

    /**
     * Returns either one run's history or every run accessible to the current user.
     * A non-admin never receives entries belonging to another owner.
     */
    public List<Map<String, Object>> history(Long runId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AssessmentRun run : accessibleRuns(runId)) {
            List<SecurityFinding> findings = findingRepo.findByRunIdOrderByDetectedAtDesc(run.getId());
            Map<Long, SecurityFinding> findingsById = new LinkedHashMap<>();
            TrafficBudget displayTraffic = TrafficBudget.displayOnly();
            boolean needsLiveTrafficCheck = findings.stream()
                    .anyMatch(finding -> eligibilityIssues(run, finding, displayTraffic).isEmpty());
            TrafficBudget traffic = needsLiveTrafficCheck
                    ? loadTrafficBudgetForHistory(run.getId())
                    : displayTraffic;

            for (SecurityFinding finding : findings) {
                findingsById.put(finding.getId(), finding);
                // Confirmed findings remain visible even when their reproduction packet is incomplete.
                if (isConfirmedFinding(finding)) rows.add(findingEntry(run, finding, traffic));
            }
            for (PayloadReplayRecord record : replayRepo.findByRunIdOrderByCreatedAtDesc(run.getId())) {
                rows.add(replayEntry(run, record, findingsById.get(record.getFindingId()), traffic));
            }
        }
        rows.sort(Comparator.comparing(this::entryTime, Comparator.nullsLast(Comparator.reverseOrder())));
        return rows;
    }

    /** Sends one explicitly authorized request and returns the new history row directly. */
    public Map<String, Object> replay(Long runId, PayloadReplayRequest request) {
        if (request == null) throw new IllegalArgumentException("重放请求不能为空");
        if (request.findingId() == null || request.findingId() <= 0) {
            throw new IllegalArgumentException("findingId 必须是有效的问题编号");
        }

        AssessmentRun run = authService.requireRunAccess(runId);
        SecurityFinding finding = requireFinding(runId, request.findingId());
        TrafficBudget traffic = loadTrafficBudget(runId);
        validateReplayEligibility(run, finding, traffic);

        if (!Boolean.TRUE.equals(request.authorizationConfirmed())) {
            throw new IllegalArgumentException("必须显式确认本次重放仍在书面授权范围内");
        }

        String method = normalizeMethod(isBlank(request.method()) ? finding.getHttpMethod() : request.method());
        String justification = requiredBounded(
                request.justification(), 8, MAX_JUSTIFICATION_LENGTH, "justification"
        );

        int timeoutSeconds = request.timeoutSeconds() == null ? 15 : request.timeoutSeconds();
        if (timeoutSeconds < 1 || timeoutSeconds > MAX_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("timeoutSeconds 必须在 1-" + MAX_TIMEOUT_SECONDS + " 秒之间");
        }
        int maxResponseBytes = request.maxResponseBytes() == null
                ? DEFAULT_RESPONSE_BYTES : request.maxResponseBytes();
        if (maxResponseBytes < MIN_RESPONSE_BYTES || maxResponseBytes > MAX_RESPONSE_BYTES) {
            throw new IllegalArgumentException(
                    "maxResponseBytes 必须在 " + MIN_RESPONSE_BYTES + "-" + MAX_RESPONSE_BYTES + " 之间"
            );
        }

        String target = isBlank(request.url()) ? finding.getTargetUrl() : request.url().trim();
        URI targetUri = validateTarget(run, finding, target);
        String safeUrlError = configManagementService.validateSafeHttpUrl(targetUri.toString(), true);
        if (safeUrlError != null) {
            throw new IllegalArgumentException("重放 URL 未通过 SSRF/元数据地址安全检查：" + safeUrlError);
        }

        Map<String, String> requestHeaders = validateHeaders(request.headers());
        if ((STATE_CHANGING_METHODS.contains(method) || hasMethodOverride(requestHeaders, targetUri))
                && !Boolean.TRUE.equals(request.destructiveConfirmed())) {
            throw new IllegalArgumentException(
                    method + " 或方法覆盖参数可能改变目标状态，必须显式 destructiveConfirmed=true"
            );
        }
        String requestBody = request.body() == null ? "" : request.body();
        if (requestBody.getBytes(StandardCharsets.UTF_8).length > MAX_REQUEST_BODY_BYTES) {
            throw new IllegalArgumentException("请求体超过 256 KiB 上限");
        }

        AtomicInteger inFlight = inFlightByRun.computeIfAbsent(runId, ignored -> new AtomicInteger());
        int current = inFlight.incrementAndGet();
        if (current > traffic.maxParallel()) {
            releaseConcurrency(inFlight);
            throw new TooManyRequestsException(
                    "Payload 重放并发已达到控制面 maxParallel=" + traffic.maxParallel()
            );
        }
        try {
            enforceHttpRate(runId, traffic.httpRps());
            return executeReplay(
                    run, finding, method, targetUri, requestHeaders, requestBody,
                    timeoutSeconds, maxResponseBytes, justification,
                    Boolean.TRUE.equals(request.destructiveConfirmed()), traffic
            );
        } finally {
            releaseConcurrency(inFlight);
        }
    }

    private Map<String, Object> executeReplay(
            AssessmentRun run,
            SecurityFinding finding,
            String method,
            URI targetUri,
            Map<String, String> requestHeaders,
            String requestBody,
            int timeoutSeconds,
            int maxResponseBytes,
            String justification,
            boolean destructiveConfirmed,
            TrafficBudget traffic
    ) {
        PayloadReplayRecord record = new PayloadReplayRecord();
        record.setRunId(run.getId());
        record.setFindingId(finding.getId());
        record.setFindingCode(defaultString(finding.getFindingCode(), "finding-" + finding.getId()));
        record.setActor(AuthContext.requireUser().username());
        record.setMethod(method);
        record.setUrl(sanitizeUrl(targetUri.toString()));
        record.setRequestHeadersJson(writeJson(sanitizeRequestHeaders(requestHeaders)));
        record.setRequestBody(redactBody(sanitizeUrl(requestBody)));
        record.setReason(redactBody(sanitizeUrl(justification)));
        record.setTimeoutSeconds(timeoutSeconds);
        record.setMaxResponseBytes(maxResponseBytes);
        record.setAuthorizationConfirmed(true);
        record.setDestructiveConfirmed(destructiveConfirmed);
        record.setStartedAt(Instant.now());

        // Commit the RUNNING audit record before making any external side effect.
        record = replayRepo.save(record);
        long startedNanos = System.nanoTime();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(Math.min(10, timeoutSeconds)))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .version(HttpClient.Version.HTTP_1_1)
                    .build();
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(targetUri)
                    .timeout(Duration.ofSeconds(timeoutSeconds));
            requestHeaders.forEach(builder::header);
            HttpRequest.BodyPublisher publisher = requestBody.isEmpty()
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8);
            builder.method(method, publisher);

            HttpResponse<InputStream> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();
            BoundedBody body;
            try (InputStream input = response.body()) {
                body = readBounded(input, maxResponseBytes);
            }

            String contentType = response.headers().firstValue("content-type")
                    .orElse("application/octet-stream");
            boolean textual = isTextual(contentType);
            if (textual) {
                String redactedText = redactBody(sanitizeUrl(
                        new String(body.bytes(), responseCharset(contentType))
                ));
                record.setResponseBody(redactedText);
                // Never retain the original unredacted text in a second base64 representation.
                record.setResponseBodyBase64(Base64.getEncoder().encodeToString(
                        redactedText.getBytes(StandardCharsets.UTF_8)
                ));
                record.setResponseBodyEncoding("UTF8_REDACTED");
            } else {
                record.setResponseBody("<binary response; inspect bounded responseBodyBase64>");
                record.setResponseBodyBase64(Base64.getEncoder().encodeToString(body.bytes()));
                record.setResponseBodyEncoding("BASE64");
            }

            record.setResponseStatus(response.statusCode());
            record.setResponseContentType(bound(contentType, 300));
            record.setResponseBytes((long) body.bytes().length);
            record.setLatencyMs(latencyMs);
            record.setResponseHeadersJson(writeJson(sanitizeResponseHeaders(response.headers().map())));
            record.setResponseTruncated(body.truncated());
            if (response.statusCode() >= 300 && response.statusCode() < 400) {
                record.setResult("REDIRECT_BLOCKED");
            } else if (response.statusCode() >= 200 && response.statusCode() < 400) {
                record.setResult("SUCCESS");
            } else {
                record.setResult("HTTP_ERROR");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            record.setResult("NETWORK_ERROR");
            record.setLatencyMs(Duration.ofNanos(System.nanoTime() - startedNanos).toMillis());
            record.setErrorMessage("重放被中断");
        } catch (Exception e) {
            record.setResult("NETWORK_ERROR");
            record.setLatencyMs(Duration.ofNanos(System.nanoTime() - startedNanos).toMillis());
            record.setErrorMessage(sanitizeError(e));
        }
        record.setCompletedAt(Instant.now());

        // Persist the actual HTTP result before evidence I/O. Evidence failure must not disguise
        // an already-sent request as a request that never happened.
        record = replayRepo.save(record);
        try {
            writeEvidence(run, finding, record);
        } catch (Exception evidenceError) {
            record.setErrorMessage(appendWarning(
                    record.getErrorMessage(),
                    "[EVIDENCE_WRITE_FAILED] " + sanitizeError(evidenceError)
            ));
        }
        record = replayRepo.save(record);

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("runId", run.getId());
        event.put("findingId", finding.getId());
        event.put("findingCode", finding.getFindingCode());
        event.put("replayId", record.getId());
        event.put("result", record.getResult());
        event.put("responseStatus", record.getResponseStatus());
        event.put("latencyMs", record.getLatencyMs());
        try {
            realtimeEvents.broadcast("payload-replay-completed", event);
        } catch (RuntimeException eventError) {
            record.setErrorMessage(appendWarning(
                    record.getErrorMessage(),
                    "[EVENT_BROADCAST_FAILED] " + sanitizeError(eventError)
            ));
            record = replayRepo.save(record);
        }

        return replayEntry(run, record, finding, traffic);
    }

    private List<AssessmentRun> accessibleRuns(Long runId) {
        if (runId != null) return List.of(authService.requireRunAccess(runId));

        Set<Long> accessibleIds = authService.getAccessibleRunIds();
        if (accessibleIds == null) return runRepo.findAllByOrderByCreatedAtDesc();
        if (accessibleIds.isEmpty()) return List.of();

        List<AssessmentRun> runs = new ArrayList<>();
        for (AssessmentRun run : runRepo.findAllById(accessibleIds)) {
            authService.enforceRunOwnership(run);
            runs.add(run);
        }
        runs.sort(Comparator.comparing(
                AssessmentRun::getCreatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        return runs;
    }

    private SecurityFinding requireFinding(Long runId, Long findingId) {
        SecurityFinding finding = findingRepo.findById(findingId)
                .orElseThrow(() -> new IllegalArgumentException("Finding not found in run: " + findingId));
        if (!Objects.equals(runId, finding.getRunId())) {
            throw new IllegalArgumentException("Finding not found in run: " + findingId);
        }
        authService.enforceFindingAccess(finding);
        return finding;
    }

    private void validateReplayEligibility(AssessmentRun run, SecurityFinding finding, TrafficBudget traffic) {
        List<String> issues = eligibilityIssues(run, finding, traffic);
        if (!issues.isEmpty()) {
            throw new IllegalStateException("该问题尚未满足 Payload 重放门禁：" + String.join("；", issues));
        }
    }

    private List<String> eligibilityIssues(AssessmentRun run, SecurityFinding finding, TrafficBudget traffic) {
        List<String> issues = new ArrayList<>();
        if (!isConfirmedFinding(finding)) issues.add("问题状态不是 CONFIRMED/QA_APPROVED/REMEDIATED");
        if (!"COMPLETE".equalsIgnoreCase(finding.getReproductionQualityStatus())) {
            issues.add("复现材料不是 COMPLETE");
        }
        if (!FindingQaPolicy.isIndependentlyApproved(finding)) {
            issues.add("独立 QA 尚未由不同于任务所有者的已认证复核人批准");
        }
        if (!"VERIFIED".equalsIgnoreCase(finding.getVerificationStatus())) {
            issues.add("verificationStatus 尚未 VERIFIED");
        }
        if (!hasReplayMaterial(finding)) issues.add("缺少 verificationPayload/requestSnapshot");
        if (!ALLOWED_ENGAGEMENT_MODES.contains(upper(run.getEngagementMode()))) {
            issues.add("任务模式不允许主动重放");
        }
        if (isBlank(run.getAuthorizationRef())) issues.add("缺少 authorizationRef");
        if (isBlank(run.getAuthorizedScope())) issues.add("缺少 authorizedScope");
        if (!traffic.usable()) issues.add(traffic.issue());
        try {
            URI uri = validateBasicUri(finding.getTargetUrl());
            if (!isWithinAuthorizedScope(uri, run.getAuthorizedScope())) {
                issues.add("问题目标不在 authorizedScope");
            }
        } catch (Exception e) {
            issues.add("问题 targetUrl 无效");
        }
        return List.copyOf(new LinkedHashSet<>(issues));
    }

    private TrafficBudget loadTrafficBudget(Long runId) {
        try {
            Map<String, Object> status = controlPlaneBridgeService.getControlPlaneStatus(runId);
            Object rawScope = status.get("scope");
            if (!(rawScope instanceof Map<?, ?> scope)) {
                return TrafficBudget.invalid("控制面缺少有效 scope 状态");
            }
            if (!asBoolean(scope.get("exists"))) {
                return TrafficBudget.invalid("控制面 scope.json 不存在");
            }
            if (!asBoolean(scope.get("windowValid"))) {
                return TrafficBudget.invalid("当前时间不在控制面授权窗口内");
            }
            int maxParallel = asInt(scope.get("maxParallel"), 0);
            double httpRps = asDouble(scope.get("httpRps"), 0.0d);
            if (maxParallel < 1 || maxParallel > 64) {
                return TrafficBudget.invalid("控制面 maxParallel 无效");
            }
            if (!Double.isFinite(httpRps) || httpRps <= 0.0d || httpRps > 200.0d) {
                return TrafficBudget.invalid("控制面 httpRps 无效");
            }
            return new TrafficBudget(true, maxParallel, httpRps, null);
        } catch (Exception e) {
            return TrafficBudget.invalid("无法读取控制面授权窗口/流量预算：" + sanitizeError(e));
        }
    }

    /**
     * History rendering is informational and may be refreshed rapidly by the UI. The full
     * control-plane status walk is comparatively expensive, so cache it briefly for reads.
     * The replay path deliberately bypasses this cache and always revalidates the live window.
     */
    private TrafficBudget loadTrafficBudgetForHistory(Long runId) {
        long now = System.nanoTime();
        CachedTrafficBudget cached = historyTrafficCache.get(runId);
        if (cached != null && cached.expiresAtNanos() > now) return cached.budget();
        TrafficBudget budget = loadTrafficBudget(runId);
        historyTrafficCache.put(runId, new CachedTrafficBudget(budget, now + HISTORY_TRAFFIC_CACHE_NANOS));
        return budget;
    }

    private void enforceHttpRate(Long runId, double httpRps) {
        long intervalNanos = Math.max(1L, (long) Math.ceil(1_000_000_000d / httpRps));
        AtomicLong nextSlot = nextRequestNanosByRun.computeIfAbsent(runId, ignored -> new AtomicLong());
        while (true) {
            long now = System.nanoTime();
            long reservedUntil = nextSlot.get();
            if (reservedUntil > now) {
                long waitMs = Math.max(1L, Duration.ofNanos(reservedUntil - now).toMillis());
                throw new TooManyRequestsException(
                        "控制面 httpRps=" + httpRps + " 限速生效，请约 " + waitMs + " ms 后重试"
                );
            }
            if (nextSlot.compareAndSet(reservedUntil, now + intervalNanos)) return;
        }
    }

    private void releaseConcurrency(AtomicInteger inFlight) {
        // Keep the per-run counter. Removing a zero counter races with a concurrent increment
        // on the same AtomicInteger and can create a second counter (ABA), bypassing maxParallel.
        inFlight.decrementAndGet();
    }

    private URI validateTarget(AssessmentRun run, SecurityFinding finding, String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("重放 URL 不能为空且不能超过 " + MAX_URL_LENGTH + " 字符");
        }
        URI requested = validateBasicUri(raw);
        URI findingTarget = validateBasicUri(finding.getTargetUrl());
        if (!sameOrigin(requested, findingTarget)) {
            throw new IllegalArgumentException("重放目标必须与问题 targetUrl 严格同源（scheme/host/port 均一致）");
        }
        if (!isWithinAuthorizedScope(requested, run.getAuthorizedScope())) {
            throw new IllegalArgumentException("重放目标不在任务 authorizedScope 内");
        }
        return requested;
    }

    private URI validateBasicUri(String raw) {
        try {
            if (raw == null || raw.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7f)) {
                throw new IllegalArgumentException("URL 包含控制字符");
            }
            URI uri = URI.create(raw.trim()).normalize();
            String scheme = upper(uri.getScheme());
            if (!Set.of("HTTP", "HTTPS").contains(scheme) || isBlank(uri.getHost())) {
                throw new IllegalArgumentException("仅允许包含主机名的 http/https URL");
            }
            if (uri.getUserInfo() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("URL 不允许 userinfo 或 fragment");
            }
            if (uri.getPort() == 0 || uri.getPort() > 65_535) {
                throw new IllegalArgumentException("URL 端口无效");
            }
            IDN.toASCII(uri.getHost());
            return uri;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("URL 格式无效");
        }
    }

    private boolean sameOrigin(URI left, URI right) {
        return upper(left.getScheme()).equals(upper(right.getScheme()))
                && normalizedHost(left).equals(normalizedHost(right))
                && effectivePort(left) == effectivePort(right);
    }

    private boolean isWithinAuthorizedScope(URI target, String rawScope) {
        if (isBlank(rawScope)) return false;
        String targetHost = normalizedHost(target);
        String targetPath = normalizedPath(target);

        for (String rawItem : rawScope.split("[\\r\\n,;]+")) {
            String item = rawItem.trim();
            if (item.isBlank()) continue;
            boolean characterPrefix = item.endsWith("*");
            if (characterPrefix) item = item.substring(0, item.length() - 1);
            try {
                if (item.contains("://")) {
                    int schemeEnd = item.indexOf("://") + 3;
                    boolean wildcardHost = item.regionMatches(true, schemeEnd, "*.", 0, 2);
                    URI scopeUri;
                    String wildcardSuffix = null;
                    if (wildcardHost) {
                        String parseable = item.substring(0, schemeEnd)
                                + "wildcard-placeholder." + item.substring(schemeEnd + 2);
                        scopeUri = URI.create(parseable).normalize();
                        wildcardSuffix = normalizedHost(scopeUri).substring("wildcard-placeholder.".length());
                    } else {
                        scopeUri = URI.create(item).normalize();
                    }
                    if (scopeUri.getHost() == null) continue;
                    if (!upper(scopeUri.getScheme()).equals(upper(target.getScheme()))) continue;
                    boolean hostMatches = wildcardHost
                            ? targetHost.endsWith("." + wildcardSuffix)
                            : normalizedHost(scopeUri).equals(targetHost);
                    if (!hostMatches) continue;
                    // A URL scope always binds the effective port, including default 80/443.
                    if (effectivePort(scopeUri) != effectivePort(target)) continue;
                    if (pathMatches(targetPath, normalizedPath(scopeUri), characterPrefix)) return true;
                    continue;
                }

                int slash = item.indexOf('/');
                String authority = slash >= 0 ? item.substring(0, slash) : item;
                String scopePath = slash >= 0 ? item.substring(slash) : "/";
                boolean wildcardHost = authority.startsWith("*.");
                String parseAuthority = wildcardHost ? "wildcard-placeholder." + authority.substring(2) : authority;
                URI pseudo = URI.create(target.getScheme() + "://" + parseAuthority).normalize();
                if (pseudo.getHost() == null) continue;
                boolean hostMatches;
                if (wildcardHost) {
                    String suffix = normalizedHost(pseudo).substring("wildcard-placeholder.".length());
                    hostMatches = targetHost.endsWith("." + suffix);
                } else {
                    hostMatches = normalizedHost(pseudo).equals(targetHost);
                }
                if (!hostMatches) continue;
                if (pseudo.getPort() >= 0 && effectivePort(pseudo) != effectivePort(target)) continue;
                if (pathMatches(targetPath, URI.create(scopePath).normalize().getPath(), characterPrefix)) return true;
            } catch (Exception ignored) {
                // Invalid scope entries never grant access; evaluate the next item.
            }
        }
        return false;
    }

    /**
     * Non-wildcard paths are segment-bounded: /api grants /api and /api/x, never /apix.
     * Only an explicit trailing '*' opts into raw character-prefix matching.
     */
    private boolean pathMatches(String targetPath, String scopePath, boolean characterPrefix) {
        String normalizedScope = isBlank(scopePath) ? "/" : scopePath;
        if (characterPrefix) return targetPath.startsWith(normalizedScope);
        if ("/".equals(normalizedScope)) return true;
        if (targetPath.equals(normalizedScope)) return true;
        if (normalizedScope.endsWith("/")) return targetPath.startsWith(normalizedScope);
        return targetPath.startsWith(normalizedScope + "/");
    }

    private String normalizeMethod(String raw) {
        String method = upper(raw);
        if (!ALLOWED_METHODS.contains(method)) {
            throw new IllegalArgumentException("不允许的 HTTP 方法：" + method);
        }
        return method;
    }

    private boolean hasMethodOverride(Map<String, String> headers, URI target) {
        for (String name : headers.keySet()) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (Set.of("x-http-method-override", "x-method-override", "x-http-method").contains(lower)) {
                return true;
            }
        }
        String query = target == null ? null : target.getRawQuery();
        return query != null && Pattern.compile("(?i)(?:^|[&;])_?method=").matcher(query).find();
    }

    private Map<String, String> validateHeaders(List<PayloadHeaderInput> supplied) {
        if (supplied == null || supplied.isEmpty()) return new LinkedHashMap<>();
        if (supplied.size() > MAX_HEADERS) throw new IllegalArgumentException("请求头超过 " + MAX_HEADERS + " 项");

        Map<String, String> result = new LinkedHashMap<>();
        Set<String> normalizedNames = new LinkedHashSet<>();
        int bytes = 0;
        for (PayloadHeaderInput header : supplied) {
            if (header == null) throw new IllegalArgumentException("请求头项不能为空");
            String name = header.name() == null ? "" : header.name().trim();
            String value = header.value() == null ? "" : header.value().trim();
            if (!HEADER_NAME.matcher(name).matches()) throw new IllegalArgumentException("非法请求头名称：" + name);
            if (value.chars().anyMatch(ch -> (ch < 0x20 && ch != '\t') || ch == 0x7f)) {
                throw new IllegalArgumentException("请求头值不允许 CR/LF 或控制字符：" + name);
            }
            String lowerName = name.toLowerCase(Locale.ROOT);
            if (FORBIDDEN_REQUEST_HEADERS.contains(lowerName) || lowerName.startsWith("proxy-")) {
                throw new IllegalArgumentException("重放器禁止手工设置请求头：" + name);
            }
            if (!normalizedNames.add(lowerName)) {
                throw new IllegalArgumentException("不允许重复请求头名称：" + name);
            }
            bytes += name.getBytes(StandardCharsets.UTF_8).length
                    + value.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_HEADER_BYTES) throw new IllegalArgumentException("请求头总大小超过 64 KiB");
            result.put(name, value);
        }
        return result;
    }

    private Map<String, String> sanitizeRequestHeaders(Map<String, String> headers) {
        Map<String, String> out = new LinkedHashMap<>();
        headers.forEach((name, value) -> out.put(
                name,
                isSensitiveHeader(name) ? "<REDACTED>" : redactBody(sanitizeUrl(value))
        ));
        return out;
    }

    private Map<String, List<String>> sanitizeResponseHeaders(Map<String, List<String>> headers) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String name = entry.getKey();
            List<String> values;
            if (isSensitiveHeader(name)) {
                values = List.of("<REDACTED>");
            } else {
                List<String> bounded = new ArrayList<>();
                for (String value : entry.getValue()) {
                    String clean = bound(redactBody(sanitizeUrl(value)), 8_192);
                    total += name.length() + clean.length();
                    if (total > MAX_HEADER_BYTES) break;
                    bounded.add(clean);
                }
                values = List.copyOf(bounded);
            }
            out.put(name, values);
            if (total > MAX_HEADER_BYTES) break;
        }
        return out;
    }

    private boolean isSensitiveHeader(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return SENSITIVE_HEADERS.contains(lower)
                || lower.contains("token")
                || lower.contains("secret")
                || lower.contains("cookie")
                || lower.contains("password")
                || lower.contains("credential")
                || lower.contains("session")
                || lower.contains("signature")
                || lower.endsWith("-api-key")
                || lower.endsWith("-key");
    }

    private Map<String, Object> findingEntry(
            AssessmentRun run,
            SecurityFinding finding,
            TrafficBudget traffic
    ) {
        URI uri = safeUri(finding.getTargetUrl());
        String responseRaw = sanitizeRawHttp(value(finding.getResponseSnapshot()));
        String requestRaw = buildFindingRequestRaw(finding);
        Matcher status = RESPONSE_STATUS.matcher(responseRaw);
        Matcher type = CONTENT_TYPE.matcher(responseRaw);
        List<String> issues = eligibilityIssues(run, finding, traffic);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "F-" + finding.getId());
        row.put("sourceType", "FINDING_EVIDENCE");
        row.put("runId", run.getId());
        row.put("findingId", finding.getId());
        row.put("findingCode", finding.getFindingCode());
        row.put("title", finding.getTitle());
        row.put("method", upper(defaultString(finding.getHttpMethod(), "GET")));
        row.put("url", sanitizeUrl(finding.getTargetUrl()));
        row.put("host", uri == null ? "" : uri.getHost());
        row.put("path", requestTarget(uri));
        row.put("statusCode", status.find() ? Integer.valueOf(status.group(1)) : null);
        row.put("mediaType", type.find() ? type.group(1).trim() : null);
        row.put("sizeBytes", responseRaw.getBytes(StandardCharsets.UTF_8).length);
        row.put("latencyMs", null);
        row.put("capturedAt", finding.getDetectedAt());
        row.put("requestRaw", requestRaw);
        row.put("responseRaw", responseRaw);
        row.put("requestHeaders", parseHeaderList(requestRaw));
        row.put("requestBody", extractHttpBody(requestRaw));
        row.put("replayable", issues.isEmpty());
        row.put("replayBlockReason", issues.isEmpty() ? null : String.join("；", issues));
        row.put("outcome", finding.getVerificationStatus());
        row.put("truncated", false);
        row.put("evidencePath", finding.getReproductionEvidencePath());
        row.put("evidenceSha256", finding.getReproductionEvidenceSha256());
        return row;
    }

    private Map<String, Object> replayEntry(
            AssessmentRun run,
            PayloadReplayRecord record,
            SecurityFinding finding,
            TrafficBudget traffic
    ) {
        URI uri = safeUri(record.getUrl());
        List<String> issues = finding == null
                ? List.of("原始问题已不存在或不属于当前任务")
                : eligibilityIssues(run, finding, traffic);
        String outcome = record.getResult();
        if (value(record.getErrorMessage()).contains("[EVIDENCE_WRITE_FAILED]")) {
            outcome = outcome + "_EVIDENCE_WRITE_FAILED";
        }

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "R-" + record.getId());
        row.put("sourceType", "LIVE_REPLAY");
        row.put("runId", run.getId());
        row.put("findingId", record.getFindingId());
        row.put("findingCode", record.getFindingCode());
        row.put("title", finding == null ? record.getFindingCode() : finding.getTitle());
        row.put("method", record.getMethod());
        row.put("url", record.getUrl());
        row.put("host", uri == null ? "" : uri.getHost());
        row.put("path", requestTarget(uri));
        row.put("statusCode", record.getResponseStatus());
        row.put("mediaType", record.getResponseContentType());
        row.put("sizeBytes", record.getResponseBytes());
        row.put("latencyMs", record.getLatencyMs());
        row.put("capturedAt", record.getCompletedAt() != null ? record.getCompletedAt() : record.getCreatedAt());
        row.put("requestRaw", buildRequestRaw(record));
        row.put("responseRaw", buildResponseRaw(record));
        row.put("requestHeaders", headerMapToList(readJsonMap(record.getRequestHeadersJson())));
        row.put("requestBody", record.getRequestBody());
        row.put("replayable", issues.isEmpty());
        row.put("replayBlockReason", issues.isEmpty() ? null : String.join("；", issues));
        row.put("outcome", outcome);
        row.put("truncated", record.isResponseTruncated());
        row.put("evidencePath", record.getEvidencePath());
        row.put("evidenceSha256", record.getEvidenceSha256());
        return row;
    }

    private Map<String, Object> toEvidenceView(PayloadReplayRecord record) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", record.getId());
        out.put("runId", record.getRunId());
        out.put("findingId", record.getFindingId());
        out.put("findingCode", record.getFindingCode());
        out.put("actor", record.getActor());
        out.put("method", record.getMethod());
        out.put("url", record.getUrl());
        out.put("requestHeaders", headerMapToList(readJsonMap(record.getRequestHeadersJson())));
        out.put("requestBody", record.getRequestBody());
        out.put("justification", record.getReason());
        out.put("timeoutSeconds", record.getTimeoutSeconds());
        out.put("maxResponseBytes", record.getMaxResponseBytes());
        out.put("authorizationConfirmed", record.isAuthorizationConfirmed());
        out.put("destructiveConfirmed", record.isDestructiveConfirmed());
        out.put("result", record.getResult());
        out.put("statusCode", record.getResponseStatus());
        out.put("mediaType", record.getResponseContentType());
        out.put("sizeBytes", record.getResponseBytes());
        out.put("latencyMs", record.getLatencyMs());
        out.put("responseHeaders", readJson(record.getResponseHeadersJson(), Map.of()));
        out.put("responseBody", record.getResponseBody());
        out.put("responseBodyBase64", record.getResponseBodyBase64());
        out.put("responseBodyEncoding", record.getResponseBodyEncoding());
        out.put("truncated", record.isResponseTruncated());
        out.put("errorMessage", record.getErrorMessage());
        out.put("startedAt", record.getStartedAt());
        out.put("completedAt", record.getCompletedAt());
        out.put("requestRaw", buildRequestRaw(record));
        out.put("responseRaw", buildResponseRaw(record));
        return out;
    }

    private String buildFindingRequestRaw(SecurityFinding finding) {
        String snapshot = sanitizeRawHttp(value(finding.getRequestSnapshot()));
        if (!snapshot.isBlank()) return snapshot;

        String payload = redactBody(sanitizeUrl(value(finding.getVerificationPayload())));
        if (payload.matches("(?is)^[A-Z]+\\s+\\S+\\s+HTTP/\\d(?:\\.\\d)?.*")) {
            return sanitizeRawHttp(payload);
        }
        URI uri = safeUri(finding.getTargetUrl());
        StringBuilder raw = new StringBuilder();
        raw.append(upper(defaultString(finding.getHttpMethod(), "GET")))
                .append(' ').append(requestTarget(uri)).append(" HTTP/1.1\r\n");
        if (uri != null) raw.append("Host: ").append(hostHeader(uri)).append("\r\n");
        if (!payload.isBlank()) raw.append("Content-Type: text/plain; charset=UTF-8\r\n");
        raw.append("\r\n").append(payload);
        return raw.toString();
    }

    private String buildRequestRaw(PayloadReplayRecord record) {
        URI uri = safeUri(record.getUrl());
        StringBuilder raw = new StringBuilder();
        raw.append(record.getMethod()).append(' ').append(requestTarget(uri)).append(" HTTP/1.1\r\n");
        if (uri != null) raw.append("Host: ").append(hostHeader(uri)).append("\r\n");
        Map<String, Object> headers = readJsonMap(record.getRequestHeadersJson());
        headers.forEach((name, value) -> raw.append(name).append(": ").append(value).append("\r\n"));
        raw.append("\r\n");
        if (record.getRequestBody() != null) raw.append(record.getRequestBody());
        return raw.toString();
    }

    private String buildResponseRaw(PayloadReplayRecord record) {
        if (record.getResponseStatus() == null) {
            return record.getErrorMessage() == null ? "" : "NETWORK_ERROR\r\n\r\n" + record.getErrorMessage();
        }
        StringBuilder raw = new StringBuilder("HTTP/1.1 ").append(record.getResponseStatus()).append("\r\n");
        Object parsed = readJson(record.getResponseHeadersJson(), Map.of());
        if (parsed instanceof Map<?, ?> headers) {
            headers.forEach((name, values) -> {
                if (values instanceof Collection<?> collection) {
                    for (Object value : collection) raw.append(name).append(": ").append(value).append("\r\n");
                } else {
                    raw.append(name).append(": ").append(values).append("\r\n");
                }
            });
        }
        raw.append("\r\n");
        if (record.getResponseBody() != null) raw.append(record.getResponseBody());
        if (record.isResponseTruncated()) {
            raw.append("\r\n\r\n<TRUNCATED AT ").append(record.getMaxResponseBytes()).append(" BYTES>");
        }
        return raw.toString();
    }

    private void writeEvidence(AssessmentRun run, SecurityFinding finding, PayloadReplayRecord record) {
        Path temporary = null;
        try {
            if (isBlank(run.getWorkspacePath())) throw new IllegalStateException("任务缺少 workspacePath");
            Path workspace = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
            Files.createDirectories(workspace);
            Path realWorkspace = workspace.toRealPath();
            String safeCode = ("finding-" + finding.getId() + "-"
                    + defaultString(finding.getFindingCode(), "unknown"))
                    .replaceAll("[^A-Za-z0-9._-]", "_");
            Path directory = realWorkspace.resolve("evidence").resolve("payload-replay").resolve(safeCode).normalize();
            if (!directory.startsWith(realWorkspace)) throw new IllegalStateException("Payload 重放证据路径越界");
            Files.createDirectories(directory);
            Path realDirectory = directory.toRealPath();
            if (!realDirectory.startsWith(realWorkspace)) throw new IllegalStateException("Payload 重放证据目录越界");

            Path output = realDirectory.resolve(String.format(Locale.ROOT, "replay-%06d.json", record.getId()));
            temporary = output.resolveSibling(output.getFileName() + ".tmp-" + UUID.randomUUID());
            Map<String, Object> document = new LinkedHashMap<>();
            document.put("schemaVersion", "1.0");
            document.put("capturedAt", Instant.now().toString());
            document.put("authorizationRef", run.getAuthorizationRef());
            document.put("authorizedScope", run.getAuthorizedScope());
            document.put("findingTitle", finding.getTitle());
            document.put("replay", toEvidenceView(record));
            document.put("liveSecretsPersisted", false);

            byte[] bytes = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(document);
            Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            }
            record.setEvidencePath(realWorkspace.relativize(output).toString().replace('\\', '/'));
            record.setEvidenceSha256(sha256(bytes));
        } catch (Exception e) {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (Exception ignored) {}
            }
            throw new IllegalStateException("写入 Payload 重放证据失败：" + e.getMessage(), e);
        }
    }

    private BoundedBody readBounded(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 32 * 1024));
        byte[] buffer = new byte[8 * 1024];
        boolean truncated = false;
        while (true) {
            int read = input.read(buffer);
            if (read < 0) break;
            if (read == 0) continue;
            int remaining = limit - out.size();
            if (remaining <= 0) {
                truncated = true;
                break;
            }
            int write = Math.min(read, remaining);
            out.write(buffer, 0, write);
            if (write < read) {
                truncated = true;
                break;
            }
        }
        return new BoundedBody(out.toByteArray(), truncated);
    }

    private String sanitizeRawHttp(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String normalized = sanitizeUrl(raw).replace("\r\n", "\n").replace('\r', '\n');
        int split = normalized.indexOf("\n\n");
        String head = split >= 0 ? normalized.substring(0, split) : normalized;
        String body = split >= 0 ? normalized.substring(split + 2) : "";
        String[] lines = head.split("\n", -1);
        StringBuilder cleanHead = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon > 0 && isSensitiveHeader(line.substring(0, colon).trim())) {
                line = line.substring(0, colon) + ": <REDACTED>";
            } else {
                line = redactBody(line);
            }
            if (i > 0) cleanHead.append("\r\n");
            cleanHead.append(line);
        }
        if (split < 0) return redactBody(cleanHead.toString());
        return cleanHead + "\r\n\r\n" + redactBody(body);
    }

    private List<Map<String, String>> parseHeaderList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String normalized = raw.replace("\r\n", "\n");
        int split = normalized.indexOf("\n\n");
        String head = split >= 0 ? normalized.substring(0, split) : normalized;
        String[] lines = head.split("\n");
        List<Map<String, String>> headers = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0) continue;
            String name = lines[i].substring(0, colon).trim();
            if (!HEADER_NAME.matcher(name).matches()) continue;
            Map<String, String> header = new LinkedHashMap<>();
            header.put("name", name);
            header.put("value", lines[i].substring(colon + 1).trim());
            headers.add(header);
        }
        return headers;
    }

    private List<Map<String, String>> headerMapToList(Map<String, Object> headers) {
        List<Map<String, String>> out = new ArrayList<>();
        headers.forEach((name, value) -> {
            Map<String, String> header = new LinkedHashMap<>();
            header.put("name", name);
            header.put("value", value == null ? "" : String.valueOf(value));
            out.add(header);
        });
        return out;
    }

    private String extractHttpBody(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String normalized = raw.replace("\r\n", "\n");
        int split = normalized.indexOf("\n\n");
        return split < 0 ? "" : normalized.substring(split + 2);
    }

    private boolean isConfirmedFinding(SecurityFinding finding) {
        return CONFIRMED_FINDING_STATES.contains(upper(finding.getStatus()));
    }

    private boolean hasReplayMaterial(SecurityFinding finding) {
        return !isBlank(finding.getVerificationPayload()) || !isBlank(finding.getRequestSnapshot());
    }

    private boolean isTextual(String contentType) {
        String value = contentType.toLowerCase(Locale.ROOT);
        return value.startsWith("text/") || value.contains("json") || value.contains("xml")
                || value.contains("javascript") || value.contains("html")
                || value.contains("x-www-form-urlencoded");
    }

    private Charset responseCharset(String contentType) {
        Matcher matcher = Pattern.compile("(?i)charset=([A-Za-z0-9._-]+)").matcher(contentType);
        if (matcher.find()) {
            try { return Charset.forName(matcher.group(1)); }
            catch (Exception ignored) {}
        }
        return StandardCharsets.UTF_8;
    }

    private String redactBody(String body) {
        if (body == null || body.isBlank()) return body;
        String redacted = JSON_SECRET.matcher(body).replaceAll("$1<REDACTED>$3");
        redacted = FORM_SECRET.matcher(redacted).replaceAll("$1<REDACTED>");
        redacted = XML_SECRET.matcher(redacted).replaceAll("$1<REDACTED>$4");
        redacted = BEARER_SECRET.matcher(redacted).replaceAll("$1<REDACTED>");
        return BASIC_SECRET.matcher(redacted).replaceAll("$1<REDACTED>");
    }

    private String sanitizeUrl(String url) {
        if (url == null) return null;
        return URL_SECRET.matcher(url).replaceAll("$1REDACTED");
    }

    private String sanitizeError(Throwable error) {
        String message = error == null ? "unknown error"
                : (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        return bound(redactBody(sanitizeUrl(message)), 4_000);
    }

    private String appendWarning(String existing, String warning) {
        String combined = isBlank(existing) ? warning : existing + "\n" + warning;
        return bound(combined, 8_000);
    }

    private String normalizedHost(URI uri) {
        return IDN.toASCII(uri.getHost()).toLowerCase(Locale.ROOT);
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private String normalizedPath(URI uri) {
        String path = uri == null ? null : uri.getPath();
        if (path == null || path.isBlank()) return "/";
        // Canonicalize after percent decoding as well as before it. URI.normalize() alone
        // leaves encoded dot segments such as %2e%2e untouched, which can escape /api.
        String decoded = path.replace('\\', '/');
        for (int i = 0; i < 3 && decoded.matches("(?s).*%[0-9A-Fa-f]{2}.*"); i++) {
            try {
                String next = java.net.URLDecoder.decode(decoded.replace("+", "%2B"), StandardCharsets.UTF_8);
                if (next.equals(decoded)) break;
                decoded = next.replace('\\', '/');
            } catch (IllegalArgumentException invalidEscape) {
                break;
            }
        }
        if (decoded.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7f)) {
            throw new IllegalArgumentException("URL path 解码后包含控制字符");
        }
        try {
            String canonical = new URI(null, null, decoded, null).normalize().getPath();
            return canonical == null || canonical.isBlank() ? "/" : canonical;
        } catch (Exception e) {
            throw new IllegalArgumentException("URL path 无法规范化");
        }
    }

    private URI safeUri(String raw) {
        try { return raw == null ? null : URI.create(raw); }
        catch (Exception e) { return null; }
    }

    private String requestTarget(URI uri) {
        if (uri == null) return "/";
        String path = uri.getRawPath();
        if (path == null || path.isBlank()) path = "/";
        return sanitizeUrl(uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery());
    }

    private String hostHeader(URI uri) {
        if (uri == null) return "";
        String host = uri.getHost();
        if (host != null && host.contains(":") && !host.startsWith("[")) host = "[" + host + "]";
        return uri.getPort() >= 0 ? host + ":" + uri.getPort() : host;
    }

    private Instant entryTime(Map<String, Object> entry) {
        Object value = entry.get("capturedAt");
        if (value instanceof Instant instant) return instant;
        try { return value == null ? null : Instant.parse(String.valueOf(value)); }
        catch (Exception e) { return null; }
    }

    private String requiredBounded(String input, int min, int max, String field) {
        String clean = input == null ? "" : input.replace("\u0000", "").trim();
        if (clean.length() < min) throw new IllegalArgumentException(field + " 至少需要 " + min + " 个字符");
        if (clean.length() > max) throw new IllegalArgumentException(field + " 不能超过 " + max + " 个字符");
        return clean;
    }

    private String bound(String input, int max) {
        if (input == null) return null;
        String clean = input.replace("\u0000", "");
        return clean.length() <= max ? clean : clean.substring(0, max);
    }

    private String upper(String input) {
        return input == null ? "" : input.trim().toUpperCase(Locale.ROOT);
    }

    private boolean isBlank(String input) {
        return input == null || input.isBlank();
    }

    private String value(String input) {
        return input == null ? "" : input;
    }

    private String defaultString(String input, String fallback) {
        return input == null || input.isBlank() ? fallback : input.trim();
    }

    private int asInt(Object input, int fallback) {
        if (input instanceof Number number) return number.intValue();
        try { return input == null ? fallback : Integer.parseInt(String.valueOf(input)); }
        catch (Exception e) { return fallback; }
    }

    private double asDouble(Object input, double fallback) {
        if (input instanceof Number number) return number.doubleValue();
        try { return input == null ? fallback : Double.parseDouble(String.valueOf(input)); }
        catch (Exception e) { return fallback; }
    }

    private boolean asBoolean(Object input) {
        return input instanceof Boolean value ? value : Boolean.parseBoolean(String.valueOf(input));
    }

    private String writeJson(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("序列化 Payload 重放数据失败：" + e.getMessage(), e); }
    }

    private Object readJson(String json, Object fallback) {
        if (json == null || json.isBlank()) return fallback;
        try { return mapper.readValue(json, Object.class); }
        catch (Exception e) { return fallback; }
    }

    private Map<String, Object> readJsonMap(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private record BoundedBody(byte[] bytes, boolean truncated) {}

    private record CachedTrafficBudget(TrafficBudget budget, long expiresAtNanos) {}

    private record TrafficBudget(boolean usable, int maxParallel, double httpRps, String issue) {
        private static TrafficBudget invalid(String issue) {
            return new TrafficBudget(false, 1, 1.0d, issue);
        }

        private static TrafficBudget displayOnly() {
            return new TrafficBudget(true, 1, 1.0d, null);
        }
    }
}
