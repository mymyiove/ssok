/* 쏙 SSOK — 3D 장면(브라우저 시안). view.js 의 카메라(후방·전방·사이드미러)가 그리던 바닥·주차선·차·기둥·벽·사람을 WebGL(three.js)로 그린다.
 * 좌표·카메라는 view.js 와 같은 값(핀홀)이라, 그 위에 view.js 가 그리는 가이드선·거리 글자가 바닥에 그대로 맞는다. WebGL 이 없거나 준비 전이면 view.js 가 종전 그림으로 그린다.
 * 차 모델(CC BY 4.0): 2015 Hyundai Tucson © razor24 · Kia Sportage (SL 2011-2014) © farhad.Guli (Sketchfab). 조명 환경: Poly Haven parking_garage (CC0). */
import * as THREE from "three";
import { GLTFLoader } from "./vendor/GLTFLoader.js";
import { RGBELoader } from "./vendor/RGBELoader.js";
import { mergeGeometries } from "./vendor/BufferGeometryUtils.js";

const API = { ready: false, failed: false, frames: 0, ms: 0 };
self.SSOK_3D = API;
const V3 = (x, y, z) => new THREE.Vector3(x, z || 0, -y);   // 시뮬 (x, y, 높이 z) → three (x, 높이, −y)

let R, pm, envTex, MODELS = {}, cur = null, shadowStamp = -1;
const paintCache = new Map();

function tex(w, h, draw, rep) { const c = document.createElement("canvas"); c.width = w; c.height = h; draw(c.getContext("2d"), w, h); const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8; if (rep) { t.wrapS = t.wrapT = THREE.RepeatWrapping; t.repeat.set(rep, rep); } return t; }
function rnd(seed) { let s = seed >>> 0; return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; }; }

/** 모델 하나를 '길이 1 · 앞이 +X · 바닥 0 · 가운데 원점'으로 맞추고, 재질별로 한 덩어리로 합친다(그리는 횟수를 줄인다) */
function prep(gltf, paintRe, glassRe) {
  const g = gltf.scene; g.updateMatrixWorld(true);
  const by = new Map(), wh = {};   // wh: 바퀴 넷(FR · FL · BR · BL)은 따로 둔다 → 굴러가고(앞바퀴는 꺾이고)
  const wheelOf = o => { for (let p = o; p; p = p.parent) { const m = /_(FR|FL|BR|BL)_wheel/.exec(p.name || ""); if (m) return m[1]; } return null; };
  g.traverse(o => { if (!o.isMesh) return; const geo = o.geometry.clone(); geo.applyMatrix4(o.matrixWorld);
    for (const k of Object.keys(geo.attributes)) if (k !== "position" && k !== "normal" && k !== "uv") geo.deleteAttribute(k);
    if (!geo.attributes.normal) geo.computeVertexNormals();
    if (!geo.attributes.uv) geo.setAttribute("uv", new THREE.BufferAttribute(new Float32Array(geo.attributes.position.count * 2), 2));
    const m = o.material, key = m.uuid, wk = /brake/i.test(m.name || "") ? null : wheelOf(o), map = wk ? (wh[wk] || (wh[wk] = new Map())) : by;
    if (!map.has(key)) map.set(key, { m, list: [] }); map.get(key).list.push(geo.index ? geo.toNonIndexed() : geo); });
  const box = new THREE.Box3(); const parts = [];
  for (const { m, list } of by.values()) { const geo = mergeGeometries(list, false); if (!geo) continue; geo.computeBoundingBox(); box.union(geo.boundingBox); parts.push({ geo, m }); }
  const wheels = []; for (const k of Object.keys(wh)) { const ps = []; for (const { m, list } of wh[k].values()) { const geo = mergeGeometries(list, false); if (!geo) continue; geo.computeBoundingBox(); box.union(geo.boundingBox); ps.push({ geo, m }); } wheels.push({ key: k, front: k[0] === "F", parts: ps }); }
  const size = box.getSize(new THREE.Vector3()), ctr = box.getCenter(new THREE.Vector3());
  const fix = new THREE.Matrix4().makeRotationY(Math.PI / 2).multiply(new THREE.Matrix4().makeScale(1 / size.z, 1 / size.z, 1 / size.z)).multiply(new THREE.Matrix4().makeTranslation(-ctr.x, -box.min.y, -ctr.z));
  for (const p of parts) { p.geo.applyMatrix4(fix); p.geo.computeBoundingSphere(); const n = p.m.name || "";
    p.kind = paintRe.test(n) ? "paint" : glassRe.test(n) ? "glass" : "keep"; p.m.envMapIntensity = 1; }
  for (const w of wheels) { const b = new THREE.Box3(); for (const p of w.parts) { p.geo.applyMatrix4(fix); p.geo.computeBoundingBox(); b.union(p.geo.boundingBox); } w.c = b.getCenter(new THREE.Vector3()); w.r = (b.max.y - b.min.y) / 2;
    for (const p of w.parts) { p.geo.translate(-w.c.x, -w.c.y, -w.c.z); p.geo.computeBoundingSphere(); p.geo.userData.keep = true; } }
  return { parts, wheels, width: size.x / size.z, height: size.y / size.z };
}
function paint(hex) { if (!paintCache.has(hex)) paintCache.set(hex, new THREE.MeshPhysicalMaterial({ color: new THREE.Color(hex), metalness: 0.55, roughness: 0.32, clearcoat: 1, clearcoatRoughness: 0.06 })); return paintCache.get(hex); }
const GLASS = new THREE.MeshPhysicalMaterial({ color: 0x0b0e11, metalness: 0.3, roughness: 0.05, transparent: true, opacity: 0.88, envMapIntensity: 1.5 });
/** 차 한 대: OBB(b.c · b.h · b.hx · b.hy)에 길이·폭을 맞춘다 → 보이는 차와 부딪히는 상자가 같다 */
function makeCar(kind, hex) { const M = MODELS[kind], grp = new THREE.Group();
  for (const p of M.parts) { const mesh = new THREE.Mesh(p.geo, p.kind === "paint" ? paint(hex) : p.kind === "glass" ? GLASS : p.m); mesh.castShadow = true; mesh.receiveShadow = p.kind !== "glass"; mesh.userData.cabin = p.kind === "glass"; grp.add(mesh); }
  grp.userData.wheels = M.wheels.map(w => { const steerG = new THREE.Group(), spin = new THREE.Group(); steerG.position.copy(w.c); steerG.add(spin); for (const p of w.parts) { const mesh = new THREE.Mesh(p.geo, p.m); mesh.castShadow = true; spin.add(mesh); } grp.add(steerG); return { steerG, spin, front: w.front, r: w.r }; });
  grp.userData.M = M; return grp; }
