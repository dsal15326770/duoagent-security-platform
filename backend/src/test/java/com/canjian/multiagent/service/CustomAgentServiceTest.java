package com.canjian.multiagent.service;

import com.canjian.multiagent.controller.CustomAgentController;
import com.canjian.multiagent.model.CustomAgentDefinition;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.CustomAgentDefinitionRepository;
import com.canjian.multiagent.security.AuthContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomAgentServiceTest {
    private final CustomAgentDefinitionRepository definitions = mock(CustomAgentDefinitionRepository.class);
    private final AgentTaskExecutionRepository tasks = mock(AgentTaskExecutionRepository.class);
    private final SkillRegistryService skills = mock(SkillRegistryService.class);
    private final KnowledgeOverlayService knowledge = mock(KnowledgeOverlayService.class);
    private final CustomAgentService service = new CustomAgentService(definitions, tasks, skills, knowledge, new ObjectMapper());

    @AfterEach void clearUser() { AuthContext.clear(); }

    private CustomAgentService.Input input(String path, List<Integer> deps) {
        return new CustomAgentService.Input("鉴权复核员", "custom", "核验业务对象权限", "P2_SPECIALIST_VALIDATION",
                "只在授权范围内记录真实请求与响应", path, deps, true);
    }

    @Test void createsStableIdAndServerOwnedOutputPath() {
        when(knowledge.customKnowledge("custom/checklist.md")).thenReturn("仅供参考的核查清单");
        when(definitions.saveAndFlush(any())).thenAnswer(inv -> {
            CustomAgentDefinition d = inv.getArgument(0);
            d.setId(7L);
            return d;
        });
        when(definitions.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.create(input("custom/checklist.md", List.of()));
        assertEquals(1007, result.agentId());
        assertEquals("custom-agent-1007-report.md", result.outputFile());
        assertEquals("custom/checklist.md", result.knowledgePath());
        verify(definitions).saveAndFlush(any());
    }

    @Test void missingCustomKnowledgeFailsClosedBeforePersisting() {
        when(knowledge.customKnowledge("custom/missing.md"))
                .thenThrow(new IllegalArgumentException("not a saved custom document"));
        assertThrows(IllegalArgumentException.class, () -> service.create(input("custom/missing.md", List.of())));
        verify(definitions, never()).saveAndFlush(any());
    }

    @Test void selectedAgentRequiresAllDeclaredUpstreamNodes() {
        CustomAgentDefinition d = new CustomAgentDefinition();
        d.setId(7L);
        d.setAgentId(1007);
        d.setEnabled(true);
        d.setDependsOnIdsJson("[2,4]");
        when(definitions.findByAgentId(1007)).thenReturn(Optional.of(d));
        assertThrows(IllegalArgumentException.class, () -> service.validateSelected(Set.of(1007, 2)));
        assertEquals(List.of(d), service.validateSelected(Set.of(1007, 2, 4)));
        d.setEnabled(false);
        assertThrows(IllegalArgumentException.class, () -> service.validateSelected(Set.of(1007, 2, 4)));
    }

    @Test void referencedDefinitionCannotBeDeleted() {
        CustomAgentDefinition d = new CustomAgentDefinition();
        d.setAgentId(1007);
        when(definitions.findById(7L)).thenReturn(Optional.of(d));
        when(tasks.existsByAgentId(1007)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> service.delete(7L));
        verify(definitions, never()).delete(any());
    }

    @Test void onlyAdminCanMutateDefinitionButAuthenticatedUserCanRead() {
        CustomAgentService mocked = mock(CustomAgentService.class);
        CustomAgentController controller = new CustomAgentController(mocked);
        AuthContext.set(new AuthContext.AuthenticatedUser(3L, "reader", "Reader", "USER", "session"));
        assertDoesNotThrow(controller::list);
        assertThrows(RuntimeException.class, () -> controller.create(input(null, List.of())));
        verify(mocked, never()).create(any());
        AuthContext.set(new AuthContext.AuthenticatedUser(1L, "admin", "Admin", "ADMIN", "session"));
        assertDoesNotThrow(() -> controller.create(input(null, List.of())));
        verify(mocked).create(any());
    }
}
