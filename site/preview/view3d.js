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

let R, pm, envTex, MODELS = {}, cur = null, held = [], shadowStamp = -1;
const paintCache = new Map();

function tex(w, h, draw, rep) { const c = document.createElement("canvas"); c.width = w; c.height = h; draw(c.getContext("2d"), w, h); const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8; if (rep) { t.wrapS = t.wrapT = THREE.RepeatWrapping; t.repeat.set(rep, rep); } return t; }
function rnd(seed) { let s = seed >>> 0; return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; }; }

/** 차 모델(glTF, 미터 단위 · 앞이 +X · 바닥 0): 길이 1 로 줄이고 바퀴 넷의 자리를 찾는다. 모델 바퀴는 차체와 한 덩어리라 떼어 돌리면 조각이 삐져나온다 → 차체는 그대로 두고 휠 면만 사진으로 떠서 원판으로 굴린다(rims). wx = [앞바퀴 x, 뒷바퀴 x](m) */
function prep(gltf, wx, wr, drop = 0) {
  let src; gltf.scene.updateMatrixWorld(true); gltf.scene.traverse(o => { if (o.isMesh) src = o; });
  const geo = src.geometry, P = geo.attributes.position; if (drop) for (let i = 0; i < P.count; i++) P.setY(i, Math.max(0, P.getY(i) - drop));   // 사진 바닥의 그림자까지 차로 잡힌 몫을 덜어 낸다
  const idx = geo.index.array, box = new THREE.Box3().setFromBufferAttribute(P), size = box.getSize(new THREE.Vector3()), L = size.x, half = size.z / 2;
  const face = [0, 0, 0, 0], rr = wr * 0.7;   // 휠 면이 나온 곳(바깥쪽 z)
  for (let i = 0; i < P.count; i++) for (let j = 0; j < 2; j++) if (Math.hypot(P.getX(i) - wx[j], P.getY(i) - wr) < rr) { const k = j * 2 + (P.getZ(i) > 0 ? 0 : 1); face[k] = Math.max(face[k], Math.abs(P.getZ(i))); }
  const body = new THREE.BufferGeometry(); for (const k of ["position", "normal", "uv"]) body.setAttribute(k, geo.attributes[k].clone()); body.setIndex(geo.index); body.scale(1 / L, 1 / L, 1 / L); body.computeBoundingSphere(); body.userData.keep = true;
  const map = src.material.map; map.anisotropy = 8;
  return { map, body, rims: null, wheels: face.map((z, k) => ({ c: new THREE.Vector3(wx[k >> 1] / L, wr / L, (k & 1 ? -1 : 1) * (z + 0.004) / L), r: wr / L, rr: rr / L, side: k & 1 ? -1 : 1 })), width: size.z / L, height: size.y / L };
}
/** 외관 사진을 입힌 재질. 흰 차 사진이라 도장 부분에만 색을 곱해 다른 색 차를 만든다(유리 · 타이어는 그대로) */
function paint(M, hex) { const key = M.map.uuid + hex; if (!paintCache.has(key)) { const m = new THREE.MeshStandardMaterial({ map: M.map, roughness: 0.38, metalness: 0.05, envMapIntensity: 0.9 }), u = { value: new THREE.Color(hex) };
    m.onBeforeCompile = s => { s.uniforms.uPaint = u; s.fragmentShader = "uniform vec3 uPaint;\n" + s.fragmentShader.replace("#include <map_fragment>", "#include <map_fragment>\n{ float hi = max(diffuseColor.r, max(diffuseColor.g, diffuseColor.b)), lo = min(diffuseColor.r, min(diffuseColor.g, diffuseColor.b)), sat = smoothstep(0.35, 0.6, (hi - lo) / max(hi, 0.02)); vec3 dyed = max(diffuseColor.rgb * uPaint, min(diffuseColor.rgb, vec3(0.018))); diffuseColor.rgb = mix(dyed, diffuseColor.rgb, sat); }"); };
    m.customProgramCacheKey = () => "ssokpaint"; paintCache.set(key, m); } return paintCache.get(key); }
