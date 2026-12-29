@echo off
setlocal
cd /d "%~dp0.."
call scripts\env.bat
set "PYTHON=%CD%\.venv\Scripts\python.exe"
if not exist target\musicbot.jar echo Run Setup first. & pause & exit /b 1
java --enable-native-access=ALL-UNNAMED -jar target\musicbot.jar
pause
