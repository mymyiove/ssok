// node tests/sim.test.mjs — 스테이지 기하 검증: 시작 자세 충돌 없음 · 공식대로 조작하면 들어가는지 · 돌발 규칙.
import { readFileSync } from "node:fs";
// 저장소 package.json 이 type: module 이라 sim.js(UMD)를 직접 require 하지 못한다 → 소스를 읽어 CommonJS 로 평가
const mod = { exports: {} };
new Function("module", "exports", readFileSync(new URL("../site/preview/sim.js", import.meta.url), "utf8"))(mod, mod.exports);
const S = mod.exports;
// 접근 단계가 생겨 시연·엔진 입력에 hazardLights 를 넣는다(비상등 연습)

const rad = d => d * Math.PI / 180;
let fails = 0;
const ok = (c, m) => { if (!c) { fails++; console.log("  ✗ " + m); } };

/** 공식 조작(연수 공식)으로 끝까지 가 본다. 고급(어긋난 시작)은 offset 만큼 직진으로 맞춘 뒤 같은 공식. */
function solve(spec, sc, stage, opts = {}) {
  const eng = new S.Engine(spec, sc, 11), T = S.TIERS[stage.tier], R = S.minR(spec);
  eng.tick({ steer: 0, signal: "RIGHT", brake: true, gearP: true, hazardLights: true }, 0.02);   // 브레이크를 밟은 채 시작(비상등), 밟은 채 D
  const sig = g => g === "D" ? "RIGHT" : g === "R" ? "LEFT" : "OFF";
  let approaching = true;
  const sideSign = stage.side === "L" ? -1 : 1, dt = 0.02;
  let phase = 0, hitLog = [];
  for (let t = 0; t < 240; t += dt) {
    const hd = S.headingDiff(sc, eng.pose.h); if (eng._trav0 === undefined && !approaching) eng._trav0 = eng.travelled; const trav = eng.travelled - (eng._trav0 || 0);
    let steer = 0, signal = "OFF";
    const brakeForHazard = opts.stopForHazard && eng.hazard;
    if (approaching) { if (eng.pose.x < sc.formulaX) { const sn = eng.tick({ steer: 0, signal: "RIGHT", brake: !!brakeForHazard || eng.gear !== "D", gearP: true, hazardLights: true }, dt); if (sn.phase === "HIT" && !opts.keepGoing) return { parked: false, hits: eng.hits, t: eng.elapsed, haz: eng.hazStats, hitLog: [sn.hint] }; continue; } approaching = false; }
    if (stage.kind === "perp_rev") {
      // 칸 반대쪽으로 비스듬히 나갔다가 칸 쪽으로 꺾어 후진
      signal = phase < 1 ? "RIGHT" : "LEFT";
      if (phase === 0) { steer = -540 * sideSign; if (S.turnErr(spec, sc, eng.pose) >= 0) { phase = 1; signal = "LEFT"; } }
      if (phase === 1) { steer = 540 * sideSign; if (hd < rad(0.7)) phase = 2; }
      if (phase === 2) steer = 0;
    } else if ((stage.kind === "perp_fwd" && stage.neighbors === "none") || stage.kind === "angled") {
      signal = "RIGHT";
      if (phase === 0) phase = 1;
      if (phase === 1) { steer = 540 * sideSign; if (hd < rad(0.7)) phase = 2; }
      if (phase === 2) steer = 0;
    } else if (stage.kind === "parallel") { // parallel: 45° 두 번 (뒷차축 = 앞차 뒷범퍼 선에서 시작, 고급은 어긋난 0.6 m 를 직진으로 맞춘 뒤)
      signal = "LEFT";
      if (phase === 0 && trav >= T.offset) phase = 1;
      if (phase === 1) { steer = 540 * sideSign; if (hd > rad(44.5)) phase = 2; }
      if (phase === 2) { steer = -540 * sideSign; if (hd < rad(0.7)) phase = 3; }
      if (phase === 3) steer = 0;
    }
    if (stage.kind === "perp_fwd" && stage.neighbors !== "none") { // 전면(옆 차): a° 까지 꺾고 → 왼쪽 가득으로 d m 빼고 → 다시 오른쪽 가득 (한 번 빼기 공식)
      const P = opts.fwdParams || { a: 35, s: 2.5, d: 2.0 };
      signal = "RIGHT"; const h = -eng.pose.h * sideSign;
      if (phase === 0) phase = 1;
      if (phase === 1) { steer = 540 * sideSign; if (h >= rad(P.a)) { phase = 2; eng._t0 = trav; } }
      if (phase === 2) { steer = -540 * sideSign; signal = "LEFT"; if (trav - eng._t0 >= P.d) phase = 3; }
      if (phase === 3) { steer = 540 * sideSign; if (hd < rad(0.7)) phase = 4; }
      if (phase === 4) steer = 0;
    }
    // 기어를 바꿀 땐 밟고 바꾼다(시프트 록). 들어왔으면 브레이크 밟고 N 으로 마무리.
    const inp = eng.inSlot ? { steer, signal: "OFF", brake: true } : { steer, signal, brake: !!brakeForHazard || sig(eng.gear) !== signal };
    const snap = eng.tick({ ...inp, gearP: true, hazardLights: true }, dt);
    if (snap.phase === "HIT" && !hitLog.includes(snap.hint)) hitLog.push(snap.hint);
    if (snap.phase === "PARKED") return { parked: true, hits: eng.hits, t: eng.elapsed, haz: eng.hazStats, hitLog };
    if (snap.phase === "HIT" && !opts.keepGoing) return { parked: false, hits: eng.hits, t: eng.elapsed, haz: eng.hazStats, hitLog };
  }
  return { parked: false, hits: eng.hits, t: eng.elapsed, haz: eng.hazStats, hitLog, timeout: true };
}

