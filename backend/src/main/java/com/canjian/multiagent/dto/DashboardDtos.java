package com.canjian.multiagent.dto;

import com.canjian.multiagent.model.SecurityFinding;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public class DashboardDtos {

    public record OverviewResponse(
            KpiSummary kpi,
            List<RunMetricItem> perRunTrend,
            List<SeverityCountItem> severityDistribution,
            List<CategoryCountItem> categoryDistribution,
            List<RegionDistributionItem> chinaRegionDistribution,
            List<RegionDistributionItem> globalRegionDistribution,
            List<GeoPointItem> geoPoints,
            List<UrlAssetRiskItem> topAffectedUrls,
            List<VulnClassCountItem> topVulnClasses,
            List<TeamOutputItem> agentTeamOutputs,
            List<SecurityFinding> recentFindings,
            Instant generatedAt
    ) {}

    public record KpiSummary(
            int totalRuns,
            int activeRuns,
            long totalFindings,
            long criticalCount,
            long highCount,
            long mediumCount,
            long lowCount,
            long infoCount,
            long zdayCount,
            long chainCount,
            long affectedUrlCount,
            long affectedRegionCount,
            double avgCvss,
            double ledgerClosureRate,
            long totalLedgerCells,
            long closedLedgerCells,
            double verifierPassRate,
            int activeAgentsCount
    ) {}

    public record RunMetricItem(
            Long runId,
            String runCode,
            String runName,
            String targetUrl,
            String regionName,
            String countryCode,
            String province,
            String city,
            String currentPhase,
            String status,
            Instant startedAt,
            long totalFindings,
            long criticalCount,
            long highCount,
            long mediumCount,
            long lowCount,
            long infoCount,
            long zdayCount,
            long chainCount,
            long affectedUrls
    ) {}

    public record SeverityCountItem(
            String severity,
            String label,
            long count,
            double percentage
    ) {}

    public record CategoryCountItem(
            String category,
            long count
    ) {}

    public record RegionDistributionItem(
            String name,
            String province,
            String countryCode,
            String countryName,
            long totalCount,
            long criticalCount,
            long highCount,
            long mediumCount,
            long lowCount,
            long infoCount,
            long urlCount,
            double latitude,
            double longitude
    ) {}

    public record GeoPointItem(
            String name,
            String city,
            String province,
            String countryCode,
            String countryName,
            double longitude,
            double latitude,
            long totalCount,
            long criticalCount,
            long highCount,
            String highestSeverity,
            List<String> sampleUrls
    ) {}

    public record UrlAssetRiskItem(
            String targetUrl,
            String host,
            String regionName,
            String province,
            String city,
            String countryCode,
            String targetIp,
            long totalCount,
            long criticalCount,
            long highCount,
            long mediumCount,
            long lowCount,
            long infoCount,
            String highestSeverity,
            double maxCvss,
            List<String> vulnClasses,
            List<String> runNames
    ) {}

    public record VulnClassCountItem(
            String vulnClassId,
            String vulnClassName,
            long count,
            long criticalHighCount
    ) {}

    public record TeamOutputItem(
            String team,
            String teamLabel,
            int totalAgents,
            int activeAgents,
            int completedAgents,
            long findingsCount
    ) {}

    public record LedgerStats(
            long totalCells,
            long openCount,
            long closedCount,
            long skipDestructiveCount,
            long skipNoToolCount,
            long naCount,
            long confirmedCount,
            long noResultCount,
            double closureRate,
            Map<String, Long> byVulnClass
    ) {}
}
