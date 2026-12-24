package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.model.VerifierExecution;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.AgentNodeTaskRepository;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.SecurityFindingRepository;
import com.canjian.multiagent.repository.VerifierExecutionRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.channels.SeekableByteChannel;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-run, operator-editable delivery policy with non-bypassable authorization/evidence guards. */
@Service
public class GatePolicyService {

    private static final Set<String> STRATEGIES = Set.of("STRICT", "BALANCED", "CUSTOM");
    private static final Set<String> SAFE_C2_COMMANDS = Set.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT");
    private static final Set<String> C2_MODES = Set.of("AUTHORIZED_RED_TEAM", "PURPLE_TEAM");
    private static final long MAX_REPRODUCTION_EVIDENCE_BYTES = 16L * 1024 * 1024;

    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final AgentTaskExecutionRepository agentTaskRepo;
    private final AgentNodeTaskRepository agentNodeTaskRepo;
    private final VerifierExecutionRepository verifierRepo;
    private final ObjectMapper objectMapper;

    public GatePolicyService(
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            AgentTaskExecutionRepository agentTaskRepo,
            AgentNodeTaskRepository agentNodeTaskRepo,
            VerifierExecutionRepository verifierRepo,
            ObjectMapper objectMapper
    ) {
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.agentTaskRepo = agentTaskRepo;
        this.agentNodeTaskRepo = agentNodeTaskRepo;
        this.verifierRepo = verifierRepo;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getPolicy(Long runId) {
        AssessmentRun run = getRun(runId);
        Path file = policyPath(run);
        if (Files.isRegularFile(file)) {
            try {
                Map<String, Object> policy = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                policy.put("sha256", sha256Hex(Files.readAllBytes(file)));
                policy.put("path", workspace(run).relativize(file).toString().replace('\\', '/'));
                return policy;
            } catch (Exception e) {
                throw new IllegalStateException("读取门禁策略失败：" + e.getMessage());
            }
        }
        Map<String, Object> created = defaultPolicy(run);
        return persist(run, created, "INITIALIZE");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> updatePolicy(Long runId, Map<String, Object> request) {
        AssessmentRun run = getRun(runId);
        Map<String, Object> current = new LinkedHashMap<>(getPolicy(runId));
        current.remove("sha256");
        current.remove("path");

        String strategy = str(request.get("strategy"), str(current.get("strategy"), "STRICT")).toUpperCase();
        if (!STRATEGIES.contains(strategy)) {
            throw new IllegalArgumentException("strategy 必须为 STRICT、BALANCED 或 CUSTOM");
        }

        Map<String, Object> rules = new LinkedHashMap<>((Map<String, Object>) current.getOrDefault("rules", Map.of()));
        if (request.get("rules") instanceof Map<?, ?> supplied) {
            copyBooleanRule(supplied, rules, "independentQaRequired");
            copyBooleanRule(supplied, rules, "deliveryVerifierRequired");
            copyBooleanRule(supplied, rules, "completedAgentEvidenceRequired");
            copyBooleanRule(supplied, rules, "c2InteractiveEnabled");
            copyBooleanRule(supplied, rules, "shellInteractiveEnabled");
            for (String protectedRule : List.of(
                    "authorizationScopeRequired", "reproductionPacketRequired",
                    "noRunningAgentsRequired", "objectiveAchievementRequiresPass", "c2ApprovalRequired",
                    "shellAuthorizationRequired")) {
                if (supplied.containsKey(protectedRule) && !bool(supplied.get(protectedRule), true)) {
                    throw new IllegalArgumentException(protectedRule + " 是不可绕过门禁，不能关闭");
                }
            }
        }
        if ("STRICT".equals(strategy)) {
            rules.put("independentQaRequired", true);
            rules.put("deliveryVerifierRequired", true);
            rules.put("completedAgentEvidenceRequired", true);
        } else if ("BALANCED".equals(strategy)) {
            rules.put("independentQaRequired", true);
            rules.put("deliveryVerifierRequired", false);
            rules.put("completedAgentEvidenceRequired", true);
        }
        rules.put("authorizationScopeRequired", true);
        rules.put("reproductionPacketRequired", true);
        rules.put("noRunningAgentsRequired", true);
        rules.put("objectiveAchievementRequiresPass", true);
        rules.put("c2ApprovalRequired", true);
        rules.put("shellAuthorizationRequired", true);

        boolean c2Enabled = bool(rules.get("c2InteractiveEnabled"), false);
        if (c2Enabled && !C2_MODES.contains(run.getEngagementMode().toUpperCase())) {
            throw new IllegalArgumentException("C2 交互只允许在 AUTHORIZED_RED_TEAM 或 PURPLE_TEAM 任务中启用");
        }
        boolean shellEnabled = bool(rules.get("shellInteractiveEnabled"), false);
        if (shellEnabled && !c2Enabled) {
            throw new IllegalArgumentException("开放授权 Shell 前必须先启用 c2InteractiveEnabled");
        }
        if (shellEnabled && !C2_MODES.contains(run.getEngagementMode().toUpperCase())) {
            throw new IllegalArgumentException("授权 Shell 只允许在 AUTHORIZED_RED_TEAM 或 PURPLE_TEAM 任务中启用");
        }

        List<String> commands = new ArrayList<>();
        Object requestedCommands = request.get("allowedC2Commands");
        if (requestedCommands instanceof List<?> list) {
            for (Object item : list) {
                String command = str(item, "").toUpperCase();
                if (!SAFE_C2_COMMANDS.contains(command)) {
                    throw new IllegalArgumentException("C2 命令不在固定安全白名单中：" + command);
                }
                if (!commands.contains(command)) commands.add(command);
            }
        } else if (current.get("allowedC2Commands") instanceof List<?> list) {
            for (Object item : list) commands.add(str(item, "").toUpperCase());
        }
        if (commands.isEmpty()) commands.addAll(List.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT"));

        int callbackLimit = boundedInt(request.get("c2CallbackLimit"), intValue(current.get("c2CallbackLimit"), 10), 1, 50, "c2CallbackLimit");
        int byteLimit = boundedInt(request.get("c2ByteLimit"), intValue(current.get("c2ByteLimit"), 1048576), 1024, 5 * 1024 * 1024, "c2ByteLimit");
        int shellTimeout = boundedInt(request.get("shellMaxTimeoutSeconds"), intValue(current.get("shellMaxTimeoutSeconds"), 300), 1, 1800, "shellMaxTimeoutSeconds");
        int shellOutput = boundedInt(request.get("shellMaxOutputBytes"), intValue(current.get("shellMaxOutputBytes"), 131072), 1024, 262144, "shellMaxOutputBytes");

        current.put("strategy", strategy);
        current.put("rules", rules);
        current.put("allowedC2Commands", commands);
        current.put("c2CallbackLimit", callbackLimit);
        current.put("c2ByteLimit", byteLimit);
        current.put("shellMaxTimeoutSeconds", shellTimeout);
        current.put("shellMaxOutputBytes", shellOutput);
        current.put("updatedAt", Instant.now().toString());
        current.put("updatedBy", currentUser());
        current.put("engagementMode", run.getEngagementMode());
        current.put("protectedRules", List.of(
                "authorizationScopeRequired", "reproductionPacketRequired", "noRunningAgentsRequired",
                "objectiveAchievementRequiresPass", "c2ApprovalRequired", "shellAuthorizationRequired"));
        return persist(run, current, "UPDATE");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> evaluate(Long runId) {
        AssessmentRun run = getRun(runId);
        Map<String, Object> policy = getPolicy(runId);
        Map<String, Object> rules = (Map<String, Object>) policy.getOrDefault("rules", Map.of());
        List<Map<String, Object>> gates = new ArrayList<>();

        boolean authPass = notBlank(run.getAuthorizationRef()) && notBlank(run.getAuthorizedScope())
                && scopeContainsTarget(run.getAuthorizedScope(), run.getTargetHost());
        gates.add(gate("AUTHORIZATION_SCOPE", true, authPass, true,
                authPass ? "授权编号、范围和主目标已绑定" : "缺少授权编号/范围，或主目标不在授权范围内"));

        List<SecurityFinding> findings = findingRepo.findByRunIdOrderByDetectedAtDesc(runId);
        List<String> incomplete = findings.stream()
                .filter(f -> !"COMPLETE".equalsIgnoreCase(f.getReproductionQualityStatus())
                        || f.getReproductionQualityScore() == null || f.getReproductionQualityScore() < 90
                        || !hasValidReproductionEvidence(run, f))
                .map(SecurityFinding::getFindingCode).toList();
        boolean reproductionPass = incomplete.isEmpty();
        gates.add(gate("REPRODUCTION_PACKET", true, reproductionPass, true,
                reproductionPass ? "全部 " + findings.size() + " 个问题均有完整复现包且 SHA-256 与磁盘工件一致"
                        : "复现材料不完整、越界或哈希不匹配：" + incomplete));

        List<AgentTaskExecution> tasks = agentTaskRepo.findByRunIdOrderByAgentIdAsc(runId);
        List<Integer> nonTerminal = tasks.stream()
                .filter(t -> t.isActivated() && !t.isSafetyLocked())
                .filter(t -> !Set.of("COMPLETED", "SKIPPED").contains(t.getStatus()))
                .map(AgentTaskExecution::getAgentId).toList();
        gates.add(gate("NO_RUNNING_OR_PENDING_AGENTS", true, nonTerminal.isEmpty(), true,
                nonTerminal.isEmpty() ? "已激活的非锁定 Agent 均已进入终态" : "仍有未完成 Agent：" + nonTerminal));

        boolean evidenceRequired = bool(rules.get("completedAgentEvidenceRequired"), true);
        List<Integer> missingEvidence = tasks.stream()
                .filter(t -> "COMPLETED".equals(t.getStatus()))
                .filter(t -> !hasRealArtifact(run, t))
                .map(AgentTaskExecution::getAgentId).toList();
        gates.add(gate("COMPLETED_AGENT_EVIDENCE", evidenceRequired, !evidenceRequired || missingEvidence.isEmpty(), false,
                !evidenceRequired ? "策略已开放：不作为阻断门禁" : (missingEvidence.isEmpty() ? "已完成 Agent 均有非占位产物" : "缺少真实产物：" + missingEvidence)));

        boolean qaRequired = bool(rules.get("independentQaRequired"), true);
        List<String> qaPending = findings.stream().filter(f -> !FindingQaPolicy.isIndependentlyApproved(f))
                .map(SecurityFinding::getFindingCode).toList();
        gates.add(gate("INDEPENDENT_QA", qaRequired, !qaRequired || qaPending.isEmpty(), false,
                !qaRequired ? "策略已开放：不作为阻断门禁" : (qaPending.isEmpty() ? "全部问题已通过独立 QA" : "待 QA：" + qaPending)));

        boolean deliveryRequired = bool(rules.get("deliveryVerifierRequired"), true);
        VerifierExecution latestDelivery = verifierRepo.findByRunIdOrderByExecutedAtDesc(runId).stream()
                .filter(v -> Set.of("delivery", "pre-report", "delivery-parity").contains(v.getStage()))
                .findFirst().orElse(null);
        boolean deliveryPass = latestDelivery != null && latestDelivery.isOverallPass();
        gates.add(gate("DELIVERY_VERIFIER", deliveryRequired, !deliveryRequired || deliveryPass, false,
                !deliveryRequired ? "策略已开放：不作为阻断门禁"
                        : (deliveryPass ? "最近一次交付门禁通过：" + latestDelivery.getExecutedAt() : "尚无通过的 delivery/pre-report 校验")));

        boolean shellEnabled = bool(rules.get("shellInteractiveEnabled"), false);
        List<AgentNodeTask> shellTasks = agentNodeTaskRepo.findByRunIdAndActionTypeOrderByCreatedAtDesc(runId, "AUTHORIZED_SHELL");
        List<String> shellPending = shellTasks.stream()
                .filter(t -> !Set.of("COMPLETED", "FAILED", "REJECTED", "CANCELLED").contains(t.getStatus()))
                .map(AgentNodeTask::getTaskId).toList();
        List<String> shellMissingEvidence = shellTasks.stream()
                .filter(t -> Set.of("COMPLETED", "FAILED").contains(t.getStatus()))
                .filter(t -> !notBlank(t.getEvidencePath()) || !notBlank(t.getEvidenceSha256()))
                .map(AgentNodeTask::getTaskId).toList();
        boolean shellPass = shellPending.isEmpty() && shellMissingEvidence.isEmpty();
        gates.add(gate("AUTHORIZED_SHELL_EVIDENCE", shellEnabled, !shellEnabled || shellPass, true,
                !shellEnabled ? "授权 Shell 未开放"
                        : (shellPass ? "全部授权 Shell 命令均已终止并留存命令、输出、退出码和 SHA-256 证据"
                        : "Shell 任务未闭环：pending=" + shellPending + ", missingEvidence=" + shellMissingEvidence)));

        boolean overall = gates.stream().filter(g -> bool(g.get("required"), true)).allMatch(g -> bool(g.get("pass"), false));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("runId", runId);
        result.put("runCode", run.getRunCode());
        result.put("strategy", policy.get("strategy"));
        result.put("evaluatedAt", Instant.now().toString());
        result.put("overallPass", overall);
        result.put("gates", gates);
        result.put("blockingGateIds", gates.stream().filter(g -> bool(g.get("required"), true) && !bool(g.get("pass"), false)).map(g -> g.get("id")).toList());
        return result;
    }

    public void assertObjectiveAchievement(Long runId) {
        Map<String, Object> result = evaluate(runId);
        if (!bool(result.get("overallPass"), false)) {
            throw new IllegalStateException("目标尚未满足最终门禁，不能标记 ACHIEVED。阻断项：" + result.get("blockingGateIds"));
        }
    }

    @SuppressWarnings("unchecked")
    public boolean isC2InteractiveEnabled(Long runId) {
        Map<String, Object> policy = getPolicy(runId);
        Map<String, Object> rules = (Map<String, Object>) policy.getOrDefault("rules", Map.of());
        return bool(rules.get("c2InteractiveEnabled"), false);
    }

    @SuppressWarnings("unchecked")
    public boolean isShellInteractiveEnabled(Long runId) {
        Map<String, Object> policy = getPolicy(runId);
        Map<String, Object> rules = (Map<String, Object>) policy.getOrDefault("rules", Map.of());
        return bool(rules.get("shellInteractiveEnabled"), false);
    }

    private Map<String, Object> defaultPolicy(AssessmentRun run) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("authorizationScopeRequired", true);
        rules.put("reproductionPacketRequired", true);
        rules.put("noRunningAgentsRequired", true);
        rules.put("objectiveAchievementRequiresPass", true);
        rules.put("completedAgentEvidenceRequired", true);
        rules.put("independentQaRequired", true);
        rules.put("deliveryVerifierRequired", true);
        rules.put("c2InteractiveEnabled", false);
        rules.put("c2ApprovalRequired", true);
        rules.put("shellInteractiveEnabled", false);
        rules.put("shellAuthorizationRequired", true);

        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("schemaVersion", "1.0");
        policy.put("runId", run.getId());
        policy.put("runCode", run.getRunCode());
        policy.put("engagementMode", run.getEngagementMode());
        policy.put("strategy", "STRICT");
        policy.put("rules", rules);
        policy.put("allowedC2Commands", List.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT"));
        policy.put("c2CallbackLimit", 10);
        policy.put("c2ByteLimit", 1048576);
        policy.put("shellMaxTimeoutSeconds", 300);
        policy.put("shellMaxOutputBytes", 131072);
        policy.put("protectedRules", List.of(
                "authorizationScopeRequired", "reproductionPacketRequired", "noRunningAgentsRequired",
                "objectiveAchievementRequiresPass", "c2ApprovalRequired", "shellAuthorizationRequired"));
        policy.put("updatedAt", Instant.now().toString());
        policy.put("updatedBy", currentUser());
        return policy;
    }

    private Map<String, Object> persist(AssessmentRun run, Map<String, Object> policy, String action) {
        try {
            Path file = policyPath(run);
            Files.createDirectories(file.getParent());
            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(policy);
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, bytes);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicMoveUnavailable) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            String sha = sha256Hex(bytes);
            Map<String, Object> audit = new LinkedHashMap<>();
            audit.put("ts", Instant.now().toString());
            audit.put("action", action);
            audit.put("actor", currentUser());
            audit.put("strategy", policy.get("strategy"));
            audit.put("sha256", sha);
            Files.writeString(file.resolveSibling("gate-policy-audit.jsonl"), objectMapper.writeValueAsString(audit) + "\n",
                    StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            Map<String, Object> response = new LinkedHashMap<>(policy);
            response.put("sha256", sha);
            response.put("path", workspace(run).relativize(file).toString().replace('\\', '/'));
            return response;
        } catch (Exception e) {
            throw new IllegalStateException("保存门禁策略失败：" + e.getMessage());
        }
    }

    /**
     * Prevent an objective-driven workflow from treating a status toggle as real Agent work.
     * The task may only cross the COMPLETE boundary after its declared output contains a
     * non-placeholder artifact inside the run workspace.
     */
    public void assertAgentCompletionEvidence(AssessmentRun run, AgentTaskExecution task) {
        if (!hasAgentCompletionEvidence(run, task)) {
            throw new IllegalStateException("Agent #" + task.getAgentId()
                    + " 尚未提交真实产物，不能标记完成或自动推进下一阶段。请先写入工作区产物："
                    + (notBlank(task.getOutputFile()) ? task.getOutputFile() : "<未声明 outputFile>"));
        }
    }

    public boolean hasAgentCompletionEvidence(AssessmentRun run, AgentTaskExecution task) {
        return hasRealArtifact(run, task);
    }

    private boolean hasRealArtifact(AssessmentRun run, AgentTaskExecution task) {
        if (!notBlank(task.getOutputFile()) || !notBlank(run.getWorkspacePath())) return false;
        Path root = workspace(run);
        for (String candidate : task.getOutputFile().split("\\|")) {
            Path file = root.resolve(candidate.trim()).normalize();
            if (!file.startsWith(root) || Files.isSymbolicLink(file) || !Files.isRegularFile(file)) continue;
            if (hasNonPlaceholderArtifactHead(root, file)) return true;
        }
        return false;
    }

    private boolean hasNonPlaceholderArtifactHead(Path root, Path file) {
        try {
            Path realRoot = root.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realRoot)) return false;
            ByteBuffer buffer = ByteBuffer.allocate(4096);
            try (SeekableByteChannel channel = Files.newByteChannel(
                    realFile, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                if (channel.size() < 80) return false;
                while (buffer.hasRemaining() && channel.read(buffer) > 0) {
                    // Only the bounded header is needed for placeholder detection.
                }
            }
            String head = new String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8);
            return !head.contains("artifact_state: PLACEHOLDER")
                    && !head.contains("Shared Store file-path handoff ready.");
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean hasValidReproductionEvidence(AssessmentRun run, SecurityFinding finding) {
        if (!notBlank(finding.getReproductionEvidencePath())
                || !notBlank(finding.getReproductionEvidenceSha256())) return false;
        try {
            Path root = workspace(run);
            Path file = root.resolve(finding.getReproductionEvidencePath()).normalize();
            if (!file.startsWith(root) || Files.isSymbolicLink(file) || !Files.isRegularFile(file)) return false;
            Path realRoot = root.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realRoot)) return false;
            String onDiskSha256 = sha256FileBounded(realFile);
            return onDiskSha256 != null
                    && onDiskSha256.equalsIgnoreCase(finding.getReproductionEvidenceSha256().trim());
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Hashes one already-resolved regular file without following a last-moment symlink swap. */
    private String sha256FileBounded(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try (SeekableByteChannel channel = Files.newByteChannel(
                file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long initialSize = channel.size();
            if (initialSize <= 0 || initialSize > MAX_REPRODUCTION_EVIDENCE_BYTES) return null;
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            int read;
            while ((read = channel.read(buffer)) != -1) {
                if (read == 0) continue;
                total = Math.addExact(total, read);
                if (total > MAX_REPRODUCTION_EVIDENCE_BYTES) return null;
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        if (total == 0) return null;
        StringBuilder out = new StringBuilder(64);
        for (byte value : digest.digest()) out.append(String.format("%02X", value));
        return out.toString();
    }

    private Map<String, Object> gate(String id, boolean required, boolean pass, boolean protectedGate, String reason) {
        Map<String, Object> gate = new LinkedHashMap<>();
        gate.put("id", id);
        gate.put("required", required);
        gate.put("pass", pass);
        gate.put("protected", protectedGate);
        gate.put("reason", reason);
        return gate;
    }

    private void copyBooleanRule(Map<?, ?> source, Map<String, Object> target, String name) {
        if (source.containsKey(name)) target.put(name, bool(source.get(name), false));
    }

    private boolean scopeContainsTarget(String scope, String host) {
        if (!notBlank(scope) || !notBlank(host)) return false;
        String normalizedHost = host.trim().toLowerCase();
        for (String line : scope.split("[\\r\\n,]+")) {
            String value = line.trim().toLowerCase();
            if (value.equals(normalizedHost) || value.contains("://" + normalizedHost)
                    || value.startsWith("*.") && normalizedHost.endsWith(value.substring(1))) return true;
        }
        return false;
    }

    private AssessmentRun getRun(Long runId) {
        return runRepo.findById(runId).orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
    }

    private Path workspace(AssessmentRun run) {
        if (!notBlank(run.getWorkspacePath())) throw new IllegalStateException("任务工作区未初始化");
        return Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
    }

    private Path policyPath(AssessmentRun run) {
        return workspace(run).resolve("governance").resolve("gate-policy.json");
    }

    private String currentUser() {
        return AuthContext.current() == null ? "system" : AuthContext.current().username();
    }

    private boolean notBlank(String value) { return value != null && !value.isBlank(); }
    private String str(Object value, String fallback) { return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim(); }
    private boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean b) return b;
        if (value == null) return fallback;
        return Boolean.parseBoolean(String.valueOf(value));
    }
    private int intValue(Object value, int fallback) {
        if (value instanceof Number n) return n.intValue();
        try { return value == null ? fallback : Integer.parseInt(String.valueOf(value)); }
        catch (Exception ignored) { return fallback; }
    }
    private int boundedInt(Object supplied, int fallback, int min, int max, String name) {
        int value = supplied == null ? fallback : intValue(supplied, Integer.MIN_VALUE);
        if (value < min || value > max) throw new IllegalArgumentException(name + " 必须在 " + min + ".." + max + " 范围内");
        return value;
    }
    private String sha256Hex(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder(64);
        for (byte b : digest) out.append(String.format("%02X", b));
        return out.toString();
    }
}
