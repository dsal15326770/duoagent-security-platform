package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.C2AckRequest;
import com.canjian.multiagent.dto.RequestDtos.C2BindingRequest;
import com.canjian.multiagent.dto.RequestDtos.C2EnqueueRequest;
import com.canjian.multiagent.dto.RequestDtos.C2QueueActionRequest;
import com.canjian.multiagent.dto.RequestDtos.AuthorizedShellBindRequest;
import com.canjian.multiagent.dto.RequestDtos.AuthorizedShellDispatchRequest;
import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.C2OperatorService;
import com.canjian.multiagent.service.AuthorizedShellService;
import com.canjian.multiagent.service.ControlPlaneBridgeService;
import com.canjian.multiagent.service.GatePolicyService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/runs/{runId}/control-plane")
public class ControlPlaneController {

    private final ControlPlaneBridgeService bridgeService;
    private final GatePolicyService gatePolicyService;
    private final C2OperatorService c2OperatorService;
    private final AuthorizedShellService authorizedShellService;
    private final AuthService authService;

    public ControlPlaneController(
            ControlPlaneBridgeService bridgeService,
            GatePolicyService gatePolicyService,
            C2OperatorService c2OperatorService,
            AuthorizedShellService authorizedShellService,
            AuthService authService
    ) {
        this.bridgeService = bridgeService;
        this.gatePolicyService = gatePolicyService;
        this.c2OperatorService = c2OperatorService;
        this.authorizedShellService = authorizedShellService;
        this.authService = authService;
    }

    @GetMapping("/status")
    public Map<String, Object> status(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.getControlPlaneStatus(runId);
    }

    @PostMapping("/bootstrap")
    public Map<String, Object> bootstrap(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.bootstrapByRunId(runId);
    }

    @PostMapping("/commander-accept")
    public Map<String, Object> commanderAccept(
            @PathVariable Long runId,
            @RequestParam(required = false) String reviewer
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.acceptCommanderInControlPlane(runId, reviewer);
    }

    @PostMapping("/tool-preflight")
    public Map<String, Object> toolPreflight(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.runToolPreflight(runId);
    }

    @PostMapping("/verify-state")
    public Map<String, Object> verifyState(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.verifyOrchestratorState(runId, deliveryGate);
    }

    @PostMapping("/reap-expired")
    public Map<String, Object> reapExpired(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.reapExpiredLeases(runId);
    }

