// 쏙 조작판 — Pleos Virtual Console(127.0.0.1:8088) 페이지 안에 띄워 핸들·브레이크·비상등을 연속으로 보낸다.
// 쓰는 법: Virtual Console 을 Chrome 으로 연 뒤 Chrome 확장(extension 폴더, 설치하면 저절로 뜬다) 또는 F12 › Console 에 이 파일 내용을 붙여 넣고 Enter(demo-start.bat 이 클립보드에 복사해 둔다). 이 파일을 고치면 extension/pad.js 와 pad-bookmarklet.txt 를 다시 만든다(tests/pad-sync.mjs 가 본다). 북마크 방식은 새 Virtual Console 에서 안 된다.
// 같은 출처(8088)에서 도니 CORS 없이 Virtual Console HTTP 명령을 그대로 쓴다(CLAUDE.md 실측 절차와 같은 명령).
// 조작: ← → (A D) 핸들 · Shift 빠르게 · ↑ 또는 0 가운데로 · ↓ 누르는 동안 브레이크 · Space 브레이크 밟기/떼기 고정 · H 비상등 · M 조작판 접기 · 마우스로 핸들 끌기 · 게임패드 왼쪽 스틱/트리거
// 브레이크는 밟음/뗌 두 값뿐이다(실차 Vehicle SDK BrakePedalStatus). 앱 1.1.0 부터 밟으면 바로 정지, 떼면 크리핑까지 서서히 → ↓ 를 짧게 떼었다 눌러 조금씩 움직인다
(() => {
  if (window.__ssokPad) { window.__ssokPad.toggle(); return; }
  const MAX = 540, RATE = 420, FAST = 900;          // 핸들 ±540°, 키를 누르고 있으면 초당 420°(Shift 900°)
  const st = { steer: 0, brake: true, held: null, haz: false, keys: {}, sent: "", hazSent: null, ok: 0, fail: 0, min: false, center: false };

  // ── 화면(그림자 DOM: 콘솔 페이지 스타일과 섞이지 않게) ──
  const host = document.createElement("div"); host.style.cssText = "position:fixed;right:18px;bottom:18px;z-index:2147483647";
  const sh = host.attachShadow({ mode: "open" }); document.body.appendChild(host);
  sh.innerHTML = `<style>
    *{box-sizing:border-box;margin:0;font-family:Pretendard,"Malgun Gothic",system-ui,sans-serif}
    .p{width:300px;padding:18px 18px 14px;border-radius:22px;background:#0b0c0f;color:#f2f2ee;box-shadow:0 20px 60px rgba(0,0,0,.45);user-select:none}
    .h{display:flex;justify-content:space-between;align-items:center;font-size:13px;color:#8b8e95;margin-bottom:8px}
    .h b{color:#d6f22a;font-size:15px;letter-spacing:.04em}
    .dot{width:8px;height:8px;border-radius:50%;background:#555;display:inline-block;margin-right:6px}
    .dot.on{background:#3ad07a}.dot.bad{background:#ff4b3e}
    .w{width:200px;height:200px;margin:4px auto 0;display:block;cursor:grab;touch-action:none}
    .w:active{cursor:grabbing}
    .deg{text-align:center;font-size:40px;font-weight:800;letter-spacing:-.03em;font-variant-numeric:tabular-nums;margin-top:2px}
    .row{display:flex;gap:8px;margin-top:12px}
    .b{flex:1;height:54px;border-radius:14px;border:0;font-size:15px;font-weight:700;cursor:pointer;background:#1d1f24;color:#e8e9eb}
    .b.on{background:#ff4b3e;color:#fff}.b.hz.on{background:#ffb020;color:#1a1200}
    .k{margin-top:10px;font-size:11.5px;line-height:1.6;color:#6f737b;text-align:center}
    .mini .w,.mini .row,.mini .k{display:none}.mini{width:180px}
  </style>
  <div class="p"><div class="h"><b>SSOK PAD 1.2</b><span><i class="dot"></i><span class="stt">연결 확인 중</span></span></div>
    <svg class="w" viewBox="-100 -100 200 200"><g class="rot">
      <circle r="86" fill="none" stroke="#2a2d33" stroke-width="16"/><circle r="86" fill="none" stroke="#3a3d44" stroke-width="2"/>
      <rect x="-9" y="-95" width="18" height="18" rx="4" fill="#d6f22a"/>
      <path d="M-78 0 H-26 M26 0 H78 M0 26 V78" stroke="#2a2d33" stroke-width="16" stroke-linecap="round"/>
      <circle r="26" fill="#16181c" stroke="#2a2d33" stroke-width="4"/></g></svg>
    <div class="deg">0°</div>
    <div class="row"><button class="b brk on">브레이크</button><button class="b hz">비상등</button></div>
    <div class="k">← → 핸들 · Shift 빠르게 · ↑ 가운데<br>↓ 브레이크(떼면 서서히 출발) · Space 고정 · H 비상등</div></div>`;
  const $ = s => sh.querySelector(s);
  const rot = $(".rot"), deg = $(".deg"), brk = $(".brk"), hz = $(".hz"), dot = $(".dot"), stt = $(".stt"), panel = $(".p");

  // ── 보내기: 바뀐 것만, 초당 12번까지 ──
  async function put(path) {
    try { const r = await fetch(path, { method: "PUT" }); if (!r.ok) throw new Error(r.status); st.ok++; return true; }
    catch (e) { st.fail++; return false; }
  }
  // 한 번에 하나만 보낸다: 에뮬레이터가 느릴 때 요청이 줄을 서서 지연이 쌓이지 않게, 끝나면 그때의 최신 값만(2026-12-01 노트북 5초 지연)
  let busy = false;
  async function flush() {
    if (busy) return; busy = true;
    try {
      const q = `/vehicle/controls?speed=0&accelerator=0&brake=${st.brake ? 100 : 0}&steering=${Math.round(st.steer)}`;
      if (q !== st.sent) { st.sent = q; await put(q); }
      if (st.haz !== st.hazSent) { st.hazSent = st.haz; await put(`/vehicle/lights?feature=hazard&value=${st.haz}`); }
    } finally { busy = false; }
    const good = st.ok > 0 && st.fail === 0, bad = st.fail > 0;
    dot.className = "dot" + (bad ? " bad" : good ? " on" : ""); stt.textContent = bad ? `보내기 실패 ${st.fail}` : good ? "차 신호 보내는 중" : "연결 확인 중";
  }
  setInterval(flush, 80);

  // ── 키보드·게임패드·마우스 → 핸들 각도 ──
  const typing = e => /input|textarea|select/i.test(e.target.tagName);
  addEventListener("keydown", e => {
    if (typing(e)) return; const k = e.key.toLowerCase();
    if (["arrowleft", "arrowright", "a", "d", "shift"].includes(k)) { st.keys[k] = true; st.center = false; e.preventDefault(); }
    else if (k === "arrowup" || k === "0") { st.center = true; e.preventDefault(); }
    else if (k === "arrowdown") { if (!e.repeat) { st.held = st.brake; setBrake(true); } e.preventDefault(); }   // 누르는 동안만 밟음, 떼면 원래대로
    else if (k === " ") { setBrake(!st.brake); e.preventDefault(); }
    else if (k === "h") setHaz(!st.haz);
    else if (k === "m") toggle();
  }, true);
  addEventListener("keyup", e => { const k = e.key.toLowerCase(); st.keys[k] = false; if (k === "arrowdown" && st.held !== null) { setBrake(st.held); st.held = null; } }, true);
  function setBrake(on) { st.brake = on; brk.classList.toggle("on", on); brk.textContent = on ? "브레이크 밟음" : "브레이크 뗌"; }
  function setHaz(on) { st.haz = on; hz.classList.toggle("on", on); }
  brk.onclick = () => setBrake(!st.brake); hz.onclick = () => setHaz(!st.haz);
  setBrake(true);

  // 마우스로 핸들 끌기(앱 핸들과 같은 방식: 중심 둘레 각도 변화만큼)
  const wheel = $(".w"); let drag = null;
  const ang = e => { const r = wheel.getBoundingClientRect(); return Math.atan2(e.clientY - (r.top + r.height / 2), e.clientX - (r.left + r.width / 2)) * 180 / Math.PI; };
  wheel.addEventListener("pointerdown", e => { drag = ang(e); st.center = false; wheel.setPointerCapture(e.pointerId); });
  wheel.addEventListener("pointermove", e => { if (drag == null) return; const a = ang(e); let d = a - drag; if (d > 180) d -= 360; if (d < -180) d += 360; drag = a; st.steer = Math.max(-MAX, Math.min(MAX, st.steer + d)); });
  wheel.addEventListener("pointerup", () => { drag = null; });

  let last = performance.now(), padBrk = false;
  function loop(now) {
    const dt = Math.min(.05, (now - last) / 1000); last = now;
    const fast = st.keys.shift ? FAST : RATE;
    const dir = (st.keys.arrowright || st.keys.d ? 1 : 0) - (st.keys.arrowleft || st.keys.a ? 1 : 0);
    if (dir) st.steer += dir * fast * dt;
    if (st.center) { const s = Math.sign(st.steer), m = Math.abs(st.steer) - RATE * 1.5 * dt; st.steer = m <= 0 ? 0 : s * m; if (!st.steer) st.center = false; }
    const gp = navigator.getGamepads ? [...navigator.getGamepads()].find(Boolean) : null;   // 게임패드(있으면): 왼쪽 스틱 = 핸들, 트리거 = 브레이크
    if (gp) { const x = gp.axes[0] || 0; if (Math.abs(x) > .08) st.steer = x * MAX;
      const t = ((gp.buttons[6] && gp.buttons[6].value) || 0) > .3 || ((gp.buttons[7] && gp.buttons[7].value) || 0) > .3;
      if (t !== padBrk) { padBrk = t; setBrake(t); } }
    st.steer = Math.max(-MAX, Math.min(MAX, st.steer));
    rot.setAttribute("transform", `rotate(${st.steer})`);
    deg.textContent = (st.steer > 0 ? "+" : st.steer < 0 ? "−" : "") + Math.abs(Math.round(st.steer)) + "°";
    requestAnimationFrame(loop);
  }
  requestAnimationFrame(loop);

  function toggle() { st.min = !st.min; panel.classList.toggle("mini", st.min); }
  window.__ssokPad = { toggle, state: st };
})();
