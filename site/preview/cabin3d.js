/* 쏙 SSOK — 운전석 3D(의자 · 핸들 맞추기, 룸미러 맞추기). 렌더러 · 조명 환경 · 차 모델은 view3d.js 와 함께 쓴다.
 * 단위는 미터. x = 차 앞, y(three) = 위, z = 차 오른쪽. 사람 = MakeHuman 기본 몸(CC0), 의자 · 핸들 · 대시보드는 직접 만든 모델(3d/cabin.glb). */
import * as THREE from "three";
import { GLTFLoader } from "./vendor/GLTFLoader.js";
const API = self.SSOK_CABIN = { ready: false }, V = (x, y, z) => new THREE.Vector3(x, y, z);
const DR = -0.37;                       // 운전석 가운데(왼쪽)
const HIPY = 0.52, ANK = V(0.66, 0.262, DR + 0.05), WH_TILT = 0.42, RIM = 0.178;   // 엉덩관절 높이 · 브레이크를 밟은 발목 · 핸들 기울기 · 림 반지름
let X, N = {}, J, IDX, LEN, scene, own, seatG, wheelG, bones, skel, skins = [], mats, room;

/** 상태(0~1 셋) → 실제 치수와 판정. 의자 앞뒤 28 cm · 핸들 앞뒤 12 cm · 위아래 9 cm */
API.geom = function (p) {
  const L = LEN || { th: 0.435, sh: 0.40, ua: 0.236, la: 0.233 }, hx = 0.03 - p.seat * 0.27, hip = V(hx, HIPY, DR + 0.11), d = hip.distanceTo(ANK), full = L.th + L.sh, reach = d <= full * 0.999;
  const bend = reach ? 180 - Math.acos((L.th ** 2 + L.sh ** 2 - d * d) / (2 * L.th * L.sh)) * 180 / Math.PI : 0;
  const W = V(0.035 + (1 - p.wx) * 0.12, 0.885 - p.wy * 0.09, DR), top = W.clone().add(V(Math.sin(WH_TILT) * RIM, Math.cos(WH_TILT) * RIM, 0)), wrist = top.clone().add(V(-0.035, 0.035, 0.0));
  const sh = V(hx - 0.172, HIPY + 0.445, DR - 0.165), arm = L.ua + L.la, da = sh.distanceTo(wrist), eye = V(hx - 0.150, HIPY + 0.69, DR);
  const los = eye.y + (0.90 - eye.y) * (top.x - eye.x) / (0.63 - eye.x), low = W.y - RIM * Math.cos(WH_TILT), kneeTop = 0.655;
  return { hip, hx, d, reach, bend, W, top, wrist, sh, da, arm, eye, okKnee: reach && bend >= 15 && bend <= 45, okReach: da <= arm * 1.0 && da >= arm * 0.88, okView: top.y <= los + 0.005 && low >= kneeTop, near: da < arm * 0.88, knee: low < kneeTop };
};
const m4 = new THREE.Matrix4(), basis = (d, n) => { const a = d.clone().normalize(), b = n.clone().addScaledVector(a, -n.dot(a)).normalize(), c = a.clone().cross(b); return new THREE.Matrix4().makeBasis(a, b, c); };
const turn = (d0, n0, d1, n1) => basis(d1, n1).multiply(basis(d0, n0).transpose());
const jt = k => J[IDX[k]];
function put(k, at, rot) { bones[IDX[k]].matrixWorld.copy(rot).setPosition(at); }
/** 두 마디 관절: 뿌리 a, 끝 t, 굽는 쪽 pole → 가운데 관절 */
function ik(a, t, l1, l2, pole) { const v = t.clone().sub(a), d = Math.min(v.length(), (l1 + l2) * 0.9995), u = v.normalize(), x = (l1 * l1 - l2 * l2 + d * d) / (2 * d), h = Math.sqrt(Math.max(0, l1 * l1 - x * x)), n = pole.clone().addScaledVector(u, -pole.dot(u)).normalize(); return { mid: a.clone().addScaledVector(u, x).addScaledVector(n, h), end: a.clone().addScaledVector(u, d) }; }
function pose(G) {
  const rz = a => new THREE.Matrix4().makeRotationZ(a), hipMid = V(G.hx, HIPY, DR), h0 = jt("hips"), th0 = jt("thL").clone().add(jt("thR")).multiplyScalar(0.5);
  const lean = { hips: 0.42, spine: 0.46, chest: 0.36, neck: 0.04, head: -0.06 }, pos = {}; pos.hips = hipMid.clone().add(h0.clone().sub(th0).applyMatrix4(rz(lean.hips)));
  for (const [k, p] of [["spine", "hips"], ["chest", "spine"], ["neck", "chest"], ["head", "neck"]]) pos[k] = pos[p].clone().add(jt(k).clone().sub(jt(p)).applyMatrix4(rz(lean[p])));
  for (const k in lean) put(k, pos[k], rz(lean[k]));
  const F = V(1, 0, 0), U = V(0, 1, 0);
  for (const s of ["L", "R"]) { // 다리: 오른발 = 브레이크, 왼발 = 발 받침
    const a = pos.hips.clone().add(jt("th" + s).clone().sub(h0).applyMatrix4(rz(lean.hips))); a.y = HIPY; a.x = G.hx;
    const t = s === "R" ? ANK.clone() : V(Math.min(0.70, G.hx + LEN.d * 0.955), 0.27, DR - 0.13), q = ik(a, t, LEN.th, LEN.sh, V(0.25, 1, s === "R" ? 0.05 : -0.12));
    const r0 = jt("sh" + s).clone().sub(jt("th" + s)), r1 = jt("ft" + s).clone().sub(jt("sh" + s)); put("th" + s, a, turn(r0, F, q.mid.clone().sub(a), U)); put("sh" + s, q.mid, turn(r1, F, q.end.clone().sub(q.mid), U));
    const ok = s === "L" || G.reach; put("ft" + s, q.end, turn(F, U, ok ? V(Math.cos(0.62), Math.sin(0.62), 0) : V(1, 0.05, 0), U)); }
  // 팔: 왼손 = 손목을 핸들 위(12시)에 얹는다 · 오른손 = 3시를 쥔다
  const tilt = V(-Math.cos(WH_TILT), Math.sin(WH_TILT), 0), up = V(Math.sin(WH_TILT), Math.cos(WH_TILT), 0);
  for (const s of ["L", "R"]) { const sg = s === "L" ? -1 : 1, a = pos.chest.clone().add(jt("ua" + s).clone().sub(jt("chest")).applyMatrix4(rz(lean.chest))); if (s === "L") a.copy(G.sh); else a.x += 0.03;
    const t = s === "L" ? G.wrist : G.W.clone().add(V(0, 0, RIM + 0.012)).addScaledVector(tilt, 0.055).addScaledVector(up, -0.035), q = ik(a, t, LEN.ua, LEN.la, V(-0.1, -1, sg * 0.55));
    const r0 = jt("la" + s).clone().sub(jt("ua" + s)), r1 = jt("ha" + s).clone().sub(jt("la" + s)), n0 = r0.clone().cross(r1), d0 = q.mid.clone().sub(a), d1 = q.end.clone().sub(q.mid), n1 = d0.clone().cross(d1); if (n1.length() < 1e-4) n1.set(0, 0, sg);
    put("ua" + s, a, turn(r0, n0, d0, n1)); put("la" + s, q.mid, turn(r1, n0, d1, n1));
    const E = J.ex, w = jt("ha" + s), kn = E["k" + s].clone().sub(w), side = E["i" + s].clone().sub(E["p" + s]), palm = kn.clone().cross(side).multiplyScalar(s === "L" ? 1 : -1);   // palm = 손바닥이 보는 쪽
    if (s === "L") put("haL", q.end, turn(kn, palm, V(0.80, -0.42, 0.10), V(-0.4, -1, 0))); else put("haR", q.end, turn(kn, palm, V(0.80, 0.50, -0.12), V(0, 0, -1))); }
  skel.update();
}
function screenTex() { const c = document.createElement("canvas"); c.width = 512; c.height = 300; const g = c.getContext("2d"); const l = g.createLinearGradient(0, 0, 512, 300); l.addColorStop(0, "#1b2030"); l.addColorStop(1, "#0f1118"); g.fillStyle = l; g.fillRect(0, 0, 512, 300);
  g.fillStyle = "#2a2f40"; g.beginPath(); g.roundRect(16, 16, 300, 236, 18); g.fill(); g.fillStyle = "#1A66F0"; g.beginPath(); g.moveTo(150, 60); g.lineTo(196, 60); g.lineTo(220, 220); g.lineTo(126, 220); g.fill(); g.fillStyle = "#39405a"; for (let i = 0; i < 2; i++) { g.beginPath(); g.roundRect(332, 16 + i * 122, 164, 112, 18); g.fill(); } g.fillStyle = "#e9ebf2"; for (let i = 0; i < 6; i++) { g.beginPath(); g.roundRect(120 + i * 46, 264, 24, 24, 7); g.fill(); }
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t; }
function load() { X = self.SSOK_3D.core; const M = (c, r, o) => new THREE.MeshStandardMaterial({ color: c, roughness: r, metalness: 0, envMapIntensity: 0.55, ...o });
  mats = { seat: M(0x4a4f5e, 0.62), insert: M(0x6b7183, 0.8), sole: M(0x2c2f38, 0.7), base: M(0x2c2f38, 0.6), dash: M(0x3a3e4a, 0.7), wheel: M(0x23262e, 0.45), pedal: M(0x9aa0ae, 0.35, { metalness: 0.5 }), cloth: M(0x8fa0c4, 0.85), skin: M(0xe3d5ca, 0.6), hair: M(0x3a3433, 0.75), eyes: M(0x2a2a2e, 0.25), shoe: M(0xf0f1f5, 0.6) };
  return new GLTFLoader().loadAsync(new URL("./3d/cabin.glb", import.meta.url).href).then(f => { f.scene.traverse(o => { if (o.isMesh) N[o.name] = o.geometry; });
    const e = f.scene.userData; J = e.J.map(a => V(...a)); J.ex = {}; for (const k of ["kL", "kR", "iL", "pL", "iR", "pR"]) J.ex[k] = V(...e[k]); IDX = Object.fromEntries(e.R.map((k, i) => [k, i])); const D = (a, b) => jt(a).distanceTo(jt(b)); LEN = { th: D("thR", "shR"), sh: D("shR", "ftR"), ua: D("uaL", "laL"), la: D("laL", "haL") }; LEN.d = LEN.th + LEN.sh;
    scene = new THREE.Scene(); scene.environment = X.envTex; scene.environmentIntensity = 0.55;
    const key = new THREE.DirectionalLight(0xffffff, 2.4); key.position.set(-1.2, 3.2, -3.2); key.target.position.set(0.1, 0.6, DR); key.castShadow = true; Object.assign(key.shadow.camera, { left: -1.4, right: 1.4, top: 1.4, bottom: -1.4, near: 0.5, far: 8 }); key.shadow.mapSize.set(1024, 1024); key.shadow.bias = -0.0008; key.shadow.normalBias = 0.012; key.shadow.radius = 5; scene.add(key, key.target);
    const rim = new THREE.DirectionalLight(0x9db8ff, 1.3); rim.position.set(-2.5, 1.6, 2.5); scene.add(rim);
    const mesh = (k, to) => { const m = new THREE.Mesh(N[k], mats[k]); m.castShadow = m.receiveShadow = true; m.frustumCulled = false; to.add(m); return m; };
    seatG = new THREE.Group(); mesh("seat", seatG); mesh("insert", seatG); scene.add(seatG); const bs = new THREE.Group(); mesh("base", bs); seatG.add(bs); mesh("dash", scene); const pd = mesh("pedal", scene); pd.position.set(0.80, 0.285, DR + 0.05);
    wheelG = new THREE.Group(); const wi = mesh("wheel", wheelG); wi.rotation.z = -WH_TILT; scene.add(wheelG);
    const lit = (w, h, x, y, z, tex) => { const g = new THREE.Group(), b = new THREE.Mesh(new THREE.BoxGeometry(0.014, h + 0.014, w + 0.014), mats.wheel), f = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ map: tex, toneMapped: false })); f.rotation.y = -Math.PI / 2; f.position.x = -0.0085; g.add(b, f); g.position.set(x, y, z); g.rotation.z = -0.12; scene.add(g); return g; };
    lit(0.33, 0.20, 0.565, 0.90, 0.02, screenTex()); lit(0.24, 0.075, 0.62, 0.925, DR, screenTex());
    const fl = new THREE.Mesh(new THREE.BoxGeometry(2.0, 0.02, 1.5), mats.base); fl.position.set(0.05, 0.165, 0); fl.receiveShadow = true; scene.add(fl);
    bones = e.R.map(() => { const b = new THREE.Bone(); b.matrixAutoUpdate = false; b.matrixWorldAutoUpdate = false; return b; }); skel = new THREE.Skeleton(bones, J.map(p => new THREE.Matrix4().makeTranslation(-p.x, -p.y, -p.z)));
    for (const k of ["cloth", "skin", "eyes", "hair"]) { const m = new THREE.SkinnedMesh(N[k], mats[k]); m.bindMode = "detached"; m.bind(skel, new THREE.Matrix4()); m.castShadow = m.receiveShadow = true; m.frustumCulled = false; scene.add(m); skins.push(m); }
    // 신발: 발목에 붙는 둥근 모양
    API.shoes = ["L", "R"].map(s => { const g = new THREE.Group(); mesh("shoe", g); mesh("sole", g); g.matrixAutoUpdate = false; scene.add(g); return { s, g }; });
    // 차체: 고른 차를 투명하게(윤곽만 또렷하게) 겹친다
    API.ghost = (key, dark) => { const Mo = X.MODELS[key]; if (own) scene.remove(own); own = new THREE.Group(); const L = { avante: 4.765, grandeur: 5.05, tucson: 4.64 }[key];
      const m = new THREE.ShaderMaterial({ transparent: true, uniforms: { t: { value: Mo.map }, c: { value: new THREE.Color(dark ? 0xcfd8f5 : 0x5b6785) }, L: { value: L }, k: { value: dark ? 0.79 : 1.0 } }, vertexShader: "varying vec2 u; varying vec3 n; varying vec3 p; varying vec3 w; uniform float L; void main(){u=uv; w=position*L; n=normalize(normalMatrix*normal); vec4 q=modelViewMatrix*vec4(position,1.); p=q.xyz; gl_Position=projectionMatrix*q;}", fragmentShader: "uniform sampler2D t; uniform vec3 c; uniform float k; varying vec2 u; varying vec3 n; varying vec3 p; varying vec3 w; void main(){ float f=1.-abs(dot(normalize(n),normalize(-p))); vec2 q=abs(vec2(w.x-.16,w.y-.86))-vec2(.86,.74)+.3; float d=length(max(q,0.))+min(max(q.x,q.y),0.)-.3; float o=smoothstep(-.10,.10,d); vec3 a=texture2D(t,u).rgb*k; float g=pow(f,3.)*.55+.03; gl_FragColor=vec4(mix(c,a,o),mix(g,1.,o));\n#include <colorspace_fragment>\n }" });
      own.add(new THREE.Mesh(Mo.body, m)); for (const w of Mo.wheels) { const x = new THREE.Mesh(w.geo, new THREE.MeshBasicMaterial({ map: Mo.map, toneMapped: false, color: dark ? 0xe6e6e6 : 0xffffff })); x.position.copy(w.c); own.add(x); } own.scale.setScalar(L); own.position.set({ avante: 0, grandeur: 0.06, tucson: 0.10 }[key], { avante: 0, grandeur: -0.02, tucson: -0.13 }[key], 0); own.children[0].renderOrder = 5; scene.add(own); own.key = key + dark; };
    API.ready = true; dispatchEvent(new Event("ssokcabin")); }); }
