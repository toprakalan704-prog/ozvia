@echo off
title Ozvia Cloud address
echo This gives your Ozvia Cloud a public web address. Close this window to turn the address off.
echo.
:run
"%ProgramFiles%\Tailscale\tailscale.exe" status --peers=false
echo.
"%ProgramFiles%\Tailscale\tailscale.exe" funnel 8787
echo The address stopped. Trying again in 10 seconds.
ping -n 11 127.0.0.1 >nul
goto run