/** 휠 면 네 장: 옆에서 똑바로 본 그림을 한 번 떠 둔다 */
function rims(M) { if (M.rims) return M.rims; const sc = new THREE.Scene(); sc.add(new THREE.Mesh(M.body, new THREE.MeshBasicMaterial({ map: M.map, toneMapped: false }))); const old = R.getRenderTarget(), geo = new THREE.CircleGeometry(1, 40); geo.userData.keep = true;
  M.rims = M.wheels.map(w => { const cam = new THREE.OrthographicCamera(-w.rr, w.rr, w.rr, -w.rr, 0.001, 0.3); cam.position.set(w.c.x, w.c.y, w.c.z + w.side * 0.1); cam.lookAt(w.c); const t = new THREE.WebGLRenderTarget(256, 256, { type: THREE.HalfFloatType, generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter, anisotropy: 8, samples: 4 }); R.setRenderTarget(t); R.clear(); R.render(sc, cam); return { geo, map: t.texture }; }); R.setRenderTarget(old); return M.rims; }
/** 차 한 대: OBB(b.c · b.h · b.hx · b.hy)에 길이·폭을 맞춘다 → 보이는 차와 부딪히는 상자가 같다 */
function makeCar(kind, hex) { const M = MODELS[kind], grp = new THREE.Group(), mat = paint(M, hex);
  const add = (geo, to) => { const m = new THREE.Mesh(geo, mat); m.castShadow = m.receiveShadow = true; to.add(m); return m; };
  add(M.body, grp);
  grp.userData.wheels = M.wheels.map((w, k) => { const spin = new THREE.Group(); spin.position.copy(w.c); const m = new THREE.Mesh(rims(M)[k].geo, paint(rims(M)[k], hex)); m.receiveShadow = true; m.scale.setScalar(w.rr); if (w.side < 0) m.rotation.y = Math.PI; spin.add(m); grp.add(spin); return { spin, r: w.r }; });
  grp.userData.M = M; return grp; }
