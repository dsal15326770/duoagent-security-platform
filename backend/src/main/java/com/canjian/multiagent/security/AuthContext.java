package com.canjian.multiagent.security;

import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.ApiSecurityExceptions.UnauthorizedException;

public final class AuthContext {

    public record AuthenticatedUser(
            Long id,
            String username,
            String displayName,
            String role,
            String jti
    ) {
        public boolean isAdmin() {
            return "ADMIN".equalsIgnoreCase(role);
        }
    }

    private static final ThreadLocal<AuthenticatedUser> HOLDER = new ThreadLocal<>();

    private AuthContext() {}

    public static void set(AuthenticatedUser user) {
        HOLDER.set(user);
    }

    public static AuthenticatedUser current() {
        return HOLDER.get();
    }

    public static AuthenticatedUser requireUser() {
        AuthenticatedUser u = HOLDER.get();
        if (u == null) {
            throw new UnauthorizedException("请先登录平台后再执行此操作");
        }
        return u;
    }

    public static AuthenticatedUser requireAdmin() {
        AuthenticatedUser u = requireUser();
        if (!u.isAdmin()) {
            throw new ForbiddenException("此操作仅限管理员（ADMIN）执行，当前角色权限不足");
        }
        return u;
    }

    public static boolean isAdmin() {
        AuthenticatedUser u = HOLDER.get();
        return u != null && u.isAdmin();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