const cam = new THREE.PerspectiveCamera(24, 1, 0.1, 30);
function shot(g, W, H, sc, c) { const R = X.R, cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false); R.shadowMap.needsUpdate = true; R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(sc, c); g.drawImage(cv, 0, cv.height - H, W, H, 0, 0, W, H); }
/** 의자 · 핸들 장면. p = {seat, wx, wy, hot}, 돌려주는 값 = 화면 좌표 도우미 */
API.seat = function (g, W, H, p, key, dark, bg) { const G = API.geom(p); scene.background = new THREE.Color(bg); if (!own || own.key !== key + dark) API.ghost(key, dark);
  seatG.position.set(G.hx, HIPY, DR); wheelG.position.copy(G.W); pose(G); for (const { s, g: o } of API.shoes) o.matrix.copy(bones[IDX["ft" + s]].matrixWorld);
  mats.seat.color.set(dark ? 0x4a4f5e : 0x7d8496); mats.base.color.set(dark ? 0x2c2f38 : 0x9aa0b0); mats.insert.color.set(dark ? 0x767d91 : 0xb9bfcd); mats.dash.color.set(dark ? 0x3a3e4a : 0xa9afbd); mats.seat.emissive.set(p.hot === "seat" ? 0x123a8a : 0); mats.wheel.emissive.set(p.hot === "wheel" ? 0x123a8a : 0);
  cam.aspect = W / H; cam.position.set(0.25, 1.35, -7.2); cam.fov = 2 * Math.atan(Math.max(key === "tucson" ? 0.99 : 0.88, 1.15 / cam.aspect) / 6.8) * 180 / Math.PI; cam.updateProjectionMatrix(); cam.lookAt(key === "tucson" ? 0.02 : 0.10, 0.70, DR); cam.updateMatrixWorld(); shot(g, W, H, scene, cam);
  const P = v => { const q = v.clone().project(cam); return [(q.x + 1) / 2 * W, (1 - q.y) / 2 * H]; }; const a = P(V(0, 0.8, DR)), b = P(V(1, 0.8, DR)); G.px = Math.hypot(b[0] - a[0], b[1] - a[1]); G.wheelAt = P(G.W); G.kneeAt = P(bones[IDX.shR].getWorldPosition ? new THREE.Vector3().setFromMatrixPosition(bones[IDX.shR].matrixWorld) : G.hip); G.wristAt = P(G.wrist); return G; };
