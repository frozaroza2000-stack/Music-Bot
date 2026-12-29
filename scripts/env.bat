@echo off
rem Puts the portable tools in .\tools on PATH for this window only, and picks a JDK 25+.
set "TOOLS=%~dp0..\tools"
if exist "%TOOLS%\maven\bin\mvn.cmd" set "PATH=%TOOLS%\maven\bin;%PATH%"
if exist "%TOOLS%\ffmpeg\bin\ffmpeg.exe" set "PATH=%TOOLS%\ffmpeg\bin;%PATH%"
if exist "%TOOLS%\deno\deno.exe" set "PATH=%TOOLS%\deno;%PATH%"
if exist "%TOOLS%\jdk\bin\javac.exe" set "PATH=%TOOLS%\jdk\bin;%PATH%"
set "JV=0"
if not exist "%TOOLS%\jdk\bin\javac.exe" goto :detect
set "JAVA_HOME=%TOOLS%\jdk"
set "JV=25"
goto :eof
:detect
for /f "tokens=2 delims=.- " %%v in ('javac -version 2^>^&1 ^| findstr /b "javac"') do set "JV=%%v"
if %JV% LSS 25 goto :eof
rem Maven follows JAVA_HOME, so point it at the same Java.
for /f "tokens=1,* delims==" %%a in ('java -XshowSettings:properties -version 2^>^&1 ^| findstr /c:"java.home ="') do set "JAVA_HOME=%%b"
set "JAVA_HOME=%JAVA_HOME:~1%"
