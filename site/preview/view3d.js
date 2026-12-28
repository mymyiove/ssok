/* 쏙 SSOK — 3D 장면(브라우저 시안). view.js 의 카메라(후방·전방·사이드미러)가 그리던 바닥·주차선·차·기둥·벽·사람을 WebGL(three.js)로 그린다.
 * 좌표·카메라는 view.js 와 같은 값(핀홀)이라, 그 위에 view.js 가 그리는 가이드선·거리 글자가 바닥에 그대로 맞는다. WebGL 이 없거나 준비 전이면 view.js 가 종전 그림으로 그린다.
 * 차 모델: 플레오스 커넥트가 실린 세 차종(아반떼 · 그랜저 · 투싼). 현대자동차 공식 360도 외관 사진으로 만들었다(출처와 조건은 site/drive3d/cars/CREDITS.txt). 조명 환경: Poly Haven parking_garage (CC0). 벽 · 기둥 · 천장 · 바닥 얼룩: Poly Haven 재질 사진(CC0)을 tools/textures/bake.py 로 가공. 바닥 색 무늬와 바깥 풍경: ElevenLabs 이미지 생성. */
import * as THREE from "three";
import { GLTFLoader } from "./vendor/GLTFLoader.js";
import { RGBELoader } from "./vendor/RGBELoader.js";
import { mergeGeometries } from "./vendor/BufferGeometryUtils.js";

const API = { ready: false, failed: false, frames: 0, ms: 0 };
self.SSOK_3D = API;
const V3 = (x, y, z) => new THREE.Vector3(x, z || 0, -y);   // 시뮬 (x, y, 높이 z) → three (x, 높이, −y)

let R, pm, envTex, MODELS = {}, cur = null, held = [];
const paintCache = new Map();

function tex(w, h, draw, rep) { const c = document.createElement("canvas"); c.width = w; c.height = h; draw(c.getContext("2d"), w, h); const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8; if (rep) { t.wrapS = t.wrapT = THREE.RepeatWrapping; t.repeat.set(rep, rep); } return t; }
function rnd(seed) { let s = seed >>> 0; return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; }; }

/** 차체 면을 고르게: 사진에서 복원한 면이라 잔물결이 있어 비친 빛이 지글거린다. 같은 자리의 점을 묶어 이웃과 방향을 평균한다(꺾인 모서리는 그대로) */
function smoothN(g, times) { const P = g.attributes.position, I = g.index.array, n = P.count, id = new Int32Array(n), map = new Map(); let k = 0; for (let i = 0; i < n; i++) { const q = Math.round(P.getX(i) * 5e3) + "," + Math.round(P.getY(i) * 5e3) + "," + Math.round(P.getZ(i) * 5e3); let v = map.get(q); if (v === undefined) map.set(q, v = k++); id[i] = v; }
  let a = new Float32Array(k * 3); const v = [0, 1, 2].map(() => new THREE.Vector3()), c = new THREE.Vector3(), norm = x => { for (let i = 0; i < x.length; i += 3) { const l = Math.hypot(x[i], x[i + 1], x[i + 2]) || 1; x[i] /= l; x[i + 1] /= l; x[i + 2] /= l; } };
  for (let t = 0; t < I.length; t += 3) { for (let j = 0; j < 3; j++) v[j].fromBufferAttribute(P, I[t + j]); c.subVectors(v[1], v[0]).cross(v[2].sub(v[0])); for (let j = 0; j < 3; j++) { const q = id[I[t + j]] * 3; a[q] += c.x; a[q + 1] += c.y; a[q + 2] += c.z; } } norm(a);
  for (let s = 0; s < times; s++) { const b = a.slice(); for (let t = 0; t < I.length; t += 3) for (let j = 0; j < 3; j++) { const p = id[I[t + j]] * 3, q = id[I[t + (j + 1) % 3]] * 3, d = a[p] * a[q] + a[p + 1] * a[q + 1] + a[p + 2] * a[q + 2]; if (d < 0.8) continue; const w = 0.6; for (let e = 0; e < 3; e++) { b[p + e] += a[q + e] * w; b[q + e] += a[p + e] * w; } } norm(b); a = b; }
  const N = new Float32Array(n * 3); for (let i = 0; i < n; i++) for (let e = 0; e < 3; e++) N[i * 3 + e] = a[id[i] * 3 + e]; g.setAttribute("normal", new THREE.BufferAttribute(N, 3)); }
/** 차 모델(glTF, 미터 단위 · 앞이 +X · 바닥 0): 길이 1 로 줄이고 바퀴 넷의 자리를 찾는다. 모델 바퀴는 차체와 한 덩어리라 떼어 돌리면 조각이 삐져나온다 → 차체는 그대로 두고 휠 면만 사진으로 떠서 원판으로 굴린다(rims). wx = [앞바퀴 x, 뒷바퀴 x](m) */
function prep(gltf, wx, wr, drop = 0) {
  let src; gltf.scene.updateMatrixWorld(true); gltf.scene.traverse(o => { if (o.isMesh) src = o; });
  const geo = src.geometry, P = geo.attributes.position; if (drop) for (let i = 0; i < P.count; i++) P.setY(i, Math.max(0, P.getY(i) - drop));   // 사진 바닥의 그림자까지 차로 잡힌 몫을 덜어 낸다
  const idx = geo.index.array, box = new THREE.Box3().setFromBufferAttribute(P), size = box.getSize(new THREE.Vector3()), L = size.x, half = size.z / 2;
  const face = [0, 0, 0, 0], rr = wr * 0.7;   // 휠 면이 나온 곳(바깥쪽 z)
  for (let i = 0; i < P.count; i++) for (let j = 0; j < 2; j++) if (Math.hypot(P.getX(i) - wx[j], P.getY(i) - wr) < rr) { const k = j * 2 + (P.getZ(i) > 0 ? 0 : 1); face[k] = Math.max(face[k], Math.abs(P.getZ(i))); }
  const body = new THREE.BufferGeometry(); for (const k of ["position", "uv"]) body.setAttribute(k, geo.attributes[k].clone()); body.setIndex(geo.index); smoothN(body, 60); body.scale(1 / L, 1 / L, 1 / L); body.computeBoundingSphere(); body.userData.keep = true;
  const map = src.material.map; map.anisotropy = 8;
  return { map, body, len: L, own: null, rims: null, wheels: face.map((z, k) => ({ c: new THREE.Vector3(wx[k >> 1] / L, wr / L, (k & 1 ? -1 : 1) * (z + 0.004) / L), r: wr / L, rr: rr / L, side: k & 1 ? -1 : 1 })), width: size.z / L, height: size.y / L };
}
/** 외관 사진을 입힌 재질. 흰 차 사진이라 도장 부분에만 색을 곱해 다른 색 차를 만든다(유리 · 타이어는 그대로).
 *  사진 색과 높이로 유리(위쪽의 검은 면) · 도장(밝은 면) · 고무와 플라스틱(아래쪽의 검은 면)을 갈라 비치는 정도를 다르게 한다. belt = 유리가 시작되는 높이(차 길이 1 기준), 0 이면 휠 */
