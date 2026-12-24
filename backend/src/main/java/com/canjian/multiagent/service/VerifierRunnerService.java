package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.RequestDtos.RunVerifierRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.VerifierExecution;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.VerifierExecutionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public class VerifierRunnerService {

    private static final int MAX_PROCESS_OUTPUT_BYTES = 1024 * 1024;
    private static final int MAX_REPORT_BYTES = 2 * 1024 * 1024;

    private final PlatformProperties properties;
    private final AssessmentRunRepository runRepo;
    private final VerifierExecutionRepository verifierRepo;
    private final RealtimeEventService realtimeEvents;
    private final ObjectMapper objectMapper;

    public VerifierRunnerService(
            PlatformProperties properties,
            AssessmentRunRepository runRepo,
            VerifierExecutionRepository verifierRepo,
            RealtimeEventService realtimeEvents,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.runRepo = runRepo;
        this.verifierRepo = verifierRepo;
        this.realtimeEvents = realtimeEvents;
        this.objectMapper = objectMapper;
    }

    public VerifierExecution executeVerifier(RunVerifierRequest req) {
        String stage = (req.stage() == null || req.stage().isBlank()) ? "selfcheck" : req.stage().trim().toLowerCase();
        Path skillRoot = Path.of(properties.getSkillRoot()).toAbsolutePath().normalize();
        Path verifierDir = skillRoot.resolve("verifier");

        Path workingDir = skillRoot;
        AssessmentRun run = null;
        if (req.runId() != null) {
            run = runRepo.findById(req.runId()).orElse(null);
            if (run != null && run.getWorkspacePath() != null && Files.isDirectory(Path.of(run.getWorkspacePath()))) {
                workingDir = Path.of(run.getWorkspacePath());
            }
        }

        // Special composite stage: "sample" mirrors v2026.12.3 `run.ps1 sample` (green deterministic regression)
        if ("sample".equals(stage)) {
            return executeSampleGreenRegression(req.runId(), skillRoot, verifierDir);
        }

        List<String> command = new ArrayList<>();
        command.add(properties.getPythonExecutable());
        Path reportOut = null;

        switch (stage) {
            case "selfcheck" -> {
                command.add(verifierDir.resolve("skill_selfcheck.py").toString());
                workingDir = skillRoot;
            }
            case "contract-audit" -> {
                command.add(verifierDir.resolve("orchestration_contract_audit.py").toString());
                command.add("--root");
                command.add(skillRoot.toString());
                workingDir = skillRoot;
            }
            case "delivery-parity" -> {
                command.add(verifierDir.resolve("delivery_parity_audit.py").toString());
                command.add("--manifest");
                command.add(verifierDir.resolve("gate-manifest.json").toString());
                workingDir = skillRoot;
            }
            case "sample-legacy" -> {
                workingDir = skillRoot.resolve("docs").resolve("sample-run");
                if (!Files.isDirectory(workingDir)) {
                    throw new IllegalArgumentException("sample-legacy 需要单独安装的可选 docs/sample-run 测试样例；公开发布包已按要求移除测试数据");
                }
                reportOut = workingDir.resolve("verifier-report.json");
                command.add(verifierDir.resolve("run_all.py").toString());
                command.add("--stage");
                command.add("pre-report");
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--out");
                command.add(reportOut.toString());
            }
            case "pre-test", "post-test", "pre-report", "regression", "delivery" -> {
                reportOut = workingDir.resolve("verifier-report-" + stage + ".json");
                command.add(verifierDir.resolve("run_all.py").toString());
                command.add("--stage");
                command.add(stage);
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--db");
                command.add(workingDir.resolve("run-state.db").toString());
                if ("pre-test".equals(stage)) {
                    command.add("--skip-network");
                }
                if (("post-test".equals(stage) || "delivery".equals(stage)) && req.targetHost() != null && !req.targetHost().isBlank()) {
                    command.add("--target-host");
                    command.add(req.targetHost().trim());
                } else if (("post-test".equals(stage) || "delivery".equals(stage)) && run != null && run.getTargetHost() != null) {
                    command.add("--target-host");
                    command.add(run.getTargetHost());
                }
                command.add("--out");
                command.add(reportOut.toString());
            }
            case "recon-audit" -> {
                command.add(verifierDir.resolve("recon_contract_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "credential-audit" -> {
                command.add(verifierDir.resolve("credential_exposure_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
            }
            case "rollback-audit" -> {
                command.add(verifierDir.resolve("target_rollback_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                Path db = workingDir.resolve("run-state.db");
                if (Files.isRegularFile(db)) {
                    command.add("--db");
                    command.add(db.toString());
                }
                command.add("--json");
            }
            case "internal-audit" -> {
                command.add(verifierDir.resolve("internal_capability_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                Path db = workingDir.resolve("run-state.db");
                if (Files.isRegularFile(db)) {
                    command.add("--db");
                    command.add(db.toString());
                }
                command.add("--json");
            }
            case "schema-audit" -> {
                command.add(verifierDir.resolve("artifact_schema_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "purple-team-audit" -> {
                command.add(verifierDir.resolve("purple_team_capability_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                Path db = workingDir.resolve("run-state.db");
                if (Files.isRegularFile(db)) {
                    command.add("--db");
                    command.add(db.toString());
                }
                command.add("--json");
            }
            case "specialist-validation-audit" -> {
                command.add(verifierDir.resolve("specialist_validation_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "specialist-domain-audit" -> {
                command.add(verifierDir.resolve("specialist_domain_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "e2e-vuln-audit" -> {
                command.add(verifierDir.resolve("end_to_end_vulnerability_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "context-fidelity-audit" -> {
                command.add(verifierDir.resolve("context_fidelity_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "assessment-chain-audit" -> {
                command.add(verifierDir.resolve("assessment_chain_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "adaptive-c2-build-audit" -> {
                command.add(verifierDir.resolve("adaptive_c2_build_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "c2-operator-control-audit" -> {
                command.add(verifierDir.resolve("c2_operator_control_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            case "c2-runtime-receipt-audit" -> {
                command.add(verifierDir.resolve("c2_runtime_receipt_audit.py").toString());
                command.add("--root");
                command.add(workingDir.toString());
                command.add("--json");
            }
            default -> throw new IllegalArgumentException("Unsupported verifier stage: " + stage);
        }

        long startMs = System.currentTimeMillis();
        ProcessRun proc = runProcess(workingDir, command, 180);
        long durationMs = System.currentTimeMillis() - startMs;

        VerifierExecution exec = new VerifierExecution();
        exec.setRunId(req.runId());
        exec.setStage(stage);
        exec.setExitCode(proc.exitCode);
        exec.setOverallPass(proc.exitCode == 0);
        exec.setDurationMs(durationMs);
        exec.setStdoutLog(proc.output);
        exec.setExecutedAt(Instant.now());

        if (reportOut != null && Files.isRegularFile(reportOut)) {
            try {
                String raw = readUtf8Bounded(reportOut, MAX_REPORT_BYTES);
                if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
                JsonNode root = objectMapper.readTree(raw);
                exec.setTotalSteps(root.path("total_steps").asInt(1));
                exec.setPassedSteps(root.path("passed_steps").asInt(proc.exitCode == 0 ? 1 : 0));
                exec.setOverallPass(root.path("pass").asBoolean(proc.exitCode == 0));
                exec.setResultsJson(root.path("results").toString());
            } catch (Exception ignored) {
                exec.setTotalSteps(1);
                exec.setPassedSteps(proc.exitCode == 0 ? 1 : 0);
                exec.setResultsJson("[]");
            }
        } else {
            exec.setTotalSteps(1);
            exec.setPassedSteps(proc.exitCode == 0 ? 1 : 0);
            try {
                exec.setResultsJson(objectMapper.writeValueAsString(List.of(Map.of(
                        "name", stage,
                        "exit_code", proc.exitCode,
                        "ok", proc.exitCode == 0,
                        "optional", false
                ))));
            } catch (Exception e) {
                exec.setResultsJson("[]");
            }
        }

        return saveAndBroadcast(exec);
    }

    private VerifierExecution executeSampleGreenRegression(Long runId, Path skillRoot, Path verifierDir) {
        long startMs = System.currentTimeMillis();
        String py = properties.getPythonExecutable();
        List<Map.Entry<String, List<String>>> steps = List.of(
                Map.entry("delivery_parity_audit", List.of(py, verifierDir.resolve("delivery_parity_audit.py").toString(), "--manifest", verifierDir.resolve("gate-manifest.json").toString())),
                Map.entry("orchestration_contract_audit", List.of(py, verifierDir.resolve("orchestration_contract_audit.py").toString(), "--root", skillRoot.toString())),
                Map.entry("agent_handoff_topology_check", List.of(py, skillRoot.resolve("tools_custom/generate_agent_topology.py").toString(), "--check")),
                Map.entry("telemetry_reference_audit", List.of(py, verifierDir.resolve("telemetry_preservation_audit.py").toString(), "--root", skillRoot.toString(), "--include-references")),
                Map.entry("verifier_regression_tests", List.of(py, "-m", "unittest", "discover", "-s", verifierDir.resolve("tests").toString(), "-v"))
        );

        StringBuilder fullLog = new StringBuilder();
        List<Map<String, Object>> results = new ArrayList<>();
        int passed = 0;
        int finalExit = 0;

        for (var entry : steps) {
            fullLog.append("\n>>> [").append(entry.getKey()).append("]\n");
            ProcessRun r = runProcess(skillRoot, entry.getValue(), 180);
            fullLog.append(r.output).append("\n");
            boolean ok = r.exitCode == 0;
            if (ok) passed++;
            else finalExit = r.exitCode != 0 ? r.exitCode : 2;
            results.add(Map.of(
                    "name", entry.getKey(),
                    "exit_code", r.exitCode,
                    "ok", ok,
                    "optional", false
            ));
        }

        VerifierExecution exec = new VerifierExecution();
        exec.setRunId(runId);
        exec.setStage("sample");
        exec.setExitCode(finalExit);
        exec.setTotalSteps(steps.size());
        exec.setPassedSteps(passed);
        exec.setOverallPass(passed == steps.size());
        exec.setDurationMs(System.currentTimeMillis() - startMs);
        exec.setStdoutLog(fullLog.toString().trim());
        exec.setExecutedAt(Instant.now());
        try {
            exec.setResultsJson(objectMapper.writeValueAsString(results));
        } catch (Exception e) {
            exec.setResultsJson("[]");
        }
        return saveAndBroadcast(exec);
    }

    private VerifierExecution saveAndBroadcast(VerifierExecution exec) {
        VerifierExecution saved = verifierRepo.save(exec);
        realtimeEvents.broadcast("verifier-completed", Map.of(
                "id", saved.getId(),
                "runId", saved.getRunId() == null ? 0 : saved.getRunId(),
                "stage", saved.getStage(),
                "pass", saved.isOverallPass(),
                "passedSteps", saved.getPassedSteps(),
                "totalSteps", saved.getTotalSteps()
        ));
        return saved;
    }

    private ProcessRun runProcess(Path workingDir, List<String> command, int timeoutSec) {
        BoundedOutput output = new BoundedOutput(MAX_PROCESS_OUTPUT_BYTES);
        int exitCode = -1;
        Process proc = null;
        Thread drainer = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.directory(workingDir.toFile());
            pb.redirectErrorStream(true);
            pb.environment().put("PYTHONUTF8", "1");
            pb.environment().put("PYTHONIOENCODING", "utf-8");

            proc = pb.start();
            Process started = proc;
            drainer = new Thread(() -> drainProcessOutput(started.getInputStream(), output), "verifier-output-drain");
            drainer.setDaemon(true);
            drainer.start();
            boolean finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                killProcessTree(proc);
                output.append(("\n[TIMEOUT] Verifier process timed out after " + timeoutSec + "s\n").getBytes(StandardCharsets.UTF_8));
                exitCode = -1;
            } else {
                exitCode = proc.exitValue();
            }
            drainer.join(5_000L);
            if (drainer.isAlive()) {
                proc.getInputStream().close();
                drainer.join(1_000L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (proc != null) killProcessTree(proc);
            output.append("[ERROR] Verifier execution was interrupted\n".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            if (proc != null && proc.isAlive()) killProcessTree(proc);
            output.append(("[ERROR] Failed to execute verifier: " + e.getMessage() + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return new ProcessRun(exitCode, output.asUtf8());
    }

    private static void drainProcessOutput(InputStream stream, BoundedOutput output) {
        byte[] buffer = new byte[8192];
        try (InputStream in = stream) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) output.append(buffer, 0, read);
            }
        } catch (Exception ignored) {
            // Closing the stream while terminating a timed-out process is expected.
        }
    }

    private static void killProcessTree(Process proc) {
        try {
            List<ProcessHandle> descendants = proc.descendants().toList();
            Collections.reverse(descendants);
            descendants.forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {}
        try {
            proc.destroyForcibly();
            proc.waitFor(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
    }

    private static String readUtf8Bounded(Path path, int maxBytes) throws Exception {
        long size = Files.size(path);
        if (size > maxBytes) {
            throw new IllegalArgumentException("Verifier report exceeds " + maxBytes + " bytes");
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static final class BoundedOutput {
        private final int maxBytes;
        private final ByteArrayOutputStream kept;
        private long totalBytes;

        private BoundedOutput(int maxBytes) {
            this.maxBytes = maxBytes;
            this.kept = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        }

        private synchronized void append(byte[] bytes) {
            append(bytes, 0, bytes.length);
        }

        private synchronized void append(byte[] bytes, int offset, int length) {
            totalBytes += length;
            int remaining = maxBytes - kept.size();
            if (remaining > 0) kept.write(bytes, offset, Math.min(remaining, length));
        }

        private synchronized String asUtf8() {
            String value = kept.toString(StandardCharsets.UTF_8);
            if (totalBytes > kept.size()) {
                value += "\n[TRUNCATED] Verifier output limited to " + maxBytes
                        + " bytes (observed " + totalBytes + " bytes)\n";
            }
            return value;
        }
    }

    private record ProcessRun(int exitCode, String output) {}
}
