package com.canjian.multiagent.service;

import com.canjian.multiagent.model.C2OperationRecord;
import com.canjian.multiagent.repository.C2OperationRecordRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Records the entire bounded request/result/error lifecycle, excluding transient secrets. */
@Service
public class C2OperationLogService {
    // The wrapped operator utility is capped at 1 MiB; retain its full bounded result.
    private static final int MAX_JSON_CHARS = 1_200_000;
    private final C2OperationRecordRepository records;
    private final ObjectMapper mapper;

    public C2OperationLogService(C2OperationRecordRepository records, ObjectMapper mapper) {
        this.records = records;
        this.mapper = mapper;
    }

    public Map<String, Object> page(Long runId, Long before, int size) {
        if (size < 1 || size > 100) throw new IllegalArgumentException("size 必须在 1-100 之间");
        List<C2OperationRecord> rows = before == null
                ? records.findByRunIdOrderByIdDesc(runId, PageRequest.of(0, size + 1))
                : records.findByRunIdAndIdLessThanOrderByIdDesc(runId, before, PageRequest.of(0, size + 1));
        boolean hasMore = rows.size() > size;
        List<C2OperationRecord> items = rows.subList(0, Math.min(size, rows.size()));
        Long nextBefore = items.isEmpty() ? null : items.get(items.size() - 1).getId();
        return Map.of("items", items, "hasMore", hasMore, "nextBefore", nextBefore == null ? 0L : nextBefore);
    }

    public Map<String, Object> execute(Long runId, String operation, Object safeInput,
                                       String transientSecret, Long pluginId, String pluginActionId,
                                       Supplier<Map<String, Object>> action) {
        C2OperationRecord record = new C2OperationRecord();
        record.setRunId(runId);
        record.setActor(AuthContext.requireUser().username());
        record.setOperation(operation);
        record.setStatus("RUNNING");
        record.setPluginId(pluginId);
        record.setPluginActionId(pluginActionId);
        record.setInputJson(safeJson(safeInput, transientSecret));
        if (safeInput instanceof Map<?, ?> input && input.get("commandId") != null) {
            String value = String.valueOf(input.get("commandId"));
            record.setCommandId(value.substring(0, Math.min(120, value.length())));
        }
        record.setStartedAt(Instant.now());
        // Fail closed if the initiating operation cannot be audited.
        record = records.saveAndFlush(record);
        try {
            Map<String, Object> output = action.get();
            record.setOutputJson(safeJson(output, transientSecret));
            Object commandId = output.getOrDefault("command_id", output.get("commandId"));
            if (commandId != null) record.setCommandId(String.valueOf(commandId).substring(0, Math.min(120, String.valueOf(commandId).length())));
            Object taskId = output.get("taskId");
            if (taskId != null) {
                record.setTaskId(String.valueOf(taskId).substring(0, Math.min(64, String.valueOf(taskId).length())));
                if (record.getCommandId() == null) record.setCommandId(record.getTaskId());
            }
            Object nodeId = output.get("nodeId");
            if (nodeId != null) record.setNodeId(String.valueOf(nodeId).substring(0, Math.min(64, String.valueOf(nodeId).length())));
            record.setStatus("SUCCEEDED");
            record.setCompletedAt(Instant.now());
            records.saveAndFlush(record);
            return output;
        } catch (RuntimeException ex) {
            record.setStatus("FAILED");
            record.setErrorMessage(clip(redactText(ex.getMessage(), transientSecret), 2000));
            record.setCompletedAt(Instant.now());
            records.saveAndFlush(record);
            throw ex;
        }
    }

    private String safeJson(Object value, String transientSecret) {
        JsonNode tree = mapper.valueToTree(value);
        redactTree(tree, transientSecret);
        String encoded = tree.toString();
        if (encoded.length() <= MAX_JSON_CHARS) return encoded;
        ObjectNode summary = mapper.createObjectNode();
        summary.put("truncated", true);
        summary.put("originalChars", encoded.length());
        summary.put("preview", encoded.substring(0, Math.min(65_536, encoded.length())));
        return summary.toString();
    }

    private void redactTree(JsonNode node, String transientSecret) {
        if (node instanceof ObjectNode object) {
            var fields = new java.util.ArrayList<java.util.Map.Entry<String, JsonNode>>();
            object.fields().forEachRemaining(fields::add);
            for (var entry : fields) {
                String key = entry.getKey().toLowerCase();
                if (key.contains("token") || key.contains("secret") || key.contains("password")
                        || key.contains("authorization") || key.contains("cookie") || key.contains("privatekey")
                        || key.contains("apikey") || key.contains("api_key") || key.contains("api-key")
                        || key.contains("credential")) {
                    object.put(entry.getKey(), "[REDACTED]");
                } else if (entry.getValue().isTextual()) {
                    object.put(entry.getKey(), redactText(entry.getValue().asText(), transientSecret));
                } else {
                    redactTree(entry.getValue(), transientSecret);
                }
            }
        } else if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = array.get(i);
                if (item.isTextual()) array.set(i, mapper.getNodeFactory().textNode(redactText(item.asText(), transientSecret)));
                else redactTree(item, transientSecret);
            }
        }
    }

    private static String redactText(String value, String secret) {
        String safe = value == null ? "" : value;
        if (secret != null && !secret.isEmpty()) safe = safe.replace(secret, "[REDACTED]");
        safe = safe.replaceAll("(?i)(Authorization\\s*[:=]\\s*(?:Basic|Bearer)\\s+)[A-Za-z0-9._~+/=-]{4,}", "$1[REDACTED]");
        safe = safe.replaceAll("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]{12,}", "Bearer [REDACTED]");
        safe = safe.replaceAll("(?i)((?:password|passwd|pwd|api[_-]?key|access[_-]?key|token|secret)\\s*[:=]\\s*['\\\"]?)[^\\s'\\\",;}{]+", "$1[REDACTED]");
        safe = safe.replaceAll("(?i)(--(?:password|passwd|pwd|api[_-]?key|token|secret)\\s+)[^\\s]+", "$1[REDACTED]");
        return safe;
    }

    private static String clip(String value, int limit) {
        if (value == null) return null;
        String suffix = "…[TRUNCATED]";
        return value.length() <= limit ? value : value.substring(0, limit - suffix.length()) + suffix;
    }
}
