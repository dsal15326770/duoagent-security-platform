package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.AssessmentRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AssessmentRunRepository extends JpaRepository<AssessmentRun, Long> {
    Optional<AssessmentRun> findByRunCode(String runCode);
    List<AssessmentRun> findAllByOrderByCreatedAtDesc();
    List<AssessmentRun> findByOwnerUserIdOrderByCreatedAtDesc(Long ownerUserId);
}
