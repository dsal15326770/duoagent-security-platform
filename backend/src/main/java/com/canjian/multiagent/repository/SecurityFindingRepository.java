package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.SecurityFinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SecurityFindingRepository extends JpaRepository<SecurityFinding, Long> {
    List<SecurityFinding> findByRunIdOrderByDetectedAtDesc(Long runId);
    List<SecurityFinding> findByRunIdIn(Collection<Long> runIds);
    List<SecurityFinding> findAllByOrderByDetectedAtDesc();
    long countByRunId(Long runId);
    void deleteByRunId(Long runId);
}
