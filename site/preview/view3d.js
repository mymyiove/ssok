/* 쏙 SSOK — 3D 장면(브라우저 시안). view.js 의 카메라(후방·전방·사이드미러)가 그리던 바닥·주차선·차·기둥·벽·사람을 WebGL(three.js)로 그린다.
 * 좌표·카메라는 view.js 와 같은 값(핀홀)이라, 그 위에 view.js 가 그리는 가이드선·거리 글자가 바닥에 그대로 맞는다. WebGL 이 없거나 준비 전이면 view.js 가 종전 그림으로 그린다.
 * 차 모델: 플레오스 커넥트가 실린 세 차종(아반떼 · 그랜저 · 투싼). 현대자동차 공식 360도 외관 사진으로 만들었다(출처와 조건은 site/drive3d/cars/CREDITS.txt). 조명 환경: Poly Haven parking_garage (CC0). 바닥 · 벽 · 천장 재질과 바깥 풍경: ElevenLabs 이미지 생성. */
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

/** 차 모델(glTF, 미터 단위 · 앞이 +X · 바닥 0): 길이 1 로 줄이고 바퀴 넷을 떼어 낸다 → 굴러간다. wx = [앞바퀴 x, 뒷바퀴 x](m) */
function prep(gltf, wx, wr, drop = 0) {
  let src; gltf.scene.updateMatrixWorld(true); gltf.scene.traverse(o => { if (o.isMesh) src = o; });
  const geo = src.geometry, P = geo.attributes.position; if (drop) for (let i = 0; i < P.count; i++) P.setY(i, Math.max(0, P.getY(i) - drop));   // 사진 바닥의 그림자까지 차로 잡힌 몫을 덜어 낸다
  const idx = geo.index.array, box = new THREE.Box3().setFromBufferAttribute(P), size = box.getSize(new THREE.Vector3()), L = size.x, half = size.z / 2;
  const body = [], wl = [[], [], [], []], z0 = half - 0.24;
  for (let i = 0; i < idx.length; i += 3) { const x = (P.getX(idx[i]) + P.getX(idx[i + 1]) + P.getX(idx[i + 2])) / 3, y = (P.getY(idx[i]) + P.getY(idx[i + 1]) + P.getY(idx[i + 2])) / 3, z = (P.getZ(idx[i]) + P.getZ(idx[i + 1]) + P.getZ(idx[i + 2])) / 3;
    let k = -1; if (Math.abs(z) > z0) for (let j = 0; j < 2; j++) if (Math.hypot(x - wx[j], y - wr) < wr * 1.01) k = j * 2 + (z > 0 ? 0 : 1); (k < 0 ? body : wl[k]).push(idx[i], idx[i + 1], idx[i + 2]); }
  const sub = (list, c) => { const g = new THREE.BufferGeometry(); for (const k of ["position", "normal", "uv"]) g.setAttribute(k, geo.attributes[k]); g.setIndex(list); const h = g.toNonIndexed(); if (c) h.translate(-c.x, -c.y, -c.z); h.scale(1 / L, 1 / L, 1 / L); h.computeBoundingSphere(); h.userData.keep = true; return h; };
  const map = src.material.map; map.anisotropy = 8;
  return { map, body: sub(body), wheels: wl.map((l, k) => { const c = new THREE.Vector3(wx[k >> 1], wr, (k & 1 ? -1 : 1) * half); return { geo: sub(l, c), c: c.multiplyScalar(1 / L), r: wr / L, front: k < 2 }; }), width: size.z / L, height: size.y / L };
}
/** 외관 사진을 입힌 재질. 흰 차 사진이라 도장 부분에만 색을 곱해 다른 색 차를 만든다(유리 · 타이어는 그대로) */
function paint(M, hex) { const key = M.map.uuid + hex; if (!paintCache.has(key)) { const m = new THREE.MeshStandardMaterial({ map: M.map, roughness: 0.38, metalness: 0.05, envMapIntensity: 0.9 }), u = { value: new THREE.Color(hex) };
    m.onBeforeCompile = s => { s.uniforms.uPaint = u; s.fragmentShader = "uniform vec3 uPaint;\n" + s.fragmentShader.replace("#include <map_fragment>", "#include <map_fragment>\n{ float lo = min(diffuseColor.r, min(diffuseColor.g, diffuseColor.b)); diffuseColor.rgb *= mix(vec3(1.0), uPaint, smoothstep(0.10, 0.34, lo)); }"); };
    m.customProgramCacheKey = () => "ssokpaint"; paintCache.set(key, m); } return paintCache.get(key); }