function paint(M, hex, belt = 0) { const key = M.map.uuid + hex + belt; if (!paintCache.has(key)) { const col = new THREE.Color(hex), hsl = col.getHSL({}), m = new THREE.MeshStandardMaterial({ map: M.map, roughness: 0.5, metalness: 0, envMap: carEnv, envMapIntensity: 1 }), u = { value: col }, ub = { value: belt || 99 }, um = { value: hsl.l > 0.8 ? 0 : 0.25 };
    m.userData.u = u; m.onBeforeCompile = s => { s.uniforms.uPaint = u; s.uniforms.uBelt = ub; s.uniforms.uMet = um; s.uniforms.uWh = { value: belt ? new THREE.Vector4(M.wheels[0].c.x, M.wheels[2].c.x, M.wheels[0].r, M.wheels[0].r * WELL) : new THREE.Vector4(9, 9, 0, 0) }; s.uniforms.uOwn = { value: Object.values(OWNS).includes(hex) ? 1 : 0 }; s.vertexShader = "varying float vCy; varying vec3 vCp;\n" + s.vertexShader.replace("#include <begin_vertex>", "#include <begin_vertex>\nvCy = position.y; vCp = position;");
      s.fragmentShader = "uniform vec4 uWh; uniform vec3 uPaint; uniform float uBelt, uMet, uOwn; varying float vCy; varying vec3 vCp; uniform mat3 normalMatrix;\n" + s.fragmentShader.replace("#include <map_fragment>", `float cWh = min(distance(vCp.xy, uWh.xz), distance(vCp.xy, uWh.yz)) - uWh.w, cWa = abs(vCp.z) > 0.1 ? clamp(cWh / max(fwidth(cWh), 1e-6) + 0.5, 0.0, 1.0) : 1.0; if (cWa < 0.02) discard;   // 바퀴 집. 가장자리는 alphaToCoverage 로 매끈하게
        #include <map_fragment>
        diffuseColor.a = cWa; float cHi = max(diffuseColor.r, max(diffuseColor.g, diffuseColor.b)), cLo = min(diffuseColor.r, min(diffuseColor.g, diffuseColor.b)), cSat = smoothstep(0.35, 0.6, (cHi - cLo) / max(cHi, 0.02));
        vec3 cBlur = textureLod(map, vMapUv, 5.0).rgb; float cBody = uBelt > 50.0 ? 0.0 : smoothstep(0.16, 0.42, cHi) * (1.0 - cSat), cGlass = smoothstep(uBelt - 0.004, uBelt + 0.006, vCy) * (1.0 - smoothstep(0.05, 0.16, cHi));
        float cLine = clamp(cHi / max(max(cBlur.r, max(cBlur.g, cBlur.b)), 0.25), 0.0, 1.0); diffuseColor.rgb = mix(diffuseColor.rgb, vec3(0.80 * cLine), cBody * 0.85);   // 사진에 찍혀 있던 반사는 걷고 이음선만 남긴다
        float cDye = smoothstep(0.10, 0.30, max(cBlur.r, max(cBlur.g, cBlur.b))); diffuseColor.rgb = mix(max(diffuseColor.rgb * mix(vec3(0.75), uPaint, uBelt > 50.0 ? 0.0 : cDye), min(diffuseColor.rgb, vec3(0.018))), diffuseColor.rgb, cSat); diffuseColor.rgb = mix(diffuseColor.rgb, diffuseColor.rgb * 0.45, cGlass);`)
        .replace("#include <roughnessmap_fragment>", "float roughnessFactor = mix(mix(0.6, mix(0.14, 0.34, smoothstep(0.55, 0.75, abs(normalize(vNormal * normalMatrix).z))), cBody), 0.05, cGlass); roughnessFactor = mix(roughnessFactor, 0.12, cSat);")
        .replace("#include <metalnessmap_fragment>", "float metalnessFactor = cBody * uMet;")
        .replace("#include <normal_fragment_maps>", `#include <normal_fragment_maps>
          vec3 cNo = normalize(vNormal * normalMatrix); float cSide = smoothstep(0.55, 0.75, abs(cNo.z));
          if (cGlass > 0.01) { vec3 gT = vec3(smoothstep(0.12, 0.34, abs(cNo.x)) * 0.5 * sign(cNo.x), 0.87, vCp.z * 0.9), gS = vec3(vCp.x * 0.22, 0.40, 0.9 * sign(vCp.z)); normal = normalize(mix(normal, normalMatrix * normalize(mix(gT, gS, smoothstep(0.36, 0.46, abs(cNo.z)))), cGlass)); }   // 유리는 판판하게
          if (uBelt < 50.0 && vCp.x > 0.18) { float cTop = smoothstep(0.75, 0.92, cNo.y), cD = abs(vCp.z) - mix(0.105, 0.062, smoothstep(0.22, 0.47, vCp.x)), cU = cTop * smoothstep(0.2, 0.26, vCp.x) * (1.0 - smoothstep(0.42, 0.47, vCp.x));   // 보닛 양쪽의 접힌 선
            normal = normalize(normal + normalMatrix * vec3(0.0, 0.0, sign(vCp.z) * cU * 17.0 * cD * exp(-cD * cD * 5200.0)));
            float gZ = abs(abs(vCp.z) - mix(0.152, 0.137, smoothstep(0.2, 0.44, vCp.x))), gW = fwidth(vCp.z) * 0.8; diffuseColor.rgb *= 1.0 - uOwn * 0.8 * smoothstep(0.3, 0.6, cNo.y) * (1.0 - smoothstep(0.44, 0.455, vCp.x)) * (1.0 - smoothstep(0.0007, 0.0012 + gW, gZ)); }`)
        .replace("#include <lights_physical_fragment>", "#include <lights_physical_fragment>\nmaterial.specularColor = mix(material.specularColor + vec3(0.02) * cBody, vec3(0.085), cGlass);")
        .replace("#include <tonemapping_fragment>", `if (uBelt < 50.0) gl_FragColor.rgb *= mix(0.22, 1.0, smoothstep(0.0, 0.075, vCp.y + 0.02 * cBody)) * mix(1.0, 0.45, smoothstep(0.1, 0.7, -cNo.y));   // 땅에 가까울수록 어둡다
          if (uLk > 0.5 && uLk < 1.5 && uBelt < 50.0) { vec3 cN = inverseTransformDirection(normal, viewMatrix), cV = normalize(vLp - cameraPosition), cR = reflect(cV, cN);   // 형광등이 차체와 유리에 비친다. 보는 자리가 바뀌면 따라 흐른다
          if (cR.y > 0.03) { float cT = (2.62 - vLp.y) / cR.y; vec2 cH = vec2(vLp.x + cR.x * cT, -vLp.z - cR.z * cT); vec2 cQ = vec2(abs(mod(cH.x + 2.5, 5.0) - 2.5), abs(mod(cH.y - uLy, 6.0) - 3.0)); cQ.y = abs(mod(cH.y - uLy + 3.0, 6.0) - 3.0);
            float cW = 0.05 + 0.035 * cT + fwidth(cH.x), cW2 = 0.05 + 0.035 * cT + fwidth(cH.y), cF = 0.045 + 0.955 * pow(1.0 - clamp(dot(-cV, cN), 0.0, 1.0), 5.0), cK = (1.0 - smoothstep(0.16 - cW * 0.5, 0.16 + cW, cQ.x)) * (1.0 - smoothstep(1.3 - cW2, 1.3 + cW2, cQ.y)) * exp(-cT * 0.09);
            gl_FragColor.rgb += vec3(1.0, 0.99, 0.95) * cK * cF * (cBody * mix(13.0, 2.0, cSide) + cGlass * mix(9.0, 3.5, smoothstep(0.36, 0.46, abs(cNo.z)))); } }
          if (uOwn > 0.5 && uLk < 1.5) {   // 내 차만: 전시장처럼 지붕 위의 긴 조명 두 줄과 옆 조명이 도장과 유리에 또렷하게 비친다(PM 2026-12-27 "우리차만 멋지게")
            vec3 hV = normalize(normalize(vViewPosition) * normalMatrix), hN = normalize(normal * normalMatrix), hR = reflect(-hV, hN); float hF = 0.05 + 0.95 * pow(1.0 - clamp(dot(hV, hN), 0.0, 1.0), 5.0), hB = uLk > 0.5 ? 0.35 : 1.0;
            if (hR.y > 0.02) { vec3 hP = vCp + hR * ((1.1 - vCp.y) / hR.y); float hw = 0.02 + fwidth(hP.z), hS = smoothstep(0.075 + hw, 0.075, abs(abs(hP.z) - 0.34)) * smoothstep(1.5, 0.9, abs(hP.x)); gl_FragColor.rgb += vec3(1.0, 0.985, 0.96) * hS * hF * hB * (1.0 - smoothstep(uBelt - 0.012, uBelt, vCp.y) * (1.0 - smoothstep(0.6, 0.8, cNo.y))) * (cBody * 9.0 + cGlass * 2.0); }
            float hH = smoothstep(0.02, 0.12, hR.y) * smoothstep(0.42, 0.2, hR.y) * smoothstep(0.5, 0.8, abs(hR.z)); gl_FragColor.rgb += vec3(0.95, 0.98, 1.0) * hH * hF * hB * (cBody * 2.2);
            gl_FragColor.rgb += diffuseColor.rgb * cSat * uOwn * 0.35; }
          #include <tonemapping_fragment>`); };
    m.alphaToCoverage = !!belt; m.customProgramCacheKey = () => "ssokpaint8"; lit(m); paintCache.set(key, m); } return paintCache.get(key); }
/** 옆 차 · 멀리 선 차: 오토 파킹 화면처럼 한 가지 색의 매끈한 모형(PM 2026-12-27). 내 차와 빈 칸이 먼저 보이고 그리는 일도 가볍다. 사진은 유리 · 타이어 자리를 가르는 데만 쓴다 */
function clay(M) { const key = M.map.uuid + "clay"; if (!paintCache.has(key)) { const m = new THREE.MeshStandardMaterial({ map: M.map, roughness: 0.62, metalness: 0, envMap: carEnv }), ub = { value: M.height * 0.655 };
    m.onBeforeCompile = s => { s.uniforms.uBelt = ub; s.vertexShader = "varying vec3 vCp;\n" + s.vertexShader.replace("#include <begin_vertex>", "#include <begin_vertex>\nvCp = position;");
      s.fragmentShader = "uniform float uBelt; varying vec3 vCp;\n" + s.fragmentShader.replace("#include <map_fragment>", `vec3 cM = texture2D(map, vMapUv, 2.6).rgb; vec3 cS = texture2D(map, vMapUv, 4.4).rgb; float cSf = max(cS.r, max(cS.g, cS.b)), cHi = max(cM.r, max(cM.g, cM.b)), cUp = smoothstep(uBelt - 0.006, uBelt + 0.008, vCp.y), cB = smoothstep(0.10, 0.26, mix(cHi, cSf, cUp));
        diffuseColor.rgb = mix(mix(vec3(0.075, 0.078, 0.083), vec3(0.135, 0.143, 0.155), cUp), vec3(0.235, 0.247, 0.265), cB);`)
        .replace("#include <tonemapping_fragment>", "gl_FragColor.rgb *= mix(0.3, 1.0, smoothstep(0.0, 0.07, vCp.y));\n#include <tonemapping_fragment>"); };
    m.customProgramCacheKey = () => "ssokclay3"; lit(m); paintCache.set(key, m); } return paintCache.get(key); }
function mock(kind, near) { const N = near && MODELS[kind], M = N || FAR[kind], grp = new THREE.Group(), m = new THREE.Mesh(N ? M.body : M.geo, clay(M)); /* 가까운 모형이 아직 안 왔으면 먼 모형으로 먼저 세운다 */ m.castShadow = near; m.receiveShadow = true; grp.add(m); grp.userData.M = M; return grp; }
/** 차에 비치는 주변: 그 주차장을 가운데에서 한 번 찍어 쓴다(형광등 줄 · 벽 · 하늘과 건물). 장소마다 한 장 */
let carEnv = null; const ENVS = {};
function reflect(c) { if (!ENVS[c.env]) { const o = c.scene.position, B = c.sc.bounds.c, fog = c.scene.fog, cap = c.scene.userData.cap, capC = cap && cap.color.clone(), own = c.own.visible; o.set(-B[0], -1.0, B[1]); c.scene.fog = null; c.own.visible = false; if (cap) cap.color.lerp(new THREE.Color(cap.color.b, cap.color.b, cap.color.b), 0.92); c.scene.updateMatrixWorld(true); ENVS[c.env] = pm.fromScene(c.scene, 0, 0.3, 200).texture; if (cap) cap.color.copy(capC); o.set(0, 0, 0); c.scene.fog = fog; c.own.visible = own; c.scene.updateMatrixWorld(true); }
  carEnv = ENVS[c.env]; const k = c.env === "underground" ? 1.5 : c.env === "night" ? 1.4 : 1.15; for (const m of paintCache.values()) { m.envMap = carEnv; m.envMapIntensity = k; } }
