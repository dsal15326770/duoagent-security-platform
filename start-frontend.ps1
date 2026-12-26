$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
function Get-CompatibleEnvironmentValue {
    param([string]$CanonicalName, [string]$LegacyName, [string]$DefaultValue)
    foreach ($scope in @("Process", "User", "Machine")) {
        $canonical = [Environment]::GetEnvironmentVariable($CanonicalName, $scope)
        if (-not [string]::IsNullOrWhiteSpace($canonical)) { return $canonical }
        $legacy = [Environment]::GetEnvironmentVariable($LegacyName, $scope)
        if (-not [string]::IsNullOrWhiteSpace($legacy)) { return $legacy }
    }
    return $DefaultValue
}
if (-not $env:npm_config_cache) { $env:npm_config_cache = "$Root\.npm-cache" }
if (-not $env:TEMP) { $env:TEMP = "$Root\.tmp" }
if (-not $env:TMP) { $env:TMP = "$Root\.tmp" }
$FrontendHost = Get-CompatibleEnvironmentValue "CANJIAN_FRONTEND_HOST" "DUOAGENT_FRONTEND_HOST" "127.0.0.1"
$FrontendPort = [int](Get-CompatibleEnvironmentValue "CANJIAN_FRONTEND_PORT" "DUOAGENT_FRONTEND_PORT" "5173")
$env:CANJIAN_PORT = Get-CompatibleEnvironmentValue "CANJIAN_PORT" "DUOAGENT_PORT" "18080"

New-Item -ItemType Directory -Force -Path $env:npm_config_cache,$env:TEMP | Out-Null

# Use npm.cmd explicitly.  Calling the PowerShell npm shim is commonly blocked
# by the local execution policy even though Node.js itself is available.
$Npm = (Get-Command "npm.cmd" -ErrorAction Stop).Source

Push-Location "$Root\frontend"
try {
    if (-not (Test-Path "$Root\frontend\node_modules")) {
        Write-Host "[Frontend] Installing npm packages with the configured cache..." -ForegroundColor Cyan
        & $Npm install --registry=https://registry.npmmirror.com --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw "Frontend npm install failed with exit code $LASTEXITCODE" }
    }
    Write-Host "[Frontend] Starting Vue 3 + Vite UI on http://${FrontendHost}:$FrontendPort ..." -ForegroundColor Green
    & $Npm run dev -- --host $FrontendHost --port $FrontendPort
    if ($LASTEXITCODE -ne 0) { throw "Frontend dev server exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
