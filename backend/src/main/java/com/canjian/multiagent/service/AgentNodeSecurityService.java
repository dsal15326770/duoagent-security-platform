package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeAuditLog;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.repository.AgentNodeAuditLogRepository;
import com.canjian.multiagent.repository.AgentNodeRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.*;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Zero-Trust Anti-Reverse-Control Security Gateway for Remote Client Agent Nodes.
 * Guarantees that even a 100% compromised client host/VM cannot pivot into, escalate privileges on,
 * tamper with other nodes/tenants, or execute code/commands on the Management Platform.
 */
@Service
public class AgentNodeSecurityService {

    private static final long MAX_CLOCK_SKEW_SECONDS = 60L;
    private static final long NONCE_TTL_SECONDS = 180L;
    private static final int MAX_HEARTBEAT_BYTES = 16 * 1024;
    private static final int MAX_RESULT_BYTES = 384 * 1024;
    private static final int RATE_LIMIT_WINDOW_MS = 10_000;
    private static final int RATE_LIMIT_MAX_REQUESTS = 35;
    private static final int AUTO_QUARANTINE_THRESHOLD = 5;
    private static final long TASK_ENVELOPE_TTL_SECONDS = 300L;

    private static final Set<String> ALLOWED_ACTIONS = Set.of(
            "HEALTH_CHECK", "TOOL_INVENTORY", "WORKSPACE_SYNC_CHECK", "AUTHORIZED_DIAGNOSTIC"
    );
    private static final Pattern NODE_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{3,64}$");
    private static final Pattern NONCE_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{8,80}$");
    private static final Pattern PATH_TRAVERSAL_PATTERN = Pattern.compile("(?i)(\\.\\./|\\.\\.\\\\|/etc/passwd|/etc/shadow|c:\\\\windows|\\\\x00)");

    private final AgentNodeRepository nodeRepo;
    private final AgentNodeTaskRepository taskRepo;
    private final AgentNodeAuditLogRepository auditRepo;
    private final ObjectMapper objectMapper;
    private final AuthorizedShellService authorizedShellService;
    private final SecureRandom secureRandom = new SecureRandom();

    private final Map<String, Long> seenNonces = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> rateWindows = new ConcurrentHashMap<>();

    public AgentNodeSecurityService(
            AgentNodeRepository nodeRepo,
            AgentNodeTaskRepository taskRepo,
            AgentNodeAuditLogRepository auditRepo,
            ObjectMapper objectMapper,
            AuthorizedShellService authorizedShellService
    ) {
        this.nodeRepo = nodeRepo;
        this.taskRepo = taskRepo;
        this.auditRepo = auditRepo;
        this.objectMapper = objectMapper;
        this.authorizedShellService = authorizedShellService;
    }

    // ==================== Admin Management ====================

    public List<AgentNode> listNodes() {
        return nodeRepo.findAllByOrderByUpdatedAtDesc();
    }

    public List<AgentNodeTask> listTasks() {
        return taskRepo.findTop100ByOrderByCreatedAtDesc();
    }

    public List<AgentNodeAuditLog> listAuditLogs() {
        return auditRepo.findTop100ByOrderByCreatedAtDesc();
    }

    @Transactional
    public Map<String, Object> registerNode(String nodeId, String name, String osType) {
        String cleanId = nodeId == null || nodeId.isBlank()
                ? "node-" + UUID.randomUUID().toString().substring(0, 8)
                : nodeId.trim().toLowerCase(Locale.ROOT);
        if (!NODE_ID_PATTERN.matcher(cleanId).matches()) {
            throw new IllegalArgumentException("节点 ID 仅允许 3-64 位字母、数字、点、下划线或连字符");
        }
        if (nodeRepo.findByNodeId(cleanId).isPresent()) {
            throw new IllegalStateException("客户端节点 ID 已存在: " + cleanId);
        }

        String secret = generateNodeSecret();
        AgentNode node = new AgentNode();
        node.setNodeId(cleanId);
        node.setName(name == null || name.isBlank() ? cleanId : name.trim());
        node.setOsType(osType == null || osType.isBlank() ? "LINUX" : osType.trim().toUpperCase(Locale.ROOT));
        node.setStatus("ACTIVE");
        node.setNodeSecret(secret);
        var actor = AuthContext.current();
        if (actor != null) node.setCreatedByUserId(actor.id());
        node = nodeRepo.save(node);

        recordAudit(cleanId, "REGISTERED", "INFO", "admin", "管理员注册零信任受限客户端节点，仅授予单节点作用域 HMAC 凭证");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("node", node);
        out.put("nodeSecret", secret); // Shown ONCE on creation
        return out;
    }