function placeCar(grp, b) { const M = grp.userData.M, L = b.hx * 2, sW = (b.hy * 2) / (M.width * L); grp.scale.set(L, L, L * sW); grp.position.set(b.c[0], 0, -b.c[1]); grp.rotation.y = b.h; }

const BLOB = () => tex(128, 128, (g, w, h) => { const r = g.createRadialGradient(w / 2, h / 2, 6, w / 2, h / 2, w / 2); r.addColorStop(0, "rgba(0,0,0,.7)"); r.addColorStop(0.65, "rgba(0,0,0,.42)"); r.addColorStop(1, "rgba(0,0,0,0)"); g.fillStyle = r; g.fillRect(0, 0, w, h); });
let blobTex, stripeTex;

/** 바닥에 붙는 띠·면을 한 덩어리로 모은다 */
class Flat { constructor() { this.p = []; }
  quad(a, b, c, d, y) { const ccw = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]) > 0;   // 위에서 봤을 때 앞면이 되게
    for (const q of ccw ? [a, b, c, a, c, d] : [a, c, b, a, d, c]) this.p.push(q[0], y, -q[1]); }
  band(a, b, w, y) { const dx = b[0] - a[0], dy = b[1] - a[1], L = Math.hypot(dx, dy) || 1, nx = -dy / L * w / 2, ny = dx / L * w / 2; this.quad([a[0] + nx, a[1] + ny], [b[0] + nx, b[1] + ny], [b[0] - nx, b[1] - ny], [a[0] - nx, a[1] - ny], y); }
  mesh(mat) { const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(this.p, 3)); g.computeVertexNormals(); const n = g.attributes.normal; for (let i = 0; i < n.count; i++) n.setXYZ(i, 0, 1, 0); const m = new THREE.Mesh(g, mat); m.receiveShadow = true; return m; } }

