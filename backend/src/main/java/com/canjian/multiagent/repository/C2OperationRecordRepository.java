package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.C2OperationRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import java.util.List;

public interface C2OperationRecordRepository extends JpaRepository<C2OperationRecord, Long> {
    List<C2OperationRecord> findByRunIdOrderByIdDesc(Long runId, Pageable pageable);
    List<C2OperationRecord> findByRunIdAndIdLessThanOrderByIdDesc(Long runId, Long beforeId, Pageable pageable);
    void deleteByRunId(Long runId);
}
