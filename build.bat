@echo off
setlocal
cd /d "%~dp0"

if not exist local.properties (
  if defined ANDROID_HOME echo sdk.dir=%ANDROID_HOME:\=/%> local.properties
)

call gradlew.bat --no-daemon :app:testDebugUnitTest --stacktrace
if errorlevel 1 exit /b 1

call gradlew.bat --no-daemon :app:assembleDebug --stacktrace
if errorlevel 1 exit /b 1

if exist "app\build\outputs\apk\debug\app-debug.apk" (
  echo Build OK: app\build\outputs\apk\debug\app-debug.apk
) else (
  echo Build finished but the debug APK is missing.
  exit /b 1
)
