// 화면 문장만 보고 운전하는 사람(반응 0.25 ~ 0.8초)이 15단계 × 세 차종 × 양쪽 칸을 부딪히지 않고 끝내는지 본다.
// 문장이나 단계 조건(sim.js COACH · nextHint)을 바꾸면 여기서 먼저 걸린다. 외부 문구 평가(2026-12-25)에서 '문장대로 하면 부딪힌다'가 나와 만들었다.
import { readFileSync } from "node:fs";
const m = { exports: {} }; new Function("module", "exports", readFileSync(new URL("../site/preview/sim.js", import.meta.url), "utf8"))(m, m.exports); const K = m.exports;
let n = 0, bad = 0;
/** 문장만 보고 운전: react 반응(초) · turn 핸들을 한 번에 돌리는 각 · loose 를 주면 "지금 핸들을 가운데로"를 듣고도 그 각(도)이 될 때까지 기다린다(주지 않으면 듣는 대로). 문장이 안 바뀌면 끝까지 마저 돌린다 */
function drive(sp, sc, { react, turn = 540, loose, seed = 1 }) {
  const e = new K.Engine(sp, sc, seed); e.autoPark = false;
  let blamed = 0, gear = "N", steer = 0, want = 0, brake = 1, seen = "", at = 0, cur = "", s = { hint: K.START_HINT };
  for (let t = 0; t < 240; t += 0.02) {
    if (s.hint !== seen) { seen = s.hint; at = t; if (/어긋났|벗어났|일찍 풀/.test(seen)) blamed++; } if (t - at >= react) cur = seen;
    if (t < 1) { gear = "D"; brake = 1; }
    else if (/멈춰요/.test(cur) && !/오면|돌면|지나면|나란해지면/.test(cur)) brake = 1;
    else if (/R에/.test(cur)) { brake = 1; gear = "R"; } else if (/D에/.test(cur)) { brake = 1; gear = "D"; }
    else if (/끝까지 돌려요/.test(cur)) { brake = 1; const w = /오른쪽/.test(cur) ? 1 : -1; if (Math.sign(want) !== w) want = w * turn; else if (Math.abs(steer - want) < 1 && t - at > react + 1.5) want = w * 540; }
    else if (/^핸들을 가운데로/.test(cur)) { brake = 1; want = 0; }
    else if (/가운데로/.test(cur)) { brake = 0; if (loose === undefined || K.headingDiff(sc, e.pose.h) < loose * Math.PI / 180) want = 0; }
    else if (/P를/.test(cur)) { brake = 1; if (e.finish() === "ok") break; }
    else brake = 0;
    steer += Math.max(-10, Math.min(10, want - steer));
    s = e.tick({ steer, signal: gear === "D" ? "RIGHT" : gear === "R" ? "LEFT" : "OFF", brake: Math.abs(want - steer) > 8 ? 1 : brake, gearP: true, hazardLights: true }, 0.02);
  }
  return { e, hint: s.hint, blamed };
}
for (const react of [0.2, 0.4, 0.6, 0.8, 1, 1.2]) for (const car of Object.keys(K.SPECS)) for (const st0 of K.STAGES) for (const side of ["R", "L"]) {
  const st = { ...st0, side, hazards: 0 }, sp = K.SPECS[car], sc = K.build(sp, st, null), { e, hint, blamed } = drive(sp, sc, { react });
  n++; if (e.phase !== "PARKED" || e.hits || react <= 1 && blamed || react <= 0.6 && !e.review().some(t => /알맞은 자리/.test(t))) { bad++; console.log(`  ✗ 반응 ${react} ${car} ${st.no}번 ${side}: ${e.phase} 충돌 ${e.hits} · 어긋남 ${blamed} · ${hint} · ${e.review()[0]}`); }
}
// 서툰 사람: 시작 자리가 매번 다르고, 핸들을 450도까지만 돌리거나 늦게(1도) · 일찍(8도) 푼다. 길 찾기 안내(sim.js plan)가 끝까지 데려가는지
for (const [name, o] of [["보통", { react: 0.4 }], ["핸들 450도", { react: 0.4, turn: 450 }], ["늦게 풂", { react: 0.4, loose: 1 }], ["일찍 풂", { react: 0.4, loose: 8 }]]) {
  let ok = 0, all = 0; for (const st0 of K.STAGES) for (const [i, car] of Object.keys(K.SPECS).entries()) { const st = { ...st0, side: i % 2 ? "L" : "R", hazards: 0 }, sp = K.SPECS[car], sc = K.build(sp, st, 11 + i * 7 + st0.no), { e } = drive(sp, sc, { ...o, seed: 5 }); all++; if (e.phase === "PARKED" && !e.hits) ok++; }
  n++; console.log(`  ${name}: ${ok}/${all} 부딪히지 않고 주차`); if (ok < all * 0.95) { bad++; console.log("  ✗ 95% 미만"); }
}
// 조언의 방향: 자리를 지나쳐 돌리면 '먼저', 못 미쳐 돌리면 '더 가서'(후면에서 반대로 나오던 것)
for (const st of K.STAGES) { const sp = K.SPECS.AVANTE, sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null);
  for (const [d, re] of [[1, /먼저 핸들을 돌려요/], [-1, /더 가서 핸들을 돌려요/]]) { e.firstLock = { x: sc.formulaX + d }; n++; if (!e.review().some(t => re.test(t))) { bad++; console.log(`  ✗ ${st.no}번 조언 방향: ${e.review()[0]}`); } } }
