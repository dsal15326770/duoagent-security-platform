package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.MissionPlanningRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.time.Instant;

public interface MissionPlanningRecordRepository extends JpaRepository<MissionPlanningRecord, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from MissionPlanningRecord p where p.id = :id")
    Optional<MissionPlanningRecord> findByIdForUpdate(@Param("id") String id);
    long deleteByCreatedAtBefore(Instant cutoff);
    long deleteByImportedRunId(Long runId);
}