for (const specKey of ["AVANTE", "GRANDEUR", "TUCSON"]) {
  const spec = S.SPECS[specKey];
  console.log(`\n== ${spec.name}`);
  for (const st of S.STAGES) {
    const sc = S.build(spec, st);
    const b = S.body(spec, sc.start);
    ok(!S.collides(sc, b), `${st.no} 시작 자세가 장애물과 겹침`);
    ok(!S.parked(sc, b, sc.start.h), `${st.no} 시작부터 주차 판정`);
    ok(sc.bounds.hx < 14.5 && sc.bounds.hy < 10, `${st.no} 화면 범위 과대 ${sc.bounds.hx.toFixed(1)}×${sc.bounds.hy.toFixed(1)}`);
    let r = solve(spec, sc, st, { stopForHazard: true });
    if (!r.parked && st.kind === "perp_fwd") for (const P of [{ a: 40, s: 2.5, d: 2.0 }, { a: 33, s: 2.5, d: 2.0 }]) { r = solve(spec, sc, st, { stopForHazard: true, fwdParams: P }); if (r.parked) { r.params = P; break; } }
    const line = `${String(st.no).padStart(2)} ${sc.title.padEnd(44)} ${r.parked ? "쏙" : "실패"} 충돌 ${r.hits} ${r.t.toFixed(1)}s` + (r.haz.total ? ` 돌발 ${r.haz.total}/멈춤 ${r.haz.avoided}/사고 ${r.haz.hit}` : "") + (r.hitLog.length ? "  " + r.hitLog.join(" | ") : "") + (r.params ? `  (a${r.params.a} s${r.params.s} d${r.params.d})` : "");
    console.log("  " + line);
    // 초급·중급은 공식대로 하면 한 번에 들어가야 한다. 고급은 offset 만큼 직진으로 맞추면 들어가야 한다(모두 같은 풀이).
    ok(r.parked && r.hits === 0, `${st.no} 공식 풀이로 안 들어감`);
    if (st.hazards) ok(r.haz.total === st.hazards && r.haz.hit === 0, `${st.no} 돌발이 ${st.hazards}회 나오고 멈추면 사고 0 이어야`);
  }
  // 돌발을 무시하고 계속 가면 사고가 나야 한다 (8번: 보행자)
  const st8 = S.STAGES[7], r8 = solve(spec, S.build(spec, st8), st8, { stopForHazard: false, keepGoing: true });
  console.log(`  8번 돌발 무시: 사고 ${r8.haz.hit} / 돌발 ${r8.haz.total}`);
  ok(r8.haz.hit >= 1, "돌발을 무시했는데 사고가 안 남");
}

