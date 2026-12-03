@echo off
rem SSOK web3d test build: installs apk\ssok-web3d-test.apk on the running emulator and starts it.
rem The main app (app.parkingcoach) is not touched. This one is app.parkingcoach.web3d.
setlocal
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
if not exist "%ADB%" set ADB=adb
set APK=%~dp0..\..\apk\ssok-web3d-test.apk
if not exist "%APK%" goto noapk
copy /y "%APK%" "%TEMP%\ssok-web3d-test.apk" >nul
"%ADB%" install -r "%TEMP%\ssok-web3d-test.apk"
if errorlevel 1 goto fail
"%ADB%" forward tcp:8088 tcp:8088
"%ADB%" shell am start -n app.parkingcoach.web3d/app.parkingcoach.WebActivity
echo.
echo OK. Look at the top-left green text on the emulator screen: "3D on ... ms" or "3D off: ...".
echo Log: "%ADB%" logcat -s SSOK-WEB
goto end
:noapk
echo APK not found: %APK%
goto end
:fail
echo Install failed. Is the emulator running? Check: "%ADB%" devices
:end
pause
