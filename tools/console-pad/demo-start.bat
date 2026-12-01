@echo off
chcp 65001 >nul
rem SSOK demo prep: run AFTER the Pleos Connect emulator is up (Android Studio > Device Manager > play).
rem 1) install the APK  2) forward Virtual Console port  3) start SSOK  4) open Virtual Console in Chrome
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
if not exist "%ADB%" set ADB=adb
set HERE=%~dp0
for %%f in ("%HERE%..\..\apk\*_release.apk") do set APK=%%~ff

type "%HERE%..\..\VERSION.txt"
echo.
echo [1/4] 에뮬레이터 확인
"%ADB%" devices
echo [2/4] 쏙 APK 설치
"%ADB%" install -r "%APK%"
if errorlevel 1 (
  echo 덮어 설치가 안 돼 예전 쏙을 지우고 다시 설치합니다(다른 서명으로 깔린 경우)
  "%ADB%" uninstall app.parkingcoach
  "%ADB%" install "%APK%"
)
echo [3/4] Virtual Console 연결(8088)
"%ADB%" forward tcp:8088 tcp:8088
echo [4/4] 쏙 실행 + Virtual Console 열기
"%ADB%" shell am start -n app.parkingcoach/.MainActivity
start chrome http://127.0.0.1:8088
echo.
echo 이제 Chrome 의 Virtual Console 탭에서 'SSOK PAD' 북마크를 누르세요.
echo 키보드: ← → 핸들, ↓ 누르는 동안 브레이크, Space 브레이크 고정, ↑ 가운데, H 비상등
echo (키가 먹으려면 Chrome 창을 한 번 클릭해 두세요)
pause