/** 멀리 서 있는 차 여러 대: 차종 · 색마다 한 번에 그린다. list = [[차종, 색, OBB]] */
const FAR = {};
/** 멀리 있는 차용 가벼운 모형(-27s.glb, 삼각형 5천): 같은 사진을 입혔고 바퀴는 붙어 있다. 길이 1 로 줄인다 */
function small(gltf, drop = 0) { let m; gltf.scene.updateMatrixWorld(true); gltf.scene.traverse(o => { if (o.isMesh) m = o; }); const g = m.geometry, P = g.attributes.position; if (drop) for (let i = 0; i < P.count; i++) P.setY(i, Math.max(0, P.getY(i) - drop)); g.computeBoundingBox(); const s = g.boundingBox.getSize(new THREE.Vector3()), L = s.x; g.scale(1 / L, 1 / L, 1 / L); g.computeBoundingSphere(); g.userData.keep = true; const map = m.material.map; map.anisotropy = 8; return { geo: g, map, width: s.z / L }; }
function crowd(scene, list, cx, cy) { const by = {}; for (const q of list) { const k = q[0] + q[1] + (q[2].c[0] > cx) + (q[2].c[1] > cy); (by[k] = by[k] || []).push(q); }   // 네 구석으로 나눠 안 보이는 쪽은 건너뛴다
  for (const L of Object.values(by)) { const [kd, hex] = L[0], M = FAR[kd];
    const im = new THREE.InstancedMesh(M.geo, paint(M, hex), L.length), o = new THREE.Object3D(); L.forEach((q, i) => { const b = q[2], l = b.hx * 2; o.scale.set(l, l, l * (b.hy * 2) / (M.width * l)); o.position.set(b.c[0], 0, -b.c[1]); o.rotation.y = b.h; o.updateMatrix(); im.setMatrixAt(i, o.matrix); }); im.receiveShadow = true; im.computeBoundingSphere(); scene.add(im); } }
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
  if (!under) { const Rr = 90, hh = Math.PI * Rr * TX.sky.image.height / TX.sky.image.width, dome = new THREE.Mesh(new THREE.CylinderGeometry(Rr, Rr, hh, 64, 1, true), new THREE.MeshBasicMaterial({ map: TX.sky, side: THREE.BackSide, fog: false, toneMapped: false, color: night ? 0x24304c : rain ? 0x7c8288 : 0xffffff })); dome.position.set(cx, hh / 2 - 0.4, -cy); scene.add(dome); TX.sky.repeat.x = 2;
    const cap = new THREE.Mesh(new THREE.CircleGeometry(Rr, 64), new THREE.MeshBasicMaterial({ color: new THREE.Color(0x8eb0e2).multiply(dome.material.color), side: THREE.DoubleSide, fog: false, toneMapped: false })); cap.rotation.x = Math.PI / 2; cap.position.set(cx, hh - 0.4, -cy); scene.add(cap); }   // 하늘 뚜껑: 띠 맨 위와 같은 색(휴대폰처럼 높은 화면에서 띠 끝이 보였다)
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
  const markMesh = mark.mesh(new THREE.MeshBasicMaterial({ color: 0x3ad17c, transparent: true, opacity: 0.75 })); scene.add(markMesh);
  const doneMesh = done.mesh(new THREE.MeshBasicMaterial({ color: 0x3ad17c, transparent: true, opacity: 0.3, depthWrite: false })); doneMesh.visible = false; scene.add(doneMesh);
  // 장애물: 차 · 기둥 · 벽 · 연석
  const pillarM = new THREE.MeshStandardMaterial({ map: TX.wall, color: 0xf2f3f0, roughness: 0.9 }), stripeM = new THREE.MeshStandardMaterial({ map: stripeTex, roughness: 0.6 });
  const wallM = new THREE.MeshStandardMaterial({ map: TX.wall, color: 0xf4f5f2, roughness: 0.92 }), bandM = new THREE.MeshStandardMaterial({ color: 0xe8b92a, roughness: 0.7 }), curbM = new THREE.MeshStandardMaterial({ color: 0x8b8d92, roughness: 0.95 });
  let k = 0; const hide = [], cut = [], tall = (m, z, h) => { cut.push({ m, z, h }); return m; }, roof = under ? new THREE.Group() : null; if (roof) scene.add(roof);   // cut = 위에서 볼 때 낮게 자르는 것(h = 자른 높이, 0 이면 숨김)
  for (const o of sc.obs) {
    if (o.car) { const car = makeCar((o.model || "AVANTE").toLowerCase(), PAINTS[k++ % PAINTS.length]); placeCar(car, o.b); scene.add(car);
      const sh = new THREE.Mesh(new THREE.PlaneGeometry(o.b.hx * 2 + 0.5, o.b.hy * 2 + 0.5), new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false })); sh.rotation.set(-Math.PI / 2, 0, o.b.h); sh.position.set(o.b.c[0], 0.003, -o.b.c[1]); scene.add(sh); }
    else if (o.label === "기둥") { scene.add(tall(worldUV(boxAt(o.b, 0, 2.7, pillarM), 3), 2.7, 1.1)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.01, o.b.hy + 0.01), 0.05, 1.05, stripeM)); }
    else if (o.label === "연석") scene.add(boxAt(o.b, 0, 0.15, curbM));
    else { const z = under ? 2.75 : 1.1; scene.add(tall(worldUV(boxAt(o.b, 0, z, wallM), 3), z, 0.62)); scene.add(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.008, o.b.hy + 0.008), 0.45, 0.6, bandM)); }
  }
  scene.add(contact(S, sc.obs.filter(o => !o.car && o.label !== "연석").map(o => o.b), 0.55, 0.42));
  // 빛: 위에서 내려오는 주 조명 하나(그림자) + 주변광. 지하는 천장·형광등·보·배관
  const sun = new THREE.DirectionalLight(under ? 0xfffaf0 : night ? 0x9fb4ff : 0xffffff, under ? 1.6 : night ? 0.9 : rain ? 0.9 : 2.2);
  sun.position.set(cx + (under ? 2 : 9), under ? 12 : 16, -cy + (under ? 3 : 7)); sun.target.position.set(cx, 0, -cy); sun.castShadow = true;
  const sr = Math.max(B.hx, B.hy) + 8; Object.assign(sun.shadow.camera, { left: -sr, right: sr, top: sr, bottom: -sr, near: 1, far: 40 }); sun.shadow.mapSize.set(2048, 2048); sun.shadow.bias = -0.0006; sun.shadow.normalBias = 0.03; sun.shadow.radius = under ? 7 : 3;
  scene.add(sun, sun.target, new THREE.HemisphereLight(under ? 0xf2f5f7 : night ? 0x6a7da8 : 0xdfe9f5, under ? 0x5b675f : 0x4a4a4a, under ? 1.15 : night ? 1.6 : 0.7));
  if (under) {
    const ceil = new THREE.Mesh(new THREE.PlaneGeometry(ex * 2, ey * 2), new THREE.MeshStandardMaterial({ map: tiled("ceil", ex * 2 / 3, ey * 2 / 3), color: 0xc9cdcc, roughness: 1, emissive: 0x2a2e2d })); ceil.rotation.x = Math.PI / 2; ceil.position.set(cx, 2.75, -cy); roof.add(ceil);
    const tubes = [], beams = [], tubeM = new THREE.MeshBasicMaterial({ color: new THREE.Color(3.2, 3.15, 3.0), fog: false }), beamM = new THREE.MeshStandardMaterial({ color: 0xb4b8b7, roughness: 1, emissive: 0x1c1f1e });
    const x0 = Math.floor((cx - B.hx - 10) / 5) * 5, x1 = cx + B.hx + 10;
    for (let x = x0; x <= x1; x += 5) for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const t = new THREE.BoxGeometry(0.3, 0.05, 2.6); t.translate(x, 2.66, -(y + 3)); tubes.push(t); }
    for (let y = Math.floor(cy - B.hy - 8); y <= cy + B.hy + 8; y += 6) { const b = new THREE.BoxGeometry(ex * 2, 0.32, 0.4); b.translate(cx, 2.6, -y); beams.push(b); }
    roof.add(new THREE.Mesh(mergeGeometries(tubes), tubeM), new THREE.Mesh(mergeGeometries(beams), beamM));
    const pipe = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.07, ex * 2, 10), new THREE.MeshStandardMaterial({ color: 0xb23a2f, roughness: 0.5, metalness: 0.3 })); pipe.rotation.z = Math.PI / 2; pipe.position.set(cx, 2.42, -(cy + 1.4)); roof.add(pipe);
    // 연습 구역 바깥: 사방 벽 · 기둥 · 서 있는 차(보이기만 한다). 멀리가 검게 비지 않게
    const far = [], put = (x, y, h, hx, hy) => S.obb([x, y], h, hx, hy), fm = worldUV(boxAt(put(cx, cy + ey, 0, ex, 0.15), 0, 2.75, wallM), 3); scene.add(fm, worldUV(boxAt(put(cx, cy - ey, 0, ex, 0.15), 0, 2.75, wallM), 3), worldUV(boxAt(put(cx - ex, cy, 0, 0.15, ey), 0, 2.75, wallM), 3), worldUV(boxAt(put(cx + ex, cy, 0, 0.15, ey), 0, 2.75, wallM), 3));
    const clear = (x, y, r) => Math.abs(x - cx) > B.hx + r || Math.abs(y - cy) > B.hy + r, free = (x, y, r) => clear(x, y, r) && !sc.obs.some(o => S.distPoint(o.b, [x, y]) < r);
    for (let x = cx - ex + 4; x < cx + ex; x += 7.8) for (let y = cy - ey + 5.6; y < cy + ey; y += 8) if (free(x, y, 1)) far.push(put(x, y, 0, 0.35, 0.35)); for (const b of far) { scene.add(tall(worldUV(boxAt(b, 0, 2.75, pillarM), 3), 2.75, 1.1)); scene.add(boxAt(S.obb(b.c, 0, 0.36, 0.36), 0.05, 1.05, stripeM)); } scene.add(contact(S, far, 0.5, 0.4));
    let n = 0; for (const y of [cy + ey - 3.2, cy - ey + 3.2]) for (let x = cx - ex + 6; x < cx + ex - 3; x += 2.6) { if ((n++ * 7) % 5 < 2 || !free(x, y, 3.2)) continue; const kd = ["avante", "tucson", "grandeur"][n % 3], L = [4.765, 4.64, 5.05][n % 3], c = makeCar(kd, PAINTS[n % PAINTS.length]); placeCar(c, S.obb([x, y], y > cy ? -Math.PI / 2 : Math.PI / 2, L / 2, 0.93)); c.traverse(m => { m.castShadow = false; }); scene.add(c); }
    for (const x of [cx + ex - 3.2, cx - ex + 3.2]) for (let y = cy - ey + 7.5; y < cy + ey - 7; y += 2.6) { if ((n++ * 3) % 5 < 2 || !free(x, y, 3.2)) continue; const c = makeCar(["avante", "tucson", "grandeur"][n % 3], PAINTS[n % PAINTS.length]); placeCar(c, S.obb([x, y], x > cx ? Math.PI : 0, [2.38, 2.32, 2.52][n % 3], 0.93)); c.traverse(m => { m.castShadow = false; }); scene.add(c); }
  }
  // 지상 · 밤 · 비: 연습 구역 둘레에 주차선과 서 있는 차, 가로등. 밤에는 가로등이 켜진다(PM 2026-12-24 "휑하다")
  if (!under) {
    const put = (x, y, h, hx, hy) => S.obb([x, y], h, hx, hy), KD = ["avante", "tucson", "grandeur"], LN = [4.765, 4.64, 5.05], cars = [], lot = new Flat(), pl = [], lamps = []; let n = 0;
    const row = (x0, x1, y, up) => { for (let x = x0; x <= x1 + 0.01; x += 2.6) { lot.band([x - 1.3, y - 2.6], [x - 1.3, y + 2.6], 0.12, 0.004); if ((++n * 7) % 11 < 8) { const k = (n * 5 + (n >> 2)) % 3; cars.push([KD[k], PAINTS[(n * 7) % PAINTS.length], put(x, y + ((n * 3) % 5 - 2) * 0.06, up ? Math.PI / 2 : -Math.PI / 2, LN[k] / 2, 0.93)]); } } lot.band([x0 - 1.3, y + (up ? 2.6 : -2.6)], [x1 + 1.3, y + (up ? 2.6 : -2.6)], 0.12, 0.004); };
    const col = (y0, y1, x, right) => { for (let y = y0; y <= y1 + 0.01; y += 2.6) { lot.band([x - 2.6, y - 1.3], [x + 2.6, y - 1.3], 0.12, 0.004); if ((++n * 5) % 9 < 6) { const k = (n * 4 + (n >> 1)) % 3; cars.push([KD[k], PAINTS[(n * 5) % PAINTS.length], put(x, y, right ? Math.PI : 0, LN[k] / 2, 0.93)]); } } };
    const W0 = cx - B.hx, W1 = cx + B.hx, Y0 = cy - B.hy, Y1 = cy + B.hy;
    for (const d of [4.2, 15.5, 20.7]) { row(W0 - 14, W1 + 14, Y1 + d, d !== 20.7); row(W0 - 14, W1 + 14, Y0 - d, d === 20.7); }
    for (const d of [11, 16.2]) { col(Y0 + 1, Y1 - 1, W1 + d, d > 12); col(Y0 + 1, Y1 - 1, W0 - d, d < 12); }
    crowd(scene, cars, cx, cy); scene.add(lot.mesh(new THREE.MeshStandardMaterial({ color: night ? 0x9a9a96 : 0xd9d9d2, roughness: 0.75 }))); scene.add(contact(S, cars.map(c => c[2]), 0.35, 0.5));
    for (const x of [cx - B.hx - 6, cx, cx + B.hx + 6]) for (const y of [Y0 - 0.9, Y1 + 0.9]) lamps.push([x, y, y > cy ? -1 : 1]);
    const heads = []; for (const [x, y, d] of lamps) { for (const [g, dx, dy, z] of [[new THREE.CylinderGeometry(0.06, 0.09, 6, 10), 0, 0, 3], [new THREE.BoxGeometry(0.07, 0.07, 1.5), 0, d * 0.7, 5.96], [new THREE.CylinderGeometry(0.22, 0.24, 0.35, 12), 0, 0, 0.17]]) { g.translate(x + dx, z, -(y + dy)); pl.push(g); } const h = new THREE.BoxGeometry(0.3, 0.07, 0.7); h.translate(x, 5.9, -(y + d * 1.5)); heads.push(h); }
    const pole = new THREE.Mesh(mergeGeometries(pl), new THREE.MeshStandardMaterial({ color: 0x5b6068, roughness: 0.55, metalness: 0.4 })), head = new THREE.Mesh(mergeGeometries(heads), night ? new THREE.MeshBasicMaterial({ color: new THREE.Color(5, 4.4, 3.4), fog: false }) : new THREE.MeshStandardMaterial({ color: 0xd8dade, roughness: 0.4 })); pole.castShadow = true; scene.add(pole, head); hide.push(pole, head);
    if (night) for (const [x, y, d] of lamps) { const L = new THREE.SpotLight(0xffdcae, 260, 24, 1.12, 0.9, 1.6); L.position.set(x, 5.8, -(y + d * 1.5)); L.target.position.set(x, 0, -(y + d * 4)); scene.add(L, L.target); }
  }
  // 내 차(사이드미러에서만 보인다) · 돌발(사람·아이·카트)
  const own = makeCar((spec.key || "AVANTE").toLowerCase(), "#ffffff"); own.visible = false; scene.add(own);
  const hz = new THREE.Group(); hz.visible = false; scene.add(hz);
  return { sc, env, scene, floor, cut, hide, roof, mark: markMesh, shiny: !!floorM.userData.shiny, own, hz, hzType: null, doneMesh, sun };
}

