package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.DashboardDtos.*;
import com.canjian.multiagent.model.*;
import com.canjian.multiagent.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class DashboardService {

    private static final List<String> SEVERITY_ORDER = List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
    private static final Map<String, String> SEVERITY_LABELS = Map.of(
            "CRITICAL", "严重 (Critical)",
            "HIGH", "高危 (High)",
            "MEDIUM", "中危 (Medium)",
            "LOW", "低危 (Low)",
            "INFO", "信息 (Info)"
    );
    private static final Map<String, Integer> SEVERITY_RANK = Map.of(
            "CRITICAL", 5, "HIGH", 4, "MEDIUM", 3, "LOW", 2, "INFO", 1
    );
    private static final Map<String, String> TEAM_LABELS = Map.ofEntries(
            Map.entry("core", "核心调度/注入/情报"),
            Map.entry("client_side", "客户端与业务认证"),
            Map.entry("advanced", "高级协议与反序列化"),
            Map.entry("zeroday_hunter", "0day 六维猎手"),
            Map.entry("chain_builder", "组合攻击链引擎"),
            Map.entry("qa", "QA 机械核验团队"),
            Map.entry("cloud_native", "云原生安全团队"),
            Map.entry("mobile", "移动端与小程序团队"),
            Map.entry("web3", "Web3 智能合约团队"),
            Map.entry("ai_security", "AI/LLM 安全团队"),
            Map.entry("protocol", "TLS/HTTP3 协议层"),
            Map.entry("post_exploit", "后渗透与内网闭环"),
            Map.entry("supply_chain", "供应链安全团队"),
            Map.entry("kernel_native", "内核与虚拟化研究"),
            Map.entry("firmware_hw", "固件与硬件接口"),
            Map.entry("ics", "工控 ICS 安全团队"),
            Map.entry("c2_opsec", "C2/OpSec 合规审计")
    );

    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final AgentTaskExecutionRepository agentTaskRepo;
    private final LedgerCellRepository ledgerRepo;
    private final VerifierExecutionRepository verifierRepo;
    private final GeoLocationService geoLocationService;

    public DashboardService(
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            AgentTaskExecutionRepository agentTaskRepo,
            LedgerCellRepository ledgerRepo,
            VerifierExecutionRepository verifierRepo,
            GeoLocationService geoLocationService
    ) {
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.agentTaskRepo = agentTaskRepo;
        this.ledgerRepo = ledgerRepo;
        this.verifierRepo = verifierRepo;
        this.geoLocationService = geoLocationService;
    }

    @Transactional(readOnly = true)
    public OverviewResponse buildOverview(Long runId, String severity, String region, String category) {
        return buildOverview(runId, severity, region, category, null);
    }

    @Transactional(readOnly = true)
    public OverviewResponse buildOverview(Long runId, String severity, String region, String category, Set<Long> allowedRunIds) {
        List<AssessmentRun> allRuns = runRepo.findAllByOrderByCreatedAtDesc().stream()
                .filter(r -> allowedRunIds == null || allowedRunIds.contains(r.getId()))
                .toList();
        List<SecurityFinding> allFindings = findingRepo.findAllByOrderByDetectedAtDesc().stream()
                .filter(f -> allowedRunIds == null || (f.getRunId() != null && allowedRunIds.contains(f.getRunId())))
                .toList();

        List<SecurityFinding> filtered = allFindings.stream()
                .filter(f -> !"FALSE_POSITIVE".equalsIgnoreCase(f.getStatus()))
                .filter(f -> runId == null || Objects.equals(f.getRunId(), runId))
                .filter(f -> severity == null || severity.isBlank() || "ALL".equalsIgnoreCase(severity)
                        || severity.equalsIgnoreCase(f.getSeverity()))
                .filter(f -> category == null || category.isBlank() || "ALL".equalsIgnoreCase(category)
                        || category.equalsIgnoreCase(f.getCategory()))
                .filter(f -> region == null || region.isBlank() || "ALL".equalsIgnoreCase(region)
                        || matchesRegion(f, region))
                .toList();

        List<LedgerCell> ledgerCells = (runId != null
                ? ledgerRepo.findByRunIdOrderByCellIdAsc(runId)
                : ledgerRepo.findAll()).stream()
                .filter(c -> allowedRunIds == null || (c.getRunId() != null && allowedRunIds.contains(c.getRunId())))
                .toList();
        List<VerifierExecution> verifiers = (runId != null
                ? verifierRepo.findByRunIdOrderByExecutedAtDesc(runId)
                : verifierRepo.findAllByOrderByExecutedAtDesc()).stream()
                .filter(v -> allowedRunIds == null || (v.getRunId() != null && allowedRunIds.contains(v.getRunId())))
                .toList();
        List<AgentTaskExecution> agentTasks = (runId != null
                ? agentTaskRepo.findByRunIdOrderByAgentIdAsc(runId)
                : agentTaskRepo.findAll()).stream()
                .filter(a -> allowedRunIds == null || (a.getRunId() != null && allowedRunIds.contains(a.getRunId())))
                .toList();

        KpiSummary kpi = computeKpi(allRuns, filtered, ledgerCells, verifiers, agentTasks, runId);
        List<RunMetricItem> perRunTrend = computePerRunTrend(allRuns, allFindings);
        List<SeverityCountItem> severityDist = computeSeverityDistribution(filtered);
        List<CategoryCountItem> categoryDist = computeCategoryDistribution(filtered);
        List<RegionDistributionItem> chinaRegions = computeChinaRegionDistribution(filtered);
        List<RegionDistributionItem> globalRegions = computeGlobalRegionDistribution(filtered);
        List<GeoPointItem> geoPoints = computeGeoPoints(filtered);
        List<UrlAssetRiskItem> topUrls = computeTopAffectedUrls(filtered);
        List<VulnClassCountItem> topClasses = computeTopVulnClasses(filtered);
        List<TeamOutputItem> teamOutputs = computeTeamOutputs(agentTasks, filtered);

        return new OverviewResponse(
                kpi,
                perRunTrend,
                severityDist,
                categoryDist,
                chinaRegions,
                globalRegions,
                geoPoints,
                topUrls,
                topClasses,
                teamOutputs,
                filtered.stream().limit(100).toList(),
                Instant.now()
        );
    }

    private boolean matchesRegion(SecurityFinding f, String region) {
        String q = region.toLowerCase();
        return contains(f.getRegionName(), q)
                || contains(f.getProvince(), q)
                || contains(f.getCity(), q)
                || contains(f.getCountryCode(), q)
                || contains(f.getCountryName(), q);
    }

    private boolean contains(String field, String q) {
        return field != null && field.toLowerCase().contains(q);
    }

    private KpiSummary computeKpi(
            List<AssessmentRun> runs,
            List<SecurityFinding> findings,
            List<LedgerCell> ledgerCells,
            List<VerifierExecution> verifiers,
            List<AgentTaskExecution> agentTasks,
            Long selectedRunId
    ) {
        long critical = countSev(findings, "CRITICAL");
        long high = countSev(findings, "HIGH");
        long medium = countSev(findings, "MEDIUM");
        long low = countSev(findings, "LOW");
        long info = countSev(findings, "INFO");
        long zday = findings.stream().filter(f -> "ZDAY".equalsIgnoreCase(f.getCategory())).count();
        long chain = findings.stream().filter(f -> "CHAIN".equalsIgnoreCase(f.getCategory())).count();

        long urlCount = findings.stream()
                .map(SecurityFinding::getTargetUrl)
                .filter(Objects::nonNull)
                .distinct().count();
        long regionCount = findings.stream()
                .map(f -> Optional.ofNullable(f.getRegionName()).orElse(f.getCountryName()))
                .filter(Objects::nonNull)
                .distinct().count();

        double avgCvss = findings.stream()
                .map(SecurityFinding::getCvssScore)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);

        long totalLedger = ledgerCells.size();
        long closedLedger = ledgerCells.stream().filter(c -> !"OPEN".equalsIgnoreCase(c.getStatus())).count();
        double closureRate = totalLedger == 0 ? 0.0 : Math.round((closedLedger * 1000.0) / totalLedger) / 10.0;

        long totalVerifierSteps = verifiers.stream().mapToLong(v -> v.getTotalSteps() == null ? 0 : v.getTotalSteps()).sum();
        long passedVerifierSteps = verifiers.stream().mapToLong(v -> v.getPassedSteps() == null ? 0 : v.getPassedSteps()).sum();
        double verifierPassRate = totalVerifierSteps == 0 ? 100.0 : Math.round((passedVerifierSteps * 1000.0) / totalVerifierSteps) / 10.0;

        int activeRuns = (int) runs.stream().filter(r -> "RUNNING".equalsIgnoreCase(r.getStatus())).count();
        int activeAgents = (int) agentTasks.stream()
                .filter(a -> a.isActivated() && ("RUNNING".equals(a.getStatus()) || "READY".equals(a.getStatus())))
                .count();

        return new KpiSummary(
                selectedRunId != null ? 1 : runs.size(),
                activeRuns,
                findings.size(),
                critical, high, medium, low, info,
                zday, chain,
                urlCount, regionCount,
                Math.round(avgCvss * 10.0) / 10.0,
                closureRate,
                totalLedger,
                closedLedger,
                verifierPassRate,
                activeAgents
        );
    }

    private List<RunMetricItem> computePerRunTrend(List<AssessmentRun> runs, List<SecurityFinding> allFindings) {
        Map<Long, List<SecurityFinding>> byRun = allFindings.stream()
                .filter(f -> !"FALSE_POSITIVE".equalsIgnoreCase(f.getStatus()))
                .collect(Collectors.groupingBy(SecurityFinding::getRunId));

        List<AssessmentRun> chronological = new ArrayList<>(runs);
        chronological.sort(Comparator.comparing(AssessmentRun::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder())));

        List<RunMetricItem> items = new ArrayList<>();
        for (AssessmentRun r : chronological) {
            List<SecurityFinding> rf = byRun.getOrDefault(r.getId(), List.of());
            long urls = rf.stream().map(SecurityFinding::getTargetUrl).filter(Objects::nonNull).distinct().count();
            items.add(new RunMetricItem(
                    r.getId(),
                    r.getRunCode(),
                    r.getName(),
                    r.getTargetUrl(),
                    r.getRegionName(),
                    r.getCountryCode(),
                    r.getProvince(),
                    r.getCity(),
                    r.getCurrentPhase(),
                    r.getStatus(),
                    r.getStartedAt(),
                    rf.size(),
                    countSev(rf, "CRITICAL"),
                    countSev(rf, "HIGH"),
                    countSev(rf, "MEDIUM"),
                    countSev(rf, "LOW"),
                    countSev(rf, "INFO"),
                    rf.stream().filter(f -> "ZDAY".equalsIgnoreCase(f.getCategory())).count(),
                    rf.stream().filter(f -> "CHAIN".equalsIgnoreCase(f.getCategory())).count(),
                    urls
            ));
        }
        return items;
    }

    private List<SeverityCountItem> computeSeverityDistribution(List<SecurityFinding> findings) {
        long total = findings.size();
        List<SeverityCountItem> out = new ArrayList<>();
        for (String sev : SEVERITY_ORDER) {
            long c = countSev(findings, sev);
            double pct = total == 0 ? 0.0 : Math.round((c * 1000.0) / total) / 10.0;
            out.add(new SeverityCountItem(sev, SEVERITY_LABELS.get(sev), c, pct));
        }
        return out;
    }

    private List<CategoryCountItem> computeCategoryDistribution(List<SecurityFinding> findings) {
        return List.of("VULN", "ZDAY", "CHAIN").stream()
                .map(cat -> new CategoryCountItem(cat,
                        findings.stream().filter(f -> cat.equalsIgnoreCase(f.getCategory())).count()))
                .toList();
    }

    private List<RegionDistributionItem> computeChinaRegionDistribution(List<SecurityFinding> findings) {
        Map<String, List<SecurityFinding>> byProvince = findings.stream()
                .filter(f -> "CN".equalsIgnoreCase(f.getCountryCode()))
                .filter(f -> f.getProvince() != null && !f.getProvince().isBlank())
                .collect(Collectors.groupingBy(SecurityFinding::getProvince));

        return byProvince.entrySet().stream()
                .map(e -> {
                    List<SecurityFinding> list = e.getValue();
                    SecurityFinding first = list.get(0);
                    return new RegionDistributionItem(
                            e.getKey(),
                            e.getKey(),
                            "CN",
                            "中国",
                            list.size(),
                            countSev(list, "CRITICAL"),
                            countSev(list, "HIGH"),
                            countSev(list, "MEDIUM"),
                            countSev(list, "LOW"),
                            countSev(list, "INFO"),
                            list.stream().map(SecurityFinding::getTargetUrl).distinct().count(),
                            Optional.ofNullable(first.getLatitude()).orElse(31.23),
                            Optional.ofNullable(first.getLongitude()).orElse(121.47)
                    );
                })
                .sorted(Comparator.comparingLong(RegionDistributionItem::totalCount).reversed())
                .toList();
    }

    private List<RegionDistributionItem> computeGlobalRegionDistribution(List<SecurityFinding> findings) {
        Map<String, List<SecurityFinding>> byCountry = findings.stream()
                .collect(Collectors.groupingBy(f -> geoLocationService.toWorldMapCountryName(f.getCountryCode(), f.getCountryName())));

        return byCountry.entrySet().stream()
                .map(e -> {
                    List<SecurityFinding> list = e.getValue();
                    SecurityFinding first = list.get(0);
                    return new RegionDistributionItem(
                            e.getKey(),
                            first.getRegionName(),
                            first.getCountryCode(),
                            first.getCountryName(),
                            list.size(),
                            countSev(list, "CRITICAL"),
                            countSev(list, "HIGH"),
                            countSev(list, "MEDIUM"),
                            countSev(list, "LOW"),
                            countSev(list, "INFO"),
                            list.stream().map(SecurityFinding::getTargetUrl).distinct().count(),
                            Optional.ofNullable(first.getLatitude()).orElse(31.23),
                            Optional.ofNullable(first.getLongitude()).orElse(121.47)
                    );
                })
                .sorted(Comparator.comparingLong(RegionDistributionItem::totalCount).reversed())
                .toList();
    }

    private List<GeoPointItem> computeGeoPoints(List<SecurityFinding> findings) {
        Map<String, List<SecurityFinding>> byRegion = findings.stream()
                .collect(Collectors.groupingBy(f -> Optional.ofNullable(f.getRegionName()).orElse("华东-上海")));

        return byRegion.entrySet().stream()
                .map(e -> {
                    List<SecurityFinding> list = e.getValue();
                    SecurityFinding first = list.get(0);
                    String highest = list.stream()
                            .map(SecurityFinding::getSeverity)
                            .max(Comparator.comparingInt(s -> SEVERITY_RANK.getOrDefault(s, 0)))
                            .orElse("LOW");
                    List<String> urls = list.stream()
                            .map(SecurityFinding::getTargetUrl)
                            .filter(Objects::nonNull)
                            .distinct()
                            .limit(4)
                            .toList();
                    return new GeoPointItem(
                            e.getKey(),
                            Optional.ofNullable(first.getCity()).orElse(e.getKey()),
                            Optional.ofNullable(first.getProvince()).orElse(""),
                            Optional.ofNullable(first.getCountryCode()).orElse("CN"),
                            Optional.ofNullable(first.getCountryName()).orElse("中国"),
                            Optional.ofNullable(first.getLongitude()).orElse(121.4737),
                            Optional.ofNullable(first.getLatitude()).orElse(31.2304),
                            list.size(),
                            countSev(list, "CRITICAL"),
                            countSev(list, "HIGH"),
                            highest,
                            urls
                    );
                })
                .sorted(Comparator.comparingLong(GeoPointItem::totalCount).reversed())
                .toList();
    }

    public List<UrlAssetRiskItem> computeTopAffectedUrls(List<SecurityFinding> findings) {
        Map<String, List<SecurityFinding>> byUrl = findings.stream()
                .filter(f -> f.getTargetUrl() != null && !f.getTargetUrl().isBlank())
                .collect(Collectors.groupingBy(SecurityFinding::getTargetUrl));

        return byUrl.entrySet().stream()
                .map(e -> {
                    List<SecurityFinding> list = e.getValue();
                    SecurityFinding first = list.get(0);
                    String highest = list.stream()
                            .map(SecurityFinding::getSeverity)
                            .max(Comparator.comparingInt(s -> SEVERITY_RANK.getOrDefault(s, 0)))
                            .orElse("INFO");
                    double maxCvss = list.stream()
                            .map(SecurityFinding::getCvssScore)
                            .filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue)
                            .max()
                            .orElse(0.0);
                    List<String> classes = list.stream()
                            .map(SecurityFinding::getVulnClassId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    List<String> runNames = list.stream()
                            .map(SecurityFinding::getRunName)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    return new UrlAssetRiskItem(
                            e.getKey(),
                            extractHost(e.getKey()),
                            first.getRegionName(),
                            first.getProvince(),
                            first.getCity(),
                            first.getCountryCode(),
                            first.getTargetIp(),
                            list.size(),
                            countSev(list, "CRITICAL"),
                            countSev(list, "HIGH"),
                            countSev(list, "MEDIUM"),
                            countSev(list, "LOW"),
                            countSev(list, "INFO"),
                            highest,
                            maxCvss,
                            classes,
                            runNames
                    );
                })
                .sorted(Comparator.comparingLong(UrlAssetRiskItem::criticalCount).reversed()
                        .thenComparing(Comparator.comparingLong(UrlAssetRiskItem::highCount).reversed())
                        .thenComparing(Comparator.comparingLong(UrlAssetRiskItem::totalCount).reversed()))
                .toList();
    }

    private List<VulnClassCountItem> computeTopVulnClasses(List<SecurityFinding> findings) {
        Map<String, List<SecurityFinding>> byClass = findings.stream()
                .filter(f -> f.getVulnClassId() != null && !f.getVulnClassId().isBlank())
                .collect(Collectors.groupingBy(SecurityFinding::getVulnClassId));

        return byClass.entrySet().stream()
                .map(e -> {
                    List<SecurityFinding> list = e.getValue();
                    String name = Optional.ofNullable(list.get(0).getVulnClassName()).orElse(e.getKey());
                    long ch = countSev(list, "CRITICAL") + countSev(list, "HIGH");
                    return new VulnClassCountItem(e.getKey(), name, list.size(), ch);
                })
                .sorted(Comparator.comparingLong(VulnClassCountItem::count).reversed())
                .limit(12)
                .toList();
    }

    private List<TeamOutputItem> computeTeamOutputs(List<AgentTaskExecution> tasks, List<SecurityFinding> findings) {
        Map<String, List<AgentTaskExecution>> byTeam = tasks.stream()
                .collect(Collectors.groupingBy(AgentTaskExecution::getTeam));
        Map<String, Long> findingsByTeam = findings.stream()
                .filter(f -> f.getAgentTeam() != null)
                .collect(Collectors.groupingBy(SecurityFinding::getAgentTeam, Collectors.counting()));

        List<TeamOutputItem> out = new ArrayList<>();
        for (Map.Entry<String, String> entry : TEAM_LABELS.entrySet()) {
            String team = entry.getKey();
            List<AgentTaskExecution> tList = byTeam.getOrDefault(team, List.of());
            int distinctAgents = (int) tList.stream().map(AgentTaskExecution::getAgentId).distinct().count();
            int active = (int) tList.stream().filter(AgentTaskExecution::isActivated).map(AgentTaskExecution::getAgentId).distinct().count();
            int completed = (int) tList.stream().filter(a -> "COMPLETED".equals(a.getStatus())).map(AgentTaskExecution::getAgentId).distinct().count();
            long fCount = findingsByTeam.getOrDefault(team, 0L);
            if (distinctAgents > 0 || fCount > 0) {
                out.add(new TeamOutputItem(team, entry.getValue(), distinctAgents, active, completed, fCount));
            }
        }
        out.sort(Comparator.comparingLong(TeamOutputItem::findingsCount).reversed());
        return out;
    }

    public LedgerStats computeLedgerStats(Long runId) {
        List<LedgerCell> cells = ledgerRepo.findByRunIdOrderByCellIdAsc(runId);
        long total = cells.size();
        long open = cells.stream().filter(c -> "OPEN".equalsIgnoreCase(c.getStatus())).count();
        long closed = cells.stream().filter(c -> "CLOSED".equalsIgnoreCase(c.getStatus())).count();
        long skipDest = cells.stream().filter(c -> "SKIP-DESTRUCTIVE".equalsIgnoreCase(c.getStatus())).count();
        long skipTool = cells.stream().filter(c -> "SKIP-NO-TOOL".equalsIgnoreCase(c.getStatus())).count();
        long na = cells.stream().filter(c -> "N/A".equalsIgnoreCase(c.getStatus())).count();
        long confirmed = cells.stream().filter(c -> "CONFIRMED".equalsIgnoreCase(c.getResult())).count();
        long noResult = cells.stream().filter(c -> "NO-RESULT".equalsIgnoreCase(c.getResult())).count();
        double rate = total == 0 ? 0.0 : Math.round(((total - open) * 1000.0) / total) / 10.0;
        Map<String, Long> byClass = cells.stream()
                .collect(Collectors.groupingBy(LedgerCell::getVulnClass, TreeMap::new, Collectors.counting()));
        return new LedgerStats(total, open, closed, skipDest, skipTool, na, confirmed, noResult, rate, byClass);
    }

    private long countSev(List<SecurityFinding> list, String sev) {
        return list.stream().filter(f -> sev.equalsIgnoreCase(f.getSeverity())).count();
    }

    private String extractHost(String url) {
        try {
            URI u = URI.create(url.contains("://") ? url : "https://" + url);
            return u.getHost() != null ? u.getHost() : url;
        } catch (Exception e) {
            return url;
        }
    }
}
