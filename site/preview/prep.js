/** 의자 · 핸들 · 룸미러 맞추기 그림. 사진은 prep/ 안에 있고, 같은 자리에서 찍은 장면을 단계별로 갈아 끼운다.
 *  seat0(가까움) ~ seat4(멂), wheel0(낮음) · wheel2(높음). 알맞은 자리는 seat2 = 바탕 사진 */
self.SSOK_PREP = (() => {
  const base = (document.currentScript && document.currentScript.src || "").replace(/[^/]*$/, "") + "prep/", IM = {}, NAMES = ["seat0", "seat1", "seat2", "seat3", "seat4", "wheel0", "wheel2", "room", "back"], API = { ready: false };
  let asked = false, last = null, prev = null, t0 = 0;
  API.load = () => { if (asked) return; asked = true; Promise.all(NAMES.map(n => { const im = IM[n] = new Image(); im.src = base + n + ".webp"; return im.decode(); })).then(() => { API.ready = true; dispatchEvent(new Event("ssokprep")); }).catch(() => { asked = false; API.failed = true; dispatchEvent(new Event("ssokprep")); }); };
  /** 화면을 꽉 채우되 (fx, fy) 가 가운데에 오게 */
  const cover = (im, W, H, fx, fy, vw) => { const k = Math.max(W / (im.width * vw), H / im.height), w = im.width * k, h = im.height * k, cl = (v, lo) => Math.min(0, Math.max(lo, v)); return { x: cl(W / 2 - fx * w, W - w), y: cl(H / 2 - fy * h, H - h), w, h }; };
  /** 의자 · 핸들. name = 그림 이름. 바뀔 때 0.16초 동안 겹쳐 넘긴다. 돌려주는 값 = 그림 폭 · 높이(끌기 환산용) */
  API.scene = (g, W, H, name, again) => { const now = performance.now(); if (name !== last) { prev = last; last = name; t0 = now; } const im = IM[name], b = cover(im, W, H, 0.44, 0.44, 1), a = prev ? Math.min(1, (now - t0) / 160) : 1;
    g.imageSmoothingQuality = "high"; if (a < 1) g.drawImage(IM[prev], b.x, b.y, b.w, b.h); g.globalAlpha = a; g.drawImage(im, b.x, b.y, b.w, b.h); g.globalAlpha = 1; if (a < 1) requestAnimationFrame(again); else prev = null; return b; };
  API.reset = () => { last = prev = null; };
  /** 룸미러: 유리 자리가 뚫린 사진 아래로 뒷모습 사진을 움직인다. mx, my = 어긋난 각도 */
  API.room = (g, W, H, mx, my) => { const im = IM.room, G = { x: 0.2406, y: 0.3208, w: 0.5165, h: 0.2646 }, vw = Math.max(0.62, Math.min(1, W / H / (im.width / im.height))), b = cover(im, W, H, G.x + G.w / 2, 0.5, vw), bk = IM.back; g.imageSmoothingQuality = "high";
    const gx = b.x + G.x * b.w, gy = b.y + G.y * b.h, gw = G.w * b.w, gh = G.h * b.h, k = gw / (bk.width * 0.74), w = bk.width * k, h = bk.height * k, cl = (v, m) => Math.max(-m, Math.min(m, v)), CY = 0.355;   // 뒷유리 가운데 = 사진의 (0.5, 0.355)
    g.save(); g.beginPath(); g.rect(gx, gy, gw, gh); g.clip(); g.translate(gx + gw / 2 + cl(mx / 40, 1) * (w - gw) / 2, gy + gh / 2 + (my > 0 ? cl(my / 30, 1) * (CY * h - gh / 2) : cl(my / 30, 1) * ((1 - CY) * h - gh / 2) * 0.6)); g.scale(-1, 1); g.drawImage(bk, -w / 2, -CY * h, w, h); g.restore(); g.drawImage(im, b.x, b.y, b.w, b.h); };
  return API; })();
