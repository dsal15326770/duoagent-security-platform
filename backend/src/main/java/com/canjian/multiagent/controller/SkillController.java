package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.SkillRegistryDtos.*;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.KnowledgeOverlayService;
import com.canjian.multiagent.service.KnowledgeOverlayService.*;
import com.canjian.multiagent.service.SkillRegistryService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/skill")
public class SkillController {

    private final SkillRegistryService skillRegistry;
    private final KnowledgeOverlayService knowledge;
    private final AuthService authService;

    public SkillController(SkillRegistryService skillRegistry, KnowledgeOverlayService knowledge, AuthService authService) {
        this.skillRegistry = skillRegistry;
        this.knowledge = knowledge;
        this.authService = authService;
    }

    @GetMapping("/summary")
    public SkillSummary summary() {
        return skillRegistry.getSummary();
    }

    @PostMapping("/reload")
    public SkillSummary reload() {
        authService.requireAdmin();
        skillRegistry.reload();
        return skillRegistry.getSummary();
    }

    @GetMapping("/agents")
    public List<AgentSpec> agents(@RequestParam(required = false) String team) {
        return skillRegistry.getAgents().stream()
                .filter(a -> team == null || team.isBlank() || "ALL".equalsIgnoreCase(team) || team.equalsIgnoreCase(a.team()))
                .toList();
    }

    @GetMapping("/handoffs")
    public List<HandoffEdgeSpec> handoffs(@RequestParam(required = false) Integer agentId) {
        return skillRegistry.getAllHandoffs().stream()
                .filter(h -> agentId == null || h.fromAgentId() == agentId || h.toAgentId() == agentId)
                .toList();
    }

    @GetMapping("/toolchain-profiles")
    public List<ToolchainProfileSpec> toolchainProfiles() {
        return skillRegistry.getToolchainProfiles();
    }

    @GetMapping("/gate-manifest")
    public GateManifestSummary gateManifest() {
        return skillRegistry.getGateManifest();
    }

    @GetMapping("/schemas")
    public List<SchemaCatalogItem> schemas() {
        return skillRegistry.getSchemaCatalog();
    }

    @GetMapping("/vuln-classes")
    public List<VulnClassSpec> vulnClasses(@RequestParam(required = false) String side) {
        return skillRegistry.getVulnClasses().stream()
                .filter(v -> side == null || side.isBlank() || "ALL".equalsIgnoreCase(side) || side.equalsIgnoreCase(v.side()))
                .toList();
    }

    @GetMapping("/intel-sources")
    public List<IntelSourceSpec> intelSources(@RequestParam(required = false) String tier) {
        return skillRegistry.getIntelSources().stream()
                .filter(s -> tier == null || tier.isBlank() || "ALL".equalsIgnoreCase(tier) || tier.equalsIgnoreCase(s.tier()))
                .toList();
    }

    @GetMapping("/files")
    public List<EditableFile> files(@RequestParam(required = false) String category) {
        return knowledge.files(category);
    }

    @GetMapping("/file-content")
    public Map<String, String> fileContent(@RequestParam String path) throws IOException {
        return Map.of("path", path, "content", knowledge.fileContent(path));
    }

    @PutMapping("/files/content")
    public EditableFile saveFile(@RequestBody SaveFileRequest request) {
        authService.requireAdmin();
        return knowledge.saveFile(request);
    }

    @PostMapping("/files/custom")
    public EditableFile createFile(@RequestBody CreateFileRequest request) {
        authService.requireAdmin();
        return knowledge.createFile(request);
    }

    @DeleteMapping("/files/content")
    public Map<String, Boolean> deleteFile(@RequestParam String path) {
        authService.requireAdmin();
        knowledge.deleteFile(path);
        return Map.of("deleted", true);
    }

    @GetMapping("/compliance-regions")
    public List<ComplianceView> complianceRegions() {
        return knowledge.compliance();
    }

    @PostMapping("/compliance-regions")
    public ComplianceView createCompliance(@RequestBody ComplianceRegion region) {
        authService.requireAdmin();
        return knowledge.createCompliance(region);
    }

    @PutMapping("/compliance-regions/{code}")
    public ComplianceView saveCompliance(@PathVariable String code, @RequestBody ComplianceRegion region) {
        authService.requireAdmin();
        return knowledge.saveCompliance(code, region);
    }

    @DeleteMapping("/compliance-regions/{code}")
    public Map<String, Boolean> deleteCompliance(@PathVariable String code) {
        authService.requireAdmin();
        knowledge.deleteCompliance(code);
        return Map.of("deleted", true);
    }
}
