@echo off
title Ozvia Cloud: always on is off
del "%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\Ozvia Cloud.cmd" 2>nul
powercfg /change standby-timeout-ac 30
powercfg /setacvalueindex scheme_current sub_buttons lidaction 1
powercfg /setactive scheme_current
echo Ozvia Cloud no longer starts with Windows. This PC sleeps after 30 minutes again, or when you close the lid.
pause
