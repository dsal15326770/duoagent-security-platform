package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.SkillRegistryDtos.ComplianceRegion;
import com.canjian.multiagent.dto.SkillRegistryDtos.FileTreeItem;
import com.canjian.multiagent.model.KnowledgeOverride;
import com.canjian.multiagent.repository.KnowledgeOverrideRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeOverlayServiceTest {
    private final Map<String, KnowledgeOverride> saved = new LinkedHashMap<>();
    private SkillRegistryService registry;
    private KnowledgeOverlayService service;

    @BeforeEach
    void setUp() {
        registry = mock(SkillRegistryService.class);
        KnowledgeOverrideRepository repository = mock(KnowledgeOverrideRepository.class);
        when(repository.findByKindAndEntryKey(anyString(), anyString()))
                .thenAnswer(a -> Optional.ofNullable(saved.get(a.getArgument(0) + ":" + a.getArgument(1))));
        when(repository.findByKind(anyString())).thenAnswer(a -> saved.values().stream()
                .filter(e -> e.getKind().equals(a.getArgument(0))).toList());
        when(repository.save(any(KnowledgeOverride.class))).thenAnswer(a -> {
            KnowledgeOverride entry = a.getArgument(0);
            saved.put(entry.getKind() + ":" + entry.getEntryKey(), entry);
            return entry;
        });
        doAnswer(a -> {
            KnowledgeOverride entry = a.getArgument(0);
            saved.remove(entry.getKind() + ":" + entry.getEntryKey());
            return null;
        }).when(repository).delete(any(KnowledgeOverride.class));
        when(registry.getFileTree()).thenReturn(List.of(
                new FileTreeItem("references/scope.md", "scope.md", "reference", 8),
                new FileTreeItem("verifier/run.py", "run.py", "verifier", 8)));
        when(registry.getComplianceRegions()).thenReturn(List.of(
                new ComplianceRegion("CN", "China", "Law", "Rule", "Disclosure", true)));
        service = new KnowledgeOverlayService(registry, repository, new ObjectMapper());
    }

    @Test
    void editableOverlayAndCustomNoteNeverModifyExecutableRegistry() throws Exception {
        when(registry.readSkillFile("references/scope.md")).thenReturn("original");
        assertEquals("original", service.fileContent("references/scope.md"));
        service.saveFile(new KnowledgeOverlayService.SaveFileRequest("references/scope.md", "updated"));
        assertEquals("updated", service.fileContent("references/scope.md"));
        assertEquals("OVERRIDE", service.files(null).stream().filter(f -> f.relativePath().equals("references/scope.md"))
                .findFirst().orElseThrow().source());
        assertThrows(IllegalArgumentException.class, () -> service.saveFile(
                new KnowledgeOverlayService.SaveFileRequest("verifier/run.py", "run")));
        assertThrows(IllegalArgumentException.class, () -> service.saveFile(
                new KnowledgeOverlayService.SaveFileRequest("../secrets.txt", "no")));
        assertThrows(IllegalArgumentException.class, () -> service.createFile(
                new KnowledgeOverlayService.CreateFileRequest("../bad", "Bad", "no")));

        var custom = service.createFile(new KnowledgeOverlayService.CreateFileRequest("audit-notes", "Audit notes", "notes"));
        assertEquals("custom/audit-notes.md", custom.relativePath());
        assertEquals("notes", service.customKnowledge(custom.relativePath()));
        assertThrows(IllegalArgumentException.class, () -> service.customKnowledge("references/scope.md"));
        service.deleteFile(custom.relativePath());
        assertThrows(IllegalArgumentException.class, () -> service.customKnowledge(custom.relativePath()));
        service.deleteFile("references/scope.md");
        assertEquals("original", service.fileContent("references/scope.md"));
    }

    @Test
    void complianceEditAndCustomRegionAreReloadableFromRepository() {
        var edited = new ComplianceRegion("CN", "China revised", "New law", "New rule", "New disclosure", true);
        service.saveCompliance("CN", edited);
        service.createCompliance(new ComplianceRegion("ZZ", "Custom", "Law", "Rule", "Disclosure", false));
        // Fresh service instance reads the same repository state rather than local service state.
        var fresh = new KnowledgeOverlayService(registry, mockBackedRepository(), new ObjectMapper());
        assertEquals("OVERRIDE", fresh.compliance().stream().filter(r -> r.code().equals("CN")).findFirst().orElseThrow().source());
        assertEquals("CUSTOM", fresh.compliance().stream().filter(r -> r.code().equals("ZZ")).findFirst().orElseThrow().source());
        assertThrows(IllegalArgumentException.class, () -> service.saveCompliance("CN",
                new ComplianceRegion("US", "Wrong", "Law", "Rule", "Disclosure", false)));
        service.deleteCompliance("CN");
        assertEquals("UPSTREAM", service.compliance().stream().filter(r -> r.code().equals("CN")).findFirst().orElseThrow().source());
    }

    private KnowledgeOverrideRepository mockBackedRepository() {
        KnowledgeOverrideRepository repository = mock(KnowledgeOverrideRepository.class);
        when(repository.findByKind(anyString())).thenAnswer(a -> saved.values().stream()
                .filter(e -> e.getKind().equals(a.getArgument(0))).toList());
        return repository;
    }
}
