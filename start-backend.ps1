$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = "$Root\.gradle" }
if (-not $env:TEMP) { $env:TEMP = "$Root\.tmp" }
if (-not $env:TMP) { $env:TMP = "$Root\.tmp" }
if (-not $env:DUOAGENT_DATA_DIR) { $env:DUOAGENT_DATA_DIR = "$Root\data" }
if (-not $env:DUOAGENT_DB_PATH) { $env:DUOAGENT_DB_PATH = "$env:DUOAGENT_DATA_DIR\db\duoagent_platform" }
if (-not $env:DUOAGENT_WORKSPACES_DIR) { $env:DUOAGENT_WORKSPACES_DIR = "$env:DUOAGENT_DATA_DIR\workspaces" }
if (-not $env:DUOAGENT_LOG_FILE) { $env:DUOAGENT_LOG_FILE = "$env:DUOAGENT_DATA_DIR\logs\backend.log" }
$env:DUOAGENT_H2_CONSOLE = "false"
if (-not $env:DUOAGENT_BIND_ADDRESS) { $env:DUOAGENT_BIND_ADDRESS = "127.0.0.1" }
if (-not $env:DUOAGENT_PORT) { $env:DUOAGENT_PORT = "18080" }

$dbDir = Split-Path -Parent $env:DUOAGENT_DB_PATH
$logDir = Split-Path -Parent $env:DUOAGENT_LOG_FILE
New-Item -ItemType Directory -Force -Path $env:GRADLE_USER_HOME,$env:TEMP,$env:DUOAGENT_DATA_DIR,$dbDir,$logDir,$env:DUOAGENT_WORKSPACES_DIR | Out-Null

$Java = (Get-Command "java.exe" -ErrorAction Stop).Source

$JarPath = "$Root\backend\build\libs\duoagent-platform-backend-1.0.0.jar"
if (-not (Test-Path $JarPath)) {
    Write-Host "[Backend] Building Spring Boot JAR with project-local dependencies..." -ForegroundColor Cyan
    $Gradle = (Get-Command "gradle" -ErrorAction Stop).Source
    Push-Location "$Root\backend"
    try {
        & $Gradle bootJar -x test --no-daemon
    } finally {
        Pop-Location
    }
}

Write-Host "[Backend] Starting Java 21 Spring Boot server on http://$($env:DUOAGENT_BIND_ADDRESS):$($env:DUOAGENT_PORT) ..." -ForegroundColor Green
& $Java "-Djava.io.tmpdir=$($env:TEMP)" -jar $JarPath
