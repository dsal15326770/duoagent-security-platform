package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SkillRegistryServiceTest {

    @TempDir Path tempDir;

    @Test
    void missingSkillRootDoesNotExposeStaleMetadata() {
        PlatformProperties properties = new PlatformProperties();
        properties.setSkillRoot(tempDir.resolve("missing").toString());
        SkillRegistryService service = new SkillRegistryService(properties, new ObjectMapper());

        service.reload();

        var summary = service.getSummary();
        assertFalse(summary.skillAvailable());
        assertEquals("", summary.schemaVersion());
        assertEquals(0, summary.totalAgents());
        assertEquals(0, summary.paramTypesTotal());
        assertEquals(0, summary.totalManifestGates());
    }
}
