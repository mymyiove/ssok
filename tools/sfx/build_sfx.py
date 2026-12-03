#!/usr/bin/env python3
"""쏙 효과음(실제 녹음, 모두 CC0) 만들기: 원본을 받아 필요한 구간만 잘라 크기를 맞춰 app/src/main/assets/sfx/*.wav 로 쓴다.
쓰는 법: python3 tools/sfx/build_sfx.py [원본을 둘 폴더]   (ffmpeg · numpy 필요)
크기 기준은 앱 SfxSynth 와 같다: 40 ms 창 RMS 최댓값. 경고음 0.45 · 조작음 0.284 · 충돌 0.32(깜짝 놀라지 않게 3 dB 아래, PM 2026-12-03) · 엔진 0.112(전체 RMS).
출처(모두 Creative Commons 0, freesound.org):
"""
import os, re, subprocess, sys, wave
import numpy as np

SRC = {  # 이름: (freesound 사용자, 번호, 무엇)
    "engine": ("Nox_Sound", 522223, "Peugeot 308 실내 공회전(이어 붙이기)"),
    "pdw": ("LewisEmmott5", 732156, "후방 센서 경고음"),
    "rev": ("martian", 523672, "후진 경고음"),
    "haz": ("SpliceSound", 218315, "안전벨트 경고 차임"),
    "hit": ("qubodup", 332058, "충돌"),
    "gear": ("RutgerMuller", 50900, "안전벨트 체결 딸깍"),
    "pclick": ("Dr.%20Macak", 484421, "카오디오 버튼"),
    "lock": ("Caitlin_100", 384404, "차 안 잠금 버튼"),
    "tick": ("MWsfx", 574249, "깜빡이 릴레이(틱·톡)"),
}
WARN, FEEDBACK, HIT, ENGINE = 0.45, 0.284, 0.32, 0.112
TICK = 0.113   # 비상등 틱톡: 조작음보다 8 dB 아래 — 켜졌는지 알 만큼만(PM 2026-12-03)
R = 44100
HERE = os.path.dirname(os.path.abspath(__file__)); OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "sfx")

def fetch(raw, user, num):
    wav = os.path.join(raw, f"{num}.wav")
    if os.path.exists(wav): return wav
    page = subprocess.run(["curl", "-s", "-m", "40", "-A", "Mozilla/5.0", f"https://freesound.org/people/{user}/sounds/{num}/"], capture_output=True, text=True).stdout
    assert "creativecommons.org/publicdomain/zero" in page, f"{num}: CC0 가 아니다"
    url = re.search(r"https://cdn\.freesound\.org/previews/\d+/[\d_]+-hq\.mp3", page).group(0)
    mp3 = os.path.join(raw, f"{num}.mp3"); subprocess.run(["curl", "-s", "-m", "90", "-A", "Mozilla/5.0", url, "-o", mp3], check=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", mp3, "-ac", "1", "-ar", str(R), wav], check=True); return wav

def load(p):
    w = wave.open(p); assert w.getframerate() == R and w.getnchannels() == 1
    return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float64) / 32768
def save(name, x, rate=R):
    os.makedirs(OUT, exist_ok=True); w = wave.open(os.path.join(OUT, name + ".wav"), "wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(rate)
    w.writeframes((np.clip(x, -1, 1) * 32767).astype(np.int16).tobytes()); w.close()
def highpass(x, fc, order=8):   # 낮은 웅웅거림(차 안 소음)을 걷는다
    X = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / R); return np.fft.irfft(X * np.sqrt(1 / (1 + (fc / np.maximum(f, 1e-9)) ** order)), len(x))
def lowpass(x, fc, order=8):
    X = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / R); return np.fft.irfft(X * np.sqrt(1 / (1 + (f / fc) ** order)), len(x))
def cut(x, a, b): return x[int(a * R):int(b * R)].copy()
def fade(x, fin=0.004, fout=0.012, rate=R):
    n = int(fin * rate); m = int(fout * rate); x = x.copy()
    x[:n] *= 0.5 - 0.5 * np.cos(np.pi * np.arange(n) / n); x[-m:] *= 0.5 + 0.5 * np.cos(np.pi * np.arange(m) / m); return x
def loud(x, rate=R):
    w = int(rate * 0.04); h = int(rate * 0.005)
    return max(np.sqrt(np.sum(x[i:i + w] ** 2) / w) for i in range(0, max(1, len(x) - w + h), h))
def level(x, target, rate=R):
    g = target / loud(x, rate); pk = np.max(np.abs(x)) * g
    return x * (g if pk <= 0.95 else 0.95 / np.max(np.abs(x)))
def env(x, win=0.01, hop=0.005):
    w = int(R * win); h = int(R * hop); return np.array([np.sqrt(np.mean(x[i:i + w] ** 2)) for i in range(0, len(x) - w, h)]), hop
def onsets(x, frac=0.35):   # 소리가 나는 구간들(초)
    e, hop = env(x); on = e > e.max() * frac; segs = []; i = 0
    while i < len(on):
        if on[i]:
            j = i
            while j < len(on) and on[j]: j += 1
            segs.append((i * hop, j * hop)); i = j
        else: i += 1
    return segs

