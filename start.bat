@echo off
setlocal
cd /d "%~dp0"
call env.bat
set "PYTHON=%~dp0.venv\Scripts\python.exe"
if not exist target\musicbot.jar echo Run setup.bat first. & pause & exit /b 1
java --enable-native-access=ALL-UNNAMED -jar target\musicbot.jar
pause