/** 번호판: 앞 · 뒤 자리는 모델에서 쟀다([앞 끝 x, 높이, 좌우 치우침, 너비], m). 글자 '쏙'은 실제 번호판에 없는 글자라 남의 번호와 겹치지 않는다 */
const PLATE = { avante: [4.765, [2.384, 0.475, 0, 0.58], [-2.372, 0.46, 0, 0.55]], grandeur: [5.05, [2.522, 0.52, 0.06, 0.55], [-2.512, 0.5, -0.015, 0.55]], tucson: [4.64, [2.321, 0.588, -0.038, 0.54], [-2.32, 0.617, 0, 0.54]] }, plateGeo = {}, plateMat = [];
function plateFor(kind, n) { if (!plateGeo[kind]) { const [L, ...P] = PLATE[kind]; plateGeo[kind] = mergeGeometries(P.map(([x, y, z, w]) => { const g = new THREE.BoxGeometry(0.012, 0.12, w); g.translate(x + Math.sign(x) * 0.004, y, z); g.scale(1 / L, 1 / L, 1 / L); return g; })); plateGeo[kind].userData.keep = true; }
  n %= 8; const a = ["12", "157", "38", "204", "61", "329", "45", "183"][n], b = ["3480", "2716", "9052", "6134", "7728", "4095", "1563", "8241"][n];
  return [plateGeo[kind], plateMat[n] = plateMat[n] || lit(new THREE.MeshStandardMaterial({ roughness: 0.42, map: tex(512, 112, (g, w, h) => { g.fillStyle = "#eceee9"; g.fillRect(0, 0, w, h); g.strokeStyle = "#1a1c1e"; g.lineWidth = 5; g.beginPath(); g.roundRect(5, 5, w - 10, h - 10, 12); g.stroke(); g.fillStyle = "#1b4fa0"; g.fillRect(12, 12, 34, h - 24); g.fillStyle = "#15171a"; g.textAlign = "center"; g.textBaseline = "middle"; g.font = `700 84px ${FONT}`; g.fillText(a + "쏙 " + b, w / 2 + 18, h / 2 + 4, w - 80); }) }))]; }
/** 휠 면 네 장: 옆에서 똑바로 본 그림을 한 번 떠 둔다 */
function rims(M) { if (M.rims) return M.rims; const sc = new THREE.Scene(); sc.add(new THREE.Mesh(M.body, new THREE.MeshBasicMaterial({ map: M.map, toneMapped: false }))); const old = R.getRenderTarget(), geo = new THREE.CircleGeometry(1, 40); geo.userData.keep = true;
  M.rims = M.wheels.map(w => { const cam = new THREE.OrthographicCamera(-w.rr, w.rr, w.rr, -w.rr, 0.001, 0.3); cam.position.set(w.c.x, w.c.y, w.c.z + w.side * 0.1); cam.lookAt(w.c); const t = new THREE.WebGLRenderTarget(256, 256, { type: THREE.HalfFloatType, generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter, anisotropy: 8, samples: 4 }); R.setRenderTarget(t); R.clear(); R.render(sc, cam); return { geo, map: t.texture }; }); R.setRenderTarget(old); return M.rims; }
/** 내 차 바퀴: 모델의 타이어는 바닥으로 갈수록 안으로 말려 미러에서 파묻혀 보인다(PM 2026-12-28). 바퀴 자리를 둥글게 잘라 내고(paint 의 uWh) 곧게 선 타이어를 끼운다. 휠 면은 타이어 옆면보다 살짝 안쪽.
 *  out = 바퀴 위 차체 끝에서 1 cm 안쪽. 땅에 닿는 곳은 조금 눌려 평평하다 */
let tyreMat = null, wellMat = null, touchMat = null, touchGeo = null; const WELL = 1.035;
function ownWheels(M) { if (M.own) return M.own; const L = M.len, P = M.body.attributes.position, n = P.count, wd = 0.225 / L, sag = 0.008 / L;
  const outs = M.wheels.map(w => { let z = 0; for (let i = 0; i < n; i++) if (P.getZ(i) * w.side > 0 && Math.abs(P.getX(i) - w.c.x) < 0.12 / L && P.getY(i) > w.r * 2.04 && P.getY(i) < w.r * 2.3) z = Math.max(z, Math.abs(P.getZ(i))); return z - 0.01 / L; });
  const r = M.wheels[0].r, q = [[0.69, -0.05], [0.72, -0.012], [0.76, -0.003], [0.84, 0], [0.91, -0.004], [0.955, -0.013], [0.985, -0.026], [1, -0.045], [1, -0.18], [0.985, -0.2], [0.95, -0.215], [0.7, -0.22]], tyre = new THREE.LatheGeometry(q.map(([f, z]) => new THREE.Vector2(f * r, z / L)), 72); tyre.rotateX(Math.PI / 2);
  { const T = tyre.attributes.position; for (let i = 0; i < T.count; i++) { const over = -(r - sag) - T.getY(i); if (over > 0) T.setY(i, -(r - sag)); } } tyre.computeVertexNormals(); tyre.userData.keep = true;
  tyreMat = tyreMat || lit(new THREE.MeshStandardMaterial({ color: "#1b1c1e", roughness: 0.82, metalness: 0, side: THREE.DoubleSide }));
  const R1 = r * WELL, d = 0.3 / L, K = 64, I = M.body.index.array;   // 바퀴 집 안쪽(검은 통): 바깥 끝이 둥글게 잘린 차체 끝을 그대로 따라간다
  const wells = M.wheels.map((w, k) => { const e = new Float32Array(K + 1).fill(-1), c = [], s = []; for (let j = 0; j <= K; j++) { const a = j / K * Math.PI * 2; c.push(w.c.x + Math.cos(a) * R1 * 1.004); s.push(w.r + Math.sin(a) * R1 * 1.004); }
    for (let t = 0; t < I.length; t += 3) { const A = I[t], B = I[t + 1], C = I[t + 2], cx = P.getX(C), cy = P.getY(C), cz = P.getZ(C), z0 = cz * w.side; if (z0 < 0.3 / L) continue; const ax = P.getX(A) - cx, ay = P.getY(A) - cy, bx = P.getX(B) - cx, by = P.getY(B) - cy, D = ax * by - bx * ay; if (Math.abs(D) < 1e-12) continue;
      for (let j = 0; j <= K; j++) { const x = c[j] - cx, y = s[j] - cy, u = (x * by - bx * y) / D, v = (ax * y - x * ay) / D; if (u >= 0 && v >= 0 && u + v <= 1) e[j] = Math.max(e[j], (cz + u * (P.getZ(A) - cz) + v * (P.getZ(B) - cz)) * w.side); } }
    const p = [], q = (j, z) => p.push(Math.cos(j / K * Math.PI * 2) * R1 * 1.006, Math.max(Math.sin(j / K * Math.PI * 2) * R1 * 1.006, -r * 0.9), z * w.side), hi = j => e[j] > 0 ? e[j] : outs[k] - 0.06 / L, lo = outs[k] - d;
    for (let j = 0; j < K; j++) { q(j, hi(j)); q(j + 1, hi(j + 1)); q(j, lo); q(j, lo); q(j + 1, hi(j + 1)); q(j + 1, lo); q(j, lo); q(j + 1, lo); p.push(0, 0, lo * w.side); }
    const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(p, 3)); g.computeBoundingSphere(); g.userData.keep = true; return g; });
  wellMat = wellMat || new THREE.MeshBasicMaterial({ color: "#060607", side: THREE.DoubleSide });
  return M.own = { tyre, wells, outs, sag }; }
/** 차 한 대: OBB(b.c · b.h · b.hx · b.hy)에 길이·폭을 맞춘다 → 보이는 차와 부딪히는 상자가 같다 */
let carNo = 0;
function makeCar(kind, hex) { const M = MODELS[kind], grp = new THREE.Group(), mat = paint(M, hex, M.height * 0.655);
  const add = (geo, to) => { const m = new THREE.Mesh(geo, mat); m.castShadow = m.receiveShadow = true; to.add(m); return m; };
  const W = ownWheels(M); add(M.body, grp); { const [g, m] = plateFor(kind, carNo++); grp.add(new THREE.Mesh(g, m)); }
  grp.userData.wheels = M.wheels.map((w, k) => { const spin = new THREE.Group(); spin.position.set(w.c.x, w.r - W.sag, w.side * (W.outs[k] - 0.014 / M.len)); { const t = new THREE.Mesh(W.tyre, tyreMat); t.position.set(w.c.x, w.r - W.sag, w.side * W.outs[k]); if (w.side < 0) t.rotation.y = Math.PI; t.castShadow = t.receiveShadow = true; grp.add(t); const h = new THREE.Mesh(W.wells[k], wellMat); h.position.set(w.c.x, w.r, 0); grp.add(h);
    const f = new THREE.Mesh(touchGeo = touchGeo || Object.assign(new THREE.PlaneGeometry(1, 1).rotateX(-Math.PI / 2), { userData: { keep: true } }), touchMat = touchMat || new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -3 })); f.scale.set(0.62 / M.len, 1, 0.46 / M.len); f.position.set(w.c.x, 0.004 / M.len, w.side * (W.outs[k] - 0.1 / M.len)); f.renderOrder = 1; grp.add(f); }   /* 바퀴가 땅에 닿은 그늘 */ const m = new THREE.Mesh(rims(M)[k].geo, paint(rims(M)[k], hex)); m.receiveShadow = true; m.scale.setScalar(w.rr); if (w.side < 0) m.rotation.y = Math.PI; spin.add(m); grp.add(spin); return { spin, r: w.r }; });
  grp.userData.M = M; return grp; }
/** 멀리 서 있는 차 여러 대: 차종마다 한 번에 그린다. list = [[차종, OBB]] */
const FAR = {};
/** 멀리 있는 차용 가벼운 모형(-27s.glb, 삼각형 5천): 같은 사진을 입혔고 바퀴는 붙어 있다. 길이 1 로 줄인다 */
function small(gltf, drop = 0) { let m; gltf.scene.updateMatrixWorld(true); gltf.scene.traverse(o => { if (o.isMesh) m = o; }); const g = m.geometry, P = g.attributes.position; if (drop) for (let i = 0; i < P.count; i++) P.setY(i, Math.max(0, P.getY(i) - drop)); smoothN(g, 12); g.computeBoundingBox(); const s = g.boundingBox.getSize(new THREE.Vector3()), L = s.x; g.scale(1 / L, 1 / L, 1 / L); g.computeBoundingSphere(); g.userData.keep = true; const map = m.material.map; map.anisotropy = 8; return { geo: g, map, width: s.z / L, height: s.y / L }; }
function crowd(scene, list, cx, cy) { const by = {}; for (const q of list) { const k = q[0] + (q[1].c[0] > cx) + (q[1].c[1] > cy); (by[k] = by[k] || []).push(q); }   // 네 구석으로 나눠 안 보이는 쪽은 건너뛴다
  for (const L of Object.values(by)) { const M = FAR[L[0][0]];
    const im = new THREE.InstancedMesh(M.geo, clay(M), L.length), o = new THREE.Object3D(); L.forEach((q, i) => { const b = q[1], l = b.hx * 2; o.scale.set(l, l, l * (b.hy * 2) / (M.width * l)); o.position.set(b.c[0], 0, -b.c[1]); o.rotation.y = b.h; o.updateMatrix(); im.setMatrixAt(i, o.matrix); }); im.receiveShadow = true; im.computeBoundingSphere(); scene.add(im); } }
