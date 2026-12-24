package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.AgentTaskExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AgentTaskExecutionRepository extends JpaRepository<AgentTaskExecution, Long> {
    List<AgentTaskExecution> findByRunIdOrderByAgentIdAsc(Long runId);
    List<AgentTaskExecution> findByRunIdIn(Collection<Long> runIds);
    Optional<AgentTaskExecution> findByRunIdAndAgentId(Long runId, Integer agentId);
    boolean existsByAgentId(Integer agentId);
    void deleteByRunId(Long runId);
}
