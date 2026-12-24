package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.dto.SettingsDtos.*;
import com.canjian.multiagent.model.LlmModelConfig;
import com.canjian.multiagent.model.McpServerConfig;
import com.canjian.multiagent.model.ProxyProfile;
import com.canjian.multiagent.repository.LlmModelConfigRepository;
import com.canjian.multiagent.repository.McpServerConfigRepository;
import com.canjian.multiagent.repository.ProxyProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class ConfigManagementService {

    private static final Pattern SAFE_STDIO_CMD = Pattern.compile("^[a-zA-Z0-9_./\\\\:-]{1,200}$");
    private static final int MAX_PROBE_RESPONSE_BYTES = 1024 * 1024;

    private final LlmModelConfigRepository modelRepo;
    private final ProxyProfileRepository proxyRepo;
    private final McpServerConfigRepository mcpRepo;
    private final PlatformProperties properties;
    private final RealtimeEventService realtimeEvents;

    public ConfigManagementService(
            LlmModelConfigRepository modelRepo,
            ProxyProfileRepository proxyRepo,
            McpServerConfigRepository mcpRepo,
            PlatformProperties properties,
            RealtimeEventService realtimeEvents
    ) {
        this.modelRepo = modelRepo;
        this.proxyRepo = proxyRepo;
        this.mcpRepo = mcpRepo;
        this.properties = properties;
        this.realtimeEvents = realtimeEvents;
    }

    // ==================== Model Config CRUD ====================

    public List<ModelConfigView> listModels() {
        return modelRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc().stream()
                .map(this::toModelView)
                .toList();
    }

    public Optional<LlmModelConfig> findModelEntity(Long id) {
        if (id == null) return Optional.empty();
        return modelRepo.findById(id);
    }

    public Optional<LlmModelConfig> findDefaultModelEntity() {
        // An omitted model ID must not silently bind a seeded, untested template.
        Instant cutoff = Instant.now().minus(java.time.Duration.ofHours(24));
        return modelRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc().stream()
                .filter(LlmModelConfig::isEnabled)
                .filter(m -> "SUCCESS".equals(m.getLastTestStatus()))
                .filter(m -> m.getLastTestedAt() != null && m.getLastTestedAt().isAfter(cutoff))
                .findFirst();
    }

    @Transactional
    public ModelConfigView createModel(SaveModelConfigRequest req) {
        LlmModelConfig m = new LlmModelConfig();
        applyModelRequest(m, req, true);
        boolean shouldBeDefault = Boolean.TRUE.equals(req.defaultConfig()) || modelRepo.count() == 0;
        if (shouldBeDefault) {
            clearOtherDefaultModels(null);
            m.setDefaultConfig(true);
        }
        m = modelRepo.save(m);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "models", "action", "created", "id", m.getId()));
        return toModelView(m);
    }

    @Transactional
    public ModelConfigView updateModel(Long id, SaveModelConfigRequest req) {
        LlmModelConfig m = modelRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的模型配置: " + id));
        applyModelRequest(m, req, false);
        if (Boolean.TRUE.equals(req.defaultConfig())) {
            clearOtherDefaultModels(id);
            m.setDefaultConfig(true);
        }
        m = modelRepo.save(m);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "models", "action", "updated", "id", m.getId()));
        return toModelView(m);
    }

    @Transactional
    public ModelConfigView setDefaultModel(Long id) {
        LlmModelConfig m = modelRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的模型配置: " + id));
        clearOtherDefaultModels(id);
        m.setDefaultConfig(true);
        m.setEnabled(true);
        m = modelRepo.save(m);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "models", "action", "default-changed", "id", m.getId()));
        return toModelView(m);
    }

    @Transactional
    public void deleteModel(Long id) {
        LlmModelConfig m = modelRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的模型配置: " + id));
        boolean wasDefault = m.isDefaultConfig();
        modelRepo.deleteById(id);
        if (wasDefault) {
            modelRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc().stream().findFirst().ifPresent(next -> {
                next.setDefaultConfig(true);
                modelRepo.save(next);
            });
        }
        realtimeEvents.broadcast("settings-updated", Map.of("section", "models", "action", "deleted", "id", id));
    }

    @Transactional
    public ConnectivityTestResult testSavedModel(Long id, Long proxyProfileId) {
        LlmModelConfig m = modelRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的模型配置: " + id));
        ConnectivityTestResult res = probeModelEndpoint(
                m.getProvider(), m.getBaseUrl(), m.getModelId(), m.getApiKey(), proxyProfileId);
        m.setLastTestStatus(res.status());
        m.setLastTestMessage(res.message());
        m.setLastLatencyMs(res.latencyMs());
        m.setLastTestedAt(res.testedAt());
        modelRepo.save(m);
        return res;
    }

    public ConnectivityTestResult testDraftModel(TestModelDraftRequest req) {
        String effectiveKey = req.apiKey();
        if ((effectiveKey == null || effectiveKey.isBlank()) && req.existingId() != null) {
            effectiveKey = modelRepo.findById(req.existingId()).map(LlmModelConfig::getApiKey).orElse(null);
        }
        return probeModelEndpoint(req.provider(), req.baseUrl(), req.modelId(), effectiveKey, req.proxyProfileId());
    }

    private ConnectivityTestResult probeModelEndpoint(
            String provider, String rawBaseUrl, String modelId, String apiKey, Long proxyProfileId
    ) {
        Instant now = Instant.now();
        long start = System.currentTimeMillis();
        String prov = provider == null ? "OPENAI_COMPATIBLE" : provider.trim().toUpperCase();
        String base = rawBaseUrl == null ? "" : rawBaseUrl.trim().replaceAll("/+$", "");
        if (base.isBlank() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
            return new ConnectivityTestResult(false, "FAILED", null, 0L,
                    "接口地址格式不正确，请以 http:// 或 https:// 开头", base, now);
        }

        String ssrfErr = validateSafeHttpUrl(base, "OLLAMA".equals(prov));
        if (ssrfErr != null) {
            return new ConnectivityTestResult(false, "FAILED", null, 0L, ssrfErr, base, now);
        }

        if (!"OLLAMA".equals(prov) && (apiKey == null || apiKey.isBlank())) {
            return new ConnectivityTestResult(false, "FAILED", null, 0L,
                    "尚未填写 API 密钥（API Key），请先填入有效密钥后再测试（本地 Ollama 免密钥）", base, now);
        }

        String probeUrl;
        if ("OLLAMA".equals(prov)) {
            probeUrl = base.endsWith("/v1") ? base.substring(0, base.length() - 3) + "/api/tags" : base + "/api/tags";
        } else if ("GEMINI".equals(prov) && base.contains("generativelanguage.googleapis.com")) {
            probeUrl = base + "/models?key=" + (apiKey == null ? "" : apiKey.trim());
        } else {
            probeUrl = base.endsWith("/models") ? base : base + "/models";
        }

        try {
            HttpClient.Builder clientBuilder = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(6))
                    .followRedirects(HttpClient.Redirect.NEVER);

            if (proxyProfileId != null) {
                Optional<ProxyProfile> proxyOpt = proxyRepo.findById(proxyProfileId);
                if (proxyOpt.isPresent()) {
                    ProxyProfile p = proxyOpt.get();
                    if ("HTTP".equalsIgnoreCase(p.getProtocol()) || "HTTPS".equalsIgnoreCase(p.getProtocol())) {
                        clientBuilder.proxy(ProxySelector.of(new InetSocketAddress(p.getHost(), p.getPort())));
                    }
                }
            }

            HttpClient client = clientBuilder.build();
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(probeUrl))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .header("Accept", "application/json");

            if ("ANTHROPIC".equals(prov)) {
                reqBuilder.header("x-api-key", apiKey.trim());
                reqBuilder.header("anthropic-version", "2023-06-01");
            } else if (!"OLLAMA".equals(prov) && !("GEMINI".equals(prov) && base.contains("generativelanguage.googleapis.com"))) {
                reqBuilder.header("Authorization", "Bearer " + apiKey.trim());
            }

            HttpResponse<InputStream> resp = client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            long latency = System.currentTimeMillis() - start;
            int code = resp.statusCode();
            String safeProbeUrl = probeUrl.replaceAll("key=[^&]+", "key=***");

            if (code >= 200 && code < 300) {
                String body = readProbeBodyBounded(resp.body());
                boolean hasModel = modelId != null && !modelId.isBlank() && body.contains(modelId.trim());
                String msg = hasModel
                        ? "连通性正常（HTTP " + code + "），已验证接口可达且发现目标模型 " + modelId + "（延迟 " + latency + "ms）"
                        : "接口连通性正常（HTTP " + code + "，延迟 " + latency + "ms），可用于多智能体协同调度";
                return new ConnectivityTestResult(true, "SUCCESS", code, latency, msg, safeProbeUrl, Instant.now());
            }
            if (code == 401 || code == 403) {
                return new ConnectivityTestResult(false, "FAILED", code, latency,
                        "接口网络可达，但鉴权失败（HTTP " + code + "），请检查 API 密钥权限或是否过期", safeProbeUrl, Instant.now());
            }
            return new ConnectivityTestResult(false, "FAILED", code, latency,
                    "接口返回异常状态码 HTTP " + code + "（延迟 " + latency + "ms），请检查接口路径是否兼容", safeProbeUrl, Instant.now());
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            String safeProbeUrl = probeUrl.replaceAll("key=[^&]+", "key=***");
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return new ConnectivityTestResult(false, "FAILED", null, latency,
                    "无法连接到模型接口（" + reason + "），请检查地址、本地服务是否启动或配置网络代理", safeProbeUrl, Instant.now());
        }
    }

    private void applyModelRequest(LlmModelConfig m, SaveModelConfigRequest req, boolean isCreate) {
        m.setName(req.name().trim());
        m.setProvider(req.provider().trim().toUpperCase());
        m.setBaseUrl(req.baseUrl().trim());
        m.setModelId(req.modelId().trim());
        if (isCreate || (req.apiKey() != null && !req.apiKey().isBlank())) {
            m.setApiKey(req.apiKey() != null ? req.apiKey().trim() : "");
        }
        m.setTemperature(req.temperature() != null ? req.temperature() : 0.2);
        m.setMaxTokens(req.maxTokens() != null ? req.maxTokens() : 8192);
        m.setTimeoutSeconds(req.timeoutSeconds() != null ? req.timeoutSeconds() : 120);
        m.setRoleBinding(req.roleBinding() != null && !req.roleBinding().isBlank() ? req.roleBinding().trim().toUpperCase() : "ALL");
        m.setEnabled(req.enabled() == null || req.enabled());
        m.setNotes(req.notes());
    }

    private void clearOtherDefaultModels(Long keepId) {
        for (LlmModelConfig item : modelRepo.findAll()) {
            if (item.isDefaultConfig() && (keepId == null || !item.getId().equals(keepId))) {
                item.setDefaultConfig(false);
                modelRepo.save(item);
            }
        }
    }

    // ==================== Proxy Profile CRUD ====================

    public List<ProxyProfileView> listProxies() {
        return proxyRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc().stream()
                .map(this::toProxyView)
                .toList();
    }

    public Optional<ProxyProfile> findProxyEntity(Long id) {
        if (id == null) return Optional.empty();
        return proxyRepo.findById(id);
    }

    @Transactional
    public ProxyProfileView createProxy(SaveProxyProfileRequest req) {
        ProxyProfile p = new ProxyProfile();
        applyProxyRequest(p, req, true);
        boolean shouldBeDefault = Boolean.TRUE.equals(req.defaultConfig()) || proxyRepo.count() == 0;
        if (shouldBeDefault) {
            clearOtherDefaultProxies(null);
            p.setDefaultConfig(true);
        }
        p = proxyRepo.save(p);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "proxies", "action", "created", "id", p.getId()));
        return toProxyView(p);
    }

    @Transactional
    public ProxyProfile createProxyEntityDirect(
            String name, String protocol, String host, Integer port,
            String username, String password, String bypassHosts
    ) {
        ProxyProfile p = new ProxyProfile();
        p.setName(name != null && !name.isBlank() ? name.trim() : "自定义代理 " + host + ":" + port);
        p.setProtocol(protocol != null && !protocol.isBlank() ? protocol.trim().toUpperCase() : "HTTP");
        p.setHost(host.trim());
        p.setPort(port != null ? port : 8080);
        p.setUsername(username != null ? username.trim() : null);
        p.setPassword(password != null ? password.trim() : null);
        p.setExitRegion("任务发起时自定义");
        p.setBypassHosts(bypassHosts != null && !bypassHosts.isBlank() ? bypassHosts.trim() : "localhost,127.0.0.1");
        p.setEnabled(true);
        p = proxyRepo.save(p);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "proxies", "action", "created", "id", p.getId()));
        return p;
    }

    @Transactional
    public ProxyProfileView updateProxy(Long id, SaveProxyProfileRequest req) {
        ProxyProfile p = proxyRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的代理配置: " + id));
        applyProxyRequest(p, req, false);
        if (Boolean.TRUE.equals(req.defaultConfig())) {
            clearOtherDefaultProxies(id);
            p.setDefaultConfig(true);
        }
        p = proxyRepo.save(p);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "proxies", "action", "updated", "id", p.getId()));
        return toProxyView(p);
    }

    @Transactional
    public ProxyProfileView setDefaultProxy(Long id) {
        ProxyProfile p = proxyRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的代理配置: " + id));
        clearOtherDefaultProxies(id);
        p.setDefaultConfig(true);
        p.setEnabled(true);
        p = proxyRepo.save(p);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "proxies", "action", "default-changed", "id", p.getId()));
        return toProxyView(p);
    }

    @Transactional
    public void deleteProxy(Long id) {
        ProxyProfile p = proxyRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的代理配置: " + id));
        boolean wasDefault = p.isDefaultConfig();
        proxyRepo.deleteById(id);
        if (wasDefault) {
            proxyRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc().stream().findFirst().ifPresent(next -> {
                next.setDefaultConfig(true);
                proxyRepo.save(next);
            });
        }
        realtimeEvents.broadcast("settings-updated", Map.of("section", "proxies", "action", "deleted", "id", id));
    }

    @Transactional
    public ConnectivityTestResult testSavedProxy(Long id) {
        ProxyProfile p = proxyRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的代理配置: " + id));
        ConnectivityTestResult res = probeProxySocket(p.getProtocol(), p.getHost(), p.getPort());
        p.setLastCheckStatus(res.status());
        p.setLastCheckMessage(res.message());
        p.setLastLatencyMs(res.latencyMs());
        p.setLastCheckedAt(res.testedAt());
        proxyRepo.save(p);
        return res;
    }

    public ConnectivityTestResult testDraftProxy(TestProxyDraftRequest req) {
        return probeProxySocket(req.protocol(), req.host(), req.port());
    }

    private ConnectivityTestResult probeProxySocket(String protocol, String host, Integer port) {
        Instant now = Instant.now();
        String proto = (protocol == null || protocol.isBlank()) ? "HTTP" : protocol.trim().toUpperCase();
        String cleanHost = host == null ? "" : host.trim();
        int cleanPort = port == null ? 8080 : port;
        String endpoint = proto + "://" + cleanHost + ":" + cleanPort;

        if (cleanHost.isBlank() || cleanPort < 1 || cleanPort > 65535) {
            return new ConnectivityTestResult(false, "UNREACHABLE", null, 0L,
                    "代理主机或端口不合法（端口范围 1~65535）", endpoint, now);
        }

        String hostErr = validateSafeProxyHost(cleanHost);
        if (hostErr != null) {
            return new ConnectivityTestResult(false, "UNREACHABLE", null, 0L, hostErr, endpoint, now);
        }

        long start = System.currentTimeMillis();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(cleanHost, cleanPort), 4000);
            long latency = System.currentTimeMillis() - start;
            return new ConnectivityTestResult(true, "REACHABLE", null, latency,
                    "代理端口 TCP 握手成功（" + endpoint + "，延迟 " + latency + "ms）", endpoint, Instant.now());
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return new ConnectivityTestResult(false, "UNREACHABLE", null, latency,
                    "代理端口无法连接（" + endpoint + "：" + reason + "），请确认代理服务已启动且端口放行", endpoint, Instant.now());
        }
    }

    private void applyProxyRequest(ProxyProfile p, SaveProxyProfileRequest req, boolean isCreate) {
        String proto = req.protocol() != null && !req.protocol().isBlank() ? req.protocol().trim().toUpperCase(Locale.ROOT) : "HTTP";
        if (!List.of("HTTP", "HTTPS", "SOCKS5", "SOCKS4").contains(proto)) {
            throw new IllegalArgumentException("不支持的代理协议类型: " + proto);
        }
        String host = req.host().trim();
        String hostErr = validateSafeProxyHost(host);
        if (hostErr != null) {
            throw new IllegalArgumentException(hostErr);
        }
        p.setName(req.name().trim());
        p.setProtocol(proto);
        p.setHost(host);
        p.setPort(req.port() != null ? req.port() : 8080);
        p.setUsername(req.username() != null ? req.username().trim() : null);
        if (isCreate || (req.password() != null && !req.password().isBlank())) {
            p.setPassword(req.password() != null ? req.password().trim() : null);
        }
        p.setExitRegion(req.exitRegion() != null && !req.exitRegion().isBlank() ? req.exitRegion().trim() : "自定义出口");
        p.setBypassHosts(req.bypassHosts() != null ? req.bypassHosts().trim() : "localhost,127.0.0.1");
        p.setEnabled(req.enabled() == null || req.enabled());
        p.setNotes(req.notes());
    }

    private void clearOtherDefaultProxies(Long keepId) {
        for (ProxyProfile item : proxyRepo.findAll()) {
            if (item.isDefaultConfig() && (keepId == null || !item.getId().equals(keepId))) {
                item.setDefaultConfig(false);
                proxyRepo.save(item);
            }
        }
    }

    // ==================== Summary & View Converters ====================

    public SettingsSummary getSummary() {
        List<LlmModelConfig> models = modelRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc();
        List<ProxyProfile> proxies = proxyRepo.findAllByOrderByDefaultConfigDescUpdatedAtDesc();

        LlmModelConfig defModel = models.stream().filter(LlmModelConfig::isDefaultConfig).findFirst()
                .orElse(models.isEmpty() ? null : models.get(0));
        ProxyProfile defProxy = proxies.stream().filter(ProxyProfile::isDefaultConfig).findFirst()
                .orElse(proxies.isEmpty() ? null : proxies.get(0));

        long enabledModels = models.stream().filter(LlmModelConfig::isEnabled).count();
        // A keyless local provider is not a configured API key or a connectivity result.
        long keyModels = models.stream()
                .filter(m -> m.getApiKey() != null && !m.getApiKey().isBlank())
                .count();
        long enabledProxies = proxies.stream().filter(ProxyProfile::isEnabled).count();

        long totalMcp = mcpRepo.count();
        long enabledMcp = mcpRepo.findAllByOrderByEnabledDescUpdatedAtDesc().stream().filter(McpServerConfig::isEnabled).count();
        return new SettingsSummary(
                models.size(),
                enabledModels,
                keyModels,
                defModel != null ? defModel.getId() : null,
                defModel != null ? defModel.getName() + " (" + defModel.getModelId() + ")" : "未配置默认模型",
                proxies.size(),
                enabledProxies,
                defProxy != null ? defProxy.getId() : null,
                defProxy != null ? defProxy.getProtocol() + "://" + defProxy.getHost() + ":" + defProxy.getPort() : "未配置代理节点",
                totalMcp,
                enabledMcp
        );
    }

    // ==================== MCP Tool Server Config CRUD ====================

    public List<McpServerView> listMcpServers() {
        return mcpRepo.findAllByOrderByEnabledDescUpdatedAtDesc().stream()
                .map(this::toMcpView)
                .toList();
    }

    public List<McpServerConfig> findMcpEntities(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return mcpRepo.findAllById(ids);
    }

    @Transactional
    public McpServerView createMcpServer(SaveMcpServerRequest req) {
        String code = req.code().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
        if (code.isBlank()) throw new IllegalArgumentException("MCP 服务编码不能为空");
        if (mcpRepo.findByCodeIgnoreCase(code).isPresent()) {
            throw new IllegalStateException("MCP 服务编码已存在: " + code);
        }
        McpServerConfig cfg = new McpServerConfig();
        cfg.setCode(code);
        applyMcpRequest(cfg, req, true);
        cfg = mcpRepo.save(cfg);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "mcp", "action", "created", "id", cfg.getId()));
        return toMcpView(cfg);
    }

    @Transactional
    public McpServerView updateMcpServer(Long id, SaveMcpServerRequest req) {
        McpServerConfig cfg = mcpRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的 MCP 服务配置: " + id));
        applyMcpRequest(cfg, req, false);
        cfg = mcpRepo.save(cfg);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "mcp", "action", "updated", "id", cfg.getId()));
        return toMcpView(cfg);
    }

    @Transactional
    public void deleteMcpServer(Long id) {
        if (!mcpRepo.existsById(id)) {
            throw new IllegalArgumentException("未找到指定的 MCP 服务配置: " + id);
        }
        mcpRepo.deleteById(id);
        realtimeEvents.broadcast("settings-updated", Map.of("section", "mcp", "action", "deleted", "id", id));
    }

    @Transactional
    public ConnectivityTestResult testMcpServer(Long id) {
        McpServerConfig cfg = mcpRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的 MCP 服务配置: " + id));
        Instant now = Instant.now();
        long start = System.currentTimeMillis();
        ConnectivityTestResult res;

        String transport = cfg.getTransportType() == null ? "STREAMABLE_HTTP" : cfg.getTransportType().toUpperCase(Locale.ROOT);
        String target = cfg.getEndpointOrCommand() == null ? "" : cfg.getEndpointOrCommand().trim();

        if ("STDIO".equals(transport)) {
            // Safe existence check only — never executes arbitrary shell arguments!
            if (!SAFE_STDIO_CMD.matcher(target).matches()) {
                res = new ConnectivityTestResult(false, "FAILED", null, 0L,
                        "STDIO 命令名包含不安全字符（拒绝执行含管道/重定向/元字符的命令）", target, now);
            } else {
                boolean exists = isCommandAvailableOnHost(target);
                long lat = System.currentTimeMillis() - start;
                res = exists
                        ? new ConnectivityTestResult(true, "SUCCESS", null, lat,
                        "已在本机检测到可执行程序「" + target + "」（仅校验文件存在性，未执行危险参数）", target, now)
                        : new ConnectivityTestResult(false, "FAILED", null, lat,
                        "未在系统 PATH 中检测到可执行程序「" + target + "」，请先安装或填写完整路径", target, now);
            }
        } else {
            String ssrfErr = validateSafeHttpUrl(target, true);
            if (ssrfErr != null) {
                res = new ConnectivityTestResult(false, "FAILED", null, 0L, ssrfErr, target, now);
            } else {
                try {
                    HttpClient client = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(5))
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .build();
                    HttpRequest.Builder rb = HttpRequest.newBuilder()
                            .uri(URI.create(target))
                            .timeout(Duration.ofSeconds(6))
                            .GET()
                            .header("Accept", "application/json, text/event-stream");
                    if (cfg.getAuthTokenSecret() != null && !cfg.getAuthTokenSecret().isBlank()) {
                        String hdr = (cfg.getAuthHeaderName() == null || cfg.getAuthHeaderName().isBlank())
                                ? "Authorization" : cfg.getAuthHeaderName().trim();
                        rb.header(hdr, cfg.getAuthTokenSecret().trim());
                    }
                    HttpResponse<Void> resp = client.send(rb.build(), HttpResponse.BodyHandlers.discarding());
                    long lat = System.currentTimeMillis() - start;
                    int code = resp.statusCode();
                    boolean ok = (code >= 200 && code < 400) || code == 405;
                    res = new ConnectivityTestResult(ok, ok ? "SUCCESS" : "FAILED", code, lat,
                            ok ? "MCP 端点可达（HTTP " + code + "，延迟 " + lat + "ms）"
                                    : "MCP 端点返回异常 HTTP " + code + "（延迟 " + lat + "ms）",
                            target, now);
                } catch (Exception e) {
                    long lat = System.currentTimeMillis() - start;
                    res = new ConnectivityTestResult(false, "FAILED", null, lat,
                            "MCP 端点连接失败：" + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()),
                            target, now);
                }
            }
        }

        cfg.setLastTestStatus(res.status());
        cfg.setLastTestMessage(res.message());
        cfg.setLastLatencyMs(res.latencyMs());
        cfg.setLastTestedAt(res.testedAt());
        mcpRepo.save(cfg);
        return res;
    }

    private void applyMcpRequest(McpServerConfig cfg, SaveMcpServerRequest req, boolean isCreate) {
        cfg.setName(req.name().trim());
        String t = req.transportType().trim().toUpperCase(Locale.ROOT);
        if (!List.of("STDIO", "SSE", "STREAMABLE_HTTP").contains(t)) {
            throw new IllegalArgumentException("不支持的 MCP 传输类型: " + t);
        }
        String endpoint = req.endpointOrCommand().trim();
        if ("STDIO".equals(t) && !SAFE_STDIO_CMD.matcher(endpoint).matches()) {
            throw new IllegalArgumentException("STDIO 启动命令仅允许安全程序名或路径，禁止包含命令注入元字符");
        }
        if (!"STDIO".equals(t)) {
            String err = validateSafeHttpUrl(endpoint, true);
            if (err != null) throw new IllegalArgumentException(err);
        }
        cfg.setTransportType(t);
        cfg.setEndpointOrCommand(endpoint);
        cfg.setArgsJson(req.argsJson() != null && !req.argsJson().isBlank() ? req.argsJson().trim() : "[]");
        cfg.setEnvKeysJson(req.envKeysJson() != null && !req.envKeysJson().isBlank() ? req.envKeysJson().trim() : "[]");
        cfg.setAuthHeaderName(req.authHeaderName() != null && !req.authHeaderName().isBlank() ? req.authHeaderName().trim() : "Authorization");
        if (isCreate || (req.authTokenSecret() != null && !req.authTokenSecret().isBlank())) {
            cfg.setAuthTokenSecret(req.authTokenSecret() != null ? req.authTokenSecret().trim() : "");
        }
        cfg.setCapabilitiesJson(req.capabilitiesJson() != null && !req.capabilitiesJson().isBlank() ? req.capabilitiesJson().trim() : "[]");
        cfg.setBoundAgentIdsJson(req.boundAgentIdsJson() != null && !req.boundAgentIdsJson().isBlank() ? req.boundAgentIdsJson().trim() : "[]");
        cfg.setTimeoutSeconds(req.timeoutSeconds() != null ? Math.max(5, Math.min(300, req.timeoutSeconds())) : 30);
        cfg.setEnabled(req.enabled() == null || req.enabled());
        cfg.setNotes(req.notes());
    }

    public McpServerView toMcpView(McpServerConfig c) {
        boolean hasTok = c.getAuthTokenSecret() != null && !c.getAuthTokenSecret().isBlank();
        return new McpServerView(
                c.getId(), c.getName(), c.getCode(), c.getTransportType(), c.getEndpointOrCommand(),
                c.getArgsJson(), c.getEnvKeysJson(), c.getAuthHeaderName(), hasTok, maskSecret(c.getAuthTokenSecret()),
                c.getCapabilitiesJson(), c.getBoundAgentIdsJson(), c.getTimeoutSeconds(), c.isEnabled(),
                c.getLastTestStatus(), c.getLastTestMessage(), c.getLastLatencyMs(), c.getLastTestedAt(),
                c.getNotes(), c.getCreatedAt(), c.getUpdatedAt()
        );
    }

    private boolean isCommandAvailableOnHost(String cmd) {
        try {
            Path p = Path.of(cmd);
            if (p.isAbsolute()) return Files.isRegularFile(p);
            String pathEnv = System.getenv("PATH");
            if (pathEnv == null) return false;
            String sep = properties.isWindows() ? ";" : ":";
            List<String> exts = properties.isWindows() ? List.of("", ".exe", ".cmd", ".bat") : List.of("");
            for (String dir : pathEnv.split(Pattern.quote(sep))) {
                if (dir.isBlank()) continue;
                for (String ext : exts) {
                    if (Files.isRegularFile(Path.of(dir, cmd + ext))) return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public String validateSafeProxyHost(String host) {
        try {
            if (host == null || host.isBlank()) return "代理主机不能为空";
            String lh = host.trim().toLowerCase(Locale.ROOT);
            if ("metadata.google.internal".equals(lh) || lh.endsWith(".metadata.internal")) {
                return "SSRF 防护拦截：禁止将云实例元数据地址配置为代理主机";
            }
            InetAddress[] addrs = InetAddress.getAllByName(lh);
            for (InetAddress addr : addrs) {
                if (addr.isLinkLocalAddress() || addr.isAnyLocalAddress() || addr.isMulticastAddress()) {
                    return "SSRF 防护拦截：禁止探测链路本地 / 云元数据 / 组播地址 (" + addr.getHostAddress() + ")";
                }
            }
            return null;
        } catch (Exception e) {
            return "代理主机解析失败：" + e.getMessage();
        }
    }

    /**
     * SSRF defense: block non-HTTP(S) schemes, cloud instance metadata (169.254.x.x / fd00::),
     * unspecified addresses (0.0.0.0 / ::), and unless explicitly permitted, loopback/link-local targets.
     */
    public String validateSafeHttpUrl(String rawUrl, boolean allowLocalhost) {
        try {
            URI uri = URI.create(rawUrl);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return "SSRF 防护拦截：仅允许 http:// 或 https:// 协议地址";
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return "接口地址缺少合法主机名";
            }
            String lh = host.toLowerCase(Locale.ROOT);
            if ("metadata.google.internal".equals(lh) || lh.endsWith(".metadata.internal")) {
                return "SSRF 防护拦截：禁止访问云实例元数据服务地址";
            }
            InetAddress[] addrs = InetAddress.getAllByName(host);
            for (InetAddress addr : addrs) {
                if (addr.isLinkLocalAddress() || addr.isAnyLocalAddress() || addr.isMulticastAddress()) {
                    return "SSRF 防护拦截：禁止访问链路本地 / 元数据 / 广播地址 (" + addr.getHostAddress() + ")";
                }
                if (addr.isLoopbackAddress() && !allowLocalhost && !properties.isAllowPrivateProbeUrls()) {
                    return "SSRF 防护拦截：非本地服务类型禁止探测回环地址 (" + addr.getHostAddress() + ")";
                }
            }
            return null;
        } catch (Exception e) {
            return "接口 URL 解析失败或域名不可达：" + e.getMessage();
        }
    }

    private static String readProbeBodyBounded(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream(8192)) {
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) >= 0) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_PROBE_RESPONSE_BYTES) {
                    throw new IllegalArgumentException("Probe response exceeds the 1 MiB safety limit");
                }
                out.write(buffer, 0, read);
            }
            return out.toString(java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    public ModelConfigView toModelView(LlmModelConfig m) {
        boolean hasKey = m.getApiKey() != null && !m.getApiKey().isBlank();
        return new ModelConfigView(
                m.getId(),
                m.getName(),
                m.getProvider(),
                m.getBaseUrl(),
                m.getModelId(),
                hasKey,
                maskSecret(m.getApiKey()),
                m.getTemperature(),
                m.getMaxTokens(),
                m.getTimeoutSeconds(),
                m.getRoleBinding(),
                m.isEnabled(),
                m.isDefaultConfig(),
                m.getLastTestStatus(),
                m.getLastTestMessage(),
                m.getLastLatencyMs(),
                m.getLastTestedAt(),
                m.getNotes(),
                m.getCreatedAt(),
                m.getUpdatedAt()
        );
    }

    public ProxyProfileView toProxyView(ProxyProfile p) {
        boolean hasPwd = p.getPassword() != null && !p.getPassword().isBlank();
        return new ProxyProfileView(
                p.getId(),
                p.getName(),
                p.getProtocol(),
                p.getHost(),
                p.getPort(),
                p.getUsername(),
                hasPwd,
                p.getExitRegion(),
                p.getBypassHosts(),
                p.isEnabled(),
                p.isDefaultConfig(),
                p.getLastCheckStatus(),
                p.getLastCheckMessage(),
                p.getLastLatencyMs(),
                p.getLastCheckedAt(),
                p.getNotes(),
                p.getCreatedAt(),
                p.getUpdatedAt()
        );
    }

    private String maskSecret(String secret) {
        if (secret == null || secret.isBlank()) return "";
        String s = secret.trim();
        if (s.length() <= 8) return "****" + s.substring(Math.max(0, s.length() - 2));
        return s.substring(0, 4) + "****" + s.substring(s.length() - 4);
    }
}
