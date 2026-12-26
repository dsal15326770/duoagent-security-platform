$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path

function Get-CompatibleEnvironmentValue {
    param(
        [Parameter(Mandatory = $true)][string]$CanonicalName,
        [Parameter(Mandatory = $true)][string]$LegacyName,
        [AllowNull()][string]$DefaultValue
    )
    # Existing shells may not inherit a newly saved user environment variable.
    # Keep explicit process settings first, then consult persistent user/machine settings.
    foreach ($scope in @("Process", "User", "Machine")) {
        $canonical = [Environment]::GetEnvironmentVariable($CanonicalName, $scope)
        if (-not [string]::IsNullOrWhiteSpace($canonical)) { return $canonical }
        $legacy = [Environment]::GetEnvironmentVariable($LegacyName, $scope)
        if (-not [string]::IsNullOrWhiteSpace($legacy)) { return $legacy }
    }
    return $DefaultValue
}

if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = "$Root\.gradle" }
if (-not $env:TEMP) { $env:TEMP = "$Root\.tmp" }
if (-not $env:TMP) { $env:TMP = "$Root\.tmp" }
$env:CANJIAN_DATA_DIR = Get-CompatibleEnvironmentValue "CANJIAN_DATA_DIR" "DUOAGENT_DATA_DIR" "$Root\data"
$env:CANJIAN_WORKSPACES_DIR = Get-CompatibleEnvironmentValue "CANJIAN_WORKSPACES_DIR" "DUOAGENT_WORKSPACES_DIR" "$env:CANJIAN_DATA_DIR\workspaces"
$env:CANJIAN_LOG_FILE = Get-CompatibleEnvironmentValue "CANJIAN_LOG_FILE" "DUOAGENT_LOG_FILE" "$env:CANJIAN_DATA_DIR\logs\backend.log"
$env:CANJIAN_SKILL_ROOT = Get-CompatibleEnvironmentValue "CANJIAN_SKILL_ROOT" "DUOAGENT_SKILL_ROOT" "$Root\pentest-skill"
$env:CANJIAN_PYTHON = Get-CompatibleEnvironmentValue "CANJIAN_PYTHON" "DUOAGENT_PYTHON" "auto"

$configuredDbPath = Get-CompatibleEnvironmentValue "CANJIAN_DB_PATH" "DUOAGENT_DB_PATH" $null
if ([string]::IsNullOrWhiteSpace($configuredDbPath)) {
    $newDbPath = "$env:CANJIAN_DATA_DIR\db\canjian_multi_agent_security_platform"
    $legacyDbPath = "$env:CANJIAN_DATA_DIR\db\duoagent_platform"
    $legacyDbExists = (Test-Path -LiteralPath "$legacyDbPath.mv.db") -or (Test-Path -LiteralPath "$legacyDbPath.trace.db")
    $newDbExists = (Test-Path -LiteralPath "$newDbPath.mv.db") -or (Test-Path -LiteralPath "$newDbPath.trace.db")
    $env:CANJIAN_DB_PATH = if ($legacyDbExists -and -not $newDbExists) { $legacyDbPath } else { $newDbPath }
} else {
    $env:CANJIAN_DB_PATH = $configuredDbPath
}

$env:CANJIAN_H2_CONSOLE = "false"
$env:CANJIAN_BIND_ADDRESS = Get-CompatibleEnvironmentValue "CANJIAN_BIND_ADDRESS" "DUOAGENT_BIND_ADDRESS" "127.0.0.1"
$env:CANJIAN_PORT = Get-CompatibleEnvironmentValue "CANJIAN_PORT" "DUOAGENT_PORT" "18080"

$dbDir = Split-Path -Parent $env:CANJIAN_DB_PATH
$logDir = Split-Path -Parent $env:CANJIAN_LOG_FILE
New-Item -ItemType Directory -Force -Path $env:GRADLE_USER_HOME,$env:TEMP,$env:CANJIAN_DATA_DIR,$dbDir,$logDir,$env:CANJIAN_WORKSPACES_DIR | Out-Null

$Java = (Get-Command "java.exe" -ErrorAction Stop).Source

$JarPath = "$Root\backend\build\libs\canjian-multi-agent-security-platform-backend-1.0.0.jar"
$needsBuild = -not (Test-Path -LiteralPath $JarPath)
if (-not $needsBuild) {
    $jarTime = (Get-Item -LiteralPath $JarPath).LastWriteTimeUtc
    $inputs = @(Get-ChildItem -LiteralPath "$Root\backend\src\main" -File -Recurse)
    $inputs += Get-Item -LiteralPath "$Root\backend\build.gradle", "$Root\backend\settings.gradle"
    $needsBuild = @($inputs | Where-Object { $_.LastWriteTimeUtc -gt $jarTime } | Select-Object -First 1).Count -gt 0
}
if ($needsBuild) {
    Write-Host "[Backend] Building Spring Boot JAR because it is missing or older than its source..." -ForegroundColor Cyan
    $Gradle = (Get-Command "gradle" -ErrorAction Stop).Source
    Push-Location "$Root\backend"
    try {
        & $Gradle bootJar -x test --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "Backend JAR build failed with exit code $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
    if (-not (Test-Path -LiteralPath $JarPath)) { throw "Backend JAR was not created at $JarPath" }
}

Write-Host "[Backend] Starting Java 21 Spring Boot server on http://$($env:CANJIAN_BIND_ADDRESS):$($env:CANJIAN_PORT) ..." -ForegroundColor Green
& $Java "-Djava.io.tmpdir=$($env:TEMP)" -jar $JarPath
if ($LASTEXITCODE -ne 0) { throw "Backend server exited with code $LASTEXITCODE" }