function boxAt(b, z0, z1, mat) { const m = new THREE.Mesh(new THREE.BoxGeometry(b.hx * 2, z1 - z0, b.hy * 2), mat); m.position.set(b.c[0], (z0 + z1) / 2, -b.c[1]); m.rotation.y = b.h; m.castShadow = m.receiveShadow = true; return m; }

const skyCache = {}; function skyTex(c) { const k = c.join(); if (!skyCache[k]) skyCache[k] = tex(4, 256, (g, w, h) => { const l = g.createLinearGradient(0, 0, 0, h); l.addColorStop(0, c[0]); l.addColorStop(0.62, c[1]); l.addColorStop(1, c[1]); g.fillStyle = l; g.fillRect(0, 0, w, h); }); return skyCache[k]; }
function build(S, spec, sc) {
  const env = API.env || sc.env || "underground", under = env === "underground", night = env === "night", rain = env === "rain";
  const scene = new THREE.Scene(), B = sc.bounds, cx = B.c[0], cy = B.c[1], ex = B.hx + 16, ey = B.hy + 16;
  const bg = under ? 0x101216 : night ? 0x0a0e18 : rain ? 0x7f8790 : 0xaebdd0;
  scene.background = under ? new THREE.Color(bg) : skyTex(night ? ['#05070f', '#141b2c'] : rain ? ['#565c64', '#8a9099'] : ['#5f86bd', '#c3d2e2']); scene.fog = new THREE.Fog(bg, under ? 16 : 28, under ? 46 : 80);
  scene.environment = envTex; scene.environmentIntensity = under ? 0.6 : night ? 0.22 : rain ? 0.55 : 0.8;
  // 바닥: 지하 = 초록 에폭시(매끈) · 밖 = 아스팔트. 얼룩·타이어 자국은 한 번 그린 무늬를 되풀이
  const r = rnd(7);
  const floorT = tex(1024, 1024, (g, w, h) => { const base = under ? [74, 89, 84] : night ? [58, 60, 66] : rain ? [51, 54, 60] : [78, 80, 85], amp = under ? 5 : 8;
    const im = g.createImageData(w, h), d = im.data; for (let i = 0; i < d.length; i += 4) { const n = (r() - 0.5) * amp * 2; d[i] = base[0] + n; d[i + 1] = base[1] + n; d[i + 2] = base[2] + n; d[i + 3] = 255; } g.putImageData(im, 0, 0);
    for (let i = 0; i < 60; i++) { const x = r() * w, y = r() * h, rr = 40 + r() * 160, dark = r() < 0.6, gr = g.createRadialGradient(x, y, 0, x, y, rr); gr.addColorStop(0, dark ? "rgba(0,0,0,.10)" : "rgba(255,255,255,.06)"); gr.addColorStop(1, "rgba(0,0,0,0)"); g.fillStyle = gr; g.fillRect(x - rr, y - rr, rr * 2, rr * 2); }
    g.globalAlpha = under ? 0.07 : 0.05; g.strokeStyle = "#0c0c0c"; g.lineWidth = 7; for (let i = 0; i < 7; i++) { g.beginPath(); const x = r() * w; g.moveTo(x, 0); g.bezierCurveTo(x + 120 * r(), h * 0.3, x - 120 * r(), h * 0.6, x + 60, h); g.stroke(); } }, 1);
  floorT.repeat.set(ex / (under ? 5 : 2), ey / (under ? 5 : 2));
  const floor = new THREE.Mesh(new THREE.PlaneGeometry(ex * 2, ey * 2), new THREE.MeshStandardMaterial({ map: floorT, roughness: under ? 0.42 : rain ? 0.25 : 0.9, metalness: 0, envMapIntensity: under ? 0.75 : rain ? 1.2 : 0.4 }));
  floor.rotation.x = -Math.PI / 2; floor.position.set(cx, 0, -cy); floor.receiveShadow = true; scene.add(floor);
  // 주차선(옆 칸) · 목표 칸(더 밝게) · 목표 표식 · 완료 색
  const lines = new Flat(), goal = new Flat(), mark = new Flat(), done = new Flat();
  const slotLines = (F, b, w, y, longOnly) => { const cs = S.corners(b); for (let i = 0; i < 4; i++) { if (longOnly && i % 2 === 0) continue; F.band(cs[i], cs[(i + 1) % 4], w, y); } };
  sc.marks.forEach(m => slotLines(lines, m, 0.12, 0.004, sc.kind === "angled")); slotLines(goal, sc.slot, 0.13, 0.006);
  { const u = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)], c = [sc.slot.c[0] + u[0] * sc.slot.hx * 0.4, sc.slot.c[1] + u[1] * sc.slot.hx * 0.4], cs = S.corners(S.obb(c, sc.slot.h, 0.35, 0.25)); mark.quad(cs[0], cs[1], cs[2], cs[3], 0.007); }
  { const cs = S.corners(sc.slot); done.quad(cs[0], cs[1], cs[2], cs[3], 0.005); }
  scene.add(lines.mesh(new THREE.MeshStandardMaterial({ color: night ? 0x9a9a96 : 0xd9d9d2, roughness: 0.75 })));
  scene.add(goal.mesh(new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.6, emissive: 0xffffff, emissiveIntensity: night ? 0.25 : 0.08 })));
  scene.add(mark.mesh(new THREE.MeshBasicMaterial({ color: 0x3ad17c, transparent: true, opacity: 0.75 })));
  const doneMesh = done.mesh(new THREE.MeshBasicMaterial({ color: 0x3ad17c, transparent: true, opacity: 0.3, depthWrite: false })); doneMesh.visible = false; scene.add(doneMesh);
  // 장애물: 차 · 기둥 · 벽 · 연석
  const pillarM = new THREE.MeshStandardMaterial({ color: 0xc4c5c1, roughness: 0.9 }), stripeM = new THREE.MeshStandardMaterial({ map: stripeTex, roughness: 0.6 });
  const wallM = new THREE.MeshStandardMaterial({ color: 0xb4b6b5, roughness: 0.92 }), bandM = new THREE.MeshStandardMaterial({ color: 0xe8b92a, roughness: 0.7 }), curbM = new THREE.MeshStandardMaterial({ color: 0x8b8d92, roughness: 0.95 });
  let k = 0;
  for (const o of sc.obs) {
    if (o.car) { const kind = (k++ % 3 === 1) ? "sportage" : "tucson", car = makeCar(kind, o.color || "#8a8d94"); placeCar(car, o.b); scene.add(car);
      const sh = new THREE.Mesh(new THREE.PlaneGeometry(o.b.hx * 2 + 0.5, o.b.hy * 2 + 0.5), new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false })); sh.rotation.set(-Math.PI / 2, 0, o.b.h); sh.position.set(o.b.c[0], 0.003, -o.b.c[1]); scene.add(sh); }
    else if (o.label === "기둥") { scene.add(boxAt(o.b, 0, 2.7, pillarM)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.01, o.b.hy + 0.01), 0.05, 1.05, stripeM)); }
    else if (o.label === "연석") scene.add(boxAt(o.b, 0, 0.15, curbM));
    else { scene.add(boxAt(o.b, 0, 2.7, wallM)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.008, o.b.hy + 0.008), 0.45, 0.6, bandM)); }
  }
  // 빛: 위에서 내려오는 주 조명 하나(그림자) + 주변광. 지하는 천장·형광등·보·배관
  const sun = new THREE.DirectionalLight(under ? 0xfff2dc : night ? 0x9fb4ff : 0xffffff, under ? 1.6 : night ? 0.35 : rain ? 0.9 : 2.2);
  sun.position.set(cx + (under ? 2 : 9), under ? 12 : 16, -cy + (under ? 3 : 7)); sun.target.position.set(cx, 0, -cy); sun.castShadow = true;
  const sr = Math.max(B.hx, B.hy) + 8; Object.assign(sun.shadow.camera, { left: -sr, right: sr, top: sr, bottom: -sr, near: 1, far: 40 }); sun.shadow.mapSize.set(2048, 2048); sun.shadow.bias = -0.0006; sun.shadow.normalBias = 0.03; sun.shadow.radius = under ? 7 : 3;
  scene.add(sun, sun.target, new THREE.HemisphereLight(under ? 0xdfe6ee : night ? 0x24304a : 0xdfe9f5, under ? 0x2c332d : 0x2a2a2a, under ? 0.5 : night ? 0.25 : 0.7));
  if (under) {
    const ceil = new THREE.Mesh(new THREE.PlaneGeometry(ex * 2, ey * 2), new THREE.MeshStandardMaterial({ color: 0x7e8284, roughness: 1 })); ceil.rotation.x = Math.PI / 2; ceil.position.set(cx, 2.75, -cy); scene.add(ceil);
    const tubes = [], beams = [], tubeM = new THREE.MeshBasicMaterial({ color: 0xfff6dd }), beamM = new THREE.MeshStandardMaterial({ color: 0x8f9395, roughness: 1 });
    const x0 = Math.floor((cx - B.hx - 10) / 5) * 5, x1 = cx + B.hx + 10;
    for (let x = x0; x <= x1; x += 5) for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const t = new THREE.BoxGeometry(0.3, 0.05, 2.6); t.translate(x, 2.66, -(y + 3)); tubes.push(t); }
    for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const b = new THREE.BoxGeometry(ex * 2, 0.32, 0.4); b.translate(cx, 2.6, -y); beams.push(b); }
    scene.add(new THREE.Mesh(mergeGeometries(tubes), tubeM), new THREE.Mesh(mergeGeometries(beams), beamM));
    const pipe = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.07, ex * 2, 10), new THREE.MeshStandardMaterial({ color: 0xb23a2f, roughness: 0.5, metalness: 0.3 })); pipe.rotation.z = Math.PI / 2; pipe.position.set(cx, 2.42, -(cy + 1.4)); scene.add(pipe);
  }
  // 내 차(사이드미러에서만 보인다) · 돌발(사람·아이·카트)
  const own = makeCar("tucson", "#2f6df6"); own.visible = false; scene.add(own);
  const hz = new THREE.Group(); hz.visible = false; scene.add(hz);
  return { sc, env, scene, own, hz, hzType: null, doneMesh, sun };
}

