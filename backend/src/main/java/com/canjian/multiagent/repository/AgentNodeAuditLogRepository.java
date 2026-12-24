package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.AgentNodeAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AgentNodeAuditLogRepository extends JpaRepository<AgentNodeAuditLog, Long> {
    List<AgentNodeAuditLog> findTop100ByOrderByCreatedAtDesc();
}