    @Transactional
    public AgentNode setNodeStatus(String nodeId, String newStatus, String reason) {
        AgentNode node = nodeRepo.findByNodeId(nodeId)
                .orElseThrow(() -> new IllegalArgumentException("未找到客户端节点: " + nodeId));
        node.setStatus(newStatus);
        if ("ACTIVE".equals(newStatus)) {
            node.setAnomalyCount(0);
            node.setLastAnomalyReason(null);
        } else {
            node.setLastAnomalyReason(reason);
        }
        node = nodeRepo.save(node);
        String ev = "QUARANTINED".equals(newStatus) ? "ADMIN_QUARANTINED"
                : "REVOKED".equals(newStatus) ? "ADMIN_REVOKED" : "ADMIN_ACTIVATED";
        recordAudit(nodeId, ev, "ACTIVE".equals(newStatus) ? "INFO" : "WARN", "admin",
                reason != null ? reason : "管理员变更节点状态为 " + newStatus);
        return node;
    }

    @Transactional
    public Map<String, Object> rotateNodeSecret(String nodeId) {
        AgentNode node = nodeRepo.findByNodeId(nodeId)
                .orElseThrow(() -> new IllegalArgumentException("未找到客户端节点: " + nodeId));
        String newSecret = generateNodeSecret();
        node.setNodeSecret(newSecret);
        node.setAnomalyCount(0);
        node.setLastAnomalyReason(null);
        if ("QUARANTINED".equals(node.getStatus())) {
            node.setStatus("ACTIVE");
        }
        node = nodeRepo.save(node);
        recordAudit(nodeId, "KEY_ROTATED", "INFO", "admin", "管理员轮换客户端节点 HMAC 密钥（旧密钥立即失效）");
        return Map.of("node", node, "nodeSecret", newSecret);
    }

    @Transactional
    public void deleteNode(String nodeId) {
        AgentNode node = nodeRepo.findByNodeId(nodeId)
                .orElseThrow(() -> new IllegalArgumentException("未找到客户端节点: " + nodeId));
        // Preserve completed command/result history for customer audit and reproduction.
        // Only cancel non-terminal work because a deleted node can no longer submit a valid HMAC result.
        for (AgentNodeTask task : taskRepo.findByNodeIdOrderByCreatedAtDesc(nodeId)) {
            if (Set.of("PENDING", "DISPATCHED").contains(task.getStatus())) {
                task.setStatus("CANCELLED");
                task.setResultSummary("客户端节点删除，未闭环任务已取消；历史结果与证据保留");
                task.setCompletedAt(Instant.now());
                taskRepo.save(task);
            }
        }
        rateWindows.remove(nodeId);
        seenNonces.keySet().removeIf(k -> k.startsWith(nodeId + ":"));
        nodeRepo.delete(node);
        recordAudit(nodeId, "DELETED", "WARN", "admin", "管理员删除客户端节点；已取消未闭环任务并保留历史结果、Shell 输出和证据哈希");
    }

    @Transactional
    public AgentNodeTask dispatchTask(String nodeId, String actionType, Long runId, String paramsJson) {
        AgentNode node = nodeRepo.findByNodeId(nodeId)
                .orElseThrow(() -> new IllegalArgumentException("未找到客户端节点: " + nodeId));
        if (!"ACTIVE".equals(node.getStatus())) {
            throw new IllegalStateException("节点当前处于「" + node.getStatus() + "」状态，禁止派发任务");
        }
        String act = actionType == null ? "HEALTH_CHECK" : actionType.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_ACTIONS.contains(act)) {
            throw new IllegalArgumentException("任务类型不在白名单内（禁止下发任意 Shell 指令）: " + act);
        }
        AgentNodeTask task = new AgentNodeTask();
        task.setTaskId("NTASK-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT));
        task.setNodeId(nodeId);
        task.setRunId(runId);
        task.setActionType(act);
        task.setParamsJson(paramsJson != null && !paramsJson.isBlank() ? paramsJson : "{}");
        task.setStatus("PENDING");
        task = taskRepo.save(task);
        recordAudit(nodeId, "TASK_DISPATCHED", "INFO", "admin", "向节点派发白名单任务 " + task.getTaskId() + " (" + act + ")");
        return task;
    }

