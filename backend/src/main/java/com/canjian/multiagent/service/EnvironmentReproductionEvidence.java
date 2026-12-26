package com.canjian.multiagent.service;

import com.canjian.multiagent.model.AssessmentRun;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Checks the run-scoped reconstruction acceptance contract. This never executes the
 * supplied build steps or connects to an endpoint: the two captured observations
 * and their hashes are required so a model's claim alone cannot clear the gate.
 */
final class EnvironmentReproductionEvidence {
    static final String MANIFEST = "environment/reconstruction-manifest.json";
    private static final int MAX_MANIFEST_BYTES = 1_048_576;
    private static final int MAX_EVIDENCE_BYTES = 5_242_880;

    private EnvironmentReproductionEvidence() {}

    record Validation(boolean accepted, String reason, String manifestSha256) {
        static Validation deny(String reason) { return new Validation(false, reason, null); }
    }

    static Validation validate(AssessmentRun run, ObjectMapper mapper) {
        if (run == null || run.getWorkspacePath() == null || run.getRunCode() == null)
            return Validation.deny("任务工作区或任务编号缺失");
        try {
            Path root = Path.of(run.getWorkspacePath()).toAbsolutePath().normalize();
            Path manifestPath = safeFile(root, MANIFEST, MAX_MANIFEST_BYTES);
            if (manifestPath == null) return Validation.deny("缺少受限工作区内的复刻验收清单 " + MANIFEST);
            byte[] raw = Files.readAllBytes(manifestPath);
            JsonNode manifest = mapper.readTree(raw);
            if (manifest == null || !manifest.isObject() || manifest.path("schemaVersion").asInt(-1) != 1)
                return Validation.deny("复刻验收清单的 schemaVersion 必须为 1");
            if (!run.getRunCode().equals(manifest.path("runCode").asText()))
                return Validation.deny("复刻验收清单未绑定当前任务编号");
            if (!"MATCHED".equals(manifest.path("status").asText()))
                return Validation.deny("复刻验收结果尚未标记为 MATCHED");
            if (!validText(manifest.path("isolationStatement").asText(), 20, 1000))
                return Validation.deny("需要说明隔离环境、授权边界和回滚方式");

            Path analysis = safeFile(root, "environment/reverse-analysis.md", MAX_EVIDENCE_BYTES);
            if (analysis == null || !shaMatches(analysis, manifest.path("reverseAnalysisSha256").asText()))
                return Validation.deny("逆向分析工件缺失或 SHA-256 与验收清单不一致");

            JsonNode checks = manifest.path("comparisonChecks");
            if (!checks.isArray() || checks.isEmpty() || checks.size() > 32)
                return Validation.deny("comparisonChecks 必须包含 1 至 32 项来源/复刻对照");
            for (int i = 0; i < checks.size(); i++) {
                JsonNode check = checks.get(i);
                if (!validText(check.path("name").asText(), 3, 120)
                        || !check.path("matched").asBoolean(false))
                    return Validation.deny("第 " + (i + 1) + " 项对照未命名或未匹配");
                String expected = check.path("expected").asText();
                String observed = check.path("observed").asText();
                if (!validText(expected, 3, 512) || !expected.equals(observed))
                    return Validation.deny("第 " + (i + 1) + " 项预期与复刻观测不一致");
                String sourcePath = check.path("sourceEvidencePath").asText();
                String recreatedPath = check.path("recreatedEvidencePath").asText();
                if (sourcePath.equals(recreatedPath))
                    return Validation.deny("第 " + (i + 1) + " 项来源与复刻证据不能是同一文件");
                Path source = safeFile(root, sourcePath, MAX_EVIDENCE_BYTES);
                Path recreated = safeFile(root, recreatedPath, MAX_EVIDENCE_BYTES);
                if (source == null || recreated == null
                        || !shaMatches(source, check.path("sourceSha256").asText())
                        || !shaMatches(recreated, check.path("recreatedSha256").asText()))
                    return Validation.deny("第 " + (i + 1) + " 项证据文件缺失、越界或 SHA-256 不匹配");
            }
            return new Validation(true, "复刻清单及对照证据已通过机械校验；不代表证明环境完全等价", sha256(manifestPath));
        } catch (Exception e) {
            return Validation.deny("复刻验收清单无法解析或校验：" + e.getClass().getSimpleName());
        }
    }

    private static boolean validText(String value, int min, int max) {
        return value != null && value.length() >= min && value.length() <= max && !value.isBlank();
    }

    private static Path safeFile(Path root, String relative, int maxBytes) throws Exception {
        if (relative == null || relative.isBlank() || relative.length() > 240) return null;
        Path rel = Path.of(relative.replace('\\', '/'));
        if (rel.isAbsolute()) return null;
        for (Path segment : rel) if (segment.toString().equals("..") || segment.toString().equals(".")) return null;
        Path file = root.resolve(rel).normalize();
        if (!file.startsWith(root) || Files.isSymbolicLink(file)
                || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        Path walk = root;
        for (Path segment : rel) {
            walk = walk.resolve(segment);
            BasicFileAttributes attrs = Files.readAttributes(walk, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || attrs.isOther()) return null;
        }
        Path realRoot = root.toRealPath();
        Path realFile = file.toRealPath();
        if (!realFile.startsWith(realRoot)) return null;
        long size = Files.size(realFile);
        if (size < 80 || size > maxBytes) return null;
        return realFile;
    }

    private static boolean shaMatches(Path file, String claimed) throws Exception {
        return claimed != null && claimed.matches("(?i)[0-9a-f]{64}")
                && sha256(file).equalsIgnoreCase(claimed);
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            while (channel.read(buffer) != -1) {
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
