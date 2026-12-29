@echo off
setlocal
cd /d "%~dp0.."
rem Pull first, then restart this file so the new version of it is the one that runs.
if not "%~1"=="deps" git pull --ff-only && "%CD%\scripts\update.bat" deps
if not "%~1"=="deps" echo git pull failed. & goto :fail

call scripts\env.bat
if not exist ".venv\Scripts\python.exe" echo Run Setup first. & goto :fail
echo Updating Python packages
".venv\Scripts\python.exe" -m pip install --upgrade pip || goto :fail
".venv\Scripts\python.exe" -m pip install --upgrade -r python\requirements.txt || goto :fail

echo Updating portable tools (Java is left alone)
if exist tools\deno\deno.exe tools\deno\deno.exe upgrade || echo Deno update skipped.
if exist tools\ffmpeg\bin\ffmpeg.exe call scripts\setup.bat fetch "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip" ffmpeg || echo ffmpeg update skipped.

echo Building
if not exist tools mkdir tools
if exist target\musicbot.jar copy /y target\musicbot.jar tools\musicbot.bak >nul
call mvn -B clean package && goto :done
if not exist target mkdir target
if exist tools\musicbot.bak copy /y tools\musicbot.bak target\musicbot.jar >nul
echo Build failed, the previous bot was restored.
goto :fail

:done
echo Update finished.
if not defined NOPAUSE pause
exit /b 0

:fail
if not defined NOPAUSE pause
exit /b 1