// 자유 연습 조합 전부: 시작 자세만 검사(72 조합)
let n = 0;
for (const kind of Object.keys(S.KINDS)) for (const tier of Object.keys(S.TIERS)) for (const nb of Object.keys(S.NEIGH)) for (const side of ["R", "L"]) {
  for (const specKey of ["AVANTE", "GRANDEUR", "TUCSON"]) { const spec = S.SPECS[specKey], sc = S.build(spec, { kind, tier, neighbors: nb, side, hazards: 0 });
    ok(!S.collides(sc, S.body(spec, sc.start)), `자유 ${kind}/${tier}/${nb}/${side}/${specKey} 시작 충돌`); n++; }
}
console.log(`\n자유 조합 ${n}개 시작 자세 확인`);
// 랜덤 상황(seed): 시작 자세가 흔들려도 충돌 없이 시작해야 한다 — 15 스테이지 × 2 차종 × 20 seed
let bad = 0, cnt = 0;
for (const specKey of ["AVANTE", "GRANDEUR", "TUCSON"]) for (const st of S.STAGES) for (let seed = 1; seed <= 20; seed++) { const spec = S.SPECS[specKey], sc = S.build(spec, st, seed * 7919 + st.no);
  cnt++; if (S.collides(sc, S.body(spec, sc.start))) { bad++; console.log(`  ✗ 랜덤 ${st.no} ${specKey} seed ${seed} 시작 충돌`); } }
ok(bad === 0, `랜덤 상황 시작 충돌 ${bad}/${cnt}`);
console.log(`랜덤 상황 ${cnt}개 시작 자세 확인`);
// 시연 운전자: 15 스테이지 × 2 차종 × 랜덤 seed 3개(옆 차 자리·색은 흔들리고 시작은 공식 자리) 모두 충돌 없이 들어가야 한다
let dn = 0, dbad = 0;
for (const specKey of ["AVANTE", "GRANDEUR", "TUCSON"]) for (const st of S.STAGES) for (const seed of [null, 101, 2024]) {
  const spec = S.SPECS[specKey], sc = S.build(spec, st, seed, { noStartJitter: true }), eng = new S.Engine(spec, sc, seed || 5), demo = new S.Demo(S, spec, sc, st);
  let parked = false, t = 0; const dt = 0.02;
  while (t < 240) { t += dt; const inp = demo.step(eng, dt); const sn = eng.tick({ steer: inp.steer, signal: inp.signal, brake: inp.brake, gearP: true, hazardLights: inp.hazardLights }, dt); if (sn.phase === "PARKED") { parked = true; break; } if (sn.phase === "HIT") break; }
  dn++; if (!parked || eng.hits) { dbad++; console.log(`  ✗ 시연 ${st.no} ${specKey} seed ${seed}: ${parked ? "들어갔지만 충돌" : "실패"} (${eng.hint})`); }
}
ok(dbad === 0, `시연 실패 ${dbad}/${dn}`); console.log(`시연 ${dn}회 확인`);
// 브레이크를 밟기 전엔 깜빡이를 올려도 안 움직인다
{ const spec = S.SPECS.AVANTE, sc = S.build(spec, S.STAGES[0]), eng = new S.Engine(spec, sc, 1); for (let i = 0; i < 50; i++) eng.tick({ steer: 0, signal: "RIGHT", brake: false, gearP: true }, 0.02);
  ok(eng.travelled === 0 && !eng.started && eng.gear === "N", "브레이크 없이 출발하거나 기어가 들어감"); eng.tick({ steer: 0, signal: "RIGHT", brake: true, gearP: true }, 0.02); ok(eng.gear === "D", "밟고 D 를 넣었는데 안 들어감");
  for (let i = 0; i < 80; i++) eng.tick({ steer: 0, signal: "RIGHT", brake: false, gearP: true }, 0.02); ok(eng.travelled > 0.5, "브레이크를 뗐는데 크리핑하지 않음");
  // 시프트 록: 안 밟고 R → 거부, D 그대로. 밟고 R → 들어감. N 은 언제나.
  let sn = eng.tick({ steer: 0, signal: "LEFT", brake: false, gearP: true }, 0.02); ok(sn.gearRefused && sn.gear === "D" && !sn.reverse, "안 밟고 R 이 들어감");
  sn = eng.tick({ steer: 0, signal: "LEFT", brake: true, gearP: true }, 0.02); ok(!sn.gearRefused && sn.gear === "R" && sn.reverse, "밟고 R 을 넣었는데 안 들어감(카메라 후방)");
  sn = eng.tick({ steer: 0, signal: "OFF", brake: false, gearP: true }, 0.02); ok(sn.gear === "N", "N 은 언제나 들어가야");
  // 살살 밟기: 깊이 0.3 이면 절반 속도, 0.6 부터 정지
  eng.tick({ steer: 0, signal: "RIGHT", brake: true, gearP: true }, 0.02); const t0 = eng.travelled; for (let i = 0; i < 50; i++) eng.tick({ steer: 0, signal: "RIGHT", brake: 0.3, gearP: true }, 0.02);
  ok(Math.abs((eng.travelled - t0) - eng.speed / 2) < 0.02, `살살(0.3) 1초에 ${(eng.travelled - t0).toFixed(2)} m — ${(eng.speed / 2).toFixed(2)} 이어야`); const t1 = eng.travelled; for (let i = 0; i < 20; i++) eng.tick({ steer: 0, signal: "RIGHT", brake: 0.6, gearP: true }, 0.02); ok(eng.travelled === t1, "0.6 이면 정지여야");
  console.log("브레이크 · 시프트 록 · 살살 규칙 확인"); }
