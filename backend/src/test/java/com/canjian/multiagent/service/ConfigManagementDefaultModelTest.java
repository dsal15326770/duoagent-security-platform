package com.canjian.multiagent.service;

import com.canjian.multiagent.config.PlatformProperties;
import com.canjian.multiagent.model.LlmModelConfig;
import com.canjian.multiagent.repository.LlmModelConfigRepository;
import com.canjian.multiagent.repository.McpServerConfigRepository;
import com.canjian.multiagent.repository.ProxyProfileRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ConfigManagementDefaultModelTest {

    @Test
    void omittedModelDoesNotSelectUntestedTemplate() {
        LlmModelConfigRepository models = mock(LlmModelConfigRepository.class);
        LlmModelConfig model = new LlmModelConfig();
        model.setId(1L);
        model.setEnabled(true);
        model.setDefaultConfig(true);
        when(models.findAllByOrderByDefaultConfigDescUpdatedAtDesc()).thenReturn(List.of(model));
        ConfigManagementService service = new ConfigManagementService(models, mock(ProxyProfileRepository.class),
                mock(McpServerConfigRepository.class), new PlatformProperties(), mock(RealtimeEventService.class));

        assertTrue(service.findDefaultModelEntity().isEmpty());
        model.setLastTestStatus("SUCCESS");
        model.setLastTestedAt(Instant.now());
        assertEquals(1L, service.findDefaultModelEntity().orElseThrow().getId());
    }
}