/** 돌발(보행자 · 아이 · 카트 미는 사람): 동작 사진 10칸(5×2) = 걷기 6 · 서기 · 인사 · 놀람 2. 카메라 쪽을 보게 세우고 칸을 넘겨 움직인다.
 *  크기와 칸 고르기는 sim.js hazPic · hazFrame(앱 Hazard.frame 과 같다) */
function buildHazard(grp, h, S) { grp.clear(); const I = S.hazPic(h.type), k = I.k, t = TX["h_" + k], w = t.image.width / 5 / I.px, H = t.image.height / I.rows / I.px;
  const m = new THREE.Mesh(new THREE.PlaneGeometry(w, H).translate(0, H / 2 - I.pad / I.px, 0), new THREE.MeshStandardMaterial({ map: t, transparent: true, alphaTest: 0.3, roughness: 0.95, side: THREE.DoubleSide, emissive: 0xffffff, emissiveMap: t, emissiveIntensity: 0.22 })); m.castShadow = true; grp.add(m); grp.userData.card = m; t.repeat.set(0.2, 1 / I.rows);
  const s = new THREE.Mesh(new THREE.PlaneGeometry(I.sw * 1.3, Math.max(0.5, I.sw * 0.6)), new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false })); s.rotation.x = -Math.PI / 2; s.position.y = 0.012; grp.add(s); }

