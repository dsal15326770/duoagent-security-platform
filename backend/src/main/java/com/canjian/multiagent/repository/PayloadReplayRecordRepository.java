package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.PayloadReplayRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PayloadReplayRecordRepository extends JpaRepository<PayloadReplayRecord, Long> {
    List<PayloadReplayRecord> findByRunIdOrderByCreatedAtDesc(Long runId);
    List<PayloadReplayRecord> findByRunIdAndFindingIdOrderByCreatedAtDesc(Long runId, Long findingId);
    Optional<PayloadReplayRecord> findByIdAndRunId(Long id, Long runId);
    void deleteByRunId(Long runId);
}
