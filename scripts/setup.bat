@echo off
setlocal
cd /d "%~dp0.."
if not exist tools mkdir tools
if "%~1"=="fetch" goto :fetchonly

echo [1/6] Checking Python 3.10+
set "PY=python"
python -c "import sys; sys.exit(sys.version_info < (3,10))" >nul 2>&1 && goto :java
set "PY=py -3"
py -3 -c "import sys; sys.exit(sys.version_info < (3,10))" >nul 2>&1 && goto :java
echo Python 3.10 or newer was not found on PATH.
goto :fail

:java
echo [2/6] Checking Java 25+
call scripts\env.bat
if %JV% GEQ 25 goto :maven
echo Java 25 not found. Downloading a portable copy (your installed Java is not changed)
call :fetch "https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jdk/hotspot/normal/eclipse" jdk || goto :fail

:maven
echo [3/6] Maven, ffmpeg, Deno
call scripts\env.bat
where mvn >nul 2>&1 || call :fetch "https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip" maven || goto :fail
where ffmpeg >nul 2>&1 && where ffprobe >nul 2>&1 || call :fetch "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip" ffmpeg || goto :fail
where deno >nul 2>&1 || call :fetch "https://github.com/denoland/deno/releases/latest/download/deno-x86_64-pc-windows-msvc.zip" deno || goto :fail
call scripts\env.bat

echo [4/6] Visual C++ runtime
if exist "%SystemRoot%\System32\msvcp140.dll" if exist "%SystemRoot%\System32\vcruntime140_1.dll" goto :python
echo Installing it. This step needs "Run as administrator".
powershell -NoProfile -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest 'https://aka.ms/vs/17/release/vc_redist.x64.exe' -OutFile 'tools\vc_redist.exe' -UseBasicParsing" || goto :fail
tools\vc_redist.exe /install /quiet /norestart
if errorlevel 1 if not errorlevel 3010 goto :fail
if errorlevel 3011 goto :fail

:python
echo [5/6] Python packages
if not exist ".venv\Scripts\python.exe" %PY% -m venv .venv || goto :fail
".venv\Scripts\python.exe" -m pip install --upgrade pip || goto :fail
".venv\Scripts\python.exe" -m pip install --upgrade -r python\requirements.txt || goto :fail

echo [6/6] Building the bot
call mvn -B clean package || goto :fail
if not exist .env copy .env.example .env >nul

echo.
call scripts\shortcuts.bat nopause
echo Setup finished. Run "Set Token", then "Start Bot".
pause
exit /b 0

:fail
echo.
echo Setup FAILED. Read the error above.
pause
exit /b 1

:fetchonly
call :fetch "%~2" %3
exit /b %errorlevel%

rem %1 = download URL, %2 = folder name inside tools
:fetch
set "URL=%~1"
set "DEST=%CD%\tools\%~2"
powershell -NoProfile -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; $zip=$env:DEST+'.zip'; $tmp=$env:DEST+'_tmp'; Invoke-WebRequest $env:URL -OutFile $zip -UseBasicParsing; if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }; Expand-Archive $zip $tmp -Force; $items=@(Get-ChildItem $tmp); $src=$tmp; if ($items.Count -eq 1 -and $items[0].PSIsContainer) { $src=$items[0].FullName }; if (Test-Path $env:DEST) { Remove-Item $env:DEST -Recurse -Force }; Move-Item $src $env:DEST; if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }; Remove-Item $zip"
exit /b %errorlevel%
