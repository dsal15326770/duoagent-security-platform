package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.RequestDtos.AuthorizedShellDispatchRequest;
import com.canjian.multiagent.dto.RequestDtos.C2BindingRequest;
import com.canjian.multiagent.dto.RequestDtos.C2EnqueueRequest;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.model.C2PluginManifest;
import com.canjian.multiagent.repository.C2PluginManifestRepository;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Declarative C2 presets only. Uploaded bytes are never loaded as code by the management process.
 * Admin review + exact digest is required before any preset can be used on an authorized run.
 */
@Service
public class C2PluginService {
    private static final int MAX_BYTES = 65_536;
    private static final Set<String> ROOT_KEYS = Set.of("schemaVersion", "name", "version", "description", "actions");
    private static final Set<String> ACTION_KEYS = Set.of("id", "label", "kind", "command", "shell", "sleepSeconds", "ttlSeconds", "byteAllowance", "timeoutSeconds", "outputLimitBytes");
    private static final Set<String> QUEUE_COMMANDS = Set.of("PING", "HOST_SUMMARY", "SLEEP", "EXIT");
    private static final Set<String> SHELLS = Set.of("AUTO", "POWERSHELL", "CMD", "BASH", "SH");

    private final C2PluginManifestRepository repository;
    private final C2OperatorService c2;
    private final AuthorizedShellService shell;
    private final C2OperationLogService audit;
    private final AuthService auth;
    private final ObjectMapper mapper;

    public C2PluginService(C2PluginManifestRepository repository, C2OperatorService c2,
                           AuthorizedShellService shell, C2OperationLogService audit,
                           AuthService auth, ObjectMapper mapper) {
        this.repository = repository;
        this.c2 = c2;
        this.shell = shell;
        this.audit = audit;
        this.auth = auth;
        this.mapper = mapper;
    }

    public List<C2PluginManifest> list() {
        AuthContext.requireUser();
        return repository.findAllByOrderByUploadedAtDesc().stream()
                .filter(p -> p.isEnabled() || AuthContext.isAdmin()).toList();
    }