const OWN = "#d2d4d5", OWNS = { white: OWN, black: "#17191c", blue: "#1a4487", red: "#981820" };   // 내 차: 흰색(고르면 검정 · 파랑 · 빨강, view.js PAINT). 옆 차는 모두 회색 모형이라 한눈에 찾는다(PM 2026-12-27)
function placeCar(grp, b) { const M = grp.userData.M, L = b.hx * 2, sW = (b.hy * 2) / (M.width * L); grp.scale.set(L, L, L * sW); grp.position.set(b.c[0], 0, -b.c[1]); grp.rotation.y = b.h; }

const BLOB = () => tex(128, 128, (g, w, h) => { const r = g.createRadialGradient(w / 2, h / 2, 6, w / 2, h / 2, w / 2); r.addColorStop(0, "rgba(0,0,0,.7)"); r.addColorStop(0.65, "rgba(0,0,0,.42)"); r.addColorStop(1, "rgba(0,0,0,0)"); g.fillStyle = r; g.fillRect(0, 0, w, h); });
let blobTex, stripeTex, underTex;
/** 차 밑 그늘: 차체 아래는 진하고 가장자리로 풀린다. 바퀴 넷이 닿는 곳은 더 진하다. 여러 대를 한 덩어리로 */
const UNDER = () => tex(256, 128, (g, w, h) => { g.filter = "blur(9px)"; g.fillStyle = "rgba(0,0,0,.86)"; g.fillRect(22, 22, w - 44, h - 44); g.filter = "blur(4px)"; g.fillStyle = "rgba(0,0,0,.8)"; for (const x of [0.225, 0.755]) for (const y of [0.215, 0.785]) { g.beginPath(); g.ellipse(x * w, y * h, 17, 8, 0, 0, 7); g.fill(); } g.filter = "none"; });
function under3(S, list) { const p = [], t = []; for (const b of list) { const c = S.corners(S.obb(b.c, b.h, b.hx + 0.28, b.hy + 0.24)), u = [Math.cos(b.h), Math.sin(b.h)], uv = c.map(q => { const x = q[0] - b.c[0], y = q[1] - b.c[1]; return [x * u[0] + y * u[1] > 0 ? 1 : 0, y * u[0] - x * u[1] > 0 ? 1 : 0]; }); const ccw = (c[1][0] - c[0][0]) * (c[2][1] - c[0][1]) - (c[1][1] - c[0][1]) * (c[2][0] - c[0][0]) > 0; for (const k of ccw ? [0, 1, 2, 0, 2, 3] : [0, 2, 1, 0, 3, 2]) { p.push(c[k][0], 0.0032, -c[k][1]); t.push(...uv[k]); } }
  const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(p, 3)); g.setAttribute("uv", new THREE.Float32BufferAttribute(t, 2)); const m = new THREE.Mesh(g, new THREE.MeshBasicMaterial({ map: underTex, transparent: true, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -2 })); m.renderOrder = 1; return m; }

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
/** 벽 · 기둥 옆면: 무늬 한 장 = 가로 5.42 m · 높이 2.75 m(아래 페인트 띠의 높이가 어디나 같다) */
function wallUV(m, off = 0) { const { width: w, height: h, depth: d } = m.geometry.parameters, uv = m.geometry.attributes.uv, D = [d, d, w, w, w, w]; for (let i = 0; i < uv.count; i++) { const f = i >> 2, cap = f === 2 || f === 3; uv.setXY(i, uv.getX(i) * D[f] / 5.42 + off + f * 0.21, cap ? 0.7 + uv.getY(i) * 0.05 : uv.getY(i) * h / 2.75); } return m; }
const FONT = "'Asta Sans', 'Noto Sans KR', sans-serif", plates = {};
/** 기둥 번호판 A1 ~ (늘 같은 자리에 같은 번호) */
function plate(n) { n %= 24; return plates[n] = plates[n] || tex(256, 200, (g, w, h) => { g.fillStyle = ["#2f6f9f", "#3c8a63", "#b4682c"][n % 3]; g.fillRect(0, 0, w, h); g.fillStyle = "#eef0ec"; g.textAlign = "center"; g.textBaseline = "middle"; g.font = `700 104px ${FONT}`; g.fillText("ABC"[n % 3] + (n + 1), w / 2, h * 0.46); g.font = `600 36px ${FONT}`; g.fillText("B2", w / 2, h * 0.84); g.globalAlpha = 0.12; const r = rnd(n + 3); for (let i = 0; i < 60; i++) { g.fillStyle = r() > 0.5 ? "#000" : "#fff"; g.fillRect(r() * w, r() * h, r() * 26, 1 + r() * 2); } }); }
let hyd = null; function hydrant() { return hyd = hyd || tex(256, 400, (g, w, h) => { g.fillStyle = "#a92a20"; g.fillRect(0, 0, w, h); g.strokeStyle = "rgba(0,0,0,.45)"; g.lineWidth = 3; g.strokeRect(9, 9, w - 18, h - 18); g.fillStyle = "#f3efe8"; g.textAlign = "center"; g.font = `700 56px ${FONT}`; g.fillText("소화전", w / 2, 110); g.fillStyle = "#c9ccca"; g.fillRect(w - 44, h * 0.5, 14, 52); }); }
const LIT_OY = (scene, y) => { scene.userData.oy = ((y % 6) + 6) % 6; };
/** 벽 · 기둥이 바닥에 닿는 곳의 옅은 그늘: 안쪽 진함 → 바깥 0 */
function contact(S, list, w, a) { const p = [], c = []; for (const b of list) { const i = S.corners(b), o = S.corners(S.obb(b.c, b.h, b.hx + w, b.hy + w)); for (let k = 0; k < 4; k++) { const n = (k + 1) % 4; for (const [q, al] of [[i[k], a], [o[k], 0], [o[n], 0], [i[k], a], [o[n], 0], [i[n], a]]) { p.push(q[0], 0.0025, -q[1]); c.push(0, 0, 0, al); } } }
  const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(p, 3)); g.setAttribute("color", new THREE.Float32BufferAttribute(c, 4)); return new THREE.Mesh(g, new THREE.MeshBasicMaterial({ vertexColors: true, transparent: true, depthWrite: false, side: THREE.DoubleSide, polygonOffset: true, polygonOffsetFactor: -1 })); }
