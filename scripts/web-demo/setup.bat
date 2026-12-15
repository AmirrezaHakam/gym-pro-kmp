@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0launch-web-demo.ps1" -SetupOnly
set "GYMPRO_EXIT=%ERRORLEVEL%"
if not "%GYMPRO_EXIT%"=="0" pause
exit /b %GYMPRO_EXIT%
