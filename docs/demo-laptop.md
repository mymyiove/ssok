# 쏙 본선 시연 준비 — 데스크톱(에뮬레이터) + 노트북(원격 화면) 설치와 리허설

이 문서는 시연용 PC(데스크톱)에서 도는 Claude 세션이 처음부터 끝까지 따라 하도록 쓴 것이다. 단계마다 확인하고, 막히면 멈추고 PM에게 화면을 보여 준다.

## 0. 본선 시연 방식 (운영사무국 안내, 2026-11-30)
- 발표 5분(운영 PC, 제출 PPT) → **시연 5분(우리 노트북, HDMI)** → 질의응답 5분. 12월 4일(금) 11:10~11:25.
- 운영 측 권장: **제출한 APK를 Pleos Connect 에뮬레이터에서** 시연. 웹 시뮬레이션 라이브 시연은 권장하지 않음.
- 연속 차량 신호는 다음 중 하나로: Virtual Console 로 신호 보내기 / **값을 보내는 command 앱을 따로 만들어 시연** / 보여 줄 수 있는 범위에서.
- 우리 방식: Virtual Console 페이지 위에 띄우는 **command 앱 = SSOK PAD**(`tools/console-pad/`). 키보드로 핸들·브레이크를 연속으로 보내면 쏙 APK 가 Vehicle SDK 로 받는다.

## 0-1. 결정: 대여 노트북에서 직접 돌린다 (PM 2026-12-03, 종전 '데스크톱 + 원격'은 접음)
- 시연 PC: 대여 노트북 i7-14650HX · RTX 5060 Laptop 8GB · RAM 16GB (Pleos 공식 권장 사양). 에뮬레이터·쏙·Chrome(Virtual Console + SSOK PAD 확장)을 이 한 대에서 돌리고 HDMI 로 내보낸다. 원격·인터넷이 필요 없다.
- 2026-12-03 이 노트북에서 확인한 것(PM): 에뮬레이터 부팅, `demo-start.bat` 으로 설치·실행, PAD 로 핸들·브레이크 조작이 끊김 없이 된다.
- 처음 설치할 때 걸린 곳: ① 가상 기기를 만들 때 시스템 이미지를 **API 34 · Pleos Connect** 로 골라야 한다(기본으로 뜨는 API 35 Google APIs 를 고르면 구글 기본 차량 화면이 뜬다) ② 에뮬레이터를 큰 창으로: Settings › Tools › Emulator › "Launch in the Running Devices tool window" 끄기 ③ Android Studio 에서 쏙 폴더를 프로젝트로 열지 않는다(AGP 올리기 알림 · Gradle sync 가 빌드 파일을 바꾼다. 시연은 APK 만 쓴다) ④ 화면이 위아래 둘로 뜨면 에뮬레이터 ⋯ › Displays 에서 Secondary display 지우기.
- 그래픽 카드가 둘(내장 + RTX)이라 에뮬레이터가 RTX 로 도는지 작업 관리자 › 성능 › GPU 로 본다. 내장으로 돌면 Windows 설정 › 시스템 › 디스플레이 › 그래픽에서 `Sdk\emulator\qemu\windows-x86_64\qemu-system-x86_64.exe` 를 '고성능'으로.
- 예비: 같은 화면을 녹화한 영상을 노트북에 넣어 둔다.

## 1. 하드웨어 (노트북만 쓸 때 — 지금은 예비)
- Pleos 공식 문서: **외장 그래픽 카드 필수**. 최소 RTX 3060 Laptop 6GB / RX 6600M 8GB급, 권장 RTX 4060/5060 Laptop 8GB급.
- 현재 노트북: i3-8145U · RAM 16GB · Intel UHD 620(내장) → **공식 최소 사양에 못 미친다.** 설치는 해 보되, 느리면 아래 9번(대안)으로.
- BIOS 가상화(VT-x) 켜짐, Windows 기능 "Windows 하이퍼바이저 플랫폼" 켜짐 확인(작업 관리자 › 성능 › CPU › 가상화: 사용).

