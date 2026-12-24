package com.canjian.multiagent.security;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.model.UserAccount;
import com.canjian.multiagent.repository.AssessmentRunRepository;
import com.canjian.multiagent.repository.UserAccountRepository;
import com.canjian.multiagent.security.ApiSecurityExceptions.*;
import com.canjian.multiagent.security.AuthContext.AuthenticatedUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int PBKDF2_ITERATIONS = 600_000;
    private static final int PBKDF2_KEY_BITS = 256;
    private static final byte[] DUMMY_SALT = "CanJianMultiAgentSecurityPlatformTimingPad!".getBytes(StandardCharsets.UTF_8);
    private static final int MAX_FAILED_LOGINS = 5;
    private static final int LOCKOUT_MINUTES = 10;
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{3,40}$");

    private final PlatformProperties properties;
    private final UserAccountRepository userRepo;
    private final AssessmentRunRepository runRepo;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, Long> revokedJtiExpiry = new ConcurrentHashMap<>();
    private record CachedAuthState(
            String username,
            String displayName,
            String role,
            boolean enabled,
            long tokenVersion,
            long expiresAtMs
    ) {}
    private final Map<Long, CachedAuthState> userAuthCache = new ConcurrentHashMap<>();
    private static final long USER_CACHE_TTL_MS = 3_000L;

    private volatile byte[] signingKey;

    public AuthService(
            PlatformProperties properties,
            UserAccountRepository userRepo,
            AssessmentRunRepository runRepo,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.userRepo = userRepo;
        this.runRepo = runRepo;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        this.signingKey = resolveOrGenerateSigningKey();
        ensureDefaultAdminExists();
    }

    private byte[] resolveOrGenerateSigningKey() {
        String configured = properties.getJwtSecret();
        if (configured != null && configured.trim().length() >= 32) {
            return configured.trim().getBytes(StandardCharsets.UTF_8);
        }
        try {
            Path dataDir = Path.of(properties.getDataDir()).toAbsolutePath().normalize();
            Files.createDirectories(dataDir);
            Path keyFile = dataDir.resolve("auth-jwt.key");
            if (Files.isRegularFile(keyFile)) {
                String existing = Files.readString(keyFile, StandardCharsets.UTF_8).trim();
                byte[] decoded = Base64.getUrlDecoder().decode(existing);
                if (decoded.length >= 32) {
                    restrictOwnerOnly(keyFile);
                    return decoded;
                }
                throw new IllegalStateException("Persistent JWT signing key is too short");
            }
            byte[] randomKey = new byte[32];
            secureRandom.nextBytes(randomKey);
            String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(randomKey);
            Path temp = keyFile.resolveSibling(keyFile.getFileName() + ".tmp-" + UUID.randomUUID());
            Files.writeString(temp, encoded, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            restrictOwnerOnly(temp);
            try {
                Files.move(temp, keyFile, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, keyFile);
            }
            restrictOwnerOnly(keyFile);
            return randomKey;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Cannot load or persist the JWT signing key; refusing an ephemeral key that would break restart continuity",
                    e
            );
        }
    }

    @Transactional
    public void ensureDefaultAdminExists() {
        if (userRepo.findByUsernameIgnoreCase("admin").isEmpty()) {
            UserAccount admin = new UserAccount();
            admin.setUsername("admin");
            admin.setDisplayName("平台超级管理员");
            admin.setRole("ADMIN");
            admin.setEnabled(true);
            String initPwd = resolveInitialAdminPassword();
            admin.setPasswordHash(hashPassword(initPwd));
            userRepo.save(admin);
            log.info("Initialized default ADMIN account: username=admin (password supplied by environment or restricted bootstrap file)");
        }
    }

    private String resolveInitialAdminPassword() {
        String configured = properties.getDefaultAdminPassword();
        if (configured != null && !configured.isBlank()) {
            validatePasswordStrength(configured);
            return configured;
        }
        try {
            Path secretDir = Path.of(properties.getDataDir()).toAbsolutePath().normalize().resolve("admin-secrets");
            Files.createDirectories(secretDir);
            restrictOwnerOnly(secretDir);
            Path secretFile = secretDir.resolve("bootstrap-admin.txt");
            if (Files.isRegularFile(secretFile)) {
                for (String line : Files.readAllLines(secretFile, StandardCharsets.UTF_8)) {
                    if (line.startsWith("password=")) {
                        String existing = line.substring("password=".length()).trim();
                        validatePasswordStrength(existing);
                        restrictOwnerOnly(secretFile);
                        return existing;
                    }
                }
                throw new IllegalStateException("Bootstrap admin credential file exists but has no valid password entry");
            }

            byte[] random = new byte[24];
            secureRandom.nextBytes(random);
            String generated = "Da9!" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            String content = "username=admin\npassword=" + generated + "\ncreatedAt=" + Instant.now() + "\n";
            Path temp = secretFile.resolveSibling(secretFile.getFileName() + ".tmp-" + UUID.randomUUID());
            Files.writeString(temp, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            restrictOwnerOnly(temp);
            try {
                Files.move(temp, secretFile, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, secretFile);
            }
            restrictOwnerOnly(secretFile);
            log.warn("Neither CANJIAN_ADMIN_PASSWORD nor legacy DUOAGENT_ADMIN_PASSWORD was supplied; generated bootstrap credentials at {}", secretFile);
            return generated;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot create or read restricted bootstrap administrator credentials", e);
        }
    }

    private void restrictOwnerOnly(Path path) throws Exception {
        PosixFileAttributeView posix = Files.getFileAttributeView(path, PosixFileAttributeView.class);
        if (posix != null) {
            Set<PosixFilePermission> permissions = Files.isDirectory(path)
                    ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, permissions);
            return;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
        if (acl != null) {
            UserPrincipal owner = Files.getOwner(path);
            AclEntry ownerOnly = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .build();
            acl.setAcl(List.of(ownerOnly));
        }
    }

    // ==================== Password Hashing (PBKDF2-HMAC-SHA256) ====================

    public String hashPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < 12 || rawPassword.length() > 128) {
            throw new IllegalArgumentException("密码长度需在 12 到 128 个字符之间，且需包含字母与数字");
        }
        byte[] salt = new byte[16];
        secureRandom.nextBytes(salt);
        byte[] hash = pbkdf2(rawPassword, salt, PBKDF2_ITERATIONS);
        return "pbkdf2$" + PBKDF2_ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    public boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null) return false;
        String[] parts = storedHash.split("\\$");
        if (parts.length != 4 || !"pbkdf2".equals(parts[0])) return false;
        try {
            int iter = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            byte[] actual = pbkdf2(rawPassword, salt, iter);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private byte[] pbkdf2(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, PBKDF2_KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("Password hashing failed", e);
        }
    }

    public void validatePasswordStrength(String password) {
        if (password == null || password.length() < 12 || password.length() > 128) {
            throw new IllegalArgumentException("密码长度需在 12 到 128 个字符之间");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new IllegalArgumentException("密码必须同时包含字母与数字");
        }
    }

    // ==================== Login / Logout / JWT ====================

    @Transactional(noRollbackFor = {UnauthorizedException.class, TooManyRequestsException.class})
    public Map<String, Object> login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new UnauthorizedException("用户名和密码不能为空");
        }
        if (username.length() > 64 || password.length() > 128) {
            pbkdf2("CanJianMultiAgentSecurityPlatformInvalidLength9!", DUMMY_SALT, PBKDF2_ITERATIONS);
            throw new UnauthorizedException("用户名或密码错误");
        }
        Optional<UserAccount> maybeUser = userRepo.findByUsernameIgnoreCase(username.trim());
        if (maybeUser.isEmpty()) {
            // Equalize PBKDF2 timing to mitigate username enumeration side channels
            pbkdf2(password, DUMMY_SALT, PBKDF2_ITERATIONS);
            throw new UnauthorizedException("用户名或密码错误");
        }
        UserAccount user = maybeUser.get();

        if (!user.isEnabled()) {
            throw new ForbiddenException("该账户已被管理员禁用，请联系管理员");
        }

        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long sec = ChronoUnit.SECONDS.between(now, user.getLockedUntil());
            throw new TooManyRequestsException("登录失败次数过多，账户已临时锁定，请 " + Math.max(1, sec) + " 秒后再试或联系管理员解锁");
        }

        if (!verifyPassword(password, user.getPasswordHash())) {
            int nextAttempts = user.getFailedLoginAttempts() + 1;
            user.setFailedLoginAttempts(nextAttempts);
            if (nextAttempts >= MAX_FAILED_LOGINS) {
                user.setLockedUntil(now.plus(LOCKOUT_MINUTES, ChronoUnit.MINUTES));
                userRepo.saveAndFlush(user);
                throw new TooManyRequestsException("连续登录失败 " + MAX_FAILED_LOGINS + " 次，账户已锁定 " + LOCKOUT_MINUTES + " 分钟");
            }
            userRepo.saveAndFlush(user);
            throw new UnauthorizedException("用户名或密码错误（剩余尝试机会：" + (MAX_FAILED_LOGINS - nextAttempts) + " 次）");
        }

        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        if (needsPasswordRehash(user.getPasswordHash())) {
            user.setPasswordHash(hashPassword(password));
        }
        userRepo.save(user);

        String jti = UUID.randomUUID().toString().replace("-", "");
        long ttlMinutes = Math.max(30, properties.getTokenTtlMinutes());
        long expEpoch = now.plus(ttlMinutes, ChronoUnit.MINUTES).getEpochSecond();
        String token = issueJwt(user, jti, now.getEpochSecond(), expEpoch);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("token", token);
        resp.put("tokenType", "Bearer");
        resp.put("expiresInSeconds", ttlMinutes * 60L);
        resp.put("expiresAt", Instant.ofEpochSecond(expEpoch).toString());
        resp.put("user", toUserView(user));
        return resp;
    }

    private boolean needsPasswordRehash(String storedHash) {
        if (storedHash == null) return true;
        String[] parts = storedHash.split("\\$");
        if (parts.length != 4 || !"pbkdf2".equals(parts[0])) return true;
        try {
            return Integer.parseInt(parts[1]) < PBKDF2_ITERATIONS;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    @Transactional
    public void logout(AuthenticatedUser user) {
        if (user == null) return;
        if (user.jti() != null) {
            long ttlSec = Math.max(30, properties.getTokenTtlMinutes()) * 60L;
            revokedJtiExpiry.put(user.jti(), Instant.now().getEpochSecond() + ttlSec);
            pruneRevokedTokens();
        }
        int updated = userRepo.incrementTokenVersion(user.id());
        userAuthCache.remove(user.id());
        if (updated != 1) {
            log.warn("Logout token-version update affected {} rows for user id {}", updated, user.id());
        }
    }

    private String issueJwt(UserAccount user, String jti, long iat, long exp) {
        try {
            String headerJson = objectMapper.writeValueAsString(Map.of("alg", "HS256", "typ", "JWT"));
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("sub", String.valueOf(user.getId()));
            payload.put("username", user.getUsername());
            payload.put("displayName", user.getDisplayName());
            payload.put("role", user.getRole());
            payload.put("ver", user.getTokenVersion());
            payload.put("jti", jti);
            payload.put("iat", iat);
            payload.put("exp", exp);
            String payloadJson = objectMapper.writeValueAsString(payload);

            String h64 = base64Url(headerJson.getBytes(StandardCharsets.UTF_8));
            String p64 = base64Url(payloadJson.getBytes(StandardCharsets.UTF_8));
            String signingInput = h64 + "." + p64;
            String sig = base64Url(hmacSha256(signingKey, signingInput));
            return signingInput + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    public AuthenticatedUser verifyToken(String token) {
        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("缺少登录令牌（Authorization Bearer Token）");
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) {
            throw new UnauthorizedException("登录令牌格式无效");
        }
        try {
            byte[] headerBytes = Base64.getUrlDecoder().decode(parts[0]);
            JsonNode header = objectMapper.readTree(headerBytes);
            // Strictly enforce HS256 to prevent alg:none / algorithm confusion attacks
            if (!"HS256".equals(header.path("alg").asText(""))) {
                throw new UnauthorizedException("不支持的令牌签名算法");
            }

            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = hmacSha256(signingKey, signingInput);
            byte[] providedSig = Base64.getUrlDecoder().decode(parts[2]);
            if (!MessageDigest.isEqual(expectedSig, providedSig)) {
                throw new UnauthorizedException("登录令牌签名校验失败");
            }

            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            JsonNode payload = objectMapper.readTree(payloadBytes);
            long exp = payload.path("exp").asLong(0);
            long now = Instant.now().getEpochSecond();
            if (exp <= now) {
                throw new UnauthorizedException("登录令牌已过期，请重新登录");
            }
            String jti = payload.path("jti").asText("");
            if (jti.isBlank() || revokedJtiExpiry.containsKey(jti)) {
                throw new UnauthorizedException("登录令牌已失效或已退出登录");
            }

            if (!payload.has("ver") || !payload.path("ver").isIntegralNumber()) {
                throw new UnauthorizedException("Token version is missing; please sign in again");
            }
            long tokenVersion = payload.path("ver").asLong(-1L);

            long uid = Long.parseLong(payload.path("sub").asText("-1"));
            long nowMs = System.currentTimeMillis();
            CachedAuthState cached = userAuthCache.get(uid);
            if (cached == null || cached.expiresAtMs() < nowMs) {
                UserAccount dbUser = userRepo.findById(uid)
                        .orElseThrow(() -> new UnauthorizedException("账户不存在"));
                cached = new CachedAuthState(
                        dbUser.getUsername(),
                        dbUser.getDisplayName(),
                        dbUser.getRole(),
                        dbUser.isEnabled(),
                        dbUser.getTokenVersion(),
                        nowMs + USER_CACHE_TTL_MS
                );
                userAuthCache.put(uid, cached);
            }
            if (!cached.enabled()) {
                throw new ForbiddenException("账户已被禁用");
            }

            if (tokenVersion != cached.tokenVersion()) {
                throw new UnauthorizedException("Token was revoked or the account security state changed");
            }

            return new AuthenticatedUser(
                    uid,
                    cached.username(),
                    cached.displayName(),
                    cached.role(),
                    jti
            );
        } catch (UnauthorizedException | ForbiddenException ex) {
            throw ex;
        } catch (Exception e) {
            throw new UnauthorizedException("登录令牌解析失败");
        }
    }

    private void pruneRevokedTokens() {
        long now = Instant.now().getEpochSecond();
        revokedJtiExpiry.entrySet().removeIf(e -> e.getValue() < now);
    }

    // ==================== RBAC & Horizontal Ownership Enforcement ====================

    public void requireAdmin() {
        AuthContext.requireAdmin();
    }

    public AssessmentRun requireRunAccess(Long runId) {
        AuthenticatedUser user = AuthContext.requireUser();
        AssessmentRun run = runRepo.findById(runId)
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
        enforceRunOwnership(user, run);
        return run;
    }

    public void enforceRunOwnership(AssessmentRun run) {
        enforceRunOwnership(AuthContext.requireUser(), run);
    }

    public void enforceRunOwnership(AuthenticatedUser user, AssessmentRun run) {
        if (user.isAdmin()) return;
        if (run.getOwnerUserId() == null || !Objects.equals(run.getOwnerUserId(), user.id())) {
            throw new ForbiddenException("越权访问被拒绝：您无权访问或修改其他用户的测试任务批次");
        }
    }

    public void enforceFindingAccess(SecurityFinding finding) {
        if (finding == null || finding.getRunId() == null) {
            throw new IllegalArgumentException("Finding not found");
        }
        requireRunAccess(finding.getRunId());
    }

    public Set<Long> getAccessibleRunIds() {
        AuthenticatedUser user = AuthContext.requireUser();
        if (user.isAdmin()) return null; // null means unrestricted for ADMIN
        Set<Long> ids = new HashSet<>();
        for (AssessmentRun r : runRepo.findByOwnerUserIdOrderByCreatedAtDesc(user.id())) {
            ids.add(r.getId());
        }
        return ids;
    }

    // ==================== User Management (Admin) ====================

    public List<Map<String, Object>> listUsers() {
        requireAdmin();
        return userRepo.findAllByOrderByIdAsc().stream().map(this::toUserView).toList();
    }

    @Transactional
    public Map<String, Object> createUser(String username, String displayName, String password, String role) {
        requireAdmin();
        String u = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME_PATTERN.matcher(u).matches()) {
            throw new IllegalArgumentException("用户名仅允许 3-40 位字母、数字、下划线、点或连字符");
        }
        if (userRepo.existsByUsernameIgnoreCase(u)) {
            throw new IllegalStateException("用户名已存在: " + u);
        }
        validatePasswordStrength(password);
        String r = "ADMIN".equalsIgnoreCase(role) ? "ADMIN" : "USER";

        UserAccount acc = new UserAccount();
        acc.setUsername(u);
        acc.setDisplayName(displayName == null || displayName.isBlank() ? u : displayName.trim());
        acc.setPasswordHash(hashPassword(password));
        acc.setRole(r);
        acc.setEnabled(true);
        return toUserView(userRepo.save(acc));
    }

    @Transactional
    public Map<String, Object> updateUser(Long id, String displayName, String role, Boolean enabled, Boolean unlock, String resetPassword) {
        AuthenticatedUser actor = AuthContext.requireAdmin();
        UserAccount target = userRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在: " + id));

        boolean removingAdminPrivilege = "ADMIN".equalsIgnoreCase(target.getRole())
                && ((role != null && !"ADMIN".equalsIgnoreCase(role)) || Boolean.FALSE.equals(enabled));
        if (removingAdminPrivilege && userRepo.countByRoleAndEnabledTrue("ADMIN") <= 1) {
            throw new IllegalStateException("至少需要保留一名启用状态的管理员账户");
        }
        if (Objects.equals(actor.id(), target.getId()) && Boolean.FALSE.equals(enabled)) {
            throw new IllegalStateException("不能禁用当前正在登录的管理员账户");
        }

        boolean invalidateTokens = false;
        if (displayName != null && !displayName.isBlank()) target.setDisplayName(displayName.trim());
        if (role != null && !role.isBlank()) {
            String nextRole = "ADMIN".equalsIgnoreCase(role) ? "ADMIN" : "USER";
            if (!nextRole.equalsIgnoreCase(target.getRole())) invalidateTokens = true;
            target.setRole(nextRole);
        }
        if (enabled != null) {
            if (enabled != target.isEnabled()) invalidateTokens = true;
            target.setEnabled(enabled);
        }
        if (Boolean.TRUE.equals(unlock)) {
            target.setFailedLoginAttempts(0);
            target.setLockedUntil(null);
        }
        if (resetPassword != null && !resetPassword.isBlank()) {
            validatePasswordStrength(resetPassword);
            target.setPasswordHash(hashPassword(resetPassword));
            target.setFailedLoginAttempts(0);
            target.setLockedUntil(null);
            invalidateTokens = true;
        }
        if (invalidateTokens) target.setTokenVersion(target.getTokenVersion() + 1L);
        UserAccount saved = userRepo.save(target);
        userAuthCache.remove(saved.getId());
        return toUserView(saved);
    }

    @Transactional
    public void deleteUser(Long id) {
        AuthenticatedUser actor = AuthContext.requireAdmin();
        if (Objects.equals(actor.id(), id)) {
            throw new IllegalStateException("不能删除当前正在登录的账户");
        }
        UserAccount target = userRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在: " + id));
        if ("ADMIN".equalsIgnoreCase(target.getRole()) && userRepo.countByRoleAndEnabledTrue("ADMIN") <= 1) {
            throw new IllegalStateException("不能删除最后一名管理员账户");
        }
        userRepo.deleteById(id);
        userAuthCache.remove(id);
    }

    @Transactional
    public void changeOwnPassword(String oldPassword, String newPassword) {
        AuthenticatedUser current = AuthContext.requireUser();
        UserAccount user = userRepo.findById(current.id())
                .orElseThrow(() -> new UnauthorizedException("账户不存在"));
        if (!verifyPassword(oldPassword, user.getPasswordHash())) {
            throw new UnauthorizedException("当前原密码不正确");
        }
        validatePasswordStrength(newPassword);
        user.setPasswordHash(hashPassword(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1L);
        userRepo.save(user);
        userAuthCache.remove(user.getId());
    }

    public Map<String, Object> toUserView(UserAccount u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("displayName", u.getDisplayName());
        m.put("role", u.getRole());
        m.put("enabled", u.isEnabled());
        m.put("failedLoginAttempts", u.getFailedLoginAttempts());
        m.put("locked", u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now()));
        m.put("lockedUntil", u.getLockedUntil());
        m.put("lastLoginAt", u.getLastLoginAt());
        m.put("createdAt", u.getCreatedAt());
        return m;
    }

    private static byte[] hmacSha256(byte[] key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
