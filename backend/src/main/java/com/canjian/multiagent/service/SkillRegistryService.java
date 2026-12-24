package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.SkillRegistryDtos.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class SkillRegistryService {

    private static final Logger log = LoggerFactory.getLogger(SkillRegistryService.class);

    private final PlatformProperties properties;
    private final ObjectMapper objectMapper;

    private volatile boolean skillAvailable = false;
    private volatile String schemaVersion = "2026.12.6";
    private volatile String orchestrationContractVersion = "2.0";
    private volatile int peakParallel = 24;
    private volatile int paramTypesTotal = 12;
    private volatile int encodingsTotal = 40;
    private volatile List<String> paramTypes = List.of();
    private volatile List<String> phaseOrder = List.of();
    private volatile Map<String, List<Integer>> teams = new LinkedHashMap<>();
    private volatile List<PhaseDefinition> phases = new ArrayList<>();
    private volatile List<AgentSpec> agents = new ArrayList<>();
    private volatile Map<Integer, AgentSpec> agentsById = new HashMap<>();
    private volatile List<HandoffEdgeSpec> allHandoffs = new ArrayList<>();
    private volatile List<ToolchainProfileSpec> toolchainProfiles = new ArrayList<>();
    private volatile GateManifestSummary gateManifest = new GateManifestSummary("1.0", "", List.of(), "delivery", 0, 0, 0, List.of());
    private volatile List<SchemaCatalogItem> schemaCatalog = new ArrayList<>();
    private volatile List<VulnClassSpec> vulnClasses = new ArrayList<>();
    private volatile Map<String, VulnClassSpec> vulnClassById = new HashMap<>();
    private volatile List<IntelSourceSpec> intelSources = new ArrayList<>();
    private volatile List<FileTreeItem> fileTree = new ArrayList<>();
    private volatile List<String> verifierScripts = new ArrayList<>();

    public SkillRegistryService(PlatformProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public synchronized void reload() {
        // A failed reload must not keep a previously loaded registry visible as if it were current.
        skillAvailable = false;
        clearMetadata();
        Path root = Path.of(properties.getSkillRoot()).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            log.warn("pentest-skill directory not found at {}", root);
            return;
        }
        try {
            Map<Integer, Integer> riskScores = parseRiskScores(root.resolve("docs/multi-agent-risk-mitigation.md"));
            loadAgentsRegistry(root.resolve("references/_meta/agents-registry.json"), riskScores);
            loadVulnClassesRegistry(root.resolve("references/_meta/vuln-classes-registry.json"));
            loadIntelSourcesRegistry(root.resolve("references/_meta/intel-sources-registry.json"));
            loadGateManifest(root.resolve("verifier/gate-manifest.json"));
            loadSchemas(root, root.resolve("references/_meta/schemas"));
            scanFiles(root);
            skillAvailable = true;
            log.info("Loaded pentest-skill v{} from {}: {} agents, {} handoffs, {} toolchain profiles, {} vuln classes, {} gates, {} schemas, {} verifiers",
                    schemaVersion, root, agents.size(), allHandoffs.size(), toolchainProfiles.size(),
                    vulnClasses.size(), gateManifest.totalGates(), schemaCatalog.size(), verifierScripts.size());
        } catch (Exception e) {
            log.error("Failed to load pentest-skill metadata from {}", root, e);
            clearMetadata();
        }
    }

    private void clearMetadata() {
        schemaVersion = "";
        orchestrationContractVersion = "";
        peakParallel = 0;
        paramTypesTotal = 0;
        encodingsTotal = 0;
        paramTypes = List.of();
        phaseOrder = List.of();
        teams = Map.of();
        phases = List.of();
        agents = List.of();
        agentsById = Map.of();
        allHandoffs = List.of();
        toolchainProfiles = List.of();
        gateManifest = new GateManifestSummary("", "", List.of(), "", 0, 0, 0, List.of());
        schemaCatalog = List.of();
        vulnClasses = List.of();
        vulnClassById = Map.of();
        intelSources = List.of();
        fileTree = List.of();
        verifierScripts = List.of();
    }

    private String readUtf8StripBom(Path path) throws IOException {
        String s = Files.readString(path, StandardCharsets.UTF_8);
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    private Map<Integer, Integer> parseRiskScores(Path file) {
        Map<Integer, Integer> scores = new HashMap<>();
        if (!Files.exists(file)) return scores;
        Pattern rowPattern = Pattern.compile("^\\|\\s*(?:\\*\\*)?(\\d+)\\b[^|]*\\|[^|]*\\|\\s*(?:\\*\\*)?(\\d)(?:\\*\\*)?\\s*\\|\\s*(?:\\*\\*)?(\\d)(?:\\*\\*)?\\s*\\|\\s*(?:\\*\\*)?(\\d)(?:\\*\\*)?\\s*\\|\\s*(?:\\*\\*)?(\\d)(?:\\*\\*)?\\s*\\|\\s*(?:\\*\\*)?(\\d)(?:\\*\\*)?\\s*\\|");
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                Matcher m = rowPattern.matcher(line.trim());
                if (m.find()) {
                    int id = Integer.parseInt(m.group(1));
                    int overall = Integer.parseInt(m.group(6));
                    scores.put(id, overall);
                }
            }
        } catch (IOException ignored) {}
        return scores;
    }

    private void loadAgentsRegistry(Path path, Map<Integer, Integer> riskScores) throws IOException {
        JsonNode root = objectMapper.readTree(readUtf8StripBom(path));
        this.schemaVersion = root.path("schema_version").asText("2026.12.6");
        this.orchestrationContractVersion = root.path("orchestration_contract_version").asText("2.0");
        this.peakParallel = root.path("peak_parallel").asInt(24);
        this.phaseOrder = toStringList(root.path("phase_order"));
        if (this.phaseOrder.isEmpty()) {
            this.phaseOrder = List.of(
                    "P0_CONTROL", "P1_RECON", "P2_SPECIALIST_VALIDATION",
                    "P4_FOOTHOLD_RECON", "P5_HOST_PATHS", "P6_IDENTITY_PATHS",
                    "P6_OPTIONAL_HIGH_RISK", "P7_PATH_MODEL", "P7_PATH_VALIDATE",
                    "P8_QA", "P8_CHAIN_QA", "P9_REPORT"
            );
        }

        Map<String, List<Integer>> teamMap = new LinkedHashMap<>();
        JsonNode teamsNode = root.path("teams");
        Iterator<String> fieldNames = teamsNode.fieldNames();
        while (fieldNames.hasNext()) {
            String t = fieldNames.next();
            List<Integer> ids = new ArrayList<>();
            for (JsonNode n : teamsNode.path(t)) {
                ids.add(n.asInt());
            }
            teamMap.put(t, ids);
        }
        this.teams = teamMap;

        List<PhaseDefinition> phaseList = new ArrayList<>();
        Map<Integer, String> agentPhaseMap = new HashMap<>();
        for (JsonNode p : root.path("execution_phases")) {
            String phaseCode = p.path("phase").asText();
            String desc = p.path("description").asText();
            List<String> members = new ArrayList<>();
            for (JsonNode a : p.path("agents")) {
                String txt = a.asText();
                members.add(txt);
                if (a.isInt()) {
                    agentPhaseMap.put(a.asInt(), phaseCode);
                }
            }
            phaseList.add(new PhaseDefinition(phaseCode, desc, members));
        }
        this.phases = phaseList;

        // First pass: collect finding producers & entry foothold producers for v2026.12.3 sentinel resolution
        List<Integer> allFindingsAgents = new ArrayList<>();
        List<Integer> allVulnFindingsAgents = new ArrayList<>();
        List<Integer> entryFindingsAgents = new ArrayList<>();
        Map<String, List<Integer>> profileToAgents = new LinkedHashMap<>();

        for (JsonNode a : root.path("agents")) {
            int id = a.path("id").asInt();
            String team = a.path("team").asText();
            String out = a.path("output").asText("");
            boolean hasFindings = out.contains("findings");
            if (!hasFindings && a.path("produces").isArray()) {
                for (JsonNode pr : a.path("produces")) {
                    if ("findings_markdown".equals(pr.path("type").asText()) || pr.path("path").asText("").contains("findings")) {
                        hasFindings = true;
                        break;
                    }
                }
            }
            if (hasFindings && !team.equals("chain_builder") && !team.equals("qa") && id != 24) {
                allFindingsAgents.add(id);
                if (!team.equals("zeroday_hunter")) {
                    allVulnFindingsAgents.add(id);
                }
            }
            if (a.path("foothold_candidate_producer").asBoolean(false)) {
                entryFindingsAgents.add(id);
            }
            String tp = a.path("toolchain_profile").asText("");
            if (!tp.isBlank()) {
                profileToAgents.computeIfAbsent(tp, k -> new ArrayList<>()).add(id);
            }
        }

        // Load toolchain profiles (v2026.12.4: 38 capability profiles including Phase 3)
        List<ToolchainProfileSpec> tpList = new ArrayList<>();
        JsonNode tpRoot = root.path("toolchain_profiles");
        if (tpRoot.isObject()) {
            Iterator<String> tpNames = tpRoot.fieldNames();
            while (tpNames.hasNext()) {
                String pid = tpNames.next();
                JsonNode pNode = tpRoot.path(pid);
                tpList.add(new ToolchainProfileSpec(
                        pid,
                        toStringList(pNode.path("required_capabilities")),
                        toStringList(pNode.path("candidate_tools")),
                        pNode.path("selection_policy").asText(""),
                        pNode.path("fallback_policy").asText(""),
                        profileToAgents.getOrDefault(pid, List.of())
                ));
            }
        }
        this.toolchainProfiles = tpList;

        List<AgentSpec> list = new ArrayList<>();
        Map<Integer, AgentSpec> byId = new LinkedHashMap<>();
        List<HandoffEdgeSpec> handoffCollector = new ArrayList<>();

        for (JsonNode a : root.path("agents")) {
            int id = a.path("id").asInt();
            String code = a.path("code").asText();
            String team = a.path("team").asText();
            String role = a.path("role").asText();
            String output = a.path("output").asText();
            String trigger = a.path("trigger").asText("always");
            boolean isConditional = a.path("is_conditional").asBoolean(false);
            String weight = a.path("weight").asText("medium");
            String dependencyMode = a.path("dependency_mode").asText("all");
            String actionClass = a.path("action_class").asText("");
            String riskLevel = a.path("risk").asText("medium");
            boolean mutationCapable = a.path("mutation_capable").asBoolean(false);
            boolean cleanupRequired = a.path("cleanup_required").asBoolean(false);
            boolean footholdCandidateProducer = a.path("foothold_candidate_producer").asBoolean(false);
            String toolchainProfile = a.path("toolchain_profile").asText("");
            boolean requiresToolManifest = a.path("requires_tool_manifest").asBoolean(false);
            int timeoutSeconds = a.path("timeout_seconds").asInt(1800);

            List<Integer> depIds = new ArrayList<>();
            String dependsOnRaw;
            JsonNode depNode = a.path("depends_on");
            if (depNode.isArray()) {
                for (JsonNode d : depNode) depIds.add(d.asInt());
                dependsOnRaw = depIds.toString();
            } else {
                dependsOnRaw = depNode.asText("");
                if ("all_findings_agents".equals(dependsOnRaw) || "active_findings_agents".equals(dependsOnRaw)) {
                    depIds.addAll(allFindingsAgents);
                } else if ("all_vuln_findings_agents".equals(dependsOnRaw) || "active_vuln_findings_agents".equals(dependsOnRaw)) {
                    depIds.addAll(allVulnFindingsAgents);
                } else if ("active_entry_findings_agents".equals(dependsOnRaw)) {
                    depIds.addAll(entryFindingsAgents);
                }
            }

            List<Integer> optionalContextFrom = new ArrayList<>();
            if (a.path("optional_context_from").isArray()) {
                for (JsonNode o : a.path("optional_context_from")) {
                    if (o.isInt()) optionalContextFrom.add(o.asInt());
                }
            }

            List<ArtifactProduceSpec> produces = new ArrayList<>();
            if (a.path("produces").isArray()) {
                for (JsonNode pr : a.path("produces")) {
                    produces.add(new ArtifactProduceSpec(
                            pr.path("type").asText("artifact"),
                            pr.path("path").asText("")
                    ));
                }
            }

            List<String> consumes = new ArrayList<>();
            if (a.path("consumes").isArray()) {
                for (JsonNode cs : a.path("consumes")) {
                    if (cs.isObject()) {
                        String p = cs.path("path").asText("");
                        String from = cs.path("from").asText("");
                        consumes.add(from.isBlank() ? p : p + " ← " + from);
                    } else {
                        consumes.add(cs.asText());
                    }
                }
            }

            List<HandoffEdgeSpec> handoffTo = new ArrayList<>();
            if (a.path("handoff_to").isArray()) {
                for (JsonNode h : a.path("handoff_to")) {
                    int targetId = h.path("agent").asInt(0);
                    if (targetId <= 0) continue;
                    HandoffEdgeSpec edge = new HandoffEdgeSpec(
                            id,
                            code,
                            targetId,
                            h.path("edge_type").asText("required"),
                            toStringList(h.path("artifacts")),
                            h.path("acceptance").asText("")
                    );
                    handoffTo.add(edge);
                    handoffCollector.add(edge);
                }
            }

            List<String> refs = toStringList(a.path("references"));
            List<String> signals = toStringList(a.path("activation_signals"));
            List<String> reqAuth = toStringList(a.path("requires_authorization"));
            String safetyConstraint = a.path("safety_constraint").asText(null);
            String envConstraint = a.path("env_constraint").asText(null);
            String legalRisk = a.path("legal_risk").asText(null);

            String explicitPhase = a.path("phase").asText("");
            String phase = !explicitPhase.isBlank() ? explicitPhase : agentPhaseMap.getOrDefault(id, inferPhase(id, team));
            Integer risk = riskScores.containsKey(id) ? riskScores.get(id) : riskLevelToScore(riskLevel, weight);

            AgentSpec spec = new AgentSpec(
                    id, code, team, role, output, dependsOnRaw, depIds, dependencyMode,
                    optionalContextFrom, trigger, isConditional, weight, actionClass,
                    riskLevel, mutationCapable, cleanupRequired, footholdCandidateProducer,
                    toolchainProfile, requiresToolManifest, timeoutSeconds,
                    refs, signals, reqAuth, produces, consumes, handoffTo,
                    safetyConstraint, envConstraint, legalRisk, phase, risk
            );
            list.add(spec);
            byId.put(id, spec);
        }
        list.sort(Comparator.comparingInt(AgentSpec::id));
        this.agents = list;
        this.agentsById = byId;
        this.allHandoffs = handoffCollector;
    }

    private void loadGateManifest(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return;
        JsonNode root = objectMapper.readTree(readUtf8StripBom(path));
        List<GateManifestItem> items = new ArrayList<>();
        int parityCount = 0;
        int condCount = 0;
        for (JsonNode g : root.path("gates")) {
            boolean parityReq = g.path("parity_required").asBoolean(false);
            boolean condSpec = g.path("conditional_specialist").asBoolean(false);
            if (parityReq) parityCount++;
            if (condSpec) condCount++;

            JsonNode app = g.path("applicability");
            String appType = app.path("type").asText("");
            List<Integer> agentIds = new ArrayList<>();
            List<String> paths = new ArrayList<>();
            if (appType.isBlank() && app.has("by_stage")) {
                appType = "by_stage";
                JsonNode post = app.path("by_stage").path("post-test");
                paths.addAll(toStringList(post.path("paths")));
            } else {
                if (app.path("agent_ids").isArray()) {
                    for (JsonNode n : app.path("agent_ids")) agentIds.add(n.asInt());
                }
                paths.addAll(toStringList(app.path("paths")));
            }

            items.add(new GateManifestItem(
                    g.path("id").asText(),
                    g.path("description").asText(""),
                    g.path("script").asText(""),
                    g.path("builder").asText(""),
                    toStringList(g.path("stages")),
                    parityReq,
                    condSpec,
                    appType,
                    agentIds,
                    paths
            ));
        }
        this.gateManifest = new GateManifestSummary(
                root.path("schema_version").asText("1.0"),
                root.path("description").asText(""),
                toStringList(root.path("parity").path("source_stages")),
                root.path("parity").path("delivery_stage").asText("delivery"),
                items.size(),
                parityCount,
                condCount,
                items
        );
    }

    private void loadSchemas(Path root, Path schemasDir) throws IOException {
        if (!Files.isDirectory(schemasDir)) return;
        List<SchemaCatalogItem> list = new ArrayList<>();
        try (Stream<Path> s = Files.list(schemasDir)) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(p -> {
                        try {
                            JsonNode doc = objectMapper.readTree(readUtf8StripBom(p));
                            String rel = root.relativize(p).toString().replace("\\", "/");
                            int propCount = doc.path("properties").isObject() ? doc.path("properties").size() : 0;
                            list.add(new SchemaCatalogItem(
                                    p.getFileName().toString(),
                                    rel,
                                    doc.path("title").asText(p.getFileName().toString()),
                                    toStringList(doc.path("required")),
                                    propCount,
                                    Files.size(p)
                            ));
                        } catch (Exception ignored) {}
                    });
        }
        this.schemaCatalog = list;
    }

    private String inferPhase(int id, String team) {
        if (id == 1) return "P0_CONTROL";
        if (id == 2) return "P1_RECON";
        if (id == 19) return "P7_PATH_MODEL";
        if (id == 20) return "P7_PATH_VALIDATE";
        if (id == 23) return "P8_CHAIN_QA";
        if ("qa".equals(team)) return "P8_QA";
        if (id == 24) return "P9_REPORT";
        return "P2_SPECIALIST_VALIDATION";
    }

    private int riskLevelToScore(String riskLevel, String weight) {
        if (riskLevel != null && !riskLevel.isBlank()) {
            return switch (riskLevel.toLowerCase()) {
                case "critical" -> 5;
                case "high" -> 4;
                case "low" -> 2;
                default -> 3;
            };
        }
        if (weight == null) return 3;
        return switch (weight) {
            case "very_high" -> 5;
            case "high" -> 4;
            case "low" -> 2;
            default -> 3;
        };
    }

    private void loadVulnClassesRegistry(Path path) throws IOException {
        JsonNode root = objectMapper.readTree(readUtf8StripBom(path));
        this.paramTypesTotal = root.path("param_types_total").asInt(12);
        this.encodingsTotal = root.path("encodings_total").asInt(40);
        this.paramTypes = toStringList(root.path("param_types"));

        List<VulnClassSpec> list = new ArrayList<>();
        Map<String, VulnClassSpec> map = new LinkedHashMap<>();
        for (JsonNode c : root.path("classes")) {
            String id = c.path("id").asText();
            String extra = c.has("mitre") ? c.path("mitre").asText()
                    : c.has("owasp") ? c.path("owasp").asText()
                    : c.has("swc") ? c.path("swc").asText() : null;
            VulnClassSpec spec = new VulnClassSpec(
                    id,
                    c.path("name").asText(),
                    c.path("side").asText(),
                    c.path("variants_count").asInt(1),
                    c.path("owner_agent").asInt(0),
                    c.path("ref_file").asText(""),
                    toStringList(c.path("cwe")),
                    extra
            );
            list.add(spec);
            map.put(id, spec);
        }
        this.vulnClasses = list;
        this.vulnClassById = map;
    }

    private void loadIntelSourcesRegistry(Path path) throws IOException {
        JsonNode root = objectMapper.readTree(readUtf8StripBom(path));
        List<IntelSourceSpec> list = new ArrayList<>();
        for (JsonNode s : root.path("sources")) {
            list.add(new IntelSourceSpec(
                    s.path("id").asText(),
                    s.path("name").asText(),
                    s.path("url").asText(""),
                    s.path("web").asText(s.path("url").asText("")),
                    s.path("api_type").asText("rest"),
                    s.path("tier").asText("tier2"),
                    s.path("auth_required").asBoolean(false),
                    s.path("country").asText("GLOBAL"),
                    toStringList(s.path("categories"))
            ));
        }
        this.intelSources = list;
    }

    private void scanFiles(Path root) throws IOException {
        List<FileTreeItem> items = new ArrayList<>();
        List<String> verifiers = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String rel = root.relativize(p).toString().replace("\\", "/");
                if (rel.contains("__pycache__") || rel.endsWith(".pyc")) return;
                String cat = "root";
                if (rel.startsWith("docs/sample-run/")) cat = "sample-run";
                else if (rel.startsWith("docs/")) cat = "docs";
                else if (rel.startsWith("references/_meta/schemas/")) cat = "schema";
                else if (rel.startsWith("references/_meta/")) cat = "meta";
                else if (rel.startsWith("references/_template/")) cat = "template";
                else if (rel.startsWith("references/")) cat = "references";
                else if (rel.startsWith("verifier/tests/")) cat = "verifier-test";
                else if (rel.startsWith("verifier/")) {
                    cat = "verifier";
                    if (rel.endsWith(".py")) verifiers.add(p.getFileName().toString());
                } else if (rel.startsWith("tools_custom/")) cat = "tools";
                try {
                    items.add(new FileTreeItem(rel, p.getFileName().toString(), cat, Files.size(p)));
                } catch (IOException ignored) {}
            });
        }
        items.sort(Comparator.comparing(FileTreeItem::relativePath));
        Collections.sort(verifiers);
        this.fileTree = items;
        this.verifierScripts = verifiers;
    }

    private List<String> toStringList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) out.add(item.asText());
        }
        return out;
    }

    public SkillSummary getSummary() {
        int baselineAgents = (int) agents.stream().filter(a -> !a.isConditional()).count();
        int conditionalAgents = agents.size() - baselineAgents;
        int footholdProducers = (int) agents.stream().filter(AgentSpec::footholdCandidateProducer).count();
        int mutationAgents = (int) agents.stream().filter(AgentSpec::mutationCapable).count();
        int baselineVulns = (int) vulnClasses.stream()
                .filter(v -> Set.of("server", "client", "advanced").contains(v.side())).count();
        int docsCount = (int) fileTree.stream().filter(f -> f.category().equals("docs") || f.category().equals("root")).count();
        int refCount = (int) fileTree.stream().filter(f -> Set.of("references", "meta", "schema", "template").contains(f.category())).count();
        int templateCount = (int) fileTree.stream().filter(f -> f.category().equals("template")).count();

        return new SkillSummary(
                properties.getSkillRoot(),
                skillAvailable,
                schemaVersion,
                orchestrationContractVersion,
                agents.size(),
                baselineAgents,
                conditionalAgents,
                footholdProducers,
                mutationAgents,
                allHandoffs.size(),
                peakParallel,
                teams.size(),
                vulnClasses.size(),
                baselineVulns,
                paramTypesTotal,
                encodingsTotal,
                intelSources.size(),
                verifierScripts.size(),
                gateManifest.totalGates(),
                toolchainProfiles.size(),
                schemaCatalog.size(),
                templateCount,
                docsCount,
                refCount,
                phaseOrder,
                phases,
                teams
        );
    }

    public List<AgentSpec> getAgents() { return agents; }
    public Optional<AgentSpec> getAgent(int id) { return Optional.ofNullable(agentsById.get(id)); }
    public List<HandoffEdgeSpec> getAllHandoffs() { return allHandoffs; }
    public List<ToolchainProfileSpec> getToolchainProfiles() { return toolchainProfiles; }
    public GateManifestSummary getGateManifest() { return gateManifest; }
    public List<SchemaCatalogItem> getSchemaCatalog() { return schemaCatalog; }
    public List<VulnClassSpec> getVulnClasses() { return vulnClasses; }
    public Optional<VulnClassSpec> getVulnClass(String id) { return Optional.ofNullable(vulnClassById.get(id)); }
    public List<String> getParamTypes() { return paramTypes; }
    public List<IntelSourceSpec> getIntelSources() { return intelSources; }
    public List<FileTreeItem> getFileTree() { return fileTree; }
    public List<String> getVerifierScripts() { return verifierScripts; }
    public Path getSkillRootPath() { return Path.of(properties.getSkillRoot()).toAbsolutePath().normalize(); }

    public String readSkillFile(String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank() || relativePath.contains("\0")) {
            throw new IllegalArgumentException("Path must not be empty");
        }
        Path root = getSkillRootPath();
        Path target = root.resolve(relativePath).toAbsolutePath().normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            throw new IllegalArgumentException("File not found or outside skill root: " + relativePath);
        }
        Path realRoot = root.toRealPath();
        Path realTarget = target.toRealPath();
        if (!realTarget.startsWith(realRoot)) {
            throw new IllegalArgumentException("Symlink traversal denied: " + relativePath);
        }
        long size = Files.size(realTarget);
        if (size > 250_000) {
            byte[] bytes = Files.readAllBytes(realTarget);
            return new String(bytes, 0, 250_000, StandardCharsets.UTF_8) + "\n\n... [Truncated at 250KB]";
        }
        return Files.readString(realTarget, StandardCharsets.UTF_8);
    }

    public List<ComplianceRegion> getComplianceRegions() {
        return List.of(
                new ComplianceRegion("CN", "中国大陆", "网络安全法 / 数据安全法 / PIPL / CII 条例 / 刑法 §285-286",
                        "需书面合同+SOW授权；CII测试须主管部门同意；严禁敏感数据违规出境", "内部修复优先 + CNVD/CNNVD", true),
                new ComplianceRegion("US", "美国", "CFAA (18 U.S.C. §1030) / DMCA §1201 / CCPA / EO 14110",
                        "严格禁止未授权访问；善意安全研究须在明确授权范围内执行", "ISO/IEC 29147 协调披露", false),
                new ComplianceRegion("EU", "欧盟", "GDPR / NIS2 Directive / Cyber Resilience Act (CRA) / EU AI Act",
                        "数据最小化原则；测试接触PII须具备合法基础；严重漏洞24h通知机制", "ENISA / 成员国 CSIRT", true),
                new ComplianceRegion("UK", "英国", "Computer Misuse Act 1990 / UK GDPR / DPA 2018",
                        "必须具备明确书面授权；遵守数据保护与隐私最小化约束", "NCSC 协调披露", false),
                new ComplianceRegion("JP", "日本", "不正アクセス禁止法 / 个人信息保护法 (APPI)",
                        "严格禁止越权访问与未授权凭证使用；遵守APPI数据保护", "JPCERT/CC", false),
                new ComplianceRegion("KR", "韩国", "信息通信网法 / 个人信息保护法 (PIPA)",
                        "严格授权范围与个人数据脱敏要求", "KrCERT/CC", false),
                new ComplianceRegion("SG", "新加坡", "Cybersecurity Act / PDPA",
                        "关键信息基础设施须符合CSA监管与授权范围要求", "SingCERT", false),
                new ComplianceRegion("AU", "澳大利亚", "Criminal Code Act 1995 (Part 10.7) / Privacy Act 1988",
                        "仅在书面SOW授权边界内执行安全评估", "ACSC", false),
                new ComplianceRegion("IN", "印度", "IT Act 2000 (§43/§66) / DPDP Act 2023",
                        "需书面授权，严禁越界采集或未脱敏留存个人数据", "CERT-In", false)
        );
    }
}
