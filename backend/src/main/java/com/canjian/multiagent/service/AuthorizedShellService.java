package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.AuthorizedShellDispatchRequest;
import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeAuditLog;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AgentNodeAuditLogRepository;
import com.canjian.multiagent.repository.AgentNodeRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Command-by-command interactive shell for explicitly authorized red/purple engagements.
 * Commands are pulled by a run-bound HMAC client node; the management server never runs them locally.
 */
@Service
public class AuthorizedShellService {

    private static final Set<String> MODES = Set.of("AUTHORIZED_RED_TEAM", "PURPLE_TEAM");
    private static final Set<String> SHELLS = Set.of("AUTO", "POWERSHELL", "CMD", "BASH", "SH");
    private static final int MAX_COMMAND_CHARS = 16_384;
    private static final int MAX_STDIN_CHARS = 16_384;

    private final AgentNodeRepository nodeRepo;
    private final AgentNodeTaskRepository taskRepo;
    private final AgentNodeAuditLogRepository auditRepo;
    private final AssessmentRunRepository runRepo;
    private final GatePolicyService gatePolicyService;
    private final ObjectMapper objectMapper;

    public AuthorizedShellService(
            AgentNodeRepository nodeRepo,
            AgentNodeTaskRepository taskRepo,
            AgentNodeAuditLogRepository auditRepo,
            AssessmentRunRepository runRepo,
            GatePolicyService gatePolicyService,
            ObjectMapper objectMapper
    ) {
        this.nodeRepo = nodeRepo;
        this.taskRepo = taskRepo;
        this.auditRepo = auditRepo;
        this.runRepo = runRepo;
        this.gatePolicyService = gatePolicyService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> guide(Long runId) {
        AssessmentRun run = requireMode(runId);
        Map<String, Object> policy = gatePolicyService.getPolicy(runId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", runId);
        out.put("runCode", run.getRunCode());
        out.put("enabled", gatePolicyService.isShellInteractiveEnabled(runId));
        out.put("executionModel", "RUN_BOUND_HMAC_PULL_COMMAND_SHELL");
        out.put("persistentTty", false);
        out.put("arbitraryCommand", true);
        out.put("resultEvidence", List.of("command", "stdinSha256", "stdout", "stderr", "exitCode", "durationMs", "evidenceSha256"));
        out.put("steps", List.of(
                "管理员把一个已注册客户端节点绑定到本授权任务",
                "任务负责人在门禁策略中显式开启 C2 与授权 Shell",
                "逐条提交命令、Shell、工作目录、stdin、超时和操作理由",
                "绑定节点通过 HMAC 出站轮询拉取命令并执行",
                "平台回收 stdout/stderr/退出码，并写入工作区证据及 SHA-256",
                "状态为 COMPLETED/FAILED 且证据哈希存在时才视为该命令已闭环"
        ));
        out.put("shellMaxTimeoutSeconds", policy.getOrDefault("shellMaxTimeoutSeconds", 300));
        out.put("shellMaxOutputBytes", policy.getOrDefault("shellMaxOutputBytes", 131072));
        return out;
    }

    public List<AgentNode> listBoundNodes(Long runId) {
        requireMode(runId);
        return nodeRepo.findByAuthorizedRunIdOrderByUpdatedAtDesc(runId);
    }

    @Transactional
    public AgentNode bindNode(Long runId, String nodeId, Boolean authorizationConfirmed) {
        AssessmentRun run = requireMode(runId);
        if (!Boolean.TRUE.equals(authorizationConfirmed)) {
            throw new IllegalArgumentException("绑定 Shell 节点前必须显式确认该节点属于书面授权范围");
        }
        AgentNode node = requireNode(nodeId);
        if (!"ACTIVE".equals(node.getStatus())) {
            throw new IllegalStateException("仅 ACTIVE 节点可以绑定授权 Shell");
        }
        node.setAuthorizedRunId(runId);
        node.setShellBoundBy(currentUser());
        node.setShellBoundAt(Instant.now());
        node.setAllowedActionsJson(addAuthorizedShell(node.getAllowedActionsJson()));
        node = nodeRepo.save(node);
        audit(node.getNodeId(), "SHELL_NODE_BOUND", "WARN", "management",
                "节点已绑定授权任务 " + run.getRunCode() + " / " + run.getAuthorizationRef());
        return node;
    }

    @Transactional
    public AgentNode unbindNode(Long runId, String nodeId) {
        AgentNode node = requireNode(nodeId);
        if (!runId.equals(node.getAuthorizedRunId())) {
            throw new IllegalArgumentException("节点未绑定到当前任务");
        }
        for (AgentNodeTask task : taskRepo.findByRunIdAndActionTypeOrderByCreatedAtDesc(runId, "AUTHORIZED_SHELL")) {
            if (nodeId.equals(task.getNodeId()) && "PENDING".equals(task.getStatus())) {
                task.setStatus("CANCELLED");
                task.setResultSummary("节点解绑前取消尚未下发的授权 Shell 命令");
                task.setCompletedAt(Instant.now());
                taskRepo.save(task);
            }
        }
        node.setAuthorizedRunId(null);
        node.setShellBoundBy(null);
        node.setShellBoundAt(null);
        node.setAllowedActionsJson(removeAuthorizedShell(node.getAllowedActionsJson()));
        node = nodeRepo.save(node);
        audit(nodeId, "SHELL_NODE_UNBOUND", "WARN", "management", "节点已解除任务绑定，待下发命令已取消");
        return node;
    }

    @Transactional
    public AgentNodeTask dispatch(Long runId, AuthorizedShellDispatchRequest request) {
        AssessmentRun run = requireMode(runId);
        requireShellGate(runId);
        if (request == null || !Boolean.TRUE.equals(request.authorizationConfirmed())) {
            throw new IllegalArgumentException("每条 Shell 命令都必须显式确认授权范围与证据留存");
        }
        AgentNode node = requireNode(request.nodeId());
        if (!"ACTIVE".equals(node.getStatus())) throw new IllegalStateException("客户端节点当前不可执行命令：" + node.getStatus());
        if (!runId.equals(node.getAuthorizedRunId())) throw new IllegalStateException("客户端节点未绑定到当前授权任务");

        String command = requiredText(request.command(), "command", MAX_COMMAND_CHARS);
        String shell = optionalText(request.shell(), "AUTO", 32).toUpperCase(Locale.ROOT);
        if (!SHELLS.contains(shell)) throw new IllegalArgumentException("shell 必须为 AUTO、POWERSHELL、CMD、BASH 或 SH");
        String cwd = optionalText(request.cwd(), "", 1024);
        String stdin = optionalText(request.stdin(), "", MAX_STDIN_CHARS);
        String justification = requiredText(request.justification(), "justification", 1000);

        Map<String, Object> policy = gatePolicyService.getPolicy(runId);
        int maxTimeout = intValue(policy.get("shellMaxTimeoutSeconds"), 300);
        int maxOutput = intValue(policy.get("shellMaxOutputBytes"), 131072);
        int timeout = bounded(request.timeoutSeconds(), Math.min(300, maxTimeout), 1, maxTimeout, "timeoutSeconds");
        int outputLimit = bounded(request.outputLimitBytes(), Math.min(131072, maxOutput), 1024, maxOutput, "outputLimitBytes");
        String commandSha = sha256(command.getBytes(StandardCharsets.UTF_8));
        String stdinSha = sha256(stdin.getBytes(StandardCharsets.UTF_8));

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("authorizationMode", run.getEngagementMode());
        params.put("authorizationConfirmed", true);
        params.put("authorizationRef", run.getAuthorizationRef());
        params.put("authorizedScope", run.getAuthorizedScope());
        params.put("runId", runId);
        params.put("runCode", run.getRunCode());
        params.put("objective", run.getObjectiveTitle());
        params.put("command", command);
        params.put("commandSha256", commandSha);
        params.put("shell", shell);
        params.put("cwd", cwd);
        params.put("stdin", stdin);
        params.put("stdinSha256", stdinSha);
        params.put("timeoutSeconds", timeout);
        params.put("outputLimitBytes", outputLimit);
        params.put("justification", justification);
        params.put("requestedBy", currentUser());
        params.put("requestedAt", Instant.now().toString());

        AgentNodeTask task = new AgentNodeTask();
        task.setTaskId("SHELL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        task.setNodeId(node.getNodeId());
        task.setRunId(runId);
        task.setActionType("AUTHORIZED_SHELL");
        task.setParamsJson(writeJson(params));
        task.setCommandSha256(commandSha);
        task.setStatus("PENDING");
        task = taskRepo.save(task);
        audit(node.getNodeId(), "AUTHORIZED_SHELL_DISPATCHED", "WARN", "management",
                task.getTaskId() + " run=" + run.getRunCode() + " commandSha256=" + commandSha);
        return task;
    }

    public List<AgentNodeTask> listTasks(Long runId) {
        requireMode(runId);
        return taskRepo.findByRunIdAndActionTypeOrderByCreatedAtDesc(runId, "AUTHORIZED_SHELL");
    }

    @Transactional
    public AgentNodeTask cancelPending(Long runId, String taskId) {
        AgentNodeTask task = taskRepo.findByTaskIdAndRunId(taskId, runId)
                .orElseThrow(() -> new IllegalArgumentException("未找到当前任务的 Shell 命令：" + taskId));
        if (!"AUTHORIZED_SHELL".equals(task.getActionType())) throw new IllegalArgumentException("不是授权 Shell 任务");
        if (!"PENDING".equals(task.getStatus())) throw new IllegalStateException("只能取消尚未被节点拉取的 PENDING 命令");
        task.setStatus("CANCELLED");
        task.setResultSummary("操作员在节点拉取前取消命令");
        task.setCompletedAt(Instant.now());
        task = taskRepo.save(task);
        audit(task.getNodeId(), "AUTHORIZED_SHELL_CANCELLED", "WARN", "management", taskId);
        return task;
    }

    public boolean canDispatch(AgentNodeTask task) {
        if (task == null || task.getRunId() == null || !"AUTHORIZED_SHELL".equals(task.getActionType())) return false;
        try {
            AssessmentRun run = requireMode(task.getRunId());
            AgentNode node = requireNode(task.getNodeId());
            return run.getId().equals(node.getAuthorizedRunId())
                    && "ACTIVE".equals(node.getStatus())
                    && gatePolicyService.isC2InteractiveEnabled(run.getId())
                    && gatePolicyService.isShellInteractiveEnabled(run.getId());
        } catch (Exception ignored) {
            return false;
        }
    }

    public void validateAndPersistEvidence(AgentNodeTask task, String resultJson) {
        if (task == null || task.getRunId() == null || !"AUTHORIZED_SHELL".equals(task.getActionType())) return;
        try {
            AssessmentRun run = runRepo.findById(task.getRunId())
                    .orElseThrow(() -> new IllegalArgumentException("Run not found: " + task.getRunId()));
            JsonNode result = objectMapper.readTree(resultJson);
            String returnedHash = result.path("data").path("commandSha256").asText("");
            if (!task.getCommandSha256().equalsIgnoreCase(returnedHash)) {
                throw new IllegalArgumentException("客户端回执 commandSha256 与下发命令不一致");
            }
            Path root = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
            Path dir = root.resolve("evidence/c2-shell").normalize();
            if (!dir.startsWith(root)) throw new IllegalStateException("Shell 证据路径越界");
            Files.createDirectories(dir);
            Path file = dir.resolve(task.getTaskId() + ".json");

            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("schemaVersion", "1.0");
            evidence.put("taskId", task.getTaskId());
            evidence.put("runId", task.getRunId());
            evidence.put("runCode", run.getRunCode());
            evidence.put("authorizationRef", run.getAuthorizationRef());
            evidence.put("authorizedScope", run.getAuthorizedScope());
            evidence.put("nodeId", task.getNodeId());
            evidence.put("commandSha256", task.getCommandSha256());
            evidence.put("request", objectMapper.readValue(task.getParamsJson(), new TypeReference<Map<String, Object>>() {}));
            evidence.put("result", objectMapper.readValue(resultJson, new TypeReference<Map<String, Object>>() {}));
            evidence.put("capturedAt", Instant.now().toString());
            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(evidence);
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, bytes);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception unavailable) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            task.setEvidencePath(root.relativize(file).toString().replace('\\', '/'));
            task.setEvidenceSha256(sha256(bytes));
            audit(task.getNodeId(), "AUTHORIZED_SHELL_EVIDENCE", "INFO", "client",
                    task.getTaskId() + " evidenceSha256=" + task.getEvidenceSha256());
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("保存授权 Shell 证据失败：" + e.getMessage());
        }
    }

    private AssessmentRun requireMode(Long runId) {
        AssessmentRun run = runRepo.findById(runId).orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
        String mode = run.getEngagementMode() == null ? "" : run.getEngagementMode().toUpperCase(Locale.ROOT);
        if (!MODES.contains(mode)) throw new IllegalStateException("授权 Shell 仅适用于 AUTHORIZED_RED_TEAM 或 PURPLE_TEAM 任务");
        if (run.getAuthorizationRef() == null || run.getAuthorizationRef().isBlank()
                || run.getAuthorizedScope() == null || run.getAuthorizedScope().isBlank()) {
            throw new IllegalStateException("任务缺少书面授权编号或授权范围");
        }
        return run;
    }

    private void requireShellGate(Long runId) {
        if (!gatePolicyService.isC2InteractiveEnabled(runId) || !gatePolicyService.isShellInteractiveEnabled(runId)) {
            throw new IllegalStateException("请先在门禁策略中显式开启 C2 与授权 Shell");
        }
    }

    private AgentNode requireNode(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) throw new IllegalArgumentException("nodeId 不能为空");
        return nodeRepo.findByNodeId(nodeId.trim())
                .orElseThrow(() -> new IllegalArgumentException("未找到客户端节点：" + nodeId));
    }

