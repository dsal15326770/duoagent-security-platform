package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.MissionDialogueMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface MissionDialogueMessageRepository extends JpaRepository<MissionDialogueMessage, Long> {
    List<MissionDialogueMessage> findByRunIdOrderByIdAsc(Long runId);
    List<MissionDialogueMessage> findTop200ByRunIdOrderByIdDesc(Long runId);
    List<MissionDialogueMessage> findTop12ByRunIdOrderByIdDesc(Long runId);
    java.util.Optional<MissionDialogueMessage> findByIdAndRunId(Long id, Long runId);
    java.util.Optional<MissionDialogueMessage> findFirstByRunIdAndRoleAndSourceOrderByIdDesc(Long runId, String role, String source);
    long countByRunIdAndRoleAndCreatedAtAfter(Long runId, String role, Instant after);
    long countByRunIdAndRoleInAndCreatedAtAfter(Long runId, java.util.Collection<String> roles, Instant after);
    void deleteByRunId(Long runId);
}
