# 쏙 SSOK

세워 둔 내 차 안에서, 내 차 핸들로 하는 주차 연습 앱.
2026 현대자동차그룹 차량용 앱 개발 공모전 출품작 · Pleos Connect(Android Automotive OS)

- 소개 페이지: https://ssok-parking.pages.dev
- 브라우저로 해 보기(앱과 같은 수식): https://ssok-parking.pages.dev/preview
- 숏폼: https://youtube.com/shorts/JU3MM_fx0pE

## 무엇을 하나
핸들 각도 · 브레이크 · 비상등 · 기어(P) · 깜빡이를 읽어, 내 차 치수로 그린 가상 차를 주차 칸에 넣어 봅니다(기어 D·R 은 화면 레버로). 후방카메라·어라운드뷰·사이드미러 화면을 읽는 법을 익히는 것이 목적이고, 주차 순서는 이름 그대로 **S Signal · S Stop · O Orbit · K Keep** 입니다. 차를 제어하지 않고 읽기만 합니다.

## 실행
```
adb install -r apk/정호준_쏙_release.apk
adb shell am start -n app.parkingcoach/.MainActivity
```
소스에서 빌드: `gradle :app:assembleRelease` (JDK 17 · Android SDK 34)

## 테스트 환경
| 항목 | 값 |
|---|---|
| 플랫폼 | Pleos Connect (AAOS), minSdk 28 · targetSdk 34, 가로 화면 |
| 확인한 기기 | Pleos Connect 에뮬레이터 2.1.0 (API 34 Automotive), 화면 2560×1440 · 앱 창 1682×1210 px · 160 dpi |
| SDK | `ai.pleos.playground:Vehicle:2.3.2` + AAOS `GEAR_SELECTION`·`HAZARD_LIGHTS_STATE` |
| 권한 | `pleos.car.permission.CAR_DRIVE` · `CAR_LIGHTS`, `android.car.permission.CAR_POWERTRAIN` · `CAR_EXTERIOR_LIGHTS` (사전 승인 권한) |
| 차량 신호 넣기 | `adb forward tcp:8088 tcp:8088` → Virtual Console http://127.0.0.1:8088 |
| 브레이크 | 차가 주는 값은 밟음/뗌 둘뿐(Vehicle SDK `BrakePedalStatus`). 밟으면 바로 서고, 떼면 크리핑 속도(2.2 km/h)까지 서서히 오른다(1초에 1.4 km/h). 짧게 떼었다 밟아 조금씩 움직인다 |
| 차량 서비스가 없을 때 | 화면 조작 모드(핸들 끌기 · D/N/R 버튼 · 브레이크 슬라이더: 누른 깊이 = 강도) |
| 네트워크·계정 | 없음. 기록은 기기 안에만 |

```
gradle :app:testDebugUnitTest   # 단위 · 실행(Robolectric) · 화면 스냅샷 테스트
node tests/sim.test.mjs         # 15 스테이지 × 3 차종 시연 완주
```

## APK
`apk/정호준_쏙_release.apk` (release 빌드 · 정식 키 서명, versionName 1.6.0 · 2026-12-26, 패키지 `app.parkingcoach`). 공모전 접수본은 1.0.0(2026-11-03, git 기록). 그 뒤 바뀐 것: 실차 브레이크를 떼면 서서히 출발(1.1.0) · 경고음을 크게, 주차 중 음악 줄임(1.2) · 효과음·엔진음을 실제 녹음으로(1.3) · 코치 음성을 녹음 목소리로(1.4.0). 1.6.0: 3D 주차장 · 새 화면 · 플레오스 글꼴 · 카메라 화면을 끌어 옆 보기. 1.5.0 이하가 깔린 기기는 서명이 달라 지우고 설치한다(앱 기록도 지워진다).

## 구조
```
app/      Kotlin 앱 (vehicle 차량 신호 · sim 차 모델·스테이지 · game 규칙·코치 · render 화면)
site/     소개 페이지와 브라우저 시안(preview/sim.js · view.js = 앱과 같은 수식)
tests/    시뮬레이션·글자 수 검사
docs/     기획서 원본·제출물, 개발 노트(docs/dev-notes.md)
```

## 오픈소스 · 글꼴 · 소리
| 구성 요소 | 쓰는 곳 | 라이선스 |
|---|---|---|
| Pleos Connect Vehicle SDK 2.3.2 | 앱 | Pleos Playground 이용 조건 |
| AndroidX core-ktx · appcompat, Kotlin 표준 라이브러리 | 앱 | Apache License 2.0 |
| JUnit 4 · Robolectric · Paparazzi | 테스트만 | EPL 1.0 · MIT · Apache 2.0 |
| Playwright | 시안 검사(개발용) | Apache 2.0 |
| Asta Sans(42dot, 플레오스 시스템 글꼴) · Pretendard | 앱 · 웹앱 글꼴(Pretendard 는 웹 예비) | SIL Open Font License 1.1 |
| 연주곡 3곡(`app/src/main/assets/music`) | 앱 음악 | 팀이 직접 만든 곡 |
| 코치 음성 108문장(`app/src/main/assets/voice` · `site/preview/voice`) | 앱·웹 시안 안내 음성 | 팀이 ElevenLabs 로 만든 음성(유료 요금제) |

| 3D 장면(`site/preview/view3d.js` · `vendor/` · `3d/`) | 웹 시안 카메라·미러의 주차장·차 | three.js r170 (MIT) · 차 모델 CC BY 4.0: "2015 Hyundai Tucson" razor24 · "Kia Sportage (SL 2011-2014)" farhad.Guli (Sketchfab, 재질별로 합치고 색을 바꿔 씀) · 조명 환경 Poly Haven parking_garage (CC0) |
| 의자 · 핸들 · 룸미러 사진(`site/preview/prep`), 위에서 본 차(`site/drive3d/cars`) | 웹 시안 준비 화면 · 주차 화면 | 자동차 외관 사진을 바탕으로 만든 3D 그림과 AI 생성 이미지. 출처는 `site/drive3d/cars/CREDITS.txt` |
| 효과음 9개(`app/src/main/assets/sfx` · `site/preview/sfx`) | 앱·웹 시안 경고음·조작음·엔진음 | Creative Commons 0 (freesound.org 녹음을 잘라 크기를 맞춤 — 아래) |

효과음 원본(모두 CC0, freesound.org): 엔진 공회전 Nox_Sound #522223 · 후방 센서 경고음 LewisEmmott5 #732156 · 후진 경고음 martian #523672 · 돌발 경보(안전벨트 차임) SpliceSound #218315 · 충돌 qubodup #332058 · 기어 RutgerMuller #50900 · P 버튼 Dr. Macak #484421 · 핸들 끝 Caitlin_100 #384404 · 비상등 틱톡 MWsfx #574249. 만드는 법 `tools/sfx/build_sfx.py`. 완료 차임만 코드로 합성합니다. 앱 화면 글꼴은 차량 시스템 글꼴을 씁니다.

## 안전
기어 P 에서만 동작하고, 주행 제한 신호가 오면 화면과 소리를 바로 멈춥니다. 한 세션 5분, 핸들을 끝까지 돌린 채 버티는 코스는 없습니다.
