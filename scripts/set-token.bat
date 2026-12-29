@echo off
setlocal
cd /d "%~dp0.."
if not exist pom.xml echo Extract the whole zip first, then run this from the project folder. & goto :end
set "TOKEN="
set /p "TOKEN=Right-click to paste your bot token, then press Enter: "
if not defined TOKEN echo Nothing entered, .env not changed. & goto :end
set "SRC=.env"
if not exist .env set "SRC=.env.example"
findstr /v /b /c:"DISCORD_TOKEN=" "%SRC%" > .env.tmp
>>.env.tmp echo(
>>.env.tmp echo(DISCORD_TOKEN=%TOKEN%
move /y .env.tmp .env >nul && echo Token saved to .env
:end
pause
