package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentReproductionEvidenceTest {
    @TempDir Path root;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void acceptsBoundedIndependentComparisonEvidence() throws Exception {
        Fixture f = fixture();
        var accepted = EnvironmentReproductionEvidence.validate(f.run(), mapper);
        assertTrue(accepted.accepted(), accepted.reason());
        assertEquals(64, accepted.manifestSha256().length());
    }

    @Test void rejectsModelClaimWithoutMatchingCapturedEvidence() throws Exception {
        Fixture f = fixture();
        Files.writeString(f.recreated(), "tampered captured observation ".repeat(5));
        var rejected = EnvironmentReproductionEvidence.validate(f.run(), mapper);
        assertFalse(rejected.accepted());
        assertTrue(rejected.reason().contains("SHA-256"));
    }

    @Test void rejectsTraversalAndSameFileEvidence() throws Exception {
        Fixture f = fixture();
        @SuppressWarnings("unchecked") Map<String, Object> check = (Map<String, Object>) f.checks().getFirst();
        check.put("sourceEvidencePath", "environment/../source-capture.txt");
        writeManifest(f.manifest(), f.fields());
        assertFalse(EnvironmentReproductionEvidence.validate(f.run(), mapper).accepted());

        check.put("sourceEvidencePath", "source-capture.txt");
        check.put("recreatedEvidencePath", "source-capture.txt");
        writeManifest(f.manifest(), f.fields());
        assertFalse(EnvironmentReproductionEvidence.validate(f.run(), mapper).accepted());

        check.put("sourceEvidencePath", f.source().toAbsolutePath().toString());
        check.put("recreatedEvidencePath", "recreated-capture.txt");
        writeManifest(f.manifest(), f.fields());
        assertFalse(EnvironmentReproductionEvidence.validate(f.run(), mapper).accepted());
    }

    @Test void rejectsSymlinkedEvidenceWhenPlatformAllowsCreatingOne() throws Exception {
        Fixture f = fixture();
        Path link = root.resolve("linked-source.txt");
        try {
            Files.createSymbolicLink(link, f.source());
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            return; // Windows without Developer Mode cannot create a test symlink.
        }
        @SuppressWarnings("unchecked") Map<String, Object> check = (Map<String, Object>) f.checks().getFirst();
        check.put("sourceEvidencePath", "linked-source.txt");
        writeManifest(f.manifest(), f.fields());
        assertFalse(EnvironmentReproductionEvidence.validate(f.run(), mapper).accepted());
    }

    @Test void rejectsMismatchedExpectedObservedEvenWhenFilesExist() throws Exception {
        Fixture f = fixture();
        @SuppressWarnings("unchecked") Map<String, Object> check = (Map<String, Object>) f.checks().getFirst();
        check.put("observed", "different behavior");
        writeManifest(f.manifest(), f.fields());
        var rejected = EnvironmentReproductionEvidence.validate(f.run(), mapper);
        assertFalse(rejected.accepted());
        assertTrue(rejected.reason().contains("不一致"));
    }

    private Fixture fixture() throws Exception {
        AssessmentRun run = new AssessmentRun();
        run.setRunCode("RUN-REPRO-TEST");
        run.setWorkspacePath(root.toString());
        Path environment = root.resolve("environment");
        Files.createDirectories(environment);
        Path analysis = environment.resolve("reverse-analysis.md");
        Path source = root.resolve("source-capture.txt");
        Path recreated = root.resolve("recreated-capture.txt");
        Files.writeString(analysis, "# Real reverse analysis with version, input/output and uncertainty. ".repeat(3));
        Files.writeString(source, "source service protocol response and version capture ".repeat(4));
        Files.writeString(recreated, "recreated service protocol response and version capture ".repeat(4));
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("name", "protocol fingerprint");
        check.put("expected", "HTTP 200 with challenge marker");
        check.put("observed", "HTTP 200 with challenge marker");
        check.put("matched", true);
        check.put("sourceEvidencePath", "source-capture.txt");
        check.put("sourceSha256", sha(source));
        check.put("recreatedEvidencePath", "recreated-capture.txt");
        check.put("recreatedSha256", sha(recreated));
        List<Map<String, Object>> checks = List.of(check);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("schemaVersion", 1);
        fields.put("runCode", run.getRunCode());
        fields.put("status", "MATCHED");
        fields.put("isolationStatement", "Isolated lab only; operator can stop and roll back all local changes.");
        fields.put("reverseAnalysisSha256", sha(analysis));
        fields.put("comparisonChecks", checks);
        Path manifest = environment.resolve("reconstruction-manifest.json");
        writeManifest(manifest, fields);
        return new Fixture(run, source, recreated, manifest, fields, checks);
    }

    private void writeManifest(Path file, Map<String, Object> fields) throws Exception {
        Files.writeString(file, mapper.writeValueAsString(fields), StandardCharsets.UTF_8);
    }

    private String sha(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    private record Fixture(AssessmentRun run, Path source, Path recreated, Path manifest,
                           Map<String, Object> fields, List<Map<String, Object>> checks) {}
}
