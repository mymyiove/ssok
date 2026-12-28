/* 쏙 SSOK — 화면 그리기(브라우저 시안). 후방/전방 카메라 재현(핀홀 + 어안 왜곡 + 지하주차장 천장·조명 + 입체 차·기둥 + 노이즈),
 * 좌·우 사이드미러(거울상, 내 차 옆구리가 안쪽에 보임), 어라운드뷰 탑뷰(아스팔트·주차선·위에서 본 차 그림). 수식은 sim.js 와 같다. Kotlin render/ 로 옮길 때의 기준. */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory();
  else root.SSOK_VIEW = factory();
})(typeof self !== "undefined" ? self : this, function () {
  const PI = Math.PI, rad = d => d * PI / 180;

  // ---- 색 도우미 ----
  function hexRgb(h) { const n = parseInt(h.slice(1), 16); return [(n >> 16) & 255, (n >> 8) & 255, n & 255]; }
  function shade(hex, f, a) { const [r, g, b] = hexRgb(hex).map(v => Math.max(0, Math.min(255, Math.round(v * f)))); return a === undefined ? `rgb(${r},${g},${b})` : `rgba(${r},${g},${b},${a})`; }

  // ---- 노이즈(카메라 질감·아스팔트): 한 번 만들어 패턴으로 ----
  let noiseCv = null;
  function noise(g) {
    if (!noiseCv) { noiseCv = document.createElement("canvas"); noiseCv.width = noiseCv.height = 160; const n = noiseCv.getContext("2d"), img = n.createImageData(160, 160);
      for (let i = 0; i < img.data.length; i += 4) { const v = 128 + (Math.random() - 0.5) * 90; img.data[i] = img.data[i + 1] = img.data[i + 2] = v; img.data[i + 3] = 255; } n.putImageData(img, 0, 0); }
    return g.createPattern(noiseCv, "repeat");
  }

  // ===================== 카메라(후방/전방/사이드미러) =====================
  // 후방카메라: 뒷범퍼 중앙, 높이 0.95, 아래로 25°, 광각 140°, 거울상. 전방: 앞범퍼, 거울상 아님. 사이드미러: A필러 옆, 높이 1.0, 뒤를 보며 바깥쪽 15°, 화각 50°, 거울상.
  const REAR = { h: 0.95, pitch: 24 * PI / 180, hfov: 120 * PI / 180, near: 0.15, fish: 0.95, mirror: true };
  const FRONT = { h: 0.95, pitch: 31 * PI / 180, hfov: 120 * PI / 180, near: 0.15, fish: 0.95, mirror: false };
  const SIDE = { h: 1.0, pitch: 8 * PI / 180, hfov: 78 * PI / 180, near: 0.12, fish: 0.5, mirror: true };   // 볼록 거울 + 바깥 18°: 후진 때 옆 칸 차·주차선이 들어온다
  const SIDE_DOWN = Object.assign({}, SIDE, { pitch: 15 * PI / 180 });
  // 3D(preview/view3d.js): 준비되면 장면은 3D, 가이드선·글자는 같은 카메라 값(핀홀)으로 그 위에
  const G3 = () => (typeof self !== "undefined" && self.SSOK_3D && self.SSOK_3D.ready) ? self.SSOK_3D : null;
  const flat3 = (P, hfovDeg, pitchDeg) => Object.assign({}, P, { fish: 0, hfov: hfovDeg * PI / 180 }, pitchDeg ? { pitch: pitchDeg * PI / 180 } : null);
  const PAINT = { key: "white" }, OWN2D = { white: "#e4e3e0", black: "#24262a", blue: "#1f4c8c", red: "#a01c24" };
  const DRIVER = { h: 1.4, pitch: 9 * PI / 180, hfov: 96 * PI / 180, near: 0.15, fish: 0, mirror: false, driver: true };   // 전진 = 보닛 위 눈(왼쪽 운전석 쪽): 화면 아래에 보닛 앞머리가 늘 보인다(PM 2026-12-03 · 12-25), 가이드선 없음
  const front3 = (W, H, spec) => { const hv = Math.min(26 * PI / 180, Math.atan(Math.tan(48 * PI / 180) * H / W)); return Object.assign({}, DRIVER, { h: spec.key === "TUCSON" ? 1.6 : DRIVER.h, hfov: 2 * Math.atan(Math.tan(hv) * W / H), pitch: 28 * PI / 180 - 0.76 * hv }); };   // 세로로 높은 칸은 화각을 좁힌다: 보닛 안쪽과 하늘이 커지지 않게. 투싼은 보닛이 높아 눈도 높인다
  const STOP_Z = { AVANTE: 0.69, GRANDEUR: 0.82, TUCSON: 1.03 };   // 멈출 선이 보닛 끝에 닿아 보이는 높이(m)
  const eye = (spec, p) => [p.x + Math.cos(p.h) * (spec.wheelbase * 0.82 + (spec.key === "TUCSON" ? 0.22 : 0)) - Math.sin(p.h) * 0.3, p.y + Math.sin(p.h) * (spec.wheelbase * 0.82 + (spec.key === "TUCSON" ? 0.22 : 0)) + Math.cos(p.h) * 0.3];
  function dash(g, W, H) { const y0 = H * 0.86, y1 = H * 0.8; g.beginPath(); g.moveTo(0, y0); g.bezierCurveTo(W * 0.2, y1, W * 0.55, y1 - H * 0.01, W, y0 - H * 0.03); g.lineTo(W, H); g.lineTo(0, H); g.closePath();
    const bg = g.createLinearGradient(0, y1, 0, H); bg.addColorStop(0, "#23262c"); bg.addColorStop(0.3, "#16181c"); bg.addColorStop(1, "#0b0c0f"); g.fillStyle = bg; g.fill(); }
  function scene3(cam, g, W, H, S, spec, snap, sc, opts) { const G = G3(); if (G && cam.P.fish === 0 && G.render(g, W, H, { pos: cam.c, yaw: cam.yaw, h: cam.P.h, pitch: cam.P.pitch, hfov: cam.P.hfov, mirror: cam.P.mirror }, S, spec, snap, sc, opts)) return; drawScene(cam, g, W, H, S, spec, snap, sc, opts); }   // R 연동 하향 미러(뒷바퀴·주차선)

  class Camera {
    /** pos: 월드 [x,y], yaw: 보는 방향(rad), P: 설정 */
    constructor(S, pos, yaw, P, W, H) { this.S = S; this.c = pos; this.yaw = yaw; this.P = P; this.W = W; this.H = H; this.f = (W / 2) / Math.tan(P.hfov / 2);
      this.fw = [Math.cos(yaw), Math.sin(yaw)]; this.rt = [Math.sin(yaw), -Math.cos(yaw)]; }
    /** 월드 (x,y,z) → 카메라 좌표 [right, up, depth] */
    toCam(p, z0) {
      const dx = p[0] - this.c[0], dy = p[1] - this.c[1], P = this.P;
      const along = dx * this.fw[0] + dy * this.fw[1]; let right = dx * this.rt[0] + dy * this.rt[1]; if (P.mirror) right = -right;
      const yc = (z0 || 0) - P.h;
      return [right, along * Math.sin(P.pitch) + yc * Math.cos(P.pitch), along * Math.cos(P.pitch) - yc * Math.sin(P.pitch)];
    }
    toScreen(cc) {
      let nx = (this.f * cc[0] / cc[2]) / (this.W / 2), ny = (this.f * cc[1] / cc[2]) / (this.W / 2);
      const r = Math.hypot(nx, ny); if (r > 1e-6 && this.P.fish > 0) { const c = this.P.fish, k = (Math.atan(r * c) / c) / r; nx *= k; ny *= k; }
      return [this.W / 2 + nx * this.W / 2, this.H / 2 - ny * this.W / 2];
    }
    /** 앞 평면(near) + 옆 네 평면(광축에서 82°)으로 자른다: 화면 밖 아주 옆까지 뻗은 면이 어안 가장자리 한 점으로 몰려 뾰족해지던 것(PM 2026-10-28) */
    clipNear(poly) { const n = this.P.near, T = 7.1;   // tan 82°
      const planes = [p => p[2] - n, p => T * p[2] - p[0], p => T * p[2] + p[0], p => T * p[2] - p[1], p => T * p[2] + p[1]];
      let out = poly; for (const f of planes) { if (!out.length) break; const src = out; out = [];
        for (let i = 0; i < src.length; i++) { const a = src[i], b = src[(i + 1) % src.length], fa = f(a), fb = f(b);
          if (fa >= 0) out.push(a); if ((fa >= 0) !== (fb >= 0)) { const t = fa / (fa - fb); out.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]); } } }
      return out; }
    /** 잘린 다각형을 화면으로: 변을 카메라 좌표에서 잘게 나눠 하나씩 휘게(어안) 옮긴다 — 꼭짓점만 옮기고 곧은 선으로 이으면 가까운 차가 쐐기처럼 찢어진다(PM 2026-10-28 "자동차 렌더링 개판") */
    // proj: out.d = 정렬 깊이 = 카메라에서의 실제 거리(어안 164°라 앞쪽 z 만 보면 옆의 먼 차가 앞으로 와 덮었다)
    proj(cl) { const out = []; out.d = cl.length ? cl.reduce((s, p) => s + Math.hypot(p[0], p[1], p[2]), 0) / cl.length : 0; for (let i = 0; i < cl.length; i++) { const a = cl[i], b = cl[(i + 1) % cl.length]; out.push(this.toScreen(a));
        const len = Math.hypot(b[0] - a[0], b[1] - a[1], b[2] - a[2]), dmin = Math.max(this.P.near, Math.min(a[2], b[2])), n = Math.min(32, Math.max(1, Math.ceil(len / (dmin * 0.2))));
        for (let j = 1; j < n; j++) { const t = j / n; out.push(this.toScreen([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t])); } } return out; }
    poly(pts, z, sub) { const w = []; const m = sub || 6;
      for (let i = 0; i < pts.length; i++) { const a = pts[i], b = pts[(i + 1) % pts.length]; for (let j = 0; j < m; j++) { const t = j / m; w.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]); } }
      return this.proj(this.clipNear(w.map(p => this.toCam(p, z)))); }
    quad(a, b, za, zb) { const L = Math.hypot(b[0] - a[0], b[1] - a[1]), n = BUF ? Math.ceil(L / 1.2) : 1;
      if (n > 1) { const out = []; out.parts = []; for (let k = 0; k < n; k++) { const t0 = k / n, t1 = (k + 1) / n, ip = t => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]; const sv = BUF; BUF = null; const p = this.quad(ip(t0), ip(t1), za, zb); BUF = sv; out.parts.push(p); } return out; }
      const w = []; const m = 6; for (let j = 0; j <= m; j++) { const t = j / m; w.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]); }
      const cam = w.map(p => this.toCam(p, za)).concat(w.slice().reverse().map(p => this.toCam(p, zb)));
      return this.proj(this.clipNear(cam)); }
    /** 아래 변 a→b(높이 za) 와 위 변 c→d(높이 zb) 가 다른 사각형 — 캐빈 유리처럼 기운 면 */
    quad2(a, b, za, c, d, zb) { const L = Math.hypot(b[0] - a[0], b[1] - a[1]), n = BUF ? Math.ceil(L / 1.2) : 1;
      if (n > 1) { const out = []; out.parts = []; const ip = (p, q, t) => [p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t]; for (let k = 0; k < n; k++) { const t0 = k / n, t1 = (k + 1) / n; const sv = BUF; BUF = null; out.parts.push(this.quad2(ip(a, b, t0), ip(a, b, t1), za, ip(c, d, t0), ip(c, d, t1), zb)); BUF = sv; } return out; }
      const m = 6, lo = [], hi = []; for (let j = 0; j <= m; j++) { const t = j / m; lo.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]); hi.push([c[0] + (d[0] - c[0]) * t, c[1] + (d[1] - c[1]) * t]); }
      return this.proj(this.clipNear(lo.map(p => this.toCam(p, za)).concat(hi.reverse().map(p => this.toCam(p, zb))))); }
    path(pts, z) { const n = this.P.near, cam = pts.map(p => this.toCam(p, z || 0)), segs = []; for (let i = 1; i < cam.length; i++) { const a = cam[i - 1], b = cam[i], ia = a[2] >= n, ib = b[2] >= n; if (!ia && !ib) continue;
      let p = a, q = b; if (ia !== ib) { const t = (n - a[2]) / (b[2] - a[2]); const m = [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, n]; if (ia) q = m; else p = m; } segs.push([this.toScreen(p), this.toScreen(q)]); } return segs; }
    depth(p) { return this.toCam(p, 0)[2]; }
    /** 면이 카메라를 보나(볼록한 상자 면만 그린다 — 뒤쪽 면·램프가 몸통 너머로 비치던 '투시' 고침, PM 2026-10-28): 중심 → 면 가운데 방향이 바깥 */
    // 면이 카메라를 향하나: 변 a→c 의 진짜 법선(바깥 = ctr 반대쪽)으로 잰다. 종전엔 ctr→변 가운데를 법선으로 써서, 중심이 뒤로 치우친 캐빈 옆면이 비스듬히 볼 때 통째로 빠졌다(오픈카처럼 보임)
    sees(ctr, a, c) { const mx = (a[0] + c[0]) / 2, my = (a[1] + c[1]) / 2; let nx = c[1] - a[1], ny = a[0] - c[0]; if (nx * (mx - ctr[0]) + ny * (my - ctr[1]) < 0) { nx = -nx; ny = -ny; } return nx * (this.c[0] - mx) + ny * (this.c[1] - my) > 0; }
    light(a, b) { const nx = (b[1] - a[1]), ny = -(b[0] - a[0]), len = Math.hypot(nx, ny) || 1; const mx = (a[0] + b[0]) / 2 - this.c[0], my = (a[1] + b[1]) / 2 - this.c[1], ml = Math.hypot(mx, my) || 1;
      const d = -(nx * mx + ny * my) / (len * ml); return 0.55 + 0.45 * Math.max(0, d); }
  }

  // 면 단위 정렬(PM 2026-10-28 "처음부터 다시 — 면 단위 정렬"): 차·벽·기둥·사람의 모든 면을 BUF 에 모았다가 먼 것부터 그린다.
  //   물체 하나씩 중심 거리로 그리던 방식은 벽 뚫림·투시·떠다니는 바퀴를 낳았다. 긴 면은 1.2 m 조각으로 잘라 순서를 지키고, 면 위에 붙는 것(램프·바퀴·띠)은 BIAS 만큼 앞으로.
  //   PIN: 면 위에 붙는 것(바퀴·아치·창·램프)은 BIAS 대신 그 면 묶음의 가장 가까운 깊이에 '꽂고', 같은 깊이 안에서는 넣은 순서대로 — 붙은 것끼리 순서가 뒤섞여 바퀴가 가려지던 것(2026-10-28)
  let BUF = null, BIAS = 0, PIN = null, SEQ = 0;
  const minD = (...ps) => { let m = Infinity; for (const p of ps) { if (!p) continue; if (p.parts) { for (const q of p.parts) if (q.length >= 3 && q.d < m) m = q.d; } else if (p.length >= 3 && p.d < m) m = p.d; } return m; };
  function flushBuf(g) { const b = BUF; BUF = null; if (!b) return; b.sort((p, q) => (q.d - p.d) || (p.seq - q.seq)); for (const e of b) fillPoly(g, e.pts, e.style, e.stroke, e.lw); }
  // 자가 점검(tests/render-sweep.cjs 가 읽는다): 숫자가 아닌 좌표 · 화면 폭의 6배 밖으로 뻗는 면을 센다
  const STATS = { nan: 0, wild: 0, faces: 0, stray: 0 };
  // HULL: 지금 그리는 차의 바깥 상자(살짝 넓힌 것)를 화면에 그린 범위. 차의 면이 이 범위를 벗어나면 '튀어나간 면'(쐐기·지느러미·떠 있는 바퀴)으로 센다 — 점검 스크립트가 읽는다
  let HULL = null;
  function hullOf(cam, b, h) { const sv = BUF; BUF = null; const box = cam.S.obb(b.c, b.h, b.hx + 0.25, b.hy + 0.3), cs = cam.S.corners(box), pts = [];
    for (let i = 0; i < 4; i++) for (const p of cam.quad(cs[i], cs[(i + 1) % 4], 0, h)) pts.push(p); for (const z of [0, h]) for (const p of cam.poly(cs, z, 4)) pts.push(p); BUF = sv;
    if (!pts.length) return null; let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity; for (const [x, y] of pts) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
    const m = 3; return { x0: x0 - m, y0: y0 - m, x1: x1 + m, y1: y1 + m }; }
  function checkPoly(g, pts) { const W = g.canvas.width, H = g.canvas.height; STATS.faces++;
    if (HULL) for (const p of pts) if (p[0] < HULL.x0 || p[0] > HULL.x1 || p[1] < HULL.y0 || p[1] > HULL.y1) { STATS.stray++; break; }
    for (const p of pts) { if (!isFinite(p[0]) || !isFinite(p[1])) { STATS.nan++; return; } if (Math.abs(p[0] - W / 2) > W * 6 || Math.abs(p[1] - H / 2) > H * 6) { STATS.wild++; return; } } }
  function fillPoly(g, pts, style, stroke, lw) { if (BUF && pts.parts) { for (const p of pts.parts) fillPoly(g, p, style, stroke, lw); return; }
    if (pts.length < 3) return; checkPoly(g, pts); if (BUF && pts.d !== undefined) { BUF.push({ pts: pts.slice(), style, stroke, lw, d: PIN !== null ? PIN : pts.d - BIAS, seq: SEQ++ }); return; } g.beginPath(); pts.forEach((p, i) => i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1])); g.closePath(); if (style) { g.fillStyle = style; g.fill(); } if (stroke) { g.strokeStyle = stroke; g.lineWidth = lw || 1; g.stroke(); } }
  function strokeSegs(g, segs, style, lw, dash) { if (!segs.length) return; g.beginPath(); segs.forEach(([a, b]) => { g.moveTo(a[0], a[1]); g.lineTo(b[0], b[1]); }); g.setLineDash(dash || []); g.strokeStyle = style; g.lineWidth = lw; g.lineCap = "round"; g.stroke(); g.setLineDash([]); }

  function drawBox(cam, g, b, z0, z1, baseHex, topHex, S) {
    const cs = S.corners(b);
    const faces = [0, 1, 2, 3].map(i => [cs[i], cs[(i + 1) % 4]]).sort((f1, f2) => (cam.depth(f2[0]) + cam.depth(f2[1])) - (cam.depth(f1[0]) + cam.depth(f1[1])));
    for (const [a, c] of faces) if (cam.sees(b.c, a, c)) fillPoly(g, cam.quad(a, c, z0, z1), shade(baseHex, cam.light(a, c)));
    if (z1 < cam.P.h) fillPoly(g, cam.poly(cs, z1, 3), shade(topHex || baseHex, 1.05));
  }
  /** 차(현대차 꼴): 차체(0.25~보닛 높이) + 기운 캐빈(세단은 뒤로 앉고 SUV 는 길고 높다) + 앞 가로 한 줄 램프(심리스 호라이즌)·뒤 빨간 띠 + 바퀴·미러 + 그림자.
   *  model = SPECS 키(아반떼·그랜저·투싼). 치수는 b(OBB) 가 정한다. */
  function drawCar3D(cam, g, b, hex, S, blink, model) {
    const M = (S.SPECS && S.SPECS[model]) || S.SPECS.GRANDEUR, suv = M.shape === "suv", hoodH = M.hoodH, roofH = M.roofH;
    HULL = hullOf(cam, b, roofH + 0.15);
    const u = [Math.cos(b.h), Math.sin(b.h)], v = [-Math.sin(b.h), Math.cos(b.h)];
    const at = (du, dv) => [b.c[0] + u[0] * b.hx * du + v[0] * b.hy * dv, b.c[1] + u[1] * b.hx * du + v[1] * b.hy * dv];
    for (const [du, dv] of [[0.6, 0.86], [0.6, -0.86], [-0.6, 0.86], [-0.6, -0.86]]) drawBox(cam, g, S.obb(at(du, dv), b.h, 0.34, 0.11), 0.0, 0.26, "#15161a", "#1c1d22", S);   // 바퀴 상자는 차체 아래만(위로 솟으면 옆면 위에 검은 판으로 그려졌다)
    fillPoly(g, cam.poly(S.corners(S.obb(b.c, b.h, b.hx + 0.15, b.hy + 0.2)), 0.005, 3), "rgba(0,0,0,.35)");
    // 차체(약간 안으로 기운 어깨): 바닥 폭 그대로, 보닛 높이에서 4% 좁게
    // 바닥 띠(0~0.25 m, 바퀴 사이 어두운 차체 아랫면): 범퍼가 공중에 떠 '판'처럼 보이던 것
    { const lo = S.corners(S.obb(b.c, b.h, b.hx * 0.96, b.hy * 0.93)); BIAS = -0.3; for (let i = 0; i < 4; i++) { const a = lo[i], c = lo[(i + 1) % 4]; if (cam.sees(b.c, a, c)) fillPoly(g, cam.quad(a, c, 0.1, 0.26), shade("#24262c", cam.light(a, c))); } BIAS = 0; }   // 바닥까지 · 뒤로 밀어 바퀴가 늘 위에(바퀴가 파먹혀 보이던 것)(주차선이 차 밑으로 비쳐 차 위에 그려진 듯 보이던 것)
    const cs = S.corners(b), faces = [0, 1, 2, 3].map(i => [cs[i], cs[(i + 1) % 4]]).sort((f1, f2) => (cam.depth(f2[0]) + cam.depth(f2[1])) - (cam.depth(f1[0]) + cam.depth(f1[1])));
    // 앞코·트렁크를 눕힌다(앞 14% · 뒤 7% 안으로): 수직 앞뒤 면이 상자·트럭처럼 보이던 것(2026-10-28). 램프는 그 기운 면 위 높이에 맞춰 붙인다
    const FT = 0.93, RT = 0.96, top = [at(FT, 0.96), at(FT, -0.96), at(-RT, -0.96), at(-RT, 0.96)];
    const duF = z => 1 - (1 - FT) * Math.max(0, z - 0.25) / (hoodH - 0.25), duR = z => -(1 - (1 - RT) * Math.max(0, z - 0.25) / (hoodH - 0.25));
    // 면마다 깊이를 따로 잰다(앞 0 · 오른 1 · 뒤 2 · 왼 3): 붙는 장식은 '자기 면' 깊이에 꽂는다 — 전체 최소 깊이에 꽂으면 번호판이 옆면 위에 떠 보였다
    const bodyP = [], pinF = []; for (const [a, c] of faces) { const i = cs.indexOf(a); if (cam.sees(b.c, a, c)) { const p = cam.quad2(a, c, 0.25, top[i], top[(i + 1) % 4], hoodH); bodyP.push(p); pinF[i] = minD(p) - 0.01; fillPoly(g, p, shade(hex, cam.light(a, c))); } }
    const pinAt = i => { if (BUF && isFinite(pinF[i])) PIN = pinF[i]; else { PIN = null; BIAS = 0.3; } };   // 이 아래는 면 위에 붙는 것: 그 면보다 앞에
    // 옆구리가 보이면 바퀴·아치·문턱 그림자·도어 선(밋밋한 한 장이 '배'처럼 보이던 것, PM 2026-10-28)
    for (const dv of [1, -1]) { if (!cam.sees(b.c, at(1, dv), at(-1, dv))) continue; pinAt(dv === 1 ? 3 : 1); const P3 = pts => cam.proj(cam.clipNear(pts.map(([x, y, z]) => cam.toCam([x, y], z))));
      fillPoly(g, cam.quad2(at(0.98, dv * 1.0), at(-0.98, dv * 1.0), 0.25, at(0.98, dv * 1.01), at(-0.98, dv * 1.01), 0.4), shade(hex, 0.45));
      for (const du of [0.12, -0.42]) fillPoly(g, cam.quad2(at(du, dv * 1.012), at(du - 0.012, dv * 1.012), 0.42, at(du, dv * 1.012), at(du - 0.012, dv * 1.012), hoodH - 0.04), shade(hex, 0.5));
      const rr = 0.36 / b.hx; for (const wc of [0.6, -0.6]) { const arch = [], tire = [], rim = [];
        for (let i = 0; i <= 12; i++) { const t = i / 12 * PI; arch.push([...at(wc + Math.cos(t) * rr * 1.18, dv * 1.015), 0.34 + Math.sin(t) * 0.42]); }
        for (let i = 0; i < 16; i++) { const t = i / 16 * 2 * PI; tire.push([...at(wc + Math.cos(t) * rr, dv * 1.02), 0.34 + Math.sin(t) * 0.34]); rim.push([...at(wc + Math.cos(t) * rr * 0.6, dv * 1.025), 0.34 + Math.sin(t) * 0.2]); }
        { const pa = P3(arch), pt = P3(tire), pm = P3(rim), sv = PIN; if (BUF && pa.length >= 3) PIN = Math.min(sv === null ? Infinity : sv + 0.6, pa.d - 0.3); fillPoly(g, pa, "#0d0e11"); fillPoly(g, pt, "#1b1c20"); fillPoly(g, pm, "#7d8189"); PIN = sv; } } }   // 바퀴는 자기 자리 깊이에(옆면 전체의 가장 가까운 깊이에 꽂으면 앞에 선 카트 위로 그려졌다)
    BIAS = 0; PIN = null;
    if (cam.P.h > hoodH) fillPoly(g, cam.poly(top, hoodH, 3), shade(hex, 1.08));   // 윗면은 카메라보다 낮을 때만(아래에서 올려다본 면이 쐐기처럼 덮던 것)
    // 캐빈: 아래 변(보닛 높이)은 넓고, 위 변(지붕)은 앞뒤로 줄어든다 → 앞유리·뒷유리 경사
    const cab = suv ? { f0: 0.22, r0: -0.98, f1: 0.02, r1: -0.86, w0: 0.9, w1: 0.8 } : { f0: 0.3, r0: -0.72, f1: 0.02, r1: -0.48, w0: 0.88, w1: 0.74 };
    const lo = [at(cab.f0, cab.w0), at(cab.f0, -cab.w0), at(cab.r0, -cab.w0), at(cab.r0, cab.w0)], hi = [at(cab.f1, cab.w1), at(cab.f1, -cab.w1), at(cab.r1, -cab.w1), at(cab.r1, cab.w1)];
    const cfaces = [0, 1, 2, 3].sort((i, j) => (cam.depth(lo[j]) + cam.depth(lo[(j + 1) % 4])) - (cam.depth(lo[i]) + cam.depth(lo[(i + 1) % 4])));
    // 캐빈: 차체 색 틀(기둥·지붕 테) 위에 안으로 들인 유리창. 옆면은 B필러로 창 둘(PM 2026-10-28 "유리창이 안 보인다" — 테 없는 어두운 한 장이라 픽업처럼 보였다)
    for (const i of cfaces) { const a = lo[i], c = lo[(i + 1) % 4], ha = hi[i], hc = hi[(i + 1) % 4]; if (!cam.sees(b.c, a, c)) continue; const L = cam.light(a, c);
      const cp = cam.quad2(a, c, hoodH, ha, hc, roofH); fillPoly(g, cp, shade(hex, L * 0.92)); const pinC = minD(cp) - 0.01;
      const P = (t, f) => { const p0 = [a[0] + (c[0] - a[0]) * t, a[1] + (c[1] - a[1]) * t], p1 = [ha[0] + (hc[0] - ha[0]) * t, ha[1] + (hc[1] - ha[1]) * t]; return [p0[0] + (p1[0] - p0[0]) * f, p0[1] + (p1[1] - p0[1]) * f]; };
      const zf = f => hoodH + (roofH - hoodH) * f, f0 = 0.1, f1 = 0.84, wins = i === 1 || i === 3 ? [[0.07, 0.47], [0.53, 0.93]] : [[0.08, 0.92]];
      if (BUF && isFinite(pinC)) PIN = pinC; else BIAS = 0.3; for (const [t0, t1] of wins) { fillPoly(g, cam.quad2(P(t0, f0), P(t1, f0), zf(f0), P(t0, f1), P(t1, f1), zf(f1)), shade(i === 0 || i === 2 ? "#4d6177" : "#56697e", L * 1.05));
        fillPoly(g, cam.quad2(P(t0, f1 - 0.18), P(t1, f1 - 0.18), zf(f1 - 0.18), P(t0, f1), P(t1, f1), zf(f1)), shade("#8fa3b8", L)); } BIAS = 0; PIN = null; }
    if (cam.P.h > roofH) fillPoly(g, cam.poly(hi, roofH, 3), shade(hex, 1.0));
    // 램프: 앞 = 폭 전체 가로 한 줄(심리스 호라이즌 램프, 아반떼는 두 토막) · 뒤 = 빨간 띠, 비상등이면 양 끝 주황
    const barZ = hoodH - 0.12, segs = model === "AVANTE" ? [[-0.92, -0.3], [0.3, 0.92]] : [[-0.92, 0.92]];
    const seeF = cam.sees(b.c, at(1, -1), at(1, 1)), seeR = cam.sees(b.c, at(-1, 1), at(-1, -1));
    // 얼굴(앞·뒤): 범퍼 띠 · 그릴 · 번호판 — 무늬 없는 한 장이면 가까이서 큰 '판'처럼 보였다(2026-10-28). 기운 면 높이에 맞춰 붙인다
    const face = (front, w0, w1, z0, z1, col) => { const du = front ? duF : duR, o = front ? 0.004 : -0.004; fillPoly(g, cam.quad2(at(du(z0) + o, w0), at(du(z0) + o, w1), z0, at(du(z1) + o, w0), at(du(z1) + o, w1), z1), col); };
    if (seeF) { pinAt(0); face(true, -0.97, 0.97, 0.25, 0.42, shade(hex, 0.62)); face(true, -0.42, 0.42, 0.44, barZ - 0.03, "#16181d"); face(true, -0.17, 0.17, 0.29, 0.38, "#e9ebef"); }
    if (seeR) { pinAt(2); face(false, -0.97, 0.97, 0.25, 0.44, shade(hex, 0.62)); face(false, -0.2, 0.2, 0.47, 0.6, "#e9ebef"); }
    // 램프도 기운 면을 따라(세로 판으로 세우면 면 밖으로 튀어나와 '떠 있는 흰 판'이 됐다) · 폭은 면 폭(0.96) 안
    if (seeF) { pinAt(0); for (const [s0, s1] of segs) face(true, s0 * 0.93, s1 * 0.93, barZ + 0.06, barZ + 0.085, "#f4f6ff");
      for (const sd of [1, -1]) face(true, sd * 0.6, sd * 0.93, barZ - 0.02, barZ + 0.06, blink ? "#ffb340" : "#dfe9ff"); }
    if (seeR) { pinAt(2); face(false, -0.92, 0.92, barZ + 0.03, barZ + 0.08, "#e0342c");
      for (const sd of [1, -1]) face(false, sd * 0.62, sd * 0.93, barZ - 0.03, barZ + 0.08, blink ? "#ffb340" : "#c8221c"); }
    BIAS = 0; PIN = null;
    for (const dv of [1.0, -1.0]) {   // 사이드미러 상자는 뺐다: 몸에서 떨어져 떠 있는 검은·회색 조각으로 보였다(2026-10-28)
      if (blink) fillPoly(g, cam.quad(at(0.3, dv), at(0.45, dv), hoodH - 0.2, hoodH - 0.1), "#ffb340"); }
    HULL = null;
  }
  /** 사이드미러에 비치는 내 차 옆구리(PM 2026-10-26 '더 현실적으로'): 상자 차 대신 실제로 거울에 보이는 것만 — 사이드 실·도어 패널(어깨선 하이라이트)·도어 이음선·손잡이·창 띠(B·C 필러)·뒷바퀴 아치와 타이어·휠·뒤로 돌아간 램프. side = 보는 거울 쪽(+1 오른쪽). */
  function drawOwnSide(cam, g, b, hex, S, blink, model, side) {
    const M = (S.SPECS && S.SPECS[model]) || S.SPECS.GRANDEUR, suv = M.shape === "suv", hoodH = M.hoodH, roofH = M.roofH;
    const u = [Math.cos(b.h), Math.sin(b.h)], v = [-Math.sin(b.h), Math.cos(b.h)], dvS = -side;   // 오른쪽 거울 = 차 오른쪽 면(dv < 0)
    const at = (du, dv) => [b.c[0] + u[0] * b.hx * du + v[0] * b.hy * dv, b.c[1] + u[1] * b.hx * du + v[1] * b.hy * dv];
    const P3 = pts => cam.proj(cam.clipNear(pts.map(([x, y, z]) => cam.toCam([x, y], z))));
    const band = (du0, du1, dv0, z0, dv1, z1, col) => fillPoly(g, cam.quad2(at(du0, dvS * dv0), at(du1, dvS * dv0), z0, at(du0, dvS * dv1), at(du1, dvS * dv1), z1), col);
    const F = 0.98, R = -1.0, cab = suv ? { f0: 0.22, r0: -0.98 } : { f0: 0.3, r0: -0.72 };
    const sh = hoodH - 0.1;   // 어깨선 높이
    fillPoly(g, cam.poly(S.corners(S.obb(b.c, b.h, b.hx + 0.15, b.hy + 0.2)), 0.005, 3), "rgba(0,0,0,.35)");   // 바닥 그림자
    // 뒷면(멀리): 범퍼·빨간 램프 띠 — 거울에서 뒤 모서리가 돌아 보인다
    fillPoly(g, cam.quad(at(R, -0.92), at(R, 0.92), 0.25, hoodH), shade(hex, 0.72)); fillPoly(g, cam.quad(at(R, -0.92), at(R, 0.92), hoodH - 0.1, hoodH - 0.03), "#e0342c");
    // 옆면: 실(안으로 들어감) → 도어(바깥으로 벌어짐, 아래 어둡고 위 밝게) → 어깨선 → 창 띠(안으로 기움)
    band(F, R, 0.96, 0.22, 1.0, 0.42, shade(hex, 0.5));
    band(F, R, 1.0, 0.42, 1.02, 0.62, shade(hex, 0.78)); band(F, R, 1.02, 0.62, 1.035, sh - 0.08, shade(hex, 0.96)); band(F, R, 1.035, sh - 0.08, 1.035, sh, shade(hex, 1.22));
    band(F, R, 1.035, sh, 1.0, hoodH, shade(hex, 1.0));
    band(F, R, 1.0, 0.405, 1.0, 0.425, shade(hex, 0.35));   // 실 몰딩 선
    // 도어 이음선 둘(앞문 뒤 · 뒷문 뒤)과 뒷문 손잡이
    for (const du of [0.08, cab.r0 + 0.02]) band(du, du - 0.014, 1.04, 0.44, 1.04, sh - 0.02, shade(hex, 0.45));
    band(-0.22, -0.4, 1.045, sh - 0.3, 1.045, sh - 0.24, shade(hex, 0.6)); band(-0.22, -0.4, 1.05, sh - 0.3, 1.05, sh - 0.285, shade(hex, 1.3));
    // 창 띠: 어깨선 위 유리 + B 필러 + C 필러(뒤로 기움), 세단은 트렁크 뒤로 유리가 없다
    const g0 = Math.min(F, cab.f0 + 0.04), g1 = cab.r0; band(g0, g1, 1.0, hoodH, 0.94, roofH - 0.02, "#1b2633");
    fillPoly(g, cam.quad2(at(g0 - 0.02, dvS * 1.0), at(g0 + 0.02, dvS * 1.0), hoodH, at(g0 - 0.03, dvS * 0.95), at(g0 + 0.01, dvS * 0.95), roofH - 0.02, 1), "#0e1116");
    const bp = (cab.f0 + cab.r0) / 2 - 0.06; band(bp + 0.02, bp - 0.02, 1.005, hoodH, 0.95, roofH - 0.02, "#0e1116");
    fillPoly(g, cam.quad2(at(g1 + 0.12, dvS * 1.0), at(g1, dvS * 1.0), hoodH, at(g1 + 0.02, dvS * 0.95), at(g1 - 0.06, dvS * 0.95), roofH - 0.02), shade(hex, 0.85));
    band(F, R, 0.94, roofH - 0.02, 0.9, roofH, shade(hex, 1.1));   // 지붕 모서리
    // 뒷바퀴: 아치(어두운 구멍) → 타이어 → 휠
    const rr = 0.36 / b.hx, zc = 0.34, arch = [], tire = [], rim = [];
    for (let i = 0; i <= 14; i++) { const t = i / 14 * PI; arch.push([...at(-0.6 + Math.cos(t) * rr * 1.15, dvS * 1.01), zc + Math.sin(t) * 0.36 * 1.15]); }
    arch.push([...at(-0.6 - rr * 1.15, dvS * 1.01), 0.12]); arch.push([...at(-0.6 + rr * 1.15, dvS * 1.01), 0.12]);
    for (let i = 0; i < 20; i++) { const t = i / 20 * 2 * PI; tire.push([...at(-0.6 + Math.cos(t) * rr, dvS * 0.985), zc + Math.sin(t) * 0.34]); rim.push([...at(-0.6 + Math.cos(t) * rr * 0.62, dvS * 0.99), zc + Math.sin(t) * 0.34 * 0.62]); }
    fillPoly(g, P3(arch), "#101114"); fillPoly(g, P3(tire), "#1c1d22"); fillPoly(g, P3(rim), "#8d9199"); fillPoly(g, P3(rim.map((p, i) => i % 2 ? p : [p[0], p[1], zc + (p[2] - zc) * 0.3])), "#5c6068");
    // 옆 램프(뒤쪽 모서리, 비상등이면 주황) · 뒤 범퍼 아래 어둡게
    fillPoly(g, cam.quad(at(R + 0.02, dvS * 1.0), at(R + 0.14, dvS * 1.0), hoodH - 0.14, hoodH - 0.02), blink ? "#ffb340" : "#c8221c");
    if (blink) fillPoly(g, cam.quad(at(0.3, dvS * 1.04), at(0.45, dvS * 1.04), hoodH - 0.2, hoodH - 0.1), "#ffb340");
  }
  function drawPillar(cam, g, b, S) {
    drawBox(cam, g, b, 0.0, 2.6, "#9a978f", "#a7a49c", S);
    const cs = S.corners(b);
    for (let i = 0; i < 4; i++) { const a = cs[i], c = cs[(i + 1) % 4]; if (!cam.sees(b.c, a, c)) continue;
      { const sv = BUF; BUF = null; const fp = cam.quad(a, c, 0, 2.6); BUF = sv; const m = minD(fp); if (BUF && isFinite(m)) PIN = m - 0.01; else BIAS = 0.2; }   // 띠·줄무늬는 그 면 깊이에 꽂고 넣은 순서대로(줄무늬가 띠 뒤로 숨던 것)
      fillPoly(g, cam.quad(a, c, 0.25, 1.05), shade("#f0c020", cam.light(a, c)));
      for (let k = 0; k < 3; k++) { const t0 = k / 3 + 0.08, t1 = k / 3 + 0.2; const p0 = [a[0] + (c[0] - a[0]) * t0, a[1] + (c[1] - a[1]) * t0], p1 = [a[0] + (c[0] - a[0]) * t1, a[1] + (c[1] - a[1]) * t1];
        fillPoly(g, cam.quad(p0, p1, 0.25, 1.05), shade("#15151a", cam.light(a, c))); }
    }
    BIAS = 0; PIN = null;
  }
  function drawWall(cam, g, o, S) {
    if (o.label === "연석") { drawBox(cam, g, o.b, 0.0, 0.15, "#5d5f66", "#6a6c73", S); return; }
    drawBox(cam, g, o.b, 0.0, 2.6, "#86847d", "#8f8d86", S);
    const cs = S.corners(o.b); BIAS = 0.2; for (let i = 0; i < 4; i++) { const a = cs[i], c = cs[(i + 1) % 4]; if (cam.sees(o.b.c, a, c)) fillPoly(g, cam.quad(a, c, 0.45, 0.6), shade("#e8b92a", cam.light(a, c) * 0.9)); } BIAS = 0;
  }
  /** 돌발 인물·카트(PM 2026-10-27 "글로만 말고 마인크래프트 사람처럼이라도"): 머리·몸통·팔 둘·다리 둘 상자, 걷는 동안 팔다리가 번갈아 흔들린다. 카트 = 바구니 + 손잡이 + 바퀴 */
  const HZI = {};
  /** 동작 사진 한 칸(sim.js hazPic · hazFrame): 발 (x, y) · 1 m = s 화소. 3D 를 못 쓰는 기기의 카메라와 어라운드뷰가 같이 쓴다. 사진이 아직 없으면 false */
  function hazSprite(g, hz, S, x, y, s, left) {
    const I = S.hazPic(hz.type); let im = HZI[I.k]; if (!im) { if (typeof Image === "undefined") return false; im = HZI[I.k] = new Image(); im.onload = () => { im.ok = true; }; im.src = PVB + "../preview/3d/h_" + I.k + ".webp"; } if (!im.ok) return false;
    const cw = im.width / 5, ch = im.height / I.rows, h = ch / I.px * s, w = cw / I.px * s, n = S.hazFrame(hz); g.save(); g.fillStyle = "rgba(0,0,0,.28)"; g.beginPath(); g.ellipse(x, y, I.sw * 0.6 * s, h * 0.035, 0, 0, 7); g.fill();
    g.translate(x, y - h + I.pad / I.px * s); if (left && (I.k === "cart" || n < 6 || n > 9)) g.scale(-1, 1); g.imageSmoothingQuality = "high"; g.drawImage(im, n % 5 * cw, Math.floor(n / 5) * ch, cw, ch, -w / 2, 0, w, h); g.restore(); return true;
  }
  function hazPhoto(cam, g, hz, S) {
    const lo = cam.toCam(hz.pos, 0), hi = cam.toCam(hz.pos, 1.7); if (lo[2] < 0.3 || hi[2] < 0.3) return true;
    const a = cam.toScreen(lo), b = cam.toScreen(hi); flushBuf(g); return hazSprite(g, hz, S, a[0], a[1], (a[1] - b[1]) / 1.7, cam.toCam([hz.pos[0] + hz.vel[0], hz.pos[1] + hz.vel[1]], 0)[0] < lo[0]);
  }
  function drawHazard3D(cam, g, hz, pose, S) {
    if (hazPhoto(cam, g, hz, S)) return;
    const r = hz.r, h = hz.height, c = hz.pos, face = pose.h + PI / 2;
    const moving = !hz.wasStopped || (hz.pauseLeft !== undefined && hz.pauseLeft <= 0), sw = moving ? Math.sin(performance.now() / 150) * 0.32 : 0;
    const u = [Math.cos(face), Math.sin(face)], v = [-Math.sin(face), Math.cos(face)];
    const at = (dx, dy) => [c[0] + u[0] * dx + v[0] * dy, c[1] + u[1] * dx + v[1] * dy];
    { const ring = []; for (let k = 0; k < 12; k++) { const a = k / 12 * 2 * PI; ring.push([c[0] + Math.cos(a) * r * 1.1, c[1] + Math.sin(a) * r * 0.9]); } fillPoly(g, cam.poly(ring, 0.005, 1), "rgba(0,0,0,.28)"); }   // 둥근 그림자(네모 판이 '받침대'처럼 보이던 것)
    if (hz.type === "cart") {
      // 바구니 = 바닥판 + 얇은 철망 벽 넷(속이 보이게, 반투명) — 통짜 상자는 쓰레기통처럼 보였다(2026-10-28)
      drawBox(cam, g, S.obb(c, face, 0.45, 0.3), 0.3, 0.34, "#8d9099", "#a2a5ad", S);
      // 철망: 세로 살(앞뒤 4줄 · 옆 3줄) + 가운데 가로대 — 사이로 뒤가 보여 바구니로 읽힌다(통짜 판은 쓰레기통 같았다)
      const bar = (x, y, z0, z1, w) => drawBox(cam, g, S.obb(at(x, y), face, w, w), z0, z1, "#aeb2ba", "#cfd2d8", S);
      for (const x of [-0.43, -0.15, 0.15, 0.43]) for (const y of [0.28, -0.28]) bar(x, y, 0.34, 0.92, 0.015);
      for (const y of [-0.1, 0.1]) for (const x of [0.43, -0.43]) bar(x, y, 0.34, 0.92, 0.015);
      for (const z of [0.6]) { for (const y of [0.28, -0.28]) drawBox(cam, g, S.obb(at(0, y), face, 0.45, 0.012), z, z + 0.025, "#aeb2ba", "#cfd2d8", S); for (const x of [0.43, -0.43]) drawBox(cam, g, S.obb(at(x, 0), face, 0.012, 0.3), z, z + 0.025, "#aeb2ba", "#cfd2d8", S); }
      for (const [dx, dy, hx, hy] of [[0.43, 0, 0.025, 0.31], [-0.43, 0, 0.025, 0.31], [0, 0.29, 0.46, 0.025], [0, -0.29, 0.46, 0.025]]) drawBox(cam, g, S.obb(at(dx, dy), face, hx, hy), 0.9, 0.95, "#c9ccd3", "#e3e5ea", S);   // 윗테
      for (const [dx, dy] of [[0.36, 0.24], [0.36, -0.24], [-0.36, 0.24], [-0.36, -0.24]]) { drawBox(cam, g, S.obb(at(dx, dy), face, 0.05, 0.05), 0.0, 0.14, "#1f2126", "#2a2d33", S); drawBox(cam, g, S.obb(at(dx, dy), face, 0.025, 0.025), 0.14, 0.3, "#8d9099", "#a2a5ad", S); }   // 바퀴 + 다리(바구니가 바퀴 위에 떠 보이던 것)
      drawBox(cam, g, S.obb(at(-0.43, 0), face, 0.05, 0.3), 0.9, 0.99, "#d8362f", "#e24a43", S);   // 손잡이 = 바구니 뒤 윗모서리에 붙임              // 손잡이
      return; }
    const kid = hz.type === "child", skin = "#e9b58f", shirt = kid ? "#f2c94c" : "#3b6fd1", pants = kid ? "#5a7bd1" : "#2c3140", shoe = "#1a1c22", hair = kid ? "#4a3328" : "#2b211c";
    // 옆에서 보면 다리가 겹쳐 한 기둥처럼 보였다: 보폭을 키우고(서 있어도 한 발 앞), 팔은 몸통 앞뒤로 흔들어 옆에서도 보이게(2026-10-28)
    const lw = r * 0.26, legH = h * 0.47, legX = r * 0.42, st = moving ? sw * 0.9 : 0.12, arm = moving ? -sw * 0.8 : -0.08;
    drawBox(cam, g, S.obb(at(st, legX), face, lw, lw), 0.0, legH, pants, pants, S); drawBox(cam, g, S.obb(at(-st, -legX), face, lw, lw), 0.0, legH, pants, pants, S);   // 다리
    drawBox(cam, g, S.obb(at(st + 0.03, legX), face, lw * 1.3, lw * 1.1), 0.0, 0.07, shoe, shoe, S); drawBox(cam, g, S.obb(at(-st + 0.03, -legX), face, lw * 1.3, lw * 1.1), 0.0, 0.07, shoe, shoe, S);
    drawBox(cam, g, S.obb(c, face, r * 0.55, r * 1.0), legH, h * 0.85, shirt, shirt, S);                                                                  // 몸통
    const armX = r * 1.0 + lw * 0.7;
    for (const sd of [1, -1]) { const ab = S.obb(at(arm * sd, armX * sd), face, lw * 0.85, lw * 0.85); drawBox(cam, g, ab, h * 0.5, h * 0.66, skin, skin, S); drawBox(cam, g, ab, h * 0.66, h * 0.84, shirt, shirt, S); }   // 팔: 아래팔은 살색(셔츠색이면 몸통에 묻혀 팔이 없어 보였다)
    drawBox(cam, g, S.obb(c, face, r * 0.5, r * 0.5), h * 0.85, h, skin, skin, S);                                                                        // 머리
    drawBox(cam, g, S.obb(c, face, r * 0.52, r * 0.52), h * 0.97, h + 0.03, hair, hair, S);                                                               // 머리카락
  }

  /** 장면: 바닥·천장·주차선·장애물·돌발 (+ 내 차 옆구리). 모든 카메라가 같이 쓴다 */
  function drawScene(cam, g, W, H, S, spec, snap, sc, opts) {
    const env = sc.env || "underground", under = env === "underground", night = env === "night", rain = env === "rain", P = cam.P;
    if (under) { g.fillStyle = "#2a2b2f"; g.fillRect(0, 0, W, H); }
    else { const sky = g.createLinearGradient(0, 0, 0, H * 0.55); if (night) { sky.addColorStop(0, "#070a14"); sky.addColorStop(1, "#1a2235"); } else if (rain) { sky.addColorStop(0, "#4a5058"); sky.addColorStop(1, "#8a9099"); } else { sky.addColorStop(0, "#5f7fa8"); sky.addColorStop(1, "#b9c6d6"); } g.fillStyle = sky; g.fillRect(0, 0, W, H); }
    const B = sc.bounds, big = S.obb(B.c, 0, B.hx + 14, B.hy + 14);
    fillPoly(g, cam.poly(S.corners(big), 0, 10), under ? "#3a3b40" : night ? "#1f2126" : rain ? "#33363c" : "#4b4d52");
    if (night || rain) {   // 가로등 불빛 웅덩이(밤) · 젖은 바닥 반사(비): 바닥 위 큰 원 몇 개
      for (const [lx, ly] of [[B.c[0] - B.hx, B.c[1] + B.hy + 1], [B.c[0] + B.hx, B.c[1] + B.hy + 1], [B.c[0], B.c[1] - B.hy - 1]]) {
        const pts = cam.poly(S.corners(S.obb([lx, ly], 0, 3.2, 3.2)), 0.002, 8); if (!pts.length) continue;
        fillPoly(g, pts, night ? "rgba(255,214,150,.13)" : "rgba(200,210,230,.10)"); } }
    const hz0 = cam.toScreen([0, (0 - P.h) * Math.cos(P.pitch) + 60 * Math.sin(P.pitch), 60 * Math.cos(P.pitch) - (0 - P.h) * Math.sin(P.pitch)])[1];
    const grd = g.createLinearGradient(0, hz0, 0, H); grd.addColorStop(0, under ? "rgba(20,20,24,.55)" : "rgba(120,130,150,.35)"); grd.addColorStop(0.5, "rgba(0,0,0,0)"); grd.addColorStop(1, "rgba(0,0,0,.25)");
    g.fillStyle = grd; g.fillRect(0, Math.max(0, hz0), W, H - Math.max(0, hz0));
    if (under) {
      fillPoly(g, cam.poly(S.corners(big), 2.7, 10), "#4a4b50");
      const x0 = Math.floor((B.c[0] - B.hx - 10) / 5) * 5, x1 = B.c[0] + B.hx + 10;
      for (let x = x0; x <= x1; x += 5) for (let y = Math.floor(B.c[1] - B.hy - 8); y <= B.c[1] + B.hy + 8; y += 6) {
        const pts = cam.poly(S.corners(S.obb([x, y + 3], 0, 0.15, 1.3)), 2.62, 2); fillPoly(g, pts, "#f4f1d8");
        if (pts.length) { const cx = pts.reduce((s, p) => s + p[0], 0) / pts.length, cy = pts.reduce((s, p) => s + p[1], 0) / pts.length; const gl = g.createRadialGradient(cx, cy, 2, cx, cy, 60); gl.addColorStop(0, "rgba(255,250,210,.35)"); gl.addColorStop(1, "rgba(255,250,210,0)"); g.fillStyle = gl; g.fillRect(cx - 60, cy - 60, 120, 120); }
      }
    }
    const lineBand = (a, b, w) => { const dx = b[0] - a[0], dy = b[1] - a[1], L = Math.hypot(dx, dy) || 1, nx = -dy / L * w / 2, ny = dx / L * w / 2; return [[a[0] + nx, a[1] + ny], [b[0] + nx, b[1] + ny], [b[0] - nx, b[1] - ny], [a[0] - nx, a[1] - ny]]; };
    const drawSlotLines = (b, col, longOnly) => { const cs = S.corners(b); for (let i = 0; i < 4; i++) { if (longOnly && i % 2 === 0) continue; const p = cs[i], q = cs[(i + 1) % 4], n = Math.max(1, Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / 0.4));   // 0.4 m 조각: 카메라 밑을 지나는 긴 선이 잘리며 '서 있는 지느러미'가 되던 것
      for (let k = 0; k < n; k++) { const t0 = k / n, t1 = (k + 1) / n, ip = t => [p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t]; fillPoly(g, cam.poly(lineBand(ip(t0), ip(t1), 0.12), 0.003, 2), col); } } };
    sc.marks.forEach(m => drawSlotLines(m, night ? "rgba(235,235,230,.4)" : "rgba(235,235,230,.55)", sc.kind === "angled"));   // 사선 칸은 칸 사이 긴 선만(네모를 다 그리면 톱니처럼 겹쳤다)
    if (snap.phase === "PARKED") fillPoly(g, cam.poly(S.corners(sc.slot), 0.002, 4), "rgba(58,209,124,.25)");
    drawSlotLines(sc.slot, "rgba(250,250,245,.95)");
    { const u = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)], c = [sc.slot.c[0] + u[0] * (sc.slot.hx * 0.4), sc.slot.c[1] + u[1] * (sc.slot.hx * 0.4)]; fillPoly(g, cam.poly(S.corners(S.obb(c, sc.slot.h, 0.35, 0.25)), 0.004, 8), "rgba(58,209,124,.55)"); }
    const objs = sc.obs.slice().sort((a, b) => cam.depth(b.b.c) - cam.depth(a.b.c));
    // 렌즈가 다른 차에 맞닿으면(35 cm 안) 그 차는 그리지 않고 화면을 그 차 면으로 덮는다 — 카메라가 차 모양 안쪽에 들어가 찢어진 다각형이 나오던 것(PM 2026-10-28)
    let touch = null; BUF = [];
    for (const o of objs) { if (o.car && S.distPoint(o.b, cam.c) < 0.2) { touch = o; continue; } if (o.car) drawCar3D(cam, g, o.b, o.color || "#8a8d94", S, false, o.model); else if (o.label === "기둥") drawPillar(cam, g, o.b, S); else drawWall(cam, g, o, S); }
    if (snap.hazard) drawHazard3D(cam, g, snap.hazard, snap.pose, S);
    flushBuf(g); if (touch) { const hex = touch.color || "#8a8d94", tg = g.createLinearGradient(0, 0, W * 0.3, H); tg.addColorStop(0, shade(hex, 0.7)); tg.addColorStop(0.55, shade(hex, 0.45)); tg.addColorStop(1, shade(hex, 0.3)); g.fillStyle = tg; g.fillRect(0, 0, W, H);
      const hl = g.createLinearGradient(0, H * 0.2, 0, H * 0.5); hl.addColorStop(0, "rgba(255,255,255,0)"); hl.addColorStop(0.5, "rgba(255,255,255,.12)"); hl.addColorStop(1, "rgba(255,255,255,0)"); g.fillStyle = hl; g.fillRect(0, H * 0.2, W, H * 0.3); }
    if (opts.ownSide) drawOwnSide(cam, g, snap.body, OWN2D[PAINT.key], S, opts.blink, spec.key, opts.ownSide); else if (opts.ownBody) drawCar3D(cam, g, snap.body, OWN2D[PAINT.key], S, opts.blink, spec.key);
  }

  /** 비: 렌즈에 맺힌 빗줄기(프레임마다 다른 자리 → 움직이는 느낌) + 흐림 */
  function drawRain(g, W, H) { g.save(); g.strokeStyle = "rgba(220,230,245,.35)"; g.lineWidth = Math.max(1, W / 600); g.beginPath();
    for (let i = 0; i < 70; i++) { const x = Math.random() * W, y = Math.random() * H, L = H * (0.02 + Math.random() * 0.05); g.moveTo(x, y); g.lineTo(x - L * 0.15, y + L); } g.stroke();
    g.fillStyle = "rgba(150,165,190,.08)"; g.fillRect(0, 0, W, H); g.restore(); }
  /** 밤: 전체를 어둡게 + 카메라 노출 보정 느낌의 노이즈 */
  function drawNight(g, W, H) { g.fillStyle = "rgba(5,8,16,.28)"; g.fillRect(0, 0, W, H); }

  /** 8방향 주차 거리 센서(현대 PDW): 앞 3 · 뒤 3 · 옆 2 자리에서 가장 가까운 장애물·사람까지 거리(m). 호 그리기·소리·진동이 같이 쓴다 */
  function sensors(S, spec, snap, sc) {
    const b = snap.body, u = [Math.cos(b.h), Math.sin(b.h)], v = [-Math.sin(b.h), Math.cos(b.h)];
    const at = (du, dv) => [b.c[0] + u[0] * b.hx * du + v[0] * b.hy * dv, b.c[1] + u[1] * b.hx * du + v[1] * b.hy * dv];
    const spots = [["FL", 1, 0.7], ["F", 1, 0], ["FR", 1, -0.7], ["RL", -1, 0.7], ["R", -1, 0], ["RR", -1, -0.7], ["L", 0, 1], ["Rt", 0, -1]];
    return spots.map(([k, du, dv]) => { const p = at(du, dv); let d = 9;
      for (const o of sc.obs) d = Math.min(d, S.distPoint(o.b, p));
      if (snap.hazard) d = Math.min(d, Math.max(0, Math.hypot(snap.hazard.pos[0] - p[0], snap.hazard.pos[1] - p[1]) - snap.hazard.r));
      if (du === 0 && d >= 0.3) d = 9;   // 측방은 30 cm 안만(기아 KA4 2026 설명서: 측방 센서는 30 cm 이내 연속음, 그 밖은 표시만 — 리서치 2026-10-27)
      return { k, p, d, du, dv }; });
  }
  const pdwLevel = d => d < 0.3 ? 3 : d < 0.6 ? 2 : d < 1.2 ? 1 : 0;
  const PDW_COL = ["rgba(255,255,255,.10)", "#ffd228", "#ff8c2b", "#ff4d4d"];

  /** 후방/전방 카메라 화면 전체(가이드라인·거리 표시·범퍼·비네트·노이즈) */
  // 후방 각도(PM 2026-12-24 "너무 아래쪽"): 화면 아래 끝이 빨간 선(0.5 m)에 걸리는 만큼만 숙인다. 돌발이 나오면 사람이 머리까지 보이게 부드럽게 든다
  let camLift = 0;
  function drawCamera(g, W, H, S, spec, snap, sc, steer, opts) {
    camLift += ((snap.hazard ? 1 : 0) - camLift) * 0.2; if (camLift < 0.005) camLift = 0;
    const rev = snap.reverse, pose = snap.pose, look = opts.look && (opts.look.yaw || opts.look.pitch) ? opts.look : null, P0 = G3() ? (rev ? flat3(REAR, 124, Math.max(14, 65 - Math.atan(Math.tan(62 * PI / 180) * H / W) * 180 / PI) - 9 * camLift) : front3(W, H, spec)) : rev ? REAR : FRONT;
    const P = look ? Object.assign({}, P0, { pitch: P0.pitch + rad(look.pitch) }) : P0;   // look = 화면을 끌어 돌린 고개(도): yaw + 왼쪽 · pitch + 아래
    const lean = P.driver && look ? Math.min(1, Math.max(0, -look.yaw - 10) / 60) : 0, ey = P.driver ? eye(spec, pose) : null, pos = P.driver ? [ey[0] + Math.cos(pose.h) * 0.45 * lean + Math.sin(pose.h) * 0.75 * lean, ey[1] + Math.sin(pose.h) * 0.45 * lean - Math.cos(pose.h) * 0.75 * lean]   /* 오른쪽을 볼 때 몸을 기울인다: 앞유리와 기둥이 칸을 가리지 않게 */ : S.bumper(spec, pose, rev), cam = new Camera(S, pos, (rev ? pose.h + PI : pose.h) + (look ? rad(look.yaw) : 0), P, W, H);
    scene3(cam, g, W, H, S, spec, snap, sc, { ownBody: !!P.driver, driver: !!P.driver });
    // 가이드는 바닥에 그린 선이라 벽·차를 만나면 거기서 끊는다(벽에 칠한 것처럼 보이던 것, 2026-10-28)
    // 카메라에서 바닥점까지 시선이 장애물 상자를 지나면 그 점도 가려진다(차 옆 바닥을 지나는 선이 차 몸통 위에 그려지던 것, 에뮬레이터 2026-11-03)
    const sight = (b, p) => { const c = Math.cos(b.h), s = Math.sin(b.h), L = q => [(q[0] - b.c[0]) * c + (q[1] - b.c[1]) * s, -(q[0] - b.c[0]) * s + (q[1] - b.c[1]) * c];
      const u = L(pos), v = L(p); let t0 = 0, t1 = 0.98;
      for (const [i, h] of [[0, b.hx], [1, b.hy]]) { const d = v[i] - u[i]; if (Math.abs(d) < 1e-9) { if (Math.abs(u[i]) > h) return false; continue; }
        let a = (-h - u[i]) / d, e = (h - u[i]) / d; if (a > e) [a, e] = [e, a]; t0 = Math.max(t0, a); t1 = Math.min(t1, e); if (t0 > t1) return false; }
      return true; };
    const blocked = p => sc.obs.some(o => o.label !== "연석" && (S.distPoint(o.b, p) < 0.01 || sight(o.b, p)));   // 낮은 연석은 바닥선을 가리지 않는다
    const hitOn = (p, q) => { const n = Math.max(1, Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / 0.05)); for (let i = 1; i <= n; i++) { const t = i / n, r = [p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t]; if (blocked(r)) return r; } return null; };
    const cut = pts => { for (let k = 1; k < pts.length; k++) { const h = hitOn(pts[k - 1], pts[k]); if (h) return [...pts.slice(0, k), h]; } return pts; };
    const pr = (st, range, n, col, lw, dash) => { const [L, R] = S.path(spec, pose, st, rev, range, n); const a = cam.path(cut(L), 0.01), b = cam.path(cut(R), 0.01); for (const q of [a, b]) strokeSegs(g, q, "rgba(10,12,16,.6)", lw + W / 320); for (const q of [a, b]) strokeSegs(g, q, col, lw, dash); };   /* 밝은 바닥에서도 보이게 어두운 테 */
    const camPx = small => { const cw = g.canvas.clientWidth || W; return Math.round((cw >= 1000 ? 40 : small) * W / cw); };   // 카메라 위 글자도 24 · 30 · 40 만(R15)
    if (opts.stopMark && opts.stopMark.h === undefined /* h 가 있으면 뒷바퀴 자리: 앞 화면에는 안 보인다 */) { const m = opts.stopMark, ahead = P.driver ? (m.x - S.bumper(spec, pose, false)[0]) * Math.cos(pose.h) : 9;
      // 운전석에서는 범퍼 앞 바닥이 보닛에 가려, 바닥에 그은 선은 1.3~2 m 남았는데도 보닛에 닿아 보였다(PM 2026-12-28 "실제로는 훨씬 더 가야 한다").
      // 4 m 안에서는 선을 서서히 올려, 범퍼가 닿는 순간 화면에서도 보닛 끝에 닿게 한다. 높이는 차마다 보닛 끝이 보이는 자리를 재어 정했다
      const z = P.driver ? STOP_Z[spec.key] * Math.max(0, Math.min(1, 1 - ahead / 4)) : 0.01, segs = cam.path([[m.x, m.y - 2.6], [m.x, m.y + 2.6]], Math.max(0.01, z)); strokeSegs(g, segs, "rgba(10,12,16,.7)", W / 50); strokeSegs(g, segs, "#00E074", W / 70);
      if (segs.length) { let x0 = 1e9, x1 = -1e9, y = 0, n = 0; for (const sg of segs) for (const p of sg) { x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]); y += p[1]; n++; } const cx = Math.max(W * 0.2, Math.min(W * 0.6, (x0 + x1) / 2)), cy = y / n - W / 60; if (y / n < H && x1 > 0 && x0 < W) { g.font   /* 선이 화면에 보일 때만 글자를 쓴다: 반쯤 잘리거나 선 없이 글자만 남지 않게 */  = `700 ${camPx(30)}px 'Asta Sans', system-ui, sans-serif`; g.textAlign = "center"; g.lineJoin = "round"; g.lineWidth = Math.max(4, W / 200); g.strokeStyle = "rgba(10,12,16,.8)"; g.strokeText("여기서 멈춰요", cx, cy); g.fillStyle = "#00E074"; g.fillText("여기서 멈춰요", cx, cy); g.textAlign = "left"; } } }
    if (opts.guide !== false && rev) {
      pr(0, 3.0, 2, "rgba(80,170,255,.95)", W / 320, [W / 90, W / 140]); pr(steer, 2.5, 30, "#ffd228", W / 120); pr(steer, 0.5, 6, "#ff4d4d", W / 120);
      const [a, b] = rev ? S.rearCorners(spec, pose) : S.frontCorners(spec, pose), dir = rev ? -1 : 1;
      g.font = `700 ${camPx(30)}px 'Asta Sans', system-ui, sans-serif`; g.fillStyle = "rgba(255,255,255,.92)";
      // 거리 글자는 가로선 바깥 끝에 둔다: 가운데에 두면 휘는 노란 선과 겹친다(외부 평가 10차). 세 글자는 같은 쪽, 노란 선이 지나는 쪽은 피한다
      const px = camPx(30), yel = []; for (const s of S.path(spec, pose, steer, rev, 2.5, 60)) for (const sg of cam.path(cut(s), 0.01)) for (const p of sg) yel.push(p); const rows = [];
      for (const d of [0.5, 1.0, 2.3]) { const bk = [Math.cos(pose.h) * d * dir, Math.sin(pose.h) * d * dir]; { const m = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2]; if (hitOn(m, [m[0] + bk[0], m[1] + bk[1]])) continue; } const segs = cam.path([[a[0] + bk[0], a[1] + bk[1]], [b[0] + bk[0], b[1] + bk[1]]], 0.01);
        strokeSegs(g, segs, "rgba(10,12,16,.6)", W / 480 + W / 320); strokeSegs(g, segs, "rgba(255,255,255,.95)", W / 480); if (!segs.length || opts.noDist) continue; const p = segs[0][0], e = segs[0][segs[0].length - 1], [l, r] = p[0] < e[0] ? [p, e] : [e, p], w = g.measureText(d + " m").width; rows.push({ t: d + " m", w, at: [[l[0] - px * 0.9 - w, l[1]], [r[0] + px * 0.9, r[1]]] }); }
      const clear = (q, w) => q[0] >= 8 && q[0] + w <= W - 8 && q[1] <= H - 6 && !yel.some(p => p[0] > q[0] - W / 90 && p[0] < q[0] + w + W / 90 && p[1] > q[1] - px * 0.85 - W / 90 && p[1] < q[1] + W / 90);
      const sd = rows.filter(o => clear(o.at[0], o.w)).length >= rows.filter(o => clear(o.at[1], o.w)).length ? 0 : 1; g.lineJoin = "round"; g.lineWidth = Math.max(3, W / 260); g.strokeStyle = "rgba(10,12,16,.75)";
      for (const o of rows) { const q = [o.at[sd], o.at[1 - sd]].find(x => clear(x, o.w)); if (q) { g.strokeText(o.t, q[0], q[1]); g.fillText(o.t, q[0], q[1]); } }   // 글자 테두리: 흰 주차선 위에서도 읽히게
    }
    if (sc.env === "rain") drawRain(g, W, H); if (sc.env === "night") drawNight(g, W, H);
    const vg = g.createRadialGradient(W / 2, H / 2, H * 0.45, W / 2, H / 2, H * 0.95); vg.addColorStop(0, "rgba(0,0,0,0)"); vg.addColorStop(1, "rgba(0,0,0,.20)"); g.fillStyle = vg; g.fillRect(0, 0, W, H);
    g.globalAlpha = 0.025; g.fillStyle = noise(g); g.fillRect(0, 0, W, H); g.globalAlpha = 1;
  }

  /** 사이드미러(side: -1 왼쪽, +1 오른쪽): A필러 옆에서 뒤를 본다. 내 차 옆구리가 안쪽에 보이고, 거울상. */
  /** 거울 맞추기의 체크: 뒷바퀴 가운데와 통로 쪽 주차선이 정말 거울 안에 그려지는지 같은 카메라로 옮겨 본다(각도 어림은 그림과 달랐다, 외부 평가 21차) */
  function mirrorSees(W, H, S, spec, pose, sc, side, pitchDeg, yawDeg) {
    const h = pose.h, rx = Math.sin(h), ry = -Math.cos(h), ahead = spec.wheelbase * 0.62, lat = (spec.width / 2 + 0.52) * side;
    const cam = new Camera(S, [pose.x + Math.cos(h) * ahead + rx * lat, pose.y + Math.sin(h) * ahead + ry * lat], h + PI + side * rad(yawDeg - 12), flat3(Object.assign({}, SIDE, { pitch: rad(pitchDeg) }), 70), W, H);
    const at = (p, z) => { const c = cam.toCam(p, z); if (c[2] <= cam.P.near) return null; const q = cam.toScreen(c); return q[0] >= 0 && q[0] <= W && q[1] >= 0 && q[1] <= H ? q : null; };
    const w2 = spec.width / 2 * side, wq = at([pose.x + rx * w2, pose.y + ry * w2], 0.33), wheel = !!wq && wq[0] > W * 0.02 && wq[0] < W * 0.98; let len = 0;   /* 가장자리에 조각만 남으면 보인다고 하지 않는다 */
    for (const m of [sc.slot, ...sc.marks]) { const e = S.corners(m).map(p => [p, Math.abs((p[0] - pose.x) * rx + (p[1] - pose.y) * ry)]).sort((a, b) => a[1] - b[1]).slice(0, 2).map(x => x[0]); let last = null;
      for (let k = 0; k <= 20; k++) { const q = at([e[0][0] + (e[1][0] - e[0][0]) * k / 20, e[0][1] + (e[1][1] - e[0][1]) * k / 20], 0); if (q && last) len += Math.hypot(q[0] - last[0], q[1] - last[1]); last = q; } }
    return { wheel, line: len > W * 0.1 }; }
  function drawMirror(g, W, H, S, spec, snap, sc, side, opts) {
    const pose = snap.pose, h = pose.h;
    const ahead = spec.wheelbase * 0.62, lat = (spec.width / 2 + 0.52) * side;   // 거울에 비친 운전자 눈은 거울보다 바깥에 있다. 그래서 뒷바퀴 옆면까지 보인다
    // 차 기준 오른쪽 벡터 = (sin h, −cos h). 오른쪽 미러(side=+1)는 오른쪽으로, 왼쪽은 반대.
    const rx = Math.sin(h), ry = -Math.cos(h);
    const px = pose.x + Math.cos(h) * ahead + rx * lat, py = pose.y + Math.sin(h) * ahead + ry * lat;
    const yawOut = opts && opts.yawDeg !== undefined ? opts.yawDeg : 18, yaw = h + PI + side * rad(yawOut - 12);     // 뒤를 보되 바깥쪽으로 18° (오른쪽 미러는 오른쪽 뒤)
    // R 연동 하향(PM 2026-10-27 "왼쪽은 안 되나"): 기본 양쪽, 설정(⋯)에서 오른쪽만·끔
    const dip = (opts && opts.dip) || "both", dipHere = snap.reverse && (dip === "both" || (dip === "right" && side > 0));
    const P0 = opts && opts.pitchDeg !== undefined ? Object.assign({}, SIDE, { pitch: rad(opts.pitchDeg) }) : (dipHere ? SIDE_DOWN : SIDE), P = G3() ? flat3(P0, 70) : P0;
    const cam = new Camera(S, [px, py], yaw, P, W, H);
    scene3(cam, g, W, H, S, spec, snap, sc, { ownBody: true, ownSide: side, blink: opts && opts.blink });
    if (sc.env === "rain") drawRain(g, W, H); if (sc.env === "night") drawNight(g, W, H);
    // 후측방 경고(BCW): 그쪽 옆·뒤(옆 0.5~3.5 m · 뒷차축 기준 −6~+1 m)로 사람·카트가 다가오면 거울 안쪽 주황 아이콘 점멸. 서 있는 옆 차에는 켜지 않는다
    if (!(opts && opts.noBcw)) { const fw = [Math.cos(h), Math.sin(h)], rt = [Math.sin(h), -Math.cos(h)];
      const inZone = q => { const dx = q[0] - pose.x, dy = q[1] - pose.y, lon = dx * fw[0] + dy * fw[1], lat = (dx * rt[0] + dy * rt[1]) * side; return lon > -6 && lon < 1 && lat > 0.5 && lat < 3.5; };
      const warn = snap.hazard && snap.phase !== "PARKED" && snap.phase !== "ENDED" && inZone(snap.hazard.pos);
      if (warn && Math.floor(Date.now() / 350) % 2 === 0) { const r = Math.min(W, H) * 0.09, cx = side > 0 ? W * 0.14 : W * 0.86, cy = H * 0.8;   // 이름표 · 전환 단추가 없는 아래쪽
        g.fillStyle = "#ff9a1f"; g.beginPath(); g.arc(cx, cy, r, 0, 7); g.fill(); g.fillStyle = "#1a1200"; g.beginPath(); g.moveTo(cx, cy - r * 0.55); g.lineTo(cx + r * 0.5, cy + r * 0.4); g.lineTo(cx - r * 0.5, cy + r * 0.4); g.closePath(); g.fill();
        g.fillStyle = "#ff9a1f"; g.fillRect(cx - r * 0.07, cy - r * 0.2, r * 0.14, r * 0.38); g.fillRect(cx - r * 0.07, cy + r * 0.24, r * 0.14, r * 0.1); } }
    // 거울 유리 느낌: 푸르스름한 틴트 + 왼쪽 위 비스듬한 반사 띠 + 가장자리 어둡게 + 검은 테
    g.fillStyle = "rgba(30,45,70,.07)"; g.fillRect(0, 0, W, H);
    const sp = g.createLinearGradient(0, 0, W * 0.55, H); sp.addColorStop(0, "rgba(255,255,255,.16)"); sp.addColorStop(0.28, "rgba(255,255,255,.05)"); sp.addColorStop(0.42, "rgba(255,255,255,0)"); g.fillStyle = sp; g.fillRect(0, 0, W, H);
    const vg = g.createRadialGradient(W / 2, H / 2, H * 0.45, W / 2, H / 2, H * 0.95); vg.addColorStop(0, "rgba(0,0,0,0)"); vg.addColorStop(1, "rgba(0,0,0,.22)"); g.fillStyle = vg; g.fillRect(0, 0, W, H);
    g.globalAlpha = 0.04; g.fillStyle = noise(g); g.fillRect(0, 0, W, H); g.globalAlpha = 1;
  }

  // ===================== 어라운드뷰 탑뷰 =====================
  /** 탑뷰 차(현대차 꼴): 세단은 보닛이 길고 캐빈이 뒤로, SUV 는 캐빈이 길고 루프랙. 앞 가로 한 줄 램프(아반떼는 두 토막)·뒤 빨간 띠·미러. */
  /** 현대 엠블럼 꼴(타원 안 기울어진 H). (x,y) 가운데, w = 가로 지름. ang = 회전 */
  function drawEmblem(g, x, y, w, ang, col) {
    const h = w * 0.5, t = w * 0.09; g.save(); g.translate(x, y); g.rotate(ang || 0);
    g.lineWidth = t; g.strokeStyle = col || "#c9ccd2"; g.lineCap = "round"; g.lineJoin = "round";
    g.beginPath(); g.ellipse(0, 0, w / 2 - t / 2, h / 2 - t / 2, 0, 0, 7); g.stroke();
    const sk = w * 0.08, x0 = -w * 0.18, x1 = w * 0.18, y0 = -h * 0.26, y1 = h * 0.26;             // 기울어진 두 세로획 + 가로획
    g.beginPath(); g.moveTo(x0 + sk, y0); g.lineTo(x0 - sk, y1); g.moveTo(x1 + sk, y0); g.lineTo(x1 - sk, y1); g.moveTo(x0, 0); g.lineTo(x1, 0); g.stroke(); g.restore(); }
  /** 위에서 본 차 그림(아반떼 · 그랜저 · 투싼을 바로 위에서 렌더링한 것). 플레오스 순정 자동주차 탑뷰처럼 내 차는 실제 재질, 주변 차는 무채색 모형.
   *  그림은 차체 길이 = 높이, 거울을 뺀 차체 폭 = 폭 / 1.32 로 맞춰 두어서 부딪히는 상자와 보이는 차가 같다. 만든 방법과 출처는 cars/CREDITS.txt */
  const CARS = {}; let carsLeft = 9;
  if (typeof Image !== "undefined" && typeof document !== "undefined") { const base = (document.currentScript && document.currentScript.src || "").replace(/[^/]*$/, "");
    for (const k of ["AVANTE", "GRANDEUR", "TUCSON"]) for (const m of ["own", "clayL", "clayD"]) { const im = new Image(); im.onload = () => { CARS[k + "_" + m] = im; if (!--carsLeft) dispatchEvent(new Event("ssokcars")); }; im.src = base + "cars/" + k.toLowerCase() + "_" + m + ".webp"; } }
  function drawCarTop(g, X, Y, scale, b, hex, mine, blink, model, S, light) {
    { const im = CARS[(model || "AVANTE") + "_" + (mine ? "own" : light ? "clayL" : "clayD")];
      if (im) { const L = b.hx * 2 * scale, Wd = b.hy * 2 * scale; g.save(); g.translate(X(b.c[0]), Y(b.c[1])); g.rotate(-b.h);
        for (const [o, a] of [[0.07, 0.10], [0.035, 0.16], [0.01, 0.22]]) { const e = o * Wd; g.fillStyle = `rgba(0,0,0,${light ? a * 0.45 : a})`; g.beginPath(); if (g.roundRect) g.roundRect(-L / 2 - e, -Wd / 2 - e, L + 2 * e, Wd + 2 * e, Wd * 0.3); else g.rect(-L / 2 - e, -Wd / 2 - e, L + 2 * e, Wd + 2 * e); g.fill(); }
        g.save(); g.rotate(PI / 2); g.imageSmoothingQuality = "high"; g.drawImage(im, -Wd * 0.66, -L / 2, Wd * 1.32, L); g.restore();
        if (blink) for (const sx of [-1, 1]) for (const sy of [-1, 1]) { g.fillStyle = "#FF8A00"; g.beginPath(); g.ellipse(sx * L * 0.44, sy * Wd * 0.4, L * 0.035, Wd * 0.075, 0, 0, 7); g.fill(); }
        g.restore(); return; } }
    const M = (S && S.SPECS && S.SPECS[model]) || { shape: "sedan" }, suv = M.shape === "suv";
    g.save(); g.translate(X(b.c[0]), Y(b.c[1])); g.rotate(-b.h); const L = b.hx * 2 * scale, Wd = b.hy * 2 * scale;
    const rr = (x, y, w, h, r, fill) => { g.beginPath(); if (g.roundRect) g.roundRect(x, y, w, h, r); else g.rect(x, y, w, h); g.fillStyle = fill; g.fill(); };
    const trap = (x0, w0, x1, w1, fill) => { g.beginPath(); g.moveTo(x0, -w0 / 2); g.lineTo(x1, -w1 / 2); g.lineTo(x1, w1 / 2); g.lineTo(x0, w0 / 2); g.closePath(); g.fillStyle = fill; g.fill(); };
    rr(-L / 2 + 3, -Wd / 2 + 4, L, Wd, Wd * 0.18, "rgba(0,0,0,.4)");
    for (const [fx, fy] of [[0.3, 0.5], [0.3, -0.5], [-0.3, 0.5], [-0.3, -0.5]]) rr(fx * L - Wd * 0.17, fy * Wd - Wd * 0.07, Wd * 0.34, Wd * 0.14, 2, "#101114");
    const body = g.createLinearGradient(0, -Wd / 2, 0, Wd / 2); body.addColorStop(0, shade(hex, 0.8)); body.addColorStop(0.5, shade(hex, 1.08)); body.addColorStop(1, shade(hex, 0.75));
    rr(-L / 2, -Wd / 2, L, Wd, Wd * (suv ? 0.16 : 0.22), body);
    // 캐빈: 앞유리(사다리꼴) → 지붕 → 뒷유리
    const c = suv ? { f0: 0.22, f1: 0.05, r1: -0.4, r0: -0.49, w0: 0.84, w1: 0.74 } : { f0: 0.26, f1: 0.06, r1: -0.26, r0: -0.38, w0: 0.8, w1: 0.68 };
    trap(c.f0 * L, Wd * c.w0, c.f1 * L, Wd * c.w1, "#1a2838");
    rr(c.r1 * L, -Wd * c.w1 / 2, (c.f1 - c.r1) * L, Wd * c.w1, Wd * 0.06, shade(hex, 1.15));
    trap(c.r1 * L, Wd * c.w1, c.r0 * L, Wd * c.w0, "#1a2838");
    if (suv) for (const sy of [-1, 1]) rr(c.r1 * L, sy * Wd * 0.33 - 1, (c.f1 - c.r1) * L, 2, 1, "#2a2c31");
    // 미러
    rr(c.f0 * L - L * 0.03, -Wd * 0.62, L * 0.05, Wd * 0.12, 2, shade(hex, 0.9)); rr(c.f0 * L - L * 0.03, Wd * 0.5, L * 0.05, Wd * 0.12, 2, shade(hex, 0.9));
    // 앞 램프 한 줄(아반떼는 두 토막) · 뒤 빨간 띠
    const segs = model === "AVANTE" ? [[-0.46, -0.14], [0.14, 0.46]] : [[-0.46, 0.46]];
    for (const [s0, s1] of segs) rr(L / 2 - L * 0.035, s0 * Wd, L * 0.03, (s1 - s0) * Wd, 1.5, "#f4f6ff");
    rr(-L / 2 + L * 0.005, -Wd * 0.46, L * 0.025, Wd * 0.92, 1.5, "#e0342c");
    if (blink) { for (const sy of [-1, 1]) { rr(L * 0.4, sy * Wd * 0.44 - Wd * 0.06, L * 0.08, Wd * 0.12, 2, "#ffb340"); rr(-L * 0.47, sy * Wd * 0.44 - Wd * 0.06, L * 0.08, Wd * 0.12, 2, "#ffb340"); } }
    if (mine) { g.strokeStyle = "rgba(255,255,255,.7)"; g.lineWidth = 1.5; g.beginPath(); if (g.roundRect) g.roundRect(-L / 2, -Wd / 2, L, Wd, Wd * 0.22); else g.rect(-L / 2, -Wd / 2, L, Wd); g.stroke();
      if (Wd > 18) { drawEmblem(g, L * 0.42, 0, Wd * 0.22, PI / 2, "#e8eaef"); drawEmblem(g, -L * 0.42, 0, Wd * 0.2, PI / 2, "#e8eaef"); } }   // 보닛·트렁크 엠블럼(내 차만)
    g.restore();
  }

  /** 오토파킹뷰(PM 2026-12-24): 플레오스 순정 자동주차 화면처럼 비스듬히 내려다본다. 주차장은 고정, 차만 움직인다.
   *  차 = 공식 외관 사진을 입힌 3D 차를 4도 간격 90각도로 구운 그림(cars/<차종>_pv_<재질>.webp, 10칸 x 9줄, 칸 5.6 x 4.9 m, 내려다보는 각도 40도). 3D 엔진이 필요 없어 앱에서도 같은 수식으로 그린다 */
  const PV = { E: 40 * PI / 180, D: 34, FW: 5.6, FH: 4.9, UP: 0.35, N: 90, CO: 10 }, PVI = {}, PVB = typeof document !== "undefined" && document.currentScript ? (document.currentScript.src || "").replace(/[^/]*$/, "") : "";
  function pvImg(model, kind) { const k = (model || "AVANTE").toLowerCase() + "_pv_" + kind + (kind === "own" ? tint() : ""); let im = PVI[k];
    if (!im && typeof Image !== "undefined") { im = PVI[k] = new Image(); im.onload = () => { im.ok = true; dispatchEvent(new Event("ssokcars")); }; im.src = PVB + "cars/" + k + ".webp"; }
    return im && im.ok ? im : null; }
  /** 정면·옆면처럼 자주 보이는 각도는 큰 그림(cars/*_hq_*.webp)으로. 옆에 선 차(앞·뒤)와 홈 미리보기의 내 차(옆)만 쓴다. bw = 거울을 뺀 차체 폭 비율 */
  const HQ = { sedan_hq_front: 0.90, suv_hq_front: 0.89, sedan_hq_back: 0.966, suv_hq_back: 0.977 };
  const HQT = { AVANTE: 0.902, GRANDEUR: 0.909, TUCSON: 0.888 };   // 위에서 본 사진(*_hq_top.webp): 거울을 뺀 차체 폭 비율
  /** 내 차 색(PM 2026-12-28): key = white · black · blue · red. 사진은 색마다 한 장, 3D 차는 view3d.js 가 같은 key 로 칠한다. 앱은 ParkDraw.paint · LiveScene */
  const tint = () => PAINT.key === "white" ? "" : "_" + PAINT.key, ownImg = (spec, v) => hqImg((spec.key || "AVANTE").toLowerCase() + "_hq_" + v + tint());
  /** 검은 차는 어두운 바닥에서도 보이게 둘레를 옅게 밝힌다 */
  const rim = (g, k) => { if (PAINT.key === "black") { g.shadowColor = "rgba(255,255,255,.75)"; g.shadowBlur = Math.max(3, k * 0.14); } };
  function hqImg(name) { let im = PVI[name]; if (!im && typeof Image !== "undefined") { im = PVI[name] = new Image(); im.onload = () => { im.ok = true; dispatchEvent(new Event("ssokcars")); }; im.src = PVB + "cars/" + name + ".webp"; } return im && im.ok ? im : null; }
  function pvReady(spec, sc, light) { if (G3() && G3().overview) return true; let ok = !!pvImg(spec.key, "own"); for (const o of sc.obs) if (o.car && !pvImg(o.model, light ? "clayL" : "clayD")) ok = false; return ok; }
  let inkCv = null;
  /** 어라운드뷰(opts.up)는 순정 탑뷰처럼 내 차가 늘 가운데에서 위를 보고 주차장이 돈다(PM 2026-12-26 "정확히 맞춰라"). 그래야 앞 · 뒤 화면의 왼쪽 · 오른쪽이 여기서도 늘 왼쪽 · 오른쪽이다.
   *  장면을 돌린 사본으로 그려서 그리는 식은 같다. 보이는 범위 = 차에서 옆 UPX · 앞뒤 UPY(m). TopView.kt drawUp 과 같다 */
  const UPX = 7.2, UPY = 7.3;
  /** 실제 어라운드뷰는 앞 · 뒤 범퍼와 양쪽 미러의 카메라 넷을 바닥에 펴서 붙인 그림이라 벽 너머 · 옆 차 뒤는 보이지 않는다(PM 2026-12-28). 카메라마다 바닥을 훑어 막히는 곳까지만 남기고,
   *  그 너머는 막은 것(옆 차 · 벽)의 색이 바깥으로 늘어진 모습으로 덮는다. 앞이 위로 돌린 장면(b.h = 90도)에서 쓴다. ParkDraw.kt AVM 과 같다 */
  const AVM = { IN: 0.3, FAR: 12, N: 14, STEP: 0.34, SM: 4, car: [[142, 146, 150], [104, 107, 112]], wall: [[169, 171, 166], [122, 124, 121]] };
  function avmCams(b) { const [x, y] = b.c; return [[x, y + b.hx, PI / 2], [x, y - b.hx, -PI / 2], [x - b.hy - 0.08, y + 0.55, PI], [x + b.hy + 0.08, y + 0.55, 0]]; }
  /** 카메라 하나의 부채꼴(좌우 95도): [방향, 닿은 거리, 막은 것(-1 없음 · 0 벽 · 1 차)] */
  function avmRays(S, obs, cam) { const [x, y, a0] = cam, segs = [], out = []; for (const o of obs) { if (o.label === "연석" || Math.hypot(o.b.c[0] - x, o.b.c[1] - y) - Math.hypot(o.b.hx, o.b.hy) > AVM.FAR) continue; const cs = S.corners(o.b); cs.forEach((p, i) => { const q = cs[(i + 1) % cs.length]; if (((q[1] - p[1]) * (x - p[0]) - (q[0] - p[0]) * (y - p[1])) * ((q[1] - p[1]) * (o.b.c[0] - p[0]) - (q[0] - p[0]) * (o.b.c[1] - p[1])) > 0) return;   /* 등진 면은 뺀다 */ segs.push([p[0] - x, p[1] - y, q[0] - p[0], q[1] - p[1], o.car ? 1 : 0]); }); }
    for (let i = -190; i <= 190; i++) { const a = a0 + i * PI / 360, dx = Math.cos(a), dy = Math.sin(a); let t = AVM.FAR, k = -1; for (const s of segs) { const d = dx * s[3] - dy * s[2]; if (Math.abs(d) < 1e-9) continue; const u = (s[0] * dy - s[1] * dx) / d; if (u < 0 || u > 1) continue; const q = (s[0] * s[3] - s[1] * s[2]) / d + AVM.IN; if (q > AVM.IN && q < t) { t = q; k = s[4]; } } out.push([a, t, k]); }
    return out; }
  /** 칸의 가운데 선에서 화면에 보이는 토막의 가운데(칸 가운데에서 u 방향으로 몇 m) */
  function slotMid(b, fr, u) { let lo = 9, hi = -9; for (let a = -b.hx; a <= b.hx; a += 0.1) { const x = b.c[0] + u[0] * a, y = b.c[1] + u[1] * a; if (x > fr[0] && x < fr[1] && y > fr[2] && y < fr[3]) { lo = Math.min(lo, a); hi = Math.max(hi, a); } } return hi - lo < 1.4 ? 0 : Math.max(-b.hx + 0.9, Math.min(b.hx - 0.9, (lo + hi) / 2)) - (hi - lo > 2 * b.hx - 0.3 ? 0 : 0.27); }
  let avmCv = null, avmSm = null, avmKey = "", avmSc = null;
  function avmMask(out, W, H, P, S, b, sc, sc0, pose) { const key = [W, H, pose.x.toFixed(3), pose.y.toFixed(3), pose.h.toFixed(4), b.hx].join();
    if (key !== avmKey || avmSc !== sc0) { avmKey = key; avmSc = sc0; const m = avmCv = avmCv || document.createElement("canvas"); const mw = Math.ceil(W / 2), mh = Math.ceil(H / 2); if (m.width !== mw) m.width = mw; if (m.height !== mh) m.height = mh;   /* 반 크기로 그려 키운다: 가장자리가 저절로 부드럽고, 흐림 효과(느리고 사파리엔 없다)가 필요 없다 */ const q = m.getContext("2d"), cams = avmCams(b), rays = cams.map(c => avmRays(S, sc.obs, c)), dim = sc.env === "underground" ? 0.86 : sc.env === "night" ? 0.7 : 1;
      q.setTransform(0.5, 0, 0, 0.5, 0, 0); q.globalCompositeOperation = "source-over"; q.clearRect(0, 0, W + 2, H + 2); const sm = avmSm = avmSm || document.createElement("canvas"), sw = Math.ceil(W / AVM.SM), sh = Math.ceil(H / AVM.SM); if (sm.width !== sw) sm.width = sw; if (sm.height !== sh) sm.height = sh; const e = sm.getContext("2d"); e.setTransform(1, 0, 0, 1, 0, 0); e.clearRect(0, 0, sw, sh); e.setTransform(1 / AVM.SM, 0, 0, 1 / AVM.SM, 0, 0);   /* 늘어진 색은 작게 그려 키운다: 부드럽고 가볍다 */ const w = 0.8 * PI / 180, at = (c, a, t) => P(c[0] + Math.cos(a) * t, c[1] + Math.sin(a) * t);
      cams.forEach((c, n) => { for (const k of [0, 1]) for (let i = 0; i < AVM.N; i++) { const [A, B] = k ? AVM.car : AVM.wall, f = 1 - Math.pow(1 - i / (AVM.N - 1), 1.6); e.beginPath(); let any = false; for (let j0 = 0; j0 < rays[n].length; j0 += 2) { const [a, t, kk] = rays[n][j0]; if (kk !== k) continue; any = true; const t0 = t - 0.1 + i * AVM.STEP; [at(c, a - w, t0), at(c, a + w, t0), at(c, a + w, t0 + AVM.FAR), at(c, a - w, t0 + AVM.FAR)].forEach((p, j) => j ? e.lineTo(p[0], p[1]) : e.moveTo(p[0], p[1])); e.closePath(); }
        if (any) { e.fillStyle = `rgb(${A.map((v, j) => Math.round((v + (B[j] - v) * f) * dim)).join()})`; e.fill(); } } });
      q.imageSmoothingEnabled = true; q.imageSmoothingQuality = "high"; q.drawImage(sm, 0, 0, sw * AVM.SM, sh * AVM.SM);
      q.globalCompositeOperation = "destination-out"; q.fillStyle = "#000"; cams.forEach((c, n) => { q.beginPath(); { const p = P(c[0], c[1]); q.moveTo(p[0], p[1]); } for (const [a, t] of rays[n]) { const p = at(c, a, t); q.lineTo(p[0], p[1]); } q.closePath(); q.fill(); }); }
    out.save(); out.setTransform(1, 0, 0, 1, 0, 0); out.imageSmoothingEnabled = true; out.imageSmoothingQuality = "high"; out.drawImage(avmCv, 0, 0, avmCv.width * 2, avmCv.height * 2); out.restore(); }
  function drawParkView(g, W, H, S, spec, snap, sc, steer, opts) {
    const G = G3(), D3 = !!(G && G.overview), out = g; W = Math.round(W); H = Math.round(H);   // 3D 가 준비되면 카메라와 같은 주차장을 위에서 보고(PM 2026-12-24), 바닥 표시만 여기서 그려 바닥에 입힌다
    if (D3) { inkCv = inkCv || document.createElement("canvas"); if (inkCv.width !== W || inkCv.height !== H) { inkCv.width = W; inkCv.height = H; } g = inkCv.getContext("2d"); g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, W, H); }
    const snap0 = snap, sc0 = sc, up = !!opts.up, ta = up ? PI / 2 - snap.pose.h : 0, tc = Math.cos(ta), ts = Math.sin(ta), upV = p => [p[0] * tc - p[1] * ts, p[0] * ts + p[1] * tc], upB = b => ({ ...b, c: upV(b.c), h: b.h + ta });
    if (up) { sc = { ...sc, slot: upB(sc.slot), marks: sc.marks.map(upB), obs: sc.obs.map(o => ({ ...o, b: upB(o.b) })) }; const q = upV([snap.pose.x, snap.pose.y]), hz = snap.hazard;
      snap = { ...snap, pose: { ...snap.pose, x: q[0], y: q[1], h: PI / 2 }, body: upB(snap.body), hazard: hz ? { ...hz, pos: upV(hz.pos), vel: hz.vel ? upV(hz.vel) : hz.vel } : hz }; }
    const light = !!opts.light, E = D3 && up ? 80 * PI / 180 : PV.E, sE = Math.sin(E), cE = Math.cos(E),   /* 차 앞이 위인 그림은 옆 차가 칸을 가리지 않게 더 위에서 본다. 구운 차 그림(3D 가 없을 때)은 40도뿐 */
      vb = sc0._vb, bc = snap.body.c, ahead = snap.reverse ? -1.3 : 0.9, fr = up ? [bc[0] - UPX, bc[0] + UPX, bc[1] - UPY + ahead, bc[1] + UPY + ahead]   /* 순정 전방 · 후방 탑 뷰처럼 가는 쪽을 더 보여 준다: 후진하면 칸과 양옆 차가 다 들어온다 */ : opts.frame || [vb.c[0] - vb.hx, vb.c[0] + vb.hx, vb.c[1] - vb.hy, vb.c[1] + vb.hy];
    const T = [(fr[0] + fr[1]) / 2, (fr[2] + fr[3]) / 2], raw = (x, y, z) => { const d = PV.D + (y - T[1]) * cE - z * sE; return [(x - T[0]) / d, -((y - T[1]) * sE + z * cE) / d, d]; };
    // 보일 범위의 네 모서리(뒤쪽은 차 높이까지)가 다 들어오게 배율과 가운데를 정한다
    let a0 = 1e9, a1 = -1e9, b0 = 1e9, b1 = -1e9; for (const x of [fr[0], fr[1]]) for (const [y, z] of [[fr[2], 0], [fr[3], 0]]) { const q = raw(x, y, z); a0 = Math.min(a0, q[0]); a1 = Math.max(a1, q[0]); b0 = Math.min(b0, q[1]); b1 = Math.max(b1, q[1]); }
    const f = Math.min(W / (a1 - a0), H / (b1 - b0)) * 0.98, cx = W / 2 - f * (a0 + a1) / 2, cy = H / 2 - f * (b0 + b1) / 2;
    const P = (x, y, z) => { const q = raw(x, y, z || 0); return [cx + f * q[0], cy + f * q[1]]; }, sAt = (x, y) => f / raw(x, y, 0)[2], scale = f / PV.D;
    const C = D3 ? { slot: "#0064FF", chev: "#FFFFFF", fill: "rgba(0,100,255,.42)", off: "rgba(255,255,255,.28)" } : light ? { floor: "#F7F8FA", mark: "#D3D6E0", slot: "#0064FF", fill: "rgba(26,102,240,.20)", top: "#E9EAF0", side: "#D3D6E0", ink: "40,44,52", off: "#DDDFE6" } : { floor: "#1D1E21", mark: "#4A4C56", slot: "#6AA5FF", fill: "rgba(74,144,255,.32)", top: "#3A3C44", side: "#2A2C32", ink: "255,255,255", off: "#3A3C44" };
    const line = (pts, col, lw, dash, close) => { g.beginPath(); pts.forEach((p, i) => { const q = P(p[0], p[1], p[2]); i ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1]); }); if (close) g.closePath(); g.setLineDash(dash || []); g.strokeStyle = col; g.lineWidth = lw; g.lineCap = "round"; g.lineJoin = "round"; g.stroke(); g.setLineDash([]); };
    const fill = (pts, col) => { g.beginPath(); pts.forEach((p, i) => { const q = P(p[0], p[1], p[2]); i ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1]); }); g.closePath(); g.fillStyle = col; g.fill(); };
    const mk = Math.max(1.5, 0.11 * scale);
    if (!D3) { g.fillStyle = C.floor; g.fillRect(0, 0, W, H); } opts.floorOut = C.floor;
    if (!D3) for (const m of sc.marks) { const cs = S.corners(m); if (sc.kind !== "angled") line(cs, C.mark, mk, null, true); else for (const i of [1, 3]) line([cs[i], cs[(i + 1) % 4]], C.mark, mk); }
    fill(S.corners(sc.slot), C.fill); if (up && D3) line(S.corners(sc.slot), "rgba(255,255,255,.95)", mk * 2.4, null, true);   /* 파랑만으로는 아스팔트와 밝기가 같다(외부 평가 1.07:1): 흰 테 */ line(S.corners(sc.slot), C.slot, mk * 1.2, null, true);
    if (opts.ghost !== false && snap.phase !== "PARKED") { const gh = sc.kind === "perp_fwd" ? sc.slot.h + PI : sc.slot.h, u = [Math.cos(gh), Math.sin(gh)], v = [-u[1], u[0]], mid = up ? slotMid(sc.slot, fr, u) : 0, at = (a, b) => [sc.slot.c[0] + u[0] * (a + mid) + v[0] * b, sc.slot.c[1] + u[1] * (a + mid) + v[1] * b];   // 앞코 방향. 어라운드뷰에서는 칸이 잘려도 화살표는 보이는 부분 가운데에
      for (const k of [0, 1]) { const a = 1.1 - k * 0.75; line([at(a - 0.45, 0.55), at(a, 0), at(a - 0.45, -0.55)], C.chev || C.slot, mk * 1.5); } }
    if (opts.stopMark) { const m = opts.stopMark, mh = m.h || 0, ml = m.h === undefined ? 2.4 : 1.7, sm = [ml, -ml].map(l => [m.x - Math.sin(mh) * l, m.y + Math.cos(mh) * l]).map(p => up ? upV(p) : p); if (up && D3) { line(sm, "rgba(10,12,16,.75)", 0.3 * scale); line(sm, opts.markCol || "#00E074", 0.17 * scale); }   /* 앞 화면의 선과 같은 모양: 초록 바닥에서도 보이게 어두운 테 */
      else line(sm, opts.markCol || "#00E074", Math.max(2, 0.08 * scale), [7, 6]); }
    if (opts.guide !== false) { const [L, R] = S.path(spec, snap.pose, steer, snap.reverse, 4, 40), a = P(...L[0]), b = P(...L[L.length - 1]), gr = g.createLinearGradient(a[0], a[1], b[0], b[1]);   // 갈 길: 띠
      gr.addColorStop(0, D3 ? "rgba(255,214,40,.72)" : light ? "rgba(245,180,0,.42)" : "rgba(255,210,40,.40)"); gr.addColorStop(1, D3 ? "rgba(255,214,40,.22)" : "rgba(255,210,40,.04)"); fill([...L, ...R.slice().reverse()], gr); for (const q of [L, R]) line(q, light && !D3 ? "#E0A400" : "#FFD228", Math.max(2, (D3 ? 0.13 : 0.06) * scale)); }
    const glow = (g, b, h) => { const u = [Math.cos(h), Math.sin(h)], v = [-u[1], u[0]]; for (const sx of [-1, 1]) for (const sy of [-1, 1]) { const nx = u[0] * sx, ny = u[1] * sx; if (ny > 0.35) continue; const p = P(b.c[0] + u[0] * sx * b.hx * 0.96 + v[0] * sy * b.hy * 0.86, b.c[1] + u[1] * sx * b.hx * 0.96 + v[1] * sy * b.hy * 0.86, 0.72), r = 0.5 * scale, gl = g.createRadialGradient(p[0], p[1], 0, p[0], p[1], r); gl.addColorStop(0, "rgba(255,170,40,1)"); gl.addColorStop(0.3, "rgba(255,138,0,.75)"); gl.addColorStop(1, "rgba(255,138,0,0)"); g.fillStyle = gl; g.beginPath(); g.arc(p[0], p[1], r, 0, 7); g.fill(); }};
    // 주차 거리 경고(순정 자동주차 화면의 겹친 띠)
    if (opts.pdw !== false && snap.phase !== "READY") { const b = snap.body; for (const sn of sensors(S, spec, snap, sc)) { const lv = pdwLevel(sn.d); if (!lv) continue; const ang = Math.atan2(sn.p[1] - b.c[1], sn.p[0] - b.c[0]), base = Math.hypot(sn.p[0] - b.c[0], sn.p[1] - b.c[1]);
      for (let k = 1; k <= 3; k++) { const r = base + 0.1 + k * 0.24, pts = []; for (let i = -5; i <= 5; i++) pts.push([b.c[0] + Math.cos(ang + i * 0.032) * r, b.c[1] + Math.sin(ang + i * 0.032) * r]); line(pts, 4 - k <= lv ? (k === 1 ? "#FF5A5A" : k === 2 ? "#FFA23A" : "#FFD27A") : C.off, Math.max(2, 0.13 * scale)); } } }
    const ownPhoto = im => { const b = snap.body, u = [Math.cos(b.h), Math.sin(b.h)], v = [-u[1], u[0]]; g.save(); g.imageSmoothingEnabled = true; g.imageSmoothingQuality = "high";
      for (const [e, a] of [[0.34, 0.08], [0.24, 0.10], [0.14, 0.13], [0.05, 0.17], [-0.05, 0.22]]) { const pts = []; for (let i = 0; i < 28; i++) { const t = i / 28 * 2 * PI, c = Math.cos(t), s = Math.sin(t), q = 1 / Math.pow(Math.pow(Math.abs(c), 5) + Math.pow(Math.abs(s), 5), 0.2), x = c * q * (b.hx + e), y = s * q * (b.hy + e); pts.push([b.c[0] + u[0] * x + v[0] * y, b.c[1] + u[1] * x + v[1] * y]); } fill(pts, `rgba(0,0,0,${a})`); }   // 바닥 그림자
      rim(g, scale); if (up) { const z = b.c[1], e = P(b.c[0], z - b.hx, 0.22), a = P(b.c[0], z + b.hx, 0.62), l = P(b.c[0] - b.hy, z, 0.75), r = P(b.c[0] + b.hy, z, 0.75), w = (r[0] - l[0]) / HQT[(spec.key || "AVANTE")]; g.drawImage(im, e[0] - w / 2, a[1], w, e[1] - a[1]); }
      else { const e = P(b.c[0], b.c[1] - b.hy), s0 = sAt(b.c[0], b.c[1]), w = 2 * b.hx * s0, hh = w * im.height / im.width; g.drawImage(im, e[0] - w / 2, e[1] - hh + 0.10 * s0, w, hh); }
      g.restore(); };
    if (D3) { const hz = snap.hazard; if (hz) { const ring = []; for (let i = 0; i < 24; i++) ring.push([hz.pos[0] + Math.cos(i / 24 * 2 * PI) * (hz.r + 0.45), hz.pos[1] + Math.sin(i / 24 * 2 * PI) * (hz.r + 0.45)]); if (!up) fill(ring, "rgba(255,70,70,.45)"); line(ring, "#FF4646", Math.max(2, (up ? 0.1 : 0.06) * scale), null, true); }   /* 어라운드뷰에서는 표시가 영상 위라 사람을 덮지 않게 테두리만 */
      const own = up ? ownImg(spec, "top") : opts.hi && Math.cos(snap.pose.h) > 0.995 ? ownImg(spec, "side") : null;   // 내 차는 순정 어라운드뷰처럼 사진 한 장(PM 2026-12-27 "우리차만 멋지게"). 늘 같은 각도로 보이는 화면에서만
      if (G.overview(out, W, H, { noOwn: !!own, T: up ? [T[0] * tc + T[1] * ts, T[1] * tc - T[0] * ts] : T, h: up ? snap0.pose.h : PI / 2, D: PV.D, E, f, cx, cy }, up ? null : inkCv, S, spec, snap0, sc0)) { if (up) { avmMask(out, W, H, P, S, snap.body, { env: sc.env, obs: [...sc.obs, ...G.extra(sc0).map(o => ({ ...o, b: upB(o.b) }))] }, sc0, snap0.pose); out.save(); out.setTransform(1, 0, 0, 1, 0, 0); out.drawImage(inkCv, 0, 0); out.restore(); }   /* 칸 · 갈 길은 순정처럼 영상 위에 얹는다 */ if (own) { g = out; ownPhoto(own); } if (opts.blink) glow(out, snap.body, snap.pose.h); return { P, scale, X: x => P(x, T[1])[0], Y: y => P(T[0], y)[1] }; }
      return drawTopView(out, W, H, S, spec, snap0, sc0, steer, opts); }   // 도중에 꺼지면 종전 그림
    // 서 있는 것: 먼 것부터
    const car = (b, h, model, kind, mine) => { const u = [Math.cos(h), Math.sin(h)], v = [-u[1], u[0]];
      for (const [e, a] of [[0.26, 0.07], [0.16, 0.10], [0.06, 0.16], [-0.04, 0.24]]) { const pts = []; for (let i = 0; i < 24; i++) { const t = i / 24 * 2 * PI, c = Math.cos(t), s = Math.sin(t), q = 1 / Math.pow(Math.pow(Math.abs(c), 5) + Math.pow(Math.abs(s), 5), 0.2); const x = c * q * (b.hx + e), y = s * q * (b.hy + e); pts.push([b.c[0] + u[0] * x + v[0] * y, b.c[1] + u[1] * x + v[1] * y]); } fill(pts, `rgba(0,0,0,${light ? a * 0.32 : a})`); }
      const along = Math.abs(u[1]) > 0.995 && !up, flat = Math.abs(u[0]) > 0.995, nm = !mine && along ? `${model === "TUCSON" ? "suv" : "sedan"}_hq_${u[1] < 0 ? "front" : "back"}` : null, hq = nm ? hqImg(nm + (light ? "L" : "D")) : mine && opts.hi && flat ? ownImg(spec, "side") : null;
      if (hq) { g.save(); g.imageSmoothingQuality = "high"; const s0 = sAt(b.c[0], b.c[1]);
        if (nm) { const a = P(b.c[0], b.c[1] + b.hx), e = P(b.c[0], b.c[1] - b.hx), w = 2 * b.hy / HQ[nm] * s0, hh = w * hq.height / hq.width * 1.16; g.transform(1, 0, (e[0] - a[0]) / (e[1] - a[1]), 1, e[0], e[1]); g.drawImage(hq, -w / 2, -hh - 0.02 * s0, w, hh); }
        else { const e = P(b.c[0], b.c[1] - b.hy), w = 2 * b.hx * s0, hh = w * hq.height / hq.width; g.translate(e[0], e[1]); if (u[0] < 0) g.scale(-1, 1); if (!light) rim(g, scale); g.drawImage(hq, -w / 2, -hh + 0.10 * s0, w, hh); }
        g.restore(); return; }
      const im = pvImg(model, kind), fw = im.width / PV.CO, fh = im.height / (PV.N / PV.CO), ppm = fw / PV.FW, k = sAt(b.c[0], b.c[1]) / ppm, yaw = (h + Math.atan2(b.c[0] - T[0], b.c[1] - T[1] + PV.D * cE)) * 180 / PI / 4, i0 = Math.round(yaw), i = ((i0 % PV.N) + PV.N) % PV.N, q = P(b.c[0], b.c[1]);
      g.save(); g.imageSmoothingQuality = "high"; const ph = i0 * 4 * PI / 180 - h, cp = Math.cos(ph), sp = Math.sin(ph), s0 = sAt(b.c[0], b.c[1]), jx = P(b.c[0] + 0.5, b.c[1]), jx0 = P(b.c[0] - 0.5, b.c[1]), jy = P(b.c[0], b.c[1] + 0.5), jy0 = P(b.c[0], b.c[1] - 0.5), X = [(jx[0] - jx0[0]) / s0, (jx[1] - jx0[1]) / s0], Y = [(jy[0] - jy0[0]) / s0, (jy[1] - jy0[1]) / s0];   // 카메라가 차 쪽으로 돈 만큼 사진이 기울어 보이던 것(PM 2026-12-24): 바닥의 가로 · 세로 방향을 화면 원근에 맞춘다
      g.transform(X[0] * cp - Y[0] * sp, X[1] * cp - Y[1] * sp, -(X[0] * sp + Y[0] * cp) / sE, -(X[1] * sp + Y[1] * cp) / sE, q[0], q[1]); g.drawImage(im, (i % PV.CO) * fw, Math.floor(i / PV.CO) * fh, fw, fh, -fw * k / 2, -(fh / 2 + PV.UP * ppm) * k, fw * k, fh * k); g.restore();
      if (mine && opts.blink) glow(g, b, h); };
    const block = (b, z) => { const cs = S.corners(b), n = cs.length; for (let i = 0; i < n; i++) { const p = cs[i], q = cs[(i + 1) % n], nx = q[1] - p[1], ny = -(q[0] - p[0]), mx = (p[0] + q[0]) / 2 - b.c[0], my = (p[1] + q[1]) / 2 - b.c[1], out = nx * mx + ny * my > 0 ? ny : -ny; if (out < 0) fill([[...p, 0], [...q, 0], [...q, z], [...p, z]], C.side); } fill(cs.map(p => [...p, z]), C.top); };
    const st = sc.obs.map(o => [o.b.c[1], () => o.car ? car(o.b, o.b.h, o.model, light ? "clayL" : "clayD") : block(o.b, o.label === "기둥" ? 0.9 : 0.35)]);
    const mine = () => car(snap.body, snap.pose.h, spec.key, "own", true); if (!up) st.push([snap.body.c[1], mine]);
    if (snap.hazard) { const hz = snap.hazard, x = hz.pos[0], y = hz.pos[1]; st.push([y, () => { const ring = []; for (let i = 0; i < 24; i++) ring.push([x + Math.cos(i / 24 * 2 * PI) * (hz.r + 0.45), y + Math.sin(i / 24 * 2 * PI) * (hz.r + 0.45)]); fill(ring, "rgba(255,70,70,.30)"); line(ring, "#FF4646", Math.max(2, 0.06 * scale), null, true);
      const a = P(x, y, 0); hazSprite(g, hz, S, a[0], a[1], sAt(x, y) * 1.25, hz.vel[0] < 0); }]); }   // 작은 그림이라 1.25배
    st.sort((a, b) => b[0] - a[0]).forEach(q => q[1]()); if (up) { /* 구운 차 그림은 비스듬히 서 있어 자르면 깨진다: 벽 너머만 가린다 */ avmMask(g, W, H, P, S, snap.body, { env: sc.env, obs: sc.obs.filter(o => !o.car) }, sc0, snap0.pose); line(S.corners(sc.slot), C.slot, mk * 1.2, null, true); mine(); }
    { const fg = g.createLinearGradient(0, 0, 0, H * 0.09); fg.addColorStop(0, C.floor); fg.addColorStop(1, light ? "rgba(247,248,250,0)" : "rgba(29,30,33,0)"); g.fillStyle = fg; g.fillRect(0, 0, W, H * 0.09); }   // 먼 쪽은 옅게
    return { P, scale, X: x => P(x, T[1])[0], Y: y => P(T[0], y)[1] };
  }
  // 개편 시안: 어라운드뷰를 내 차 고정 · 앞이 위로 돌려 그릴 때 글자만 바로 세운다(opts.textRot)
  function ft(g, opts, s, x, y) { if (opts && opts.noText) return; if (!opts || !opts.textRot) return g.fillText(s, x, y); g.save(); g.translate(x, y); g.rotate(opts.textRot); if (opts.textZ) g.scale(opts.textZ, opts.textZ); g.fillText(s, 0, 0); g.restore(); }
  function drawTopView(g, W, H, S, spec, snap, sc, steer, opts) {
    // 보이는 범위 = 장면 범위 + 시작 자세(차가 출발할 때 어라운드뷰 밖으로 잘리던 것). 장면마다 한 번 재서 고정(흔들리지 않게)
    if (!sc._vb) { let x0 = sc.bounds.c[0] - sc.bounds.hx, x1 = sc.bounds.c[0] + sc.bounds.hx, y0 = sc.bounds.c[1] - sc.bounds.hy, y1 = sc.bounds.c[1] + sc.bounds.hy;
      for (const q of S.corners(S.body(spec, sc.start))) { x0 = Math.min(x0, q[0] - 1.2); x1 = Math.max(x1, q[0] + 1.2); y0 = Math.min(y0, q[1] - 0.8); y1 = Math.max(y1, q[1] + 0.8); }
      sc._vb = { c: [(x0 + x1) / 2, (y0 + y1) / 2], hx: (x1 - x0) / 2, hy: (y1 - y0) / 2 }; }
    const G = typeof self !== "undefined" ? self.SSOK_3D : null, pend = typeof document !== "undefined" && !(G && (G.ready || G.failed)) && performance.now() < 20000;   // 3D 를 불러오는 중
    if (opts.flat !== true && !(pend && opts.frame) && pvReady(spec, sc, !!opts.light)) return drawParkView(g, W, H, S, spec, snap, sc, steer, opts);
    if (opts.flat !== true && pend) { const fl = opts.light ? "#F7F8FA" : "#1D1E21", k = Math.min(W / (sc._vb.hx * 2), H / (sc._vb.hy * 2)) * 0.96, X = x => W / 2 + (x - sc._vb.c[0]) * k, Y = y => H / 2 - (y - sc._vb.c[1]) * k; g.fillStyle = fl; g.fillRect(0, 0, W, H); opts.floorOut = fl; return { X, Y, scale: k }; }   // 예전 그림이 잠깐 비치지 않게 빈 바닥만(PM 2026-12-24)
    const VB = sc._vb, scale = Math.min(W / (VB.hx * 2), H / (VB.hy * 2)) * 0.96, ox = W / 2 - VB.c[0] * scale, oy = H / 2 + VB.c[1] * scale;
    const X = x => ox + x * scale, Y = y => oy - y * scale;
    const poly = (pts, fill, stroke, lw, dash) => { g.beginPath(); pts.forEach((p, i) => i ? g.lineTo(X(p[0]), Y(p[1])) : g.moveTo(X(p[0]), Y(p[1]))); g.closePath(); if (fill) { g.fillStyle = fill; g.fill(); } if (stroke) { g.setLineDash(dash || []); g.strokeStyle = stroke; g.lineWidth = lw; g.stroke(); g.setLineDash([]); } };
    const env = sc.env || "underground", under = env === "underground", light = !!opts.light;
    // 라이트 테마(플레오스 심플): 밝은 회색 아스팔트 + 진한 회색 주차선. 다크: 원래 어두운 바닥
    const PAL = light ? { floor: "#F7F8FA", mark: "#C7C9CE", slot: "#0064FF", fill: "rgba(26,102,240,.14)", wall: "#E0E1E6", pdw0: "#E0E1E6" }
                      : { floor: "#1D1E21", mark: "#44464E", slot: "#6AA5FF", fill: "rgba(74,144,255,.22)", wall: "#313236", pdw0: "#313236" };   // 플레오스 basic 색
    g.fillStyle = PAL.floor; g.fillRect(0, 0, W, H); opts.floorOut = PAL.floor;
    sc.marks.forEach(m => { if (sc.kind !== "angled") return poly(S.corners(m), null, PAL.mark, Math.max(1.5, 0.12 * scale)); const cs = S.corners(m); g.strokeStyle = PAL.mark; g.lineWidth = Math.max(1.5, 0.12 * scale); g.setLineDash([]); for (const i of [1, 3]) { g.beginPath(); g.moveTo(X(cs[i][0]), Y(cs[i][1])); g.lineTo(X(cs[(i + 1) % 4][0]), Y(cs[(i + 1) % 4][1])); g.stroke(); } });
    poly(S.corners(sc.slot), PAL.fill, PAL.slot, Math.max(2, 0.12 * scale));
    for (const o of sc.obs) {
      if (o.car) { drawCarTop(g, X, Y, scale, o.b, o.color || "#8a8d94", false, false, o.model, S, light); continue; }
      if (o.label === "기둥") { poly(S.corners(o.b), light ? "#C7C9CE" : "#686A72", null); continue; }
      poly(S.corners(o.b), PAL.wall, null);
    }
    const pr = (st, range, n, col, lw, dash) => { const [L, R] = S.path(spec, snap.pose, st, snap.reverse, range, n); [L, R].forEach(P => { g.beginPath(); P.forEach((p, i) => i ? g.lineTo(X(p[0]), Y(p[1])) : g.moveTo(X(p[0]), Y(p[1]))); g.setLineDash(dash || []); g.strokeStyle = col; g.lineWidth = lw; g.lineCap = "round"; g.stroke(); g.setLineDash([]); }); };
    if (opts.guide !== false) { pr(0, 3, 2, "rgba(80,170,255,.9)", 2, [8, 6]); pr(steer, 4, 40, "#ffd228", 3.5); pr(steer, 0.5, 6, "#ff4d4d", 4);
      // 차량 중앙 연장선(조향 연동, 흰 점선) + 범퍼에서 2 m 눈금 — 현대 GEN5 후방 탑 뷰 규약(리서치 2026-10-27). TopDraw 와 같다
      const [CL, CR] = S.path(spec, snap.pose, steer, snap.reverse, 4, 40), C = CL.map((p, i) => [(p[0] + CR[i][0]) / 2, (p[1] + CR[i][1]) / 2]);
      g.beginPath(); C.forEach((p, i) => i ? g.lineTo(X(p[0]), Y(p[1])) : g.moveTo(X(p[0]), Y(p[1]))); g.setLineDash([5, 6]); g.strokeStyle = light ? "rgba(40,44,52,.55)" : "rgba(255,255,255,.6)"; g.lineWidth = 1.5; g.stroke(); g.setLineDash([]);
      let acc = 0; for (let i = 1; i < C.length; i++) { acc += Math.hypot(C[i][0] - C[i - 1][0], C[i][1] - C[i - 1][1]); if (acc >= 2) { const dx = C[i][0] - C[i - 1][0], dy = C[i][1] - C[i - 1][1], n = Math.hypot(dx, dy) || 1, nx = -dy / n * 0.35, ny = dx / n * 0.35;
        g.beginPath(); g.moveTo(X(C[i][0] - nx), Y(C[i][1] - ny)); g.lineTo(X(C[i][0] + nx), Y(C[i][1] + ny)); g.strokeStyle = light ? "rgba(40,44,52,.75)" : "rgba(255,255,255,.85)"; g.lineWidth = 2; g.stroke();
        g.font = `600 ${Math.max(11, 0.38 * scale)}px 'Asta Sans', Pretendard, sans-serif`; g.fillStyle = light ? "rgba(40,44,52,.8)" : "rgba(255,255,255,.85)"; g.textAlign = "center"; g.textBaseline = "bottom"; ft(g, opts, "2 m", X(C[i][0] + nx * 1.9), Y(C[i][1] + ny * 1.9)); break; } } }
    // 실시간 고스트 차(연습 모드): 공식 경로를 1.5 m 앞서 가는 반투명 파란 차 윤곽(리서치 2026-10-27)
    if (opts.ghostCar) { const gc = opts.ghostCar, off = (spec.length - 2 * spec.rearOverhang) / 2, cx = gc.x + Math.cos(gc.h) * off, cy = gc.y + Math.sin(gc.h) * off;
      g.save(); g.translate(X(cx), Y(cy)); g.rotate(-gc.h); const L = spec.length * scale, Wd = spec.width * scale; g.globalAlpha = 0.55; g.fillStyle = "rgba(47,109,246,.35)"; g.strokeStyle = "#2f6df6"; g.lineWidth = Math.max(1.5, 0.06 * scale);
      g.beginPath(); if (g.roundRect) g.roundRect(-L / 2, -Wd / 2, L, Wd, Wd * 0.22); else g.rect(-L / 2, -Wd / 2, L, Wd); g.fill(); g.stroke();
      g.beginPath(); g.moveTo(L / 2 - Wd * 0.05, 0); g.lineTo(L / 2 - Wd * 0.45, -Wd * 0.3); g.lineTo(L / 2 - Wd * 0.45, Wd * 0.3); g.closePath(); g.fillStyle = "#2f6df6"; g.fill(); g.restore(); }
    // 목표 자세 유령(PM 2026-10-27 "전진 주차인지 후진 주차인지 딱 안 보인다"): 칸 안에 끝났을 때 차 자세를 점선으로, 앞코 삼각형 + 후진/전진 글자. 들어가면 지운다
    if (opts.ghost !== false && snap.phase !== "PARKED") { const gh = sc.kind === "perp_fwd" ? sc.slot.h + PI : sc.slot.h;
      g.save(); g.translate(X(sc.slot.c[0]), Y(sc.slot.c[1])); g.rotate(-gh); const L = spec.length * scale, Wd = spec.width * scale, col = light ? "rgba(40,44,52,.6)" : "rgba(255,255,255,.6)";
      g.setLineDash([6, 5]); g.strokeStyle = col; g.lineWidth = Math.max(1.5, 0.06 * scale); g.beginPath(); if (g.roundRect) g.roundRect(-L / 2, -Wd / 2, L, Wd, Wd * 0.22); else g.rect(-L / 2, -Wd / 2, L, Wd); g.stroke(); g.setLineDash([]);
      g.fillStyle = col; g.beginPath(); g.moveTo(L / 2 - Wd * 0.05, 0); g.lineTo(L / 2 - Wd * 0.45, -Wd * 0.3); g.lineTo(L / 2 - Wd * 0.45, Wd * 0.3); g.closePath(); g.fill();   // 앞코
      g.restore(); }   // 글자(P · 후진)는 화살표와 겹쳐 뺐다(PM 2026-12-24)
    const wr = S.wheelRad(spec, steer);
    [[spec.wheelbase, spec.width / 2 - 0.12, wr], [spec.wheelbase, -(spec.width / 2 - 0.12), wr]].forEach(([fx, sy, ang]) => {
      const cx = snap.pose.x + fx * Math.cos(snap.pose.h) - sy * Math.sin(snap.pose.h), cy = snap.pose.y + fx * Math.sin(snap.pose.h) + sy * Math.cos(snap.pose.h);
      poly(S.corners(S.obb([cx, cy], snap.pose.h + ang, 0.32, 0.11)), light ? "#313236" : "#686A72", null); });
    drawCarTop(g, X, Y, scale, snap.body, "#2f6df6", true, opts.blink, spec.key, S, light);
    // 주차 거리 경고 호(현대 PDW 꼴): 센서 8자리마다 띠 3개, 가까울수록 많이·빨갛게
    if (opts.pdw !== false && snap.phase !== "READY") { const sens = sensors(S, spec, snap, sc), b = snap.body;
      for (const sn of sens) { const lv = pdwLevel(sn.d); if (!lv) continue; const ang = Math.atan2(sn.p[1] - b.c[1], sn.p[0] - b.c[0]), base = Math.hypot(sn.p[0] - b.c[0], sn.p[1] - b.c[1]);
        for (let k = 1; k <= 3; k++) { const rr = (base + 0.12 + k * 0.2) * scale; g.beginPath(); g.arc(X(b.c[0]), Y(b.c[1]), rr, -(ang + 0.14), -(ang - 0.14)); g.strokeStyle = k <= lv ? PDW_COL[lv] : PAL.pdw0; g.lineWidth = Math.max(2, 0.1 * scale); g.lineCap = "round"; g.stroke(); } } }
    if (opts.stopMark) { const m = opts.stopMark, x = X(m.x), mh = m.h || 0, ml = m.h === undefined ? 2.4 : 1.7; g.setLineDash([6, 5]); g.strokeStyle = (opts.markCol || "#00AAD2"); g.lineWidth = Math.max(2, 0.06 * scale); g.beginPath(); g.moveTo(X(m.x - Math.sin(mh) * ml), Y(m.y + Math.cos(mh) * ml)); g.lineTo(X(m.x + Math.sin(mh) * ml), Y(m.y - Math.cos(mh) * ml)); g.stroke(); g.setLineDash([]);
      g.font = `600 ${Math.max(11, 0.45 * scale)}px 'Asta Sans', Pretendard, sans-serif`; g.textAlign = "center"; g.fillStyle = (opts.markCol || "#00AAD2"); if (!opts.textRot) ft(g, opts, opts.textRot ? "멈춤" : "여기서 멈춰요", x, Y(m.y + 2.4) - (opts.textRot ? 1.1 * scale : 6)); g.textAlign = "left"; }   // 연습 모드: 핸들을 돌릴 자리
    if (snap.hazard) { const hz = snap.hazard, x = X(hz.pos[0]), y = Y(hz.pos[1]), rr = Math.max(8, (hz.r + 0.12) * scale);
      g.beginPath(); g.arc(x, y, rr * 1.6, 0, 7); g.fillStyle = "rgba(255,70,70,.28)"; g.fill();                                      // 경고 테
      if (hz.type === "cart") { g.fillStyle = "#d7dae0"; g.strokeStyle = "#ff4646"; g.lineWidth = 2; g.beginPath(); g.rect(x - rr * 0.9, y - rr * 0.6, rr * 1.8, rr * 1.2); g.fill(); g.stroke(); }
      else { g.fillStyle = hz.type === "child" ? "#f2c94c" : "#3b6fd1"; g.beginPath(); g.ellipse(x, y, rr * 1.1, rr * 0.7, 0, 0, 7); g.fill();     // 어깨
        g.fillStyle = "#e9b58f"; g.beginPath(); g.arc(x, y, rr * 0.55, 0, 7); g.fill(); g.strokeStyle = "#ff4646"; g.lineWidth = 2; g.beginPath(); g.ellipse(x, y, rr * 1.1, rr * 0.7, 0, 0, 7); g.stroke(); } }
    return { X, Y, scale };
  }

  /** 결과 리플레이(탑뷰 애니메이션): i 번째 궤적 자세로 장면을 그리고, 공식 궤적(흰 점선)과 내 궤적(파란 실선, 뒷차축)을 겹친다 */
  /** 결과 그림의 범위 = 지나간 길 + 모범 길 + 파란 칸 + 여유(장면 전체를 담으면 사선에서 차가 작고 주차장 바깥이 보였다). ReplayView.kt 와 같은 식 */
  function replayFrame(S, spec, sc, trace, ghost) { const f = [1e9, -1e9, 1e9, -1e9], add = (x, y, m) => { f[0] = Math.min(f[0], x - m); f[1] = Math.max(f[1], x + m); f[2] = Math.min(f[2], y - m); f[3] = Math.max(f[3], y + m); };
    for (const q of S.corners(sc.slot)) add(q[0], q[1], 1.6); for (const p of [sc.start, ...trace.map(t => t.pose).filter(Boolean)]) for (const q of S.corners(S.body(spec, p))) add(q[0], q[1], 1.2); for (const p of ghost || []) add(p.x, p.y, 1.2); return f; }
  function drawReplayTop(g, W, H, S, spec, sc, trace, i, ghost, light, gaps, hits) {
    const tp = trace[Math.max(0, Math.min(i, trace.length - 1))], pose = tp.pose || sc.start;
    const snap = { pose, body: S.body(spec, pose), reverse: tp.v < 0, phase: "DRIVING", hazard: null };
    const tv = drawTopView(g, W, H, S, spec, snap, sc, tp.steer, { guide: false, pdw: false, light, ghost: false, frame: (trace._fr = trace._fr || replayFrame(S, spec, sc, trace, ghost)) }), scale = tv.scale, PP = tv.P || ((x, y) => [tv.X(x), tv.Y(y)]);
    const line = (pts, col, lw, dash) => { if (pts.length < 2) return; g.beginPath(); pts.forEach((p, k) => { const q = PP(p.x, p.y); k ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1]); }); g.setLineDash(dash || []); g.strokeStyle = col; g.lineWidth = lw; g.lineCap = "round"; g.lineJoin = "round"; g.stroke(); g.setLineDash([]); };
    const dk = light && !(G3() && G3().overview);   // 3D 바닥 위에서는 늘 흰 선
    if (ghost && ghost.length) line(ghost, dk ? "rgba(30,34,40,.7)" : "rgba(255,255,255,.9)", Math.max(2, 0.08 * scale), [8, 7]);
    { const go = trace.slice(0, i + 1).map(t => t.pose).filter(Boolean), w = Math.max(3, 0.11 * scale); line(go, dk ? "#14161B" : "#FFFFFF", w * 1.9); line(go, "#4D8BFF", w); }   // 흰 테두리: 파란 차 위에서도 보이게
    // 아래 글(시간 · 핸들 / 범례)은 알약 바탕 위에: 벽 띠와 겹쳐 읽히지 않던 것(2026-10-28)
    const fs = 30 * W / (g.canvas.clientWidth || W); g.font = `600 ${fs}px 'Asta Sans', system-ui, sans-serif`; g.textBaseline = "middle";
    const pill = (txt, x, right, col) => { const w = g.measureText(txt).width + fs * 1.1, h = fs * 1.8, x0 = right ? x - w : x, y0 = H - 8 - h; g.fillStyle = light ? "rgba(255,255,255,.88)" : "rgba(16,18,22,.82)"; g.beginPath(); if (g.roundRect) g.roundRect(x0, y0, w, h, h / 2); else g.rect(x0, y0, w, h); g.fill(); g.fillStyle = col; g.textAlign = "left"; g.fillText(txt, x0 + fs * 0.55, y0 + h / 2); };
    if (gaps) { const b = S.body(spec, pose), u = [Math.cos(pose.h), Math.sin(pose.h)], v = [-u[1], u[0]], sg = sc.forward ? 1 : -1;   // 내려서 보면: 차 옆에 간격(cm)
      const tag = (du, dv, cm) => { const [x, y] = PP(b.c[0] + u[0] * du + v[0] * dv, b.c[1] + u[1] * du + v[1] * dv), tx = `${cm} cm`, w = g.measureText(tx).width + fs * 0.8, h = fs * 1.5; g.fillStyle = "#0064FF"; g.beginPath(); if (g.roundRect) g.roundRect(x - w / 2, y - h / 2, w, h, h / 2); else g.rect(x - w / 2, y - h / 2, w, h); g.fill(); g.fillStyle = "#fff"; g.textAlign = "center"; g.fillText(tx, x, y + 1); };
      const off = fs * 2.1 / scale; tag(0, b.hy + off, gaps.left.cm); tag(0, -b.hy - off, gaps.right.cm); tag(sg * (b.hx + fs * 1.1 / scale), 0, gaps.end.cm); }
    // 부딪힌 곳: 그 순간이 지나면 빨간 점이 남는다
    for (const h of hits || []) if (h.t <= (tp.t || 0) + 0.02 || i >= trace.length - 1) { const [x, y] = PP(h.x, h.y); g.beginPath(); g.arc(x, y, fs * 0.5, 0, 2 * PI); g.fillStyle = "#E5322D"; g.fill(); g.lineWidth = fs / 7; g.strokeStyle = "#FFFFFF"; g.stroke(); }
    pill("파란 선 내 길, 점선 모범 길", W - 8, true, light ? "#3a3f48" : "#c9ced8"); g.textBaseline = "alphabetic"; g.textAlign = "left";
  }

  /** 핸들 아이콘(요즘 현대 핸들): 더블 D컷 림(디 올 뉴 아반떼) · 9시·3시·6시 3스포크(더 뉴 투싼) · 가로 허브에 모스 부호 H 점 네 개 · 12시 파란 점(가운데 표시) */
  /** 플랫 핸들(플레오스 시스템 아이콘 꼴): 얇은 검정 선 림 + 3스포크 + 허브 점 네 개 + 12시 파란 점. 모양은 아래 입체 핸들과 같다 */
  /** 핸들 = 2026 투싼 실제 핸들 사진(preview/ctl/wheel.webp). 사진 가운데 = 림의 중심 */
  let wheelIm = null;
  /** 핸들 사진의 바깥 테(5도마다 가운데에서의 거리, 0~1). 돌릴 차례에 두르는 파란 테두리가 사진 모양을 그대로 따라간다. WheelView.kt 와 같다 */
  let wheelEdge = null;
  function edgeOf(im) { const n = 200, c = document.createElement("canvas"); c.width = c.height = n; const q = c.getContext("2d", { willReadFrequently: true }); q.drawImage(im, 0, 0, n, n); const d = q.getImageData(0, 0, n, n).data, out = [];
    for (let i = 0; i < 72; i++) { const a = i * PI / 36; let r = n / 2 - 1; while (r > n / 4 && d[((n / 2 + Math.sin(a) * r) | 0) * n * 4 + ((n / 2 + Math.cos(a) * r) | 0) * 4 + 3] < 128) r -= 0.5; out.push(r / n); } return out; }
  function drawWheelFlat(g, size, steer, o) {
    g.clearRect(0, 0, size, size); if (!wheelIm) { if (typeof Image === "undefined") return; wheelIm = new Image(); wheelIm.src = PVB + "../preview/ctl/wheel.webp"; } if (!wheelIm.complete || !wheelIm.naturalWidth) return;
    g.save(); g.imageSmoothingQuality = "high"; g.translate(size / 2, size / 2); g.rotate(steer * PI / 180); g.drawImage(wheelIm, -size / 2, -size / 2, size, size);
    if (o && o.want) { wheelEdge = wheelEdge || edgeOf(wheelIm); const w = size / 70; g.beginPath(); wheelEdge.forEach((r, i) => { const a = i * PI / 36, k = r * size - w / 2; g.lineTo(Math.cos(a) * k, Math.sin(a) * k); }); g.closePath(); g.lineWidth = w; g.lineJoin = "round"; g.strokeStyle = "#4D8BFF"; g.stroke(); } g.restore();
  }
  function drawWheel(g, size, steer, flat) { if (flat) return drawWheelFlat(g, size, steer, typeof flat === "object" ? flat : null); const c = size / 2, r = size * 0.42; g.clearRect(0, 0, size, size); g.save(); g.translate(c, c); g.rotate(steer * PI / 180);
    const fy = r * 0.87, fx = Math.sqrt(1 - 0.87 * 0.87) * r, a = Math.atan2(fy, fx);   // 위아래 평평한 림
    const rim = () => { g.beginPath(); g.moveTo(-fx, -fy); g.lineTo(fx, -fy); g.arc(0, 0, r, -a, a); g.lineTo(-fx, fy); g.arc(0, 0, r, PI - a, PI + a); g.closePath(); };
    g.lineJoin = "round"; g.lineWidth = size * 0.12; g.strokeStyle = "#2a2e37"; rim(); g.stroke();
    g.lineWidth = size * 0.08; g.strokeStyle = "#3a3f4b"; rim(); g.stroke();
    g.lineWidth = size * 0.02; g.strokeStyle = "rgba(255,255,255,.12)"; g.beginPath(); g.arc(0, 0, r - size * 0.03, PI + a + 0.15, 2 * PI - a - 0.15); g.stroke();   // 윗쪽 하이라이트
    g.strokeStyle = "#b7bcc6"; g.lineWidth = size * 0.085; g.lineCap = "round"; g.beginPath();
    g.moveTo(-r + size * 0.06, -size * 0.01); g.lineTo(-size * 0.15, size * 0.025); g.moveTo(r - size * 0.06, -size * 0.01); g.lineTo(size * 0.15, size * 0.025); g.moveTo(0, size * 0.13); g.lineTo(0, fy - size * 0.03); g.stroke();
    const hw = size * 0.2, hh = size * 0.105; g.fillStyle = "#1d2027"; g.beginPath(); if (g.roundRect) g.roundRect(-hw, -hh, hw * 2, hh * 2, size * 0.04); else g.rect(-hw, -hh, hw * 2, hh * 2); g.fill();
    g.fillStyle = "#d6dae2"; for (const k of [-1.5, -0.5, 0.5, 1.5]) { g.beginPath(); g.arc(k * size * 0.06, 0, size * 0.022, 0, 7); g.fill(); }   // 모스 부호 H = ····
    g.fillStyle = "#00AAD2"; g.beginPath(); g.arc(0, -fy, size * 0.035, 0, 7); g.fill(); g.restore(); }

  /** 슬림 클러스터(PM 2026-10-26 '계기판도 진짜 차처럼 — 핸들 앞 9.9인치 패널'): 검정 유리 바 위에 흰 큰 숫자·얇은 막대 게이지. 낮·밤 상관없이 검정(물리 디스플레이).
   *  d = { kmh, gear:'P'|'R'|'N'|'D', realP, sigL, sigR(점멸 반영), brakeD, latch, steer, elapsed, hits, src } */
  function drawCluster(g, W, H, d) {
    const F = "'Asta Sans', Pretendard, system-ui, sans-serif"; g.clearRect(0, 0, W, H);
    const r = H * 0.16; g.beginPath(); if (g.roundRect) g.roundRect(0, 0, W, H, r); else g.rect(0, 0, W, H); g.fillStyle = "#0a0b0d"; g.fill();
    const gl = g.createLinearGradient(0, 0, 0, H); gl.addColorStop(0, "rgba(255,255,255,.09)"); gl.addColorStop(0.35, "rgba(255,255,255,.015)"); gl.addColorStop(1, "rgba(255,255,255,0)"); g.fillStyle = gl; g.fill();
    g.strokeStyle = "rgba(255,255,255,.10)"; g.lineWidth = 1; g.beginPath(); if (g.roundRect) g.roundRect(0.5, 0.5, W - 1, H - 1, r); else g.rect(0.5, 0.5, W - 1, H - 1); g.stroke();
    const pad = W * 0.045, dim = "#8d93a0", dim2 = "#4a4f59", wh = "#f4f5f7";
    g.textBaseline = "alphabetic";
    // 배치(PM 2026-10-28 "핸들 각도 왼쪽 · 시간 오른쪽 · 깜빡이는 실제 계기판처럼"): 현대 디지털 계기판처럼 깜빡이는 맨 위 양 끝 모서리,
    //   왼쪽 = ◀ · 핸들 각도(숫자만, 막대는 뺌 PM 2026-10-28), 가운데 = 속도, 오른쪽 = 시간(+실수) · ▶
    const lx = pad, rr = W - pad, ty = H * 0.3, ah = H * 0.17;
    const tri = (x, dir, on) => { const y = ty - H * 0.055; g.fillStyle = on ? "#35d07a" : "#262930"; if (on) { g.shadowColor = "rgba(53,208,122,.7)"; g.shadowBlur = H * 0.12; }
      g.beginPath(); g.moveTo(x + dir * ah, y); g.lineTo(x, y - ah * 0.62); g.lineTo(x, y + ah * 0.62); g.closePath(); g.fill(); g.shadowBlur = 0; };
    tri(lx + ah, -1, d.sigL); tri(rr - ah, 1, d.sigR);
    // 왼쪽: 핸들 각도
    const sa = Math.max(-540, Math.min(540, d.steer)); g.textAlign = "left"; g.font = `500 ${H * 0.15}px ${F}`; g.fillStyle = dim; g.fillText("핸들", lx + ah * 1.6, ty);
    g.font = `500 ${H * 0.34}px ${F}`; g.fillStyle = wh; g.fillText((sa > 0 ? "+" : sa < 0 ? "−" : "") + Math.abs(Math.round(sa)) + "°", lx, H * 0.8);
    // 가운데: 속도
    const cx = W / 2; g.font = `600 ${H * 0.56}px ${F}`; g.textAlign = "center"; g.fillStyle = wh; const sp = String(Math.round(d.kmh)); g.fillText(sp, cx, H * 0.8);
    const sw = g.measureText(sp).width; g.font = `500 ${H * 0.15}px ${F}`; g.fillStyle = dim; g.textAlign = "left"; g.fillText("km/h", cx + sw / 2 + H * 0.1, H * 0.8);
    // 오른쪽: 시간(+실수 초)
    g.textAlign = "right"; g.font = `500 ${H * 0.15}px ${F}`; g.fillStyle = dim; g.fillText("TIME", rr - ah * 1.6, ty);
    g.font = `500 ${H * 0.34}px ${F}`; g.fillStyle = wh; const ts = d.elapsed.toFixed(1) + "초"; g.fillText(ts, rr, H * 0.8);
    if (d.hits) { const tw = g.measureText(ts).width; g.font = `500 ${H * 0.15}px ${F}`; g.fillStyle = "#ff5a5a"; g.fillText("+" + d.hits * 5, rr - tw - H * 0.1, H * 0.8); }
    g.textAlign = "left";
    // 계기판 안내 팝업(실차 클러스터 팝업 자리): 예) 브레이크를 밟고 변속하세요
    if (d.msg) { g.font = `600 ${H * 0.17}px ${F}`; const tw = g.measureText(d.msg).width + H * 0.5, th = H * 0.36; g.beginPath(); if (g.roundRect) g.roundRect(cx - tw / 2, H / 2 - th / 2, tw, th, th / 2); else g.rect(cx - tw / 2, H / 2 - th / 2, tw, th); g.fillStyle = "#f4f5f7"; g.fill(); g.fillStyle = "#0a0b0d"; g.textAlign = "center"; g.textBaseline = "middle"; g.fillText(d.msg, cx, H / 2); g.textBaseline = "alphabetic"; g.textAlign = "left"; }
  }
  function drawReplay(g, W, H, trace) { g.fillStyle = "#15181f"; g.fillRect(0, 0, W, H); const T = trace; if (!T.length) return; const tmax = T[T.length - 1].t || 1, X = t => 20 + (W - 40) * t / tmax, Y = s => H / 2 - (H / 2 - 14) * s / 540;
    g.strokeStyle = "#2a2f3a"; g.lineWidth = 1; [-540, 0, 540].forEach(v => { g.beginPath(); g.moveTo(20, Y(v)); g.lineTo(W - 20, Y(v)); g.stroke(); });
    g.fillStyle = "#9aa3b2"; g.font = "20px 'Asta Sans', system-ui, sans-serif"; g.fillText("+540°", 24, Y(540) + 22); g.fillText("0°", 24, Y(0) - 6); g.fillText("−540°", 24, Y(-540) - 6);
    T.forEach((p, i) => { if (i === 0) return; g.fillStyle = p.v < 0 ? "rgba(255,179,64,.08)" : "rgba(74,158,255,.10)"; g.fillRect(X(T[i - 1].t), 14, Math.max(1, X(p.t) - X(T[i - 1].t)), H - 28); });
    g.strokeStyle = "#ffb340"; g.lineWidth = 3; g.beginPath(); T.forEach((p, i) => i ? g.lineTo(X(p.t), Y(p.steer)) : g.moveTo(X(p.t), Y(p.steer))); g.stroke(); }

  function drawPreview(g, W, H, S, spec, sc, light) { const snap = { pose: sc.start, body: S.body(spec, sc.start), reverse: !sc.forward, phase: "READY", hazard: null }; const y1 = Math.max(sc.start.y + 3.6, sc.slot.c[1] + 4.4), x = sc.slot.c[0], sx = sc.start.x, fr = [Math.min(x - 5.4, sx - 1.9), Math.max(x + 5.4, sx + spec.length - 0.3), Math.min(sc.start.y - 2.2, sc.slot.c[1] - (Math.abs(Math.cos(sc.slot.h)) > 0.7 ? 1.9 : 3.3)), y1]; for (const q of S.corners(sc.slot)) { fr[0] = Math.min(fr[0], q[0] - 0.4); fr[1] = Math.max(fr[1], q[0] + 0.4); fr[2] = Math.min(fr[2], q[1] - 0.4); fr[3] = Math.max(fr[3], q[1] + 0.4); }   /* 파란 칸은 늘 다 보인다(사선 칸 아래 모서리가 잘리던 것, 외부 평가 16차) */ drawTopView(g, W, H, S, spec, snap, sc, 0, { guide: false, light, hi: true, frame: fr }); }   // 홈 미리보기에도 목표 자리 점선(고르기 전에 전진·후진이 보이게)

  return { STATS, PAINT, drawCamera, drawMirror, mirrorSees, drawTopView, pvReady, drawPreview, drawWheel, drawCluster, drawReplay, drawReplayTop, UPX, sensors, pdwLevel, REAR, FRONT, SIDE };
});
