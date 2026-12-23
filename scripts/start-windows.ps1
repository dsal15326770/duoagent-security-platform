$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$PowerShell = (Get-Command "powershell.exe" -ErrorAction Stop).Source

# Delegate to the canonical launcher.  It uses npm.cmd instead of the blocked
# npm.ps1 shim and starts both child consoles with ExecutionPolicy Bypass.
& $PowerShell -NoProfile -ExecutionPolicy Bypass -File "$Root\start-all.ps1"
