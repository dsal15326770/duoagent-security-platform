package com.canjian.multiagent.dto;

import java.time.Instant;

public class SettingsDtos {

    public record ModelConfigView(
            Long id,
            String name,
            String provider,
            String baseUrl,
            String modelId,
            boolean hasApiKey,
            String apiKeyMasked,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            String roleBinding,
            boolean enabled,
            boolean defaultConfig,
            String lastTestStatus,
            String lastTestMessage,
            Long lastLatencyMs,
            Instant lastTestedAt,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ProxyProfileView(
            Long id,
            String name,
            String protocol,
            String host,
            Integer port,
            String username,
            boolean hasPassword,
            String exitRegion,
            String bypassHosts,
            boolean enabled,
            boolean defaultConfig,
            String lastCheckStatus,
            String lastCheckMessage,
            Long lastLatencyMs,
            Instant lastCheckedAt,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ConnectivityTestResult(
            boolean success,
            String status,
            Integer httpStatus,
            long latencyMs,
            String message,
            String endpointTested,
            Instant testedAt
    ) {}

    public record McpServerView(
            Long id,
            String name,
            String code,
            String transportType,
            String endpointOrCommand,
            String argsJson,
            String envKeysJson,
            String authHeaderName,
            boolean hasAuthToken,
            String authTokenMasked,
            String capabilitiesJson,
            String boundAgentIdsJson,
            Integer timeoutSeconds,
            boolean enabled,
            String lastTestStatus,
            String lastTestMessage,
            Long lastLatencyMs,
            Instant lastTestedAt,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record SettingsSummary(
            long totalModels,
            long enabledModels,
            long configuredKeyModels,
            Long defaultModelId,
            String defaultModelName,
            long totalProxies,
            long enabledProxies,
            Long defaultProxyId,
            String defaultProxyLabel,
            long totalMcpServers,
            long enabledMcpServers
    ) {}
}