/** 룸미러 장면: 운전자 눈에서 본 앞유리 위쪽. 거울 속 = 같은 주차장을 거울에서 뒤로 본 모습 + 뒷유리 틀 */
function makeRoom() { const sc = new THREE.Scene(); sc.environment = X.envTex; sc.environmentIntensity = 0.5; sc.background = null; const M = (c, r) => new THREE.MeshStandardMaterial({ color: c, roughness: r, envMapIntensity: 0.5 });
  const l = new THREE.DirectionalLight(0xffffff, 1.5); l.position.set(-1.5, 0.4, -1.2); sc.add(l); const mir = new THREE.Group(), hs = new THREE.Mesh(N.mirror, M(0x1c1e24, 0.35)); mir.add(hs);
  const rt = new THREE.WebGLRenderTarget(1024, 288, { samples: 4, type: THREE.HalfFloatType }), sh = new THREE.Shape(), a = 0.118, b = 0.030, r = 0.012; sh.moveTo(-a + r, -b); sh.lineTo(a - r, -b); sh.quadraticCurveTo(a, -b, a, -b + r); sh.lineTo(a, b - r); sh.quadraticCurveTo(a, b, a - r, b); sh.lineTo(-a + r, b); sh.quadraticCurveTo(-a, b, -a, b - r); sh.lineTo(-a, -b + r); sh.quadraticCurveTo(-a, -b, -a + r, -b);
  const gg = new THREE.ShapeGeometry(sh, 8), ps = gg.attributes.position, uv = gg.attributes.uv; for (let i = 0; i < ps.count; i++) uv.setXY(i, 0.5 - ps.getX(i) / (2 * a), (ps.getY(i) + b) / (2 * b));   // 좌우 바뀐 거울
  const gl = new THREE.Mesh(gg, new THREE.MeshBasicMaterial({ map: rt.texture })); gl.rotation.y = -Math.PI / 2; gl.position.x = -0.0155; mir.add(gl); sc.add(mir);
  const stem = new THREE.Mesh(new THREE.CylinderGeometry(0.011, 0.016, 0.10, 20), M(0x1c1e24, 0.5)); stem.position.set(0.05, 0.06, 0); stem.rotation.z = -0.35; sc.add(stem);
  const cons = new THREE.Mesh(new THREE.CapsuleGeometry(0.055, 0.10, 10, 24), M(0x2c2f38, 0.7)); cons.scale.set(1, 1, 0.45); cons.rotation.set(Math.PI / 2, 0, 0); cons.rotation.y = 0; cons.scale.set(1.1, 1, 0.5); cons.position.set(0.09, 0.125, 0); sc.add(cons);
  const head = new THREE.Mesh(new THREE.BoxGeometry(1.2, 0.05, 2.2), M(0x5a5f6c, 0.95)); head.position.set(-0.55, 0.155, 0); head.rotation.z = -0.05; sc.add(head); const band = new THREE.Mesh(new THREE.BoxGeometry(0.16, 0.012, 2.2), M(0x0c0d10, 0.4)); band.position.set(0.13, 0.112, 0); band.rotation.z = -0.5; sc.add(band);
  // 거울 속 실내: 뒷유리 틀 · 뒷좌석 머리받침 · 천장(거울 자리가 원점, 뒤가 -x)
  const inn = new THREE.Group(), fr = new THREE.Shape(); fr.moveTo(-3, -2); fr.lineTo(3, -2); fr.lineTo(3, 2); fr.lineTo(-3, 2); const h = new THREE.Path(), P = [[-0.62, -0.29], [0.62, -0.29], [0.52, 0.03], [-0.52, 0.03]]; const q = i => P[(i + 4) % 4], mixp = (u, v, t) => [u[0] + (v[0] - u[0]) * t, u[1] + (v[1] - u[1]) * t];
  for (let i = 0; i < 4; i++) { const e0 = mixp(q(i), q(i - 1), 0.12), e1 = mixp(q(i), q(i + 1), 0.12); i ? h.lineTo(...e0) : h.moveTo(...e0); h.quadraticCurveTo(...q(i), ...e1); } fr.holes.push(h);
  const wall = new THREE.Mesh(new THREE.ExtrudeGeometry(fr, { depth: 0.05, bevelEnabled: true, bevelSize: 0.012, bevelThickness: 0.012, curveSegments: 12 }), M(0x3a3e49, 0.9)); wall.rotation.y = Math.PI / 2; wall.position.set(-2.05, 0, 0); inn.add(wall);
  for (const z of [-0.40, 0, 0.40]) { const m = new THREE.Mesh(new THREE.CapsuleGeometry(0.055, z ? 0.15 : 0.12, 10, 24), M(0x4a4f5e, 0.7)); m.rotation.x = Math.PI / 2; m.scale.set(0.8, 1, 1.15); m.position.set(-1.72, z ? -0.33 : -0.36, z); inn.add(m); }
  const il = new THREE.DirectionalLight(0xffffff, 1.2); il.position.set(1, 1.5, -0.6); inn.add(il, il.target); return room = { sc, mir, rt, inn, wall }; }
