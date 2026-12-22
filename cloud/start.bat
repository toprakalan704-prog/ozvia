@echo off
cd /d "%~dp0"
where node >nul 2>nul || winget install -e --id OpenJS.NodeJS.LTS
where node >nul 2>nul || (echo If Node installed, close this window and open start.bat again. If not, open start.bat again and press Yes when Windows asks. & pause & exit /b)
node server.mjs
pause
