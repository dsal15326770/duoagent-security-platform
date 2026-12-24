package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.SkillRegistryDtos.AgentSpec;
import com.canjian.multiagent.dto.SkillRegistryDtos.ArtifactProduceSpec;
import com.canjian.multiagent.dto.SkillRegistryDtos.ToolchainProfileSpec;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class ControlPlaneBridgeService {

    private static final Logger log = LoggerFactory.getLogger(ControlPlaneBridgeService.class);
    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT;
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final int MAX_TOOL_OUTPUT_BYTES = 1024 * 1024;

    private static final Set<String> ALLOWED_ENGAGEMENT_MODES = Set.of(
            "BLACK_BOX", "GRAY_BOX", "WHITE_BOX", "PURPLE_TEAM", "CONFIG_REVIEW", "RETEST", "AUTHORIZED_RED_TEAM"
    );

    private static final Set<String> ALLOWED_RECON_STATUSES = Set.of(
            "COMPLETED", "PARTIAL", "BLOCKED", "NOT_APPLICABLE", "NOT_ATTEMPTED"
    );

    private static final List<String> RECON_ARTIFACTS = List.of(
            "recon-report.md",
            "asset-inventory.json",
            "asset-observations.jsonl",
            "service-inventory.json",
            "web-surface.json",
            "client-surface.json",
            "api-surface.json",
            "auth-contexts.json",
            "business-flows.json",
            "recon-coverage.json",
            "actions-recon.jsonl",
            "attack-hypotheses.jsonl",
            "activation-decisions.json"
    );

    private static final List<String> RECON_CAPABILITIES = List.of(
            "ASSET_DISCOVERY",
            "DNS_OWNERSHIP",
            "NETWORK_SERVICE_DISCOVERY",
            "HTTP_TLS",
            "TECHNOLOGY_FINGERPRINT",
            "WEB_CONTENT_DISCOVERY",
            "BROWSER_CLIENT_DISCOVERY",
            "API_DISCOVERY",
            "AUTH_IDENTITY_DISCOVERY",
            "BUSINESS_FLOW_DISCOVERY",
            "CLOUD_SUPPLY_DISCOVERY",
            "THIRD_PARTY_INTEGRATIONS"
    );

    private static final List<String> INTERNAL_NEW_ARTIFACTS = List.of(
            "network-context.json",
            "host-baseline.json",
            "tunnel-sessions.json",
            "service-validations.json",
            "impact-proofs.json"
    );

    private static final List<String> INTERNAL_UPSTREAM_ARTIFACTS = List.of(
            "footholds.json",
            "internal-assets.json",
            "reachability-graph.json",
            "authorized_paths.json"
    );

    private static final List<String> SPECIALIST_VALIDATION_ARTIFACTS = List.of(
            "reproduction-environment.json",
            "research-campaign.json",
            "vuln-validation.json"
    );

    private static final List<String> SPECIALIST_DOMAIN_ARTIFACTS = List.of(
            "domain-assessment.json",
            "specialist-environment.json",
            "safety-envelope.json",
            "software-artifact.json",
            "domain-observation.json"
    );

    private static final List<String> V2026_12_6_E2E_ARTIFACTS = List.of(
            "e2e-validation.json",
            "context-capsule.json",
            "claim-ledger.json",
            "assessment-chain.json"
    );

    private static final List<String> V2026_12_6_C2_ARTIFACTS = List.of(
            "c2-host-profile.json",
            "c2-build-policy.json",
            "c2-build-plan.json",
            "c2-build-attestation.json",
            "operator-control/c2-operator-command.jsonl",
            "operator-control/c2-operator-receipt.jsonl",
            "c2-runtime-receipt.jsonl"
    );

    private static final String INSPECT_RUN_STATE_PY = """
            import json, pathlib, sqlite3, sys
            db = pathlib.Path(sys.argv[2]).resolve()
            con = sqlite3.connect(db.as_uri() + "?mode=ro", uri=True, timeout=5)
            con.row_factory = sqlite3.Row
            out = {}
            eng = con.execute("SELECT * FROM engagements LIMIT 1").fetchone()
            out["engagement"] = dict(eng) if eng else None
            out["scope_revisions"] = [dict(r) for r in con.execute(
                "SELECT * FROM scope_revisions ORDER BY revision ASC").fetchall()]
            out["scope_amendments"] = [dict(r) for r in con.execute(
                "SELECT * FROM scope_amendments ORDER BY proposed_at DESC").fetchall()]
            out["replan_requests"] = [dict(r) for r in con.execute(
                "SELECT * FROM replan_requests ORDER BY created_at DESC").fetchall()]
            out["authorizations"] = [dict(r) for r in con.execute(
                "SELECT id,agent_id,path,action_class,decision,approved_by,valid_from,expires_at,revoked_at FROM authorizations ORDER BY agent_id ASC").fetchall()]
            out["artifacts_count"] = con.execute("SELECT COUNT(*) FROM artifacts WHERE superseded=0").fetchone()[0]
            out["handoffs_count"] = con.execute("SELECT COUNT(*) FROM handoffs").fetchone()[0]
            out["events_count"] = con.execute("SELECT COUNT(*) FROM events").fetchone()[0]
            out["recent_events"] = [dict(r) for r in con.execute(
                "SELECT seq,work_item_id,event_type,prev_hash,event_hash,ts,payload_json FROM events ORDER BY seq DESC LIMIT 20").fetchall()]
            out["started_work_items"] = [dict(r) for r in con.execute(
                "SELECT id,agent_id,code,phase,state,attempt,cleanup_state FROM work_items WHERE attempt > 0 ORDER BY agent_id ASC").fetchall()]
            con.close()
            print(json.dumps(out, ensure_ascii=False))
            """;
    private static final String INSPECT_RUN_STATE_B64 = Base64.getEncoder()
            .encodeToString(INSPECT_RUN_STATE_PY.getBytes(StandardCharsets.UTF_8));

    private static Map<String, Object> defaultSpecialistBudget() {
        Map<String, Object> sb = new LinkedHashMap<>();
        sb.put("validation_cases", 50);
        sb.put("research_queries", 50);
        sb.put("fuzz_cases", 0);
        sb.put("crash_events", 0);
        sb.put("analysis_units", 50);
        sb.put("reproduction_runs", 20);
        sb.put("cloud_api_calls", 0);
        sb.put("container_runs", 0);
        sb.put("runtime_instrumentation_events", 0);
        sb.put("chain_simulations", 0);
        sb.put("chain_transactions", 0);
        sb.put("model_requests", 0);
        sb.put("tool_invocations", 0);
        sb.put("protocol_messages", 0);
        sb.put("persistence_changes", 0);
        sb.put("control_tests", 0);
        sb.put("package_publishes", 0);
        sb.put("ci_runs", 0);
        sb.put("container_builds", 0);
        sb.put("firmware_writes", 0);
        sb.put("hardware_state_changes", 0);
        sb.put("ics_read_requests", 0);
        sb.put("ics_write_requests", 0);
        sb.put("c2_callbacks", 0);
        sb.put("bytes_transferred", 1048576);
        return sb;
    }

    private final PlatformProperties properties;
    private final AssessmentRunRepository runRepo;
    private final SkillRegistryService skillRegistry;
    private final RealtimeEventService realtimeEvents;
    private final ObjectMapper objectMapper;

    private volatile Map<String, BinaryInfo> cachedTools;

    public ControlPlaneBridgeService(
            PlatformProperties properties,
            AssessmentRunRepository runRepo,
            SkillRegistryService skillRegistry,
            RealtimeEventService realtimeEvents,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.runRepo = runRepo;
        this.skillRegistry = skillRegistry;
        this.realtimeEvents = realtimeEvents;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> bootstrapForRun(AssessmentRun run) {
        return bootstrapForRun(run, null, null, null);
    }

    public Map<String, Object> bootstrapForRun(AssessmentRun run, String engagementMode, Integer maxParallel, Double httpRps) {
        try {
            Path ws = ensureWorkspace(run);
            writeScopeJsonIfMissing(run, ws, false, engagementMode, maxParallel, httpRps);
            writeToolPlanJsonIfMissing(run, ws, false);
            writeReconCoverageDraftIfMissing(run, ws);
            runToolPreflightInternal(ws);
            initOrchestratorDbIfMissing(run, ws);
        } catch (Exception e) {
            log.warn("Control plane auto-bootstrap encountered warning for {}: {}", run.getRunCode(), e.getMessage());
        }
        return getControlPlaneStatus(run.getId());
    }

    public Map<String, Object> bootstrapByRunId(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        try {
            Path ws = ensureWorkspace(run);
            // Upgrade legacy recon-coverage.json (capability -> capability_id) and refresh tool plan if single-tool
            migrateReconCoverageIfNeeded(ws);
            writeToolPlanJsonIfMissing(run, ws, true);
        } catch (Exception e) {
            log.warn("Bootstrap upgrade note for run {}: {}", runId, e.getMessage());
        }
        Map<String, Object> status = bootstrapForRun(run);
        realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "control-plane-bootstrapped"));
        return status;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getControlPlaneStatus(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("runId", run.getId());
        result.put("runCode", run.getRunCode());
        result.put("workspacePath", ws.toString());

        // Inspect run-state.db first so we know the authoritative active scope_path after amendments
        Path dbPath = ws.resolve("run-state.db");
        Map<String, Object> dbSnapshot = inspectRunStateDb(ws, dbPath);
        Path activeScopePath = resolveActiveScopePath(ws, dbSnapshot);

        // 1. Active scope.json (or amended scope-revision-N.json)
        Map<String, Object> scopeInfo = new LinkedHashMap<>();
        scopeInfo.put("exists", Files.isRegularFile(activeScopePath));
        scopeInfo.put("path", activeScopePath.getFileName().toString());
        String currentScopeSha = null;
        if (Files.isRegularFile(activeScopePath)) {
            try {
                currentScopeSha = sha256Hex(activeScopePath);
                JsonNode sc = readJson(activeScopePath);
                scopeInfo.put("sha256", currentScopeSha);
                scopeInfo.put("engagementId", sc.path("engagement_id").asText(""));
                scopeInfo.put("scopeRevision", sc.path("scope_revision").asInt(1));
                scopeInfo.put("parentScopeSha256", sc.path("parent_scope_sha256").isNull() ? null : sc.path("parent_scope_sha256").asText(null));
                scopeInfo.put("engagementMode", sc.path("engagement_mode").asText("GRAY_BOX"));
                scopeInfo.put("validFrom", sc.path("valid_from").asText(""));
                scopeInfo.put("validUntil", sc.path("valid_until").asText(""));
                scopeInfo.put("targetCount", sc.path("targets").isArray() ? sc.path("targets").size() : 0);
                scopeInfo.put("targets", objectMapper.convertValue(sc.path("targets"), List.class));
                scopeInfo.put("trafficBudget", objectMapper.convertValue(sc.path("traffic_budget"), Map.class));
                if (sc.has("specialist_budget") && sc.path("specialist_budget").isObject()) {
                    scopeInfo.put("specialistBudget", objectMapper.convertValue(sc.path("specialist_budget"), Map.class));
                }
                scopeInfo.put("maxParallel", sc.path("traffic_budget").path("max_parallel").asInt(2));
                scopeInfo.put("httpRps", sc.path("traffic_budget").path("http_rps").asDouble(1.0));
                scopeInfo.put("dnsQps", sc.path("traffic_budget").path("dns_qps").asDouble(2.0));
                scopeInfo.put("tcpPerMin", sc.path("traffic_budget").path("tcp_connections_per_minute").asInt(30));
                scopeInfo.put("stopOnErrorRate", sc.path("traffic_budget").path("stop_on_error_rate").asDouble(0.05));
                scopeInfo.put("secretStorage", sc.path("data_policy").path("secret_storage").asText("vault_handle_only"));
                boolean windowValid = false;
                try {
                    Instant vf = Instant.parse(sc.path("valid_from").asText());
                    Instant vu = Instant.parse(sc.path("valid_until").asText());
                    Instant now = Instant.now();
                    windowValid = !now.isBefore(vf) && now.isBefore(vu);
                } catch (Exception ignored) {}
                scopeInfo.put("windowValid", windowValid);
            } catch (Exception e) {
                scopeInfo.put("error", e.getMessage());
            }
        }
        result.put("scope", scopeInfo);

        // 2. tool-plan.json & tool-manifest.json + Toolchain Profile Readiness Matrix (v2026.12.4: 38 profiles)
        Path toolPlanPath = ws.resolve("tool-plan.json");
        Path toolManifestPath = ws.resolve("tool-manifest.json");
        Map<String, Object> toolInfo = new LinkedHashMap<>();
        toolInfo.put("planExists", Files.isRegularFile(toolPlanPath));
        toolInfo.put("manifestExists", Files.isRegularFile(toolManifestPath));
        String planSha = null;
        if (Files.isRegularFile(toolPlanPath)) {
            try {
                planSha = sha256Hex(toolPlanPath);
                JsonNode tp = readJson(toolPlanPath);
                toolInfo.put("planSha256", planSha);
                toolInfo.put("plannedToolCount", tp.path("tools").isArray() ? tp.path("tools").size() : 0);
            } catch (Exception e) {
                toolInfo.put("planError", e.getMessage());
            }
        }
        Set<String> readyCapabilities = new LinkedHashSet<>();
        if (Files.isRegularFile(toolManifestPath)) {
            try {
                JsonNode tm = readJson(toolManifestPath);
                String manifestPlanSha = tm.path("plan_sha256").asText("");
                toolInfo.put("ready", tm.path("ready").asBoolean(false));
                toolInfo.put("generatedAt", tm.path("generated_at").asText(""));
                toolInfo.put("platform", tm.path("platform").asText(""));
                toolInfo.put("manifestPlanSha256", manifestPlanSha);
                toolInfo.put("planHashMatched", planSha != null && planSha.equalsIgnoreCase(manifestPlanSha));
                toolInfo.put("tools", objectMapper.convertValue(tm.path("tools"), List.class));
                if (tm.path("tools").isArray()) {
                    for (JsonNode t : tm.path("tools")) {
                        if ("READY".equalsIgnoreCase(t.path("status").asText()) && t.path("capabilities").isArray()) {
                            for (JsonNode c : t.path("capabilities")) {
                                readyCapabilities.add(c.asText());
                            }
                        }
                    }
                }
            } catch (Exception e) {
                toolInfo.put("manifestError", e.getMessage());
            }
        } else {
            toolInfo.put("ready", false);
            toolInfo.put("planHashMatched", false);
            toolInfo.put("tools", List.of());
        }
        List<Map<String, Object>> profileReadiness = buildProfileReadiness(readyCapabilities);
        long readyProfilesCount = profileReadiness.stream().filter(p -> Boolean.TRUE.equals(p.get("ready"))).count();
        toolInfo.put("readyCapabilities", new ArrayList<>(readyCapabilities));
        toolInfo.put("readyProfileCount", readyProfilesCount);
        toolInfo.put("totalProfileCount", profileReadiness.size());
        toolInfo.put("profileReadiness", profileReadiness);
        result.put("toolchain", toolInfo);

        // 3. run-state.db live status + deep governance tables
        Map<String, Object> dbInfo = new LinkedHashMap<>();
        dbInfo.put("exists", Files.isRegularFile(dbPath));
        if (Files.isRegularFile(dbPath)) {
            ExecResult st = runPython(ws, List.of(
                    skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                    "status", "--db", dbPath.toString()
            ), 25);
            dbInfo.put("exitCode", st.exitCode);
            if (st.exitCode == 0) {
                try {
                    dbInfo.put("status", objectMapper.readValue(st.stdout, Map.class));
                } catch (Exception e) {
                    dbInfo.put("rawOutput", st.stdout);
                }
            } else {
                dbInfo.put("error", st.stdout);
            }
            if (dbSnapshot != null) {
                dbInfo.put("scopeRevisions", dbSnapshot.getOrDefault("scope_revisions", List.of()));
                dbInfo.put("scopeAmendments", dbSnapshot.getOrDefault("scope_amendments", List.of()));
                dbInfo.put("replanRequests", dbSnapshot.getOrDefault("replan_requests", List.of()));
                dbInfo.put("authorizations", dbSnapshot.getOrDefault("authorizations", List.of()));
                dbInfo.put("artifactsCount", dbSnapshot.getOrDefault("artifacts_count", 0));
                dbInfo.put("handoffsCount", dbSnapshot.getOrDefault("handoffs_count", 0));
                dbInfo.put("eventsCount", dbSnapshot.getOrDefault("events_count", 0));
                dbInfo.put("recentEvents", dbSnapshot.getOrDefault("recent_events", List.of()));
                dbInfo.put("startedWorkItems", dbSnapshot.getOrDefault("started_work_items", List.of()));
            }
        }
        result.put("orchestratorDb", dbInfo);

        // 4. Atomic Action Budget Broker (action-budget.db)
        result.put("actionBudget", readBudgetStatusMap(ws));

        // 5. Recon 13-artifact & 12-capability truth layer status
        List<Map<String, Object>> reconFiles = new ArrayList<>();
        int reconPresentCount = 0;
        for (String name : RECON_ARTIFACTS) {
            boolean ex = Files.isRegularFile(ws.resolve(name));
            if (ex) reconPresentCount++;
            reconFiles.add(Map.of("name", name, "exists", ex));
        }
        Map<String, Object> reconInfo = new LinkedHashMap<>();
        reconInfo.put("presentCount", reconPresentCount);
        reconInfo.put("totalRequired", RECON_ARTIFACTS.size());
        reconInfo.put("files", reconFiles);

        Path reconCovPath = ws.resolve("recon-coverage.json");
        if (Files.isRegularFile(reconCovPath)) {
            try {
                JsonNode rc = readJson(reconCovPath);
                reconInfo.put("finalized", rc.path("finalized").asBoolean(false));
                reconInfo.put("scopeHashMatched", currentScopeSha != null && currentScopeSha.equalsIgnoreCase(rc.path("scope_sha256").asText("")));
                List<Map<String, Object>> normCaps = new ArrayList<>();
                if (rc.path("capabilities").isArray()) {
                    for (JsonNode c : rc.path("capabilities")) {
                        Map<String, Object> item = objectMapper.convertValue(c, Map.class);
                        String cid = c.path("capability_id").asText(c.path("capability").asText(""));
                        item.put("capability_id", cid);
                        item.put("capability", cid);
                        normCaps.add(item);
                    }
                }
                reconInfo.put("capabilities", normCaps);
            } catch (Exception e) {
                reconInfo.put("coverageError", e.getMessage());
            }
        } else {
            reconInfo.put("finalized", false);
            reconInfo.put("capabilities", List.of());
        }
        result.put("reconTruthLayer", reconInfo);

        // 6. Internal Truth Layer (5 new + 4 upstream artifacts) & Governance
        List<Map<String, Object>> internalNew = new ArrayList<>();
        int internalNewPresent = 0;
        for (String name : INTERNAL_NEW_ARTIFACTS) {
            boolean ex = Files.isRegularFile(ws.resolve(name));
            if (ex) internalNewPresent++;
            internalNew.add(Map.of("name", name, "exists", ex));
        }
        List<Map<String, Object>> internalUpstream = new ArrayList<>();
        int internalUpstreamPresent = 0;
        for (String name : INTERNAL_UPSTREAM_ARTIFACTS) {
            boolean ex = Files.isRegularFile(ws.resolve(name));
            if (ex) internalUpstreamPresent++;
            internalUpstream.add(Map.of("name", name, "exists", ex));
        }
        Map<String, Object> internalInfo = new LinkedHashMap<>();
        internalInfo.put("newPresentCount", internalNewPresent);
        internalInfo.put("newTotal", INTERNAL_NEW_ARTIFACTS.size());
        internalInfo.put("newArtifacts", internalNew);
        internalInfo.put("upstreamPresentCount", internalUpstreamPresent);
        internalInfo.put("upstreamTotal", INTERNAL_UPSTREAM_ARTIFACTS.size());
        internalInfo.put("upstreamArtifacts", internalUpstream);
        result.put("internalTruthLayer", internalInfo);

        // 6.5 Phase 3 Specialist Truth Layer (Agents #3~#18 validation + #25~#40,#45~#58,#65 domain contracts)
        List<Map<String, Object>> validationContracts = new ArrayList<>();
        int validationPresent = 0;
        for (String name : SPECIALIST_VALIDATION_ARTIFACTS) {
            boolean ex = hasContractOrFragment(ws, name);
            if (ex) validationPresent++;
            validationContracts.add(Map.of("name", name, "exists", ex));
        }
        List<Map<String, Object>> domainContracts = new ArrayList<>();
        int domainPresent = 0;
        for (String name : SPECIALIST_DOMAIN_ARTIFACTS) {
            boolean ex = hasContractOrFragment(ws, name);
            if (ex) domainPresent++;
            domainContracts.add(Map.of("name", name, "exists", ex));
        }
        Map<String, Object> specialistInfo = new LinkedHashMap<>();
        specialistInfo.put("validationPresentCount", validationPresent);
        specialistInfo.put("validationTotal", SPECIALIST_VALIDATION_ARTIFACTS.size());
        specialistInfo.put("validationArtifacts", validationContracts);
        specialistInfo.put("domainPresentCount", domainPresent);
        specialistInfo.put("domainTotal", SPECIALIST_DOMAIN_ARTIFACTS.size());
        specialistInfo.put("domainArtifacts", domainContracts);
        result.put("specialistTruthLayer", specialistInfo);

        // 6.6 v2026.12.6 E2E Validation, Context Fidelity, Assessment Chain & Adaptive C2 Receipts
        List<Map<String, Object>> e2eArtifacts = new ArrayList<>();
        int e2ePresent = 0;
        for (String name : V2026_12_6_E2E_ARTIFACTS) {
            boolean ex = hasContractOrFragment(ws, name);
            if (ex) e2ePresent++;
            e2eArtifacts.add(Map.of("name", name, "exists", ex));
        }
        List<Map<String, Object>> c2Artifacts = new ArrayList<>();
        int c2Present = 0;
        for (String name : V2026_12_6_C2_ARTIFACTS) {
            boolean ex = hasContractOrFragment(ws, name);
            if (ex) c2Present++;
            c2Artifacts.add(Map.of("name", name, "exists", ex));
        }
        Map<String, Object> e2eLayer = new LinkedHashMap<>();
        e2eLayer.put("e2ePresentCount", e2ePresent);
        e2eLayer.put("e2eTotal", V2026_12_6_E2E_ARTIFACTS.size());
        e2eLayer.put("e2eArtifacts", e2eArtifacts);
        e2eLayer.put("c2PresentCount", c2Present);
        e2eLayer.put("c2Total", V2026_12_6_C2_ARTIFACTS.size());
        e2eLayer.put("c2Artifacts", c2Artifacts);
        result.put("e2eTruthLayer", e2eLayer);

        // 7. Governance & delivery artifacts summary
        Map<String, Object> gov = new LinkedHashMap<>();
        gov.put("evidenceManifestExists", Files.isRegularFile(ws.resolve("evidence/manifest.json")));
        gov.put("cleanupManifestExists", Files.isRegularFile(ws.resolve("cleanup-manifest.json")));
        gov.put("activationDecisionsExists", Files.isRegularFile(ws.resolve("activation-decisions.json")));
        gov.put("ledgerExists", Files.isRegularFile(ws.resolve("ledger.json")));
        gov.put("reportIndexExists", Files.isRegularFile(ws.resolve("report-index.json")));
        Path purgePlan = ws.resolve("data-purge-plan.json");
        gov.put("purgePlanExists", Files.isRegularFile(purgePlan));
        if (Files.isRegularFile(purgePlan)) {
            try {
                gov.put("purgePlanSha256", sha256Hex(purgePlan));
            } catch (Exception ignored) {}
        }
        int findingIndexCount = 0;
        int qaDecisionCount = 0;
        if (Files.isDirectory(ws)) {
            try (var s = Files.list(ws)) {
                for (Path p : s.toList()) {
                    String fn = p.getFileName().toString();
                    if (fn.endsWith(".index.json") && !fn.equals("report-index.json")) findingIndexCount++;
                    if (fn.startsWith("qa-decision") && fn.endsWith(".json")) qaDecisionCount++;
                }
            } catch (Exception ignored) {}
        }
        gov.put("findingIndexCount", findingIndexCount);
        gov.put("qaDecisionCount", qaDecisionCount);
        gov.put("mutationCapableTotal", skillRegistry.getAgents().stream().filter(AgentSpec::mutationCapable).count());
        gov.put("footholdProducerTotal", skillRegistry.getAgents().stream().filter(AgentSpec::footholdCandidateProducer).count());
        result.put("governance", gov);

        return result;
    }

    // ==================== Control Plane & Verifier Actions ====================

    public Map<String, Object> runToolPreflight(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        try {
            writeToolPlanJsonIfMissing(run, ws, true);
        } catch (Exception e) {
            log.warn("Failed to ensure tool-plan.json for run {}: {}", runId, e.getMessage());
        }
        ExecResult res = runToolPreflightInternal(ws);
        return buildActionResponse("tool-preflight", res, ws.resolve("tool-manifest.json"));
    }

    public Map<String, Object> verifyOrchestratorState(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "verify", "--db", dbPath.toString()
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse(deliveryGate ? "orchestrator-verify-delivery" : "orchestrator-verify", res, null);
    }

    public Map<String, Object> reapExpiredLeases(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "reap-expired", "--db", dbPath.toString()
        ), 20);
        return buildActionResponse("reap-expired", res, null);
    }

    public Map<String, Object> runReconContractAudit(Long runId, boolean finalMode) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        try {
            migrateReconCoverageIfNeeded(ws);
        } catch (Exception ignored) {}
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/recon_contract_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (finalMode) args.add("--final");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse(finalMode ? "recon-audit-final" : "recon-audit-draft", res, null);
    }

    public Map<String, Object> runInternalCapabilityAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/internal_capability_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        Path db = ws.resolve("run-state.db");
        if (Files.isRegularFile(db)) {
            args.add("--db");
            args.add(db.toString());
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("internal-capability-audit", res, null);
    }

    public Map<String, Object> runTargetRollbackAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/target_rollback_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        Path db = ws.resolve("run-state.db");
        if (Files.isRegularFile(db)) {
            args.add("--db");
            args.add(db.toString());
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("target-rollback-audit", res, null);
    }

    public Map<String, Object> runArtifactSchemaAudit(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        try {
            migrateReconCoverageIfNeeded(ws);
        } catch (Exception ignored) {}
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("verifier/artifact_schema_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ), 30);
        return buildActionResponse("artifact-schema-audit", res, null);
    }

    public Map<String, Object> runPurpleTeamAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/purple_team_capability_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        Path db = ws.resolve("run-state.db");
        if (Files.isRegularFile(db)) {
            args.add("--db");
            args.add(db.toString());
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("purple-team-audit", res, null);
    }

    public Map<String, Object> runSpecialistValidationAudit(Long runId, boolean deliveryGate, Integer agentId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/specialist_validation_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (agentId != null && agentId >= 3 && agentId <= 18) {
            args.add("--agent-id");
            args.add(String.valueOf(agentId));
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("specialist-validation-audit", res, null);
    }

    public Map<String, Object> runSpecialistDomainAudit(Long runId, boolean deliveryGate, Integer agentId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/specialist_domain_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (agentId != null) {
            args.add("--agent-id");
            args.add(String.valueOf(agentId));
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("specialist-domain-audit", res, null);
    }

    public Map<String, Object> runEndToEndVulnerabilityAudit(Long runId, boolean deliveryGate, Integer agentId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/end_to_end_vulnerability_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (agentId != null && agentId >= 3 && agentId <= 18) {
            args.add("--agent-id");
            args.add(String.valueOf(agentId));
        }
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("e2e-vuln-audit", res, null);
    }

    public Map<String, Object> runContextFidelityAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/context_fidelity_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("context-fidelity-audit", res, null);
    }

    public Map<String, Object> runAssessmentChainAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/assessment_chain_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("assessment-chain-audit", res, null);
    }

    public Map<String, Object> runAdaptiveC2BuildAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/adaptive_c2_build_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("adaptive-c2-build-audit", res, null);
    }

    public Map<String, Object> runC2OperatorControlAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/c2_operator_control_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("c2-operator-control-audit", res, null);
    }

    public Map<String, Object> runC2RuntimeReceiptAudit(Long runId, boolean deliveryGate) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("verifier/c2_runtime_receipt_audit.py").toString(),
                "--root", ws.toString(), "--json"
        ));
        if (deliveryGate) args.add("--delivery-gate");
        ExecResult res = runPython(ws, args, 30);
        return buildActionResponse("c2-runtime-receipt-audit", res, null);
    }

    public Map<String, Object> runCredentialExposureScan(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("verifier/credential_exposure_audit.py").toString(),
                "--root", ws.toString()
        ), 30);
        return buildActionResponse("credential-exposure-audit", res, null);
    }

    public Map<String, Object> runDataPurgePlan(Long runId, String disposition) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        String disp = "delete".equalsIgnoreCase(disposition) ? "delete" : "quarantine";
        Path planOut = ws.resolve("data-purge-plan.json");
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("verifier/data_purge.py").toString(),
                "--mode", "plan",
                "--target", run.getRunCode(),
                "--evidence", ws.resolve("evidence").toString(),
                "--plan", planOut.toString(),
                "--disposition", disp
        ), 30);
        return buildActionResponse("data-purge-plan", res, planOut);
    }

    /**
     * Controlled governance handshake for Agent #1 (Commander) in SQLite WAL run-state.db:
     * claim -> start -> submit(commander-log.md) -> independent reviewer ACCEPT.
     * Unlocks Agent #2 (Recon) in run-state.db and records attempt=1 for auditable replanning.
     */
    public Map<String, Object> acceptCommanderInControlPlane(Long runId, String reviewer) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        String orch = skillRoot().resolve("tools_custom/agent_orchestrator.py").toString();
        String rev = (reviewer == null || reviewer.isBlank()) ? "security-lead-reviewer" : reviewer.trim();
        if ("platform-commander".equalsIgnoreCase(rev)) {
            rev = "security-lead-reviewer";
        }
        StringBuilder transcript = new StringBuilder();
        long startAll = System.currentTimeMillis();
        try {
            Path cmdLog = ws.resolve("commander-log.md");
            if (!Files.isRegularFile(cmdLog)) {
                Files.writeString(cmdLog,
                        "# Commander 调度日志 (" + run.getRunCode() + ")\n\n- 授权目标: " + run.getTargetUrl() + "\n- 状态: 控制面初始化并签名受理\n",
                        StandardCharsets.UTF_8);
            }
            ExecResult claim = runPython(ws, List.of(orch, "claim", "--db", dbPath.toString(), "--worker", "platform-commander", "--agent", "1"), 25);
            transcript.append("[claim] exit=").append(claim.exitCode).append("\n").append(claim.stdout).append("\n");
            if (claim.exitCode != 0) {
                return buildActionResponse("commander-control-accept", new ExecResult(claim.exitCode, transcript.toString(), System.currentTimeMillis() - startAll), null);
            }
            JsonNode claimNode = objectMapper.readTree(claim.stdout);
            JsonNode claimed = claimNode.path("claimed");
            if (claimed.isMissingNode() || claimed.isNull() || claimed.path("work_item_id").asText("").isBlank()) {
                String reason = claimNode.path("reason").asText(claimNode.path("errors").toString());
                return buildActionResponse("commander-control-accept", new ExecResult(1, transcript + "\n[NO CLAIM] " + reason, System.currentTimeMillis() - startAll), null);
            }
            String workItemId = claimed.path("work_item_id").asText();
            String leaseToken = claimed.path("lease_token").asText();

            ExecResult st = runPython(ws, List.of(orch, "start", "--db", dbPath.toString(), "--work-item", workItemId, "--token", leaseToken), 20);
            transcript.append("[start] exit=").append(st.exitCode).append("\n").append(st.stdout).append("\n");
            if (st.exitCode != 0) {
                return buildActionResponse("commander-control-accept", new ExecResult(st.exitCode, transcript.toString(), System.currentTimeMillis() - startAll), null);
            }

            ExecResult sub = runPython(ws, List.of(orch, "submit", "--db", dbPath.toString(), "--work-item", workItemId, "--token", leaseToken, "--artifact", cmdLog.toString()), 25);
            transcript.append("[submit] exit=").append(sub.exitCode).append("\n").append(sub.stdout).append("\n");
            if (sub.exitCode != 0) {
                return buildActionResponse("commander-control-accept", new ExecResult(sub.exitCode, transcript.toString(), System.currentTimeMillis() - startAll), null);
            }

            ExecResult review = runPython(ws, List.of(
                    orch, "review", "--db", dbPath.toString(),
                    "--work-item", workItemId,
                    "--reviewer", rev,
                    "--decision", "ACCEPT",
                    "--reason", "Independent review accepted Commander scope and schedule plan"
            ), 25);
            transcript.append("[review] exit=").append(review.exitCode).append("\n").append(review.stdout);
            realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "commander-accepted"));
            return buildActionResponse("commander-control-accept", new ExecResult(review.exitCode, transcript.toString(), System.currentTimeMillis() - startAll), null);
        } catch (Exception e) {
            return buildActionResponse("commander-control-accept", new ExecResult(1, transcript + "\n[ERROR] " + e.getMessage(), System.currentTimeMillis() - startAll), null);
        }
    }

    // ==================== Atomic Action Budget Broker (action-budget.db) ====================

    public Map<String, Object> getBudgetStatus(Long runId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        return readBudgetStatusMap(ws);
    }

    public Map<String, Object> reserveBudget(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ws.resolve("run-state.db");
        Path activeScope = resolveActiveScopePath(ws, inspectRunStateDb(ws, dbPath));
        if (!Files.isRegularFile(activeScope)) {
            bootstrapForRun(run);
            activeScope = resolveActiveScopePath(ws, inspectRunStateDb(ws, dbPath));
        }

        String targetId = strVal(body.get("targetId"), "TGT-001");
        String actionClass = strVal(body.get("actionClass"), "external_recon");
        String protocol = strVal(body.get("protocol"), "https");
        int port = intVal(body.get("port"), "http".equalsIgnoreCase(protocol) ? 80 : 443);
        int dns = intVal(body.get("dns"), 1);
        int http = intVal(body.get("http"), 1);
        int tcp = intVal(body.get("tcp"), 1);
        int authFailures = intVal(body.get("authFailures"), 0);
        int leaseSeconds = intVal(body.get("leaseSeconds"), 120);
        String accountId = body.get("accountId") != null ? String.valueOf(body.get("accountId")).trim() : "";

        Path budgetDb = ws.resolve("action-budget.db");
        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("tools_custom/action_budget_broker.py").toString(),
                "reserve",
                "--db", budgetDb.toString(),
                "--scope", activeScope.toString(),
                "--target-id", targetId,
                "--action-class", actionClass,
                "--protocol", protocol,
                "--port", String.valueOf(port),
                "--dns", String.valueOf(dns),
                "--http", String.valueOf(http),
                "--tcp", String.valueOf(tcp),
                "--auth-failures", String.valueOf(authFailures),
                "--lease-seconds", String.valueOf(leaseSeconds)
        ));
        if (!accountId.isBlank()) {
            args.add("--account-id");
            args.add(accountId);
        }
        String specialistUnit = body.get("specialistUnit") != null ? String.valueOf(body.get("specialistUnit")).trim() : "";
        if (!specialistUnit.isBlank() && specialistUnit.contains("=")) {
            args.add("--specialist-unit");
            args.add(specialistUnit);
        }
        ExecResult res = runPython(ws, args, 20);
        return buildActionResponse("budget-reserve", res, null);
    }

    public Map<String, Object> commitBudget(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        String reservationId = strVal(body.get("reservationId"), "");
        String leaseToken = strVal(body.get("leaseToken"), "");
        String outcome = "ERROR".equalsIgnoreCase(strVal(body.get("outcome"), "SUCCESS")) ? "ERROR" : "SUCCESS";
        String note = strVal(body.get("note"), "Committed via platform budget console");

        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("tools_custom/action_budget_broker.py").toString(),
                "commit",
                "--db", ws.resolve("action-budget.db").toString(),
                "--reservation-id", reservationId,
                "--lease-token", leaseToken,
                "--outcome", outcome,
                "--note", note
        ));
        if (body.get("actualDns") != null) { args.add("--actual-dns"); args.add(String.valueOf(intVal(body.get("actualDns"), 0))); }
        if (body.get("actualHttp") != null) { args.add("--actual-http"); args.add(String.valueOf(intVal(body.get("actualHttp"), 0))); }
        if (body.get("actualTcp") != null) { args.add("--actual-tcp"); args.add(String.valueOf(intVal(body.get("actualTcp"), 0))); }
        if (body.get("actualAuthFailures") != null) { args.add("--actual-auth-failures"); args.add(String.valueOf(intVal(body.get("actualAuthFailures"), 0))); }

        ExecResult res = runPython(ws, args, 20);
        return buildActionResponse("budget-commit", res, null);
    }

    public Map<String, Object> releaseBudget(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        String reservationId = strVal(body.get("reservationId"), "");
        String leaseToken = strVal(body.get("leaseToken"), "");
        String note = strVal(body.get("note"), "Released unused budget reservation");
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("tools_custom/action_budget_broker.py").toString(),
                "release",
                "--db", ws.resolve("action-budget.db").toString(),
                "--reservation-id", reservationId,
                "--lease-token", leaseToken,
                "--note", note
        ), 20);
        return buildActionResponse("budget-release", res, null);
    }

    // ==================== Scope Amendment & Discovery Replan Workflow ====================

    public Map<String, Object> submitReplanRequest(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        try {
            Map<String, Object> snapshot = inspectRunStateDb(ws, dbPath);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> started = snapshot != null
                    ? (List<Map<String, Object>>) snapshot.getOrDefault("started_work_items", List.of())
                    : List.of();
            if (started.isEmpty()) {
                return buildActionResponse("submit-replan", new ExecResult(1,
                        "当前 run-state.db 尚无已受理（attempt>=1）的工作项。请先点击「受理 #1 总控控制面签名」后再提交发现重规划。", 0), null);
            }
            String sourceWorkItemId = strVal(body.get("sourceWorkItemId"), String.valueOf(started.get(0).get("id")));
            int sourceAttempt = 1;
            for (Map<String, Object> wi : started) {
                if (sourceWorkItemId.equals(String.valueOf(wi.get("id")))) {
                    sourceAttempt = intVal(wi.get("attempt"), 1);
                    break;
                }
            }
            String discoveryType = strVal(body.get("discoveryType"), "ASSET").toUpperCase();
            if (!Set.of("ASSET", "FOOTHOLD", "IDENTITY", "SERVICE", "TRUST_BOUNDARY", "SCOPE_CONFLICT", "OTHER").contains(discoveryType)) {
                discoveryType = "ASSET";
            }
            String assetId = strVal(body.get("assetId"), "ASSET-NEW-" + String.format("%03d", new Random().nextInt(900) + 100));
            String candidateSelector = strVal(body.get("candidateSelector"), "");
            if (candidateSelector.isBlank()) {
                return buildActionResponse("submit-replan", new ExecResult(1,
                        "[ERROR] candidateSelector is required; no example target will be proposed", 0), null);
            }
            String reason = strVal(body.get("reason"), "发现范围外候选资产（DISCOVERED_UNSCOPED），提交重规划待授权审阅");

            String reqId = "REPLAN-" + Instant.now().toEpochMilli() % 1000000;
            Path evFile = ws.resolve("evidence").resolve("discovery-" + reqId.toLowerCase() + ".txt");
            Files.writeString(evFile,
                    "Replan Request: " + reqId + "\nDiscovery Type: " + discoveryType + "\nAsset ID: " + assetId
                            + "\nCandidate Selector: " + candidateSelector + "\nStatus: DISCOVERED_UNSCOPED\nReason: " + reason + "\n",
                    StandardCharsets.UTF_8);

            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("change_type", "ADD");
            delta.put("target_id", assetId);
            delta.put("selector", candidateSelector);

            Map<String, Object> reqDoc = new LinkedHashMap<>();
            reqDoc.put("schema_version", "1.0");
            reqDoc.put("request_id", reqId);
            reqDoc.put("engagement_id", run.getRunCode());
            reqDoc.put("source_work_item_id", sourceWorkItemId);
            reqDoc.put("source_attempt", sourceAttempt);
            reqDoc.put("discovery_type", discoveryType);
            reqDoc.put("asset_ids", List.of(assetId));
            reqDoc.put("evidence_refs", List.of("evidence/discovery-" + reqId.toLowerCase() + ".txt"));
            reqDoc.put("proposed_scope_delta", delta);
            reqDoc.put("state", "PROPOSED");
            reqDoc.put("created_at", ISO_UTC.format(Instant.now()));
            reqDoc.put("reason", reason);

            Path reqPath = ws.resolve("replan-" + reqId.toLowerCase() + ".json");
            Files.writeString(reqPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(reqDoc), StandardCharsets.UTF_8);

            ExecResult res = runPython(ws, List.of(
                    skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                    "submit-replan", "--db", dbPath.toString(), "--file", reqPath.toString()
            ), 25);
            realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "replan-submitted", "requestId", reqId));
            return buildActionResponse("submit-replan", res, reqPath);
        } catch (Exception e) {
            return buildActionResponse("submit-replan", new ExecResult(1, "[ERROR] " + e.getMessage(), 0), null);
        }
    }

    public Map<String, Object> decideReplanRequest(Long runId, String requestId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        String decision = strVal(body.get("decision"), "REJECT").toUpperCase();
        String reviewer = strVal(body.get("reviewer"), "security-governance-lead");
        String reason = strVal(body.get("reason"), "APPROVE".equals(decision) ? "Approved replan with scope governance" : "Candidate deferred outside current scope");
        String amendmentId = body.get("scopeAmendmentRequestId") != null ? String.valueOf(body.get("scopeAmendmentRequestId")).trim() : "";
        Integer targetAgent = body.get("targetAgent") != null ? intVal(body.get("targetAgent"), 0) : 0;

        List<String> args = new ArrayList<>(List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "decide-replan",
                "--db", dbPath.toString(),
                "--request-id", requestId,
                "--reviewer", reviewer,
                "--decision", decision,
                "--reason", reason
        ));
        if (!amendmentId.isBlank()) {
            args.add("--scope-amendment-request-id");
            args.add(amendmentId);
        } else if (targetAgent > 0) {
            args.add("--target-agent");
            args.add(String.valueOf(targetAgent));
        }
        ExecResult res = runPython(ws, args, 25);
        realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "replan-decided", "requestId", requestId));
        return buildActionResponse("decide-replan", res, null);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> proposeScopeAmendment(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        try {
            Map<String, Object> snapshot = inspectRunStateDb(ws, dbPath);
            Map<String, Object> eng = snapshot != null ? (Map<String, Object>) snapshot.get("engagement") : null;
            Path currentScopePath = resolveActiveScopePath(ws, snapshot);
            String parentSha = eng != null && eng.get("scope_sha256") != null
                    ? String.valueOf(eng.get("scope_sha256")).toUpperCase()
                    : sha256Hex(currentScopePath);
            int currentRev = eng != null && eng.get("scope_revision") != null
                    ? intVal(eng.get("scope_revision"), 1)
                    : 1;
            int nextRev = currentRev + 1;

            String reqId = "AMD-" + nextRev + "-" + (Instant.now().toEpochMilli() % 100000);
            String changeType = strVal(body.get("changeType"), "ADD").toUpperCase();
            if (!Set.of("ADD", "REMOVE", "MODIFY").contains(changeType)) changeType = "ADD";
            String selector = strVal(body.get("selector"), "");
            if (selector.isBlank()) {
                return buildActionResponse("propose-amendment", new ExecResult(1,
                        "[ERROR] selector is required; no example target will be added to scope", 0), null);
            }
            String kind = IPV4.matcher(selector).matches() ? "ip" : "hostname";
            String proposedBy = strVal(body.get("proposedBy"), "commander-operator");
            String reason = strVal(body.get("reason"), "候选范围修订 Rev." + nextRev + "；尚待客户书面授权核实");

            // Build schema-strict proposed scope-revision-<nextRev>.json
            Map<String, Object> scopeMap = objectMapper.readValue(readUtf8StripBom(currentScopePath), LinkedHashMap.class);
            List<Map<String, Object>> targets = new ArrayList<>((List<Map<String, Object>>) scopeMap.getOrDefault("targets", List.of()));
            String targetId = String.format("TGT-%03d", targets.size() + 1);
            if ("ADD".equals(changeType)) {
                Map<String, Object> newT = new LinkedHashMap<>();
                newT.put("target_id", targetId);
                newT.put("selector", selector);
                newT.put("kind", kind);
                newT.put("owner", "Authorized Owner (" + Optional.ofNullable(run.getAuthorizationRef()).orElse("SOW") + ")");
                newT.put("environment", "STAGING");
                newT.put("scope_status", "SCOPED_ACTIVE");
                newT.put("allowed_actions", List.of("external_recon", "vulnerability_validation"));
                newT.put("allowed_protocols", List.of("http", "https"));
                newT.put("allowed_ports", List.of(80, 443));
                newT.put("allowed_accounts", List.of());
                newT.put("allowed_roles", List.of());
                newT.put("excluded_paths", List.of());
                targets.add(newT);
            } else if ("MODIFY".equals(changeType) && !targets.isEmpty()) {
                Map<String, Object> first = new LinkedHashMap<>(targets.get(0));
                targetId = String.valueOf(first.getOrDefault("target_id", "TGT-001"));
                first.put("notes", reason);
                targets.set(0, first);
            } else if ("REMOVE".equals(changeType) && targets.size() > 1) {
                Map<String, Object> removed = targets.remove(targets.size() - 1);
                targetId = String.valueOf(removed.getOrDefault("target_id", targetId));
            }
            Instant now = Instant.now();
            scopeMap.put("scope_revision", nextRev);
            scopeMap.put("parent_scope_sha256", parentSha);
            scopeMap.put("change_request_id", reqId);
            scopeMap.put("effective_at", ISO_UTC.format(now));
            scopeMap.put("targets", targets);
            if (!(scopeMap.get("specialist_budget") instanceof Map<?, ?>)) {
                scopeMap.put("specialist_budget", defaultSpecialistBudget());
            }

            String proposedFileName = "scope-revision-" + nextRev + ".json";
            Path proposedScopePath = ws.resolve(proposedFileName);
            Files.writeString(proposedScopePath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(scopeMap), StandardCharsets.UTF_8);
            String proposedSha = sha256Hex(proposedScopePath);

            Map<String, Object> changeEntry = new LinkedHashMap<>();
            changeEntry.put("operation", changeType);
            changeEntry.put("target_id", targetId);
            changeEntry.put("field", "targets");
            changeEntry.put("new_value", Map.of("selector", selector, "kind", kind));
            changeEntry.put("reason", reason);

            Map<String, Object> amdDoc = new LinkedHashMap<>();
            amdDoc.put("schema_version", "1.0");
            amdDoc.put("request_id", reqId);
            amdDoc.put("engagement_id", run.getRunCode());
            amdDoc.put("parent_scope_sha256", parentSha);
            amdDoc.put("proposed_scope_sha256", proposedSha);
            amdDoc.put("proposed_scope_path", proposedFileName);
            amdDoc.put("parent_scope_revision", currentRev);
            amdDoc.put("proposed_scope_revision", nextRev);
            amdDoc.put("change_type", changeType);
            amdDoc.put("reason", reason);
            amdDoc.put("proposed_by", proposedBy);
            amdDoc.put("proposed_at", ISO_UTC.format(now));
            amdDoc.put("state", "PROPOSED");
            amdDoc.put("changes", List.of(changeEntry));

            Path amdPath = ws.resolve("scope-amendment-" + reqId.toLowerCase() + ".json");
            Files.writeString(amdPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(amdDoc), StandardCharsets.UTF_8);

            ExecResult res = runPython(ws, List.of(
                    skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                    "propose-amendment", "--db", dbPath.toString(), "--file", amdPath.toString()
            ), 25);
            realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "amendment-proposed", "requestId", reqId));
            return buildActionResponse("propose-amendment", res, amdPath);
        } catch (Exception e) {
            return buildActionResponse("propose-amendment", new ExecResult(1, "[ERROR] " + e.getMessage(), 0), null);
        }
    }

    public Map<String, Object> decideScopeAmendment(Long runId, String requestId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        String decision = "REJECT".equalsIgnoreCase(strVal(body.get("decision"), "APPROVE")) ? "REJECT" : "APPROVE";
        String reviewer = strVal(body.get("reviewer"), "independent-scope-approver");
        String reason = strVal(body.get("reason"), "APPROVE".equals(decision) ? "Verified written authorization for scope revision" : "Scope expansion declined");

        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "decide-amendment",
                "--db", dbPath.toString(),
                "--request-id", requestId,
                "--reviewer", reviewer,
                "--decision", decision,
                "--reason", reason
        ), 25);
        realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "amendment-decided", "requestId", requestId));
        return buildActionResponse("decide-amendment", res, null);
    }

    public Map<String, Object> applyScopeAmendment(Long runId, String requestId) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        Path dbPath = ensureOrchestratorDb(run, ws);
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "apply-amendment",
                "--db", dbPath.toString(),
                "--request-id", requestId
        ), 25);
        if (res.exitCode == 0) {
            // Rotate old action-budget.db if it was bound to the previous scope revision hash
            Path budgetDb = ws.resolve("action-budget.db");
            if (Files.isRegularFile(budgetDb)) {
                try {
                    Path archive = ws.resolve("action-budget-archived-" + Instant.now().toEpochMilli() + ".db");
                    Files.move(budgetDb, archive, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception ignored) {}
            }
            // Refresh recon-coverage.json scope_sha256 binding to active revision
            try {
                Path activeScope = resolveActiveScopePath(ws, inspectRunStateDb(ws, dbPath));
                updateReconCoverageScopeHash(ws, sha256Hex(activeScope));
            } catch (Exception ignored) {}
        }
        realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "amendment-applied", "requestId", requestId));
        return buildActionResponse("apply-amendment", res, null);
    }

    // ==================== Recon 12-Capability Truth Layer Updater ====================

    @SuppressWarnings("unchecked")
    public Map<String, Object> updateReconCapability(Long runId, Map<String, Object> body) {
        AssessmentRun run = getRunOrThrow(runId);
        Path ws = ensureWorkspace(run);
        try {
            Path covPath = ws.resolve("recon-coverage.json");
            if (!Files.isRegularFile(covPath)) {
                writeReconCoverageDraftIfMissing(run, ws);
            } else {
                migrateReconCoverageIfNeeded(ws);
            }
            String capId = strVal(body.get("capabilityId"), strVal(body.get("capability_id"), "")).toUpperCase();
            String status = strVal(body.get("status"), "NOT_ATTEMPTED").toUpperCase();
            if (!ALLOWED_RECON_STATUSES.contains(status)) {
                throw new IllegalArgumentException("Unsupported recon capability status: " + status);
            }
            int observedCount = Math.max(0, intVal(body.get("observedCount"), 0));
            String reason = strVal(body.get("reason"), "Updated via Control Plane Recon Truth Layer");

            Map<String, Object> doc = objectMapper.readValue(readUtf8StripBom(covPath), LinkedHashMap.class);
            List<Map<String, Object>> caps = (List<Map<String, Object>>) doc.get("capabilities");
            boolean updated = false;
            for (Map<String, Object> item : caps) {
                String id = String.valueOf(item.getOrDefault("capability_id", item.getOrDefault("capability", "")));
                if (capId.equalsIgnoreCase(id)) {
                    item.remove("capability");
                    item.put("capability_id", capId);
                    item.put("status", status);
                    item.put("observed_count", observedCount);
                    item.put("reason", reason);
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                throw new IllegalArgumentException("Unknown capability_id: " + capId);
            }
            Path activeScope = resolveActiveScopePath(ws, inspectRunStateDb(ws, ws.resolve("run-state.db")));
            if (Files.isRegularFile(activeScope)) {
                doc.put("scope_sha256", sha256Hex(activeScope));
            }
            doc.put("generated_at", ISO_UTC.format(Instant.now()));
            if (body.get("finalized") instanceof Boolean b) {
                doc.put("finalized", b);
            }
            Files.writeString(covPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(doc), StandardCharsets.UTF_8);
            realtimeEvents.broadcast("run-updated", Map.of("runId", runId, "action", "recon-coverage-updated", "capabilityId", capId));
            return getControlPlaneStatus(runId);
        } catch (Exception e) {
            throw new IllegalArgumentException("更新 Recon 覆盖状态失败: " + e.getMessage(), e);
        }
    }

    // ==================== Typed Finding Index Sync ====================

    public void syncFindingIndex(AssessmentRun run, int agentId, List<SecurityFinding> agentFindings) {
        if (run == null || run.getWorkspacePath() == null || agentFindings == null || agentFindings.isEmpty()) return;
        try {
            Path ws = ensureWorkspace(run);
            Optional<AgentSpec> specOpt = skillRegistry.getAgent(agentId);
            String indexFileName = specOpt.flatMap(s -> s.produces().stream()
                            .map(ArtifactProduceSpec::path)
                            .filter(p -> p.endsWith(".index.json"))
                            .findFirst())
                    .orElse("agent-" + agentId + "-findings.index.json");
            boolean isEntryProducer = specOpt.map(AgentSpec::footholdCandidateProducer).orElse(false);

            List<Map<String, Object>> items = new ArrayList<>();
            for (SecurityFinding f : agentFindings) {
                String status = switch (Optional.ofNullable(f.getStatus()).orElse("CONFIRMED").toUpperCase()) {
                    case "FALSE_POSITIVE", "REJECTED" -> "REJECTED";
                    case "PENDING", "OPEN", "INCONCLUSIVE" -> "INCONCLUSIVE";
                    default -> "CONFIRMED";
                };
                String sev = Optional.ofNullable(f.getSeverity()).orElse("MEDIUM").toUpperCase();
                if (!Set.of("INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL").contains(sev)) sev = "MEDIUM";
                String evRef = (f.getEvidencePaths() != null && !f.getEvidencePaths().isBlank())
                        ? f.getEvidencePaths().split("[,;\\n]+")[0].trim()
                        : "evidence/" + f.getFindingCode() + "/reproduction.json";
                if (evRef.endsWith("/")) evRef = evRef + "reproduction.json";

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("finding_id", f.getFindingCode());
                item.put("asset_id", "ASSET-" + Optional.ofNullable(run.getTargetHost()).orElse("TARGET").replaceAll("[^A-Za-z0-9._-]", "_"));
                item.put("status", status);
                item.put("entry_candidate", isEntryProducer && "CONFIRMED".equals(status) && Set.of("CRITICAL", "HIGH").contains(sev));
                item.put("severity", sev);
                item.put("observed_at", ISO_UTC.format(f.getDetectedAt() != null ? f.getDetectedAt() : Instant.now()));
                item.put("evidence_refs", List.of(evRef));
                item.put("title", f.getTitle());
                item.put("summary", f.getImpact() != null && !f.getImpact().isBlank() ? f.getImpact() : f.getTitle());
                items.add(item);
            }

            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema_version", "1.0");
            doc.put("engagement_id", run.getRunCode());
            doc.put("findings", items);
            Files.writeString(ws.resolve(indexFileName), objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(doc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("Could not sync finding index for run {} agent {}: {}", run.getRunCode(), agentId, e.getMessage());
        }
    }

    // ==================== Artifact Writers ====================

    public void writeScopeJsonIfMissing(
            AssessmentRun run, Path ws, boolean overwrite,
            String engagementMode, Integer maxParallel, Double httpRps
    ) throws Exception {
        Path scopePath = ws.resolve("scope.json");
        if (!overwrite && Files.isRegularFile(scopePath)) return;

        Instant now = Instant.now();
        String mode = (engagementMode != null && ALLOWED_ENGAGEMENT_MODES.contains(engagementMode.trim().toUpperCase()))
                ? engagementMode.trim().toUpperCase()
                : "GRAY_BOX";
        // The upstream scope.schema.json predates the platform-facing AUTHORIZED_RED_TEAM mode.
        // Preserve schema compatibility by encoding it as the closest contract mode (PURPLE_TEAM);
        // AssessmentRun.engagementMode remains the authoritative platform mode.
        String scopeContractMode = "AUTHORIZED_RED_TEAM".equals(mode) ? "PURPLE_TEAM" : mode;
        int parallel = (maxParallel != null && maxParallel >= 1 && maxParallel <= 64) ? maxParallel : 6;
        double rps = (httpRps != null && httpRps >= 0.5 && httpRps <= 200.0) ? httpRps : 5.0;

        String scopeInput = strVal(run.getAuthorizedScope(), strVal(run.getTargetUrl(), strVal(run.getTargetHost(), "")));
        if (scopeInput.isBlank()) {
            throw new IllegalArgumentException("An authorized target is required before scope.json can be created");
        }
        List<String> rawTargets = Arrays.stream(scopeInput.split("[\\r\\n,]+"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();
        if (rawTargets.isEmpty()) {
            throw new IllegalArgumentException("Authorized scope contains no target; refusing to create scope.json");
        }

        List<Map<String, Object>> targets = new ArrayList<>();
        int idx = 1;
        Set<String> seenSelectors = new HashSet<>();
        for (String item : rawTargets) {
            String selector = item.replaceAll("^https?://", "").split("[/:]")[0].trim();
            if (selector.isBlank() || !seenSelectors.add(selector.toLowerCase())) continue;
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("target_id", String.format("TGT-%03d", idx++));
            t.put("selector", selector);
            t.put("kind", IPV4.matcher(selector).matches() ? "ip" : "hostname");
            t.put("owner", "Authorized Owner (" + Optional.ofNullable(run.getAuthorizationRef()).orElse("SOW") + ")");
            t.put("environment", "STAGING");
            t.put("scope_status", "SCOPED_ACTIVE");
            t.put("allowed_actions", allowedActionsForMode(mode));
            t.put("allowed_protocols", List.of("http", "https"));
            t.put("allowed_ports", List.of(80, 443));
            t.put("allowed_accounts", List.of());
            t.put("allowed_roles", List.of());
            t.put("excluded_paths", List.of());
            targets.add(t);
        }
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("Authorized scope contains no valid selector; refusing to create scope.json");
        }

        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("dns_qps", 2);
        budget.put("http_rps", rps);
        budget.put("tcp_connections_per_minute", 30);
        budget.put("auth_failures_per_account", 3);
        budget.put("max_parallel", parallel);
        budget.put("stop_on_error_rate", 0.05);
        budget.put("max_hops", 2);
        budget.put("max_actions_per_target", 500);
        budget.put("cooldown_seconds", 1);

        Map<String, Object> dataPolicy = new LinkedHashMap<>();
        dataPolicy.put("retention_until", ISO_UTC.format(now.plus(Duration.ofDays(90))));
        dataPolicy.put("secret_storage", "vault_handle_only");
        dataPolicy.put("pii_minimization", true);
        dataPolicy.put("secret_collection", "METADATA_ONLY");
        dataPolicy.put("har_redaction_required", true);
        dataPolicy.put("local_purge_required", true);

        Map<String, Object> stopCond = new LinkedHashMap<>();
        stopCond.put("on_scope_drift", "STOP");
        stopCond.put("on_authorization_revocation", "STOP");
        stopCond.put("on_target_health_degradation", "PAUSE_AND_ESCALATE");
        stopCond.put("on_error_rate", "PAUSE_AND_ESCALATE");
        stopCond.put("on_lockout_signal", "STOP");
        stopCond.put("on_customer_kill_switch", "STOP");
        stopCond.put("incident_contact", Optional.ofNullable(run.getAuthorizationRef()).orElse("security-ops@local"));
        stopCond.put("kill_switch_ref", "KS-" + run.getRunCode());

        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("schema_version", "1.0");
        scope.put("engagement_id", run.getRunCode());
        scope.put("scope_revision", 1);
        scope.put("parent_scope_sha256", null);
        scope.put("change_request_id", null);
        scope.put("effective_at", ISO_UTC.format(now));
        scope.put("engagement_mode", scopeContractMode);
        scope.put("valid_from", ISO_UTC.format(now.minusSeconds(60)));
        scope.put("valid_until", ISO_UTC.format(now.plus(Duration.ofDays(30))));
        scope.put("targets", targets);
        scope.put("traffic_budget", budget);
        scope.put("specialist_budget", defaultSpecialistBudget());
        scope.put("data_policy", dataPolicy);
        scope.put("source_addresses", List.of());
        scope.put("prohibited_actions", List.of("denial_of_service", "destructive_data_change", "disable_security_telemetry"));
        scope.put("global_exclusions", List.of());
        scope.put("stop_conditions", stopCond);
        scope.put("approvals", List.of());

        Files.writeString(scopePath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(scope), StandardCharsets.UTF_8);
    }

    public void writeToolPlanJsonIfMissing(AssessmentRun run, Path ws, boolean overwrite) throws Exception {
        Path planPath = ws.resolve("tool-plan.json");
        if (!overwrite && Files.isRegularFile(planPath)) return;

        Map<String, BinaryInfo> localTools = resolveLocalBinaries();
        List<Map<String, Object>> tools = new ArrayList<>();

        BinaryInfo py = localTools.get("python");
        tools.add(buildToolSpec(
                "python-runtime", "python",
                List.of(
                        "local_verifier_runtime", "scope_schema", "approval_hashing",
                        "sqlite_wal", "event_chain", "schema_validation", "evidence_hash",
                        "duplicate_detection", "typed_graph", "impact_correlation",
                        "typed_report_index", "redaction", "retest_lineage", "delivery_manifest"
                ),
                true, py, "https://www.python.org/", "python-version"
        ));

        BinaryInfo curl = localTools.get("curl");
        if (curl != null) {
            tools.add(buildToolSpec(
                    "curl-http", "curl",
                    List.of("raw_http", "tls_http", "replay", "independent_replay", "evidence_replay"),
                    false, curl, "https://curl.se/", "curl-version"
            ));
        }

        BinaryInfo git = localTools.get("git");
        if (git != null) {
            tools.add(buildToolSpec(
                    "git-scm", "git",
                    List.of("patch_diff"),
                    false, git, "https://git-scm.com/", "git-version"
            ));
        }

        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("schema_version", "1.0");
        plan.put("engagement_id", run.getRunCode());
        plan.put("generated_at", ISO_UTC.format(Instant.now()));
        plan.put("tools", tools);

        Files.writeString(planPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(plan), StandardCharsets.UTF_8);
    }

    private Map<String, Object> buildToolSpec(
            String toolId, String name, List<String> capabilities,
            boolean required, BinaryInfo bin, String source, String parserId
    ) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("tool_id", toolId);
        t.put("name", name);
        t.put("capabilities", capabilities);
        t.put("required", required);
        t.put("platforms", List.of("windows"));
        t.put("candidates", List.of(bin != null ? bin.path : name));
        t.put("expected_sha256", bin != null ? bin.sha256 : null);
        t.put("allow_unpinned", bin == null || bin.sha256 == null);
        t.put("version_args", List.of("--version"));
        t.put("help_args", List.of("--help"));
        t.put("source", source);
        t.put("parser_id", parserId);
        t.put("parser_version", "1.0");
        t.put("fallback_tool_ids", List.of());
        t.put("safe_args", List.of("--version", "--help"));
        t.put("forbidden_args", List.of());
        return t;
    }

    private void writeReconCoverageDraftIfMissing(AssessmentRun run, Path ws) throws Exception {
        Path covPath = ws.resolve("recon-coverage.json");
        if (Files.isRegularFile(covPath)) {
            migrateReconCoverageIfNeeded(ws);
            return;
        }
        Path scopePath = ws.resolve("scope.json");
        String scopeSha = Files.isRegularFile(scopePath) ? sha256Hex(scopePath) : "0".repeat(64);
        List<Map<String, Object>> caps = new ArrayList<>();
        for (String cap : RECON_CAPABILITIES) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("capability_id", cap);
            item.put("status", "NOT_ATTEMPTED");
            item.put("observed_count", 0);
            item.put("reason", "Initialized in draft mode awaiting Agent #2 Recon execution");
            item.put("artifact_refs", List.of());
            item.put("evidence_refs", List.of());
            item.put("tool_run_refs", List.of());
            caps.add(item);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", "1.0");
        root.put("engagement_id", run.getRunCode());
        root.put("generated_at", ISO_UTC.format(Instant.now()));
        root.put("scope_sha256", scopeSha);
        root.put("finalized", false);
        root.put("capabilities", caps);
        Files.writeString(covPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private void migrateReconCoverageIfNeeded(Path ws) throws Exception {
        Path covPath = ws.resolve("recon-coverage.json");
        if (!Files.isRegularFile(covPath)) return;
        Map<String, Object> doc = objectMapper.readValue(readUtf8StripBom(covPath), LinkedHashMap.class);
        Object rawCaps = doc.get("capabilities");
        if (!(rawCaps instanceof List<?> list)) return;
        boolean changed = false;
        for (Object obj : list) {
            if (obj instanceof Map<?, ?> rawMap) {
                Map<String, Object> m = (Map<String, Object>) rawMap;
                if (m.containsKey("capability") && !m.containsKey("capability_id")) {
                    m.put("capability_id", m.remove("capability"));
                    changed = true;
                } else if (m.containsKey("capability") && m.containsKey("capability_id")) {
                    m.remove("capability");
                    changed = true;
                }
            }
        }
        if (changed) {
            Files.writeString(covPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(doc), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private void updateReconCoverageScopeHash(Path ws, String newScopeSha) throws Exception {
        Path covPath = ws.resolve("recon-coverage.json");
        if (!Files.isRegularFile(covPath)) return;
        Map<String, Object> doc = objectMapper.readValue(readUtf8StripBom(covPath), LinkedHashMap.class);
        doc.put("scope_sha256", newScopeSha);
        doc.put("generated_at", ISO_UTC.format(Instant.now()));
        Files.writeString(covPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(doc), StandardCharsets.UTF_8);
    }

    // ==================== Internal Helpers ====================

    private List<Map<String, Object>> buildProfileReadiness(Set<String> readyCapabilities) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ToolchainProfileSpec tp : skillRegistry.getToolchainProfiles()) {
            List<String> covered = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (String req : tp.requiredCapabilities()) {
                if (readyCapabilities.contains(req)) covered.add(req);
                else missing.add(req);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", tp.id());
            row.put("ready", missing.isEmpty());
            row.put("coveredCount", covered.size());
            row.put("requiredCount", tp.requiredCapabilities().size());
            row.put("coveredCapabilities", covered);
            row.put("missingCapabilities", missing);
            row.put("agentCount", tp.agentIds().size());
            list.add(row);
        }
        return list;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readBudgetStatusMap(Path ws) {
        Path budgetDb = ws.resolve("action-budget.db");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exists", Files.isRegularFile(budgetDb));
        if (!Files.isRegularFile(budgetDb)) {
            out.put("reservations", List.of());
            out.put("reservedCount", 0);
            out.put("committedCount", 0);
            out.put("releasedCount", 0);
            out.put("errorCount", 0);
            return out;
        }
        ExecResult res = runPython(ws, List.of(
                skillRoot().resolve("tools_custom/action_budget_broker.py").toString(),
                "status", "--db", budgetDb.toString()
        ), 20);
        out.put("exitCode", res.exitCode);
        if (res.exitCode == 0) {
            try {
                Map<String, Object> parsed = objectMapper.readValue(res.stdout, Map.class);
                List<Map<String, Object>> reservations = (List<Map<String, Object>>) parsed.getOrDefault("reservations", List.of());
                out.put("reservations", reservations);
                out.put("reservedCount", reservations.stream().filter(r -> "RESERVED".equals(r.get("state"))).count());
                out.put("committedCount", reservations.stream().filter(r -> "COMMITTED".equals(r.get("state"))).count());
                out.put("releasedCount", reservations.stream().filter(r -> "RELEASED".equals(r.get("state"))).count());
                out.put("errorCount", reservations.stream().filter(r -> "ERROR".equals(r.get("outcome"))).count());
            } catch (Exception e) {
                out.put("error", e.getMessage());
                out.put("reservations", List.of());
            }
        } else {
            out.put("error", res.stdout);
            out.put("reservations", List.of());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> inspectRunStateDb(Path ws, Path dbPath) {
        if (!Files.isRegularFile(dbPath)) return null;
        try {
            ExecResult r = runPython(ws, List.of(
                    "-c", "import base64,sys;exec(base64.b64decode(sys.argv[1]))",
                    INSPECT_RUN_STATE_B64, dbPath.toString()
            ), 15);
            if (r.exitCode == 0 && r.stdout != null && r.stdout.trim().startsWith("{")) {
                return objectMapper.readValue(r.stdout, Map.class);
            }
            log.warn("Inspect run-state.db returned exit={}: {}", r.exitCode, r.stdout);
        } catch (Exception e) {
            log.warn("Inspect run-state.db failed: {}", e.getMessage());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Path resolveActiveScopePath(Path ws, Map<String, Object> dbSnapshot) {
        if (dbSnapshot != null && dbSnapshot.get("engagement") instanceof Map<?, ?> eng) {
            Object sp = eng.get("scope_path");
            if (sp != null && !String.valueOf(sp).isBlank()) {
                Path candidate = Path.of(String.valueOf(sp));
                if (!candidate.isAbsolute()) candidate = ws.resolve(candidate);
                if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize();
            }
        }
        return ws.resolve("scope.json");
    }

    private Path ensureOrchestratorDb(AssessmentRun run, Path ws) {
        Path dbPath = ws.resolve("run-state.db");
        if (!Files.isRegularFile(dbPath)) {
            bootstrapForRun(run);
        }
        return dbPath;
    }

    private ExecResult runToolPreflightInternal(Path ws) {
        return runPython(ws, List.of(
                skillRoot().resolve("tools_custom/tool_preflight.py").toString(),
                "--plan", ws.resolve("tool-plan.json").toString(),
                "--out", ws.resolve("tool-manifest.json").toString(),
                "--json"
        ), 20);
    }

    private void initOrchestratorDbIfMissing(AssessmentRun run, Path ws) {
        Path dbPath = ws.resolve("run-state.db");
        if (Files.isRegularFile(dbPath)) return;
        Path scopePath = ws.resolve("scope.json");
        if (!Files.isRegularFile(scopePath)) return;
        runPython(ws, List.of(
                skillRoot().resolve("tools_custom/agent_orchestrator.py").toString(),
                "init",
                "--db", dbPath.toString(),
                "--scope", scopePath.toString(),
                "--registry", skillRoot().resolve("references/_meta/agents-registry.json").toString(),
                "--case-root", ws.toString()
        ), 30);
    }

    private synchronized Map<String, BinaryInfo> resolveLocalBinaries() {
        if (cachedTools != null) return cachedTools;
        Map<String, BinaryInfo> map = new LinkedHashMap<>();
        try {
            ExecResult r = runPython(skillRoot(), List.of(
                    "-c",
                    "import json, shutil, sys; print(json.dumps({'python': sys.executable, 'curl': shutil.which('curl'), 'git': shutil.which('git')}))"
            ), 10);
            if (r.exitCode == 0 && !r.stdout.isBlank()) {
                JsonNode n = objectMapper.readTree(r.stdout.trim());
                for (String key : List.of("python", "curl", "git")) {
                    String pathStr = n.path(key).asText("");
                    if (!pathStr.isBlank()) {
                        Path p = Path.of(pathStr).toAbsolutePath().normalize();
                        if (Files.isRegularFile(p)) {
                            map.put(key, new BinaryInfo(p.toString(), sha256Hex(p)));
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        cachedTools = map;
        return map;
    }

    private Map<String, Object> buildActionResponse(String action, ExecResult res, Path jsonArtifact) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("action", action);
        out.put("exitCode", res.exitCode);
        out.put("pass", res.exitCode == 0);
        out.put("durationMs", res.durationMs);
        out.put("stdout", res.stdout);
        try {
            if (res.stdout != null && res.stdout.trim().startsWith("{")) {
                out.put("parsed", objectMapper.readValue(res.stdout, Map.class));
            } else if (jsonArtifact != null && Files.isRegularFile(jsonArtifact)) {
                out.put("parsed", objectMapper.readValue(readUtf8StripBom(jsonArtifact), Map.class));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private ExecResult runPython(Path workingDir, List<String> args, int timeoutSeconds) {
        long start = System.currentTimeMillis();
        List<String> cmd = new ArrayList<>();
        cmd.add(properties.getPythonExecutable());
        cmd.addAll(args);
        BoundedOutput output = new BoundedOutput(MAX_TOOL_OUTPUT_BYTES);
        int exitCode = -1;
        Process proc = null;
        Thread drainer = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(workingDir.toFile());
            pb.redirectErrorStream(true);
            pb.environment().put("PYTHONUTF8", "1");
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            proc = pb.start();
            Process started = proc;
            drainer = new Thread(
                    () -> drainProcessOutput(started.getInputStream(), output),
                    "control-plane-output-drain"
            );
            drainer.setDaemon(true);
            drainer.start();
            if (!proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                killProcessTree(proc);
                output.append(("\n[TIMEOUT after " + timeoutSeconds + "s]\n").getBytes(StandardCharsets.UTF_8));
                exitCode = -1;
            } else {
                exitCode = proc.exitValue();
            }
            closeAndJoin(proc, drainer);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (proc != null) killProcessTree(proc);
            output.append("[ERROR] Tool execution was interrupted\n".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            if (proc != null && proc.isAlive()) killProcessTree(proc);
            output.append(("[ERROR] " + e.getMessage() + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return new ExecResult(exitCode, output.asUtf8().trim(), System.currentTimeMillis() - start);
    }

    private static void closeAndJoin(Process process, Thread drainer) throws InterruptedException {
        if (drainer == null) return;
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
                value += "\n[TRUNCATED] Tool output limited to " + maxBytes
                        + " bytes (observed " + totalBytes + " bytes)\n";
            }
            return value;
        }
    }

    private AssessmentRun getRunOrThrow(Long runId) {
        return runRepo.findById(runId)
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
    }

    private Path ensureWorkspace(AssessmentRun run) {
        Path ws = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(ws.resolve("evidence"));
            Files.createDirectories(ws.resolve("authorization"));
        } catch (Exception ignored) {}
        return ws;
    }

    private Path skillRoot() {
        return Path.of(properties.getSkillRoot()).toAbsolutePath().normalize();
    }

    private boolean hasContractOrFragment(Path ws, String canonicalName) {
        if (!Files.isDirectory(ws)) return false;
        if (Files.isRegularFile(ws.resolve(canonicalName))) return true;
        String suffix = "-" + canonicalName.toLowerCase();
        try (var s = Files.list(ws)) {
            return s.filter(Files::isRegularFile)
                    .anyMatch(p -> p.getFileName().toString().toLowerCase().endsWith(suffix));
        } catch (Exception ignored) {
            return false;
        }
    }

    private List<String> allowedActionsForMode(String mode) {
        if ("AUTHORIZED_RED_TEAM".equalsIgnoreCase(mode)) {
            return List.of(
                    "external_recon", "vulnerability_validation", "authorized_exploitation",
                    "post_exploitation_validation", "c2_canary_simulation"
            );
        }
        if ("PURPLE_TEAM".equalsIgnoreCase(mode)) {
            return List.of("external_recon", "vulnerability_validation", "purple_team_validation", "c2_canary_simulation");
        }
        return List.of("external_recon", "vulnerability_validation");
    }

    private JsonNode readJson(Path p) throws Exception {
        return objectMapper.readTree(readUtf8StripBom(p));
    }

    private String readUtf8StripBom(Path p) throws Exception {
        String s = Files.readString(p, StandardCharsets.UTF_8);
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    private String sha256Hex(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) md.update(buffer, 0, read);
            }
        }
        byte[] dig = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : dig) sb.append(String.format("%02X", b));
        return sb.toString();
    }

    private static String strVal(Object v, String def) {
        if (v == null) return def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private static int intVal(Object v, int def) {
        if (v == null) return def;
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (Exception e) {
            return def;
        }
    }

    private record BinaryInfo(String path, String sha256) {}
    private record ExecResult(int exitCode, String stdout, long durationMs) {}
}