/** 바닥에 비치는 모습: 바닥 아래로 뒤집은 카메라로 한 번 더 그려(작게) 바닥 재질에 섞는다. 비스듬히 볼수록 많이 비친다 */
/** 지하의 형광등 빛: 등 자리(x 5 m · y 6 m 간격, 길이 2.6 m)에서 벽 · 기둥 · 차 · 천장에 닿는 밝기를 그 자리에서 셈한다. 가까운 등 넷만 본다. 재질마다 lit() 으로 붙이고, 밖과 위에서 본 그림은 k = 0, 바닥에 비친 모습은 k = 2(어림값) */
const LIT = { k: { value: 0 }, oy: { value: 0 }, grime: { value: null } };
function lit(mat, floor) { const old = mat.onBeforeCompile, key = mat.customProgramCacheKey ? mat.customProgramCacheKey() : ""; mat.onBeforeCompile = (q, rr) => { old.call(mat, q, rr); q.uniforms.uLk = LIT.k; q.uniforms.uLy = LIT.oy; q.uniforms.uGr = LIT.grime;
    q.vertexShader = "varying vec3 vLp;\n" + q.vertexShader.replace("#include <project_vertex>", `#include <project_vertex>
      { vec4 lp = vec4(transformed, 1.0);
      #ifdef USE_INSTANCING
        lp = instanceMatrix * lp;
      #endif
      vLp = (modelMatrix * lp).xyz; }`);
    q.fragmentShader = `uniform float uLk; uniform float uLy; uniform sampler2D uGr; varying vec3 vLp;
      vec3 ssokLit(vec3 p, vec3 n) { float gx = floor(p.x / 5.0) * 5.0, gy = floor((-p.z - uLy) / 6.0) * 6.0 + uLy, e = 0.0, up = 0.0;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) { vec2 c = vec2(gx + float(i) * 5.0, gy + float(j) * 6.0); vec3 l = vec3(c.x, 2.6, -clamp(-p.z, c.y - 1.3, c.y + 1.3)) - p; float d2 = dot(l, l), h2 = l.x * l.x + l.z * l.z, w = max(0.0, 1.0 - h2 / 24.0); vec3 u = l / sqrt(d2 + 1e-4); e += w * w * max(dot(n, u), 0.0) * max(u.y, 0.06) / (d2 + 0.35); up += w * exp(-h2 * 0.9); }
        if (n.y < -0.5) return vec3(0.62 + 0.95 * up);
        float side = 1.0 - smoothstep(0.35, 0.8, abs(n.y)), ao = mix(1.0, mix(0.82, 1.0, smoothstep(0.0, 0.4, p.y)) * mix(0.66, 1.0, smoothstep(0.0, 0.34, 2.75 - p.y)), side);
        return (0.60 + 5.6 * e) * ao * mix(vec3(0.965, 1.0, 0.97), vec3(1.0, 0.995, 0.975), smoothstep(0.0, 1.8, p.y)); }
      ` + q.fragmentShader.replace("#include <opaque_fragment>", "if (uLk > 0.5) { vec3 wn = inverseTransformDirection(normalize(vNormal) * (gl_FrontFacing ? 1.0 : -1.0), viewMatrix); outgoingLight *= uLk > 1.5 ? vec3(wn.y < -0.5 ? 0.7 : 0.9) : ssokLit(vLp, wn); }\n#include <opaque_fragment>");
    if (floor) q.fragmentShader = q.fragmentShader.replace("#include <map_fragment>", `#include <map_fragment>
      { float a = texture2D(uGr, vLp.xz / 17.0).r * 2.0, b = texture2D(uGr, vLp.zx / 41.0 + 0.37).r * 2.0; diffuseColor.rgb *= mix(1.0, pow(a, ${floor.toFixed(2)}) * mix(1.0, b, 0.6), 0.9); }`);   // 타이어 자국 · 얼룩 · 균열
  }; mat.customProgramCacheKey = () => key + "lit" + (floor || 0); return mat; }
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
    const cap = new THREE.Mesh(new THREE.CircleGeometry(Rr, 64), new THREE.MeshBasicMaterial({ color: new THREE.Color(0x8eb0e2).multiply(dome.material.color), side: THREE.DoubleSide, fog: false, toneMapped: false })); cap.rotation.x = Math.PI / 2; cap.position.set(cx, hh - 0.4, -cy); scene.add(cap); scene.userData.cap = cap.material; }   // 하늘 뚜껑: 띠 맨 위와 같은 색(휴대폰처럼 높은 화면에서 띠 끝이 보였다)
  scene.environment = envTex; scene.environmentIntensity = under ? 0.75 : night ? 0.35 : rain ? 0.55 : 0.8;
  // 바닥: 지하 = 초록 에폭시(조명과 차가 비친다) · 밖 = 아스팔트(비 오면 젖어서 비친다)
  const fx = under ? ex : 92, fy = under ? ey : 92, ts = under ? 4 : 1.5, floorM = new THREE.MeshStandardMaterial({ map: tiled(under ? "epoxy" : "asphalt", fx * 2 / ts, fy * 2 / ts), color: under ? 0xaebbb0 : night ? 0x6e7280 : rain ? 0x5e636a : 0x8f9196, roughness: under ? 0.5 : rain ? 0.4 : 0.95, metalness: 0, envMapIntensity: under ? 0.35 : 0.3 });
  if (under) shiny(floorM, 0.03, 0.62, 0.010); else { floorM.normalMap = tiled("n_asphalt", fx / 2, fy / 2); floorM.normalScale.set(0.9, 0.9); if (rain) shiny(floorM, 0.10, 0.70, 0.012); } lit(floorM, under ? 1.1 : 1.6);
  const floor = new THREE.Mesh(new THREE.PlaneGeometry(fx * 2, fy * 2), floorM); floor.rotation.x = -Math.PI / 2; floor.position.set(cx, 0, -cy); floor.receiveShadow = true; scene.add(floor);
  // 주차선(옆 칸) · 목표 칸(더 밝게) · 목표 표식 · 완료 색
  const lines = new Flat(), goal = new Flat(), mark = new Flat(), done = new Flat();
  const slotLines = (F, b, w, y, longOnly) => { const cs = S.corners(b); for (let i = 0; i < 4; i++) { if (longOnly && i % 2 === 0) continue; F.band(cs[i], cs[(i + 1) % 4], w, y); } };
  sc.marks.forEach(m => slotLines(lines, m, 0.12, 0.004, sc.kind === "angled")); slotLines(goal, sc.slot, 0.13, 0.006);
  // 들어갈 칸 = 바닥에 옅은 파란색(안내의 "파란 칸". 어라운드뷰와 같은 뜻 · 같은 색). 다 들어가면 초록
  { const cs = S.corners(sc.slot); mark.quad(cs[0], cs[1], cs[2], cs[3], 0.005); done.quad(cs[0], cs[1], cs[2], cs[3], 0.005); }
  scene.add(lines.mesh(lit(new THREE.MeshStandardMaterial({ color: night ? 0x9a9a96 : 0xd9d9d2, roughness: 0.75 }), 1.4)));
  scene.add(goal.mesh(new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.6, emissive: 0xffffff, emissiveIntensity: night ? 0.25 : 0.08 })));
  const markMesh = mark.mesh(new THREE.MeshBasicMaterial({ color: 0x2f7bff, transparent: true, opacity: 0.5, depthWrite: false, toneMapped: false })); scene.add(markMesh);
  const doneMesh = done.mesh(new THREE.MeshBasicMaterial({ color: 0x3ad17c, transparent: true, opacity: 0.3, depthWrite: false })); doneMesh.visible = false; scene.add(doneMesh);
  // 장애물: 차 · 기둥 · 벽 · 연석
  const conc = o => lit(new THREE.MeshStandardMaterial(Object.assign({ map: TX.t_wall2, normalMap: TX.n_wall2, normalScale: new THREE.Vector2(1.3, 1.3), color: under ? 0xffffff : 0xf4f4f0, roughness: 0.86, emissive: 0xffffff, emissiveMap: TX.t_wall2, emissiveIntensity: under ? 0.10 : night ? 0.02 : 0.12 }, o)));
  const pillarM = conc(), wallM = conc(), stripeM = lit(new THREE.MeshStandardMaterial({ map: stripeTex, roughness: 0.62 })), curbM = lit(new THREE.MeshStandardMaterial({ map: TX.t_ceil2, color: 0xc4c5c6, roughness: 0.95 })), capM = new THREE.MeshStandardMaterial({ map: TX.t_ceil2, color: 0xdadbd8, roughness: 0.9 });
  const parked = [], posts = []; carNo = 0;   // 서 있는 차(차 밑 그늘)
  let k = 0; const hide = [], cut = [], tall = (m, z, h) => { cut.push({ m, z, h }); return m; }, roof = under ? new THREE.Group() : null; if (roof) scene.add(roof);   // cut = 위에서 볼 때 낮게 자르는 것(h = 자른 높이, 0 이면 숨김)
  const hideTop = m => { hide.push(m); return m; };
  // 기둥: 콘크리트 + 모서리 보호대 + 구역 번호판
  let pn = 0; const pillar = (b, z) => { scene.add(tall(wallUV(boxAt(b, 0, z, pillarM), pn * 0.37), z, 1.1)); for (const sx of [-1, 1]) for (const sy of [-1, 1]) { const c = Math.cos(b.h), q = Math.sin(b.h), lx = sx * (b.hx - 0.055), ly = sy * (b.hy - 0.055); scene.add(boxAt(S.obb([b.c[0] + lx * c - ly * q, b.c[1] + lx * q + ly * c], b.h, 0.075, 0.075), 0.04, 1.02, stripeM)); }
    if (under && z > 2) { const m = lit(new THREE.MeshStandardMaterial({ map: plate(pn), roughness: 0.55 })), p = boxAt(S.obb(b.c, b.h, b.hx + 0.012, b.hy + 0.012), 1.5, 2.05, m), top = capM; p.material = [m, m, top, top, m, m]; roof.add(p); } pn++; };
  // 지하 벽에 붙는 것: 소화전 · 배관 · 전선관. 부딪히는 상자 밖으로 7 cm 넘게 나오지 않는다. 위에서 볼 때는 숨긴다(roof)
  const red = under && lit(new THREE.MeshStandardMaterial({ color: 0xa8281f, roughness: 0.42, metalness: 0.15 })), steel = under && lit(new THREE.MeshStandardMaterial({ color: 0x9aa0a2, roughness: 0.42, metalness: 0.55 })), white = under && lit(new THREE.MeshStandardMaterial({ color: 0xd9dbd6, roughness: 0.6 }));
  function dress(b, every = 11) { const long = b.hx > b.hy, L = long ? b.hx : b.hy, T = long ? b.hy : b.hx, c = Math.cos(b.h), q = Math.sin(b.h), at = (u, v) => { const x = long ? u : v, y = long ? v : u; return [b.c[0] + x * c - y * q, b.c[1] + x * q + y * c]; }, box = (u, v, hu, hv, z0, z1, m) => { const p = boxAt(S.obb(at(u, v), b.h, long ? hu : hv, long ? hv : hu), z0, z1, m); p.castShadow = false; roof.add(p); return p; };
    const mid = at(0, 1), side = (mid[0] - b.c[0]) * (cx - b.c[0]) + (mid[1] - b.c[1]) * (cy - b.c[1]) > 0 ? 1 : -1; if (L < 1.5) return;
    box(0, side * (T + 0.03), L, 0.022, 2.28, 2.325, steel); box(0, side * (T + 0.03), L, 0.016, 2.18, 2.21, white);   // 전선관
    for (let u = -L + 2.6; u < L - 1; u += every) { box(u, side * (T + 0.035), 0.36, 0.035, 0.62, 1.72, red); const f = box(u, side * (T + 0.0375), 0.32, 0.035, 0.66, 1.68, lit(new THREE.MeshStandardMaterial({ map: hydrant(), roughness: 0.4, metalness: 0.1 }))); f.material = f.material; box(u, side * (T + 0.04), 0.05, 0.04, 1.86, 1.95, new THREE.MeshBasicMaterial({ color: new THREE.Color(2.2, 0.16, 0.1) })); box(u + 0.62, side * (T + 0.03), 0.03, 0.03, 0.05, 2.7, red); } }
  for (const o of sc.obs) {
    if (o.car) { const car = mock((o.model || "AVANTE").toLowerCase(), true); placeCar(car, o.b); scene.add(car);
      parked.push(o.b); }
    else if (o.label === "기둥") { pillar(o.b, 2.75); }
    else if (o.label === "연석") scene.add(boxAt(o.b, 0, 0.15, curbM));
    else { const z = under ? 2.75 : 1.1; scene.add(tall(wallUV(boxAt(o.b, 0, z, wallM)), z, 0.62)); if (!under) scene.add(hideTop(worldUV(boxAt(S.obb(o.b.c, o.b.h, o.b.hx + 0.03, o.b.hy + 0.03), z, z + 0.07, capM), 2))); else dress(o.b); }
  }
  scene.add(contact(S, sc.obs.filter(o => !o.car && o.label !== "연석").map(o => o.b), 0.55, 0.42));
  // 빛: 위에서 내려오는 주 조명 하나(그림자) + 주변광. 지하는 천장·형광등·보·배관
  const sun = new THREE.DirectionalLight(under ? 0xfffaf0 : night ? 0x9fb4ff : rain ? 0xffffff : 0xfff1dc, under ? 1.25 : night ? 0.9 : rain ? 0.9 : 3.3);
  sun.position.set(cx + (under ? 2 : 9), under ? 12 : 16, -cy + (under ? 3 : 7)); sun.target.position.set(cx, 0, -cy); sun.castShadow = true;
  const sr = Math.max(B.hx, B.hy) + 8; Object.assign(sun.shadow.camera, { left: -sr, right: sr, top: sr, bottom: -sr, near: 1, far: 40 }); sun.shadow.mapSize.set(2048, 2048); sun.shadow.bias = -0.0006; sun.shadow.normalBias = 0.03; sun.shadow.radius = under ? 7 : 3;
  scene.add(sun, sun.target, new THREE.HemisphereLight(under ? 0xf2f5f7 : night ? 0x6a7da8 : 0xdfe9f5, under ? 0x5b675f : 0x4a4a4a, under ? 1.15 : night ? 1.6 : 0.7));
  if (under) {
    const ceilM = lit(new THREE.MeshStandardMaterial({ map: tiled("t_ceil2", ex / 1.5, ey / 1.5), normalMap: tiled("n_ceil2", ex / 1.5, ey / 1.5), color: 0xd4d6d2, roughness: 1, emissive: 0x3a3d3b })), ceil = new THREE.Mesh(new THREE.PlaneGeometry(ex * 2, ey * 2), ceilM); ceil.rotation.x = Math.PI / 2; ceil.position.set(cx, 2.75, -cy); roof.add(ceil);
    const G = { tube: [], lamp: [], beam: [], duct: [], tray: [], red: [], drop: [] }, box = (k, x, y, z, lx, ly, lz) => { const g = new THREE.BoxGeometry(lx, lz, ly); g.translate(x, z, -y); if (k === "beam" || k === "duct") { const uv = g.attributes.uv, D = [[ly, lz], [ly, lz], [lx, ly], [lx, ly], [lx, lz], [lx, lz]]; for (let i = 0; i < uv.count; i++) { const q = D[i >> 2]; uv.setXY(i, uv.getX(i) * q[0] / 2, uv.getY(i) * q[1] / 2); } } G[k].push(g); }, rod = (k, x, y, z, r, len, ax) => { const g = new THREE.CylinderGeometry(r, r, len, 8); if (ax === "x") g.rotateZ(Math.PI / 2); else if (ax === "y") g.rotateX(Math.PI / 2); g.translate(x, z, -y); G[k].push(g); };
    const x0 = Math.floor((cx - B.hx - 10) / 5) * 5, x1 = cx + B.hx + 10, y0 = Math.floor(cy - B.hy - 8), y1 = cy + B.hy + 8;
    for (let x = x0; x <= x1; x += 5) for (let y = y0; y <= y1; y += 6) { box("lamp", x, y + 3, 2.69, 0.34, 2.72, 0.07); for (const d of [-0.075, 0.075]) rod("tube", x + d, y + 3, 2.64, 0.02, 2.56, "y"); }   // 등갓 + 형광등 두 줄
    for (let y = y0; y <= y1; y += 6) box("beam", cx, y, 2.6, ex * 2, 0.4, 0.32);
    const dy = cy + 2.1; box("duct", cx, dy, 2.52, ex * 2, 0.62, 0.3); for (let x = x0; x <= x1; x += 2.4) { box("lamp", x, dy, 2.52, 0.035, 0.67, 0.35); if (((x - x0) / 2.4 | 0) % 2) box("tray", x + 1.2, dy, 2.362, 0.44, 0.3, 0.02); }   // 환기 덕트: 이음테 · 바람 나오는 곳
    for (const d of [-0.16, 0.16]) box("tray", cx, cy - 0.9 + d, 2.56, ex * 2, 0.02, 0.09); for (let x = x0; x <= x1; x += 0.6) box("tray", x, cy - 0.9, 2.53, 0.03, 0.32, 0.015); for (const [d, r] of [[-0.09, 0.022], [-0.03, 0.028], [0.05, 0.02], [0.1, 0.024]]) rod("drop", cx, cy - 0.9 + d, 2.56, r, ex * 2, "x");   // 전선 받침 · 전선
    rod("red", cx, cy + 1.3, 2.42, 0.057, ex * 2, "x"); for (let x = x0 + 1.4; x <= x1; x += 3) { rod("red", x, cy, 2.5, 0.02, (y1 - y0), "y"); for (let y = y0 + 1.5; y <= y1; y += 3) { rod("red", x, y, 2.45, 0.012, 0.1, "z"); rod("lamp", x, y, 2.4, 0.03, 0.012, "z"); } }   // 소화 배관 · 스프링클러
    const tubeM = new THREE.MeshBasicMaterial({ color: new THREE.Color(3.4, 3.35, 3.2), fog: false }), mats = { tube: tubeM, lamp: lit(new THREE.MeshStandardMaterial({ color: 0xe4e6e2, roughness: 0.5, emissive: 0x4a4a46 })), beam: lit(new THREE.MeshStandardMaterial({ map: TX.t_ceil2, normalMap: TX.n_ceil2, color: 0xdfe0dc, roughness: 1, emissive: 0x1c1f1e })), duct: lit(new THREE.MeshStandardMaterial({ color: 0xb4babb, roughness: 0.36, metalness: 0.7, envMapIntensity: 1.3 })), tray: lit(new THREE.MeshStandardMaterial({ color: 0x8a9092, roughness: 0.45, metalness: 0.6 })), red, drop: lit(new THREE.MeshStandardMaterial({ color: 0x26282b, roughness: 0.7 })) };
    for (const k in G) roof.add(new THREE.Mesh(mergeGeometries(G[k]), mats[k]));
    LIT_OY(scene, y0 + 3);
    // 연습 구역 바깥: 사방 벽 · 기둥 · 서 있는 차(보이기만 한다). 멀리가 검게 비지 않게
    const far = [], put = (x, y, h, hx, hy) => S.obb([x, y], h, hx, hy); for (const b of [put(cx, cy + ey, 0, ex, 0.15), put(cx, cy - ey, 0, ex, 0.15), put(cx - ex, cy, 0, 0.15, ey), put(cx + ex, cy, 0, 0.15, ey)]) { scene.add(wallUV(boxAt(b, 0, 2.75, wallM))); dress(b, 13); }
    const clear = (x, y, r) => Math.abs(x - cx) > B.hx + r || Math.abs(y - cy) > B.hy + r, free = (x, y, r) => clear(x, y, r) && !sc.obs.some(o => S.distPoint(o.b, [x, y]) < r);
    for (let x = cx - ex + 4; x < cx + ex; x += 7.8) for (let y = cy - ey + 5.6; y < cy + ey; y += 8) if (free(x, y, 1)) far.push(put(x, y, 0, 0.35, 0.35)); posts.push(...far); for (const b of far) pillar(b, 2.75); scene.add(contact(S, far, 0.5, 0.4));
    let n = 0; for (const y of [cy + ey - 3.2, cy - ey + 3.2]) for (let x = cx - ex + 6; x < cx + ex - 3; x += 2.6) { if ((n++ * 7) % 5 < 2 || !free(x, y, 3.2)) continue; const kd = ["avante", "tucson", "grandeur"][n % 3], L = [4.765, 4.64, 5.05][n % 3], c = mock(kd); const b = S.obb([x, y], y > cy ? -Math.PI / 2 : Math.PI / 2, L / 2, 0.93); placeCar(c, b); parked.push(b); scene.add(c); }
    for (const x of [cx + ex - 3.2, cx - ex + 3.2]) for (let y = cy - ey + 7.5; y < cy + ey - 7; y += 2.6) { if ((n++ * 3) % 5 < 2 || !free(x, y, 3.2)) continue; const c = mock(["avante", "tucson", "grandeur"][n % 3]); const b = S.obb([x, y], x > cx ? Math.PI : 0, [2.38, 2.32, 2.52][n % 3], 0.93); placeCar(c, b); parked.push(b); scene.add(c); }
  }
  // 지상 · 밤 · 비: 연습 구역 둘레에 주차선과 서 있는 차, 가로등. 밤에는 가로등이 켜진다(PM 2026-12-24 "휑하다")
  if (!under) {
    const put = (x, y, h, hx, hy) => S.obb([x, y], h, hx, hy), KD = ["avante", "tucson", "grandeur"], LN = [4.765, 4.64, 5.05], cars = [], lot = new Flat(), pl = [], lamps = []; let n = 0;
    const row = (x0, x1, y, up) => { for (let x = x0; x <= x1 + 0.01; x += 2.6) { lot.band([x - 1.3, y - 2.6], [x - 1.3, y + 2.6], 0.12, 0.004); if ((++n * 7) % 11 < 8) { const k = (n * 5 + (n >> 2)) % 3; cars.push([KD[k], put(x, y + ((n * 3) % 5 - 2) * 0.06, up ? Math.PI / 2 : -Math.PI / 2, LN[k] / 2, 0.93)]); } } lot.band([x0 - 1.3, y + (up ? 2.6 : -2.6)], [x1 + 1.3, y + (up ? 2.6 : -2.6)], 0.12, 0.004); };
    const col = (y0, y1, x, right) => { for (let y = y0; y <= y1 + 0.01; y += 2.6) { lot.band([x - 2.6, y - 1.3], [x + 2.6, y - 1.3], 0.12, 0.004); if ((++n * 5) % 9 < 6) { const k = (n * 4 + (n >> 1)) % 3; cars.push([KD[k], put(x, y, right ? Math.PI : 0, LN[k] / 2, 0.93)]); } } };
    const W0 = cx - B.hx, W1 = cx + B.hx, Y0 = cy - B.hy, Y1 = cy + B.hy;
    for (const d of [4.2, 15.5, 20.7]) { row(W0 - 14, W1 + 14, Y1 + d, d !== 20.7); row(W0 - 14, W1 + 14, Y0 - d, d === 20.7); }
    for (const d of [11, 16.2]) { col(Y0 + 1, Y1 - 1, W1 + d, d > 12); col(Y0 + 1, Y1 - 1, W0 - d, d < 12); }
    crowd(scene, cars, cx, cy); scene.add(lot.mesh(new THREE.MeshStandardMaterial({ color: night ? 0x9a9a96 : 0xd9d9d2, roughness: 0.75 }))); parked.push(...cars.map(c => c[1]));
    for (const x of [cx - B.hx - 6, cx, cx + B.hx + 6]) for (const y of [Y0 - 0.9, Y1 + 0.9]) lamps.push([x, y, y > cy ? -1 : 1]);
    const heads = []; for (const [x, y, d] of lamps) { for (const [g, dx, dy, z] of [[new THREE.CylinderGeometry(0.06, 0.09, 6, 10), 0, 0, 3], [new THREE.BoxGeometry(0.07, 0.07, 1.5), 0, d * 0.7, 5.96], [new THREE.CylinderGeometry(0.22, 0.24, 0.35, 12), 0, 0, 0.17]]) { g.translate(x + dx, z, -(y + dy)); pl.push(g); } const h = new THREE.BoxGeometry(0.3, 0.07, 0.7); h.translate(x, 5.9, -(y + d * 1.5)); heads.push(h); }
    const pole = new THREE.Mesh(mergeGeometries(pl), new THREE.MeshStandardMaterial({ color: 0x5b6068, roughness: 0.55, metalness: 0.4 })), head = new THREE.Mesh(mergeGeometries(heads), night ? new THREE.MeshBasicMaterial({ color: new THREE.Color(5, 4.4, 3.4), fog: false }) : new THREE.MeshStandardMaterial({ color: 0xd8dade, roughness: 0.4 })); pole.castShadow = true; scene.add(pole, head); hide.push(pole, head);
    if (night) for (const [x, y, d] of lamps) { const L = new THREE.SpotLight(0xffdcae, 260, 24, 1.12, 0.9, 1.6); L.position.set(x, 5.8, -(y + d * 1.5)); L.target.position.set(x, 0, -(y + d * 4)); scene.add(L, L.target); }
  }
  if (parked.length) scene.add(under3(S, parked));
  // 내 차(사이드미러에서만 보인다) · 돌발(사람·아이·카트)
  const own = makeCar((spec.key || "AVANTE").toLowerCase(), OWN); own.visible = false; scene.add(own);
  const hz = new THREE.Group(); hz.visible = false; scene.add(hz);
  return { sc, env, scene, floor, cut, hide, roof, mark: markMesh, extra: [...parked.filter(b => !sc.obs.some(o => o.b === b)).map(b => ({ b, car: true })), ...posts.map(b => ({ b, label: "기둥" }))], shiny: !!floorM.userData.shiny, own, hz, hzType: null, doneMesh, sun };
}