/** 장면 고르기: 최근 셋까지 들고 있는다(홈 미리보기 · 주차 순서 · 운전이 번갈아 그려도 다시 만들지 않게) */
function pick(S, spec, sc) { const env = API.env || sc.env || "underground"; cur = held.find(c => c.sc === sc && c.env === env && c.key === spec.key);
  if (!cur) { cur = build(S, spec, sc); cur.key = spec.key; held.push(cur); if (held.length > 3) held.shift().scene.traverse(o => { if (o.isInstancedMesh) o.dispose(); if (o.geometry && !o.geometry.userData.keep) o.geometry.dispose(); }); shadowStamp = -1; }
  if (cur !== shown) { shown = cur; shadowStamp = -1; } return cur; }
let shown = null;
function putHazard(S, hz, C) { cur.hz.visible = !!hz; if (!hz) return; if (cur.hzType !== hz.type) { buildHazard(cur.hz, hz, S); cur.hzType = hz.type; } cur.hz.position.set(hz.pos[0], 0, -hz.pos[1]); const rx = Math.sin(C.yaw), ry = -Math.cos(C.yaw), v = hz.vel || [rx, ry], away = Math.atan2(C.pos[1] - hz.pos[1], C.pos[0] - hz.pos[0]);
  cur.hz.rotation.y = away + Math.PI / 2; const fr = S.hazFrame(hz), c = cur.hz.userData.card, t = c.material.map, front = hz.type !== "cart" && fr > 5 && fr < 10, rows = S.hazPic(hz.type).rows; c.scale.x = !front && v[0] * rx + v[1] * ry < 0 ? -1 : 1; t.offset.set((fr % 5) / 5, 1 - (Math.floor(fr / 5) + 1) / rows); }
