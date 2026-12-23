package com.duoagent.platform.controller;

import com.duoagent.platform.security.AuthContext;
import com.duoagent.platform.security.AuthService;
import com.duoagent.platform.service.SkillRegistryService;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final SkillRegistryService skillRegistryService;

    public AuthController(AuthService authService, SkillRegistryService skillRegistryService) {
        this.authService = authService;
        this.skillRegistryService = skillRegistryService;
    }

    public record LoginRequest(String username, String password) {}
    public record ChangePasswordRequest(String oldPassword, String currentPassword, String newPassword) {}
    public record CreateUserRequest(String username, String displayName, String password, String role) {}
    public record UpdateUserRequest(String displayName, String role, Boolean enabled, Boolean unlock, String resetPassword, String newPassword) {}

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("authRequired", true);
        out.put("loginRequired", true);
        out.put("platform", "DuoAgent Security Collaboration Platform");
        out.put("version", skillRegistryService.getSummary().schemaVersion());
        return out;
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest req) {
        return authService.login(req.username(), req.password());
    }

    @PostMapping("/logout")
    public Map<String, Object> logout() {
        authService.logout(AuthContext.requireUser());
        return Map.of("ok", true, "loggedOut", true);
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        var u = AuthContext.requireUser();
        return Map.of(
                "id", u.id(),
                "username", u.username(),
                "displayName", u.displayName(),
                "role", u.role()
        );
    }

    @PostMapping("/change-password")
    public Map<String, Object> changePassword(@RequestBody ChangePasswordRequest req) {
        String oldPwd = req.oldPassword() != null ? req.oldPassword() : req.currentPassword();
        authService.changeOwnPassword(oldPwd, req.newPassword());
        return Map.of("ok", true, "changed", true, "message", "密码修改成功");
    }

    // ==================== Admin User Management ====================

    @GetMapping("/users")
    public List<Map<String, Object>> listUsers() {
        return authService.listUsers();
    }

    @PostMapping("/users")
    public Map<String, Object> createUser(@RequestBody CreateUserRequest req) {
        return authService.createUser(req.username(), req.displayName(), req.password(), req.role());
    }

    @PatchMapping("/users/{id}")
    public Map<String, Object> updateUser(@PathVariable Long id, @RequestBody UpdateUserRequest req) {
        String pwd = req.resetPassword() != null ? req.resetPassword() : req.newPassword();
        return authService.updateUser(id, req.displayName(), req.role(), req.enabled(), req.unlock(), pwd);
    }

    @DeleteMapping("/users/{id}")
    public Map<String, Object> deleteUser(@PathVariable Long id) {
        authService.deleteUser(id);
        return Map.of("deleted", true, "id", id);
    }
}
