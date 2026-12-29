@echo off
chcp 65001 >nul
cd /d "%~dp0"
rem Restore the launcher if an antivirus quarantined the .ps1 after install
if not exist "%~dp0PhonePro.ps1" if exist "%~dp0PhonePro-Launcher.dat" copy /y "%~dp0PhonePro-Launcher.dat" "%~dp0PhonePro.ps1" >nul
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0PhonePro.ps1" %*
