package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.RequestDtos.C2AckRequest;
import com.canjian.multiagent.dto.RequestDtos.C2BindingRequest;
import com.canjian.multiagent.dto.RequestDtos.C2EnqueueRequest;
import com.canjian.multiagent.dto.RequestDtos.C2QueueActionRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * UI/API wrapper around pentest-skill's bounded C2 operator-control utility.
 * The wrapped utility uses a fixed four-command allowlist and never opens a listener or executes a shell.
 */
@Service
public class C2OperatorService {

    private static final Set<String> COMMANDS = Set.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT");
    private static final Set<String> ACTIONS = Set.of("STATUS", "CANCEL", "STOP", "EXPORT_NEXT");
    private static final int MAX_UTILITY_OUTPUT_BYTES = 1024 * 1024;
    private static final long MAX_LEDGER_BYTES = 2L * 1024 * 1024;
    private static final String PLATFORM_BUDGET_DIRECTORY = "c2-budget";
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9._:-]{1,160}$");
    // The workspace can influence plan/ledger text, so never let it redirect a secret into
    // process-control variables such as PATH, PYTHONPATH, JAVA_TOOL_OPTIONS or LD_PRELOAD.
    private static final Pattern TOKEN_ENV_NAME = Pattern.compile("^ASSESSMENT_C2_[A-Z0-9_]{1,48}$");

    private final PlatformProperties properties;
    private final AssessmentRunRepository runRepo;
    private final GatePolicyService gatePolicyService;
    private final ObjectMapper objectMapper;

    public C2OperatorService(
            PlatformProperties properties,
            AssessmentRunRepository runRepo,
            GatePolicyService gatePolicyService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.runRepo = runRepo;
        this.gatePolicyService = gatePolicyService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> guide(Long runId) {
        AssessmentRun run = getRun(runId);
        Path ws = workspace(run);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("runId", runId);
        result.put("engagementMode", run.getEngagementMode());
        result.put("enabled", gatePolicyService.isC2InteractiveEnabled(runId));
        result.put("safetyModel", Map.of(
                "deliveryMode", "LOCAL_OFFLINE_QUEUE",
                "fixedCommands", List.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT"),
                "networkListenerStarted", false,
                "arbitraryShell", false,
                "tokenPersistence", false,
                "authorizedNodeShellChannel", "/api/runs/{runId}/control-plane/c2/shell/*"
        ));
        result.put("steps", List.of(
                Map.of("step", 1, "title", "准备审批与构建工件", "detail", "确认 c2-session、c2-build-plan、c2-build-attestation 及源文件都在本任务工作区内，且 SHA-256 未漂移。"),
                Map.of("step", 2, "title", "绑定检查", "detail", "先执行 Inspect，只读核对 session/plan/build/operator 绑定，不写队列。"),
                Map.of("step", 3, "title", "瞬态令牌签名入队", "detail", "令牌只进入子进程环境，不写数据库、日志或响应。队列仅接受四种固定命令。"),
                Map.of("step", 4, "title", "控制器只读取信封", "detail", "Export Next 只导出已认证信封；平台不会启动监听器或自行执行 canary。"),
                Map.of("step", 5, "title", "回执/取消/停止", "detail", "录入预算回执；Cancel/STOP 始终保持故障安全，最后运行 C2 操作员和运行时回执审计。")
        ));
        result.put("authorizedShellNotice", "固定 canary 队列本身不执行 Shell；需要真实命令交互时，请在同一页面开启授权 Shell 门禁并绑定 HMAC 客户端节点。每条命令会保存 stdout/stderr/退出码和 SHA-256 证据。");
        result.put("artifactPresence", artifactPresence(ws));
        result.put("examplePowerShell", List.of(
                "$env:ASSESSMENT_C2_TOKEN = '<TRANSIENT_TOKEN_AT_LEAST_16_BYTES>'",
                "python c2_operator_control.py inspect --root '<WORKSPACE>' --session c2-session.json --session-id '<SESSION_ID>' --plan c2-build-plan.json --plan-id '<PLAN_ID>' --attestation c2-build-attestation.json --build-id '<BUILD_ID>' --operator-id '<APPROVED_OPERATOR>'",
                "python c2_operator_control.py enqueue ... --command PING --ttl-seconds 300 --byte-allowance 4096",
                "python c2_operator_control.py status --root '<WORKSPACE>' --state-dir operator-control --session-id '<SESSION_ID>'"
        ));
        result.put("operatorTool", operatorTool().toString());
        result.put("workspacePath", ws.toString());
        Path ledger = ws.resolve("operator-control").resolve("c2-operator-command.jsonl");
        if (Files.isRegularFile(ledger)) {
            try {
                result.put("queueStatus", runUtility(ws, List.of("status", "--root", ws.toString(), "--state-dir", "operator-control"), Map.of(), false));
            } catch (Exception e) {
                result.put("queueStatus", Map.of("ok", false, "error", e.getMessage()));
            }
        }
        return result;
    }

    public Map<String, Object> inspect(Long runId, C2BindingRequest request) {
        AssessmentRun run = requireEnabled(runId);
        Path ws = workspace(run);
        validateBinding(ws, request);
        List<String> args = bindingArgs("inspect", ws, request);
        return withProcedure(runUtility(ws, args, Map.of(), true), "INSPECT", false);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> enqueue(Long runId, C2EnqueueRequest request) {
        AssessmentRun run = requireEnabled(runId);
        if (request == null || request.binding() == null) throw new IllegalArgumentException("binding 不能为空");
        Path ws = workspace(run);
        validateBinding(ws, request.binding());
        String command = safeId(request.command(), "command").toUpperCase();
        if (!COMMANDS.contains(command)) throw new IllegalArgumentException("仅允许 PING、HOST_SUMMARY、SLEEP、EXIT");
        Map<String, Object> policy = gatePolicyService.getPolicy(runId);
        List<String> allowed = ((List<Object>) policy.getOrDefault("allowedC2Commands", List.of())).stream()
                .map(String::valueOf).map(String::toUpperCase).toList();
        if (!allowed.contains(command)) throw new IllegalArgumentException("当前门禁策略未开放 C2 命令：" + command);
        String token = validateToken(request.operatorToken());
        String tokenEnv = tokenEnvFromPlan(ws, request.binding().planPath(), request.binding().planId());

        List<String> args = bindingArgs("enqueue", ws, request.binding());
        args.addAll(List.of("--state-dir", "operator-control", "--command", command));
        int ttl = bounded(request.ttlSeconds(), 300, 1, 900, "ttlSeconds");
        int bytes = bounded(request.byteAllowance(), 4096, 0, 65536, "byteAllowance");
        int policyByteLimit = policy.get("c2ByteLimit") instanceof Number n ? n.intValue() : 1048576;
        if (bytes > policyByteLimit) {
            throw new IllegalArgumentException("byteAllowance 超过当前门禁策略 c2ByteLimit=" + policyByteLimit);
        }
        args.addAll(List.of("--ttl-seconds", String.valueOf(ttl), "--byte-allowance", String.valueOf(bytes)));
        if ("SLEEP".equals(command)) {
            if (request.sleepSeconds() == null) throw new IllegalArgumentException("SLEEP 命令必须填写 sleepSeconds");
            args.addAll(List.of("--sleep-seconds", String.valueOf(request.sleepSeconds())));
        }
        Map<String, Object> output = runUtility(ws, args, Map.of(tokenEnv, token), true);
        return withProcedure(output, "ENQUEUE_" + command, false);
    }

    public Map<String, Object> acknowledge(Long runId, C2AckRequest request) {
        AssessmentRun run = requireEnabled(runId);
        Path ws = workspace(run);
        String commandId = safeId(request.commandId(), "commandId");
        String operatorId = safeId(request.operatorId(), "operatorId");
        String nonce = safeHex(request.nonce(), "nonce");
        String status = safeId(request.status(), "status").toUpperCase();
        if (!Set.of("RECEIVED", "COMPLETED", "REJECTED", "FAILED").contains(status)) {
            throw new IllegalArgumentException("status 必须为 RECEIVED、COMPLETED、REJECTED 或 FAILED");
        }
        String token = validateToken(request.operatorToken());
        String envName = tokenEnvFromCommandLedger(ws, commandId);
        int callbackDelta = bounded(request.callbackDelta(), 0, 0, 2, "callbackDelta");
        int requestBytes = bounded(request.requestBytes(), 0, 0, 65536, "requestBytes");
        int responseBytes = bounded(request.responseBytes(), 0, 0, 65536, "responseBytes");
        List<String> args = new ArrayList<>(List.of(
                "ack", "--root", ws.toString(), "--state-dir", "operator-control",
                "--command-id", commandId, "--operator-id", operatorId, "--nonce", nonce,
                "--status", status,
                "--callback-delta", String.valueOf(callbackDelta),
                "--request-bytes", String.valueOf(requestBytes),
                "--response-bytes", String.valueOf(responseBytes)
        ));
        if (request.resultSummary() != null && !request.resultSummary().isBlank()) {
            args.addAll(List.of("--result-summary", safeId(request.resultSummary(), "resultSummary").toUpperCase()));
        }
        Map<String, Object> policy = gatePolicyService.getPolicy(runId);
        BudgetReservation reservation = reserveC2Budget(
                ws, runId, commandId, nonce, callbackDelta, requestBytes, responseBytes, policy);
        Map<String, Object> result = withProcedure(
                runUtility(ws, args, Map.of(envName, token), true), "ACK_" + status, false);
        result.put("budget", reservation.toResponse());
        return result;
    }

    public Map<String, Object> queueAction(Long runId, C2QueueActionRequest request) {
        AssessmentRun run = requireEnabled(runId);
        Path ws = workspace(run);
        String action = safeId(request.action(), "action").toUpperCase();
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("action 必须为 STATUS、CANCEL、STOP 或 EXPORT_NEXT");
        List<String> args = new ArrayList<>();
        Map<String, String> transientEnv = Map.of();
        switch (action) {
            case "STATUS" -> {
                args.addAll(List.of("status", "--root", ws.toString(), "--state-dir", "operator-control"));
                if (notBlank(request.sessionId())) args.addAll(List.of("--session-id", safeId(request.sessionId(), "sessionId")));
            }
            case "CANCEL" -> args.addAll(List.of(
                    "cancel", "--root", ws.toString(), "--state-dir", "operator-control",
                    "--command-id", safeId(request.commandId(), "commandId"),
                    "--operator-id", safeId(request.operatorId(), "operatorId"),
                    "--nonce", safeHex(request.nonce(), "nonce")));
            case "STOP" -> args.addAll(List.of(
                    "stop", "--root", ws.toString(), "--state-dir", "operator-control",
                    "--session-id", safeId(request.sessionId(), "sessionId"),
                    "--operator-id", safeId(request.operatorId(), "operatorId"),
                    "--kill-switch-id", safeId(request.killSwitchId(), "killSwitchId")));
            case "EXPORT_NEXT" -> {
                String commandId = safeId(request.commandId(), "commandId");
                String token = validateToken(request.operatorToken());
                transientEnv = Map.of(tokenEnvFromCommandLedger(ws, commandId), token);
                args.addAll(List.of(
                        "export-next", "--root", ws.toString(), "--state-dir", "operator-control",
                        "--session-id", safeId(request.sessionId(), "sessionId")));
                args.addAll(List.of("--command-id", commandId));
            }
        }
        return withProcedure(runUtility(ws, args, transientEnv, true), action, false);
    }

    private AssessmentRun requireEnabled(Long runId) {
        AssessmentRun run = getRun(runId);
        if (!Set.of("AUTHORIZED_RED_TEAM", "PURPLE_TEAM").contains(run.getEngagementMode().toUpperCase())) {
            throw new IllegalStateException("当前任务不是授权红队/紫队模式，C2 交互保持关闭");
        }
        if (!gatePolicyService.isC2InteractiveEnabled(runId)) {
            throw new IllegalStateException("请先在门禁策略中显式启用 c2InteractiveEnabled");
        }
        return run;
    }

    private void validateBinding(Path ws, C2BindingRequest request) {
        if (request == null) throw new IllegalArgumentException("binding 不能为空");
        safeWorkspaceFile(ws, request.sessionPath(), "sessionPath");
        safeWorkspaceFile(ws, request.planPath(), "planPath");
        safeWorkspaceFile(ws, request.attestationPath(), "attestationPath");
        safeId(request.sessionId(), "sessionId");
        safeId(request.planId(), "planId");
        safeId(request.buildId(), "buildId");
        safeId(request.operatorId(), "operatorId");
    }

    private List<String> bindingArgs(String action, Path ws, C2BindingRequest binding) {
        return new ArrayList<>(List.of(
                action,
                "--root", ws.toString(),
                "--session", safeRelative(binding.sessionPath(), "sessionPath"),
                "--session-id", safeId(binding.sessionId(), "sessionId"),
                "--plan", safeRelative(binding.planPath(), "planPath"),
                "--plan-id", safeId(binding.planId(), "planId"),
                "--attestation", safeRelative(binding.attestationPath(), "attestationPath"),
                "--build-id", safeId(binding.buildId(), "buildId"),
                "--operator-id", safeId(binding.operatorId(), "operatorId")
        ));
    }

    private Map<String, Object> runUtility(Path ws, List<String> args, Map<String, String> transientEnv, boolean failOnError) {
        List<String> command = new ArrayList<>();
        command.add(properties.getPythonExecutable());
        command.add(operatorTool().toString());
        command.addAll(args);
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(ws.toFile());
            builder.redirectErrorStream(true);
            builder.environment().put("PYTHONUTF8", "1");
            builder.environment().put("PYTHONIOENCODING", "utf-8");
            transientEnv.forEach(builder.environment()::put);
            process = builder.start();
            Process started = process;
            BoundedOutput captured = new BoundedOutput(MAX_UTILITY_OUTPUT_BYTES);
            Thread drainer = new Thread(
                    () -> drainProcessOutput(started.getInputStream(), captured),
                    "c2-operator-output-drain"
            );
            drainer.setDaemon(true);
            drainer.start();
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                killProcessTree(process);
                closeAndJoin(process, drainer);
                throw new IllegalStateException("C2 操作员工具执行超时（25 秒）");
            }
            closeAndJoin(process, drainer);
            String output = redactTransientSecrets(captured.asUtf8(), transientEnv).trim();
            Map<String, Object> parsed;
            try {
                parsed = objectMapper.readValue(output, new TypeReference<>() {});
            } catch (Exception parseError) {
                parsed = new LinkedHashMap<>();
                parsed.put("ok", process.exitValue() == 0);
                parsed.put("message", output.length() > 4000 ? output.substring(0, 4000) : output);
            }
            parsed.put("exitCode", process.exitValue());
            parsed.put("executedAt", Instant.now().toString());
            parsed.put("networkListenerStarted", false);
            if (process.exitValue() != 0 && failOnError) {
                throw new IllegalArgumentException("C2 操作被策略拒绝：" + parsed.getOrDefault("error", parsed.getOrDefault("message", "unknown error")));
            }
            return parsed;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) killProcessTree(process);
            throw new IllegalStateException("C2 operator execution was interrupted");
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (process != null && process.isAlive()) killProcessTree(process);
            throw new IllegalStateException("调用 C2 操作员工具失败：" + e.getMessage());
        }
    }

    private static void closeAndJoin(Process process, Thread drainer) throws InterruptedException {
        drainer.join(5_000L);
        if (drainer.isAlive()) {
            try { process.getInputStream().close(); } catch (Exception ignored) {}
            drainer.join(1_000L);
        }
    }

    private static void drainProcessOutput(InputStream stream, BoundedOutput output) {
        byte[] buffer = new byte[8192];
        try (InputStream in = stream) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) output.append(buffer, 0, read);
            }
        } catch (Exception ignored) {
            // Expected when a timed-out process is terminated and its pipe is closed.
        }
    }

    private static void killProcessTree(Process process) {
        try {
            List<ProcessHandle> descendants = process.descendants().toList();
            Collections.reverse(descendants);
            descendants.forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {}
        try {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
    }

    private static final class BoundedOutput {
        private final int maxBytes;
        private final ByteArrayOutputStream kept;
        private long totalBytes;

        private BoundedOutput(int maxBytes) {
            this.maxBytes = maxBytes;
            this.kept = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        }

        private synchronized void append(byte[] bytes, int offset, int length) {
            totalBytes += length;
            int remaining = maxBytes - kept.size();
            if (remaining > 0) kept.write(bytes, offset, Math.min(remaining, length));
        }

        private synchronized String asUtf8() {
            String value = kept.toString(StandardCharsets.UTF_8);
            if (totalBytes > kept.size()) {
                value += "\n[TRUNCATED] C2 operator output limited to " + maxBytes
                        + " bytes (observed " + totalBytes + " bytes)\n";
            }
            return value;
        }
    }

    private Map<String, Object> withProcedure(Map<String, Object> toolResult, String action, boolean executionPerformed) {
        Map<String, Object> result = new LinkedHashMap<>(toolResult);
        result.put("action", action);
        result.put("executionPerformed", executionPerformed);
        result.put("networkListenerStarted", false);
        result.put("stateDirectory", "operator-control");
        result.put("commandLedger", "operator-control/c2-operator-command.jsonl");
        result.put("receiptLedger", "operator-control/c2-operator-receipt.jsonl");
        return result;
    }

    /**
     * Reserves platform policy budget before invoking the external ACK utility. A failed utility
     * call deliberately keeps the reservation: this is fail-closed and prevents retry storms from
     * bypassing the configured callback/byte ceiling. Replaying the exact same command+nonce with
     * identical counters reuses the original reservation rather than charging it twice.
     */
    private synchronized BudgetReservation reserveC2Budget(
            Path ws,
            Long runId,
            String commandId,
            String nonce,
            int callbackDelta,
            int requestBytes,
            int responseBytes,
            Map<String, Object> policy
    ) {
        int callbackLimit = policy.get("c2CallbackLimit") instanceof Number n ? n.intValue() : 10;
        int byteLimit = policy.get("c2ByteLimit") instanceof Number n ? n.intValue() : 1048576;
        if (callbackLimit < 1 || callbackLimit > 50 || byteLimit < 1024 || byteLimit > 5 * 1024 * 1024) {
            throw new IllegalStateException("C2 门禁预算配置非法，拒绝写入回执");
        }

        Path dataRoot = Path.of(properties.getDataDir()).toAbsolutePath().normalize();
        Path budgetRoot = dataRoot.resolve(PLATFORM_BUDGET_DIRECTORY).normalize();
        Path ledger = budgetRoot.resolve("run-" + runId + ".jsonl").normalize();
        Path lockFile = budgetRoot.resolve("run-" + runId + ".lock").normalize();
        if (!budgetRoot.startsWith(dataRoot) || !ledger.startsWith(budgetRoot) || !lockFile.startsWith(budgetRoot)) {
            throw new IllegalStateException("C2 budget ledger resolves outside platform data storage");
        }
        String reservationId = commandId + ":" + nonce;
        long transferBytes = (long) requestBytes + responseBytes;

        try {
            Files.createDirectories(budgetRoot);
            Path realWorkspace = ws.toRealPath();
            Path realDataRoot = dataRoot.toRealPath();
            Path realBudgetRoot = budgetRoot.toRealPath();
            if (!realBudgetRoot.startsWith(realDataRoot)
                    || realBudgetRoot.startsWith(realWorkspace)
                    || Files.isSymbolicLink(ledger)
                    || Files.isSymbolicLink(lockFile)) {
                throw new IllegalStateException(
                        "C2 platform budget files must remain outside the Agent-writable task workspace");
            }
            try (FileChannel channel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 var ignored = channel.lock()) {
                if (Files.isRegularFile(ledger) && Files.size(ledger) > MAX_LEDGER_BYTES) {
                    throw new IllegalStateException("C2 platform budget ledger exceeds the 2 MiB safety limit");
                }

                long usedCallbacks = 0;
                long usedBytes = 0;
                BudgetReservation existing = null;
                if (Files.isRegularFile(ledger)) {
                    for (String line : Files.readAllLines(ledger, StandardCharsets.UTF_8)) {
                        if (line.isBlank()) continue;
                        JsonNode row;
                        try {
                            row = objectMapper.readTree(line);
                        } catch (Exception malformed) {
                            throw new IllegalStateException("C2 platform budget ledger is malformed; refusing fail-open recovery");
                        }
                        long rowCallbacks = row.path("callbackDelta").asLong(-1);
                        long rowBytes = row.path("transferBytes").asLong(-1);
                        if (rowCallbacks < 0 || rowBytes < 0) {
                            throw new IllegalStateException("C2 platform budget ledger contains invalid counters");
                        }
                        usedCallbacks = Math.addExact(usedCallbacks, rowCallbacks);
                        usedBytes = Math.addExact(usedBytes, rowBytes);
                        if (reservationId.equals(row.path("reservationId").asText())) {
                            existing = new BudgetReservation(
                                    reservationId,
                                    usedCallbacks,
                                    callbackLimit,
                                    usedBytes,
                                    byteLimit,
                                    rowCallbacks,
                                    rowBytes,
                                    true,
                                    budgetLedgerReference(runId)
                            );
                        }
                    }
                }

                if (existing != null) {
                    if (existing.reservedCallbacks() != callbackDelta
                            || existing.reservedBytes() != transferBytes) {
                        throw new IllegalArgumentException(
                                "相同 commandId/nonce 的 C2 回执预算与首次提交不一致，已拒绝重放");
                    }
                    return new BudgetReservation(
                            reservationId, usedCallbacks, callbackLimit, usedBytes, byteLimit,
                            callbackDelta, transferBytes, true, budgetLedgerReference(runId));
                }
                long nextCallbacks = Math.addExact(usedCallbacks, callbackDelta);
                long nextBytes = Math.addExact(usedBytes, transferBytes);
                if (nextCallbacks > callbackLimit) {
                    throw new IllegalArgumentException("callbackDelta 将超过当前门禁策略 c2CallbackLimit="
                            + callbackLimit + "（已使用 " + usedCallbacks + "）");
                }
                if (nextBytes > byteLimit) {
                    throw new IllegalArgumentException("requestBytes + responseBytes 将超过当前门禁策略 c2ByteLimit="
                            + byteLimit + "（已使用 " + usedBytes + "）");
                }

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("ts", Instant.now().toString());
                row.put("reservationId", reservationId);
                row.put("runId", runId);
                row.put("commandId", commandId);
                row.put("nonce", nonce);
                row.put("callbackDelta", callbackDelta);
                row.put("requestBytes", requestBytes);
                row.put("responseBytes", responseBytes);
                row.put("transferBytes", transferBytes);
                row.put("state", "RESERVED_FAIL_CLOSED");
                byte[] encoded = (objectMapper.writeValueAsString(row) + "\n").getBytes(StandardCharsets.UTF_8);
                try (FileChannel out = FileChannel.open(ledger,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                    java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(encoded);
                    while (buffer.hasRemaining()) out.write(buffer);
                    out.force(true);
                }
                return new BudgetReservation(
                        reservationId,
                        nextCallbacks,
                        callbackLimit,
                        nextBytes,
                        byteLimit,
                        callbackDelta,
                        transferBytes,
                        false,
                        budgetLedgerReference(runId)
                );
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (ArithmeticException overflow) {
            throw new IllegalStateException("C2 platform budget ledger counter overflow", overflow);
        } catch (Exception e) {
            throw new IllegalStateException("保存 C2 平台预算账本失败：" + e.getMessage(), e);
        }
    }

    private record BudgetReservation(
            String reservationId,
            long callbacksUsed,
            int callbackLimit,
            long bytesUsed,
            int byteLimit,
            long reservedCallbacks,
            long reservedBytes,
            boolean reused,
            String ledger
    ) {
        private Map<String, Object> toResponse() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("callbacksUsed", callbacksUsed);
            result.put("callbackLimit", callbackLimit);
            result.put("bytesUsed", bytesUsed);
            result.put("byteLimit", byteLimit);
            result.put("reservationReused", reused);
            result.put("ledger", ledger);
            return result;
        }
    }

    private String budgetLedgerReference(Long runId) {
        return "${CANJIAN_DATA_DIR}/" + PLATFORM_BUDGET_DIRECTORY + "/run-" + runId + ".jsonl";
    }

    private String tokenEnvFromPlan(Path ws, String planPath, String planId) {
        try {
            JsonNode root = objectMapper.readTree(safeWorkspaceFile(ws, planPath, "planPath").toFile());
            for (JsonNode plan : root.path("plans")) {
                if (planId.equals(plan.path("plan_id").asText())) {
                    String env = plan.path("token_env_var").asText("ASSESSMENT_C2_TOKEN");
                    if (!TOKEN_ENV_NAME.matcher(env).matches()) {
                        throw new IllegalArgumentException("plan token_env_var 必须使用 ASSESSMENT_C2_* 专用命名空间");
                    }
                    return env;
                }
            }
            throw new IllegalArgumentException("c2-build-plan 中未找到 plan_id：" + planId);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("读取 c2-build-plan 失败：" + e.getMessage());
        }
    }

    private String tokenEnvFromCommandLedger(Path ws, String commandId) {
        Path ledger = ws.resolve("operator-control").resolve("c2-operator-command.jsonl").normalize();
        if (!ledger.startsWith(ws) || !Files.isRegularFile(ledger)) throw new IllegalArgumentException("操作员命令账本不存在");
        try {
            if (Files.size(ledger) > MAX_LEDGER_BYTES) {
                throw new IllegalArgumentException("C2 command ledger exceeds the 2 MiB safety limit");
            }
            for (String line : Files.readAllLines(ledger, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                JsonNode row = objectMapper.readTree(line);
                if (commandId.equals(row.path("command_id").asText())) {
                    String env = row.path("authentication").path("token_env_var").asText("ASSESSMENT_C2_TOKEN");
                    if (!TOKEN_ENV_NAME.matcher(env).matches()) {
                        throw new IllegalArgumentException("命令 token_env_var 必须使用 ASSESSMENT_C2_* 专用命名空间");
                    }
                    return env;
                }
            }
            throw new IllegalArgumentException("未找到 commandId：" + commandId);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("读取操作员命令账本失败：" + e.getMessage());
        }
    }

    private Map<String, Boolean> artifactPresence(Path ws) {
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (String name : List.of("c2-session.json", "c2-host-profile.json", "c2-build-policy.json", "c2-build-plan.json", "c2-build-attestation.json")) {
            result.put(name, Files.isRegularFile(ws.resolve(name)));
        }
        result.put("operator-control/c2-operator-command.jsonl", Files.isRegularFile(ws.resolve("operator-control/c2-operator-command.jsonl")));
        result.put("operator-control/c2-operator-receipt.jsonl", Files.isRegularFile(ws.resolve("operator-control/c2-operator-receipt.jsonl")));
        return result;
    }

    private Path safeWorkspaceFile(Path ws, String relative, String field) {
        String value = safeRelative(relative, field);
        Path file = ws.resolve(value).normalize();
        if (!file.startsWith(ws) || !Files.isRegularFile(file)) throw new IllegalArgumentException(field + " 不存在或越出任务工作区：" + value);
        try {
            Path realWorkspace = ws.toRealPath();
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realWorkspace)) {
                throw new IllegalArgumentException(field + " resolves outside the task workspace");
            }
            return realFile;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(field + " cannot be resolved safely: " + e.getMessage());
        }
    }

    private String safeRelative(String raw, String field) {
        if (!notBlank(raw)) throw new IllegalArgumentException(field + " 不能为空");
        Path path = Path.of(raw.trim());
        if (path.isAbsolute() || raw.contains("\0") || raw.contains("..")) throw new IllegalArgumentException(field + " 必须是工作区内相对路径");
        return path.normalize().toString().replace('\\', '/');
    }

    private String safeId(String raw, String field) {
        if (!notBlank(raw) || !ID.matcher(raw.trim()).matches()) throw new IllegalArgumentException(field + " 格式非法");
        return raw.trim();
    }

    private String safeHex(String raw, String field) {
        String value = safeId(raw, field).toUpperCase();
        if (value.length() < 32 || value.length() > 64 || !value.matches("[0-9A-F]+")) throw new IllegalArgumentException(field + " 必须为 32-64 位十六进制");
        return value;
    }

    private String validateToken(String token) {
        if (token == null || token.getBytes(StandardCharsets.UTF_8).length < 16) {
            throw new IllegalArgumentException("operatorToken 至少需要 16 个 UTF-8 字节，且仅作为本次请求的瞬态环境变量使用");
        }
        if (token.length() > 512) throw new IllegalArgumentException("operatorToken 过长");
        return token;
    }

    private int bounded(Integer value, int fallback, int min, int max, String field) {
        int actual = value == null ? fallback : value;
        if (actual < min || actual > max) throw new IllegalArgumentException(field + " 必须在 " + min + ".." + max + " 范围内");
        return actual;
    }

    private Path operatorTool() {
        Path tool = Path.of(properties.getSkillRoot()).toAbsolutePath().normalize().resolve("tools_custom/c2_operator_control.py");
        if (!Files.isRegularFile(tool)) throw new IllegalStateException("未找到官方 C2 操作员控制工具：" + tool);
        return tool;
    }

    private AssessmentRun getRun(Long runId) {
        return runRepo.findById(runId).orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
    }

    private Path workspace(AssessmentRun run) {
        if (!notBlank(run.getWorkspacePath())) throw new IllegalStateException("任务工作区未初始化");
        return Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
    }

    private boolean notBlank(String value) { return value != null && !value.isBlank(); }

    private static String redactTransientSecrets(String raw, Map<String, String> transientEnv) {
        String safe = raw == null ? "" : raw;
        for (String secret : transientEnv.values()) {
            if (secret != null && !secret.isEmpty()) safe = safe.replace(secret, "[REDACTED]");
        }
        return safe;
    }
}
