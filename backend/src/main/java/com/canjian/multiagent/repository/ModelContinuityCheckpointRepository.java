package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.ModelContinuityCheckpoint;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ModelContinuityCheckpointRepository extends JpaRepository<ModelContinuityCheckpoint, Long> {
    Optional<ModelContinuityCheckpoint> findByRunIdAndAgentId(Long runId, Integer agentId);

    /** Serializes protocol mutation and its checkpoint-file write across workers. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ModelContinuityCheckpoint c where c.runId = :runId and c.agentId = :agentId")
    Optional<ModelContinuityCheckpoint> findByRunIdAndAgentIdForUpdate(
            @Param("runId") Long runId,
            @Param("agentId") Integer agentId
    );
    List<ModelContinuityCheckpoint> findByRunIdOrderByAgentIdAsc(Long runId);
    List<ModelContinuityCheckpoint> findByStateIn(Collection<String> states);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ModelContinuityCheckpoint c where c.state in :states")
    List<ModelContinuityCheckpoint> findByStateInForUpdate(@Param("states") Collection<String> states);
    void deleteByRunId(Long runId);
}
