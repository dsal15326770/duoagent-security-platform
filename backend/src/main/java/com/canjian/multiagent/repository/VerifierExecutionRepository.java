package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.VerifierExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VerifierExecutionRepository extends JpaRepository<VerifierExecution, Long> {
    List<VerifierExecution> findByRunIdOrderByExecutedAtDesc(Long runId);
    List<VerifierExecution> findAllByOrderByExecutedAtDesc();
    void deleteByRunId(Long runId);
}
