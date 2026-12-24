package com.canjian.multiagent.security;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.UserAccount;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.UserAccountRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceBootstrapSecurityTest {

    @TempDir Path tempDir;

    @Test
    void firstInstallGeneratesRandomBootstrapPasswordAndPersistentJwtKey() throws Exception {
        PlatformProperties properties = new PlatformProperties();
        properties.setDataDir(tempDir.toString());
        properties.setDefaultAdminPassword("");
        UserAccountRepository users = mock(UserAccountRepository.class);
        AssessmentRunRepository runs = mock(AssessmentRunRepository.class);
        when(users.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuthService service = new AuthService(properties, users, runs, new ObjectMapper());
        service.init();

        Path credentialFile = tempDir.resolve("admin-secrets/bootstrap-admin.txt");
        Path jwtFile = tempDir.resolve("auth-jwt.key");
        assertTrue(Files.isRegularFile(credentialFile));
        assertTrue(Files.isRegularFile(jwtFile));
        String credentials = Files.readString(credentialFile, StandardCharsets.UTF_8);
        assertTrue(credentials.contains("username=admin"));
        // Guard both the pre-rename predictable value and any similarly branded replacement.
        assertFalse(credentials.contains("Admin@DuoAgent2026!"));
        assertFalse(credentials.contains("Admin@CanJianMultiAgentSecurityPlatform2026!"));
        String password = credentials.lines()
                .filter(line -> line.startsWith("password="))
                .map(line -> line.substring("password=".length()))
                .findFirst().orElseThrow();
        assertTrue(password.length() >= 12);
        verify(users).save(argThat(user -> service.verifyPassword(password, user.getPasswordHash())));
    }

    @Test
    void corruptedPersistentJwtKeyFailsClosedInsteadOfBreakingRestartContinuity() throws Exception {
        Files.writeString(tempDir.resolve("auth-jwt.key"), "not-a-valid-persistent-key", StandardCharsets.UTF_8);
        PlatformProperties properties = new PlatformProperties();
        properties.setDataDir(tempDir.toString());
        AuthService service = new AuthService(
                properties,
                mock(UserAccountRepository.class),
                mock(AssessmentRunRepository.class),
                new ObjectMapper()
        );

        IllegalStateException error = assertThrows(IllegalStateException.class, service::init);
        assertTrue(error.getMessage().contains("refusing an ephemeral key"));
    }
}