function shade() { const s = Math.floor(performance.now() / 30); R.shadowMap.needsUpdate = s !== shadowStamp; shadowStamp = s; }   // 그림자는 프레임에 한 번
/** 위에서 비스듬히 본 주차장(홈 미리보기 · 어라운드뷰 · 주차 순서 · 결과). C = { T:[x,y] 바라보는 곳, D 거리, E 각도, f, cx, cy } = view.js drawParkView 의 투영과 같은 값.
 *  ink = 바닥에 붙일 표시(들어갈 칸 · 노란 선)를 화면 좌표로 그린 캔버스: 바닥 바로 위 판에 입혀 차가 자연스럽게 가린다. 천장은 걷고 벽 · 기둥은 낮게 자른다 */
const oc = new THREE.PerspectiveCamera(), INK = { m: null, t: null };
API.overview = function (g, W, H, C, ink, S, spec, snap, sc) {
  if (!API.ready || R.getContext().isContextLost()) return false;
  try {
    pick(S, spec, sc); const c = cur, fog = c.scene.fog, fn = fog.near, ff = fog.far;
    if (!INK.m) { INK.m = new THREE.Mesh(new THREE.PlaneGeometry(400, 400), new THREE.ShaderMaterial({ uniforms: { t: { value: null }, q: { value: new THREE.Vector2() } }, vertexShader: "void main(){ gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }", fragmentShader: "uniform sampler2D t; uniform vec2 q; void main(){ gl_FragColor = texture2D(t, gl_FragCoord.xy / q); }", transparent: true, depthWrite: false, premultipliedAlpha: true })); INK.m.rotation.x = -Math.PI / 2; INK.m.renderOrder = 9; }
    if (!INK.t || INK.t.image !== ink || INK.w !== W || INK.h !== H) { if (INK.t) INK.t.dispose(); INK.t = new THREE.CanvasTexture(ink); INK.t.premultiplyAlpha = true; INK.t.generateMipmaps = false; INK.t.minFilter = THREE.LinearFilter; INK.w = W; INK.h = H; }
    INK.t.needsUpdate = true; INK.m.material.uniforms.t.value = INK.t; INK.m.material.uniforms.q.value.set(W, H); INK.m.position.set(C.T[0], 0.014, -C.T[1]); c.scene.add(INK.m);
    c.own.visible = true; placeCar(c.own, snap.body); c.doneMesh.visible = false; c.mark.visible = false; for (const m of c.hide) m.visible = false; if (c.roof) c.roof.visible = false; fog.near = 500; fog.far = 900;
    for (const q of c.cut) { q.m.visible = q.h > 0; if (q.h > 0) { q.m.scale.y = q.h / q.z; q.m.position.y = q.h / 2; } }
    const back = C.D * Math.cos(C.E), eye = [C.T[0] - back * Math.cos(C.h), C.T[1] - back * Math.sin(C.h)]; putHazard(S, snap.hazard, { pos: eye, yaw: C.h });   // h = 화면 위쪽이 되는 방향
    const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false);
    const n = 6, k = n / C.f; oc.position.set(eye[0], C.D * Math.sin(C.E), -eye[1]); oc.up.set(0, 1, 0); oc.lookAt(C.T[0], 0, -C.T[1]); oc.near = n; oc.far = 160;
    oc.projectionMatrix.makePerspective(-C.cx * k, (W - C.cx) * k, C.cy * k, -(H - C.cy) * k, n, 160); oc.projectionMatrixInverse.copy(oc.projectionMatrix).invert();
    shade(); const rk = REFL.k.value, fc = c.floor.material.color, f0 = fc.getHex(); REFL.k.value = 0; if (c.env === "rain") fc.setHex(0xb4bcc6); else if (c.env === "underground") fc.setHex(0xb9beb9);   // 비침을 끈 만큼 바닥 색을 맞춘다
     R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(c.scene, oc); REFL.k.value = rk; fc.setHex(f0);
    g.save(); g.setTransform(1, 0, 0, 1, 0, 0); g.drawImage(cv, 0, cv.height - H, W, H, 0, 0, W, H); g.restore();
    c.scene.remove(INK.m); c.mark.visible = true; for (const m of c.hide) m.visible = true; if (c.roof) c.roof.visible = true; fog.near = fn; fog.far = ff; for (const q of c.cut) { q.m.visible = true; q.m.scale.y = 1; q.m.position.y = q.z / 2; }
  } catch (e) { console.warn("3D", e); API.failed = true; API.ready = false; return false; }
  return true;
};