// 들어온 뒤 브레이크 + N 이어야 끝: 1번 스테이지를 공식대로 넣되 N 을 안 주면 PARKED 가 아니다
{ const spec = S.SPECS.AVANTE, sc = S.build(spec, S.STAGES[0]), eng = new S.Engine(spec, sc, 1); const dt = 0.02;
  eng.tick({ steer: 0, signal: "RIGHT", brake: true, gearP: true, hazardLights: true }, dt);
  while (eng.pose.x < sc.formulaX) eng.tick({ steer: 0, signal: "RIGHT", brake: false, gearP: true, hazardLights: true }, dt);
  while (S.turnErr(spec, sc, eng.pose) < 0) eng.tick({ steer: -540, signal: "RIGHT", brake: false, gearP: true, hazardLights: true }, dt);
  eng.tick({ steer: 540, signal: "LEFT", brake: true, gearP: true, hazardLights: true }, dt); let ph = 1, n = 0;
  while (!eng.inSlot && n++ < 3000) { const hd = S.headingDiff(sc, eng.pose.h); if (ph === 1 && hd < rad(0.7)) ph = 2; eng.tick({ steer: ph === 1 ? 540 : 0, signal: "LEFT", brake: false, gearP: true, hazardLights: true }, dt); }
  ok(eng.inSlot && eng.phase !== "PARKED", "칸에 들어왔는데 N 없이 끝남"); eng.tick({ steer: 0, signal: "LEFT", brake: true, gearP: true }, dt); ok(eng.phase !== "PARKED", "R 인 채 밟기만 했는데 끝남");
  const fin = eng.tick({ steer: 0, signal: "OFF", brake: true, gearP: true }, dt); ok(fin.phase === "PARKED", "브레이크 + N 인데 안 끝남"); console.log("브레이크 + N 마무리 확인"); }
// 고급 전면(13): 긴 차 시연이 옆 차에 부딪히고 멈추던 장면들
for (const seed of [259, 296, 1702, 1739]) { const spec = S.SPECS.GRANDEUR, st = S.STAGES[12], sc = S.build(spec, st, seed, { noStartJitter: true }), d = new S.Demo(S, spec, sc, st), eng = new S.Engine(spec, sc, seed); eng.autoPark = true; let t = 0, sn = eng.tick({ steer: 0, signal: "OFF", brake: 1, gearP: true }, 0.02);
  while (t < 150 && sn.phase !== "PARKED" && !eng.hits) { const i = d.step(eng, 0.02); sn = eng.tick({ steer: i.steer, signal: i.signal, brake: i.brake, gearP: true, hazardLights: i.hazardLights }, 0.02); t += 0.02; } ok(sn.phase === "PARKED" && !eng.hits, `13단계 그랜저 시연(${seed})이 부딪히거나 안 끝남`); }
