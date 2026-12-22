@echo off
title Ozvia Cloud
cd /d "%~dp0"
where node >nul 2>nul || winget install -e --id OpenJS.NodeJS.LTS
where node >nul 2>nul || (echo If Node installed, close this window and open start.bat again. If not, open start.bat again and press Yes when Windows asks. & pause & exit /b)
if not exist config.json (node server.mjs & pause & exit /b)
:run
node server.mjs
rem 3 = already running, or config.json has a mistake. Trying again would not help.
if %errorlevel%==3 (pause & exit /b)
echo The server stopped. Starting it again in 5 seconds. Close this window to stop it.
ping -n 6 127.0.0.1 >nul
goto run
