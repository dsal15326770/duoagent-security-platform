package com.canjian.multiagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@ConfigurationProperties(prefix = "platform")
public class PlatformProperties {

    private String dataDir = "./data";
    private String skillRoot = "./pentest-skill";
    private String workspacesDir = "./data/workspaces";
    private String pythonExecutable = "auto";
    private String jwtSecret = "";
    private int tokenTtlMinutes = 480;
    private boolean allowPrivateProbeUrls = false;
    private String defaultAdminPassword = "";
    private List<String> corsAllowedOrigins = new ArrayList<>();

    private volatile String resolvedPythonCache;

    public boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    public String resolvePythonExecutable() {
        if (pythonExecutable != null && !pythonExecutable.isBlank() && !"auto".equalsIgnoreCase(pythonExecutable.trim())) {
            return pythonExecutable.trim();
        }
        if (resolvedPythonCache != null) {
            return resolvedPythonCache;
        }
        List<String> candidates = isWindows()
                ? List.of("python", "python3", "py")
                : List.of("python3", "python", "/usr/bin/python3", "/usr/local/bin/python3");
        for (String candidate : candidates) {
            if (isExecutableAvailable(candidate)) {
                resolvedPythonCache = candidate;
                return candidate;
            }
        }
        resolvedPythonCache = isWindows() ? "python" : "python3";
        return resolvedPythonCache;
    }

    private boolean isExecutableAvailable(String cmd) {
        try {
            if (cmd.contains("/") || cmd.contains("\\")) {
                return Files.isExecutable(Path.of(cmd));
            }
            Process p = new ProcessBuilder(cmd, "--version").redirectErrorStream(true).start();
            boolean finished = p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    public String getDataDir() { return dataDir; }
    public void setDataDir(String dataDir) { this.dataDir = dataDir; }

    public String getSkillRoot() { return skillRoot; }
    public void setSkillRoot(String skillRoot) { this.skillRoot = skillRoot; }

    public String getWorkspacesDir() { return workspacesDir; }
    public void setWorkspacesDir(String workspacesDir) { this.workspacesDir = workspacesDir; }

    public String getPythonExecutable() { return resolvePythonExecutable(); }
    public void setPythonExecutable(String pythonExecutable) {
        this.pythonExecutable = pythonExecutable;
        this.resolvedPythonCache = null;
    }

    public String getJwtSecret() { return jwtSecret; }
    public void setJwtSecret(String jwtSecret) { this.jwtSecret = jwtSecret; }

    public int getTokenTtlMinutes() { return tokenTtlMinutes; }
    public void setTokenTtlMinutes(int tokenTtlMinutes) { this.tokenTtlMinutes = tokenTtlMinutes; }

    public boolean isAllowPrivateProbeUrls() { return allowPrivateProbeUrls; }
    public void setAllowPrivateProbeUrls(boolean allowPrivateProbeUrls) { this.allowPrivateProbeUrls = allowPrivateProbeUrls; }

    public String getDefaultAdminPassword() { return defaultAdminPassword; }
    public void setDefaultAdminPassword(String defaultAdminPassword) { this.defaultAdminPassword = defaultAdminPassword; }

    public List<String> getCorsAllowedOrigins() { return corsAllowedOrigins; }
    public void setCorsAllowedOrigins(List<String> corsAllowedOrigins) { this.corsAllowedOrigins = corsAllowedOrigins; }
}