// 내려서 본 간격: 전면이든 후면이든 치우친 쪽이 좁고, 양쪽을 더하면 칸 폭 - 차 폭(옆 차가 없을 때). 문장의 쪽과도 맞아야 한다
for (const st of S.STAGES) for (const off of [-0.15, 0.15]) { const spec = S.SPECS.AVANTE, sc = S.build(spec, st), eng = new S.Engine(spec, sc, 1), h = sc.slot.h + (sc.kind === "perp_fwd" ? Math.PI : 0); sc.obs = [];
  const bc = S.body(spec, { x: 0, y: 0, h }).c, u = [Math.cos(h), Math.sin(h)], v = [-u[1], u[0]]; eng.pose = { x: sc.slot.c[0] - bc[0] + v[0] * off, y: sc.slot.c[1] - bc[1] + v[1] * off, h };
  const g = eng.gaps(), sum = (sc.slot.hy - S.body(spec, eng.pose).hy) * 200, t = eng.fitText(); ok(Math.abs(g.left.cm + g.right.cm - sum) <= 2 && (off > 0 ? g.left.cm < g.right.cm : g.left.cm > g.right.cm), `${st.no} 간격이 틀림: 왼 ${g.left.cm} 오 ${g.right.cm} 합 ${sum.toFixed(0)}`);
  ok(t.includes(off > 0 ? "운전석 쪽" : "조수석 쪽"), `${st.no} 치우친 쪽 문장이 틀림: ${t}`); }
// 돌발 사람: 멈추면 서서 인사하고 지나가고, 부딪히면 놀라서 서 있다가, 브레이크를 밟으면 비키고 그 뒤에야 차가 다시 움직인다
for (const hit of [false, true]) { const spec = S.SPECS.AVANTE, st = S.STAGES.find(q => q.hazards), eng = new S.Engine(spec, S.build(spec, st), 11), seen = new Set(); let held = false, n = 0, gone = false, wait = 0;
  const tick = b => eng.tick({ steer: 0, signal: "RIGHT", brake: b, gearP: true, hazardLights: true }, 0.02); tick(true); tick(true);
  while (n++ < 4000) { const hz = eng.hazard, was = !!hz; const inHit = was && hz.hitT >= 0, sn = tick(hit ? inHit && wait > 5 : was); if (inHit) wait += 0.02;   // 부딪힌 뒤 5초 동안 안 밟고 버틴다
    if (inHit && wait < 5) ok(eng.hazard === hz && sn.v === 0, "밟기 전에 비키거나 차가 움직임"); if (eng.hazard) { seen.add(S.hazFrame(eng.hazard)); if (eng.hazard.hitT > 0.1 && eng.hazard.hitT < 1.5) held = held || sn.v === 0; } if (was && !eng.hazard) { gone = true; break; } }
  const f = [...seen]; ok(gone, "돌발이 끝나지 않음"); if (hit) { ok(f.includes(8) && f.includes(9) && held, "부딪히면 놀라고 차가 멈춰야: " + f); ok(eng.hazStats.hit === 1, "사고 1 이어야"); } else ok(f.includes(6) && f.includes(7) && !f.includes(8) && eng.hazStats.hit === 0, "멈추면 인사해야: " + f); }
console.log("돌발 사람 동작 확인");
// 돌발을 무시하고 지나치면 멈춤으로 세지 않고 안전 점수를 깎는다. 닿은 채 밀면 충돌은 한 번이다(프레임 간격이 흔들려도)
{ let missed = 0; for (const no of [8, 11, 12, 13, 14, 15]) for (let seed = 1; seed <= 12; seed++) { const st = S.STAGES[no - 1], spec = S.SPECS.AVANTE, sc = S.build(spec, st, seed, { noStartJitter: true }), eng = new S.Engine(spec, sc, seed), d = new S.Demo(S, spec, sc, st); eng.autoPark = true; let t = 0, sn = eng.tick({ steer: 0, signal: "OFF", brake: 1, gearP: true }, 0.02), stopped = true, bad = false;
    while (t < 120 && sn.phase !== "PARKED") { const was = eng.hazard; const i = d.step(eng, 0.02); sn = eng.tick({ steer: i.steer, signal: i.signal, brake: was ? 0 : i.brake, gearP: true, hazardLights: i.hazardLights }, 0.02); if (!was && eng.hazard) stopped = false; if (eng.hazard && sn.v === 0) stopped = true; if (was && !eng.hazard && !stopped) bad = true; t += 0.02; }
    const h = eng.hazStats; ok(h.avoided + h.missed + h.hit === h.total || eng.hazard, `${no} 돌발 셈이 안 맞음 ${JSON.stringify(h)}`); if (bad) { ok(h.missed > 0, `${no} 안 멈췄는데 멈춤으로 셈`); ok(eng.score().safe <= 10, `${no} 안 멈췄는데 안전 만점`); } missed += h.missed; }
  ok(missed > 0, "돌발을 지나친 판이 없음");
  // 핸들을 풀지 않고 옆 차에 비스듬히 닿은 채 계속 민다(고치기 전에는 240판 중 90판이 2회였다)
  for (let seed = 1; seed <= 60; seed++) { const spec = S.SPECS.AVANTE, sc = S.build(spec, S.STAGES[5], seed, { noStartJitter: true }), eng = new S.Engine(spec, sc, seed), d = new S.Demo(S, spec, sc, S.STAGES[5]); let x = seed, t = 0, lock = 0; const r = () => (x = (x * 1103515245 + 12345) % 2147483648) / 2147483648; eng.tick({ steer: 0, signal: "OFF", brake: 1, gearP: true }, 0.02);
    while (t < 60) { const dt = r() < 0.5 ? 1 / 60 : 1 / 30, i = d.step(eng, dt); if (eng.gear === "R" && Math.abs(i.steer) > 500) lock = i.steer; eng.tick({ steer: lock || i.steer, signal: lock ? "LEFT" : i.signal, brake: lock ? 0 : i.brake, gearP: true, hazardLights: true }, dt); t += dt; } ok(eng.hits === 1, `한 번 닿았는데 충돌 ${eng.hits}회`); }
  console.log(`돌발 무시 ${missed}회 · 충돌 한 번 확인`); }
