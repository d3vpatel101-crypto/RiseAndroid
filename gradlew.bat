@echo off
setlocal
set "GRADLE_VERSION=8.11.1"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=%USERPROFILE%\.gradle"
set "GRADLE_HOME_DIR=%GRADLE_USER_HOME%\rise-bootstrap\gradle-%GRADLE_VERSION%"
set "GRADLE_BIN=%GRADLE_HOME_DIR%\bin\gradle.bat"
if not exist "%GRADLE_BIN%" (
  if not exist "%GRADLE_USER_HOME%\rise-bootstrap" mkdir "%GRADLE_USER_HOME%\rise-bootstrap"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile \"%TEMP%\gradle-%GRADLE_VERSION%.zip\"; Expand-Archive -Force \"%TEMP%\gradle-%GRADLE_VERSION%.zip\" '%GRADLE_USER_HOME%\rise-bootstrap'; Remove-Item \"%TEMP%\gradle-%GRADLE_VERSION%.zip\""
  if errorlevel 1 exit /b 1
)
call "%GRADLE_BIN%" -p "%~dp0" %*
exit /b %ERRORLEVEL%
