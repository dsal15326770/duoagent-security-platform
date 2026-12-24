package com.canjian.multiagent.controller;

import com.canjian.multiagent.model.C2OperationRecord;
import com.canjian.multiagent.model.C2PluginManifest;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.C2OperationLogService;
import com.canjian.multiagent.service.C2PluginService;
import com.canjian.multiagent.service.C2PluginService.ExecuteRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
public class C2PluginController {
    private final C2PluginService plugins;
    private final C2OperationLogService audit;
    private final AuthService auth;

    public C2PluginController(C2PluginService plugins, C2OperationLogService audit, AuthService auth) {
        this.plugins = plugins;
        this.audit = audit;
        this.auth = auth;
    }

    @GetMapping("/api/c2-plugins")
    public List<C2PluginManifest> list() { return plugins.list(); }

    @PostMapping(value = "/api/c2-plugins", consumes = "multipart/form-data")
    public C2PluginManifest upload(@RequestPart("file") MultipartFile file) { return plugins.upload(file); }

    @PutMapping("/api/c2-plugins/{pluginId}/enabled")
    public C2PluginManifest enabled(@PathVariable Long pluginId, @RequestBody EnableRequest request) {
        if (request == null || request.enabled() == null) throw new IllegalArgumentException("enabled 必填");
        return plugins.setEnabled(pluginId, request.enabled(), request.sha256(), Boolean.TRUE.equals(request.reviewConfirmed()));
    }

    @PostMapping("/api/runs/{runId}/control-plane/c2/plugins/{pluginId}/actions/{actionId}/execute")
    public Map<String, Object> execute(@PathVariable Long runId, @PathVariable Long pluginId,
                                       @PathVariable String actionId, @RequestBody ExecuteRequest request) {
        return plugins.execute(runId, pluginId, actionId, request);
    }

    @GetMapping("/api/runs/{runId}/control-plane/c2/operations")
    public Map<String, Object> operations(@PathVariable Long runId,
                                          @RequestParam(required = false) Long before,
                                          @RequestParam(defaultValue = "50") int size) {
        auth.requireRunAccess(runId);
        return audit.page(runId, before, size);
    }

    public record EnableRequest(Boolean enabled, String sha256, Boolean reviewConfirmed) {}
}
