@echo off
chcp 65001 >nul
rem Pleos Connect 에뮬레이터를 Android Studio 밖 독립 창으로 켠다(창 크기 조절·최대화 가능). Cold boot(차 신호 VHAL 필요).
set EMU=%LOCALAPPDATA%\Android\Sdk\emulator\emulator.exe
if not exist "%EMU%" (
  echo 에뮬레이터 프로그램을 못 찾았습니다: %EMU%
  pause
  exit /b 1
)
set AVD=
for /f "delims=" %%a in ('"%EMU%" -list-avds ^| findstr /i "pleos"') do if not defined AVD set AVD=%%a
if not defined AVD for /f "delims=" %%a in ('"%EMU%" -list-avds') do if not defined AVD set AVD=%%a
if not defined AVD (
  echo 만들어 둔 가상 기기(AVD)가 없습니다. Android Studio Device Manager 에서 먼저 만드세요.
  pause
  exit /b 1
)
echo 켜는 기기: %AVD%
echo Android Studio 안에서 이미 켜져 있으면 먼저 끄세요(Device Manager 의 정지 버튼).
echo 처음 켜질 때까지 몇 분 걸립니다. 차 화면이 뜨면 demo-start.bat 을 실행하세요.
start "" "%EMU%" -avd "%AVD%" -no-snapshot-load
