// 화면 문장만 보고 운전하는 사람(반응 0.25 ~ 0.8초)이 15단계 × 세 차종 × 양쪽 칸을 부딪히지 않고 끝내는지 본다.
// 문장이나 단계 조건(sim.js COACH · nextHint)을 바꾸면 여기서 먼저 걸린다. 외부 문구 평가(2026-12-25)에서 '문장대로 하면 부딪힌다'가 나와 만들었다.
import { readFileSync } from "node:fs";
const m = { exports: {} }; new Function("module", "exports", readFileSync(new URL("../site/preview/sim.js", import.meta.url), "utf8"))(m, m.exports); const K = m.exports;
let n = 0, bad = 0;
for (const react of [0.25, 0.4, 0.6, 0.8]) for (const car of Object.keys(K.SPECS)) for (const st0 of K.STAGES) for (const side of ["R", "L"]) {
  if (react > 0.6 && st0.kind === "parallel") continue;   // 평행은 0.6초까지(멈출 각의 폭이 좁다)
  const st = { ...st0, side, hazards: 0 }, sp = K.SPECS[car], sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null); e.autoPark = false;
  let gear = "N", steer = 0, want = 0, brake = 1, seen = "", at = 0, cur = "", s = { hint: K.START_HINT };
  for (let t = 0; t < 200; t += 0.02) {
    if (s.hint !== seen) { seen = s.hint; at = t; } if (t - at >= react) cur = seen;
    if (t < 1) { gear = "D"; brake = 1; }
    else if (/지금 멈춰요|닿았어요|멀리 왔어요/.test(cur)) brake = 1;
    else if (/R에|R로/.test(cur)) { brake = 1; gear = "R"; } else if (/D에/.test(cur)) { brake = 1; gear = "D"; }
    else if (/끝까지 돌려요/.test(cur)) { brake = 1; want = /오른쪽/.test(cur) ? 540 : -540; }
    else if (/풀어요/.test(cur)) { brake = 0; if (K.headingDiff(sc, e.pose.h) < 3 * Math.PI / 180) want = 0; }
    else if (/P를/.test(cur)) { brake = 1; if (e.finish() === "ok") break; }
    else brake = 0;
    steer += Math.max(-10, Math.min(10, want - steer));
    s = e.tick({ steer, signal: gear === "D" ? "RIGHT" : gear === "R" ? "LEFT" : "OFF", brake: Math.abs(want - steer) > 8 ? 1 : brake, gearP: true, hazardLights: true }, 0.02);
  }
  n++; if (e.phase !== "PARKED" || e.hits || !/알맞은 자리/.test(e.review()[0])) { bad++; console.log(`  ✗ 반응 ${react} ${car} ${st.no}번 ${side}: ${e.phase} 충돌 ${e.hits} · ${s.hint} · ${e.review()[0]}`); }
}
// 조언의 방향: 자리를 지나쳐 돌리면 '먼저', 못 미쳐 돌리면 '더 가서'(후면에서 반대로 나오던 것)
for (const st of K.STAGES) { const sp = K.SPECS.AVANTE, sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null);
  for (const [d, re] of [[1, /먼저 돌려요/], [-1, /더 가서 돌려요/]]) { e.firstLock = { x: sc.formulaX + d }; n++; if (!re.test(e.review()[0])) { bad++; console.log(`  ✗ ${st.no}번 조언 방향: ${e.review()[0]}`); } } }
// 지나침 · 부딪힘: 문장이 빠져나올 때까지 이어지는가(외부 평가 2차: 멈추라고 했다가 말이 사라졌다)
{ const say = (e, inp) => { const s = e.tick({ gearP: true, hazardLights: true, ...inp }, 0.02).hint; return s; }, chk = (name, got, want) => { n++; if (got !== want) { bad++; console.log(`  ✗ ${name}: "${got}" (바라는 문장 "${want}")`); } };
  const sp = K.SPECS.AVANTE, st = { ...K.STAGES[0], hazards: 0 }, sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null); e.autoPark = false;
  // 칸을 똑바로 지나쳐 벽까지
  say(e, { steer: 0, signal: "LEFT", brake: 1 }); const out = Math.cos(sc.slot.h) * (sc.start.x - sc.slot.c[0]) + Math.sin(sc.slot.h) * (sc.start.y - sc.slot.c[1]) > 0 ? sc.slot.h : sc.slot.h + Math.PI; e.pose = { x: sc.slot.c[0] - Math.cos(out) * sp.wheelbase / 2, y: sc.slot.c[1] - Math.sin(out) * sp.wheelbase / 2, h: out };
  const seen = []; let h = ""; for (let t = 0; t < 12 && !/닿았어요/.test(h); t += 0.02) { h = say(e, { steer: 0, signal: "LEFT", brake: 0 }); if (h !== seen.at(-1)) seen.push(h); }
  console.log("  지나침 → 벽: " + seen.join(" → ")); n++; if (!seen.some(x => /지나쳤어요/.test(x)) || !/닿았어요/.test(h)) { bad++; console.log("  ✗ 지나침 · 닿음 문장이 없다"); }
  for (let i = 0; i < 120; i++) h = say(e, { steer: 0, signal: "LEFT", brake: 1 }); chk("닿고 멈춘 뒤", h, "브레이크를 밟은 채 D에 넣어요");
  h = say(e, { steer: 0, signal: "RIGHT", brake: 1 }); chk("D 를 넣은 뒤", h, "1 m쯤 빼요");
  for (let t = 0; t < 12 && !e.inSlot; t += 0.02) h = say(e, { steer: 0, signal: "RIGHT", brake: 0 }); chk("다시 칸 안", h, "다 들어왔어요. 지금 멈춰요");
  h = say(e, { steer: 0, signal: "RIGHT", brake: 1 }); chk("멈춘 뒤", h, "P를 눌러 주차를 끝내요"); }
console.log(bad ? `실패 ${bad}/${n}` : `문장대로 따라 하기 통과(${n})`); process.exit(bad ? 1 : 0);