// 5분 문장은 시킨 대로 서 있어도 6초 뒤에 하던 안내로 돌아간다
{ const spec = S.SPECS.AVANTE, st = S.STAGES[0], sc = S.build(spec, st, 3, { noStartJitter: true }), eng = new S.Engine(spec, sc, 3), d = new S.Demo(S, spec, sc, st), REST = "5분이 지났어요. 멈춰서 쉬어요"; let sn = eng.snap({ steer: 0 }), i;
  for (let t = 0; t < 60 && !(eng.elapsed > 2 && sn.v !== 0); t += 0.02) { i = d.step(eng, 0.02); sn = eng.tick({ ...i, gearP: true }, 0.02); } eng.elapsed = 300.1; eng.tick({ ...i, gearP: true }, 0.02); ok(eng.hint === REST, "5분 문장이 안 나옴: " + eng.hint);
  let left = 0; for (let t = 0; t < 10; t += 0.02) { eng.tick({ ...i, brake: 1, gearP: true }, 0.02); if (eng.hint === REST) left = t; } ok(left > 5 && left < 6.1 && eng.hint !== REST && eng.hint === eng.told, `5분 문장이 ${left.toFixed(1)}초 뒤에도 남음: ${eng.hint}`); console.log("5분 문장 확인"); }
// 점수: 가운데·나란함·안전만 본다. 시간이 달라도 점수는 같고, 치우치거나 비뚤면 내려간다
{ const spec = S.SPECS.AVANTE, sc = S.build(spec, S.STAGES[5]), at = (cm, deg, o = {}) => { const e = new S.Engine(spec, sc, 1), h = sc.slot.h; e.pose = { x: sc.slot.c[0] - Math.sin(h) * cm / 100, y: sc.slot.c[1] + Math.cos(h) * cm / 100, h: h + rad(deg) }; e.hazLightsBeforeLock = true; Object.assign(e, o); return e.score().total; };
  ok(at(0, 0) === 100, "한가운데가 100점이 아님"); ok(at(0, 0, { elapsed: 10 }) === at(0, 0, { elapsed: 200 }), "시간이 점수를 바꿈"); ok(at(25, 0) === 75 && at(-25, 0) === 75, "25 cm 치우침이 75점이 아님"); ok(at(0, 5) === 85, "5도가 85점이 아님"); ok(at(0, 0, { hits: 1 }) === 90, "충돌 감점"); ok(at(50, 10, { hits: 5 }) === 0, "0점 아래"); console.log("점수 규칙 확인"); }
