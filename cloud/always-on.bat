@echo off
title Ozvia Cloud: always on
set "ENTRY=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\Ozvia Cloud.cmd"
> "%ENTRY%" echo @echo off
>>"%ENTRY%" echo start "Ozvia Cloud" /min "%~dp0start.bat"
>>"%ENTRY%" echo start "Ozvia Cloud address" /min "%~dp0share.bat"
rem Only while plugged in. The screen can still turn off.
powercfg /change standby-timeout-ac 0
powercfg /change hibernate-timeout-ac 0
powercfg /setacvalueindex scheme_current sub_buttons lidaction 0
powercfg /setactive scheme_current
echo.
if exist "%ENTRY%" (echo Done. Ozvia Cloud now starts when you sign in to Windows.) else (echo Could not add it to Windows startup.)
echo This PC no longer goes to sleep while it is plugged in, also with the lid closed.
echo Run always-off.bat to undo this.
pause
