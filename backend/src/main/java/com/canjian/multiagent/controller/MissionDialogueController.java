package com.canjian.multiagent.controller;

import com.canjian.multiagent.model.AgentTaskExecution;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.MissionDialogueService;
import com.canjian.multiagent.service.OrchestratorService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class MissionDialogueController {
    public record AddCustomAgentRequest(Long definitionId) {}
    public record ImportPrelaunchRequest(String planId) {}

    private final MissionDialogueService dialogue;
    private final OrchestratorService orchestrator;
    private final AuthService auth;

    public MissionDialogueController(MissionDialogueService dialogue, OrchestratorService orchestrator,
                                     AuthService auth) {
        this.dialogue = dialogue;
        this.orchestrator = orchestrator;
        this.auth = auth;
    }

    @PostMapping("/mission-dialogue/plan")
    public MissionDialogueService.PlanResponse plan(@RequestBody MissionDialogueService.PlanRequest request) {
        AuthContext.requireUser();
        return dialogue.plan(request);
    }

    @GetMapping("/runs/{runId}/conversation/messages")
    public List<MissionDialogueService.MessageView> messages(@PathVariable Long runId) {
        auth.requireRunAccess(runId);
        return dialogue.list(runId);
    }

    @PostMapping("/runs/{runId}/conversation/import-prelaunch")
    public List<MissionDialogueService.MessageView> importPrelaunch(@PathVariable Long runId,
                                                                     @RequestBody ImportPrelaunchRequest request) {
        if (request == null) throw new IllegalArgumentException("缺少任务前规划编号");
        return dialogue.importPrelaunch(auth.requireRunAccess(runId), request.planId());
    }

    @PostMapping("/runs/{runId}/conversation/messages")
    public MissionDialogueService.ConversationResponse post(@PathVariable Long runId,
                                                             @RequestBody MissionDialogueService.PostRequest request) {
        return dialogue.post(auth.requireRunAccess(runId), request);
    }

    @PostMapping("/runs/{runId}/conversation/plan-next")
    public MissionDialogueService.ConversationResponse planNext(@PathVariable Long runId,
                                                                 @RequestBody(required = false) MissionDialogueService.NextRequest request) {
        return dialogue.planNext(auth.requireRunAccess(runId), request);
    }

    @PostMapping("/runs/{runId}/conversation/plan-next/accept")
    public Map<String, Object> acceptPlan(@PathVariable Long runId,
                                          @RequestBody MissionDialogueService.AcceptRequest request) {
        return dialogue.acceptPlan(auth.requireRunAccess(runId), request);
    }

    @GetMapping("/runs/{runId}/environment-reconstruction/status")
    public Map<String, Object> reconstructionStatus(@PathVariable Long runId) {
        auth.requireRunAccess(runId);
        Map<String, Object> status = new java.util.LinkedHashMap<>(orchestrator.environmentReproductionStatus(runId));
        if ("PROPOSED".equals(status.get("postReconstructionModelPlanStatus")))
            status.put("proposedMessageId", dialogue.latestProposedMessageId(runId,
                    java.util.Objects.toString(status.get("manifestSha256"), null)));
        else status.put("proposedMessageId", null);
        return status;
    }

    @PostMapping("/runs/{runId}/agents/custom")
    @ResponseStatus(HttpStatus.CREATED)
    public AgentTaskExecution addCustomAgent(@PathVariable Long runId, @RequestBody AddCustomAgentRequest request) {
        auth.requireRunAccess(runId);
        if (request == null || request.definitionId() == null || request.definitionId() <= 0)
            throw new IllegalArgumentException("请选择有效的自定义智能体定义");
        return orchestrator.addCustomAgentToRun(runId, request.definitionId());
    }
}
