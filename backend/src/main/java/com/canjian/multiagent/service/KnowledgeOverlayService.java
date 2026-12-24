package com.canjian.multiagent.service;

import com.canjian.multiagent.dto.SkillRegistryDtos.ComplianceRegion;
import com.canjian.multiagent.dto.SkillRegistryDtos.FileTreeItem;
import com.canjian.multiagent.model.KnowledgeOverride;
import com.canjian.multiagent.repository.KnowledgeOverrideRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Persisted, display-only overlays. No source skill file or executable registry is changed.
 * The distinction is deliberate: an edited note must never silently become executable policy.
 */
@Service
@Transactional(readOnly = true)
public class KnowledgeOverlayService {
    private static final String FILE = "FILE";
    private static final String COMPLIANCE = "COMPLIANCE";
    private static final int MAX_CONTENT_BYTES = 500_000;
    private static final Pattern CUSTOM_SLUG = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}");
    private static final Pattern REGION_CODE = Pattern.compile("[A-Z][A-Z0-9-]{1,15}");
    private final SkillRegistryService registry;
    private final KnowledgeOverrideRepository entries;
    private final ObjectMapper mapper;

    public record EditableFile(String relativePath, String name, String category, long sizeBytes,
                               String source, boolean editable) {}
    public record SaveFileRequest(String path, String content) {}
    public record CreateFileRequest(String slug, String title, String content) {}
    public record ComplianceView(String code, String name, String laws, String keyRules,
                                 String disclosurePath, boolean crossBorderRestricted, String source) {}

    public KnowledgeOverlayService(SkillRegistryService registry, KnowledgeOverrideRepository entries,
                                   ObjectMapper mapper) {
        this.registry = registry;
        this.entries = entries;
        this.mapper = mapper;
    }

    public List<EditableFile> files(String category) {
        Map<String, KnowledgeOverride> overlays = new LinkedHashMap<>();
        entries.findByKind(FILE).forEach(e -> overlays.put(e.getEntryKey(), e));
        List<EditableFile> result = new ArrayList<>();
        for (FileTreeItem file : registry.getFileTree()) {
            KnowledgeOverride overlay = overlays.remove(file.relativePath());
            String source = overlay == null ? "UPSTREAM" : "OVERRIDE";
            long size = overlay == null ? file.sizeBytes() : overlay.getContent().getBytes(StandardCharsets.UTF_8).length;
            result.add(new EditableFile(file.relativePath(), file.name(), file.category(), size, source,
                    isEditable(file)));
        }
        for (KnowledgeOverride overlay : overlays.values()) {
            if (overlay.isCustom()) {
                result.add(new EditableFile(overlay.getEntryKey(), overlay.getTitle(), "custom",
                        overlay.getContent().getBytes(StandardCharsets.UTF_8).length, "CUSTOM", true));
            }
        }
        result.sort(Comparator.comparing(EditableFile::relativePath));
        return result.stream().filter(f -> category == null || category.isBlank() ||
                "ALL".equalsIgnoreCase(category) || category.equalsIgnoreCase(f.category())).toList();
    }

    public String fileContent(String path) throws IOException {
        String key = fileKey(path);
        Optional<KnowledgeOverride> overlay = entries.findByKindAndEntryKey(FILE, key);
        if (overlay.isPresent()) {
            if (overlay.get().isCustom() || baseFile(key).isPresent()) return overlay.get().getContent();
        }
        if (baseFile(key).isEmpty()) throw new IllegalArgumentException("Skill file not found");
        return registry.readSkillFile(key);
    }

    /** Reads only an ADMIN-created custom note, never an executable skill file or arbitrary path. */
    public String customKnowledge(String path) {
        String key = fileKey(path);
        if (!key.startsWith("custom/") || !key.endsWith(".md")) {
            throw new IllegalArgumentException("Only custom knowledge documents can be referenced");
        }
        KnowledgeOverride entry = entries.findByKindAndEntryKey(FILE, key)
                .orElseThrow(() -> new IllegalArgumentException("Custom knowledge document not found"));
        if (!entry.isCustom()) throw new IllegalArgumentException("Not a custom knowledge document");
        return entry.getContent();
    }

    @Transactional
    public EditableFile saveFile(SaveFileRequest request) {
        if (request == null) throw new IllegalArgumentException("File request is required");
        String key = fileKey(request.path());
        String content = validateContent(request.content());
        KnowledgeOverride entry = entries.findByKindAndEntryKey(FILE, key).orElse(null);
        FileTreeItem base = baseFile(key).orElse(null);
        if (entry == null && (base == null || !isEditable(base))) {
            throw new IllegalArgumentException("Only listed non-executable text knowledge files can be edited");
        }
        if (entry != null && !entry.isCustom() && (base == null || !isEditable(base))) {
            throw new IllegalArgumentException("Source file is no longer editable");
        }
        if (entry == null) {
            entry = new KnowledgeOverride();
            entry.setKind(FILE);
            entry.setEntryKey(key);
            entry.setTitle(base.name());
            entry.setCategory(base.category());
            entry.setCustom(false);
        }
        entry.setContent(content);
        entries.save(entry);
        return new EditableFile(key, entry.getTitle(), entry.getCategory(),
                content.getBytes(StandardCharsets.UTF_8).length, entry.isCustom() ? "CUSTOM" : "OVERRIDE", true);
    }

    @Transactional
    public EditableFile createFile(CreateFileRequest request) {
        if (request == null || request.slug() == null || !CUSTOM_SLUG.matcher(request.slug()).matches()) {
            throw new IllegalArgumentException("Slug must contain 1-80 letters, digits, _ or -");
        }
        String path = "custom/" + request.slug() + ".md";
        if (baseFile(path).isPresent() || entries.findByKindAndEntryKey(FILE, path).isPresent()) {
            throw new IllegalStateException("Knowledge file already exists");
        }
        KnowledgeOverride entry = new KnowledgeOverride();
        entry.setKind(FILE);
        entry.setEntryKey(path);
        entry.setTitle(required(request.title(), 120, "Title"));
        entry.setCategory("custom");
        entry.setContent(validateContent(request.content()));
        entry.setCustom(true);
        entries.save(entry);
        return new EditableFile(path, entry.getTitle(), "custom",
                entry.getContent().getBytes(StandardCharsets.UTF_8).length, "CUSTOM", true);
    }

    @Transactional
    public void deleteFile(String path) {
        String key = fileKey(path);
        KnowledgeOverride entry = entries.findByKindAndEntryKey(FILE, key)
                .orElseThrow(() -> new IllegalArgumentException("No custom file or override exists"));
        entries.delete(entry); // base files reappear unchanged; custom notes disappear.
    }

    public List<ComplianceView> compliance() {
        Map<String, ComplianceView> result = new LinkedHashMap<>();
        for (ComplianceRegion region : registry.getComplianceRegions()) {
            result.put(region.code(), view(region, "UPSTREAM"));
        }
        for (KnowledgeOverride entry : entries.findByKind(COMPLIANCE)) {
            try {
                ComplianceRegion region = mapper.readValue(entry.getContent(), ComplianceRegion.class);
                if (entry.isCustom() || result.containsKey(region.code())) {
                    result.put(region.code(), view(region, entry.isCustom() ? "CUSTOM" : "OVERRIDE"));
                }
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Invalid saved compliance entry: " + entry.getEntryKey(), e);
            }
        }
        return result.values().stream().toList();
    }

    @Transactional
    public ComplianceView createCompliance(ComplianceRegion region) {
        ComplianceRegion valid = validateRegion(region);
        if (baseRegion(valid.code()).isPresent() || entries.findByKindAndEntryKey(COMPLIANCE, valid.code()).isPresent()) {
            throw new IllegalStateException("Compliance region already exists");
        }
        saveRegion(valid, true);
        return view(valid, "CUSTOM");
    }

    @Transactional
    public ComplianceView saveCompliance(String code, ComplianceRegion region) {
        String key = regionCode(code);
        ComplianceRegion valid = validateRegion(region);
        if (!key.equals(valid.code())) throw new IllegalArgumentException("Region code cannot be changed");
        KnowledgeOverride old = entries.findByKindAndEntryKey(COMPLIANCE, key).orElse(null);
        if (old == null && baseRegion(key).isEmpty()) throw new IllegalArgumentException("Compliance region not found");
        boolean custom = old != null && old.isCustom();
        saveRegion(valid, custom);
        return view(valid, custom ? "CUSTOM" : "OVERRIDE");
    }

    @Transactional
    public void deleteCompliance(String code) {
        String key = regionCode(code);
        KnowledgeOverride entry = entries.findByKindAndEntryKey(COMPLIANCE, key)
                .orElseThrow(() -> new IllegalArgumentException("No custom region or override exists"));
        entries.delete(entry);
    }

    private void saveRegion(ComplianceRegion region, boolean custom) {
        KnowledgeOverride entry = entries.findByKindAndEntryKey(COMPLIANCE, region.code()).orElseGet(KnowledgeOverride::new);
        entry.setKind(COMPLIANCE);
        entry.setEntryKey(region.code());
        entry.setTitle(region.name());
        entry.setCategory("compliance");
        entry.setCustom(custom);
        try { entry.setContent(mapper.writeValueAsString(region)); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException("Invalid compliance region", e); }
        entries.save(entry);
    }

    private ComplianceView view(ComplianceRegion r, String source) {
        return new ComplianceView(r.code(), r.name(), r.laws(), r.keyRules(), r.disclosurePath(),
                r.crossBorderRestricted(), source);
    }

    private Optional<ComplianceRegion> baseRegion(String code) {
        return registry.getComplianceRegions().stream().filter(r -> r.code().equals(code)).findFirst();
    }

    private Optional<FileTreeItem> baseFile(String path) {
        return registry.getFileTree().stream().filter(f -> f.relativePath().equals(path)).findFirst();
    }

    private boolean isEditable(FileTreeItem file) {
        String category = file.category();
        String lower = file.relativePath().toLowerCase(Locale.ROOT);
        return file.sizeBytes() <= 250_000 && !"verifier".equals(category)
                && !"verifier-test".equals(category) && !"tools".equals(category)
                && (lower.endsWith(".md") || lower.endsWith(".txt") || lower.endsWith(".json")
                    || lower.endsWith(".yaml") || lower.endsWith(".yml") || lower.endsWith(".csv"));
    }

    private String fileKey(String path) {
        if (path == null || path.isBlank() || path.length() > 256 || path.startsWith("/") || path.contains("\\")
                || path.contains("..") || path.chars().anyMatch(c -> c < 32 || c == 127)) {
            throw new IllegalArgumentException("Invalid skill file path");
        }
        return path;
    }

    private String validateContent(String value) {
        if (value == null || value.getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT_BYTES
                || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Content must be text and limited to 500 KB");
        }
        return value;
    }

    private String regionCode(String value) {
        if (value == null || !REGION_CODE.matcher(value).matches()) {
            throw new IllegalArgumentException("Region code must contain 2-16 uppercase letters, digits or -");
        }
        return value;
    }

    private ComplianceRegion validateRegion(ComplianceRegion r) {
        if (r == null) throw new IllegalArgumentException("Compliance region is required");
        String code = regionCode(r.code());
        return new ComplianceRegion(code, required(r.name(), 120, "Name"), required(r.laws(), 4000, "Laws"),
                required(r.keyRules(), 8000, "Key rules"), required(r.disclosurePath(), 500, "Disclosure path"),
                r.crossBorderRestricted());
    }

    private String required(String value, int max, String name) {
        if (value == null || value.isBlank() || value.length() > max || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " is required and limited to " + max + " characters");
        }
        return value.trim();
    }
}