    // ==================== Scoped Zero-Trust Client Node Endpoints ====================

    public Map<String, Object> handleHeartbeat(
            String nodeId, String tsHeader, String nonce, String signature,
            String path, String rawBody, String clientIp
    ) {
        AgentNode node = authenticateAndGuard("POST", path, nodeId, tsHeader, nonce, signature, rawBody, MAX_HEARTBEAT_BYTES, clientIp);

        if (rawBody != null && (rawBody.indexOf('\0') >= 0 || PATH_TRAVERSAL_PATTERN.matcher(rawBody).find())) {
            registerSecurityStrike(node, "PAYLOAD_REJECTED", clientIp,
                    "客户端心跳载荷包含疑似路径穿越或受限系统路径特征，已拦截");
            throw new IllegalArgumentException("心跳内容包含非法路径特征，已拦截");
        }

        long startMs = System.currentTimeMillis();
        JsonNode json = parseSafeJson(node, rawBody, clientIp);
        if (json.has("osType")) node.setOsType(sanitizeShort(json.path("osType").asText("LINUX"), 32));
        if (json.has("osVersion")) node.setOsVersion(sanitizeShort(json.path("osVersion").asText(""), 160));
        if (json.has("hostname")) node.setHostname(sanitizeShort(json.path("hostname").asText(""), 120));
        if (json.has("installedTools") && json.path("installedTools").isArray()) {
            node.setInstalledToolsJson(sanitizeJsonArray(json.path("installedTools"), 80));
        }
        node.setLastClientIp(sanitizeShort(clientIp, 64));
        node.setLastHeartbeatAt(Instant.now());
        node.setLastHeartbeatLatencyMs(Math.max(1L, System.currentTimeMillis() - startMs));
        nodeRepo.save(node);

        int pendingCount = taskRepo.findByNodeIdAndStatusOrderByCreatedAtAsc(node.getNodeId(), "PENDING").size();
        return Map.of(
                "ok", true,
                "nodeId", node.getNodeId(),
                "status", node.getStatus(),
                "pendingTasks", pendingCount,
                "serverTime", Instant.now().toString()
        );
    }

    public Map<String, Object> handlePollTasks(
            String nodeId, String tsHeader, String nonce, String signature,
            String path, String rawBody, String clientIp
    ) {
        AgentNode node = authenticateAndGuard("POST", path, nodeId, tsHeader, nonce, signature, rawBody, MAX_HEARTBEAT_BYTES, clientIp);
        node.setLastClientIp(sanitizeShort(clientIp, 64));
        node.setLastHeartbeatAt(Instant.now());
        nodeRepo.save(node);

        List<AgentNodeTask> pending = taskRepo.findByNodeIdAndStatusOrderByCreatedAtAsc(node.getNodeId(), "PENDING");
        List<Map<String, Object>> dispatched = new ArrayList<>();
        for (AgentNodeTask t : pending.stream().limit(5).toList()) {
            if ("AUTHORIZED_SHELL".equals(t.getActionType()) && !authorizedShellService.canDispatch(t)) {
                t.setStatus("REJECTED");
                t.setResultSummary("授权 Shell 门禁已关闭、任务模式失效或节点绑定已改变，命令未下发");
                t.setCompletedAt(Instant.now());
                taskRepo.save(t);
                recordAudit(node.getNodeId(), "AUTHORIZED_SHELL_REJECTED", "WARN", clientIp,
                        t.getTaskId() + " 在节点拉取前被门禁拒绝");
                continue;
            }
            t.setStatus("DISPATCHED");
            t.setDispatchedAt(Instant.now());
            taskRepo.save(t);
            dispatched.add(signTaskEnvelope(node, t));
        }
        return Map.of(
                "ok", true,
                "nodeId", node.getNodeId(),
                "tasks", dispatched
        );
    }

