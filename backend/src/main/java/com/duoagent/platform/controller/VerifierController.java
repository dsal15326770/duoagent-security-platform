package com.duoagent.platform.controller;

import com.duoagent.platform.dto.RequestDtos.RunVerifierRequest;
import com.duoagent.platform.model.AssessmentRun;
import com.duoagent.platform.model.VerifierExecution;
import com.duoagent.platform.repository.VerifierExecutionRepository;
import com.duoagent.platform.security.ApiSecurityExceptions.ForbiddenException;
import com.duoagent.platform.security.AuthContext;
import com.duoagent.platform.security.AuthService;
import com.duoagent.platform.service.SkillRegistryService;
import com.duoagent.platform.service.VerifierRunnerService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/verifier")
public class VerifierController {

    private final VerifierRunnerService verifierRunnerService;
    private final VerifierExecutionRepository verifierRepo;
    private final SkillRegistryService skillRegistry;
    private final AuthService authService;

    public VerifierController(
            VerifierRunnerService verifierRunnerService,
            VerifierExecutionRepository verifierRepo,
            SkillRegistryService skillRegistry,
            AuthService authService
    ) {
        this.verifierRunnerService = verifierRunnerService;
        this.verifierRepo = verifierRepo;
        this.skillRegistry = skillRegistry;
        this.authService = authService;
    }

    @PostMapping("/run")
    public VerifierExecution runVerifier(@RequestBody RunVerifierRequest req) {
        if (req.runId() != null) {
            AssessmentRun run = authService.requireRunAccess(req.runId());
            if (!AuthContext.requireUser().isAdmin()) {
                String boundHost = run.getTargetHost() == null ? "" : run.getTargetHost().trim();
                String requestedHost = req.targetHost() == null ? "" : req.targetHost().trim();
                if (!requestedHost.isBlank() && !requestedHost.equalsIgnoreCase(boundHost)) {
                    throw new ForbiddenException("Verifier targetHost must match the target bound to the owned run");
                }
                req = new RunVerifierRequest(req.runId(), req.stage(), boundHost.isBlank() ? null : boundHost);
            }
        } else {
            authService.requireAdmin();
        }
        return verifierRunnerService.executeVerifier(req);
    }

    @GetMapping("/history")
    public List<VerifierExecution> history(@RequestParam(required = false) Long runId) {
        if (runId != null) {
            authService.requireRunAccess(runId);
            return verifierRepo.findByRunIdOrderByExecutedAtDesc(runId);
        }
        Set<Long> allowed = authService.getAccessibleRunIds();
        if (allowed == null) {
            return verifierRepo.findAllByOrderByExecutedAtDesc();
        }
        return verifierRepo.findAllByOrderByExecutedAtDesc().stream()
                .filter(v -> v.getRunId() != null && allowed.contains(v.getRunId()))
                .toList();
    }

    @GetMapping("/scripts")
    public List<String> listScripts() {
        return skillRegistry.getVerifierScripts();
    }
}
