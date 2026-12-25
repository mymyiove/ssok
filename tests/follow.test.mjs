// 화면 문장만 보고 운전하는 사람(반응 0.25 · 0.4초)이 15단계 × 세 차종 × 양쪽 칸을 부딪히지 않고 끝내는지 본다.
// 문장이나 단계 조건(sim.js COACH · advanceCoach)을 바꾸면 여기서 먼저 걸린다. 외부 문구 평가(2026-12-25)에서 '문장대로 하면 부딪힌다'가 나와 만들었다.
import { readFileSync } from "node:fs";
const m = { exports: {} }; new Function("module", "exports", readFileSync(new URL("../site/preview/sim.js", import.meta.url), "utf8"))(m, m.exports); const K = m.exports;
let n = 0, bad = 0;
for (const react of [0.25, 0.4]) for (const car of Object.keys(K.SPECS)) for (const st0 of K.STAGES) for (const side of ["R", "L"]) {
  const st = { ...st0, side, hazards: 0 }, sp = K.SPECS[car], sc = K.build(sp, st, null), e = new K.Engine(sp, sc, null); e.autoPark = false;
  let gear = "N", steer = 0, want = 0, brake = 1, seen = "", at = 0, cur = "", s = { hint: K.START_HINT };
  for (let t = 0; t < 200; t += 0.02) {
    if (s.hint !== seen) { seen = s.hint; at = t; } if (t - at >= react) cur = seen;
    if (t < 1) { gear = "D"; brake = 1; }
    else if (/R에/.test(cur)) { brake = 1; gear = "R"; } else if (/D에/.test(cur)) { brake = 1; gear = "D"; }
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
console.log(bad ? `실패 ${bad}/${n}` : `문장대로 따라 하기 통과(${n})`); process.exit(bad ? 1 : 0);
