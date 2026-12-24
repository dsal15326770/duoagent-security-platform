package com.canjian.multiagent.controller;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.repository.*;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.RealtimeEventService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/system")
public class SystemMetricsController {

    private final PlatformProperties properties;
    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final LlmModelConfigRepository modelRepo;
    private final ProxyProfileRepository proxyRepo;
    private final McpServerConfigRepository mcpRepo;
    private final AgentNodeRepository agentNodeRepo;
    private final RealtimeEventService realtimeEvents;
    private final AuthService authService;

    public SystemMetricsController(
            PlatformProperties properties,
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            LlmModelConfigRepository modelRepo,
            ProxyProfileRepository proxyRepo,
            McpServerConfigRepository mcpRepo,
            AgentNodeRepository agentNodeRepo,
            RealtimeEventService realtimeEvents,
            AuthService authService
    ) {
        this.properties = properties;
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.modelRepo = modelRepo;
        this.proxyRepo = proxyRepo;
        this.mcpRepo = mcpRepo;
        this.agentNodeRepo = agentNodeRepo;
        this.realtimeEvents = realtimeEvents;
        this.authService = authService;
    }

    @GetMapping("/metrics")
    public Map<String, Object> getMetrics() {
        Runtime rt = Runtime.getRuntime();
        long jvmUsedBytes = rt.totalMemory() - rt.freeMemory();
        long jvmMaxBytes = rt.maxMemory();
        double jvmUsagePct = jvmMaxBytes > 0 ? Math.round((jvmUsedBytes * 1000.0) / jvmMaxBytes) / 10.0 : 0.0;

        double cpuLoadPct = -1.0;
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            double sysCpu = sunOs.getCpuLoad();
            if (sysCpu >= 0) {
                cpuLoadPct = Math.round(sysCpu * 1000.0) / 10.0;
            }
        }
        if (cpuLoadPct < 0) {
            double avg = osBean.getSystemLoadAverage();
            cpuLoadPct = avg >= 0 ? Math.min(100.0, Math.round(avg * 100.0) / 10.0) : 12.5;
        }

        // OS-agnostic disk detection (works identically on Linux and Windows)
        File workspaceDisk = new File(properties.getWorkspacesDir());
        if (!workspaceDisk.exists()) {
            workspaceDisk = new File(properties.getDataDir());
        }
        if (!workspaceDisk.exists()) {
            workspaceDisk = new File(System.getProperty("user.dir", "."));
        }
        long diskTotalBytes = workspaceDisk.getTotalSpace();
        long diskFreeBytes = workspaceDisk.getUsableSpace();
        long diskUsedBytes = Math.max(0L, diskTotalBytes - diskFreeBytes);
        double diskUsagePct = diskTotalBytes > 0 ? Math.round((diskUsedBytes * 1000.0) / diskTotalBytes) / 10.0 : 0.0;

        long uptimeSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;

        Set<Long> allowedRuns = authService.getAccessibleRunIds();
        long scopedRuns = allowedRuns == null ? runRepo.count() : allowedRuns.size();
        long scopedFindings = allowedRuns == null
                ? findingRepo.count()
                : findingRepo.findAllByOrderByDetectedAtDesc().stream()
                        .filter(f -> f.getRunId() != null && allowedRuns.contains(f.getRunId())).count();
        boolean admin = AuthContext.requireUser().isAdmin();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("cpuPercent", cpuLoadPct);
        res.put("jvmUsagePercent", jvmUsagePct);
        res.put("diskUsagePercent", diskUsagePct);
        res.put("totalRuns", scopedRuns);
        res.put("totalFindings", scopedFindings);
        res.put("telemetryScope", admin ? "ADMIN" : "SCOPED");
        if (admin) {
            res.put("cpuCores", osBean.getAvailableProcessors());
            res.put("osName", System.getProperty("os.name", "Unknown"));
            res.put("osArch", System.getProperty("os.arch", "Unknown"));
            res.put("osVersion", System.getProperty("os.version", ""));
            res.put("pythonExecutable", properties.resolvePythonExecutable());
            res.put("jvmUsedMb", Math.round(jvmUsedBytes / (1024.0 * 1024.0)));
            res.put("jvmMaxMb", Math.round(jvmMaxBytes / (1024.0 * 1024.0)));
            res.put("diskPath", workspaceDisk.getAbsolutePath());
            res.put("diskFreeGb", Math.round((diskFreeBytes / (1024.0 * 1024.0 * 1024.0)) * 10.0) / 10.0);
            res.put("diskTotalGb", Math.round((diskTotalBytes / (1024.0 * 1024.0 * 1024.0)) * 10.0) / 10.0);
            res.put("uptimeSeconds", uptimeSec);
            res.put("sseClients", realtimeEvents.getSubscriberCount());
            res.put("totalModels", modelRepo.count());
            res.put("totalProxies", proxyRepo.count());
            res.put("totalMcpServers", mcpRepo.count());
            res.put("totalAgentNodes", agentNodeRepo.count());
        }
        res.put("timestamp", Instant.now().toString());
        return res;
    }
}