/** 내 차 색 맞추기: 차체 재질만 바꾼다(번호판 · 바퀴는 그대로) */
function dress(own) { const M = own.userData.M, m = paint(M, OWNS[self.SSOK_VIEW && self.SSOK_VIEW.PAINT.key] || OWN, M.height * 0.655); if (own.children[0].material !== m) own.children[0].material = m; }
/** 돌발(보행자 · 아이 · 카트 미는 사람): 동작 사진 10칸(5×2) = 걷기 6 · 서기 · 인사 · 놀람 2. 카메라 쪽을 보게 세우고 칸을 넘겨 움직인다.
 *  크기와 칸 고르기는 sim.js hazPic · hazFrame(앱 Hazard.frame 과 같다) */
function buildHazard(grp, h, S) { grp.clear(); const I = S.hazPic(h.type), k = I.k, t = TX["h_" + k], w = t.image.width / 5 / I.px, H = t.image.height / I.rows / I.px;
  const m = new THREE.Mesh(new THREE.PlaneGeometry(w, H).translate(0, H / 2 - I.pad / I.px, 0), new THREE.MeshStandardMaterial({ map: t, transparent: true, alphaTest: 0.3, roughness: 0.95, side: THREE.DoubleSide, emissive: 0xffffff, emissiveMap: t, emissiveIntensity: 0.22 })); m.castShadow = true; grp.add(m); grp.userData.card = m; t.repeat.set(0.2, 1 / I.rows);
  const s = new THREE.Mesh(new THREE.PlaneGeometry(I.sw * 1.3, Math.max(0.5, I.sw * 0.6)), new THREE.MeshBasicMaterial({ map: blobTex, transparent: true, depthWrite: false })); s.rotation.x = -Math.PI / 2; s.position.y = 0.012; grp.add(s); }

