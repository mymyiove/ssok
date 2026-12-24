"""저쪽(브랜치 claude/ssok-redesign, site/redesign)의 새 배치에 3D 장면을 끼운 판을 site/drive3d 에 만든다.
쓰는 법: git fetch origin claude/ssok-redesign && python3 tools/drive3d/sync.py   (배치가 바뀌면 다시 돌린다. site/drive3d 는 손으로 고치지 않는다)"""
import subprocess, pathlib, re
# 2026-12-24 부터 site/drive3d 와 site/preview/index.html 을 직접 고친다. 다시 돌리면 그 고침이 사라지므로 막아 둔다.
raise SystemExit("site/drive3d 는 이제 직접 고칩니다(2026-12-24). sync.py 는 쓰지 않습니다.")
SRC = "origin/claude/ssok-redesign"; OUT = pathlib.Path("site/drive3d"); OUT.mkdir(parents=True, exist_ok=True)
names = subprocess.check_output(["git", "ls-tree", "-r", "--name-only", SRC, "site/redesign"], text=True).split()
def rep(s, a, b, what):
    assert s.count(a) == 1, f"{what}: 찾는 줄이 {s.count(a)}번 나온다 — 저쪽 코드가 바뀌었다"; return s.replace(a, b)
for n in names:
    data = subprocess.check_output(["git", "show", f"{SRC}:{n}"]); base = pathlib.Path(n).name
    if base.endswith((".html", ".css", ".js")):
        s = data.decode("utf-8").replace("../redesign/", "../drive3d/")
        if base.endswith(".html") and 'snapC.reverse ? "후방 카메라" : "전방 카메라";' in s:
            s = rep(s, 'snapC.reverse ? "후방 카메라" : "전방 카메라";', 'snapC.reverse ? "후방 카메라" : (self.SSOK_3D && SSOK_3D.ready ? "" : "전방 카메라");', "이름표")
            s = rep(s, '$("dvCamTag").textContent = $("camLabel").textContent;', '$("dvCamTag").textContent = $("camLabel").textContent; { const dv = $("dv"); dv.classList.toggle("rev", /후방/.test($("camLabel").textContent)); dv.classList.toggle("wide", innerWidth / innerHeight >= 2); }   /* 앞 · 뒤 화면은 늘 가로를 다 쓴다(기울기는 화면 비율에 맞춰 계산된다) */', "후진 표시")
            # 앱과 같은 어두운 화면 하나로(PM 2026-12-04 "웹앱도 이 버전으로"): 기기 테마와 상관없이 dark
            s = rep(s, 'function applyTheme(t) { if (t) document.documentElement.dataset.theme = t; else delete document.documentElement.dataset.theme;', 'function applyTheme(t) { t = "dark"; document.documentElement.dataset.theme = t;', "어두운 화면 고정")
            s = s.replace("<html", '<html data-theme="dark"', 1) if '<html data-theme' not in s else s
            # 창 맞춤: 차 화면(1284×1030)을 통째로 줄여 가운데 두면 넓은 창 · 폰 가로에서 양옆이 빈다(PM 2026-12-04 "반응형 아니었냐"). 설계 크기를 창 비율에 맞춘다: 높이 720~1030, 너비는 1284 이상으로 창 비율만큼 → 늘 창을 가득 채운다
            if 'const z = Math.min(innerWidth / 1284, innerHeight / 1030);' in s:
                i0 = s.index('const ivi = $("ivi"), zfit = () => {'); i1 = s.index('}; zfit(); addEventListener("resize", zfit);', i0)
                s = s[:i0] + 'const ivi = $("ivi"), zfit = () => { const port = innerHeight > innerWidth && innerWidth < 900 && !S.portraitOk;   /* 세로로 쥔 폰: 가로로 돌려 달라는 안내만 보이므로 줄이지 않는다(줄이면 글자가 깨알이 된다) */\n      const a = innerWidth / innerHeight, Hd = port ? innerHeight : a >= 2 ? 720 : Math.max(900, Math.min(1030, 1284 / a)), Wd = port ? innerWidth : Math.max(1284, Hd * a), z = Math.min(innerWidth / Wd, innerHeight / Hd);\n      ivi.style.cssText = `position:fixed;left:${Math.round((innerWidth - Wd * z) / 2)}px;top:${Math.round((innerHeight - Hd * z) / 2)}px;width:${Wd}px;height:${Hd}px;transform-origin:0 0;transform:scale(${z})`; const dv = $("dv"); if (dv) dv.classList.toggle("short", Hd < 900); ' + s[i1:].replace('}; zfit(); addEventListener("resize", zfit);', '}; window.__zfit = zfit; zfit(); addEventListener("resize", zfit);', 1)
                s = rep(s, 'function checkRotate() {', 'function checkRotate() { if (window.__zfit) setTimeout(window.__zfit, 0);', '세로 안내 맞춤')
            # 시간을 속도 옆에 늘 보이게(PM 2026-12-03 "시간은 어디 갔어")
            s = rep(s, '<span class="dv-spd"><b id="dvKmh">0</b><span>km/h</span></span>', '<span class="dv-spd"><span><b id="dvKmh">0</b><span>km/h</span></span><span><b id="dvSec">0.0</b><span>s</span></span></span>', "시간 칸")
            s = rep(s, '''$("timer").textContent = snap.elapsed.toFixed(1) + " s" + (snap.hits ? ` +${snap.hits * 5}` : "");''', '''$("timer").textContent = snap.elapsed.toFixed(1) + " s" + (snap.hits ? ` +${snap.hits * 5}` : ""); { const e = $("dvSec"); if (e) e.textContent = snap.elapsed.toFixed(1); }''', "시간 값")
            # 지금 할 일을 위 줄(< 버튼 줄) 안으로 옮긴다(PM 2026-12-03)
            say = '      <div class="dv-say"><span class="dv-pic" id="dvPic" aria-hidden="true"></span><p id="dvTxt"></p></div>\n'
            s = rep(s, say, "", "지시문 원래 자리"); s = rep(s, '        <span class="dv-sp"></span>\n', say + '        <span class="dv-sp"></span>\n', "지시문 새 자리")
        if base.endswith(".html") and '<link rel="stylesheet" href="../drive3d/unify.css">' in s:
            s = rep(s, '<link rel="stylesheet" href="../drive3d/unify.css">', '<link rel="stylesheet" href="../drive3d/unify.css">\n<link rel="stylesheet" href="../drive3d/3d.css">', "3D 판 배치")
        if base.endswith(".html") and '<script src="../drive3d/view.js"></script>' in s:
            s = rep(s, '<script src="../drive3d/view.js"></script>', '<script type="importmap">{"imports":{"three":"./vendor/three.module.min.js"}}</script>\n<script type="module" src="view3d.js"></script>\n<script src="../drive3d/view.js"></script>', "3D 모듈")
        if base == "view.js":
            s = rep(s, "  const SIDE_DOWN = Object.assign({}, SIDE, { pitch: 15 * PI / 180 });", """  const SIDE_DOWN = Object.assign({}, SIDE, { pitch: 15 * PI / 180 });
  // 3D(preview/view3d.js): 준비되면 장면은 3D, 가이드선·글자는 같은 카메라 값(핀홀)으로 그 위에
  const G3 = () => (typeof self !== "undefined" && self.SSOK_3D && self.SSOK_3D.ready) ? self.SSOK_3D : null;
  const flat3 = (P, hfovDeg, pitchDeg) => Object.assign({}, P, { fish: 0, hfov: hfovDeg * PI / 180 }, pitchDeg ? { pitch: pitchDeg * PI / 180 } : null);
  const DRIVER = { h: 1.36, pitch: 9 * PI / 180, hfov: 96 * PI / 180, near: 0.15, fish: 0, mirror: false, driver: true };   // 전진 = 보닛 위 눈(왼쪽 운전석 쪽): 띠 위 화면 아래에 보닛 앞머리만 조금, 가이드선 없음
  const eye = (spec, p) => [p.x + Math.cos(p.h) * spec.wheelbase * 1.12 - Math.sin(p.h) * 0.2, p.y + Math.sin(p.h) * spec.wheelbase * 1.12 + Math.cos(p.h) * 0.2];
  function dash(g, W, H) { const y0 = H * 0.86, y1 = H * 0.8; g.beginPath(); g.moveTo(0, y0); g.bezierCurveTo(W * 0.2, y1, W * 0.55, y1 - H * 0.01, W, y0 - H * 0.03); g.lineTo(W, H); g.lineTo(0, H); g.closePath();
    const bg = g.createLinearGradient(0, y1, 0, H); bg.addColorStop(0, "#23262c"); bg.addColorStop(0.3, "#16181c"); bg.addColorStop(1, "#0b0c0f"); g.fillStyle = bg; g.fill(); }
  function scene3(cam, g, W, H, S, spec, snap, sc, opts) { const G = G3(); if (G && cam.P.fish === 0 && G.render(g, W, H, { pos: cam.c, yaw: cam.yaw, h: cam.P.h, pitch: cam.P.pitch, hfov: cam.P.hfov, mirror: cam.P.mirror }, S, spec, snap, sc, opts)) return; drawScene(cam, g, W, H, S, spec, snap, sc, opts); }""", "3D 연결")
            s = rep(s, "const rev = snap.reverse, pose = snap.pose, P = rev ? REAR : FRONT;", "const rev = snap.reverse, pose = snap.pose, P = G3() ? (rev ? flat3(REAR, 104, Math.max(31, Math.min(38, 70 - Math.atan(Math.tan(52 * PI / 180) * H / W) * 180 / PI))) : Object.assign({}, DRIVER, { pitch: (31 - 0.76 * Math.atan(Math.tan(48 * PI / 180) * H / W) * 180 / PI) * PI / 180 })) : rev ? REAR : FRONT;", "카메라 값")
            s = rep(s, "const pos = S.bumper(spec, pose, rev), cam =", "const pos = P.driver ? eye(spec, pose) : S.bumper(spec, pose, rev), cam =", "운전석 눈")
            s = rep(s, "    if (opts.guide !== false) {\n      pr(0, 3.0, 2,", "    if (opts.guide !== false && rev) {\n      pr(0, 3.0, 2,", "전진 가이드선")
            s = rep(s, "    drawScene(cam, g, W, H, S, spec, snap, sc, { ownBody: false });", "    scene3(cam, g, W, H, S, spec, snap, sc, { ownBody: !!P.driver, driver: !!P.driver });", "카메라 장면")
            s = rep(s, "const P = opts && opts.pitchDeg !== undefined ? Object.assign({}, SIDE, { pitch: rad(opts.pitchDeg) }) : (dipHere ? SIDE_DOWN : SIDE);", "const P0 = opts && opts.pitchDeg !== undefined ? Object.assign({}, SIDE, { pitch: rad(opts.pitchDeg) }) : (dipHere ? SIDE_DOWN : SIDE), P = G3() ? flat3(P0, 70) : P0;", "미러 값")
            s = rep(s, "    drawScene(cam, g, W, H, S, spec, snap, sc, { ownBody: true, ownSide: side, blink: opts && opts.blink });", "    scene3(cam, g, W, H, S, spec, snap, sc, { ownBody: true, ownSide: side, blink: opts && opts.blink });", "미러 장면")
            # 카메라 아래 범퍼 띠를 뺀다(PM 2026-12-03)
            a = s.index("    // 내 차 범퍼(실제 후방·전방 카메라처럼"); b = s.index("    const vg = g.createRadialGradient(", a); s = s[:a] + s[b:]
        data = s.encode("utf-8")
    (OUT / base).write_bytes(data); print("→", OUT / base, len(data))
(OUT / "3d.css").write_bytes(pathlib.Path("tools/drive3d/3d.css").read_bytes())
# 웹앱 정본(PM 2026-12-04): /preview/ 가 곧 새 화면. 종전 화면은 site/preview/classic.html 로 남긴다(시뮬 테스트가 그것을 쓴다)
pathlib.Path("site/preview/index.html").write_bytes((OUT / "drive.html").read_bytes())
