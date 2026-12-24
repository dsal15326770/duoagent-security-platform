package com.canjian.multiagent.controller;

import com.canjian.multiagent.model.AgentNode;
import com.canjian.multiagent.model.AgentNodeAuditLog;
import com.canjian.multiagent.model.AgentNodeTask;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.AgentNodeSecurityService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/agent-nodes")
public class AgentNodeController {

    private final AgentNodeSecurityService nodeService;
    private final AuthService authService;

    public AgentNodeController(AgentNodeSecurityService nodeService, AuthService authService) {
        this.nodeService = nodeService;
        this.authService = authService;
    }

    public record RegisterNodeRequest(String nodeId, String name, String osType) {}
    public record StatusReasonRequest(String reason) {}
    public record DispatchNodeTaskRequest(String actionType, Long runId, String paramsJson) {}

    // ==================== Admin Management Plane (ADMIN JWT Required) ====================

    @GetMapping("/admin/nodes")
    public List<AgentNode> listNodes() {
        authService.requireAdmin();
        return nodeService.listNodes();
    }

    @PostMapping("/admin/nodes")
    public Map<String, Object> registerNode(@RequestBody RegisterNodeRequest req) {
        authService.requireAdmin();
        return nodeService.registerNode(req.nodeId(), req.name(), req.osType());
    }

    @PostMapping("/admin/nodes/{nodeId}/quarantine")
    public AgentNode quarantineNode(@PathVariable String nodeId, @RequestBody(required = false) StatusReasonRequest req) {
        authService.requireAdmin();
        return nodeService.setNodeStatus(nodeId, "QUARANTINED", req != null ? req.reason() : "管理员手动安全隔离");
    }

    @PostMapping("/admin/nodes/{nodeId}/activate")
    public AgentNode activateNode(@PathVariable String nodeId, @RequestBody(required = false) StatusReasonRequest req) {
        authService.requireAdmin();
        return nodeService.setNodeStatus(nodeId, "ACTIVE", req != null ? req.reason() : "管理员解除隔离");
    }

    @PostMapping("/admin/nodes/{nodeId}/rotate-secret")
    public Map<String, Object> rotateSecret(@PathVariable String nodeId) {
        authService.requireAdmin();
        return nodeService.rotateNodeSecret(nodeId);
    }

    @DeleteMapping("/admin/nodes/{nodeId}")
    public Map<String, Object> deleteNode(@PathVariable String nodeId) {
        authService.requireAdmin();
        nodeService.deleteNode(nodeId);
        return Map.of("deleted", true, "nodeId", nodeId);
    }

    @PostMapping("/admin/nodes/{nodeId}/tasks")
    public AgentNodeTask dispatchTask(@PathVariable String nodeId, @RequestBody DispatchNodeTaskRequest req) {
        authService.requireAdmin();
        return nodeService.dispatchTask(nodeId, req.actionType(), req.runId(), req.paramsJson());
    }

    @GetMapping("/admin/tasks")
    public List<AgentNodeTask> listTasks() {
        authService.requireAdmin();
        return nodeService.listTasks();
    }

    @GetMapping("/admin/audit-logs")
    public List<AgentNodeAuditLog> listAuditLogs() {
        authService.requireAdmin();
        return nodeService.listAuditLogs();
    }

    // ==================== Scoped Zero-Trust Client Data Plane (Per-Node HMAC Only) ====================

    @PostMapping("/v1/heartbeat")
    public Map<String, Object> heartbeat(
            @RequestHeader(value = "X-Node-Id", required = false) String nodeId,
            @RequestHeader(value = "X-Node-Timestamp", required = false) String ts,
            @RequestHeader(value = "X-Node-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Node-Signature", required = false) String sig,
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request
    ) {
        return nodeService.handleHeartbeat(nodeId, ts, nonce, sig, request.getRequestURI(), rawBody == null ? "{}" : rawBody, request.getRemoteAddr());
    }

    @PostMapping("/v1/poll")
    public Map<String, Object> pollTasks(
            @RequestHeader(value = "X-Node-Id", required = false) String nodeId,
            @RequestHeader(value = "X-Node-Timestamp", required = false) String ts,
            @RequestHeader(value = "X-Node-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Node-Signature", required = false) String sig,
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request
    ) {
        return nodeService.handlePollTasks(nodeId, ts, nonce, sig, request.getRequestURI(), rawBody == null ? "{}" : rawBody, request.getRemoteAddr());
    }

    @PostMapping("/v1/tasks/{taskId}/result")
    public Map<String, Object> submitResult(
            @PathVariable String taskId,
            @RequestHeader(value = "X-Node-Id", required = false) String nodeId,
            @RequestHeader(value = "X-Node-Timestamp", required = false) String ts,
            @RequestHeader(value = "X-Node-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Node-Signature", required = false) String sig,
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request
    ) {
        return nodeService.handleTaskResult(taskId, nodeId, ts, nonce, sig, request.getRequestURI(), rawBody == null ? "{}" : rawBody, request.getRemoteAddr());
    }
}