/** 장면 고르기: 최근 셋까지 들고 있는다(홈 미리보기 · 주차 순서 · 운전이 번갈아 그려도 다시 만들지 않게) */
function pick(S, spec, sc) { const env = API.env || sc.env || "underground"; if (!MODELS[spec.key.toLowerCase()]) return null; const n = Object.keys(MODELS).length; cur = held.find(c => c.sc === sc && c.env === env && c.key === spec.key);
  if (cur && cur.n < n && sc.obs.some(o => o.car && cur.miss.includes((o.model || "AVANTE").toLowerCase()) && MODELS[(o.model || "AVANTE").toLowerCase()])) { held = held.filter(c => c !== cur); cur = null; }   // 늦게 온 차 모형으로 다시 세운다
  if (!cur) { cur = build(S, spec, sc); cur.key = spec.key; cur.n = n; cur.miss = ["avante", "grandeur", "tucson"].filter(k => !MODELS[k]); held.push(cur); if (held.length > 3) { const old = held.shift(); for (const k in old.shadows) if (old.shadows[k].map) old.shadows[k].map.dispose(); old.scene.traverse(o => { if (o.isInstancedMesh) o.dispose(); if (o.geometry && !o.geometry.userData.keep) o.geometry.dispose(); }); } }
  LIT.k.value = cur.env === "underground" ? 1 : 0; LIT.oy.value = cur.scene.userData.oy || 0;
  if (cur !== shown) { shown = cur; reflect(cur); } return cur; }
let shown = null;
function putHazard(S, hz, C) { cur.hz.visible = !!hz && !!TX["h_" + S.hazPic(hz.type).k]; if (!cur.hz.visible) return; if (cur.hzType !== hz.type) { buildHazard(cur.hz, hz, S); cur.hzType = hz.type; } cur.hz.position.set(hz.pos[0], 0, -hz.pos[1]); const rx = Math.sin(C.yaw), ry = -Math.cos(C.yaw), v = hz.vel || [rx, ry], away = Math.atan2(C.pos[1] - hz.pos[1], C.pos[0] - hz.pos[0]);
  cur.hz.rotation.y = away + Math.PI / 2; const fr = S.hazFrame(hz), c = cur.hz.userData.card, t = c.material.map, front = hz.type !== "cart" && fr > 5 && fr < 10, rows = S.hazPic(hz.type).rows; c.scale.x = !front && v[0] * rx + v[1] * ry < 0 ? -1 : 1; t.offset.set((fr % 5) / 5, 1 - (Math.floor(fr / 5) + 1) / rows); }
/** 그림자: 큰 화면 · 미러("c")와 위에서 본 그림("t")이 따로 갖는다. 위에서 볼 때는 벽을 낮게 자르고 천장을 걷어서 그림자가 다른데, 한 장을 같이 쓰면 그리는 순서에 따라 깜빡였다(PM 2026-12-27). 차나 사람이 움직였을 때만 새로 그린다 */
function shade(kind, snap, yaw) { const c = cur, m = c.shadows = c.shadows || {}, q = m[kind] = m[kind] || { map: null, key: "" }, b = snap.body, z = snap.hazard, key = [b.c[0].toFixed(3), b.c[1].toFixed(3), b.h.toFixed(4), c.own.visible, z ? [z.pos[0].toFixed(2), z.pos[1].toFixed(2), z.hitT, yaw.toFixed(2)] : 0].join();
  c.sun.shadow.map = q.map; R.shadowMap.needsUpdate = !q.map || q.key !== key; q.key = key; return q; }
/** 그릴 차례인지: 화면마다 정한 간격(ms)을 지키고, 그림이 그대로면 쉰다. key = 그림을 정하는 값들, tail = 바뀐 뒤에도 더 그리는 시간(부드럽게 멎는 움직임) */
const GATE = {}; API.gate = function (name, every, key, tail = 0) { const n = performance.now(), q = GATE[name] = GATE[name] || { at: -1e9, ch: 0, key: null }; if (q.key !== key) { q.ch = n; q.pend = true; q.key = key; } if (n - q.at < every - 3 || !q.pend && n - q.ch > tail && n - q.at < 1000) return false; q.at = n; q.pend = false; return true; };
/** 위에서 비스듬히 본 주차장(홈 미리보기 · 어라운드뷰 · 주차 순서 · 결과). C = { T:[x,y] 바라보는 곳, D 거리, E 각도, f, cx, cy } = view.js drawParkView 의 투영과 같은 값.
 *  ink = 바닥에 붙일 표시(들어갈 칸 · 노란 선)를 화면 좌표로 그린 캔버스: 바닥 바로 위 판에 입혀 차가 자연스럽게 가린다. 천장은 걷고 벽 · 기둥은 낮게 자른다 */
