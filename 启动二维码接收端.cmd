@echo off
rem Double-click launcher for Windows. Received files and logs go to the system Downloads folder.
setlocal EnableExtensions
chcp 65001 >nul 2>&1
cd /d "%~dp0"
title QR Receiver

rem Release layout: jar next to this script. Source checkout: jar under target\, built on demand.
set "JAR=target\qrcode-receiver.jar"
if exist "%~dp0qrcode-receiver.jar" set "JAR=%~dp0qrcode-receiver.jar"

call :find_java
if not defined JAVA_BIN (
  echo.
  echo Java 17 or newer was not found.
  echo Install a JDK from https://adoptium.net/ , set JAVA_HOME, then run this file again.
  pause
  exit /b 1
)
call :check_java_version
if not defined JAVA_OK (
  echo.
  echo %JAVA_BIN% is Java %JAVA_VERSION%, but this program needs Java 17 or newer.
  echo Install a newer JDK and set JAVA_HOME, then run this file again.
  pause
  exit /b 1
)

if not exist "%JAR%" (
  if not exist "%~dp0mvnw.cmd" (
    echo.
    echo qrcode-receiver.jar was not found next to this script.
    echo Please extract the whole release archive before running it.
    pause
    exit /b 1
  )
  echo [1/2] First run: building the jar with Java %JAVA_VERSION%, this may take a minute...
  for %%J in ("%JAVA_BIN%") do set "JAVA_HOME=%%~dpJ.."
  call "%~dp0mvnw.cmd" -q -DskipTests package
  if errorlevel 1 (
    echo.
    echo Build failed. Run "mvnw.cmd package" in this folder to see the full log.
    pause
    exit /b 1
  )
)

echo [2/2] Starting QR Receiver with Java %JAVA_VERSION%
echo       %JAVA_BIN%
echo.
"%JAVA_BIN%" -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8 -jar "%JAR%" %*
set "EXITCODE=%ERRORLEVEL%"
if not "%EXITCODE%"=="0" (
  echo.
  echo The receiver exited with code %EXITCODE%. See qr-receiver.log in your Downloads folder for details.
  rem 双击启动时停一下让用户看到报错；带命令行参数时（如 --once）直接返回。
  if "%~1"=="" pause
)
exit /b %EXITCODE%

rem ---------------------------------------------------------------- helpers
:find_java
set "JAVA_BIN="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
if defined JAVA_BIN exit /b
for %%I in (java.exe) do set "JAVA_BIN=%%~$PATH:I"
if defined JAVA_BIN exit /b
call :scan_jdks "%ProgramFiles%\Eclipse Adoptium"
call :scan_jdks "%ProgramFiles%\Java"
call :scan_jdks "%ProgramFiles%\Microsoft"
call :scan_jdks "%ProgramFiles%\Zulu"
call :scan_jdks "%ProgramFiles%\BellSoft"
call :scan_jdks "%ProgramFiles%\Amazon Corretto"
call :scan_jdks "%ProgramFiles(x86)%\Java"
call :scan_jdks "%LOCALAPPDATA%\Programs\Eclipse Adoptium"
call :scan_jdks "%USERPROFILE%\.jdks"
exit /b

:scan_jdks
if defined JAVA_BIN exit /b
if not exist "%~1" exit /b
rem Reverse name order so newer folders such as jdk-21 win over jdk-17.
for /f "delims=" %%J in ('dir /b /ad /o-n "%~1"') do (
  if not defined JAVA_BIN if exist "%~1\%%J\bin\java.exe" set "JAVA_BIN=%~1\%%J\bin\java.exe"
)
exit /b

:check_java_version
set "JAVA_OK="
set "JAVA_VERSION="
set "JAVA_MAJOR="
set "JAVA_REPORT=%TEMP%\qr-receiver-java-version.txt"
"%JAVA_BIN%" -version >"%JAVA_REPORT%" 2>&1
for /f "tokens=3" %%V in ('findstr /i "version" "%JAVA_REPORT%"') do set "JAVA_VERSION=%%~V"
del "%JAVA_REPORT%" >nul 2>&1
if not defined JAVA_VERSION exit /b
for /f "tokens=1 delims=." %%M in ("%JAVA_VERSION%") do set "JAVA_MAJOR=%%M"
if "%JAVA_MAJOR%"=="1" for /f "tokens=2 delims=." %%M in ("%JAVA_VERSION%") do set "JAVA_MAJOR=%%M"
if not defined JAVA_MAJOR exit /b
echo %JAVA_MAJOR%| findstr /r "^[0-9][0-9]*$" >nul || exit /b
if %JAVA_MAJOR% GEQ 17 set "JAVA_OK=1"
exit /b
