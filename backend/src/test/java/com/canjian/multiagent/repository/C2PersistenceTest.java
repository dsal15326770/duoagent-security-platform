package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.C2OperationRecord;
import com.canjian.multiagent.model.C2PluginManifest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
class C2PersistenceTest {
    @Autowired C2OperationRecordRepository operations;
    @Autowired C2PluginManifestRepository plugins;
    @Autowired EntityManager entityManager;

    @Test void pluginAndOperationSurviveFlushAndReloadAndHistoryIsRunScoped() {
        C2PluginManifest plugin = new C2PluginManifest();
        plugin.setName("validated preset"); plugin.setVersion("1.0");
        plugin.setOriginalFilename("preset.json"); plugin.setSha256("a".repeat(64));
        plugin.setManifestJson("{\"schemaVersion\":1}"); plugin.setUploadedBy("admin");
        plugin.setUploadedAt(Instant.now()); plugin.setEnabled(false);
        Long pluginId = plugins.saveAndFlush(plugin).getId();

        C2OperationRecord record = new C2OperationRecord();
        record.setRunId(41L); record.setActor("operator"); record.setOperation("PLUGIN_QUEUE");
        record.setStatus("SUCCEEDED"); record.setPluginId(pluginId); record.setPluginActionId("ping");
        record.setCommandId("CMD-1"); record.setInputJson("{\"command\":\"PING\"}");
        record.setOutputJson("{\"command_id\":\"CMD-1\"}"); record.setStartedAt(Instant.now());
        record.setCompletedAt(Instant.now());
        Long recordId = operations.saveAndFlush(record).getId();
        entityManager.clear();

        assertFalse(plugins.findById(pluginId).orElseThrow().isEnabled());
        assertEquals("CMD-1", operations.findById(recordId).orElseThrow().getCommandId());
        assertEquals(1, operations.findByRunIdOrderByIdDesc(41L, PageRequest.of(0, 2)).size());
        assertTrue(operations.findByRunIdOrderByIdDesc(42L, PageRequest.of(0, 2)).isEmpty());
    }
}
