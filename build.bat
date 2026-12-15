@echo off
setlocal
cd /d "%~dp0"

echo ==========================================
echo Passive Mob Spawn - Fabric 26.2 build
echo ==========================================

where java >nul 2>nul
if errorlevel 1 (
  echo ERROR: Java 25 was not found. Install JDK 25 and set JAVA_HOME.
  pause
  exit /b 1
)

for /f "tokens=3" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do set JAVA_VER=%%v
echo Detected Java: %JAVA_VER%
echo This project requires JDK 25.

if "%JAVA_HOME%"=="" (
  echo ERROR: JAVA_HOME is not set. Set JAVA_HOME to your JDK 25 folder.
  pause
  exit /b 1
)

if not exist "%JAVA_HOME%\bin\javac.exe" (
  echo ERROR: JAVA_HOME does not point to a JDK. javac.exe was not found.
  pause
  exit /b 1
)

call "%~dp0gradlew.bat" build
if errorlevel 1 (
  echo.
  echo BUILD FAILED. Copy the complete error text and send it to ChatGPT.
  pause
  exit /b 1
)

echo.
echo BUILD SUCCESSFUL.
echo JAR: build\libs\passivemobspawn-fabric-1.0.0.jar
pause