const cam = new THREE.PerspectiveCamera(60, 1, 0.08, 120);
/** view.js 가 부른다. g = 2D 캔버스, C = { pos:[x,y], yaw, h, pitch, hfov, mirror }. 그렸으면 true */
API.render = function (g, W, H, C, S, spec, snap, sc, opts) {
  if (!API.ready || R.getContext().isContextLost()) return false;
  const t0 = performance.now();
  try {
    pick(S, spec, sc);
    const own = opts && (opts.ownSide || opts.ownBody); cur.own.visible = !!own; if (own) placeCar(cur.own, snap.body);
    // 내 차 바퀴: 간 거리만큼 굴린다(사이드미러에서 뒷바퀴가 도는 것이 보인다)
    { const ps = snap.pose, lp = cur.lastPose; if (lp && (lp.x !== ps.x || lp.y !== ps.y)) cur.travel = (cur.travel || 0) + (ps.x - lp.x) * Math.cos(ps.h) + (ps.y - lp.y) * Math.sin(ps.h); cur.lastPose = { x: ps.x, y: ps.y };
      const L = snap.body.hx * 2;
      for (const w of cur.own.userData.wheels) { w.spin.rotation.z = -(cur.travel || 0) / (w.r * L); } }
    cur.doneMesh.visible = snap.phase === "PARKED";
    putHazard(S, snap.hazard, C);
    const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false);
    cam.near = 0.08; cam.fov = 2 * Math.atan(Math.tan(C.hfov / 2) * H / W) * 180 / Math.PI; cam.aspect = W / H; cam.updateProjectionMatrix();
    cam.position.set(C.pos[0], C.h, -C.pos[1]); const cp = Math.cos(C.pitch);
    cam.up.set(0, 1, 0); cam.lookAt(C.pos[0] + Math.cos(C.yaw) * cp, C.h - Math.sin(C.pitch), -(C.pos[1] + Math.sin(C.yaw) * cp));
    shade();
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
    if (/[?&]3d=0/.test(location.search)) { API.failed = true; API.why = "off"; self.dispatchEvent(new Event("ssok3d")); return; }
    stat("3D 불러오는 중");
    const cv = document.createElement("canvas");
    R = new THREE.WebGLRenderer({ canvas: cv, antialias: true, alpha: false, powerPreference: "high-performance" });
    R.setPixelRatio(1); R.setSize(1280, 800, false); R.toneMapping = THREE.ACESFilmicToneMapping; R.toneMappingExposure = 1.05; R.outputColorSpace = THREE.SRGBColorSpace;
    R.shadowMap.enabled = true; R.shadowMap.type = THREE.PCFSoftShadowMap; R.shadowMap.autoUpdate = false;
    cv.addEventListener("webglcontextlost", e => { e.preventDefault(); }); cv.addEventListener("webglcontextrestored", () => { cur = null; });
    pm = new THREE.PMREMGenerator(R);
    const base = new URL("./3d/", import.meta.url).href;
    const [hdr, g1, g2, g3, s1, s2, s3] = await Promise.all([new RGBELoader().loadAsync(base + "parking_garage_1k.hdr"), ...["avante", "grandeur", "tucson"].map(n => new GLTFLoader().loadAsync(base + n + "-27b.glb")), ...["avante", "grandeur", "tucson"].map(n => new GLTFLoader().loadAsync(base + n + "-27s.glb"))]);
    envTex = pm.fromEquirectangular(hdr).texture; hdr.dispose();
    await Promise.all(["epoxy", "wall", "asphalt", "ceil", "sky", "h_person4", "h_child4", "h_cart"].map(async k => { const t = TX[k] = await new THREE.TextureLoader().loadAsync(base + (k === "sky" || k[1] === "_" ? k : "t_" + k) + ".webp"); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8; t.wrapS = THREE.RepeatWrapping; if (k[1] === "_") { t.wrapS = THREE.ClampToEdgeWrapping; t.repeat.set(0.2, 0.5); } else if (k !== "sky") t.wrapT = THREE.RepeatWrapping; }));
    FAR.avante = small(s1); FAR.grandeur = small(s2, 0.04); FAR.tucson = small(s3); MODELS.avante = prep(g1, [1.4825, -1.2675], 0.335); MODELS.grandeur = prep(g2, [1.595, -1.3], 0.352, 0.04); MODELS.tucson = prep(g3, [1.44, -1.315], 0.355);
    blobTex = BLOB(); stripeTex = tex(256, 256, (c, w, h) => { c.fillStyle = "#f2c21a"; c.fillRect(0, 0, w, h); c.fillStyle = "#151515"; for (let i = -4; i < 8; i++) { c.beginPath(); c.moveTo(i * 64, 0); c.lineTo(i * 64 + 32, 0); c.lineTo(i * 64 + 32 + h, h); c.lineTo(i * 64 + h, h); c.fill(); } });
    API.core = { R, envTex, MODELS, build }; API._mk = makeCar; API.ready = true; stat(""); self.dispatchEvent(new Event("ssok3d"));
  } catch (e) { console.warn("3D 준비 실패 — 종전 그림으로 그립니다", e); API.failed = true; API.why = String(e && e.message || e).slice(0, 60); self.dispatchEvent(new Event("ssok3d")); stat("3D 꺼짐 · " + API.why); setTimeout(() => stat(""), 8000); }
})();
