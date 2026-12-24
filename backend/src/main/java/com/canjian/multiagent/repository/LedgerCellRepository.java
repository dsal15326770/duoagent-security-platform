package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.LedgerCell;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LedgerCellRepository extends JpaRepository<LedgerCell, Long> {
    List<LedgerCell> findByRunIdOrderByCellIdAsc(Long runId);
    Optional<LedgerCell> findByRunIdAndCellId(Long runId, String cellId);
    long countByRunId(Long runId);
    @Query("select l.runId, count(l) from LedgerCell l where l.runId in :runIds group by l.runId")
    List<Object[]> countGroupedByRunId(@Param("runIds") Collection<Long> runIds);
    void deleteByRunId(Long runId);
}