/** 차 한 대: OBB(b.c · b.h · b.hx · b.hy)에 길이·폭을 맞춘다 → 보이는 차와 부딪히는 상자가 같다 */
function makeCar(kind, hex) { const M = MODELS[kind], grp = new THREE.Group(), mat = paint(M, hex);
  const add = (geo, to) => { const m = new THREE.Mesh(geo, mat); m.castShadow = m.receiveShadow = true; to.add(m); return m; };
  add(M.body, grp);
  grp.userData.wheels = M.wheels.map(w => { const spin = new THREE.Group(); spin.position.copy(w.c); add(w.geo, spin); grp.add(spin); return { spin, r: w.r }; });
  grp.userData.M = M; return grp; }
const PAINTS = ["#ffffff", "#aeb4bd", "#5c626d", "#ffffff", "#3a4a63", "#c9ccd2"];   // 옆 차 색: 흰 · 은 · 회 · 남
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

const TX = {};   // 사진 재질(3d/t_*.webp · sky.webp)
const tiled = (k, u, v) => { const t = TX[k].clone(); t.repeat.set(u, v); t.needsUpdate = true; return t; };
/** 상자 옆면 무늬를 실제 크기로(m 당 1/size 번). 늘어나 보이지 않게 */
function worldUV(m, size) { const { width: w, height: h, depth: d } = m.geometry.parameters, uv = m.geometry.attributes.uv, D = [[d, h], [d, h], [w, d], [w, d], [w, h], [w, h]]; for (let i = 0; i < uv.count; i++) { const q = D[i >> 2]; uv.setXY(i, uv.getX(i) * q[0] / size, uv.getY(i) * q[1] / size); } return m; }
/** 벽 · 기둥이 바닥에 닿는 곳의 옅은 그늘: 안쪽 진함 → 바깥 0 */
function contact(S, list, w, a) { const p = [], c = []; for (const b of list) { const i = S.corners(b), o = S.corners(S.obb(b.c, b.h, b.hx + w, b.hy + w)); for (let k = 0; k < 4; k++) { const n = (k + 1) % 4; for (const [q, al] of [[i[k], a], [o[k], 0], [o[n], 0], [i[k], a], [o[n], 0], [i[n], a]]) { p.push(q[0], 0.0025, -q[1]); c.push(0, 0, 0, al); } } }
  const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(p, 3)); g.setAttribute("color", new THREE.Float32BufferAttribute(c, 4)); return new THREE.Mesh(g, new THREE.MeshBasicMaterial({ vertexColors: true, transparent: true, depthWrite: false, side: THREE.DoubleSide, polygonOffset: true, polygonOffsetFactor: -1 })); }
