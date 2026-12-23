package com.duoagent.platform.repository;

import com.duoagent.platform.model.AgentNode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentNodeRepository extends JpaRepository<AgentNode, Long> {
    Optional<AgentNode> findByNodeId(String nodeId);
    List<AgentNode> findAllByOrderByUpdatedAtDesc();
    List<AgentNode> findByAuthorizedRunIdOrderByUpdatedAtDesc(Long runId);
}