function buildHazard(grp, h) { grp.clear(); const type = h.type, r = h.r, H = h.height, M = c => new THREE.MeshStandardMaterial({ color: c, roughness: 0.8 });
  const add = (geo, mat, x, y, z) => { const m = new THREE.Mesh(geo, mat); m.position.set(x, y, z); m.castShadow = true; grp.add(m); return m; };
  if (type === "cart") { const wire = new THREE.MeshStandardMaterial({ color: 0xc9ccd3, roughness: 0.4, metalness: 0.7 });
    add(new THREE.BoxGeometry(0.9, 0.04, 0.6), wire, 0, 0.32, 0);
    for (const x of [-0.43, -0.15, 0.15, 0.43]) for (const z of [0.28, -0.28]) add(new THREE.BoxGeometry(0.03, 0.58, 0.03), wire, x, 0.63, z);
    for (const z of [-0.1, 0.1]) for (const x of [0.43, -0.43]) add(new THREE.BoxGeometry(0.03, 0.58, 0.03), wire, x, 0.63, z);
    for (const y of [0.6, 0.92]) { for (const z of [0.28, -0.28]) add(new THREE.BoxGeometry(0.9, 0.03, 0.03), wire, 0, y, z); for (const x of [0.43, -0.43]) add(new THREE.BoxGeometry(0.03, 0.03, 0.6), wire, x, y, 0); }
    for (const [x, z] of [[0.36, 0.24], [0.36, -0.24], [-0.36, 0.24], [-0.36, -0.24]]) { add(new THREE.CylinderGeometry(0.06, 0.06, 0.05, 12).rotateX(Math.PI / 2), M(0x1f2126), x, 0.06, z); add(new THREE.BoxGeometry(0.04, 0.2, 0.04), wire, x, 0.2, z); }
    add(new THREE.BoxGeometry(0.08, 0.06, 0.62), M(0xd8362f), -0.45, 0.96, 0); return; }
  const kid = type === "child", skin = M(0xe9b58f), shirt = M(kid ? 0xf2c94c : 0x3b6fd1), pants = M(kid ? 0x5a7bd1 : 0x2c3140), hair = M(kid ? 0x4a3328 : 0x2b211c), shoe = M(0x1a1c22);
  const legH = H * 0.47, lw = r * 0.3; grp.userData.legs = [];
  for (const s of [1, -1]) { const leg = new THREE.Group(); leg.position.set(0, legH, s * r * 0.42); const l = new THREE.Mesh(new THREE.CapsuleGeometry(lw, legH - lw * 2, 4, 10), pants); l.position.y = -legH / 2; l.castShadow = true; leg.add(l);
    const f = new THREE.Mesh(new THREE.BoxGeometry(lw * 2.8, 0.07, lw * 2.1), shoe); f.position.set(0.04, -legH + 0.035, 0); leg.add(f); grp.add(leg); grp.userData.legs.push(leg); }
  add(new THREE.CapsuleGeometry(r * 0.72, H * 0.38 - r * 1.1, 4, 12), shirt, 0, legH + H * 0.19, 0).scale.set(0.62, 1, 1);
  grp.userData.arms = []; for (const s of [1, -1]) { const arm = new THREE.Group(); arm.position.set(0, H * 0.82, s * (r * 0.78 + lw * 0.6)); const a = new THREE.Mesh(new THREE.CapsuleGeometry(lw * 0.75, H * 0.3 - lw, 4, 8), shirt); a.position.y = -H * 0.15; a.castShadow = true; arm.add(a);
    const hnd = new THREE.Mesh(new THREE.SphereGeometry(lw * 0.8, 10, 8), skin); hnd.position.y = -H * 0.32; arm.add(hnd); grp.add(arm); grp.userData.arms.push(arm); }
  add(new THREE.SphereGeometry(r * 0.55, 16, 12), skin, 0, H * 0.925, 0); add(new THREE.SphereGeometry(r * 0.57, 16, 12, 0, Math.PI * 2, 0, Math.PI * 0.55), hair, -0.01, H * 0.94, 0);
}

