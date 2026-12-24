@echo off
setlocal
set "ROOT=%~dp0"
echo Starting CanJian Multi-Agent Security Testing Platform...
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%ROOT%start-all.ps1"
if errorlevel 1 (
  echo.
  echo CanJian Multi-Agent Security Testing Platform failed to start. Keep this window open and copy the error above.
  pause
  exit /b 1
)
endlocal
