@echo off
setlocal
set GRADLE_VERSION=9.5.1
set DIST_DIR=%~dp0.gradle-bootstrap\gradle-%GRADLE_VERSION%
set ZIP_FILE=%~dp0.gradle-bootstrap\gradle-%GRADLE_VERSION%-bin.zip

if not exist "%DIST_DIR%\bin\gradle.bat" (
  echo Downloading Gradle %GRADLE_VERSION% for the first build...
  if not exist "%~dp0.gradle-bootstrap" mkdir "%~dp0.gradle-bootstrap"
  powershell -NoProfile -ExecutionPolicy Bypass -Command ^
    "$ErrorActionPreference='Stop'; Invoke-WebRequest 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile '%ZIP_FILE%'; Expand-Archive -LiteralPath '%ZIP_FILE%' -DestinationPath '%~dp0.gradle-bootstrap' -Force"
  if errorlevel 1 (
    echo Could not download Gradle. Check your internet connection.
    exit /b 1
  )
)

call "%DIST_DIR%\bin\gradle.bat" %*
exit /b %errorlevel%