const cam = new THREE.PerspectiveCamera(60, 1, 0.08, 120);
/** view.js 가 부른다. g = 2D 캔버스, C = { pos:[x,y], yaw, h, pitch, hfov, mirror }. 그렸으면 true */
API.render = function (g, W, H, C, S, spec, snap, sc, opts) {
  if (!API.ready || R.getContext().isContextLost()) return false;
  const t0 = performance.now();
  try {
    if (!cur || cur.sc !== sc || cur.env !== (API.env || sc.env || "underground")) { if (cur) cur.scene.traverse(o => { if (o.geometry && !o.geometry.userData.keep) o.geometry.dispose(); }); cur = build(S, spec, sc); }
    const own = opts && (opts.ownSide || opts.ownBody); cur.own.visible = !!own; if (own) placeCar(cur.own, snap.body);
    // 내 차 바퀴: 간 거리만큼 굴리고, 앞바퀴는 핸들만큼 꺾는다(사이드미러에서 뒷바퀴가 도는 것이 보인다)
    { const ps = snap.pose, lp = cur.lastPose; if (lp && (lp.x !== ps.x || lp.y !== ps.y)) cur.travel = (cur.travel || 0) + (ps.x - lp.x) * Math.cos(ps.h) + (ps.y - lp.y) * Math.sin(ps.h); cur.lastPose = { x: ps.x, y: ps.y };
      const L = snap.body.hx * 2, wa = (snap.steer || 0) * (spec.maxWheelDeg / spec.maxSteer) * Math.PI / 180;
      for (const w of cur.own.userData.wheels) { w.spin.rotation.z = -(cur.travel || 0) / (w.r * L); if (w.front) w.steerG.rotation.y = -wa; } }
    const drv = !!(opts && opts.driver); if (cur.drv !== drv) { cur.drv = drv; cur.own.children.forEach(m => { if (m.userData.cabin) m.visible = !drv; }); }   // 운전석 눈: 유리·실내는 숨기고 보닛·기둥만
    cur.doneMesh.visible = snap.phase === "PARKED";
    const hz = snap.hazard; cur.hz.visible = !!hz;
    if (hz) { if (cur.hzType !== hz.type) { buildHazard(cur.hz, hz); cur.hzType = hz.type; } cur.hz.position.set(hz.pos[0], 0, -hz.pos[1]); cur.hz.rotation.y = snap.pose.h + Math.PI / 2;
      const moving = !hz.wasStopped || (hz.pauseLeft !== undefined && hz.pauseLeft <= 0), sw = moving ? Math.sin(performance.now() / 150) * 0.55 : 0.08;
      (cur.hz.userData.legs || []).forEach((l, i) => l.rotation.z = (i ? -1 : 1) * sw); (cur.hz.userData.arms || []).forEach((a, i) => a.rotation.z = (i ? 1 : -1) * sw * 0.8); }
    const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false);
    cam.near = 0.08; cam.fov = 2 * Math.atan(Math.tan(C.hfov / 2) * H / W) * 180 / Math.PI; cam.aspect = W / H; cam.updateProjectionMatrix();
    cam.position.set(C.pos[0], C.h, -C.pos[1]); const cp = Math.cos(C.pitch);
    cam.up.set(0, 1, 0); cam.lookAt(C.pos[0] + Math.cos(C.yaw) * cp, C.h - Math.sin(C.pitch), -(C.pos[1] + Math.sin(C.yaw) * cp));
    const stamp = Math.floor(t0 / 30); R.shadowMap.needsUpdate = stamp !== shadowStamp; shadowStamp = stamp;   // 그림자는 프레임에 한 번
    R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(cur.scene, cam);
    g.save(); g.setTransform(1, 0, 0, 1, 0, 0); if (C.mirror) { g.translate(W, 0); g.scale(-1, 1); } g.drawImage(cv, 0, cv.height - H, W, H, 0, 0, W, H); g.restore();
  } catch (e) { console.warn("3D", e); API.failed = true; API.ready = false; return false; }
  API.frames++; API.ms += performance.now() - t0; return true;
};

