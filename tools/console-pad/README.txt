쏙 조작판(SSOK PAD) — 본선 시연용 command 앱
Pleos Virtual Console 페이지 안에 띄워 핸들·브레이크·비상등을 키보드·마우스·게임패드로 연속 조작한다.
보내는 신호는 Virtual Console 과 같은 HTTP 명령이라, 쏙 APK 는 진짜 차 신호처럼 Vehicle SDK 로 받는다.

준비(윈도우, 이 순서대로 더블클릭)
1) emulator-window.bat  — 켜져 있는 에뮬레이터(Android Studio 안 것 포함)를 끄고, Pleos 에뮬레이터를 독립 창으로 Cold boot. 창 최대화 가능
2) demo-start.bat       — 부팅 끝날 때까지 기다림 → 제출 APK 설치 → adb forward 8088 → 쏙 실행 → pad.js 를 클립보드에 복사 → Chrome 에 Virtual Console
3) SSOK PAD 확장(아래 "처음 한 번")을 설치해 두었으면 Virtual Console 을 여는 순간 조작판이 저절로 뜬다
   확장이 없으면: F12 › Console › 입력 줄에 Ctrl+V, Enter (처음엔 allow pasting 입력 요구가 나올 수 있다)
4) 오른쪽 아래에 SSOK PAD 가 뜨고 '차 신호 보내는 중'(초록 점)이면 연결됨
북마크(pad-bookmarklet.txt)는 새 Virtual Console 에서 동작하지 않는다(2026-12-01 노트북 확인).

처음 한 번(PC 마다): Chrome 확장 설치
1) Chrome 주소창에 chrome://extensions
2) 오른쪽 위 "개발자 모드" 켜기
3) "압축해제된 확장 프로그램을 로드합니다" › 이 폴더의 extension 폴더 선택 → 목록에 SSOK PAD 가 보이면 끝
   이 폴더를 옮기거나 지우면 확장도 사라진다. 조작판을 새 버전으로 받으면 그 화면에서 새로 고침(↻) 한 번.
   확장은 http://127.0.0.1:8088 에서만 동작한다(다른 사이트는 건드리지 않는다).

조작(Virtual Console 탭에 포커스가 있어야 키가 먹는다 — 에뮬레이터 창과 나란히 띄워 둔다)
← → 또는 A D  핸들(누르는 동안 초당 420°, Shift 900°)   ↑ 또는 0  가운데로
마우스로 핸들 그림 끌기도 된다
↓  누르는 동안 브레이크(떼면 원래대로) — 짧게 떼었다 밟으면 조금씩 움직인다   Space  브레이크 밟기/떼기 고정(처음엔 밟은 상태)   H  비상등   M  조작판 접기
브레이크 강도는 없다: 실차 Vehicle SDK 가 밟음/뗌만 준다. 앱 1.1.0 은 밟으면 바로 정지, 떼면 크리핑(2.2 km/h)까지 서서히(0.3초 0.6 · 1초 1.4 · 2초 1.9 km/h)
게임패드(있으면): 왼쪽 스틱 = 핸들, 왼쪽/오른쪽 트리거 = 브레이크

주의
- 방향: Virtual Console 핸들 +값 = 앱 화면 오른쪽(2026-11-03 에뮬레이터 실측, 앱이 STEER_SIGN 으로 맞춤).
- 기어 D·R 은 앱 화면 레버로(깜빡이는 쓰지 않는다). 실제 기어는 P 그대로.
- 비상등 신호는 에뮬레이터 2.1.0 이 앱에 넘기지 않으므로 앱 화면 비상등 버튼으로 켠다.