## 2. Android Studio
- 최신 Android Studio 설치(https://developer.android.com/studio). 처음 실행 마법사에서 Standard 설치.

## 3. Pleos Connect 에뮬레이터 이미지 (공식 문서 그대로)
출처: https://document.pleos.ai/docs/connect/guide/getting-started/application-development/setup-connect-sdk-emulator
1. Android Studio › **Tools › SDK Manager** › **SDK Update Sites** 탭 › **+**
2. Name: `Pleos Connect System Image` · URL(Windows): `https://nexus-playground.pleos.ai/repository/raw-releases/connect-avd/2.x/crp-sys-img.xml` › OK
3. **SDK Platforms** 탭 › 아래 **Show Package Details** 체크 › **Android API Level 34** 안의 Pleos Connect system image 체크 › OK › 설치 끝나면 Finish, Android Studio 재시작
4. (예전 버전 이미지가 있으면 먼저 지운다)

## 4. AVD 만들기
1. **Tools › Device Manager › Create device**
2. Form Factor **Automotive** › **Pleos Connect v2.1.0** › Next
3. **Advanced Settings**: Startup › Default boot = **Cold** (Quick boot 면 차량 신호(VHAL)가 안 된다), Emulated Performance › RAM **4 GB**, Graphics 는 Hardware(있으면)
4. Device 탭 › System image API **34** › **Pleos Connect v2.1.0 APIs** › Finish

## 5. 쏙 받기
- https://github.com/mymyiove/ssok › Code › **Download ZIP** › 압축 풀기(예: `C:\ssok`). 필요한 것: `apk\*_release.apk`, `tools\console-pad\`

## 6. 매번 시연 준비 (순서)
1. 다른 프로그램을 모두 닫는다(메신저·브라우저 탭 등). Android Studio 는 에뮬레이터를 켠 뒤 **닫아도 된다**(에뮬레이터는 계속 돈다).
2. `tools\console-pad\emulator-window.bat` 더블클릭 → 켜진 에뮬레이터(Android Studio 안 것 포함)를 끄고 Pleos AVD 를 **독립 창**으로 Cold boot(창 최대화 가능)
3. 바로 `tools\console-pad\demo-start.bat` 더블클릭 → 부팅 완료까지 기다림 · APK 설치 · `adb forward tcp:8088 tcp:8088` · 쏙 실행 · pad.js 클립보드 복사 · Chrome 에 `http://127.0.0.1:8088`
4. **SSOK PAD 확장**을 설치해 두었으면 조작판이 저절로 뜬다(처음 한 번: `chrome://extensions` › 개발자 모드 › 압축해제된 확장 프로그램 로드 › `tools\console-pad\extension`). 확장이 없으면 Chrome Virtual Console 화면에서 **F12 › Console › Ctrl+V, Enter**(처음엔 `allow pasting` 입력 요구가 나올 수 있다). 오른쪽 아래 SSOK PAD 가 뜨고 **초록 점 "차 신호 보내는 중"** 이면 연결. 북마크 방식은 새 Virtual Console 에서 동작하지 않는다.
5. 화면 배치: 왼쪽 에뮬레이터, 오른쪽 Chrome(Virtual Console + PAD). **Chrome 을 한 번 클릭**해 두어야 키가 먹는다.

## 7. 동작 확인 체크리스트 (리허설 전에 하나씩)
- [ ] 쏙 상단에 실차 모드(Pleos 신호)로 뜨고 ⚠ 오류 없음
- [ ] → 키를 누르는 동안 PAD 핸들이 돌고, **쏙 화면의 핸들·노란 가이드선이 오른쪽으로** 따라간다(← 는 반대)
- [ ] ↓ 를 누르는 동안 브레이크 밟음 → 쏙이 **바로** 멈추고, 떼면 기어 D/R 에서 **서서히** 빨라진다(1초에 1.4 km/h, 3초쯤 2.2 km/h). 짧게 떼었다 밟으면 몇 cm 씩 움직인다
- [ ] 누른 뒤 화면이 반응하기까지 걸리는 시간(지연)을 눈으로 재서 적는다: 데스크톱 직접 / 노트북 원격 각각
- [ ] 기어 D·R 은 쏙 화면 레버(마우스)로 바뀐다. 깜빡이는 쓰지 않는다
- [ ] 비상등은 쏙 화면 버튼으로(에뮬레이터가 비상등 신호를 앱에 넘기지 않는다)
- [ ] 쏙 **시연 보기**가 입력 없이 끝까지 주차한다(앱 1.3.1 부터 PAD 핸들이 돌아가 있어도 시작된다. 시연 중 핸들을 20° 넘게 돌리면 직접 하기로 넘어간다)
- [ ] 소리: 엔진음 · 거리 경고음 · 후진음 · 돌발 · 충돌이 들리고, 기어 D·R 동안 음악이 작아진다
- [ ] 화면이 끊기는 정도: 쏙을 돌리며 30초 화면 녹화(Win+Alt+R) 해서 PM 에게 보여 준다
- [ ] 화면 부드러움 수치: `adb shell dumpsys gfxinfo app.parkingcoach reset` → 쏙 시연 10초 → `adb shell dumpsys gfxinfo app.parkingcoach` 의 프레임 수·90/99퍼센타일
- [ ] 노트북에서 원격(Parsec / Chrome 원격 데스크톱)으로 붙어 키보드 ← → ↓ 가 PAD 에 먹는지, 끊김·지연 정도(핫스팟으로도 한 번)
- [ ] 노트북을 HDMI 로 외부 모니터에 연결해(복제 모드) 원격 화면 글자가 읽히는지

## 8. 5분 시연 대본 (발표자 말 / 조작)
| 시간 | 말 | 조작 |
|---|---|---|
| 0:00 | "지금 이 화면은 Pleos Connect 에뮬레이터, 차 화면입니다. 오른쪽은 차 신호를 넣는 조작판입니다." | 화면 배치 보여 주기 |
| 0:20 | "핸들을 돌려 보겠습니다." | → 길게: 쏙 핸들·노란선이 따라 움직임 / ← 로 반대 |
| 0:50 | "이 신호는 Vehicle SDK 로 들어갑니다. 실차에선 진짜 핸들입니다." | ↑ 가운데로 |
| 1:00 | "먼저 시연 보기. 차가 공식대로 혼자 들어갑니다." | 쏙 홈 › 중급 8번 › 시연 보기 |
| 2:00 | "이제 직접 해 보겠습니다." | 연습하기 › 비상등(화면 버튼) › D(레버) › Space 로 브레이크 떼기 |
| 2:30 | "뒷바퀴가 선을 지나면 멈추고 R." | ↓ 로 멈춤 › R(레버) › → 로 핸들 끝까지 |
| 3:10 | "사람이 걸어 나오면, 브레이크." | 돌발이 뜨면 ↓ |
| 3:40 | "노란선이 칸 안에 오면 핸들을 풉니다." | ↑ 로 가운데 › Space 로 떼고 들어가기 |
| 4:20 | "다 됐으면 P. 결과에서 내 길과 공식 길을 겹쳐 봅니다." | ↓ › P › 리플레이 |
| 4:50 | 마무리 한 줄 | — |
- 동행인이 키보드를 맡고 발표자가 말하는 것이 가장 자연스럽다.

## 9. 대안 (노트북이 너무 느릴 때)
- 운영 측: "보여 줄 수 있는 범위에서 시연(심사위원이 감안)" 도 허용.
- 준비물: 같은 에뮬레이터 시연을 **사양이 되는 PC 에서 녹화**한 영상(제출 PPT 에도 시연 영상 있음). 현장에서는 노트북 에뮬레이터로 핸들 신호 30초만 라이브로 보여 주고, 나머지는 녹화 영상.

## 10. 끝나면 PM 에게 보고
- 7번 체크리스트 결과(되는 것/안 되는 것), 끊김 정도(녹화 영상), 막힌 단계와 오류 화면.

## 11. 심사에서 보는 것 (공모전 사이트, 2026-12-01 확인)
- 2차 PT 심사 기준은 아직 "추후 안내". 1차 기준(배점 비공개)으로 준비한다.
  - 차량특화성: 모바일 대비 차량 환경만의 가치 · 주행/정차 맥락과 차량 기능의 결합 → 시연 첫 30초 "핸들 신호가 SDK 로 들어간다"
  - 창의성: 독창성 · Pain point 와 해결 방식이 명확한가
  - 기술 활용성: Pleos SDK·API 를 핵심 기능에 적절히 썼나 → Vehicle SDK 조향·브레이크, AAOS 기어 P 감시·주행 제한
  - 사업성: 타깃 · 예상 MAU · Retention · 확대 계획
- "2차 PT 심사에서 제출·시연한 결과물을 기준으로 수상작 선정과 순위가 확정" · 최종 10팀은 전시용 최종 APK 제출(2027.02 행사).