/** 3D 를 불러오는 동안 · 못 쓸 때 카메라 가운데에 한 줄(왜 종전 그림인지 보이게) */
function stat(t) { let e = document.getElementById("g3stat"); const host = document.querySelector(".view.cam"); if (!host) return; if (!t) { if (e) e.remove(); return; } if (!e) { e = document.createElement("div"); e.id = "g3stat"; e.className = "g3stat"; host.appendChild(e); } e.textContent = t; }
(async function init() {
  try {
    if (/[?&]3d=0/.test(location.search)) return;
    stat("3D 불러오는 중");
    const cv = document.createElement("canvas");
    R = new THREE.WebGLRenderer({ canvas: cv, antialias: true, alpha: false, powerPreference: "high-performance" });
    R.setPixelRatio(1); R.setSize(1280, 800, false); R.toneMapping = THREE.ACESFilmicToneMapping; R.toneMappingExposure = 1.05; R.outputColorSpace = THREE.SRGBColorSpace;
    R.shadowMap.enabled = true; R.shadowMap.type = THREE.PCFSoftShadowMap; R.shadowMap.autoUpdate = false;
    cv.addEventListener("webglcontextlost", e => { e.preventDefault(); }); cv.addEventListener("webglcontextrestored", () => { cur = null; });
    pm = new THREE.PMREMGenerator(R);
    const base = new URL("./3d/", import.meta.url).href;
    const [hdr, g1, g2] = await Promise.all([new RGBELoader().loadAsync(base + "parking_garage_1k.hdr"), new GLTFLoader().loadAsync(base + "tucson.glb"), new GLTFLoader().loadAsync(base + "sportage.glb")]);
    envTex = pm.fromEquirectangular(hdr).texture; hdr.dispose();
    MODELS.tucson = prep(g1, /^varnish$/, /^glass$/); MODELS.sportage = prep(g2, /^ethihad_gold$/, /^window_glass$/);
    for (const M of Object.values(MODELS)) for (const p of M.parts) p.geo.userData.keep = true;
    blobTex = BLOB(); stripeTex = tex(256, 256, (c, w, h) => { c.fillStyle = "#f2c21a"; c.fillRect(0, 0, w, h); c.fillStyle = "#151515"; for (let i = -4; i < 8; i++) { c.beginPath(); c.moveTo(i * 64, 0); c.lineTo(i * 64 + 32, 0); c.lineTo(i * 64 + 32 + h, h); c.lineTo(i * 64 + h, h); c.fill(); } });
    API.ready = true; stat(""); self.dispatchEvent(new Event("ssok3d"));
  } catch (e) { console.warn("3D 준비 실패 — 종전 그림으로 그립니다", e); API.failed = true; API.why = String(e && e.message || e).slice(0, 60); stat("3D 꺼짐 · " + API.why); setTimeout(() => stat(""), 8000); }
})();
