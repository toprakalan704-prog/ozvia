@echo off
title Ozvia Cloud address
echo This gives your Ozvia Cloud a public web address. Close this window to turn the address off.
echo.
"%ProgramFiles%\Tailscale\tailscale.exe" status --peers=false
echo.
"%ProgramFiles%\Tailscale\tailscale.exe" funnel 8787
pause
