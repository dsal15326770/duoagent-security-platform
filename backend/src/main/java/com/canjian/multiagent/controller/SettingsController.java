package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.*;
import com.canjian.multiagent.dto.SettingsDtos.*;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.ConfigManagementService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final ConfigManagementService configService;
    private final AuthService authService;

    public SettingsController(ConfigManagementService configService, AuthService authService) {
        this.configService = configService;
        this.authService = authService;
    }

    @GetMapping("/summary")
    public SettingsSummary summary() {
        return configService.getSummary();
    }

    // ---------- AI Model Configs (Read: authenticated masked; Write/Test: ADMIN only) ----------

    @GetMapping("/models")
    public List<ModelConfigView> listModels() {
        return configService.listModels();
    }

    @PostMapping("/models")
    public ModelConfigView createModel(@Valid @RequestBody SaveModelConfigRequest req) {
        authService.requireAdmin();
        return configService.createModel(req);
    }

    @PutMapping("/models/{id}")
    public ModelConfigView updateModel(@PathVariable Long id, @Valid @RequestBody SaveModelConfigRequest req) {
        authService.requireAdmin();
        return configService.updateModel(id, req);
    }

    @PostMapping("/models/{id}/set-default")
    public ModelConfigView setDefaultModel(@PathVariable Long id) {
        authService.requireAdmin();
        return configService.setDefaultModel(id);
    }

    @DeleteMapping("/models/{id}")
    public Map<String, Object> deleteModel(@PathVariable Long id) {
        authService.requireAdmin();
        configService.deleteModel(id);
        return Map.of("deleted", true, "id", id);
    }

    @PostMapping("/models/{id}/test")
    public ConnectivityTestResult testModel(@PathVariable Long id, @RequestParam(required = false) Long proxyProfileId) {
        authService.requireAdmin();
        return configService.testSavedModel(id, proxyProfileId);
    }

    @PostMapping("/models/test-draft")
    public ConnectivityTestResult testModelDraft(@Valid @RequestBody TestModelDraftRequest req) {
        authService.requireAdmin();
        return configService.testDraftModel(req);
    }

    // ---------- Proxy IP Pool (Read: authenticated masked; Write/Test: ADMIN only) ----------

    @GetMapping("/proxies")
    public List<ProxyProfileView> listProxies() {
        return configService.listProxies();
    }

    @PostMapping("/proxies")
    public ProxyProfileView createProxy(@Valid @RequestBody SaveProxyProfileRequest req) {
        authService.requireAdmin();
        return configService.createProxy(req);
    }

    @PutMapping("/proxies/{id}")
    public ProxyProfileView updateProxy(@PathVariable Long id, @Valid @RequestBody SaveProxyProfileRequest req) {
        authService.requireAdmin();
        return configService.updateProxy(id, req);
    }

    @PostMapping("/proxies/{id}/set-default")
    public ProxyProfileView setDefaultProxy(@PathVariable Long id) {
        authService.requireAdmin();
        return configService.setDefaultProxy(id);
    }

    @DeleteMapping("/proxies/{id}")
    public Map<String, Object> deleteProxy(@PathVariable Long id) {
        authService.requireAdmin();
        configService.deleteProxy(id);
        return Map.of("deleted", true, "id", id);
    }

    @PostMapping("/proxies/{id}/test")
    public ConnectivityTestResult testProxy(@PathVariable Long id) {
        authService.requireAdmin();
        return configService.testSavedProxy(id);
    }

    @PostMapping("/proxies/test-draft")
    public ConnectivityTestResult testProxyDraft(@Valid @RequestBody TestProxyDraftRequest req) {
        authService.requireAdmin();
        return configService.testDraftProxy(req);
    }

    // ---------- MCP Tool Server Configs (Read: authenticated masked; Write/Test: ADMIN only) ----------

    @GetMapping("/mcp")
    public List<McpServerView> listMcpServers() {
        return configService.listMcpServers();
    }

    @PostMapping("/mcp")
    public McpServerView createMcpServer(@Valid @RequestBody SaveMcpServerRequest req) {
        authService.requireAdmin();
        return configService.createMcpServer(req);
    }

    @PutMapping("/mcp/{id}")
    public McpServerView updateMcpServer(@PathVariable Long id, @Valid @RequestBody SaveMcpServerRequest req) {
        authService.requireAdmin();
        return configService.updateMcpServer(id, req);
    }

    @DeleteMapping("/mcp/{id}")
    public Map<String, Object> deleteMcpServer(@PathVariable Long id) {
        authService.requireAdmin();
        configService.deleteMcpServer(id);
        return Map.of("deleted", true, "id", id);
    }

    @PostMapping("/mcp/{id}/test")
    public ConnectivityTestResult testMcpServer(@PathVariable Long id) {
        authService.requireAdmin();
        return configService.testMcpServer(id);
    }
}