def main():
    raw = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw"); os.makedirs(raw, exist_ok=True)
    src = {k: load(fetch(raw, u, n)) for k, (u, n, _) in SRC.items()}
    rep = {}
    # 주차 거리 경고: 센서음에서 낮은 소음을 걷고 '삐' 하나(약 55 ms), 0.3 m 안은 이어지는 구간 135 ms
    b = highpass(src["pdw"], 500); p = [s for s in onsets(b) if 0.04 < s[1] - s[0] < 0.09]
    a, e = p[len(p) // 2]; rep["pdw"] = level(fade(cut(b, a - 0.008, e + 0.012), 0.003, 0.010), WARN)
    long = max(onsets(b), key=lambda s: s[1] - s[0]); m = (long[0] + long[1]) / 2; rep["pdwc"] = level(fade(cut(b, m - 0.0675, m + 0.0675), 0.004, 0.006), WARN)
    # 후진 경고음: 가장 또렷한 '삐' 하나
    v = highpass(src["rev"], 900); p = [s for s in onsets(v, 0.3) if s[1] - s[0] > 0.2]
    a, e = max(p, key=lambda s: loud(cut(v, *s))); rep["rev"] = level(fade(cut(v, a - 0.010, e + 0.015), 0.004, 0.020), WARN)
    # 돌발 경보: 안전벨트 차임 두 번(주기는 녹음에서 잰다)
    h = highpass(src["haz"], 300); e_, hop = env(h); k = int(1.0 / hop); ac = [np.dot(e_[:len(e_) - d], e_[d:]) for d in range(int(0.3 / hop), k)]; per = (int(0.3 / hop) + int(np.argmax(ac))) * hop
    st = int(np.argmin(e_[int(0.3 / hop):int((0.3 + per) / hop)])) * hop + 0.3
    rep["haz"] = level(fade(cut(h, st, st + 2 * per), 0.003, 0.060), WARN)
    # 충돌: 앞 0.6초, 3 dB 아래
    rep["hit"] = level(fade(cut(src["hit"], 0.0, 0.60), 0.002, 0.180), HIT)
    # 조작음: 딸깍 앞뒤 조용한 구간을 잘라 낸다
    def click(x, pre=0.006, post=0.03, frac=0.2, hp=None):
        if hp: x = highpass(x, hp)
        s = onsets(x, frac); return fade(cut(x, max(0, s[0][0] - pre), min(len(x) / R, s[-1][1] + post)), 0.002, 0.020)
    rep["gear"] = level(click(src["gear"]), FEEDBACK)
    rep["pclick"] = level(click(src["pclick"], hp=120, frac=0.3), FEEDBACK)
    rep["lock"] = level(click(src["lock"], post=0.05), FEEDBACK)
    # 비상등 틱·톡: 깜빡이 릴레이 녹음에서 센 딸깍(틱)과 여린 딸깍(톡) 하나씩
    tk = highpass(src["tick"], 150); h = int(0.005 * R); en = np.array([np.sqrt(np.mean(tk[i:i + h] ** 2)) for i in range(0, len(tk) - h, h)])
    pk = [i * 0.005 for i in range(8, len(en) - 8) if en[i] > np.median(en) * 8 and en[i] == en[i - 6:i + 7].max() and 2.0 < i * 0.005 < 9.0]
    lv = [float(en[int(t / 0.005)]) for t in pk]; a = pk[int(np.argmax(lv[:6]))]; b = pk[int(np.argmin(lv[:6]))]
    rep["tick"] = level(fade(cut(tk, a - 0.012, a + 0.09), 0.002, 0.03), TICK); rep["tock"] = level(fade(cut(tk, b - 0.012, b + 0.09), 0.002, 0.03), TICK * 0.8)
    for k, x in rep.items(): save(k, x); print(f"{k:7s} {len(x) / R:5.2f}초  크기 {20 * np.log10(loud(x)):6.1f} dBFS  꼭대기 {np.max(np.abs(x)):.2f}")
    # 엔진: 22.05 kHz 로 줄이고, 끝 0.3초를 처음과 겹쳐(같은 힘) 이음매 없이 돈다
    g = lowpass(src["engine"], 9000)[::2]; r2 = R // 2; n = int(0.3 * r2); t = np.linspace(0, np.pi / 2, n)
    body = g[n:].copy(); body[-n:] = body[-n:] * np.cos(t) + g[:n] * np.sin(t)      # 끝이 처음(g[:n])으로 넘어가고, 다음 바퀴는 g[n] 부터
    body *= ENGINE / np.sqrt(np.mean(body ** 2)); save("engine", body, r2)
    print(f"engine  {len(body) / r2:5.2f}초  전체 {20 * np.log10(np.sqrt(np.mean(body ** 2))):6.1f} dBFS  꼭대기 {np.max(np.abs(body)):.2f}  이음매 차 {abs(body[-1] - body[0]):.3f}")

if __name__ == "__main__": main()
