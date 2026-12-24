package com.canjian.multiagent.security;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.UserAccount;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.UserAccountRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceTokenVersionTest {

    @TempDir Path tempDir;

    @Test
    void logoutRevocationSurvivesServiceRestart() {
        PlatformProperties properties = new PlatformProperties();
        properties.setDataDir(tempDir.toString());
        properties.setTokenTtlMinutes(60);
        UserAccountRepository users = mock(UserAccountRepository.class);
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);

        UserAccount user = new UserAccount();
        user.setId(7L);
        user.setUsername("alice");
        user.setDisplayName("Alice");
        user.setRole("USER");
        user.setEnabled(true);
        user.setTokenVersion(0L);

        when(users.findByUsernameIgnoreCase("admin")).thenReturn(Optional.of(user));
        when(users.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(user));
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(users.incrementTokenVersion(7L)).thenAnswer(invocation -> {
            user.setTokenVersion(user.getTokenVersion() + 1L);
            return 1;
        });

        AuthService first = new AuthService(properties, users, runs, new ObjectMapper());
        first.init();
        user.setPasswordHash(first.hashPassword("AlicePass2026!"));
        Map<String, Object> login = first.login("alice", "AlicePass2026!");
        String token = (String) login.get("token");
        AuthContext.AuthenticatedUser principal = first.verifyToken(token);
        first.logout(principal);
        assertThrows(ApiSecurityExceptions.UnauthorizedException.class, () -> first.verifyToken(token));

        AuthService restarted = new AuthService(properties, users, runs, new ObjectMapper());
        restarted.init();
        assertThrows(ApiSecurityExceptions.UnauthorizedException.class, () -> restarted.verifyToken(token));
        verify(users).incrementTokenVersion(7L);
    }
}
