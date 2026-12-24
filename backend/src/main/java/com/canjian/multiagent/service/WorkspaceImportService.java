package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.CreateRunRequest;
import com.canjian.multiagent.model.*;
import com.canjian.multiagent.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class WorkspaceImportService {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceImportService.class);

    private static final Pattern FINDING_HEADER = Pattern.compile("^#{2,3}\\s+((?:VULN|ZDAY|CHAIN)-\\d+)\\s*[:：]\\s*(.+)$");
    private static final Pattern TABLE_ROW = Pattern.compile("^\\|\\s*([^|]+?)\\s*\\|\\s*([^|]+?)\\s*\\|$");
    private static final Pattern CVSS_NUM = Pattern.compile("(\\d+\\.\\d+)");
    private static final Pattern CMD_DONE = Pattern.compile("\\[完成\\]\\s+Agent\\s+(\\d+)");

    private final SkillRegistryService skillRegistry;
    private final GeoLocationService geoLocationService;
    private final OrchestratorService orchestratorService;
    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final AgentTaskExecutionRepository agentTaskRepo;
    private final LedgerCellRepository ledgerRepo;
    private final VerifierExecutionRepository verifierRepo;
    private final RealtimeEventService realtimeEvents;
    private final ObjectMapper objectMapper;

    public WorkspaceImportService(
            SkillRegistryService skillRegistry,
            GeoLocationService geoLocationService,
            OrchestratorService orchestratorService,
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            AgentTaskExecutionRepository agentTaskRepo,
            LedgerCellRepository ledgerRepo,
            VerifierExecutionRepository verifierRepo,
            RealtimeEventService realtimeEvents,
            ObjectMapper objectMapper
    ) {
        this.skillRegistry = skillRegistry;
        this.geoLocationService = geoLocationService;
        this.orchestratorService = orchestratorService;
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.agentTaskRepo = agentTaskRepo;
        this.ledgerRepo = ledgerRepo;
        this.verifierRepo = verifierRepo;
        this.realtimeEvents = realtimeEvents;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AssessmentRun importWorkspace(String workspaceDir, String runName, String regionKey, String targetUrlOverride) {
        Path dir = Path.of(workspaceDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException("Workspace directory does not exist: " + dir);
        }

        String detectedUrl = targetUrlOverride;
        if (detectedUrl == null || detectedUrl.isBlank()) {
            detectedUrl = detectTargetUrl(dir).orElseThrow(() -> new IllegalArgumentException(
                    "Target URL is required because no authorized target URL could be detected in the workspace"));
        }
        String finalName = (runName != null && !runName.isBlank()) ? runName : "导入工作区: " + dir.getFileName();

        CreateRunRequest req = new CreateRunRequest(
                finalName,
                detectedUrl,
                null,
                regionKey != null ? regionKey : "CN-SH",
                null, null, null, null, null, null,
                null, false,
                null, // Importing a workspace does not establish authorization.
                detectedUrl,
                List.of("https", "cloud", "aws", "serverless", "llm"),
                "从本地 pentest-skill 工作区导入: " + dir + "；目标 URL 仅为导入线索，授权引用尚未核实"
        );

        AssessmentRun run = orchestratorService.createRun(req);
        run.setSampleData(false);
        run.setWorkspacePath(dir.toString());
        run = runRepo.save(run);

        int importedFindings = parseFindingFiles(dir, run);
        int importedLedger = parseLedgerFile(dir, run);
        parseVerifierReport(dir, run);
        syncAgentStatusFromCommanderLog(dir, run);

        log.info("Imported workspace {}: {} findings, {} ledger cells", dir, importedFindings, importedLedger);
        realtimeEvents.broadcast("run-updated", Map.of(
                "runId", run.getId(),
                "action", "imported",
                "findings", importedFindings,
                "ledgerCells", importedLedger
        ));
        return run;
    }

    private Optional<String> detectTargetUrl(Path dir) {
        for (String candidate : List.of("00-target-authorization.md", "02-recon-report.md", "recon-report.md")) {
            Path p = dir.resolve(candidate);
            if (Files.isRegularFile(p)) {
                try {
                    String content = Files.readString(p, StandardCharsets.UTF_8);
                    Matcher m = Pattern.compile("https?://[A-Za-z0-9._:-]+").matcher(content);
                    if (m.find()) return Optional.of(m.group());
                } catch (IOException ignored) {}
            }
        }
        return Optional.empty();
    }

    private int parseFindingFiles(Path dir, AssessmentRun run) {
        Set<String> seenCodes = new HashSet<>();
        List<SecurityFinding> findings = new ArrayList<>();

        try (Stream<Path> files = Files.list(dir)) {
            List<Path> mdFiles = files
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.endsWith(".md") && (n.contains("findings") || n.contains("zerodays"));
                    })
                    .sorted()
                    .toList();

            for (Path md : mdFiles) {
                parseSingleFindingMarkdown(md, run, seenCodes, findings);
            }
        } catch (IOException e) {
            log.warn("Error scanning findings in {}", dir, e);
        }

        if (!findings.isEmpty()) {
            findingRepo.saveAll(findings);
        }
        return findings.size();
    }

    private void parseSingleFindingMarkdown(Path file, AssessmentRun run, Set<String> seenCodes, List<SecurityFinding> out) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            Integer fileAgentId = extractFrontmatterAgent(lines);
            String fileTargetUrl = extractFrontmatterField(lines, "target_url").orElse(run.getTargetUrl());

            SecurityFinding current = null;
            StringBuilder descBuf = new StringBuilder();

            for (String line : lines) {
                Matcher hm = FINDING_HEADER.matcher(line.trim());
                if (hm.find()) {
                    if (current != null) {
                        finalizeParsedFinding(current, descBuf, run);
                        out.add(current);
                    }
                    String code = hm.group(1).trim();
                    if (seenCodes.contains(code)) {
                        current = null;
                        descBuf.setLength(0);
                        continue;
                    }
                    seenCodes.add(code);
                    current = new SecurityFinding();
                    current.setRunId(run.getId());
                    current.setRunCode(run.getRunCode());
                    current.setRunName(run.getName());
                    current.setFindingCode(code);
                    current.setCategory(code.split("-")[0]);
                    current.setTitle(hm.group(2).trim());
                    current.setTargetUrl(fileTargetUrl);
                    current.setAgentId(fileAgentId);
                    if (fileAgentId != null) {
                        final SecurityFinding targetFinding = current;
                        skillRegistry.getAgent(fileAgentId).ifPresent(a -> {
                            targetFinding.setAgentCode(a.code());
                            targetFinding.setAgentTeam(a.team());
                        });
                    }
                    current.setCountryCode(run.getCountryCode());
                    current.setCountryName(run.getCountryName());
                    current.setProvince(run.getProvince());
                    current.setCity(run.getCity());
                    current.setRegionName(run.getRegionName());
                    current.setLatitude(run.getLatitude());
                    current.setLongitude(run.getLongitude());
                    current.setTargetIp(run.getTargetIp());
                    current.setSeverity(code.startsWith("CHAIN") || code.startsWith("ZDAY") ? "CRITICAL" : "HIGH");
                    current.setStatus("CONFIRMED");
                    // Workspace text is untrusted evidence, not an authenticated QA decision.
                    current.setQaStatus("PENDING");
                    descBuf.setLength(0);
                    continue;
                }

                if (current == null) continue;

                Matcher tm = TABLE_ROW.matcher(line.trim());
                if (tm.find()) {
                    String key = tm.group(1).trim().toLowerCase();
                    String val = tm.group(2).trim();
                    if (key.contains("漏洞类")) {
                        current.setVulnClassId(val.split("\\s+")[0]);
                    } else if (key.contains("严重性") || key.contains("severity")) {
                        current.setSeverity(normalizeSeverity(val));
                    } else if (key.contains("cvss")) {
                        Matcher cm = CVSS_NUM.matcher(val);
                        if (cm.find()) current.setCvssScore(Double.parseDouble(cm.group(1)));
                    } else if (key.equals("cwe")) {
                        current.setCweId(val);
                    } else if (key.contains("端点") || key.contains("影响位置")) {
                        if (val.startsWith("http")) {
                            current.setTargetUrl(val);
                            current.setEndpoint(extractPath(val));
                        } else {
                            String ep = val.replace("`", "").trim();
                            current.setEndpoint(ep);
                            current.setTargetUrl(combineUrl(fileTargetUrl, ep));
                        }
                    } else if (key.contains("参数")) {
                        current.setParamName(val);
                        if (val.contains("[") && val.contains("]")) {
                            current.setParamType(val.substring(val.indexOf('[') + 1, val.indexOf(']')));
                        }
                    } else if (key.contains("验证状态")) {
                        if (val.toUpperCase().contains("NOT-AFFECTED")) {
                            current.setStatus("FALSE_POSITIVE");
                        } else if (val.toUpperCase().contains("UNVERIFIED")) {
                            current.setStatus("UNVERIFIED");
                        } else {
                            current.setStatus("CONFIRMED");
                        }
                    }
                } else if (line.trim().startsWith("**影响**")) {
                    current.setImpact(line.trim().replace("**影响**:", "").replace("**影响**：", "").trim());
                } else if (line.trim().startsWith("CVSS:")) {
                    Matcher cm = CVSS_NUM.matcher(line);
                    if (cm.find()) current.setCvssScore(Double.parseDouble(cm.group(1)));
                } else if (!line.trim().startsWith("---") && !line.trim().isEmpty()) {
                    if (descBuf.length() < 1200) {
                        descBuf.append(line).append("\n");
                    }
                }
            }
            if (current != null) {
                finalizeParsedFinding(current, descBuf, run);
                out.add(current);
            }
        } catch (IOException ignored) {}
    }

    private void finalizeParsedFinding(SecurityFinding f, StringBuilder desc, AssessmentRun run) {
        if (f.getEndpoint() == null || f.getEndpoint().isBlank()) {
            Matcher em = Pattern.compile("(/[A-Za-z0-9_./:{}-]+)").matcher(f.getTitle());
            if (em.find()) {
                f.setEndpoint(em.group(1));
                f.setTargetUrl(combineUrl(f.getTargetUrl(), em.group(1)));
            } else {
                f.setEndpoint("/");
            }
        }
        if (f.getVulnClassId() != null) {
            skillRegistry.getVulnClass(f.getVulnClassId()).ifPresent(vc -> f.setVulnClassName(vc.name()));
        } else {
            f.setVulnClassId(inferVulnClass(f.getTitle()));
            skillRegistry.getVulnClass(f.getVulnClassId()).ifPresent(vc -> f.setVulnClassName(vc.name()));
        }
        if (f.getCvssScore() == null) {
            f.setCvssScore(defaultCvss(f.getSeverity()));
        }
        if (f.getHttpMethod() == null) {
            f.setHttpMethod(f.getParamType() != null && f.getParamType().startsWith("POST") ? "POST" : "GET");
        }
        f.setDescription(desc.toString().trim());
        f.setRemediation("依据 OWASP 最小权限与输入输出编码规范修复，完成后执行 T6.5 regression_runner.py 回归验证。");
        f.setEvidencePaths("evidence/" + f.getFindingCode() + "/");
    }

    private int parseLedgerFile(Path dir, AssessmentRun run) {
        Path ledgerFile = dir.resolve("ledger.json");
        if (!Files.isRegularFile(ledgerFile)) return 0;
        try {
            JsonNode root = objectMapper.readTree(Files.readString(ledgerFile, StandardCharsets.UTF_8));
            List<LedgerCell> cells = new ArrayList<>();
            for (JsonNode c : root.path("cells")) {
                LedgerCell cell = new LedgerCell();
                cell.setRunId(run.getId());
                cell.setCellId(c.path("id").asText());
                cell.setEndpoint(c.path("endpoint").asText("/"));
                cell.setVulnClass(c.path("vuln_class").asText("S01"));
                cell.setParamType(c.path("param_type").asText("GET"));
                cell.setScope(c.path("scope").asText("external"));
                cell.setStatus(c.path("status").asText("OPEN"));
                cell.setEncodingsRequired(c.path("encodings_required").asInt(40));
                cell.setEncodingsTested(c.path("encodings_tested").asInt(0));
                cell.setResult(c.path("result").isNull() ? null : c.path("result").asText());
                cell.setEvidencePath(c.path("evidence").isNull() ? null : c.path("evidence").asText());
                cell.setAgentRef(c.path("agent").asText("3"));
                cell.setNote(c.path("note").isNull() ? null : c.path("note").asText());
                cells.add(cell);
            }
            ledgerRepo.saveAll(cells);
            return cells.size();
        } catch (Exception e) {
            log.warn("Failed to parse ledger.json in {}", dir, e);
            return 0;
        }
    }

    private void parseVerifierReport(Path dir, AssessmentRun run) {
        Path report = dir.resolve("verifier-report.json");
        if (!Files.isRegularFile(report)) return;
        try {
            String raw = Files.readString(report, StandardCharsets.UTF_8);
            JsonNode root = objectMapper.readTree(raw);
            VerifierExecution exec = new VerifierExecution();
            exec.setRunId(run.getId());
            exec.setStage(root.path("stage").asText("pre-report"));
            exec.setOverallPass(root.path("pass").asBoolean(false));
            exec.setTotalSteps(root.path("total_steps").asInt(0));
            exec.setPassedSteps(root.path("passed_steps").asInt(0));
            exec.setExitCode(exec.isOverallPass() ? 0 : 2);
            exec.setResultsJson(root.path("results").toString());
            exec.setStdoutLog("Imported from " + report);
            verifierRepo.save(exec);
        } catch (Exception ignored) {}
    }

    private void syncAgentStatusFromCommanderLog(Path dir, AssessmentRun run) {
        Path cmdLog = Files.exists(dir.resolve("01-commander-log.md"))
                ? dir.resolve("01-commander-log.md")
                : dir.resolve("commander-log.md");
        if (!Files.isRegularFile(cmdLog)) return;
        try {
            Set<Integer> completedIds = new HashSet<>();
            for (String line : Files.readAllLines(cmdLog, StandardCharsets.UTF_8)) {
                Matcher m = CMD_DONE.matcher(line);
                if (m.find()) {
                    completedIds.add(Integer.parseInt(m.group(1)));
                }
            }
            if (completedIds.isEmpty()) return;
            List<AgentTaskExecution> tasks = agentTaskRepo.findByRunIdOrderByAgentIdAsc(run.getId());
            Instant now = Instant.now();
            for (AgentTaskExecution t : tasks) {
                if (completedIds.contains(t.getAgentId())) {
                    t.setActivated(true);
                    t.setStatus("COMPLETED");
                    t.setStartedAt(now.minusSeconds(1800));
                    t.setFinishedAt(now.minusSeconds(600));
                    t.setDurationSeconds(1200L);
                    t.setAttemptCount(1);
                }
            }
            agentTaskRepo.saveAll(tasks);
            orchestratorService.recomputeDagReadinessAndPhase(run);
        } catch (IOException ignored) {}
    }

    private Integer extractFrontmatterAgent(List<String> lines) {
        Optional<String> raw = extractFrontmatterField(lines, "agent");
        if (raw.isEmpty()) return null;
        String val = raw.get().trim().toUpperCase();
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return switch (val) {
                case "19A" -> 19;
                case "19B" -> 20;
                case "9A" -> 21;
                case "9B" -> 22;
                case "9C" -> 23;
                case "7A" -> 13;
                case "7B" -> 14;
                case "7C" -> 15;
                case "7D" -> 16;
                case "7E" -> 17;
                case "7F" -> 18;
                default -> null;
            };
        }
    }

    private Optional<String> extractFrontmatterField(List<String> lines, String field) {
        boolean inFm = false;
        for (int i = 0; i < Math.min(lines.size(), 30); i++) {
            String l = lines.get(i).trim();
            if (i == 0 && l.equals("---")) {
                inFm = true;
                continue;
            }
            if (inFm && l.equals("---")) break;
            if (inFm && l.startsWith(field + ":")) {
                return Optional.of(l.substring(field.length() + 1).trim());
            }
        }
        return Optional.empty();
    }

    private String normalizeSeverity(String raw) {
        String s = raw == null ? "" : raw.toUpperCase();
        if (s.contains("CRITICAL") || s.contains("严重")) return "CRITICAL";
        if (s.contains("HIGH") || s.contains("高")) return "HIGH";
        if (s.contains("MEDIUM") || s.contains("中")) return "MEDIUM";
        if (s.contains("LOW") || s.contains("低")) return "LOW";
        if (s.contains("INFO") || s.contains("提示")) return "INFO";
        return "MEDIUM";
    }

    private String inferVulnClass(String title) {
        String t = title.toLowerCase();
        if (t.contains("sql")) return "S01";
        if (t.contains("ssrf")) return "S10";
        if (t.contains("路径") || t.contains("traversal")) return "S03";
        if (t.contains("xss")) return "C01";
        if (t.contains("jwt")) return "A09";
        if (t.contains("反序列化") || t.contains("gadget")) return "A01";
        if (t.contains("llm") || t.contains("prompt")) return "AI01";
        if (t.contains("idor") || t.contains("越权")) return "S07";
        return "S13";
    }

    private double defaultCvss(String severity) {
        return switch (severity) {
            case "CRITICAL" -> 9.4;
            case "HIGH" -> 7.8;
            case "MEDIUM" -> 5.8;
            case "LOW" -> 3.4;
            default -> 1.5;
        };
    }

    private String combineUrl(String base, String endpoint) {
        if (endpoint == null || endpoint.isBlank()) return base;
        if (endpoint.startsWith("http")) return endpoint;
        String cleanBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        String cleanEp = endpoint.startsWith("/") ? endpoint : "/" + endpoint;
        return cleanBase + cleanEp;
    }

    private String extractPath(String url) {
        try {
            String path = java.net.URI.create(url).getPath();
            return (path == null || path.isBlank()) ? "/" : path;
        } catch (Exception e) {
            return "/";
        }
    }
}