/** 바닥에 비치는 모습: 바닥 아래로 뒤집은 카메라로 한 번 더 그려(작게) 바닥 재질에 섞는다. 비스듬히 볼수록 많이 비친다 */
const REFL = { rt: null, cam: new THREE.PerspectiveCamera(), m: { value: new THREE.Matrix4() }, t: { value: null }, k: { value: 1 } };
function shiny(mat, base, edge, blur) { mat.onBeforeCompile = q => { q.uniforms.uRf = REFL.t; q.uniforms.uRk = REFL.k; q.uniforms.uRm = REFL.m; q.vertexShader = "uniform mat4 uRm; varying vec4 vRf; varying vec3 vWp;\n" + q.vertexShader.replace("#include <project_vertex>", "#include <project_vertex>\nvec4 wpR = modelMatrix * vec4(transformed, 1.0); vWp = wpR.xyz; vRf = uRm * wpR;");
    q.fragmentShader = "uniform sampler2D uRf; uniform float uRk; varying vec4 vRf; varying vec3 vWp;\n" + q.fragmentShader.replace("#include <opaque_fragment>", `{ vec2 u = vRf.xy / vRf.w; vec3 c = vec3(0.0); float ws = 0.0; for (int i = -3; i <= 3; i++) { float k = float(i), w = exp(-k * k * 0.18); c += w * texture2D(uRf, u + vec2(0.0, k * ${blur.toFixed(4)}), 2.2).rgb; ws += w; }
      vec3 vd = normalize(cameraPosition - vWp); float fr = pow(1.0 - clamp(vd.y, 0.0, 1.0), 3.0); outgoingLight = mix(outgoingLight, c / ws, clamp(${base.toFixed(3)} + ${edge.toFixed(3)} * fr, 0.0, 0.85) * uRk); }\n#include <opaque_fragment>`); }; mat.customProgramCacheKey = () => "shiny" + base + edge + blur; mat.userData.shiny = true; return mat; }