    private String addAuthorizedShell(String raw) {
        List<String> values = jsonStringList(raw);
        if (!values.contains("AUTHORIZED_SHELL")) values.add("AUTHORIZED_SHELL");
        return writeJson(values);
    }

    private String removeAuthorizedShell(String raw) {
        List<String> values = jsonStringList(raw);
        values.removeIf("AUTHORIZED_SHELL"::equals);
        return writeJson(values);
    }

    private List<String> jsonStringList(String raw) {
        try {
            return raw == null || raw.isBlank() ? new ArrayList<>()
                    : new ArrayList<>(objectMapper.readValue(raw, new TypeReference<List<String>>() {}));
        } catch (Exception e) {
            return new ArrayList<>(List.of("HEALTH_CHECK", "TOOL_INVENTORY", "WORKSPACE_SYNC_CHECK", "AUTHORIZED_DIAGNOSTIC"));
        }
    }

    private void audit(String nodeId, String event, String severity, String client, String detail) {
        AgentNodeAuditLog log = new AgentNodeAuditLog();
        log.setNodeId(nodeId.length() > 64 ? nodeId.substring(0, 64) : nodeId);
        log.setEventType(event);
        log.setSeverity(severity);
        log.setClientIp(client);
        log.setDetail(detail.length() > 490 ? detail.substring(0, 490) : detail);
        auditRepo.save(log);
    }

    private String currentUser() {
        return AuthContext.current() == null ? "system" : AuthContext.current().username();
    }

    private String requiredText(String value, String field, int max) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " 不能为空");
        if (value.length() > max) throw new IllegalArgumentException(field + " 超过最大长度 " + max);
        return value;
    }

    private String optionalText(String value, String fallback, int max) {
        if (value == null) return fallback;
        if (value.length() > max) throw new IllegalArgumentException("字段超过最大长度 " + max);
        return value;
    }

    private int bounded(Integer value, int fallback, int min, int max, String field) {
        int actual = value == null ? fallback : value;
        if (actual < min || actual > max) throw new IllegalArgumentException(field + " 必须在 " + min + ".." + max + " 范围内");
        return actual;
    }

    private int intValue(Object value, int fallback) {
        return value instanceof Number n ? n.intValue() : fallback;
    }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("JSON 序列化失败：" + e.getMessage()); }
    }

    private String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(String.format("%02X", b));
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 计算失败", e);
        }
    }
}
