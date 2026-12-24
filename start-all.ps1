$ErrorActionPreference = "Stop"
$Root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$PowerShell = (Get-Command "powershell.exe" -ErrorAction Stop).Source
$BackendPort = if ($env:CANJIAN_PORT) { [int]$env:CANJIAN_PORT } elseif ($env:DUOAGENT_PORT) { [int]$env:DUOAGENT_PORT } else { 18080 }
$FrontendPort = if ($env:CANJIAN_FRONTEND_PORT) { [int]$env:CANJIAN_FRONTEND_PORT } elseif ($env:DUOAGENT_FRONTEND_PORT) { [int]$env:DUOAGENT_FRONTEND_PORT } else { 5173 }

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

Write-Host "===========================================================" -ForegroundColor Cyan
Write-Host " 残剑多智能体安全检测平台" -ForegroundColor Cyan
Write-Host " Project root: $Root" -ForegroundColor Cyan
Write-Host "===========================================================" -ForegroundColor Cyan

$backendListenerPid = Get-ListenerProcessId -Port $BackendPort
if ($backendListenerPid) {
    Write-Host "Backend is already listening on port $BackendPort (PID $backendListenerPid); no duplicate process was started." -ForegroundColor Yellow
} else {
    # Visible consoles are intentional here: this is the customer-facing launcher
    # and the operator asked to watch startup and runtime logs interactively.
    $backend = Start-Process -FilePath $PowerShell -ArgumentList "-NoExit", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "$Root\start-backend.ps1" -WorkingDirectory $Root -PassThru
    Write-Host "Waiting for backend launcher (PID $($backend.Id))..." -ForegroundColor DarkCyan
    Wait-TcpPort -Port $BackendPort -TimeoutSeconds 120
    if ($backend.HasExited) {
        throw "Backend launcher exited before startup completed (exit code $($backend.ExitCode))."
    }
    $backendListenerPid = Get-ListenerProcessId -Port $BackendPort
}

$frontendListenerPid = Get-ListenerProcessId -Port $FrontendPort
if ($frontendListenerPid) {
    Write-Host "Frontend is already listening on port $FrontendPort (PID $frontendListenerPid); no duplicate process was started." -ForegroundColor Yellow
} else {
    $frontend = Start-Process -FilePath $PowerShell -ArgumentList "-NoExit", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "$Root\start-frontend.ps1" -WorkingDirectory "$Root\frontend" -PassThru
    Write-Host "Waiting for frontend launcher (PID $($frontend.Id))..." -ForegroundColor DarkCyan
    Wait-TcpPort -Port $FrontendPort -TimeoutSeconds 120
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
