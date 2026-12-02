@echo off
setlocal
rem Export container logs to E:\blog\log before shutting down.
rem Usage: export-logs.bat            (export only)
rem        export-logs.bat -StopContainers  (export, then docker compose stop)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0export-logs.ps1" %*
echo.
pause