// 지나침 · 부딪힘: 문장이 빠져나올 때까지 이어지는가(외부 평가 2차: 멈추라고 했다가 말이 사라졌다)
{ const say = (e, inp) => { const s = e.tick({ gearP: true, hazardLights: true, ...inp }, 0.02).hint; return s; }, chk = (name, got, want) => { n++; if (got !== want) { bad++; console.log(`  ✗ ${name}: "${got}" (바라는 문장 "${want}")`); } };
  const sp = K.SPECS.AVANTE, st = { ...K.STAGES[0], hazards: 0 }, sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null); e.autoPark = false;
  // 칸을 똑바로 지나쳐 벽까지
  say(e, { steer: 0, signal: "LEFT", brake: 1 }); const out = Math.cos(sc.slot.h) * (sc.start.x - sc.slot.c[0]) + Math.sin(sc.slot.h) * (sc.start.y - sc.slot.c[1]) > 0 ? sc.slot.h : sc.slot.h + Math.PI; e.pose = { x: sc.slot.c[0] - Math.cos(out) * sp.wheelbase / 2, y: sc.slot.c[1] - Math.sin(out) * sp.wheelbase / 2, h: out };
  const seen = []; let h = ""; for (let t = 0; t < 12 && !/닿았어요/.test(h); t += 0.02) { h = say(e, { steer: 0, signal: "LEFT", brake: 0 }); if (h !== seen.at(-1)) seen.push(h); }
  console.log("  지나침 → 벽: " + seen.join(" → ")); n++; if (!seen.some(x => /지나쳤어요/.test(x)) || !/닿았어요/.test(h)) { bad++; console.log("  ✗ 지나침 · 닿음 문장이 없다"); }
  for (let i = 0; i < 120; i++) h = say(e, { steer: 0, signal: "LEFT", brake: 1 }); chk("닿고 멈춘 뒤", h, "브레이크를 밟은 채 D에 넣어요");
  h = say(e, { steer: 0, signal: "RIGHT", brake: 1 }); chk("D 를 넣은 뒤", h, "브레이크를 떼고 천천히 앞으로 가요");
  for (let t = 0; t < 12 && !e.inSlot; t += 0.02) h = say(e, { steer: 0, signal: "RIGHT", brake: 0 }); chk("다시 칸 안", h, "다 들어왔어요. 지금 멈춰요");
  h = say(e, { steer: 0, signal: "RIGHT", brake: 1 }); chk("멈춘 뒤", h, "P를 눌러 주차를 끝내요"); }
// 거꾸로 들어간 채 "쏙!"이 되면 안 된다 · 자리 잡기에서 벗어나면 곧 멈추라고 한다(외부 평가 8차)
for (const no of [1, 2, 3, 6]) { const sp = K.SPECS.AVANTE, sc = K.build(sp, { ...K.STAGES[no - 1], hazards: 0 }, null), e = new K.Engine(sp, sc, null), h = sc.slot.h + (sc.forward ? 0 : Math.PI), w = sp.wheelbase / 2;
  e.pose = { x: sc.slot.c[0] - Math.cos(h) * w, y: sc.slot.c[1] - Math.sin(h) * w, h }; e.started = true; n++; if (K.parked(sc, K.body(sp, e.pose), h)) { bad++; console.log(`  ✗ ${no}번: 거꾸로 들어갔는데 주차로 본다`); }
  const f = new K.Engine(sp, sc, null); let t = 0, s = {}; f.autoPark = false; for (; t < 12 && !/벗어났어요|가까워요|닿았어요/.test(s.hint || ""); t += 0.02) s = f.tick({ steer: t < 2 ? 0 : 540, signal: "RIGHT", brake: t < 1 ? 1 : 0, gearP: true, hazardLights: true }, 0.02);
  n++; if (t > 6) { bad++; console.log(`  ✗ ${no}번: 자리 잡기에서 벗어났는데 ${t.toFixed(0)}초 동안 말이 없다`); } }
console.log(bad ? `실패 ${bad}/${n}` : `문장대로 따라 하기 통과(${n})`); process.exit(bad ? 1 : 0);