    @PostMapping("/recon-audit")
    public Map<String, Object> reconAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean finalMode
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runReconContractAudit(runId, finalMode);
    }

    @PatchMapping("/recon-coverage")
    public Map<String, Object> updateReconCoverage(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.updateReconCapability(runId, body);
    }

    @PostMapping("/internal-audit")
    public Map<String, Object> internalAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runInternalCapabilityAudit(runId, deliveryGate);
    }

    @PostMapping("/rollback-audit")
    public Map<String, Object> rollbackAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runTargetRollbackAudit(runId, deliveryGate);
    }

    @PostMapping("/schema-audit")
    public Map<String, Object> schemaAudit(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.runArtifactSchemaAudit(runId);
    }

    @PostMapping("/purple-team-audit")
    public Map<String, Object> purpleTeamAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runPurpleTeamAudit(runId, deliveryGate);
    }

    @PostMapping("/specialist-validation-audit")
    public Map<String, Object> specialistValidationAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate,
            @RequestParam(required = false) Integer agentId
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runSpecialistValidationAudit(runId, deliveryGate, agentId);
    }

    @PostMapping("/specialist-domain-audit")
    public Map<String, Object> specialistDomainAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate,
            @RequestParam(required = false) Integer agentId
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runSpecialistDomainAudit(runId, deliveryGate, agentId);
    }

    // ---- v2026.12.6 E2E / Context Fidelity / Assessment Chain / Adaptive C2 Audits ----

    @PostMapping("/e2e-vuln-audit")
    public Map<String, Object> e2eVulnAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate,
            @RequestParam(required = false) Integer agentId
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runEndToEndVulnerabilityAudit(runId, deliveryGate, agentId);
    }

    @PostMapping("/context-fidelity-audit")
    public Map<String, Object> contextFidelityAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runContextFidelityAudit(runId, deliveryGate);
    }

    @PostMapping("/assessment-chain-audit")
    public Map<String, Object> assessmentChainAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runAssessmentChainAudit(runId, deliveryGate);
    }

    @PostMapping("/adaptive-c2-build-audit")
    public Map<String, Object> adaptiveC2BuildAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runAdaptiveC2BuildAudit(runId, deliveryGate);
    }

    @PostMapping("/c2-operator-control-audit")
    public Map<String, Object> c2OperatorControlAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runC2OperatorControlAudit(runId, deliveryGate);
    }

    @PostMapping("/c2-runtime-receipt-audit")
    public Map<String, Object> c2RuntimeReceiptAudit(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean deliveryGate
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.runC2RuntimeReceiptAudit(runId, deliveryGate);
    }

    // ---- Per-run configurable gate policy (protected authorization/evidence gates cannot be disabled) ----

    @GetMapping("/gate-policy")
    public Map<String, Object> gatePolicy(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return gatePolicyService.getPolicy(runId);
    }

    @PutMapping("/gate-policy")
    public Map<String, Object> updateGatePolicy(@PathVariable Long runId, @RequestBody Map<String, Object> body) {
        authService.requireRunAccess(runId);
        return gatePolicyService.updatePolicy(runId, body);
    }

    @PostMapping("/gate-policy/evaluate")
    public Map<String, Object> evaluateGatePolicy(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return gatePolicyService.evaluate(runId);
    }

    // ---- Bounded interactive C2 operator console (fixed safe commands, offline queue, no shell/listener) ----

    @GetMapping("/c2/operator-guide")
    public Map<String, Object> c2OperatorGuide(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return c2OperatorService.guide(runId);
    }

    @PostMapping("/c2/inspect")
    public Map<String, Object> c2Inspect(@PathVariable Long runId, @Valid @RequestBody C2BindingRequest body) {
        authService.requireRunAccess(runId);
        return c2OperatorService.inspect(runId, body);
    }

    @PostMapping("/c2/enqueue")
    public Map<String, Object> c2Enqueue(@PathVariable Long runId, @Valid @RequestBody C2EnqueueRequest body) {
        authService.requireRunAccess(runId);
        return c2OperatorService.enqueue(runId, body);
    }

    @PostMapping("/c2/ack")
    public Map<String, Object> c2Acknowledge(@PathVariable Long runId, @Valid @RequestBody C2AckRequest body) {
        authService.requireRunAccess(runId);
        return c2OperatorService.acknowledge(runId, body);
    }

    @PostMapping("/c2/queue-action")
    public Map<String, Object> c2QueueAction(@PathVariable Long runId, @Valid @RequestBody C2QueueActionRequest body) {
        authService.requireRunAccess(runId);
        return c2OperatorService.queueAction(runId, body);
    }

    // ---- Run-bound, HMAC-pulled authorized shell (real execution occurs only on the bound client node) ----

    @GetMapping("/c2/shell/guide")
    public Map<String, Object> shellGuide(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return authorizedShellService.guide(runId);
    }

    @GetMapping("/c2/shell/nodes")
    public List<AgentNode> shellNodes(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return authorizedShellService.listBoundNodes(runId);
    }

    @PostMapping("/c2/shell/nodes/{nodeId}/bind")
    public AgentNode bindShellNode(
            @PathVariable Long runId,
            @PathVariable String nodeId,
            @RequestBody AuthorizedShellBindRequest body
    ) {
        authService.requireRunAccess(runId);
        authService.requireAdmin();
        return authorizedShellService.bindNode(runId, nodeId, body == null ? null : body.authorizationConfirmed());
    }

    @PostMapping("/c2/shell/nodes/{nodeId}/unbind")
    public AgentNode unbindShellNode(@PathVariable Long runId, @PathVariable String nodeId) {
        authService.requireRunAccess(runId);
        authService.requireAdmin();
        return authorizedShellService.unbindNode(runId, nodeId);
    }

    @PostMapping("/c2/shell/dispatch")
    public AgentNodeTask dispatchShell(
            @PathVariable Long runId,
            @Valid @RequestBody AuthorizedShellDispatchRequest body
    ) {
        authService.requireRunAccess(runId);
        return authorizedShellService.dispatch(runId, body);
    }

    @GetMapping("/c2/shell/tasks")
    public List<AgentNodeTask> shellTasks(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return authorizedShellService.listTasks(runId);
    }

    @PostMapping("/c2/shell/tasks/{taskId}/cancel")
    public AgentNodeTask cancelShellTask(@PathVariable Long runId, @PathVariable String taskId) {
        authService.requireRunAccess(runId);
        return authorizedShellService.cancelPending(runId, taskId);
    }

    @PostMapping("/credential-scan")
    public Map<String, Object> credentialScan(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.runCredentialExposureScan(runId);
    }

    @PostMapping("/purge-plan")
    public Map<String, Object> purgePlan(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "quarantine") String disposition
    ) {
        authService.requireAdmin();
        authService.requireRunAccess(runId);
        return bridgeService.runDataPurgePlan(runId, disposition);
    }

    // ---- Atomic Action Budget Broker ----

    @GetMapping("/budget")
    public Map<String, Object> budgetStatus(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return bridgeService.getBudgetStatus(runId);
    }

    @PostMapping("/budget/reserve")
    public Map<String, Object> reserveBudget(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.reserveBudget(runId, body);
    }

    @PostMapping("/budget/commit")
    public Map<String, Object> commitBudget(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.commitBudget(runId, body);
    }

    @PostMapping("/budget/release")
    public Map<String, Object> releaseBudget(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.releaseBudget(runId, body);
    }

    // ---- Scope Amendment & Discovery Replan ----

    @PostMapping("/replan")
    public Map<String, Object> submitReplan(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.submitReplanRequest(runId, body);
    }

    @PostMapping("/replan/{requestId}/decide")
    public Map<String, Object> decideReplan(
            @PathVariable Long runId,
            @PathVariable String requestId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.decideReplanRequest(runId, requestId, body);
    }

    @PostMapping("/amendment")
    public Map<String, Object> proposeAmendment(
            @PathVariable Long runId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.proposeScopeAmendment(runId, body);
    }

    @PostMapping("/amendment/{requestId}/decide")
    public Map<String, Object> decideAmendment(
            @PathVariable Long runId,
            @PathVariable String requestId,
            @RequestBody Map<String, Object> body
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.decideScopeAmendment(runId, requestId, body);
    }

    @PostMapping("/amendment/{requestId}/apply")
    public Map<String, Object> applyAmendment(
            @PathVariable Long runId,
            @PathVariable String requestId
    ) {
        authService.requireRunAccess(runId);
        return bridgeService.applyScopeAmendment(runId, requestId);
    }
}
