$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$PowerShell = (Get-Command "powershell.exe" -ErrorAction Stop).Source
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
$env:CANJIAN_PORT = Get-CompatibleEnvironmentValue "CANJIAN_PORT" "DUOAGENT_PORT" "18080"
$env:CANJIAN_FRONTEND_PORT = Get-CompatibleEnvironmentValue "CANJIAN_FRONTEND_PORT" "DUOAGENT_FRONTEND_PORT" "5173"
$BackendPort = [int]$env:CANJIAN_PORT
$FrontendPort = [int]$env:CANJIAN_FRONTEND_PORT

function Wait-TcpPort {
    param(
        [Parameter(Mandatory = $true)][int]$Port,
        [int]$TimeoutSeconds = 90
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $client = New-Object System.Net.Sockets.TcpClient
        try {
            $pending = $client.BeginConnect("127.0.0.1", $Port, $null, $null)
            if ($pending.AsyncWaitHandle.WaitOne(500) -and $client.Connected) {
                $client.EndConnect($pending)
                return
            }
        } catch {
            # The child process may still be starting; retry until the deadline.
        } finally {
            $client.Dispose()
        }
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for 127.0.0.1:$Port"
}

function Get-ListenerProcessId {
    param([Parameter(Mandatory = $true)][int]$Port)
    $listener = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($listener) { return [int]$listener.OwningProcess }
    return $null
}

function Test-PlatformIdentity {
    param([ValidateSet("Backend", "Frontend")][string]$Component, [int]$Port)
    try {
        if ($Component -eq "Backend") {
            $status = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/api/auth/status" -TimeoutSec 5
            $listenerPid = Get-ListenerProcessId -Port $Port
            $process = Get-CimInstance Win32_Process -Filter "ProcessId=$listenerPid" -ErrorAction Stop
            $command = $process.CommandLine.Replace('\\', '\')
            return ($status.platform -eq "残剑多智能体安全检测平台" -and $status.loginRequired -eq $true -and
                $command.IndexOf("$Root\backend\build\libs\canjian-multi-agent-security-platform-backend-1.0.0.jar", [StringComparison]::OrdinalIgnoreCase) -ge 0)
        }
        $response = Invoke-WebRequest -Uri "http://127.0.0.1:$Port/login" -UseBasicParsing -TimeoutSec 5
        $listenerPid = Get-ListenerProcessId -Port $Port
        $process = Get-CimInstance Win32_Process -Filter "ProcessId=$listenerPid" -ErrorAction Stop
        $command = $process.CommandLine.Replace('\\', '\')
        return ($response.StatusCode -eq 200 -and $response.Content.Contains('/src/main.ts') -and
            $command.IndexOf($Root, [StringComparison]::OrdinalIgnoreCase) -ge 0)
    } catch {
        return $false
    }
}

function Wait-PlatformIdentity {
    param([ValidateSet("Backend", "Frontend")][string]$Component, [int]$Port)
    $deadline = (Get-Date).AddSeconds(20)
    while ((Get-Date) -lt $deadline) {
        if (Test-PlatformIdentity -Component $Component -Port $Port) { return }
        Start-Sleep -Seconds 1
    }
    throw "$Component port $Port is listening, but its HTTP endpoint is not this platform."
}

Write-Host "===========================================================" -ForegroundColor Cyan
Write-Host " 残剑多智能体安全检测平台" -ForegroundColor Cyan
Write-Host " Project root: $Root" -ForegroundColor Cyan
Write-Host "===========================================================" -ForegroundColor Cyan

$backendListenerPid = Get-ListenerProcessId -Port $BackendPort
if ($backendListenerPid) {
    if (-not (Test-PlatformIdentity -Component Backend -Port $BackendPort)) {
        throw "Port $BackendPort belongs to another or unhealthy service; refusing to claim the backend is running."
    }
    Write-Host "Backend is already listening on port $BackendPort (PID $backendListenerPid); no duplicate process was started." -ForegroundColor Yellow
} else {
    # Visible consoles are intentional here: this is the customer-facing launcher
    # and the operator asked to watch startup and runtime logs interactively.
    $backend = Start-Process -FilePath $PowerShell -ArgumentList "-NoExit", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "$Root\start-backend.ps1" -WorkingDirectory $Root -PassThru
    Write-Host "Waiting for backend launcher (PID $($backend.Id))..." -ForegroundColor DarkCyan
    Wait-TcpPort -Port $BackendPort -TimeoutSeconds 120
    Wait-PlatformIdentity -Component Backend -Port $BackendPort
    if ($backend.HasExited) {
        throw "Backend launcher exited before startup completed (exit code $($backend.ExitCode))."
    }
    $backendListenerPid = Get-ListenerProcessId -Port $BackendPort
}

$frontendListenerPid = Get-ListenerProcessId -Port $FrontendPort
if ($frontendListenerPid) {
    if (-not (Test-PlatformIdentity -Component Frontend -Port $FrontendPort)) {
        throw "Port $FrontendPort belongs to another or unhealthy service; refusing to claim the frontend is running."
    }
    Write-Host "Frontend is already listening on port $FrontendPort (PID $frontendListenerPid); no duplicate process was started." -ForegroundColor Yellow
} else {
    $frontend = Start-Process -FilePath $PowerShell -ArgumentList "-NoExit", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "$Root\start-frontend.ps1" -WorkingDirectory "$Root\frontend" -PassThru
    Write-Host "Waiting for frontend launcher (PID $($frontend.Id))..." -ForegroundColor DarkCyan
    Wait-TcpPort -Port $FrontendPort -TimeoutSeconds 120
    Wait-PlatformIdentity -Component Frontend -Port $FrontendPort
    if ($frontend.HasExited) {
        throw "Frontend launcher exited before startup completed (exit code $($frontend.ExitCode))."
    }
    $frontendListenerPid = Get-ListenerProcessId -Port $FrontendPort
}

Write-Host ""
Write-Host "Backend API : http://127.0.0.1:$BackendPort" -ForegroundColor Green
Write-Host "Frontend UI : http://127.0.0.1:$FrontendPort" -ForegroundColor Green
Write-Host "Listener PIDs: backend=$backendListenerPid frontend=$frontendListenerPid" -ForegroundColor DarkCyan
Write-Host "Shell mode  : authorized red/purple runs only" -ForegroundColor Yellow