// 조언: 길을 다시 찾은 판에는 '더 가서 돌려요' 를 말하지 않는다(더 가면 벽인 판이 있다, 외부 평가 28차)
{ const spec = S.SPECS.AVANTE, sc = S.build(spec, S.STAGES[0], 1), e = new S.Engine(spec, sc, 1), has = () => e.review().some(t => /m (더 가서|먼저) 핸들을/.test(t)); e.firstLock = { x: sc.formulaX - 1.1 }; ok(has(), "늦고 이른 조언이 안 나옴"); e.replans = 1; ok(!has(), "길을 다시 찾았는데 더 가라고 함"); }
// 결과의 빨간 점: 부딪힌 수만큼 있고, 그때 차와 부딪힌 것 둘 다에 닿아 있다
{ let n = 0; for (const st0 of S.STAGES) for (const steer of [-300, 0, 300, 540]) { const st = { ...st0, hazards: 0 }, spec = S.SPECS.AVANTE, sc = S.build(spec, st, 3), e = new S.Engine(spec, sc, 3); for (let i = 0; i < 1500; i++) { const was = e.hits; e.tick({ steer, signal: i < 5 ? "OFF" : "RIGHT", brake: i < 10, gearP: true, hazardLights: true }, 0.02);
    if (e.hits > was) { const h = e.hitAt[e.hitAt.length - 1], p = [h.x, h.y], dc = S.distPoint(S.body(spec, e.pose), p), dw = Math.min(...sc.obs.map(o => S.distPoint(o.b, p))); n++; ok(dc < 0.1 && dw < 0.1, `${st.no}번 부딪힌 점이 차에서 ${dc.toFixed(2)} m, 물건에서 ${dw.toFixed(2)} m`); } } ok(e.hitAt.length === e.hits, "부딪힌 점 수가 다름"); } ok(n > 20, "부딪힌 판이 적음 " + n); console.log("부딪힌 자리 확인", n); }
// 시연은 모든 스테이지 · 모든 차에서 칸 가운데에 나란히(98점 이상)
for (const k of Object.keys(S.SPECS)) for (const st0 of S.STAGES) for (const side of ["L", "R"]) { const st = { ...st0, side, hazards: 0 }, sp = S.SPECS[k], sc = S.build(sp, st, 3, { noStartJitter: true }), e = new S.Engine(sp, sc, 3), d = new S.Demo(S, sp, sc, st);
  for (let t = 0; t < 240; t += 0.02) if (e.tick({ ...d.step(e, 0.02), gearP: true }, 0.02).phase === "PARKED") break; ok(e.phase === "PARKED" && e.score().total >= 98, `${k} ${st.no}번 시연 ${e.score().total}점`); } console.log("시연 가운데 확인");
// 후면(PM 2026-12-28): 섰을 때 뒷바퀴가 칸 앞쪽 선 근처, 옆 차와 0.8 m. 핸들을 30 cm 일찍 · 늦게 꺾어도 초록 선에서 서면 칸 가운데 20 cm 안
for (const k of Object.keys(S.SPECS)) for (const st0 of S.STAGES.filter(q => q.kind === "perp_rev")) for (const side of ["L", "R"]) for (const off of [-0.3, 0, 0.3]) { const st = { ...st0, side, hazards: 0 }, sp = S.SPECS[k], sc = S.build(sp, st), R = S.minR(sp), sd = side === "L" ? -1 : 1;
  let q = { ...sc.start, x: sc.formulaX + off }; const t = S.turnStop(sp, sc, q), line = sc.slot.hy; while (S.turnErr(sp, sc, q) < 0) q = S.step(sp, q, -540 * sd, 1, 0.01); ok(Math.hypot(q.x - t.x, q.y - t.y) < 0.03, `${k} ${st.no} 초록 선과 설 자리가 다름`);
  if (!off) ok(t.x > line - 0.1 && t.x < line + 1.05, `${k} ${st.no} 뒷바퀴가 칸 선에서 ${(t.x - line).toFixed(2)} m`); if (!off && st.tier !== "고급") ok(Math.abs(t.x - line) < 0.1, `${k} ${st.no} 뒷바퀴가 칸 선에서 ${(t.x - line).toFixed(2)} m`);
  while (S.headingDiff(sc, q.h) > rad(0.7)) q = S.step(sp, q, 540 * sd, -1, 0.01); ok(Math.abs(q.x) < 0.05, `${k} ${st.no} ${off} 꺾어도 가운데서 ${q.x.toFixed(2)} m`); } console.log("후면 진입 자리 확인");
console.log(fails ? `\n실패 ${fails}` : "\n모두 통과");
process.exit(fails ? 1 : 0);
