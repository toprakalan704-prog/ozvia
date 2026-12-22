@echo off
cd /d "%~dp0"
where node >nul 2>nul || winget install -e --id OpenJS.NodeJS.LTS
where node >nul 2>nul || (echo Node was installed. Close this window and open start.bat again. & pause & exit /b)
node server.mjs
pause
