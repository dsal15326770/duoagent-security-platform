package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.RequestDtos.RunVerifierRequest;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.VerifierExecution;
import com.canjian.multiagent.repository.VerifierExecutionRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.SkillRegistryService;
import com.canjian.multiagent.service.VerifierRunnerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VerifierControllerAuthorizationTest {

    private final VerifierRunnerService runner = mock(VerifierRunnerService.class);
    private final VerifierExecutionRepository executions = mock(VerifierExecutionRepository.class);
    private final SkillRegistryService skills = mock(SkillRegistryService.class);
    private final AuthService auth = mock(AuthService.class);
    private final VerifierController controller = new VerifierController(runner, executions, skills, auth);

    @AfterEach
    void clearContext() {
        AuthContext.clear();
    }

    @Test
    void everyGlobalVerifierStageRequiresAdmin() {
        doThrow(new ForbiddenException("admin required")).when(auth).requireAdmin();
        assertThrows(ForbiddenException.class,
                () -> controller.runVerifier(new RunVerifierRequest(null, "selfcheck", null)));
        verifyNoInteractions(runner);
    }

    @Test
    void ordinaryUserCannotOverrideOwnedRunTarget() {
        AuthContext.set(new AuthContext.AuthenticatedUser(11L, "user-a", "A", "USER", "jti"));
        AssessmentRun run = new AssessmentRun();
        run.setId(3L);
        run.setTargetHost("target.internal");
        when(auth.requireRunAccess(3L)).thenReturn(run);

        assertThrows(ForbiddenException.class,
                () -> controller.runVerifier(new RunVerifierRequest(3L, "post-test", "other.internal")));
        verifyNoInteractions(runner);
    }

    @Test
    void ordinaryUserVerifierIsBoundToOwnedRunTarget() {
        AuthContext.set(new AuthContext.AuthenticatedUser(11L, "user-a", "A", "USER", "jti"));
        AssessmentRun run = new AssessmentRun();
        run.setId(3L);
        run.setTargetHost("target.internal");
        when(auth.requireRunAccess(3L)).thenReturn(run);
        when(runner.executeVerifier(any())).thenReturn(new VerifierExecution());

        controller.runVerifier(new RunVerifierRequest(3L, "post-test", null));
        ArgumentCaptor<RunVerifierRequest> request = ArgumentCaptor.forClass(RunVerifierRequest.class);
        verify(runner).executeVerifier(request.capture());
        assertEquals("target.internal", request.getValue().targetHost());
    }
}