    public Map<String, Object> handleTaskResult(
            String taskId, String nodeId, String tsHeader, String nonce, String signature,
            String path, String rawBody, String clientIp
    ) {
        AgentNode node = authenticateAndGuard("POST", path, nodeId, tsHeader, nonce, signature, rawBody, MAX_RESULT_BYTES, clientIp);

        // Enforce strict task ownership: Node A can NEVER submit results for Node B's task or fabricated taskId!
        AgentNodeTask task = taskRepo.findByTaskId(taskId).orElse(null);
        if (task == null || !Objects.equals(task.getNodeId(), node.getNodeId())) {
            registerSecurityStrike(node, "SCOPE_VIOLATION", clientIp,
                    "客户端尝试提交非本节点任务结果（跨节点越权/伪造 taskId=" + sanitizeShort(taskId, 64) + "）");
            throw new ForbiddenException("越权拒绝：该任务不属于当前客户端节点");
        }
        if (!"DISPATCHED".equals(task.getStatus())) {
            registerSecurityStrike(node, "SCOPE_VIOLATION", clientIp,
                    "客户端尝试重复覆写已终态任务 " + taskId + "（当前状态=" + task.getStatus() + "）");
            throw new IllegalStateException("任务不处于已派发状态，拒绝覆写");
        }

        // Anti-tampering content inspection: reject path traversal & null bytes in untrusted client payload
        if (rawBody.indexOf('\0') >= 0 || (!"AUTHORIZED_SHELL".equals(task.getActionType()) && PATH_TRAVERSAL_PATTERN.matcher(rawBody).find())) {
            registerSecurityStrike(node, "PAYLOAD_REJECTED", clientIp,
                    "客户端回报载荷包含疑似路径穿越或危险系统路径特征，已拦截丢弃");
            throw new IllegalArgumentException("回报内容包含非法路径穿越或受限系统路径特征，已拦截");
        }

        JsonNode json = parseSafeJson(node, rawBody, clientIp);
        boolean success = json.path("success").asBoolean(true);
        String summary = sanitizeShort(json.path("summary").asText(success ? "执行完成" : "执行失败"), 450);
        long dur = Math.max(0L, Math.min(3_600_000L, json.path("durationMs").asLong(0L)));

        // Store strictly as inert JSON string — NEVER executed by the management server or rendered as raw HTML.
        if ("AUTHORIZED_SHELL".equals(task.getActionType())) {
            authorizedShellService.validateAndPersistEvidence(task, rawBody);
        }
        task.setStatus(success ? "COMPLETED" : "FAILED");
        task.setResultSummary(summary);
        task.setResultJson(rawBody);
        task.setDurationMs(dur);
        task.setCompletedAt(Instant.now());
        taskRepo.save(task);

        if ("TOOL_INVENTORY".equals(task.getActionType()) && json.path("data").path("availableTools").isArray()) {
            node.setInstalledToolsJson(sanitizeJsonArray(json.path("data").path("availableTools"), 80));
        }
        node.setTotalTasksExecuted(node.getTotalTasksExecuted() + 1);
        node.setLastHeartbeatAt(Instant.now());
        node.setLastClientIp(sanitizeShort(clientIp, 64));
        nodeRepo.save(node);

        recordAudit(node.getNodeId(), "RESULT_ACCEPTED", "INFO", clientIp,
                "已安全接收任务 " + taskId + " 结果（" + task.getStatus() + "，" + dur + "ms）");
        return Map.of("ok", true, "taskId", taskId, "status", task.getStatus());
    }

    // ==================== Core Zero-Trust HMAC Verification ====================

