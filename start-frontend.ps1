$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
if (-not $env:npm_config_cache) { $env:npm_config_cache = "$Root\.npm-cache" }
if (-not $env:TEMP) { $env:TEMP = "$Root\.tmp" }
if (-not $env:TMP) { $env:TMP = "$Root\.tmp" }
$FrontendHost = if ($env:CANJIAN_FRONTEND_HOST) { $env:CANJIAN_FRONTEND_HOST.Trim() } elseif ($env:DUOAGENT_FRONTEND_HOST) { $env:DUOAGENT_FRONTEND_HOST.Trim() } else { "127.0.0.1" }
$FrontendPort = if ($env:CANJIAN_FRONTEND_PORT) { [int]$env:CANJIAN_FRONTEND_PORT } elseif ($env:DUOAGENT_FRONTEND_PORT) { [int]$env:DUOAGENT_FRONTEND_PORT } else { 5173 }

New-Item -ItemType Directory -Force -Path $env:npm_config_cache,$env:TEMP | Out-Null

# Use npm.cmd explicitly.  Calling the PowerShell npm shim is commonly blocked
# by the local execution policy even though Node.js itself is available.
$Npm = (Get-Command "npm.cmd" -ErrorAction Stop).Source

Push-Location "$Root\frontend"
try {
    if (-not (Test-Path "$Root\frontend\node_modules")) {
        Write-Host "[Frontend] Installing npm packages with the configured cache..." -ForegroundColor Cyan
        & $Npm install --registry=https://registry.npmmirror.com --no-audit --no-fund
    }
    Write-Host "[Frontend] Starting Vue 3 + Vite UI on http://${FrontendHost}:$FrontendPort ..." -ForegroundColor Green
    & $Npm run dev -- --host $FrontendHost --port $FrontendPort
} finally {
    Pop-Location
}
