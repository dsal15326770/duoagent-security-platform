package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.ModelDisconnectRequest;
import com.canjian.multiagent.dto.RequestDtos.ModelHeartbeatRequest;
import com.canjian.multiagent.dto.RequestDtos.ModelRecoveryRequest;
import com.canjian.multiagent.model.ModelContinuityCheckpoint;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.ModelContinuityService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Run-owner scoped API for durable model-disconnect recovery. */
@RestController
@RequestMapping("/api/runs/{runId}/continuity")
public class ModelContinuityController {

    private final ModelContinuityService continuityService;
    private final AuthService authService;

    public ModelContinuityController(ModelContinuityService continuityService, AuthService authService) {
        this.continuityService = continuityService;
        this.authService = authService;
    }

    @GetMapping("/guide")
    public Map<String, Object> guide(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return continuityService.guide(runId);
    }

    @GetMapping("/status")
    public Map<String, Object> status(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return continuityService.status(runId);
    }

    @GetMapping("/checkpoints")
    public List<ModelContinuityCheckpoint> checkpoints(@PathVariable Long runId) {
        authService.requireRunAccess(runId);
        return continuityService.list(runId);
    }

    @GetMapping("/agents/{agentId}")
    public ModelContinuityCheckpoint checkpoint(@PathVariable Long runId, @PathVariable Integer agentId) {
        authService.requireRunAccess(runId);
        return continuityService.get(runId, agentId);
    }

    @GetMapping("/agents/{agentId}/resume-envelope")
    public Map<String, Object> resumeEnvelope(@PathVariable Long runId, @PathVariable Integer agentId) {
        authService.requireRunAccess(runId);
        return continuityService.resumeEnvelope(runId, agentId);
    }

    @GetMapping("/agents/{agentId}/verify")
    public Map<String, Object> verifyCheckpoint(@PathVariable Long runId, @PathVariable Integer agentId) {
        authService.requireRunAccess(runId);
        return continuityService.verifyCheckpoint(runId, agentId);
    }

    @PostMapping("/agents/{agentId}/heartbeat")
    public ModelContinuityCheckpoint heartbeat(
            @PathVariable Long runId,
            @PathVariable Integer agentId,
            @RequestBody ModelHeartbeatRequest request
    ) {
        authService.requireRunAccess(runId);
        return continuityService.heartbeat(runId, agentId, request);
    }

    @PostMapping("/agents/{agentId}/disconnect")
    public ModelContinuityCheckpoint disconnect(
            @PathVariable Long runId,
            @PathVariable Integer agentId,
            @RequestBody ModelDisconnectRequest request
    ) {
        authService.requireRunAccess(runId);
        return continuityService.disconnect(runId, agentId, request);
    }

    @PostMapping("/agents/{agentId}/recover")
    public Map<String, Object> recover(
            @PathVariable Long runId,
            @PathVariable Integer agentId,
            @RequestBody(required = false) ModelRecoveryRequest request
    ) {
        authService.requireRunAccess(runId);
        return continuityService.recover(runId, agentId, request);
    }

    @PostMapping("/recover-all")
    public Map<String, Object> recoverAll(
            @PathVariable Long runId,
            @RequestBody(required = false) ModelRecoveryRequest request
    ) {
        authService.requireRunAccess(runId);
        return continuityService.recoverAll(runId, request);
    }
}
