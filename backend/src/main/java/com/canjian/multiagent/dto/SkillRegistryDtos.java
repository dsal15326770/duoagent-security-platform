package com.canjian.multiagent.dto;

import java.util.List;
import java.util.Map;

public class SkillRegistryDtos {

    public record SkillSummary(
            String skillRoot,
            boolean skillAvailable,
            String schemaVersion,
            String orchestrationContractVersion,
            int totalAgents,
            int baselineAgents,
            int conditionalAgents,
            int footholdProducerCount,
            int mutationAgentCount,
            int totalHandoffEdges,
            int peakParallel,
            int totalTeams,
            int totalVulnClasses,
            int baselineVulnClasses,
            int paramTypesTotal,
            int encodingsTotal,
            int totalIntelSources,
            int totalVerifierScripts,
            int totalManifestGates,
            int totalToolchainProfiles,
            int totalSchemas,
            int totalTemplates,
            int totalDocsFiles,
            int totalReferenceFiles,
            List<String> phaseOrder,
            List<PhaseDefinition> phases,
            Map<String, List<Integer>> teams
    ) {}

    public record PhaseDefinition(
            String phase,
            String description,
            List<String> agents
    ) {}

    public record ArtifactProduceSpec(
            String type,
            String path
    ) {}

    public record HandoffEdgeSpec(
            int fromAgentId,
            String fromAgentCode,
            int toAgentId,
            String edgeType,
            List<String> artifacts,
            String acceptance
    ) {}

    public record AgentSpec(
            int id,
            String code,
            String team,
            String role,
            String output,
            String dependsOnRaw,
            List<Integer> dependsOnIds,
            String dependencyMode,
            List<Integer> optionalContextFrom,
            String trigger,
            boolean isConditional,
            String weight,
            String actionClass,
            String riskLevel,
            boolean mutationCapable,
            boolean cleanupRequired,
            boolean footholdCandidateProducer,
            String toolchainProfile,
            boolean requiresToolManifest,
            int timeoutSeconds,
            List<String> references,
            List<String> activationSignals,
            List<String> requiresAuthorization,
            List<ArtifactProduceSpec> produces,
            List<String> consumes,
            List<HandoffEdgeSpec> handoffTo,
            String safetyConstraint,
            String envConstraint,
            String legalRisk,
            String phase,
            Integer riskScore
    ) {}

    public record ToolchainProfileSpec(
            String id,
            List<String> requiredCapabilities,
            List<String> candidateTools,
            String selectionPolicy,
            String fallbackPolicy,
            List<Integer> agentIds
    ) {}

    public record GateManifestItem(
            String id,
            String description,
            String script,
            String builder,
            List<String> stages,
            boolean parityRequired,
            boolean conditionalSpecialist,
            String applicabilityType,
            List<Integer> triggerAgentIds,
            List<String> triggerPaths
    ) {}

    public record GateManifestSummary(
            String schemaVersion,
            String description,
            List<String> sourceStages,
            String deliveryStage,
            int totalGates,
            int parityRequiredCount,
            int conditionalSpecialistCount,
            List<GateManifestItem> gates
    ) {}

    public record SchemaCatalogItem(
            String fileName,
            String relativePath,
            String title,
            List<String> requiredFields,
            int propertyCount,
            long sizeBytes
    ) {}

    public record VulnClassSpec(
            String id,
            String name,
            String side,
            int variantsCount,
            int ownerAgent,
            String refFile,
            List<String> cwe,
            String extraTag
    ) {}

    public record IntelSourceSpec(
            String id,
            String name,
            String url,
            String web,
            String apiType,
            String tier,
            boolean authRequired,
            String country,
            List<String> categories
    ) {}

    public record FileTreeItem(
            String relativePath,
            String name,
            String category,
            long sizeBytes
    ) {}

    public record ComplianceRegion(
            String code,
            String name,
            String laws,
            String keyRules,
            String disclosurePath,
            boolean crossBorderRestricted
    ) {}
}
