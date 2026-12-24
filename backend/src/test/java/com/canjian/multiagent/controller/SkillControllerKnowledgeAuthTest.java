package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.SkillRegistryDtos.ComplianceRegion;
import com.canjian.multiagent.security.ApiSecurityExceptions.ForbiddenException;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.KnowledgeOverlayService;
import com.canjian.multiagent.service.SkillRegistryService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SkillControllerKnowledgeAuthTest {
    @Test
    void allKnowledgeWritesRequireAdminBeforeServiceMutation() {
        SkillRegistryService registry = mock(SkillRegistryService.class);
        KnowledgeOverlayService knowledge = mock(KnowledgeOverlayService.class);
        AuthService auth = mock(AuthService.class);
        doThrow(new ForbiddenException("admin required")).when(auth).requireAdmin();
        SkillController controller = new SkillController(registry, knowledge, auth);

        assertThrows(ForbiddenException.class, () -> controller.saveFile(
                new KnowledgeOverlayService.SaveFileRequest("references/entry.md", "content")));
        assertThrows(ForbiddenException.class, () -> controller.createFile(
                new KnowledgeOverlayService.CreateFileRequest("entry", "Entry", "content")));
        assertThrows(ForbiddenException.class, () -> controller.deleteFile("references/entry.md"));
        ComplianceRegion region = new ComplianceRegion("ZZ", "Region", "Law", "Rule", "Disclosure", false);
        assertThrows(ForbiddenException.class, () -> controller.createCompliance(region));
        assertThrows(ForbiddenException.class, () -> controller.saveCompliance("ZZ", region));
        assertThrows(ForbiddenException.class, () -> controller.deleteCompliance("ZZ"));
        verifyNoInteractions(knowledge);
    }
}
