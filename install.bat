@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\install.ps1" %*
set "RC=%ERRORLEVEL%"
if %RC% NEQ 0 (
  echo.
  pause
)
exit /b %RC%
