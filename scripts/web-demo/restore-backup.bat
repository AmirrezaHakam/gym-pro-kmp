@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0restore-backup.ps1" %*
exit /b %ERRORLEVEL%
