쏙 코치 음성 녹음 목록
lines.tsv = 앱이 소리 내어 읽는 문장 전부(코치 · 연습 · 돌발 · 충돌 · 시연 자막). `gradle :app:testDebugUnitTest --tests '*VoiceLinesTest'` 가 app/build/voice-lines.txt 로 뽑은 것을 정리했다.
열: 번호 · 종류 · 화면 글(앱이 찾는 글) · 읽을 글(녹음용 — D·R·P·N 과 숫자를 한글로 풀었다)
녹음 파일 이름은 번호(001.mp3 …). 결과 문장 가운데 숫자가 바뀌는 것(돌발 n회 중 n회 멈춤 등)은 녹음하지 않는다.

녹음을 받아 넣기: python3 tools/voice/build_voice.py <이어 읽은 녹음.mp3>  → app/src/main/assets/voice · site/preview/voice 에 NNN.mp3 와 목록을 쓴다.
자르는 자리는 cuts.json(초). 녹음을 새로 받으면 음성 인식으로 다시 맞춰 cuts.json 을 고친다. 2026-12-03 녹음은 105문장(106~108 없음).
elevenlabs.txt = 감정 태그를 넣은 녹음용 글.
