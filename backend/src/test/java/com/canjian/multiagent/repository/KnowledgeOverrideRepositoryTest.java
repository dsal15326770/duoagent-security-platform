package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.KnowledgeOverride;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
class KnowledgeOverrideRepositoryTest {
    @Autowired KnowledgeOverrideRepository repository;
    @Autowired TestEntityManager entityManager;

    @Test
    void contentSurvivesPersistenceContextClear() {
        KnowledgeOverride entry = new KnowledgeOverride();
        entry.setKind("FILE");
        entry.setEntryKey("custom/persist.md");
        entry.setTitle("Persisted knowledge");
        entry.setCategory("custom");
        entry.setContent("Saved content");
        entry.setCustom(true);
        repository.saveAndFlush(entry);
        entityManager.clear();
        KnowledgeOverride reloaded = repository.findByKindAndEntryKey("FILE", "custom/persist.md").orElseThrow();
        assertEquals("Saved content", reloaded.getContent());
        assertTrue(reloaded.isCustom());
    }
}