    private AgentNode authenticateAndGuard(
            String method, String path, String nodeId, String tsHeader, String nonce,
            String signature, String rawBody, int maxBytes, String clientIp
    ) {
        if (nodeId == null || !NODE_ID_PATTERN.matcher(nodeId.trim()).matches()) {
            throw new UnauthorizedException("Missing or invalid X-Node-Id header");
        }
        String cleanId = nodeId.trim();

        int byteLen = rawBody == null ? 0 : rawBody.getBytes(StandardCharsets.UTF_8).length;
        if (byteLen > maxBytes) {
            // Do not persist audit rows for unauthenticated oversized traffic: that would be a write-DoS primitive.
            throw new PayloadTooLargeException("Client payload exceeds the security limit of " + maxBytes + " bytes");
        }

        // Look up the node before allocating any per-node rate/replay state. Arbitrary guessed IDs cannot grow maps.
        AgentNode node = nodeRepo.findByNodeId(cleanId)
                .orElseThrow(() -> new UnauthorizedException("Unregistered client node"));

        if (tsHeader == null || nonce == null || signature == null
                || !NONCE_PATTERN.matcher(nonce.trim()).matches()) {
            // Authentication failures never mutate node state or trigger quarantine.
            throw new UnauthorizedException("Missing or invalid node HMAC headers");
        }

        long ts;
        try {
            ts = Long.parseLong(tsHeader.trim());
        } catch (NumberFormatException e) {
            throw new UnauthorizedException("Invalid node timestamp");
        }

        try {
            String bodyHash = sha256Hex(rawBody == null ? "" : rawBody);
            String canonical = method.toUpperCase(Locale.ROOT) + "\n" + path + "\n" + ts + "\n"
                    + nonce.trim() + "\n" + bodyHash;
            byte[] expected = hmacSha256(node.getNodeSecret(), canonical);
            byte[] provided = hexToBytes(signature.trim());
            if (provided == null || !MessageDigest.isEqual(expected, provided)) {
                throw new UnauthorizedException("Client HMAC-SHA256 signature verification failed");
            }
        } catch (UnauthorizedException ex) {
            throw ex;
        } catch (Exception e) {
            throw new UnauthorizedException("Node signature verification failed");
        }

        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > MAX_CLOCK_SKEW_SECONDS) {
            // A captured, correctly signed request can be replayed by a network attacker. Reject it without
            // changing the node's anomaly/quarantine state.
            throw new UnauthorizedException("Node timestamp is stale or outside the allowed clock-skew window");
        }
        if ("QUARANTINED".equals(node.getStatus()) || "REVOKED".equals(node.getStatus())) {
            throw new ForbiddenException("Client node is quarantined or revoked");
        }

        String nonceKey = cleanId + ":" + nonce.trim();
        pruneExpiredNonces(now);
        if (seenNonces.putIfAbsent(nonceKey, now + NONCE_TTL_SECONDS) != null) {
            throw new UnauthorizedException("Replay nonce was already used");
        }

