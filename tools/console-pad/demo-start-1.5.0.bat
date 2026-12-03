@echo off
chcp 65001 >nul
rem SSOK demo step 2: wait for boot, install the submitted APK, forward 8088, start SSOK,
rem copy SSOK PAD (pad.js) to the clipboard, open the Virtual Console in Chrome.
rem ASCII only + no ( ) blocks on purpose: avoids cmd UTF-8 / goto offset bugs.
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
if not exist "%ADB%" set ADB=adb
set HERE=%~dp0
set APK=
set "APK=%HERE%..\..\apk\ssok-1.5.0-newlayout.apk"
if not exist "%APK%" set APK=

type "%HERE%..\..\VERSION.txt"
echo.
if not defined APK goto noapk

echo [1/6] Waiting for the emulator to finish booting...
"%ADB%" wait-for-device
:waitboot
"%ADB%" shell getprop sys.boot_completed 2>nul | findstr "1" >nul
if not errorlevel 1 goto bootdone
timeout /t 3 >nul
goto waitboot
:bootdone
echo       booted.

echo [2/6] Installing SSOK APK
copy /y "%APK%" "%TEMP%\ssok-release.apk" >nul
set "APK=%TEMP%\ssok-release.apk"
"%ADB%" install -r "%APK%"
if not errorlevel 1 goto installed
echo       Different signature - removing the old SSOK and installing again
"%ADB%" uninstall app.parkingcoach
"%ADB%" install "%APK%"
if errorlevel 1 goto failapk
:installed
"%ADB%" shell dumpsys package app.parkingcoach | findstr /c:"versionName"

echo [3/6] Virtual Console port 8088
"%ADB%" forward tcp:8088 tcp:8088

echo [4/6] Starting SSOK
"%ADB%" shell am start -n app.parkingcoach/.MainActivity

echo [5/6] Copying SSOK PAD to the clipboard
powershell -NoProfile -Command "Get-Content -Raw -Encoding UTF8 -LiteralPath '%HERE%pad.js' | Set-Clipboard"

echo [6/6] Opening the Virtual Console in Chrome
start chrome http://127.0.0.1:8088
echo.
type "%HERE%steps-2.txt"
pause
exit /b 0

:noapk
echo [FAIL] No ssok-1.5.0-newlayout.apk in the apk folder. Do Git Pull again.
pause
exit /b 1
:failapk
echo [FAIL] SSOK install failed. Send a screenshot of this window.
pause
exit /b 1
