package com.canjian.multiagent.security;

import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.ApiSecurityExceptions.UnauthorizedException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AuthFilter(AuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        applySecurityHeaders(request, response);

        String path = request.getRequestURI();
        String method = request.getMethod();

        // Block path traversal / matrix parameter smuggling on all requests
        if (path != null) {
            String lower = path.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("..") || lower.contains(";") || lower.contains("\\")
                    || lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) {
                writeError(response, HttpServletResponse.SC_BAD_REQUEST, "请求路径包含非法字符，已拦截");
                return;
            }
            if (lower.startsWith("/h2-console") || lower.startsWith("/actuator")) {
                writeError(response, HttpServletResponse.SC_NOT_FOUND, "资源不存在");
                return;
            }
        }

        // Allow CORS preflight
        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        // Only guard /api/** routes (non-API static/root paths are handled by SPA)
        if (path == null || !path.startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }

        // Public auth entry endpoints & Zero-Trust Client Agent HMAC endpoints (authenticated separately via per-node HMAC)
        if (isPublicOrAgentEndpoint(method, path)) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            String token = extractBearerToken(request, path);
            AuthContext.AuthenticatedUser user = authService.verifyToken(token);
            AuthContext.set(user);
            filterChain.doFilter(request, response);
        } catch (UnauthorizedException ex) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ex.getMessage());
        } catch (ForbiddenException ex) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, ex.getMessage());
        } finally {
            AuthContext.clear();
        }
    }

    private boolean isPublicOrAgentEndpoint(String method, String path) {
        if ("POST".equalsIgnoreCase(method) && "/api/auth/login".equals(path)) return true;
        if ("GET".equalsIgnoreCase(method) && "/api/auth/status".equals(path)) return true;
        // Hardened remote client-agent endpoints use dedicated per-node HMAC-SHA256 + Nonce + Timestamp auth
        return path.startsWith("/api/agent-nodes/v1/");
    }

    private String extractBearerToken(HttpServletRequest request, String path) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return header.substring(7).trim();
        }
        // SSE EventSource cannot attach custom Authorization headers in browsers; allow query token strictly for SSE stream
        if ("/api/dashboard/stream".equals(path)) {
            String q = request.getParameter("access_token");
            if (q != null && !q.isBlank()) {
                return q.trim();
            }
        }
        return null;
    }

    private void applySecurityHeaders(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        response.setHeader("X-XSS-Protection", "0");
        response.setHeader("Permissions-Policy", "geolocation=(), microphone=(), camera=()");
        if (request.getRequestURI() != null && request.getRequestURI().startsWith("/api/")) {
            response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
            response.setHeader("Pragma", "no-cache");
        }
    }

    private void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(), Map.of(
                "error", message != null ? message : "Unauthorized",
                "status", status,
                "ts", Instant.now().toString()
        ));
    }
}
