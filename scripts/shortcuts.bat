@echo off
setlocal
cd /d "%~dp0.."
powershell -NoProfile -Command "$ErrorActionPreference='Stop'; $root=(Get-Location).Path; $w=New-Object -ComObject WScript.Shell; function New-Link($path,$script) { $l=$w.CreateShortcut($path); $l.TargetPath=Join-Path $root ('scripts\'+$script); $l.WorkingDirectory=$root; $l.Save() }; New-Link (Join-Path $root 'Start Bot.lnk') 'start.bat'; New-Link (Join-Path $root 'Set Token.lnk') 'set-token.bat'; New-Link (Join-Path $root 'Setup.lnk') 'setup.bat'; New-Link (Join-Path $root 'Update.lnk') 'update.bat'; New-Link (Join-Path ([Environment]::GetFolderPath('Desktop')) 'Discord Music Bot.lnk') 'start.bat'; Write-Host 'Shortcuts created.'"
if not "%~1"=="nopause" pause