        // Rate state is allocated only after successful authentication and freshness/replay validation.
        enforceRateLimit(cleanId, clientIp);
        return node;
    }

    private Map<String, Object> signTaskEnvelope(AgentNode node, AgentNodeTask task) {
        try {
            long issuedAtEpoch = Instant.now().getEpochSecond();
            long expiresAtEpoch = issuedAtEpoch + TASK_ENVELOPE_TTL_SECONDS;
            byte[] nonceBytes = new byte[16];
            secureRandom.nextBytes(nonceBytes);
            String envelopeNonce = bytesToHex(nonceBytes);
            String paramsJson = task.getParamsJson() == null ? "{}" : task.getParamsJson();
            String canonical = node.getNodeId() + "\n"
                    + task.getTaskId() + "\n"
                    + task.getActionType() + "\n"
                    + issuedAtEpoch + "\n"
                    + expiresAtEpoch + "\n"
                    + envelopeNonce + "\n"
                    + sha256Hex(paramsJson);
            String taskSignature = bytesToHex(hmacSha256(node.getNodeSecret(), canonical));

            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("nodeId", node.getNodeId());
            envelope.put("taskId", task.getTaskId());
            envelope.put("actionType", task.getActionType());
            envelope.put("paramsJson", paramsJson);
            envelope.put("issuedAtEpoch", issuedAtEpoch);
            envelope.put("expiresAtEpoch", expiresAtEpoch);
            envelope.put("envelopeNonce", envelopeNonce);
            envelope.put("taskSignature", taskSignature);
            return envelope;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign client task envelope", e);
        }
    }

    private void enforceRateLimit(String nodeId, String clientIp) {
        long nowMs = System.currentTimeMillis();
        if (rateWindows.size() > 1000) {
            rateWindows.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    return e.getValue().isEmpty() || nowMs - e.getValue().peekLast() > RATE_LIMIT_WINDOW_MS * 3L;
                }
            });
        }
        Deque<Long> q = rateWindows.computeIfAbsent(nodeId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && nowMs - q.peekFirst() > RATE_LIMIT_WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= RATE_LIMIT_MAX_REQUESTS) {
                recordAudit(nodeId, "RATE_LIMITED", "WARN", clientIp,
                        "触发客户端滑动窗口限流（10s 内超过 " + RATE_LIMIT_MAX_REQUESTS + " 次请求）");
                throw new TooManyRequestsException("客户端请求频率过高，已触发滑动窗口限流");
            }
            q.addLast(nowMs);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected void registerSecurityStrike(AgentNode node, String eventType, String clientIp, String reason) {
        int next = node.getAnomalyCount() + 1;
        node.setAnomalyCount(next);
        node.setLastAnomalyReason(sanitizeShort(reason, 290));
        if (next >= AUTO_QUARANTINE_THRESHOLD) {
            node.setStatus("QUARANTINED");
            nodeRepo.save(node);
            recordAudit(node.getNodeId(), "AUTO_QUARANTINED", "CRITICAL", clientIp,
                    "累计 " + next + " 次安全违规，已触发自动安全隔离熔断：" + reason);
        } else {
            nodeRepo.save(node);
            recordAudit(node.getNodeId(), eventType, "WARN", clientIp,
                    "[违规计数 " + next + "/" + AUTO_QUARANTINE_THRESHOLD + "] " + reason);
        }
    }

    private void recordAudit(String nodeId, String eventType, String severity, String clientIp, String detail) {
        AgentNodeAuditLog log = new AgentNodeAuditLog();
        log.setNodeId(sanitizeShort(nodeId, 64));
        log.setEventType(eventType);
        log.setSeverity(severity);
        log.setClientIp(sanitizeShort(clientIp, 64));
        log.setDetail(sanitizeShort(detail, 490));
        auditRepo.save(log);
    }

    private JsonNode parseSafeJson(AgentNode node, String rawBody, String clientIp) {
        try {
            if (rawBody == null || rawBody.isBlank()) return objectMapper.createObjectNode();
            JsonNode tree = objectMapper.readTree(rawBody);
            if (!tree.isObject()) {
                registerSecurityStrike(node, "PAYLOAD_REJECTED", clientIp, "客户端请求体不是合法 JSON 对象");
                throw new IllegalArgumentException("请求体必须为 JSON 对象");
            }
            return tree;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception e) {
            registerSecurityStrike(node, "PAYLOAD_REJECTED", clientIp, "客户端提交畸形 JSON 数据");
            throw new IllegalArgumentException("畸形 JSON 请求体");
        }
    }

    private String sanitizeJsonArray(JsonNode arr, int maxItems) {
        List<String> items = new ArrayList<>();
        int count = 0;
        for (JsonNode n : arr) {
            if (count++ >= maxItems) break;
            String v = sanitizeShort(n.asText(""), 48);
            if (!v.isBlank()) items.add(v);
        }
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception e) {
            return "[]";
        }
    }

    private String sanitizeShort(String s, int maxLen) {
        if (s == null) return "";
        String cleaned = s.replaceAll("[\\p{Cntrl}&&[^\n\t]]", "")
                .replace("<", "")
                .replace(">", "")
                .trim();
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }

    private String generateNodeSecret() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private void pruneExpiredNonces(long nowEpoch) {
        if (seenNonces.size() > 2000) {
            seenNonces.entrySet().removeIf(e -> e.getValue() < nowEpoch);
        }
    }

    private static String sha256Hex(String data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] dig = md.digest(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(64);
        for (byte b : dig) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static byte[] hmacSha256(String secret, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hexToBytes(String hex) {
        if (hex == null || hex.length() != 64) return null;
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format("%02x", b));
        return out.toString();
    }
}
