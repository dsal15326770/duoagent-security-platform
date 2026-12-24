package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.KnowledgeOverride;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface KnowledgeOverrideRepository extends JpaRepository<KnowledgeOverride, Long> {
    List<KnowledgeOverride> findByKind(String kind);
    Optional<KnowledgeOverride> findByKindAndEntryKey(String kind, String entryKey);
}