const skyCache = {}; function skyTex(c) { const k = c.join(); if (!skyCache[k]) skyCache[k] = tex(4, 256, (g, w, h) => { const l = g.createLinearGradient(0, 0, 0, h); l.addColorStop(0, c[0]); l.addColorStop(0.62, c[1]); l.addColorStop(1, c[1]); g.fillStyle = l; g.fillRect(0, 0, w, h); }); return skyCache[k]; }
function build(S, spec, sc) {
  const env = API.env || sc.env || "underground", under = env === "underground", night = env === "night", rain = env === "rain";
  const scene = new THREE.Scene(), B = sc.bounds, cx = B.c[0], cy = B.c[1], ex = B.hx + 16, ey = B.hy + 16;
  const bg = under ? 0x101216 : night ? 0x0a0e18 : rain ? 0x7f8790 : 0xaebdd0;
  scene.background = under ? new THREE.Color(0x4b5150) : skyTex(night ? ['#05070f', '#141b2c'] : rain ? ['#565c64', '#8a9099'] : ['#5f86bd', '#c3d2e2']); scene.fog = new THREE.Fog(under ? 0x5c6361 : night ? 0x0c111c : rain ? 0x7d848c : 0xb9c3cb, under ? 14 : 24, under ? 60 : 95);
  if (!under) { const Rr = 90, hh = Math.PI * Rr * TX.sky.image.height / TX.sky.image.width, dome = new THREE.Mesh(new THREE.CylinderGeometry(Rr, Rr, hh, 64, 1, true), new THREE.MeshBasicMaterial({ map: TX.sky, side: THREE.BackSide, fog: false, toneMapped: false, color: night ? 0x24304c : rain ? 0x7c8288 : 0xffffff })); dome.position.set(cx, hh / 2 - 0.4, -cy); scene.add(dome); TX.sky.repeat.x = 2; }
  scene.environment = envTex; scene.environmentIntensity = under ? 0.75 : night ? 0.35 : rain ? 0.55 : 0.8;
  // 바닥: 지하 = 초록 에폭시(조명과 차가 비친다) · 밖 = 아스팔트(비 오면 젖어서 비친다)
  const fx = under ? ex : 92, fy = under ? ey : 92, ts = under ? 4 : 1.5, floorM = new THREE.MeshStandardMaterial({ map: tiled(under ? "epoxy" : "asphalt", fx * 2 / ts, fy * 2 / ts), color: under ? 0xaebbb0 : night ? 0x6e7280 : rain ? 0x5e636a : 0x8f9196, roughness: under ? 0.5 : rain ? 0.4 : 0.95, metalness: 0, envMapIntensity: under ? 0.35 : 0.3 });
  if (under) shiny(floorM, 0.035, 0.66, 0.010); else if (rain) shiny(floorM, 0.10, 0.70, 0.012);
  const floor = new THREE.Mesh(new THREE.PlaneGeometry(fx * 2, fy * 2), floorM); floor.rotation.x = -Math.PI / 2; floor.position.set(cx, 0, -cy); floor.receiveShadow = true; scene.add(floor);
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
  const pillarM = new THREE.MeshStandardMaterial({ map: TX.wall, color: 0xf2f3f0, roughness: 0.9 }), stripeM = new THREE.MeshStandardMaterial({ map: stripeTex, roughness: 0.6 });
  const wallM = new THREE.MeshStandardMaterial({ map: TX.wall, color: 0xf4f5f2, roughness: 0.92 }), bandM = new THREE.MeshStandardMaterial({ color: 0xe8b92a, roughness: 0.7 }), curbM = new THREE.MeshStandardMaterial({ color: 0x8b8d92, roughness: 0.95 });
  let k = 0;
  for (const o of sc.obs) {
    if (o.car) { const car = makeCar((o.model || "AVANTE").toLowerCase(), PAINTS[k++ % PAINTS.length]); placeCar(car, o.b); scene.add(car);
      const sh = new THREE.Mesh(new THREE.PlaneGeometry(o.b.hx * 2 + 0.5, o.b.hy * 2 + 0.5), new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false })); sh.rotation.set(-Math.PI / 2, 0, o.b.h); sh.position.set(o.b.c[0], 0.003, -o.b.c[1]); scene.add(sh); }
    else if (o.label === "기둥") { scene.add(worldUV(boxAt(o.b, 0, 2.7, pillarM), 3)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.01, o.b.hy + 0.01), 0.05, 1.05, stripeM)); }
    else if (o.label === "연석") scene.add(boxAt(o.b, 0, 0.15, curbM));
    else { scene.add(worldUV(boxAt(o.b, 0, under ? 2.75 : 1.5, wallM), 3)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.008, o.b.hy + 0.008), 0.45, 0.6, bandM)); }
  }
  scene.add(contact(S, sc.obs.filter(o => !o.car && o.label !== "연석").map(o => o.b), 0.55, 0.42));
  // 빛: 위에서 내려오는 주 조명 하나(그림자) + 주변광. 지하는 천장·형광등·보·배관
  const sun = new THREE.DirectionalLight(under ? 0xfffaf0 : night ? 0x9fb4ff : 0xffffff, under ? 1.6 : night ? 0.9 : rain ? 0.9 : 2.2);
  sun.position.set(cx + (under ? 2 : 9), under ? 12 : 16, -cy + (under ? 3 : 7)); sun.target.position.set(cx, 0, -cy); sun.castShadow = true;
  const sr = Math.max(B.hx, B.hy) + 8; Object.assign(sun.shadow.camera, { left: -sr, right: sr, top: sr, bottom: -sr, near: 1, far: 40 }); sun.shadow.mapSize.set(2048, 2048); sun.shadow.bias = -0.0006; sun.shadow.normalBias = 0.03; sun.shadow.radius = under ? 7 : 3;
  scene.add(sun, sun.target, new THREE.HemisphereLight(under ? 0xf2f5f7 : night ? 0x6a7da8 : 0xdfe9f5, under ? 0x5b675f : 0x4a4a4a, under ? 1.15 : night ? 1.6 : 0.7));
  if (under) {
    const ceil = new THREE.Mesh(new THREE.PlaneGeometry(ex * 2, ey * 2), new THREE.MeshStandardMaterial({ map: tiled("ceil", ex * 2 / 3, ey * 2 / 3), color: 0xc9cdcc, roughness: 1, emissive: 0x2a2e2d })); ceil.rotation.x = Math.PI / 2; ceil.position.set(cx, 2.75, -cy); scene.add(ceil);
    const tubes = [], beams = [], tubeM = new THREE.MeshBasicMaterial({ color: new THREE.Color(3.2, 3.15, 3.0), fog: false }), beamM = new THREE.MeshStandardMaterial({ color: 0xb4b8b7, roughness: 1, emissive: 0x1c1f1e });
    const x0 = Math.floor((cx - B.hx - 10) / 5) * 5, x1 = cx + B.hx + 10;
    for (let x = x0; x <= x1; x += 5) for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const t = new THREE.BoxGeometry(0.3, 0.05, 2.6); t.translate(x, 2.66, -(y + 3)); tubes.push(t); }
    for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const b = new THREE.BoxGeometry(ex * 2, 0.32, 0.4); b.translate(cx, 2.6, -y); beams.push(b); }
    scene.add(new THREE.Mesh(mergeGeometries(tubes), tubeM), new THREE.Mesh(mergeGeometries(beams), beamM));
    const pipe = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.07, ex * 2, 10), new THREE.MeshStandardMaterial({ color: 0xb23a2f, roughness: 0.5, metalness: 0.3 })); pipe.rotation.z = Math.PI / 2; pipe.position.set(cx, 2.42, -(cy + 1.4)); scene.add(pipe);
    // 연습 구역 바깥: 사방 벽 · 기둥 · 서 있는 차(보이기만 한다). 멀리가 검게 비지 않게
    const far = [], put = (x, y, h, hx, hy) => S.obb([x, y], h, hx, hy), fm = worldUV(boxAt(put(cx, cy + ey, 0, ex, 0.15), 0, 2.75, wallM), 3); scene.add(fm, worldUV(boxAt(put(cx, cy - ey, 0, ex, 0.15), 0, 2.75, wallM), 3), worldUV(boxAt(put(cx - ex, cy, 0, 0.15, ey), 0, 2.75, wallM), 3), worldUV(boxAt(put(cx + ex, cy, 0, 0.15, ey), 0, 2.75, wallM), 3));
    const clear = (x, y, r) => Math.abs(x - cx) > B.hx + r || Math.abs(y - cy) > B.hy + r, free = (x, y, r) => clear(x, y, r) && !sc.obs.some(o => S.distPoint(o.b, [x, y]) < r);
    for (let x = cx - ex + 4; x < cx + ex; x += 7.8) for (let y = cy - ey + 5.6; y < cy + ey; y += 8) if (free(x, y, 1)) far.push(put(x, y, 0, 0.35, 0.35)); for (const b of far) { scene.add(worldUV(boxAt(b, 0, 2.75, pillarM), 3)); scene.add(boxAt(S.obb(b.c, 0, 0.36, 0.36), 0.05, 1.05, stripeM)); } scene.add(contact(S, far, 0.5, 0.4));
    let n = 0; for (const y of [cy + ey - 3.2, cy - ey + 3.2]) for (let x = cx - ex + 6; x < cx + ex - 3; x += 2.6) { if ((n++ * 7) % 5 < 2 || !free(x, y, 3.2)) continue; const kd = ["avante", "tucson", "grandeur"][n % 3], L = [4.765, 4.64, 5.05][n % 3], c = makeCar(kd, PAINTS[n % PAINTS.length]); placeCar(c, S.obb([x, y], y > cy ? -Math.PI / 2 : Math.PI / 2, L / 2, 0.93)); c.traverse(m => { m.castShadow = false; }); scene.add(c); }
    for (const x of [cx + ex - 3.2, cx - ex + 3.2]) for (let y = cy - ey + 7.5; y < cy + ey - 7; y += 2.6) { if ((n++ * 3) % 5 < 2 || !free(x, y, 3.2)) continue; const c = makeCar(["avante", "tucson", "grandeur"][n % 3], PAINTS[n % PAINTS.length]); placeCar(c, S.obb([x, y], x > cx ? Math.PI : 0, [2.38, 2.32, 2.52][n % 3], 0.93)); c.traverse(m => { m.castShadow = false; }); scene.add(c); }
  }
  // 내 차(사이드미러에서만 보인다) · 돌발(사람·아이·카트)
  const own = makeCar((spec.key || "AVANTE").toLowerCase(), "#ffffff"); own.visible = false; scene.add(own);
  const hz = new THREE.Group(); hz.visible = false; scene.add(hz);
  return { sc, env, scene, floor, shiny: !!floorM.userData.shiny, own, hz, hzType: null, doneMesh, sun };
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
    // 내 차 바퀴: 간 거리만큼 굴린다(사이드미러에서 뒷바퀴가 도는 것이 보인다)
    { const ps = snap.pose, lp = cur.lastPose; if (lp && (lp.x !== ps.x || lp.y !== ps.y)) cur.travel = (cur.travel || 0) + (ps.x - lp.x) * Math.cos(ps.h) + (ps.y - lp.y) * Math.sin(ps.h); cur.lastPose = { x: ps.x, y: ps.y };
      const L = snap.body.hx * 2;
      for (const w of cur.own.userData.wheels) { w.spin.rotation.z = -(cur.travel || 0) / (w.r * L); } }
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
    REFL.k.value = API.noShine ? 0 : 1; if (cur.shiny && !API.noShine) {   // noShine = 느린 기기에서 바닥 비침 끄기
      const rw = Math.max(64, W >> 1), rh = Math.max(64, H >> 1), q = REFL.cam; if (!REFL.rt || REFL.rt.width !== rw || REFL.rt.height !== rh) { const key = rw + "x" + rh; REFL.pool = REFL.pool || {}; REFL.rt = REFL.pool[key] = REFL.pool[key] || new THREE.WebGLRenderTarget(rw, rh, { type: THREE.HalfFloatType, generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter }); }
      const dx = Math.cos(C.yaw) * cp, dz = -Math.sin(C.yaw) * cp; q.fov = cam.fov; q.aspect = cam.aspect; q.near = 0.08; q.far = cam.far; q.updateProjectionMatrix(); q.position.set(C.pos[0], -C.h, -C.pos[1]); q.up.set(0, -1, 0); q.lookAt(C.pos[0] + dx, -C.h + Math.sin(C.pitch), -C.pos[1] + dz); q.updateMatrixWorld();
      REFL.m.value.set(0.5, 0, 0, 0.5, 0, 0.5, 0, 0.5, 0, 0, 0.5, 0.5, 0, 0, 0, 1).multiply(q.projectionMatrix).multiply(q.matrixWorldInverse); cur.floor.visible = false; R.setScissorTest(false); R.setRenderTarget(REFL.rt); R.render(cur.scene, q); R.setRenderTarget(null); cur.floor.visible = true; REFL.t.value = REFL.rt.texture; }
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
    const [hdr, g1, g2, g3] = await Promise.all([new RGBELoader().loadAsync(base + "parking_garage_1k.hdr"), ...["avante", "grandeur", "tucson"].map(n => new GLTFLoader().loadAsync(base + n + "-27.glb"))]);
    envTex = pm.fromEquirectangular(hdr).texture; hdr.dispose();
    await Promise.all(["epoxy", "wall", "asphalt", "ceil", "sky"].map(async k => { const t = TX[k] = await new THREE.TextureLoader().loadAsync(base + (k === "sky" ? "sky" : "t_" + k) + ".webp"); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8; t.wrapS = THREE.RepeatWrapping; if (k !== "sky") t.wrapT = THREE.RepeatWrapping; }));
    MODELS.avante = prep(g1, [1.4825, -1.2675], 0.335); MODELS.grandeur = prep(g2, [1.595, -1.3], 0.352, 0.04); MODELS.tucson = prep(g3, [1.44, -1.315], 0.355);
    blobTex = BLOB(); stripeTex = tex(256, 256, (c, w, h) => { c.fillStyle = "#f2c21a"; c.fillRect(0, 0, w, h); c.fillStyle = "#151515"; for (let i = -4; i < 8; i++) { c.beginPath(); c.moveTo(i * 64, 0); c.lineTo(i * 64 + 32, 0); c.lineTo(i * 64 + 32 + h, h); c.lineTo(i * 64 + h, h); c.fill(); } });
    API.core = { R, envTex, MODELS, build }; API.ready = true; stat(""); self.dispatchEvent(new Event("ssok3d"));
  } catch (e) { console.warn("3D 준비 실패 — 종전 그림으로 그립니다", e); API.failed = true; API.why = String(e && e.message || e).slice(0, 60); stat("3D 꺼짐 · " + API.why); setTimeout(() => stat(""), 8000); }
})();
