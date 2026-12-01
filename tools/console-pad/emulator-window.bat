@echo off
chcp 65001 >nul
rem SSOK demo step 1: start the Pleos Connect emulator as a standalone window (resizable, cold boot).
rem ASCII only + no ( ) blocks on purpose: avoids cmd UTF-8 / goto offset bugs.
set SDK=%LOCALAPPDATA%\Android\Sdk
set ADB=%SDK%\platform-tools\adb.exe
if not exist "%SDK%\emulator\emulator.exe" goto noemu

rem 1) stop any running emulator, including the one inside Android Studio
"%ADB%" devices 2>nul | findstr /b "emulator-" >nul
if errorlevel 1 goto pick
echo Stopping the running emulator...
"%ADB%" emu kill >nul 2>&1
set /a N=0
:waitoff
timeout /t 2 >nul
set /a N+=1
"%ADB%" devices 2>nul | findstr /b "emulator-" >nul
if errorlevel 1 goto stopped
if %N% lss 15 goto waitoff
echo [FAIL] Emulator did not stop. Close Android Studio completely, then run this file again.
pause
exit /b 1
:stopped
timeout /t 3 >nul

rem 2) pick the AVD: name containing "pleos", else the first one
:pick
pushd "%SDK%\emulator"
set AVD=
for /f "delims=" %%a in ('emulator -list-avds ^| findstr /i "pleos"') do if not defined AVD set "AVD=%%a"
if not defined AVD for /f "delims=" %%a in ('emulator -list-avds ^| findstr /v /c:"|"') do if not defined AVD set "AVD=%%a"
if not defined AVD goto noavd

rem 3) cold boot in its own window
echo AVD: %AVD%
start "" emulator.exe -avd "%AVD%" -no-snapshot-load
popd
type "%~dp0steps-1.txt"
timeout /t 20
exit /b 0

:noemu
echo [FAIL] emulator.exe not found: %SDK%\emulator
pause
exit /b 1
:noavd
popd
echo [FAIL] No AVD. Create the Pleos Connect AVD in Android Studio Device Manager first.
pause
exit /b 1