/** 연습 칸 밖에 세워 둔 차 · 기둥(어라운드뷰에서 시선을 막는 것) */
API.extra = sc => { const c = held.find(q => q.sc === sc); return c ? c.extra : []; };
const oc = new THREE.PerspectiveCamera(), INK = { m: null, t: null };
API.overview = function (g, W, H, C, ink, S, spec, snap, sc) {
  if (!API.ready || R.getContext().isContextLost()) return false;
  try {
    if (!pick(S, spec, sc)) return false; const c = cur, fog = c.scene.fog, fn = fog.near, ff = fog.far;
    if (!INK.m) { INK.m = new THREE.Mesh(new THREE.PlaneGeometry(400, 400), new THREE.ShaderMaterial({ uniforms: { t: { value: null }, q: { value: new THREE.Vector2() } }, vertexShader: "void main(){ gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }", fragmentShader: "uniform sampler2D t; uniform vec2 q; void main(){ gl_FragColor = texture2D(t, gl_FragCoord.xy / q); }", transparent: true, depthWrite: false, premultipliedAlpha: true })); INK.m.rotation.x = -Math.PI / 2; INK.m.renderOrder = 9; }
    if (ink) { if (!INK.t || INK.t.image !== ink || INK.w !== W || INK.h !== H) { if (INK.t) INK.t.dispose(); INK.t = new THREE.CanvasTexture(ink); INK.t.premultiplyAlpha = true; INK.t.generateMipmaps = false; INK.t.minFilter = THREE.LinearFilter; INK.w = W; INK.h = H; }
    INK.t.needsUpdate = true; INK.m.material.uniforms.t.value = INK.t; INK.m.material.uniforms.q.value.set(W, H); INK.m.position.set(C.T[0], 0.014, -C.T[1]); c.scene.add(INK.m); }
    c.own.visible = !C.noOwn; dress(c.own); placeCar(c.own, snap.body); c.doneMesh.visible = false; c.mark.visible = false; for (const m of c.hide) m.visible = false; if (c.roof) c.roof.visible = false; fog.near = 500; fog.far = 900;
    for (const q of c.cut) { q.m.visible = q.h > 0; if (q.h > 0) { q.m.scale.y = q.h / q.z; q.m.position.y = q.h / 2; } }
    const back = C.D * Math.cos(C.E), eye = [C.T[0] - back * Math.cos(C.h), C.T[1] - back * Math.sin(C.h)]; putHazard(S, snap.hazard, { pos: eye, yaw: C.h });   // h = 화면 위쪽이 되는 방향
    const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false);
    const n = 6, k = n / C.f; oc.position.set(eye[0], C.D * Math.sin(C.E), -eye[1]); oc.up.set(0, 1, 0); oc.lookAt(C.T[0], 0, -C.T[1]); oc.near = n; oc.far = 160;
    oc.projectionMatrix.makePerspective(-C.cx * k, (W - C.cx) * k, C.cy * k, -(H - C.cy) * k, n, 160); oc.projectionMatrixInverse.copy(oc.projectionMatrix).invert();
    const sh = shade("t", snap, C.h), lk = LIT.k.value, rk = REFL.k.value, fc = c.floor.material.color, f0 = fc.getHex(); REFL.k.value = LIT.k.value = 0; const ou = c.own.children[0].material.userData.u.value, o0 = ou.clone(); ou.multiplyScalar(c.env === "underground" ? 1.35 : 1);   // 위에서 봐도 내 차는 희게
    if (c.env === "rain") fc.setHex(0xb4bcc6); else if (c.env === "underground") fc.setHex(0xb9beb9);   // 비침을 끈 만큼 바닥 색을 맞춘다
     R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(c.scene, oc); sh.map = c.sun.shadow.map; REFL.k.value = rk; LIT.k.value = lk; ou.copy(o0); fc.setHex(f0);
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
    if (!pick(S, spec, sc)) return false;
    const own = opts && (opts.ownSide || opts.ownBody); cur.own.visible = !!own; if (own) dress(cur.own); if (own) placeCar(cur.own, snap.body);
    // 내 차 바퀴: 간 거리만큼 굴린다(사이드미러에서 뒷바퀴가 도는 것이 보인다)
    { const ps = snap.pose, lp = cur.lastPose; if (lp && (lp.x !== ps.x || lp.y !== ps.y)) cur.travel = (cur.travel || 0) + (ps.x - lp.x) * Math.cos(ps.h) + (ps.y - lp.y) * Math.sin(ps.h); cur.lastPose = { x: ps.x, y: ps.y };
      const L = snap.body.hx * 2;
      for (const w of cur.own.userData.wheels) { w.spin.rotation.z = -(cur.travel || 0) / (w.r * L); } }
    cur.doneMesh.visible = snap.phase === "PARKED"; cur.mark.visible = !cur.doneMesh.visible;
    putHazard(S, snap.hazard, C);
    const cv = R.domElement; if (cv.width < W || cv.height < H) R.setSize(Math.max(cv.width, W), Math.max(cv.height, H), false);
    cam.near = 0.08; cam.fov = 2 * Math.atan(Math.tan(C.hfov / 2) * H / W) * 180 / Math.PI; cam.aspect = W / H; cam.updateProjectionMatrix();
    cam.position.set(C.pos[0], C.h, -C.pos[1]); const cp = Math.cos(C.pitch);
    cam.up.set(0, 1, 0); cam.lookAt(C.pos[0] + Math.cos(C.yaw) * cp, C.h - Math.sin(C.pitch), -(C.pos[1] + Math.sin(C.yaw) * cp));
    const sh = shade("c", snap, C.yaw);
    REFL.k.value = API.noShine ? 0 : 1; if (cur.shiny && !API.noShine) {   // noShine = 느린 기기에서 바닥 비침 끄기
      const rw = Math.max(64, W >> 1), rh = Math.max(64, H >> 1), q = REFL.cam; if (!REFL.rt || REFL.rt.width !== rw || REFL.rt.height !== rh) { const key = rw + "x" + rh; REFL.pool = REFL.pool || {}; REFL.rt = REFL.pool[key] = REFL.pool[key] || new THREE.WebGLRenderTarget(rw, rh, { type: THREE.HalfFloatType, generateMipmaps: true, minFilter: THREE.LinearMipmapLinearFilter }); }
      const dx = Math.cos(C.yaw) * cp, dz = -Math.sin(C.yaw) * cp; q.fov = cam.fov; q.aspect = cam.aspect; q.near = 0.08; q.far = cam.far; q.updateProjectionMatrix(); q.position.set(C.pos[0], -C.h, -C.pos[1]); q.up.set(0, -1, 0); q.lookAt(C.pos[0] + dx, -C.h + Math.sin(C.pitch), -C.pos[1] + dz); q.updateMatrixWorld();
      REFL.m.value.set(0.5, 0, 0, 0.5, 0, 0.5, 0, 0.5, 0, 0, 0.5, 0.5, 0, 0, 0, 1).multiply(q.projectionMatrix).multiply(q.matrixWorldInverse); cur.floor.visible = false; R.setScissorTest(false); R.setRenderTarget(REFL.rt); const lk = LIT.k.value; LIT.k.value = lk * 2; R.render(cur.scene, q); LIT.k.value = lk; R.setRenderTarget(null); cur.floor.visible = true; REFL.t.value = REFL.rt.texture; }
    R.setViewport(0, 0, W, H); R.setScissor(0, 0, W, H); R.setScissorTest(true); R.render(cur.scene, cam); sh.map = cur.sun.shadow.map;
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
    R = new THREE.WebGLRenderer({ canvas: cv, antialias: true, alpha: false, powerPreference: "default" });
    R.setPixelRatio(1); R.setSize(1280, 800, false); R.toneMapping = THREE.ACESFilmicToneMapping; R.toneMappingExposure = 1.05; R.outputColorSpace = THREE.SRGBColorSpace;
    R.shadowMap.enabled = true; R.shadowMap.type = THREE.PCFSoftShadowMap; R.shadowMap.autoUpdate = false;
    cv.addEventListener("webglcontextlost", e => { e.preventDefault(); }); cv.addEventListener("webglcontextrestored", () => { cur = null; });
    pm = new THREE.PMREMGenerator(R);
    const base = new URL("./3d/", import.meta.url).href;
    // 처음에는 고른 차 하나만 받아 바로 그리고, 나머지 두 대와 돌발 그림은 그 뒤에 받는다(웹 첫 화면이 빨리 뜨게). 앱은 파일이 안에 있으니 한꺼번에(live.html 의 SSOK_ALL)
    const glb = n => new GLTFLoader().loadAsync(base + n + ".glb"), CAR = { avante: [[1.4825, -1.2675], 0.335], grandeur: [[1.595, -1.3], 0.352, 0.04], tucson: [[1.44, -1.315], 0.355] };
    const near = async k => { MODELS[k] = prep(await glb(k + "-27b"), ...CAR[k]); }, pics = ks => Promise.all(ks.map(async k => { const t = await new THREE.TextureLoader().loadAsync(base + (k === "sky" || k[1] === "_" ? k : "t_" + k) + ".webp"); t.colorSpace = k[0] === "n" || k === "t_grime" ? THREE.NoColorSpace : THREE.SRGBColorSpace; t.anisotropy = 8; t.wrapS = THREE.RepeatWrapping; if (k[0] === "h") { t.wrapS = THREE.ClampToEdgeWrapping; t.repeat.set(0.2, 0.5); } else if (k !== "sky") t.wrapT = THREE.RepeatWrapping; TX[k] = t; }));
    const later = async () => { await pics(["h_person4", "h_child4", "h_cart"]); for (const k of ["grandeur", "tucson"]) await near(k); };
    const [hdr] = await Promise.all([new RGBELoader().loadAsync(base + "parking_garage_1k.hdr"), near("avante"), ...Object.keys(CAR).map(async k => { FAR[k] = small(await glb(k + "-27s"), CAR[k][2]); }), pics(["epoxy", "asphalt", "t_wall2", "n_wall2", "t_ceil2", "n_ceil2", "t_grime", "n_asphalt", "sky"]), self.SSOK_ALL && later()]);
    envTex = pm.fromEquirectangular(hdr).texture; hdr.dispose(); LIT.grime.value = TX.t_grime;
    await Promise.race([document.fonts.load("700 56px 'Asta Sans'", "소화전 AB12").catch(() => 0), new Promise(r => setTimeout(r, 1500))]);   // 번호판 · 소화전 글자
    blobTex = BLOB(); underTex = UNDER(); stripeTex = tex(256, 256, (c, w, h) => { c.fillStyle = "#f2c21a"; c.fillRect(0, 0, w, h); c.fillStyle = "#151515"; for (let i = -4; i < 8; i++) { c.beginPath(); c.moveTo(i * 64, 0); c.lineTo(i * 64 + 32, 0); c.lineTo(i * 64 + 32 + h, h); c.lineTo(i * 64 + h, h); c.fill(); } });
    API.core = { R, envTex, MODELS, build }; API._mk = makeCar; API.ready = true; stat(""); self.dispatchEvent(new Event("ssok3d"));
    if (!self.SSOK_ALL) { const more = (n = 0) => later().then(() => self.dispatchEvent(new Event("ssok3d")), e => { console.warn("3D 나머지", e); if (n < 3) setTimeout(() => more(n + 1), 4000); }); more(); }
  } catch (e) { console.warn("3D 준비 실패 — 종전 그림으로 그립니다", e); API.failed = true; API.why = String(e && e.message || e).slice(0, 60); self.dispatchEvent(new Event("ssok3d")); stat("3D 꺼짐, " + API.why); setTimeout(() => stat(""), 8000); }
})();
