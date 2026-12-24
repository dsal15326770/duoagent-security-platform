package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.AgentNodeTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentNodeTaskRepository extends JpaRepository<AgentNodeTask, Long> {
    Optional<AgentNodeTask> findByTaskId(String taskId);
    Optional<AgentNodeTask> findByTaskIdAndRunId(String taskId, Long runId);
    List<AgentNodeTask> findByNodeIdAndStatusOrderByCreatedAtAsc(String nodeId, String status);
    List<AgentNodeTask> findByNodeIdOrderByCreatedAtDesc(String nodeId);
    List<AgentNodeTask> findByRunIdAndActionTypeOrderByCreatedAtDesc(Long runId, String actionType);
    List<AgentNodeTask> findTop100ByOrderByCreatedAtDesc();
    void deleteByNodeId(String nodeId);
    void deleteByRunId(Long runId);
}
