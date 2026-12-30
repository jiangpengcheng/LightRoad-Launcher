@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0Amap-Components.ps1" -Action Menu
set "rc=%errorlevel%"
pause
exit /b %rc%
