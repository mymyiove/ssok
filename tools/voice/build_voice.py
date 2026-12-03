#!/usr/bin/env python3
"""쏙 코치 음성 만들기: 한 번에 이어 읽은 녹음(ElevenLabs, PM 2026-12-03)을 문장별로 잘라 app/src/main/assets/voice 와 site/preview/voice 에 NNN.mp3 로 쓴다.
쓰는 법: python3 tools/voice/build_voice.py <1차 녹음.mp3> <2차 녹음.mp3> …      (ffmpeg · numpy 필요, takes.json 의 순서대로)
takes.json = 녹음마다 { nums: 그 녹음에 든 문장 번호(읽은 순서), cuts: 자르는 자리(초, 문장 수 + 1), edits: {번호: [[들어낼 구간 시작, 끝]]} }.
  자르는 자리는 음성 인식(faster-whisper)으로 문장과 맞춘 뒤 문장 사이 조용한 곳으로 잡았다. 뒤 녹음이 앞 녹음의 같은 번호를 덮는다(2차 = 드라이브·후진으로 다시 읽은 것).
  edits: 문장 안의 어색한 말을 조용한 곳에서 조용한 곳까지 들어낸다(003 '위 버튼을 한 번 눌러').
크기: 녹음마다 같은 배율(말하는 구간 RMS −15 dBFS) — 급한 말은 급한 대로 크다. 꼭대기는 0.7 위만 부드럽게 누른다.
"""
import json, os, subprocess, sys, wave
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, "..", ".."); R = 44100
OUTS = [os.path.join(ROOT, "app", "src", "main", "assets", "voice"), os.path.join(ROOT, "site", "preview", "voice")]
def load(src):
    tmp = os.path.join(HERE, "_all.wav"); subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", src, "-ac", "1", "-ar", str(R), tmp], check=True)
    w = wave.open(tmp); x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float64) / 32768; w.close(); os.remove(tmp); return x
def main():
    takes = json.load(open(os.path.join(HERE, "takes.json"), encoding="utf-8")); assert len(sys.argv) - 1 == len(takes), f"녹음 {len(takes)}개를 순서대로 준다"
    lines = {l.split("\t")[0]: l.split("\t") for l in open(os.path.join(HERE, "lines.tsv"), encoding="utf-8").read().split("\n")[1:] if l}
    for d in OUTS:
        os.makedirs(d, exist_ok=True)
        for f in os.listdir(d):
            if f.endswith(".mp3"): os.remove(os.path.join(d, f))
    done = {}
    for take, src in zip(takes, sys.argv[1:]):
        x = load(src); cuts = take["cuts"]; edits = take.get("edits", {})
        hop = int(0.01 * R); e = np.array([np.sqrt(np.mean(x[i:i + hop] ** 2)) for i in range(0, len(x) - hop, hop)]); active = np.where(e > 10 ** (-40 / 20))[0]
        gain = 10 ** (-15 / 20) / np.sqrt(np.mean(np.concatenate([x[i * hop:(i + 1) * hop] for i in active]) ** 2))
        for i, n in enumerate(take["nums"]):
            t0 = cuts[i]; parts = []
            for ca, cb in edits.get(n, []) + [[cuts[i + 1], cuts[i + 1]]]: parts.append(x[int(t0 * R):int(ca * R)]); t0 = cb
            s = np.concatenate(parts).copy()
            # 앞뒤 조용한 구간을 걷고(−42 dB, 30 ms 여유) 부드럽게 시작·끝
            m = int(0.01 * R); lv = np.array([np.sqrt(np.mean(s[k:k + m] ** 2)) for k in range(0, len(s) - m, m)]); on = np.where(lv > 10 ** (-42 / 20))[0]
            a = max(0, on[0] * m - int(0.03 * R)); b = min(len(s), (on[-1] + 1) * m + int(0.06 * R)); s = s[a:b] * gain
            k = 0.7; ab = np.abs(s); s = np.where(ab <= k, s, np.sign(s) * (k + (0.97 - k) * np.tanh((ab - k) / (0.97 - k))))
            fi = int(0.008 * R); fo = int(0.03 * R); s[:fi] *= 0.5 - 0.5 * np.cos(np.pi * np.arange(fi) / fi); s[-fo:] *= 0.5 + 0.5 * np.cos(np.pi * np.arange(fo) / fo)
            wavp = os.path.join(HERE, "_c.wav"); ww = wave.open(wavp, "wb"); ww.setnchannels(1); ww.setsampwidth(2); ww.setframerate(R); ww.writeframes((np.clip(s, -1, 1) * 32767).astype(np.int16).tobytes()); ww.close()
            for d in OUTS: subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", wavp, "-ac", "1", "-ar", "44100", "-b:a", "64k", os.path.join(d, n + ".mp3")], check=True)
            os.remove(wavp); done[n] = len(s) / R
        print(f"{take['what']}: {len(take['nums'])}문장 · 배율 {20 * np.log10(gain):.1f} dB")
    man = [(n, lines[n][2]) for n in sorted(done)]
    # 목록: 앱은 lines.tsv(번호\t화면 글), 웹은 lines.json({번호: 화면 글})
    open(os.path.join(OUTS[0], "lines.tsv"), "w", encoding="utf-8").write("".join(f"{n}\t{t}\n" for n, t in man))
    json.dump({n: t for n, t in man}, open(os.path.join(OUTS[1], "lines.json"), "w", encoding="utf-8"), ensure_ascii=False)
    print(f"모두 {len(man)}문장 · 길이 {min(done.values()):.2f}~{max(done.values()):.2f}초 · 없는 번호 {[n for n in lines if n not in done]}")
if __name__ == "__main__": main()