    public C2PluginManifest upload(MultipartFile file) {
        auth.requireAdmin();
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("C2 插件必须是 1-65536 字节的 JSON 清单");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,98}\\.json") || filename.contains("..")) {
            throw new IllegalArgumentException("仅接受安全文件名的 .json 声明式插件；不接受脚本或压缩包");
        }
        String contentType = file.getContentType();
        if (contentType != null && !Set.of("application/json", "text/json", "text/plain", "application/octet-stream").contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("C2 插件 MIME 类型必须是 JSON 文本");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("C2 插件文件过大或为空");
            String raw = decodeUtf8(bytes);
            JsonNode root = mapper.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(raw);
            validateManifest(root);
            C2PluginManifest plugin = new C2PluginManifest();
            plugin.setName(text(root, "name", 120));
            plugin.setVersion(text(root, "version", 40));
            plugin.setOriginalFilename(filename);
            plugin.setSha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            plugin.setUploadedBy(AuthContext.requireUser().username());
            plugin.setUploadedAt(Instant.now());
            plugin.setManifestJson(raw);
            plugin.setEnabled(false);
            return repository.saveAndFlush(plugin);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("C2 插件不是有效的 UTF-8 JSON 清单");
        }
    }

    public C2PluginManifest setEnabled(Long id, boolean enabled, String expectedSha256, boolean reviewConfirmed) {
        auth.requireAdmin();
        C2PluginManifest plugin = get(id);
        if (enabled) {
            if (!reviewConfirmed || expectedSha256 == null || !MessageDigest.isEqual(
                    expectedSha256.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
                    plugin.getSha256().getBytes(StandardCharsets.US_ASCII))) {
                throw new IllegalArgumentException("启用前必须审阅插件清单并提交完全一致的 SHA-256 与确认标志");
            }
            try { validateManifest(mapper.readTree(plugin.getManifestJson())); }
            catch (Exception e) { throw new IllegalStateException("已存插件清单校验失败，拒绝启用"); }
        }
        plugin.setEnabled(enabled);
        return repository.saveAndFlush(plugin);
    }

    public Map<String, Object> execute(Long runId, Long id, String actionId, ExecuteRequest request) {
        auth.requireRunAccess(runId);
        C2PluginManifest plugin = get(id);
        if (!plugin.isEnabled()) throw new IllegalStateException("插件尚未由管理员审核启用");
        if (request == null || !Boolean.TRUE.equals(request.authorizationConfirmed())) {
            throw new IllegalArgumentException("每次插件执行必须确认当前任务的书面授权范围");
        }
        JsonNode root;
        try { root = mapper.readTree(plugin.getManifestJson()); validateManifest(root); }
        catch (Exception e) { throw new IllegalStateException("插件清单完整性校验失败"); }
        String digest;
        try { digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(plugin.getManifestJson().getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("插件摘要计算失败"); }
        if (!digest.equals(plugin.getSha256())) throw new IllegalStateException("插件内容摘要与上传记录不符");
        JsonNode action = null;
        for (JsonNode candidate : root.get("actions")) {
            if (candidate.get("id").asText().equals(actionId)) { action = candidate; break; }
        }
        if (action == null) throw new IllegalArgumentException("插件动作不存在");
        String kind = action.get("kind").asText();
        String command = action.get("command").asText();
        Map<String, Object> safeInput = new LinkedHashMap<>();
        safeInput.put("pluginId", id);
        safeInput.put("pluginSha256", digest);
        safeInput.put("actionId", actionId);
        safeInput.put("kind", kind);
        safeInput.put("authorizationConfirmed", true);
        if ("QUEUE".equals(kind)) {
            if (request.binding() == null) throw new IllegalArgumentException("QUEUE 动作需要完整 session/plan/build 绑定");
            safeInput.put("binding", request.binding());
            safeInput.put("command", command);
            final JsonNode selected = action;
            return audit.execute(runId, "PLUGIN_QUEUE", safeInput, request.operatorToken(), id, actionId,
                    () -> c2.enqueue(runId, new C2EnqueueRequest(request.binding(), command,
                            integer(selected, "sleepSeconds"), integer(selected, "ttlSeconds"),
                            integer(selected, "byteAllowance"), request.operatorToken())));
        }
        if (request.nodeId() == null || request.nodeId().isBlank()) throw new IllegalArgumentException("NODE_SHELL 动作需要选择已绑定 Agent 节点");
        if (request.justification() == null || request.justification().isBlank()) throw new IllegalArgumentException("NODE_SHELL 动作需要填写操作理由");
        safeInput.put("nodeId", request.nodeId());
        safeInput.put("justification", request.justification());
        safeInput.put("commandSha256", sha256(command));
        final JsonNode selected = action;
        return audit.execute(runId, "PLUGIN_NODE_SHELL", safeInput, null, id, actionId, () -> {
            AgentNodeTask task = shell.dispatch(runId, new AuthorizedShellDispatchRequest(
                    request.nodeId(), command, selected.path("shell").asText("AUTO"), null, null,
                    integer(selected, "timeoutSeconds"), integer(selected, "outputLimitBytes"),
                    request.justification(), true));
            return Map.of("taskId", task.getTaskId(), "nodeId", task.getNodeId(),
                    "status", task.getStatus(), "executionLocation", "BOUND_AGENT_NODE",
                    "note", "下发成功不等于执行完成；请查看 Shell 任务的 stdout/stderr/退出码/证据哈希");
        });
    }

    private C2PluginManifest get(Long id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("插件不存在：" + id));
    }

    private static String decodeUtf8(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 不可用", e); }
    }

    private static void validateManifest(JsonNode root) {
        if (root == null || !root.isObject()) throw new IllegalArgumentException("插件根节点必须是 JSON 对象");
        allowKeys(root, ROOT_KEYS);
        if (!root.path("schemaVersion").isInt() || root.path("schemaVersion").asInt() != 1)
            throw new IllegalArgumentException("schemaVersion 必须为 1");
        text(root, "name", 120); text(root, "version", 40);
        if (root.has("description")) text(root, "description", 1000);
        JsonNode actions = root.path("actions");
        if (!actions.isArray() || actions.isEmpty() || actions.size() > 16)
            throw new IllegalArgumentException("actions 必须包含 1-16 个动作");
        Set<String> ids = new HashSet<>();
        for (JsonNode action : actions) {
            if (!action.isObject()) throw new IllegalArgumentException("动作必须是 JSON 对象");
            allowKeys(action, ACTION_KEYS);
            String id = text(action, "id", 80);
            if (!id.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}") || !ids.add(id))
                throw new IllegalArgumentException("动作 ID 无效或重复");
            text(action, "label", 160);
            String kind = text(action, "kind", 20);
            String command = text(action, "command", "NODE_SHELL".equals(kind) ? 2048 : 32);
            if ("QUEUE".equals(kind)) {
                if (!QUEUE_COMMANDS.contains(command)) throw new IllegalArgumentException("QUEUE 仅支持固定命令 PING/HOST_SUMMARY/SLEEP/EXIT");
                if (action.has("shell") || action.has("timeoutSeconds") || action.has("outputLimitBytes"))
                    throw new IllegalArgumentException("QUEUE 动作不接受 Shell 字段");
                bounded(action, "ttlSeconds", 1, 900);
                bounded(action, "byteAllowance", 0, 65536);
                if ("SLEEP".equals(command)) boundedRequired(action, "sleepSeconds", 1, 900);
                else if (action.has("sleepSeconds")) throw new IllegalArgumentException("仅 SLEEP 可设置 sleepSeconds");
            } else if ("NODE_SHELL".equals(kind)) {
                if (action.has("sleepSeconds") || action.has("ttlSeconds") || action.has("byteAllowance"))
                    throw new IllegalArgumentException("NODE_SHELL 动作不接受队列字段");
                if (action.has("shell") && !SHELLS.contains(text(action, "shell", 20)))
                    throw new IllegalArgumentException("无效 shell 类型");
                bounded(action, "timeoutSeconds", 1, 1800);
                bounded(action, "outputLimitBytes", 1024, 262144);
            } else throw new IllegalArgumentException("kind 仅支持 QUEUE 或 NODE_SHELL");
        }
    }

    private static void allowKeys(JsonNode node, Set<String> allowed) {
        node.fieldNames().forEachRemaining(key -> {
            if (!allowed.contains(key)) throw new IllegalArgumentException("插件字段不在允许清单中：" + key);
        });
    }
    private static String text(JsonNode node, String name, int max) {
        JsonNode value = node.path(name);
        if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > max)
            throw new IllegalArgumentException(name + " 必须是 1-" + max + " 字符的非空文本");
        return value.asText();
    }
    private static Integer integer(JsonNode node, String field) {
        return node.has(field) ? node.get(field).asInt() : null;
    }
    private static void bounded(JsonNode node, String field, int min, int max) {
        if (!node.has(field)) return;
        boundedRequired(node, field, min, max);
    }
    private static void boundedRequired(JsonNode node, String field, int min, int max) {
        JsonNode value = node.path(field);
        if (!value.isInt() || value.asInt() < min || value.asInt() > max)
            throw new IllegalArgumentException(field + " 必须在 " + min + "-" + max + " 之间");
    }

    public record ExecuteRequest(C2BindingRequest binding, String operatorToken, String nodeId,
                                 String justification, Boolean authorizationConfirmed) {}
}