const eyeCam = new THREE.PerspectiveCamera(30, 1, 0.02, 90), backCam = new THREE.PerspectiveCamera(14, 1024 / 288, 0.05, 90);
/** p = { mx, my }(각도 오차), gar = { S, spec, sc, pose } */
API.room = function (g, W, H, p, gar) { const R = X.R, q = room || makeRoom(); if (!q.gar) { q.gar = X.build(gar.S, gar.spec, gar.sc); q.gar.own.visible = false; q.gar.scene.add(q.inn); R.shadowMap.needsUpdate = true; }
  const ps = gar.pose, c = Math.cos(ps.h), s = Math.sin(ps.h), at = (f, l, z) => V(ps.x + f * c - l * s, z, -(ps.y + f * s + l * c)), M0 = at(1.95, 0, 1.24), yaw = ps.h, dy = p.mx * 0.0062, dp = p.my * 0.0042;
  q.inn.position.copy(M0); q.inn.rotation.y = yaw; q.inn.visible = true; const dir = V(-Math.cos(yaw + dy), -0.055 + dp, Math.sin(yaw + dy)); backCam.position.copy(M0); backCam.fov = 13; backCam.updateProjectionMatrix(); backCam.lookAt(M0.clone().add(dir));
  const tm = R.toneMappingExposure; R.toneMappingExposure = 1.9; R.setScissorTest(false); R.setRenderTarget(q.rt); R.render(q.gar.scene, backCam); R.setRenderTarget(null); q.inn.visible = false; R.toneMappingExposure = 1.15;
  // 앞유리 밖(초점이 나간 주차장)
  const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false); const vf = 2 * Math.atan(Math.max(0.088, 0.15 / (W / H)) / 0.56) * 180 / Math.PI; eyeCam.aspect = W / H; eyeCam.fov = vf; eyeCam.updateProjectionMatrix(); const eye = at(1.42, 0.30, 1.19); eyeCam.position.copy(eye); eyeCam.lookAt(M0); R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(q.gar.scene, eyeCam);
  g.save(); g.filter = `blur(${Math.round(W / 130)}px)`; g.drawImage(cv, 0, cv.height - H, W, H, -20, -20, W + 40, H + 40); g.restore(); g.fillStyle = "rgba(10,12,16,.12)"; g.fillRect(0, 0, W, H);
  // 흐린 바깥을 배경으로 깔고 거울과 천장을 그린다
  const face = Math.atan2(0.30, 0.53) * 0.5; q.mir.rotation.set(0, -face - dy * 0.6, dp * 0.6); eyeCam.position.set(-0.53, -0.05, -0.30); eyeCam.lookAt(0, 0.012, 0); if (!q.bgT) { q.bgC = document.createElement("canvas"); q.bgT = new THREE.CanvasTexture(q.bgC); q.bgT.colorSpace = THREE.SRGBColorSpace; }
  if (q.bgC.width !== W || q.bgC.height !== H) { q.bgT.dispose(); q.bgC.width = W; q.bgC.height = H; } q.bgC.getContext("2d").drawImage(g.canvas, 0, 0, W, H, 0, 0, W, H); q.bgT.needsUpdate = true; q.sc.background = q.bgT; R.render(q.sc, eyeCam); R.toneMappingExposure = tm; g.drawImage(cv, 0, cv.height - H, W, H, 0, 0, W, H); };
(function wait() { if (self.SSOK_3D && self.SSOK_3D.ready) load().catch(e => console.warn("운전석 3D", e)); else if (!(self.SSOK_3D && self.SSOK_3D.failed)) addEventListener("ssok3d", () => wait(), { once: true }); })();
