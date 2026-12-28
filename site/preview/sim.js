/* 쏙 SSOK — 시뮬레이션 핵심(브라우저·node 공용). Kotlin sim/·game/ 과 같은 수식.
 * 좌표계: 미터, +x 오른쪽, +y 위(탑뷰), heading 0 = +x. 핸들 + = 시계방향(우회전).
 * 포함: 차종 치수 · 기하(OBB) · 저속 자전거 모델 · 난이도/스테이지 빌더 · 돌발(보행자) · 게임 엔진 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory();
  else root.SSOK = factory();
})(typeof self !== "undefined" ? self : this, function () {
  const PI = Math.PI, rad = d => d * PI / 180;

  // ---- 차종 ----
  const SPECS = {
    AVANTE:   { key: "AVANTE",   name: "디 올 뉴 아반떼", length: 4.765, width: 1.855, wheelbase: 2.750, rearOverhang: 1.050, maxWheelDeg: 35, maxSteer: 540, shape: "sedan", roofH: 1.42, hoodH: 0.82 },
    GRANDEUR: { key: "GRANDEUR", name: "더 뉴 그랜저",   length: 5.050, width: 1.880, wheelbase: 2.895, rearOverhang: 1.150, maxWheelDeg: 35, maxSteer: 540, shape: "sedan", roofH: 1.46, hoodH: 0.85 },
    TUCSON:   { key: "TUCSON",   name: "디 올 뉴 투싼",   length: 4.640, width: 1.865, wheelbase: 2.755, rearOverhang: 0.955, maxWheelDeg: 35, maxSteer: 540, shape: "suv",   roofH: 1.665, hoodH: 1.02 },
  };
  const MODELS = ["AVANTE", "GRANDEUR", "TUCSON"];   // 옆 차도 현대차 셋 중 하나(seed 로 고른다, 정본은 가운데 = 그랜저)
  const ratio = s => s.maxSteer / s.maxWheelDeg;
  const frontOverhang = s => s.length - s.wheelbase - s.rearOverhang;
  const minR = s => s.wheelbase / Math.tan(rad(s.maxWheelDeg));

  // ---- 기하 ----
  function obb(c, h, hx, hy) { return { c, h, hx, hy }; }
  function axesOf(b) { return [[Math.cos(b.h), Math.sin(b.h)], [-Math.sin(b.h), Math.cos(b.h)]]; }
  function corners(b) { const [ax, ay] = axesOf(b);
    return [[1, 1], [1, -1], [-1, -1], [-1, 1]].map(([sx, sy]) => [b.c[0] + ax[0] * sx * b.hx + ay[0] * sy * b.hy, b.c[1] + ax[1] * sx * b.hx + ay[1] * sy * b.hy]); }
  function intersects(a, b) { const A = corners(a), B = corners(b);
    for (const ax of [...axesOf(a), ...axesOf(b)]) { const pa = A.map(p => p[0] * ax[0] + p[1] * ax[1]), pb = B.map(p => p[0] * ax[0] + p[1] * ax[1]);
      if (Math.max(...pa) < Math.min(...pb) || Math.max(...pb) < Math.min(...pa)) return false; } return true; }
  function inside(a, o) { const ax = axesOf(o); return corners(a).every(p => { const d = [p[0] - o.c[0], p[1] - o.c[1]];
    return Math.abs(d[0] * ax[0][0] + d[1] * ax[0][1]) <= o.hx + 1e-9 && Math.abs(d[0] * ax[1][0] + d[1] * ax[1][1]) <= o.hy + 1e-9; }); }
  /** 점과 OBB 사이 거리(안이면 0) */
  function distPoint(b, p) { const [ax, ay] = axesOf(b), d = [p[0] - b.c[0], p[1] - b.c[1]];
    const dx = Math.max(Math.abs(d[0] * ax[0] + d[1] * ax[1]) - b.hx, 0), dy = Math.max(Math.abs(d[0] * ay[0] + d[1] * ay[1]) - b.hy, 0); return Math.hypot(dx, dy); }
  function mirrorObb(b) { return obb([b.c[0], -b.c[1]], -b.h, b.hx, b.hy); }
  function bboxOf(boxes, margin) { let x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
    boxes.forEach(b => corners(b).forEach(p => { x0 = Math.min(x0, p[0]); y0 = Math.min(y0, p[1]); x1 = Math.max(x1, p[0]); y1 = Math.max(y1, p[1]); }));
    return { c: [(x0 + x1) / 2, (y0 + y1) / 2], hx: (x1 - x0) / 2 + margin, hy: (y1 - y0) / 2 + margin }; }

  // ---- 운동 모델 ----
  function wheelRad(s, steer) { const d = Math.max(-s.maxWheelDeg, Math.min(s.maxWheelDeg, -steer / ratio(s))); return rad(d); }
  function step(s, p, steer, v, dt) { const d = wheelRad(s, steer), ds = v * dt;
    if (Math.abs(d) < 1e-6) return { x: p.x + ds * Math.cos(p.h), y: p.y + ds * Math.sin(p.h), h: p.h };
    const r = s.wheelbase / Math.tan(d), dth = ds / r, cx = p.x - r * Math.sin(p.h), cy = p.y + r * Math.cos(p.h), th = p.h + dth;
    return { x: cx + r * Math.sin(th), y: cy - r * Math.cos(th), h: th }; }
  function body(s, p) { const ca = (s.wheelbase + frontOverhang(s) - s.rearOverhang) / 2;
    return obb([p.x + ca * Math.cos(p.h), p.y + ca * Math.sin(p.h)], p.h, s.length / 2, s.width / 2); }
  function rearCorners(s, p) { const bx = p.x - s.rearOverhang * Math.cos(p.h), by = p.y - s.rearOverhang * Math.sin(p.h), sx = -Math.sin(p.h) * s.width / 2, sy = Math.cos(p.h) * s.width / 2; return [[bx + sx, by + sy], [bx - sx, by - sy]]; }
  function frontCorners(s, p) { const f = s.wheelbase + frontOverhang(s), bx = p.x + f * Math.cos(p.h), by = p.y + f * Math.sin(p.h), sx = -Math.sin(p.h) * s.width / 2, sy = Math.cos(p.h) * s.width / 2; return [[bx + sx, by + sy], [bx - sx, by - sy]]; }
  /** 예상 경로(가이드라인): 후진이면 뒷범퍼, 전진이면 앞범퍼 좌/우 모서리의 궤적 */
  function path(s, p, steer, reverse, range, n) { const L = [], R = []; let q = p; const v = reverse ? -1 : 1, pick = reverse ? rearCorners : frontCorners;
    for (let i = 0; i <= n; i++) { const [l, r] = pick(s, q); L.push(l); R.push(r); q = step(s, q, steer, v, range / n); } return [L, R]; }
  function bumper(s, p, reverse) { const d = reverse ? -s.rearOverhang : s.wheelbase + frontOverhang(s); return [p.x + d * Math.cos(p.h), p.y + d * Math.sin(p.h)]; }

  // ---- 난이도 · 유형 · 옵션 ----
  // 치수 근거: 주차장법 시행규칙 — 일반형 2.5×5.0(2019~), 확장형 2.6×5.2, 2019 이전 일반형 2.3×5.0, 평행 2.0×6.0,
  // 차로 너비 직각 6.0 · 45° 대향 3.5 · 60° 대향 4.5 · 평행 3.3. 초급은 넓게, 중급은 법정, 고급은 구축 주차장(좁은 칸)·어긋난 시작.
  const TIERS = {
    // 초급은 법정 칸보다 넓은 연습용 칸(PM 2026-10-27 "주차칸이 너무 좁다, 움직일 공간이 더 넓어야"): 폭 3.0 = 장애인 칸(3.3) 가까이, 차로 9 m, 구역 여유 room 3 m
    "초급": { slotW: 3.0, slotL: 5.5, lane: 9.0, backGap: 1.5, gapExtra: 3.0, aLane: 6.5, tol: 10, offset: 0.0, room: 3.0, note: "넓은 칸 3.0×5.5, 차로 9 m" },
    // 중급 = 요즘 아파트 확장형(PM 2026-10-27 "요즘 아파트 주차장은 좀 더 넓게 짓는다 — 좁은 곳은 고급에"), 고급 = 법정 최소 일반형, 옛 구축 2.3 m 는 고급 기둥 칸(12·15번)에만
    "중급": { slotW: 2.7, slotL: 5.3, lane: 7.5, backGap: 1.0, gapExtra: 2.4, aLane: 5.5, tol: 8, offset: 0.0, note: "아파트 칸 2.7×5.3, 차로 7.5 m" },
    "고급": { slotW: 2.5, slotL: 5.0, lane: 6.0, backGap: 0.9, gapExtra: 1.8, aLane: 3.8, tol: 5, offset: 0.0, note: "최소 칸 2.5×5.0, 차로 6 m" },
  };
  const APPROACH = 7.0;   // 공식 자리까지 D 로 다가가는 거리(m): 시작 때 칸이 앞에 보인다
  const KINDS = { perp_rev: "후면 주차", perp_fwd: "전면 주차", parallel: "평행 주차", angled: "사선 주차" };
  const NEIGH = { none: "옆 차 없음", cars: "양옆 차", pillar: "기둥 + 양옆 차" };
  const SIDES = { R: "오른쪽 칸", L: "왼쪽 칸" };
  const HAZ = { 0: "돌발 없음", 1: "돌발 1회", 2: "돌발 2회" };
  const BOW = 2.0, HIT_BACK = 0.5, HIT_HOLD = 2.0;   // 멈추면 인사하는 시간 · 부딪히면 물러서는 시간 · 놀라서 서 있는 시간(초)
  const HAZ_TYPES = {
    // ahead: 범퍼에서 진행 방향으로 등장 거리, lat: 옆에서 등장 거리, speed: 가로지르는 속도, pause: 경로 한가운데서 멈춰 서는 시간
    walker: { label: "보행자", emoji: "🚶", ahead: 3.0, lat: 3.2, speed: 1.3, pause: 3.0, r: 0.25, height: 1.7 },
    child:  { label: "아이",   emoji: "🧒", ahead: 2.0, lat: 1.8, speed: 2.4, pause: 2.5, r: 0.22, height: 1.1 },
    cart:   { label: "쇼핑카트", emoji: "🛒", ahead: 2.6, lat: 2.6, speed: 0.9, pause: 6.0, r: 0.40, height: 1.0 },
  };

  const STAGES = [
    { no: 1,  tier: "초급", kind: "perp_rev", neighbors: "none",   side: "R", hazards: 0 },
    { no: 2,  tier: "초급", kind: "perp_rev", neighbors: "cars",   side: "R", hazards: 0 },
    { no: 3,  tier: "초급", kind: "perp_fwd", neighbors: "none",   side: "R", hazards: 0 },
    { no: 4,  tier: "초급", kind: "parallel", neighbors: "none",   side: "R", hazards: 0 },
    { no: 5,  tier: "초급", kind: "angled",   neighbors: "none",   side: "R", hazards: 0 },
    { no: 6,  tier: "중급", kind: "perp_rev", neighbors: "cars",   side: "R", hazards: 0 },
    { no: 7,  tier: "중급", kind: "perp_fwd", neighbors: "cars",   side: "R", hazards: 0 },
    { no: 8,  tier: "중급", kind: "perp_rev", neighbors: "cars",   side: "R", hazards: 1, hazType: "walker" },
    { no: 9,  tier: "중급", kind: "parallel", neighbors: "cars",   side: "R", hazards: 0 },
    { no: 10, tier: "중급", kind: "angled",   neighbors: "cars",   side: "R", hazards: 0 },
    { no: 11, tier: "고급", kind: "perp_rev", neighbors: "cars",   side: "L", hazards: 1 },
    { no: 12, tier: "고급", kind: "perp_rev", neighbors: "pillar", side: "R", hazards: 1, hazType: "child", slotW: 2.3 },
    { no: 13, tier: "고급", kind: "perp_fwd", neighbors: "pillar", side: "R", hazards: 1, slotW: 2.5 },
    { no: 14, tier: "고급", kind: "parallel", neighbors: "cars",   side: "R", hazards: 1, hazType: "cart" },
    { no: 15, tier: "고급", kind: "perp_rev", neighbors: "pillar", side: "L", hazards: 2, lane: 5.5, slotW: 2.3, boss: true },
  ];
  function stageTitle(st) {
    const bits = [KINDS[st.kind]];
    if (st.side === "L") bits.push(st.neighbors === "pillar" ? "왼쪽 기둥 칸" : "왼쪽 칸");
    bits.push(st.kind === "parallel" ? (st.neighbors === "none" ? "앞뒤 차 없음" : (st.tier === "고급" ? "좁은 틈" : "앞뒤 차")) : NEIGH[st.neighbors]);
    if (st.lane) bits.push(`차로 ${st.lane} m`);
    if (st.hazards) bits.push(st.hazards > 1 ? `돌발 ${st.hazards}회` : "돌발");
    return (st.no ? `${st.no}. ` : "") + `[${st.tier}] ` + bits.join(", ");
  }

  // 코칭 문장: {R}/{L} 는 핸들 방향(왼쪽 칸이면 뒤집힘). 깜빡이 말은 고정(왼쪽=전진·오른쪽=후진).
  // cond = 이 단계를 떠나는 조건: X 공식 자리 도달(뒷차축 x) · R/F 가상 기어 R/D · > 핸들 {R} 400°↑ · < 핸들 {L} 400°↑ · M 0.5 m 움직임 · Z 핸들 가운데 + 칸과 15° 안 · T 33° 돎 · W 여기서 반대로 끝까지 꺾어 후진하면 칸 가운데(turnErr) · B 1.8 m 뒤로 · D 칸과 42° 넘음 · E 마지막(칸 안에 들어오면 끝)
  // 첫 단계는 늘 '비상등 켜고 D 로 다가가 자리 잡기' — 주차 전 비상등은 뒤차에 알리는 기본 예절
  // 코칭 표(PM 2026-10-27 "글자 극단적으로 줄여": 코치 ≤ 22자 · 연습 ≤ 24자 · 완료 이름 ≤ 8자, tests/ui-copy-lint.mjs 가 막는다) = Kotlin Scenario.COACH
  // 한 동작 = 한 문장(PM 2026-12-24 문구 정리): 화면 · 음성 · 시연이 모두 이 문장을 쓴다. [문장, 조건, 완료 이름]
  const COACH = {
    perp_rev: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["핸들을 {L} 끝까지 돌려요", "<", "핸들 끝까지"], ["브레이크를 떼고 천천히 앞으로 가요", "M", "전진"], ["뒷바퀴가 초록 선에 오면 멈춰요", "W", "비스듬히"], ["브레이크를 밟은 채 R에 넣어요", "R", "R"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 반대로"], ["브레이크를 떼고 천천히 후진해요", "M", "후진"], ["천천히 들어가요", "Z", "핸들 가운데로"], ["주차선 안까지 곧게 들어가요", "E", "들어가기"]],
    perp_fwd: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["브레이크를 떼고 천천히 앞으로 가요", "M", "전진"], ["천천히 들어가요", "Z", "핸들 가운데로"], ["주차선 안까지 곧게 들어가요", "E", "들어가기"]],
    perp_fwd_tight: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["차가 30도쯤 돌면 멈춰요", "T", "30도"], ["브레이크를 밟은 채 R에 넣어요", "R", "R"], ["핸들을 {L} 끝까지 돌려요", "<", "핸들 반대로"], ["2 m쯤 뒤로 빼요", "B", "한 번 빼기"], ["브레이크를 밟은 채 D에 넣어요", "F", "D"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["천천히 들어가요", "Z", "핸들 가운데로"], ["주차선 안까지 곧게 들어가요", "E", "들어가기"]],
    parallel: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["브레이크를 밟은 채 R에 넣어요", "R", "R"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["브레이크를 떼고 천천히 후진해요", "M", "후진"], ["차가 45도쯤 돌면 멈춰요", "D", "45도"], ["핸들을 {L} 끝까지 돌려요", "<", "핸들 반대로"], ["연석과 나란해지면 멈춰요", "E", "나란히"]],
    parallel_none: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["브레이크를 밟은 채 R에 넣어요", "R", "R"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["브레이크를 떼고 천천히 후진해요", "M", "후진"], ["차가 45도쯤 돌면 멈춰요", "D", "45도"], ["핸들을 {L} 끝까지 돌려요", "<", "핸들 반대로"], ["연석과 나란해지면 멈춰요", "E", "나란히"]],
    angled: [["앞 범퍼가 초록 선에 오면 멈춰요", "X", "자리 잡기"], ["핸들을 {R} 끝까지 돌려요", ">", "핸들 끝까지"], ["브레이크를 떼고 천천히 앞으로 가요", "M", "전진"], ["천천히 들어가요", "Z", "핸들 가운데로"], ["주차선 안까지 곧게 들어가요", "E", "들어가기"]],
  };
  const FLIP = { ">": "<", "<": ">" };

  const CAR_COLORS = ["#e8e8ea", "#c9ccd2", "#2b2d33", "#6b6f78", "#3d5a99", "#8a2b2b", "#d8d2c2", "#4a5d4f"];
  /** 난이도별 흔들기 폭: 시작 위치(m)·각(°)·옆 차 위치(m). 고급일수록 '공식 자리'에서 멀다. */
  const JITTER = { "초급": { x: 0.15, y: 0.1, h: 2, nb: 0.12 }, "중급": { x: 0.25, y: 0.15, h: 3, nb: 0.15 }, "고급": { x: 0.4, y: 0.2, h: 4, nb: 0.15 } };

  /** 후면(PM 2026-12-28 "오른쪽에 붙여서 가다가 왼쪽으로 비스듬히, 뒷바퀴가 선쯤 오면 후진"): 옆 차와 띄우는 거리 · 앞 벽 여유 · 가장 작은 각 */
  const REV = { side: 0.8, front: 0.4, min: 30 };
  /** 이 자세에서 칸 쪽으로 끝까지 꺾어 후진하면 칸 가운데에서 얼마나 벗어나나(m, 음수 = 더 가야 한다). 핸들을 일찍 · 늦게 꺾었어도 이 값이 0 인 데서 서면 가운데로 들어간다 */
  function turnErr(spec, sc, q) { const s = sc.slot.c[1] < 0 ? 1 : -1; return q.x - sc.slot.c[0] - minR(spec) * (1 - Math.sin(q.h * s)); }
  /** 지금 자세에서 칸 반대쪽으로 끝까지 꺾고 나아가면 설 자리(뒷차축) = 초록 선 */
  function turnStop(spec, sc, q) { const s = sc.slot.c[1] < 0 ? 1 : -1, R = minR(spec), h0 = q.h * s, a = Math.asin(Math.max(-1, Math.min(1, (R - (q.x - sc.slot.c[0]) + R * Math.sin(h0)) / (2 * R)))); return { x: sc.slot.c[0] + R * (1 - Math.sin(a)), y: q.y + s * R * (Math.cos(h0) - Math.cos(a)), h: a * s }; }

  /** 스테이지/자유 옵션 → 시나리오. opt: {kind, tier, neighbors, side, hazards, hazType?, lane?, no?}
   *  seed 를 주면 매번 다른 상황(시작 자세·옆 차 위치·색·지하/지상). 없으면 정본 자리(테스트·공식 검증 기준). */
  function build(spec, opt, seed, flags) {
    const T = TIERS[opt.tier], SW = opt.slotW || T.slotW, SL = T.slotL, R = minR(spec), ro = spec.rearOverhang;
    const rng = seed === undefined || seed === null ? () => 0.5 : lcg(seed), J = JITTER[opt.tier], rnd = (a) => (rng() - 0.5) * 2 * a;
    const env = seed === undefined || seed === null ? "underground" : envOf(rng(), opt.tier);
    const colorOf = () => CAR_COLORS[Math.floor(rng() * CAR_COLORS.length) % CAR_COLORS.length];
    const modelOf = () => MODELS[Math.floor(rng() * MODELS.length) % MODELS.length];
    const lane = opt.lane || (opt.kind === "angled" ? T.aLane : (opt.kind === "perp_fwd" && opt.neighbors !== "none" ? Math.max(T.lane, 6.5) : T.lane));
    const obs = [], marks = []; let slot, start, forward = false, coachKey = opt.kind, formulaX = 0, swing = PI / 4;
    // 옆 차 = 현대차 셋 중 하나, 실제 치수(아반떼 4.77×1.86 · 그랜저 5.05×1.88 · 투싼 4.64×1.87). 평행 앞뒤 차는 차 길이와 무관하게 틈이 같도록 범퍼 선 기준으로 놓는다.
    const car = (c, h, label, bumperAt) => { const u = [Math.cos(h), Math.sin(h)], v = [-Math.sin(h), Math.cos(h)], dl0 = opt.kind === "parallel" ? rnd(0) : rnd(J.nb * 1.6), dw = rnd(J.nb * 0.6);
      const color = colorOf(), model = modelOf(), M = SPECS[model], hx = M.length / 2, hy = M.width / 2, room = Math.max(0, SL / 2 - hx - 0.06), dl = Math.max(-room, Math.min(room, dl0)), shift = bumperAt ? bumperAt * hx : 0;
      return { b: obb([c[0] + u[0] * (dl + shift) + v[0] * dw, c[1] + u[1] * (dl + shift) + v[1] * dw], h, hx, hy), label, car: true, color, model }; };
    if (opt.kind === "perp_rev" || opt.kind === "perp_fwd") {
      forward = opt.kind === "perp_fwd";
      if (forward && opt.neighbors !== "none") coachKey = "perp_fwd_tight";
      slot = obb([0, -SL / 2], PI / 2, SL / 2, SW / 2);
      const pillarSide = forward ? -1 : 1, hasPillar = opt.neighbors === "pillar", off = k => hasPillar && Math.sign(k) === pillarSide ? pillarSide : 0;   // 기둥 자리 1 m 만큼 그쪽 칸은 선과 차가 같이 밀린다(PM 2026-12-27 "일부 차가 밖으로")
      for (const k of [-2, -1, 1, 2]) marks.push(obb([k * SW + off(k), -SL / 2], PI / 2, SL / 2, SW / 2));
      obs.push({ b: obb([0, -SL - (T.backGap || 0.4)], 0, 9, 0.25), label: "벽", car: false });   // 뒤 벽 거리는 난이도별(PM 2026-10-27 "쉬운 난이도는 넓혀야")
      obs.push({ b: obb([0, lane + 0.3], 0, 12, 0.3), label: "벽", car: false });
      // 기둥은 입구 모서리. 후면은 회전 안쪽(오른쪽), 전면은 접근 쪽(왼쪽) — 전면에서 바깥쪽 기둥은 한 번에 들어갈 수 없는 기하.
      if (hasPillar) obs.push({ b: obb([pillarSide * (SW / 2 + 0.5), -0.5], 0, 0.3, 0.3), label: "기둥", car: false });
      if (opt.neighbors !== "none") {
        obs.push(car([-SW + off(-1), -SL / 2], PI / 2, "옆 차"));
        obs.push(car([SW + off(1), -SL / 2], PI / 2, "옆 차"));
        if (seed !== undefined && seed !== null) for (const k of [-2, 2]) if (rng() < 0.7) obs.push(car([k * SW + off(k), -SL / 2], PI / 2, "옆 차"));
      }
      // 전면에 옆 차가 있으면 반대쪽(먼 벽 쪽)으로 붙여서 시작한다 — 연수 공식 '전면주차는 바깥쪽으로 최대한 붙여서'
      const y0 = forward ? lane / 2 + 0.2 + (opt.neighbors !== "none" ? 0.7 : 0) : REV.side + spec.width / 2;
      // 후면: 옆 차와 0.8 m 띄워 곧게 가다가 칸 반대쪽으로 끝까지 꺾어 swing 만큼 비스듬히 나간 뒤, 칸 쪽으로 끝까지 꺾어 후진한다.
      // swing 은 섰을 때 뒷차축이 칸 앞쪽 선에 오는 각(R(1 − sin a) = 칸 폭 / 2). 앞이 벽에 0.4 m 안으로 가까워지는 좁은 통로에서는 그만큼 덜 꺾는다(뒷차축은 선을 조금 지난다).
      if (!forward) { swing = Math.asin(1 - SW / 2 / R); const f = spec.wheelbase + frontOverhang(spec); while (swing > rad(REV.min) && y0 + R * (1 - Math.cos(swing)) + f * Math.sin(swing) + spec.width / 2 * Math.cos(swing) > lane - REV.front) swing -= rad(0.5); }
      // 전면: 뒷차축이 칸 중심선에서 R 뒤에 있을 때 가득 꺾으면 정렬(옆 차 없을 때). 그 1 m 전에서 시작. 옆 차가 있으면 더 지나쳐서 꺾고 한 번 뺀다.
      // 공식대로라면 핸들을 끝까지 돌리는 뒷차축 x: 후면 = R(1 − 2 sin swing), 전면(옆 차 없음) = −R, 전면(옆 차) = −R + 2.5(지나쳐서 꺾고 한 번 뺀다)
      formulaX = forward ? (opt.neighbors === "none" ? -R : -R + 2.5) : R * (1 - 2 * Math.sin(swing));
      // 시작은 그보다 APPROACH 만큼 앞(x 작은 쪽): 칸이 앞에 보이는 자리에서 D 로 다가가 자리를 잡는다
      start = { x: formulaX - APPROACH, y: y0, h: 0 };
    } else if (opt.kind === "parallel") {
      const gap = spec.length + T.gapExtra, W = 2.3, cy = -W / 2;                 // 평행 칸 폭 2.3(법정 2.0 + 연석 여유)
      slot = obb([0, cy], 0, gap / 2, W / 2);
      obs.push({ b: obb([0, -W - 0.15], 0, 12, 0.15), label: "연석", car: false });
      if (opt.neighbors !== "none") { obs.push(car([gap / 2 + 0.1, cy], 0, "앞차", 1)); obs.push(car([-(gap / 2 + 0.1), cy], 0, "뒤차", -1)); }
      else coachKey = "parallel_none";
      // 45° 두 번 꺾는 공식: 옆으로 2·R(1−cos45°) 만큼 들어간다 → 시작 y 를 거기에 맞춘다. 뒷차축 = 앞차 뒷범퍼 선(= 칸 앞 끝).
      formulaX = gap / 2;
      start = { x: formulaX - APPROACH, y: cy + 2 * R * (1 - Math.cos(PI / 4)), h: 0 };
    } else { // angled 45°, 전진 진입
      forward = true;
      const h = -PI / 4, u = [Math.cos(h), Math.sin(h)], cy = -(SL / 2 + SW / 2) * Math.SQRT1_2;   // 칸 윗 모서리가 y=0 (차로 가장자리)
      slot = obb([0, cy], h, SL / 2, SW / 2);
      const pitch = SW * Math.SQRT2;
      for (const k of [-2, -1, 1, 2]) marks.push(obb([k * pitch, cy], h, SL / 2, SW / 2));
      if (opt.neighbors !== "none") { obs.push(car([-pitch, cy], h, "옆 차")); obs.push(car([pitch, cy], h, "옆 차")); if (seed !== undefined && seed !== null) for (const k of [-2, 2]) if (rng() < 0.7) obs.push(car([k * pitch, cy], h, "옆 차")); }
      obs.push({ b: obb([0, cy - (SL / 2) * Math.SQRT1_2 - SW / 2 * Math.SQRT1_2 - (T.backGap || 0.3)], 0, 14, 0.25), label: "벽", car: false });
      obs.push({ b: obb([0, lane + 0.3], 0, 14, 0.3), label: "벽", car: false });
      // 45° 가득 꺾으면 y 가 R(1−cos45°) 내려가고 x 가 R·sin45° 나아간다. 그 끝이 칸 축 위에 오도록 꺾는 점을 잡고 1 m 전에서 시작.
      const y0 = lane / 2 + 0.2, yEnd = y0 - R * (1 - Math.SQRT1_2);
      const sAxis = -(yEnd - cy) / Math.SQRT1_2, xEnd = sAxis * Math.SQRT1_2;     // 칸 축 위 점 (cx=0 기준)
      formulaX = xEnd - R * Math.SQRT1_2;
      start = { x: formulaX - APPROACH, y: y0, h: 0 };
    }
    if (seed !== undefined && seed !== null) { const dx = rnd(J.x), dy = rnd(J.y), dh = rad(rnd(opt.kind === "parallel" ? Math.min(J.h, 1.5) : opt.kind === "perp_rev" ? Math.min(J.h, 1) /* 옆 차 가까이 곧게 지나간다 */ : J.h)); if (!(flags && flags.noStartJitter)) start = { x: start.x + dx, y: start.y + dy, h: start.h + dh }; }
    // 멈출 자리는 실제 시작 자세에 맞춘다(PM 2026-12-25 "가운데에 잘 댔는지"): 2~4° 비스듬히 다가가면 정해진 자리에서는 30 cm 넘게 치우쳤다. 그 각에서 끝까지 꺾은 원이 칸 가운데로 끝나는 x. h = 0 이면 위 공식 그대로
    { const h = start.h, t = Math.tan(h), cy = slot.c[1], yAt = x => start.y + (x - start.x) * t;
      if (opt.kind === "angled") formulaX = (cy - 2 * R * Math.SQRT1_2 - R * Math.sin(h) + R * Math.cos(h) - start.y + start.x * t) / (1 + t);
      else if (opt.kind === "parallel") { const x0 = formulaX; for (let i = 0; i < 4; i++) { swing = Math.acos(Math.max(0.6, Math.min(0.8, (Math.cos(h) + 1 - (yAt(formulaX) - cy) / R) / 2))); formulaX = x0 + 2 * R * (Math.sin(swing) - Math.SQRT1_2) - R * Math.sin(h); } }
      else formulaX += (opt.kind === "perp_rev" ? R : -R) * Math.sin(h); }
    // 고급은 자리가 좁아 2 m 를 못 물러나고 나란해지기 전에 뒤차에 닿는다: 지킬 수 있는 문장으로(외부 평가 15차)
    const HARD = opt.tier !== "고급" ? {} : coachKey === "perp_fwd_tight" ? { B: "브레이크를 떼고 천천히 후진해요" } : coachKey === "parallel" ? { E: "뒤차에 가까워지면 멈춰요" } : {};
    let coach = COACH[coachKey].map(([t, c, o]) => [HARD[c] || t, c, HARD[c] || t, o]);   // [문장, 조건, 음성(같은 문장), 완료 이름] — Kotlin CoachStep 과 같다
    const flipSide = opt.side === "L";
    if (flipSide) { slot = mirrorObb(slot); obs.forEach(o => o.b = mirrorObb(o.b)); for (let i = 0; i < marks.length; i++) marks[i] = mirrorObb(marks[i]);
      start = { x: start.x, y: -start.y, h: -start.h }; coach = coach.map(([t, c, g, o]) => [t, FLIP[c] || c, g, o]); }
    const Rw = flipSide ? "왼쪽" : "오른쪽", Lw = flipSide ? "오른쪽" : "왼쪽";
    const rl = x => x.replace(/\{R\}/g, Rw).replace(/\{L\}/g, Lw); coach = coach.map(([t, c, g, o]) => [rl(t), c, rl(g), o]);
    const walls = obs.filter(o => o.b.hx > 5), rest = [slot, ...obs.filter(o => o.b.hx <= 5).map(o => o.b), ...marks, body(spec, start), body(spec, { x: formulaX, y: start.y, h: 0 })]; if (opt.kind === "perp_rev") rest.push(body(spec, turnStop(spec, { slot }, { x: formulaX, y: start.y, h: start.h })));
    const bb = bboxOf(rest, 0.4);
    if (walls.length) { let y0 = bb.c[1] - bb.hy, y1 = bb.c[1] + bb.hy; walls.forEach(w => corners(w.b).forEach(p => { y0 = Math.min(y0, p[1]); y1 = Math.max(y1, p[1]); })); bb.c = [bb.c[0], (y0 + y1) / 2]; bb.hy = (y1 - y0) / 2 + 0.2; }
    return { title: opt.title || stageTitle(opt), kind: opt.kind, tier: opt.tier, forward, slot, obs, marks, start, coach,
      tol: T.tol, hazards: opt.hazards || 0, hazType: opt.hazType || null, bounds: bb, tierNote: T.note, env, seed: seed ?? null, lane, formulaX, swing, approach: APPROACH, room: T.room || 1.5 };
  }
  /** 두 상자가 맞닿은 자리(결과의 빨간 점): 서로의 안에 든 꼭짓점들의 가운데. 꼭짓점이 없으면 두 가운데 사이. 앱 OBB.touchPoint 와 같다 */
  function touchPoint(a, b) { const ps = [...corners(a).filter(p => distPoint(b, p) < 0.02), ...corners(b).filter(p => distPoint(a, p) < 0.02)]; if (!ps.length) ps.push(a.c, b.c); return [0, 1].map(k => ps.reduce((q, p) => q + p[k], 0) / ps.length); }
  function collides(sc, b) { const o = sc.obs.find(o => intersects(o.b, b)); if (o) return o;
    // 연습 구역(화면 범위 + 1.5 m) 밖도 막는다 — 끝없이 후진해 사라지지 않게
    const B = sc.bounds; if (!inside(b, obb(B.c, 0, B.hx + (sc.room || 1.5), B.hy + (sc.room || 1.5)))) return { label: "구역 끝", car: false }; return null; }
  /** 끝났을 때 차 앞머리가 향할 쪽과의 차(0~180°). 전면은 칸 안쪽, 후면은 칸 바깥쪽이라 거꾸로 들어가면 180°다(8차 평가: 후면 주차인데 앞으로 들어가도 쏙!이 나왔다) */
  function headingDiff(sc, h) { const f = sc.kind === "perp_fwd" ? sc.slot.h + PI : sc.slot.h, dh = ((h - f) % (2 * PI) + 2 * PI) % (2 * PI); return Math.min(dh, 2 * PI - dh); }
  function parked(sc, b, h) { return headingDiff(sc, h) < rad(sc.tol) && inside(b, obb(sc.slot.c, sc.slot.h, sc.slot.hx + 0.3, sc.slot.hy + 0.15)); }

  /** 칸 가운데에서 옆으로(m) · 비스듬한 각(rad). 20 cm · 4도 (평행은 30 cm · 6도, 앞뒤 차가 있으면 다시 맞추다 닿기 쉬워 칸 안이면 된다) 안이면 잘 들어간 것, 아니면 한 번 더 맞추게 한다 */
  function offSide(sc, q) { return Math.abs((q.x - sc.slot.c[0]) * -Math.sin(sc.slot.h) + (q.y - sc.slot.c[1]) * Math.cos(sc.slot.h)); }
  function fitOk(sc, q, k = 1) { if (sc.kind === "parallel") k *= sc.obs.some(o => o.car) ? 9 : 1.5; return offSide(sc, q) <= 0.2 * k && headingDiff(sc, q.h) <= rad(4) * k; }

  // ---- 길 찾기: 지금 자세에서 칸까지. 핸들은 왼쪽 끝 · 가운데 · 오른쪽 끝, 기어는 D · R 만(문장으로 말할 수 있는 동작) ----
  const PLAN = { ds: 0.3, xy: 0.25, h: PI / 36, steer: 1.2, gear: 1.5, short: 2, late: 0.4, max: 40000, pad: 0.1 };
  /** [{ gear, steer: -1|0|1, len }] · 길이 없으면 null (Kotlin Planner 와 같다) */
  function plan(spec, sc, pose, gear, steer, tight, ban, fine) {   // fine = 가운데 12 cm · 3도 안까지. ban = 방금 닿은 쪽 기어: 첫 움직임은 반대쪽으로 떼어 놓는다
    const ds = tight ? 0.2 : PLAN.ds, pad = tight ? 0.03 : PLAN.pad, xy = tight ? 0.15 : PLAN.xy;   // tight = 넉넉한 길이 없을 때 한 번 더 촘촘히
    const s0 = steer > 270 ? 1 : steer < -270 ? -1 : 0, c = sc.slot, padded = (q, p = pad) => { const b = body(spec, q); return obb(b.c, b.h, b.hx + p, b.hy + p); };
    // 충돌은 collides 와 같은 분리축 검사. 장애물 쪽 값은 미리 구해 둔다
    const pre = sc.obs.map(o => ({ c: o.b.c, u: [Math.cos(o.b.h), Math.sin(o.b.h)], hx: o.b.hx, hy: o.b.hy })), B = sc.bounds, bx = B.hx + (sc.room || 1.5), by = B.hy + (sc.room || 1.5);
    const free = b => { const cs = Math.cos(b.h), sn = Math.sin(b.h); if (Math.abs(b.c[0] - B.c[0]) + Math.abs(cs) * b.hx + Math.abs(sn) * b.hy > bx || Math.abs(b.c[1] - B.c[1]) + Math.abs(sn) * b.hx + Math.abs(cs) * b.hy > by) return false;
      for (const o of pre) { const dx = b.c[0] - o.c[0], dy = b.c[1] - o.c[1], k = Math.abs(cs * o.u[0] + sn * o.u[1]), z = Math.abs(sn * o.u[0] - cs * o.u[1]);
        if (Math.abs(dx * o.u[0] + dy * o.u[1]) > o.hx + b.hx * k + b.hy * z || Math.abs(dy * o.u[0] - dx * o.u[1]) > o.hy + b.hx * z + b.hy * k || Math.abs(dx * cs + dy * sn) > b.hx + o.hx * k + o.hy * z || Math.abs(dy * cs - dx * sn) > b.hy + o.hx * z + o.hy * k) continue; return false; } return true; };
    const aim = spec.wheelbase / 2, goal = q => fine ? parked(sc, body(spec, q), q.h) && fitOk(sc, q, 0.65) : tight ? parked(sc, body(spec, q), q.h) : headingDiff(sc, q.h) < rad(Math.min(3.5, sc.tol * 0.6)) && inside(body(spec, q), obb(c.c, c.h, c.hx + 0.1, Math.max(c.hy + 0.05, spec.width / 2 + 0.2)));
    const est = q => Math.max(0, Math.hypot(q.x + aim * Math.cos(q.h) - c.c[0], q.y + aim * Math.sin(q.h) - c.c[1]) - 0.6) + headingDiff(sc, q.h) * 2.5;
    const key = (q, g, k) => (((Math.round(q.x / xy) + 500) * 1000 + Math.round(q.y / xy) + 500) * 100 + Math.round((((q.h % (2 * PI)) + 2 * PI) % (2 * PI)) / PLAN.h)) * 10 + (g > 0 ? 3 : 0) + k + 1;
    const open = [], push = n => { let i = open.push(n) - 1; while (i > 0) { const p = (i - 1) >> 1; if (open[p].f <= open[i].f) break; [open[p], open[i]] = [open[i], open[p]]; i = p; } };
    const pop = () => { const t = open[0], l = open.pop(); if (open.length) { open[0] = l; let i = 0; for (;;) { let a = 2 * i + 1, m = i; if (a < open.length && open[a].f < open[m].f) m = a; if (a + 1 < open.length && open[a + 1].f < open[m].f) m = a + 1; if (m === i) break; [open[m], open[i]] = [open[i], open[m]]; i = m; } } return t; };
    const pad0 = free(padded(pose, 0.04)) ? 0.04 : 0;   // 돌아 나갈 때 모서리가 스치지 않게
    // 늦게 서도(약 1초) 닿지 않는 자리에서만 멈추게 한다: 그 움직임을 ext 만큼 더 가도 비어 있어야 한다
    const ext = tight === 2 ? 0 : tight ? PLAN.late * 0.6 : PLAN.late, late = a => { if (!ext) return true; if (a.late === undefined) { let q = a.q; a.late = true; for (let i = 0; i < 2 && a.late; i++) { q = step(spec, q, a.k * spec.maxSteer, a.g, ext / 2); a.late = free(body(spec, q)); } } return a.late; };
    const seen = new Set(); push({ q: pose, g: gear === "R" ? -1 : 1, k: s0, d: 0, run: 9, cost: 0, f: est(pose), up: null });
    for (let n = 0; open.length && n < PLAN.max;) { const a = pop(), id = key(a.q, a.g, a.k); if (!a.end) { if (seen.has(id)) continue; seen.add(id); n++; }
      const at = a.end || a.up && goal(a.q) && late(a), pen = at && !a.end ? (a.k ? PLAN.short : 0) + (a.run < 0.8 ? PLAN.short : 0) : 0;   // 핸들을 돌린 채 · 짧게 가서 끝나는 길은 조금만 늦게 서도 지나친다: 벌점을 붙여 다시 줄 세운다
      if (pen) push({ ...a, end: true, f: a.cost + pen + est(a.q) * 2 });
      else if (at) { const out = []; for (let x = a; x.up; x = x.up) { const h = out[0]; if (h && h.g === x.g && h.steer === x.k) h.len += ds; else out.unshift({ g: x.g, gear: x.g > 0 ? "D" : "R", steer: x.k, len: ds }); } return out; }
      for (const g of [1, -1]) for (const k of [0, 1, -1]) { if (ban && !a.up && (g > 0) === (ban === "D")) continue; let q = a.q, ok = a.up || free(body(spec, step(spec, q, k * spec.maxSteer, g, 0.02))) && free(body(spec, step(spec, q, k * spec.maxSteer, g, 0.05)));   // 붙어 서 있으면 떼자마자 모서리가 스친다
        for (let i = 0; i < 2 && ok; i++) { q = step(spec, q, k * spec.maxSteer, g, ds / 2); ok = free(padded(q, a.d < 0.7 ? pad0 : pad)); }
        if (!ok) continue; const turn = k !== a.k || g !== a.g; if (turn && a.up && !late(a)) continue; const cost = a.cost + ds + (k !== a.k ? PLAN.steer : 0) + (g !== a.g ? PLAN.gear : 0) + (turn && a.run < 0.8 ? PLAN.short : 0); push({ q, g, k, d: a.d + ds, run: turn ? ds : a.run + ds, cost, f: cost + est(q) * 2 /* 두 배 = 조금 덜 좋은 길이라도 빨리 찾는다(1초 넘게 멈추던 것) */, up: a }); } }
    return tight === 2 || fine && tight ? null : plan(spec, sc, pose, gear, steer, tight ? 2 : 1, ban, fine); }

  /** 이 길대로 가면 부딪히지 않고 칸에 들어가나 */
  function planOk(spec, sc, pose, segs, fine) { let q = pose, run = 0;
    const near = b => sc.obs.some(o => intersects(o.b, obb(b.c, b.h, b.hx + 0.05, b.hy + 0.05)));
    const tightStart = near(body(spec, pose));   // 이미 붙어 서 있으면 처음 0.3 m 는 닿지만 않으면 된다
    for (const g of segs) { const s = g.steer * spec.maxSteer, dir = g.gear === "D" ? 1 : -1;
      for (let d = 0, h; d < g.len - 1e-6; d += h) { h = Math.min(run < 0.06 ? 0.02 : run < 0.3 ? 0.05 : 0.15, g.len - d); q = step(spec, q, s, dir, h); run += h; const b = body(spec, q); if (collides(sc, b) || (run > 0.3 || !tightStart) && near(b)) return false; if (parked(sc, b, q.h) && (!fine || fitOk(sc, q))) return true; }
      let e = q; for (let i = 0; i < 2; i++) { e = step(spec, e, s, dir, 0.15); if (collides(sc, body(spec, e))) return false; } }   // 끝에서 늦게 서도(0.3 m) 닿지 않아야 한다
    return false; }

  // ---- 엔진 (Kotlin GameEngine 과 같은 규칙) ----
  // 입력: {steer, signal: "OFF"|"LEFT"|"RIGHT", brake(true/false 또는 밟은 깊이 0~1), gearP, hazardLights}.
  // 실차 규칙(PM 2026-10-25): ① 가상 기어 D·R 은 브레이크를 밟고 있어야 들어간다(N 은 언제나) ② 카메라·가이드라인은 들어간 기어를 따른다
  // ③ 브레이크를 살살 밟으면 느리게 간다(깊이 60% 부터 정지 — 실차 SDK 는 밟음/뗌만 주므로 실차는 0/1) ④ 들어온 뒤 브레이크 밟고 N(레버 OFF) 이어야 끝.
  // 규칙(PM 2026-10-25): 오토 차 주차처럼 '브레이크를 밟은 채 시작 → 깜빡이로 방향(왼쪽 D 전진·오른쪽 R 후진) → 브레이크를 떼면 크리핑 속도(0.6 m/s)로 움직이고, 밟으면 선다'. 가속 페달 없음.
  // 브레이크를 한 번 밟기 전에는 깜빡이를 올려도 움직이지 않는다(실차에서 P 를 빼려면 브레이크를 밟아야 하는 것과 같다).
  /** 환경: 지하 60% · 지상 40%. 고급은 지상 몫을 지상 20 · 밤 12 · 비 8 로 나눈다(카메라 선 읽기가 진짜 어려운 상황) */
  function envOf(r, tier) { if (r < 0.6) return "underground"; if (tier !== "고급") return "outdoor"; return r < 0.8 ? "outdoor" : r < 0.92 ? "night" : "rain"; }
  const ENV_LABEL = { underground: "지하", outdoor: "지상", night: "지상, 밤", rain: "지상, 비" };
  /** 조사 이/가: 마지막 글자에 받침이 있으면 '이', 없으면 '가' (보행자가 · 아이가 · 쇼핑카트가) */
  const ga = w => w + ((w.charCodeAt(w.length - 1) - 0xAC00) % 28 ? "이" : "가");
  const brakeDepth = b => typeof b === "number" ? Math.max(0, Math.min(1, b)) : (b ? 1 : 0);
  const BRAKE_STOP = 0.6;   // 이 깊이부터 완전 정지
  const START_HINT = "비상등을 켜 보세요";   // 출발 순서는 화면(firstHint)이 하나씩 보인다
  const GEAR_HINT = "기어를 P에 두면 계속할 수 있어요";
  // 깜빡이 레버 = 가상 기어(PM 2026-10-27, 컬럼 레버와 같은 방향): 레버 위(오른쪽 깜빡이) = D 전진 · 아래(왼쪽) = R 후진 · 가운데 = N. 종전(10-25) 왼쪽 = D 는 뒤집었다.
  const sigOfGear = g => g === "D" ? "RIGHT" : g === "R" ? "LEFT" : "OFF";
  // LCG(Kotlin Lcg 와 같은 상수). 첫 값은 작은 seed 에서 늘 0.24~0.3 이라(지하만 나옴) 한 번 버리고 시작한다(워밍업, Kotlin 도 같다)
  function lcg(seed) { let s = (seed >>> 0) || 1; s = (s * 1664525 + 1013904223) >>> 0; return () => (s = (s * 1664525 + 1013904223) >>> 0) / 4294967296; }
  const REST = "5분이 지났어요. 멈춰서 쉬어요";
  class Engine {
    constructor(spec, sc, seed) { this.spec = spec; this.speed = 0.45; this.limit = 300; this.seed = seed || 7; this.load(sc); }
    load(sc) { this.sc = sc; this.reset(); }
    reset() {
      const S = this; S.pose = { ...S.sc.start }; S.phase = "READY"; S.hits = 0; S.hitAt = []; S.elapsed = 0; S.rest = -1; S.trace = []; S.coach = 0; S.stepAt = 0; S.stepTrav = 0; S.over = false; S.met = false; S.told = ""; S.rec = null; S.lost = false; S.replans = 0; S.tried = []; S.refits = 0; S.clock = 0; S.cue = -1; S.halt = S.haltBy = ""; S.haltTill = Infinity; S.hdMin = 9;
      S.hint = S.sc.coach[0][0]; S.lastV = 0; S.rampV = 0; S.lastReverse = false; S.travelled = 0;
      S.hazard = null; S.hazStats = { total: 0, hit: 0, avoided: 0, missed: 0 }; S.touch = null; S.rng = lcg(S.seed);
      S.firstLock = null; S.dirChanges = 0; S.steerFlips = 0; S._lastDir = 0; S._lastSteerSign = 0;
      S.started = false; S.hint = START_HINT; S.hazLightsEver = false; S.hazLightsBeforeLock = false;
      S.gear = "N"; S.gearRefused = false; S.inSlot = false; S.brakeD = 1; if (S.autoPark === undefined) S.autoPark = true;   // 화면이 끈다(사람은 P 로 끝)
      const types = Object.keys(HAZ_TYPES);
      S.hazPlan = []; for (let i = 0; i < (S.sc.hazards || 0); i++) S.hazPlan.push({ at: 1.2 + S.rng() * 1.3 + i * 2.2, type: S.sc.hazType || types[Math.floor(S.rng() * types.length)] });
    }
    blocked(q, r) { return this.sc.obs.some(o => distPoint(o.b, q) < r + 0.4); }   // 몸·카트 폭까지 여유(벽에 반쯤 묻혀 보이던 것)
    spawnHazard(plan, v) {
      const H = HAZ_TYPES[plan.type], rev = v < 0, p = this.pose, dir = rev ? -1 : 1;
      const fwd = [Math.cos(p.h) * dir, Math.sin(p.h) * dir], nrm = [-Math.sin(p.h), Math.cos(p.h)], side = this.rng() < 0.5 ? 1 : -1;
      const bp = bumper(this.spec, p, rev), o = [bp[0] + fwd[0] * H.ahead, bp[1] + fwd[1] * H.ahead];
      // 시작점이 벽·차 안이면 길 쪽으로 당긴다(양쪽 중 더 멀리서 나올 수 있는 쪽) — 사람·카트가 벽이나 차에서 나오던 것(2026-10-28)
      const free = s => { for (let l = H.lat; l >= 0.6; l -= 0.1) { const q = [o[0] + nrm[0] * l * s, o[1] + nrm[1] * l * s]; if (!this.blocked(q, H.r)) return l; } return 0.6; };
      const la = free(side), lb = free(-side), sd = lb > la ? -side : side, lat = Math.max(la, lb);
      this.hazard = { type: plan.type, ...H, lat, side: sd, pos: [o[0] + nrm[0] * lat * sd, o[1] + nrm[1] * lat * sd], vel: [-nrm[0] * H.speed * sd, -nrm[1] * H.speed * sd],
        origin: o, nrm, pauseLeft: H.pause, life: (2 * lat + 1.0) / H.speed + H.pause, wasStopped: false, halted: false, bowT: 0, hitT: -1, away: [0, 0] };
      this.hazStats.total++; this.hint = `${H.emoji} ${H.label}! 멈춰요`; this.flash = H.label;
    }
    /** 밟음/뗌 브레이크(실차 신호)의 속도: 밟으면 바로 정지, 떼면 크리핑까지 서서히(시정수 1초) — GameEngine.ramp 와 같다 */
    ramp(target, dt) {
      const S = this, r = S.rampV || 0;
      if (Math.abs(target) <= Math.abs(r) || target * r < 0) S.rampV = target;
      else { const n = r + (target - r) * (1 - Math.exp(-dt / 1.0)); S.rampV = Math.abs(target - n) < 0.005 ? target : n; }
      return S.rampV;
    }
    tick(inp, dt) {
      const S = this; S.flash = null; S.clock += dt;
      if (S.phase === "PARKED" || S.phase === "ENDED") return S.snap(inp);
      if (!inp.gearP) { if (S.hint !== GEAR_HINT) S.hintBeforeGear = S.hint; S.hint = GEAR_HINT; S.lastV = 0; S.rampV = 0; return S.snap(inp); }
      if (S.hint === GEAR_HINT) S.hint = S.hintBeforeGear;   // P 로 돌아오면 하던 안내로(시작 전이면 시작 안내, Kotlin gearBlocked 와 같다)
      if (inp.hazardLights) { S.hazLightsEver = true; if (!S.firstLock) S.hazLightsBeforeLock = true; }
      const bd = brakeDepth(inp.brake), braked = bd >= BRAKE_STOP; S.brakeD = bd; S.gearRefused = false;
      // 가상 기어: 레버가 가리키는 기어로 바꾸되 D·R 은 브레이크를 밟고 있어야(실차 시프트 록). N 은 언제나.
      const want = inp.signal === "RIGHT" ? "D" : inp.signal === "LEFT" ? "R" : "N";
      if (want !== S.gear) { if (want === "N" || braked) S.gear = want; else S.gearRefused = true; }
      if (S.gear === "R") S.lastReverse = true; else if (S.gear === "D") S.lastReverse = false;   // 카메라·가이드라인은 들어간 기어를 따른다(R 이면 후방)
      if (!S.started) { if (braked) { S.started = true; S.hint = S.sc.coach[0][0]; } else { S.lastV = 0; S.rampV = 0; return S.snap(inp); } }
      // 끝내기 = P 버튼(PM 2026-10-27 "P 가 종료", 멈춘 상태에서만, finish()). 시연(autoPark)만 들어온 뒤 브레이크 + N 이면 저절로 끝.
      if (S.autoPark && S.inSlot && braked && S.gear === "N") { S.phase = "PARKED"; S.hint = S.doneText(); S.lastV = 0; S.rampV = 0; return S.snap(inp); }   // 서 있으니 0(계기판에 2 km/h 가 남던 것, 에뮬레이터 2026-11-03)
      const creep = (S.aligning(inp.steer) ? S.speed * 0.4 : S.sc.kind === "parallel" || S.rec ? S.speed * 2 / 3 : S.speed) * Math.max(0, 1 - bd / BRAKE_STOP);   // 살살 밟으면 느리게
      const target = S.gear === "D" ? creep : S.gear === "R" ? -creep : 0;
      // 실차 브레이크는 밟음/뗌 두 값뿐(Pleos SDK, 2026-12-01): 밟으면 바로 정지, 떼면 크리핑까지 서서히 → 짧게 떼었다 밟아 속도 조절. 깊이(숫자)가 오는 화면 페달은 그대로(GameEngine.ramp 와 같다)
      const v = typeof inp.brake === "boolean" && inp.source === "pleos" ? S.ramp(target, dt) : (S.rampV = target);
      // 돌발: 움직이는 중 계획된 거리에서 등장, 옆에서 가로질러 간다
      if (S.hazard) {
        const hz = S.hazard;
        if (hz.hitT >= 0) {   // 부딪힌 뒤(PM 2026-12-24): 놀라서 물러섰다가(HIT_BACK) 지나간다. 그동안 차는 서 있는다
          S.rampV = 0; hz.hitT = !braked && hz.hitT < HIT_HOLD ? Math.min(hz.hitT + dt, HIT_HOLD - 0.01) : hz.hitT + dt;   // 브레이크를 밟을 때까지 그 자리에서 기다린다(밟지 않았는데 차가 다시 가던 것, 외부 평가 16차)
          S.hint = `${hz.emoji} ` + (braked ? `${ga(hz.label)} 지나갈 때까지 기다려요` : `${hz.label}와 부딪혔어요. 멈춰요`);
          const q = hz.hitT < HIT_BACK ? [hz.pos[0] + hz.away[0] * dt, hz.pos[1] + hz.away[1] * dt] : hz.hitT < HIT_HOLD ? hz.pos : [hz.pos[0] + hz.vel[0] * dt, hz.pos[1] + hz.vel[1] * dt];
          const wall = S.blocked(q, hz.r); if (!wall) hz.pos = q;
          if (hz.hitT >= HIT_HOLD && (wall || hz.hitT > HIT_HOLD + (hz.lat + 0.6) / hz.speed)) { S.hazard = null; S.hint = "다시 천천히 가요"; S.stepAt = S.elapsed; }
          S.phase = "HIT"; S.lastV = 0; if (S.hazard === null) S.phase = "DRIVING"; return S.snap(inp);
        }
        hz.life -= dt; if (v === 0) hz.halted = true;   // 돌발이 있는 동안 한 번이라도 섰나
        // 차가 멈추면 그 자리에서 인사하고(BOW) 바로 지나간다
        if (hz.bowT > 0) { hz.bowT -= dt; if (hz.bowT <= 0) hz.pauseLeft = 0; }
        // 경로 한가운데(옆 거리 0 을 지나는 순간) 에 pause 초 동안 멈춰 선다 — 안 멈추면 닿는다
        const crossed = hz.crossed || false;
        if (hz.bowT > 0) { /* 인사하는 동안 서 있는다 */ }
        else if (!crossed) { const next = [hz.pos[0] + hz.vel[0] * dt, hz.pos[1] + hz.vel[1] * dt];
          const s0 = (hz.pos[0] - hz.origin[0]) * hz.nrm[0] + (hz.pos[1] - hz.origin[1]) * hz.nrm[1], s1 = (next[0] - hz.origin[0]) * hz.nrm[0] + (next[1] - hz.origin[1]) * hz.nrm[1];
          if (Math.sign(s0) !== Math.sign(s1)) { hz.crossed = true; hz.pos = [hz.origin[0], hz.origin[1]]; } else hz.pos = next; }
        else if (hz.pauseLeft > 0) hz.pauseLeft -= dt;
        else { hz.pos = [hz.pos[0] + hz.vel[0] * dt, hz.pos[1] + hz.vel[1] * dt]; if (S.blocked(hz.pos, hz.r)) hz.life = 0; }   // 건너간 뒤 벽·차에 닿으면 거기서 사라진다(벽 속으로 걸어 들어가지 않게)
        const d = distPoint(body(S.spec, S.pose), hz.pos);
        if (d <= hz.r + 0.1) { if (v !== 0) { S.hits++; S.hitAt.push({ t: S.elapsed, x: hz.pos[0], y: hz.pos[1] }); S.hazStats.hit++; S.phase = "HIT"; S.hint = `${hz.emoji} ${hz.label}와 부딪혔어요. 멈춰요`; hz.hitT = 0; hz.bowT = 0; { const c = S.pose, dx = hz.pos[0] - c.x, dy = hz.pos[1] - c.y, k = Math.sign(dx * Math.cos(c.h) + dy * Math.sin(c.h)) || 1; hz.away = [Math.cos(c.h) * k, Math.sin(c.h) * k]; } S.lastV = 0; S.rampV = 0; return S.snap(inp); } }
        else if (v === 0 && d < 3.0 && !hz.wasStopped) { hz.wasStopped = true; hz.bowT = BOW; hz.life += BOW; S.hint = `${hz.emoji} ${ga(hz.label)} 지나갈 때까지 기다려요`; }
        if (S.hazard && hz.life <= 0) { S.hazard = null; if (hz.halted) S.hazStats.avoided++; else S.hazStats.missed++;   /* 멈추지 않고 지나친 것은 멈춤으로 세지 않는다(외부 평가 23차) */ S.hint = hz.halted ? "잘 멈췄어요. 이어서 가요" : "지나갔어요. 다음엔 바로 멈춰요"; S.stepAt = S.elapsed; }
      } else if (v !== 0 && S.hazPlan.length && S.travelled >= S.hazPlan[0].at) S.spawnHazard(S.hazPlan.shift(), v);

      if (v !== 0) {
        if (S.phase === "READY") S.phase = "DRIVING";
        const nx = step(S.spec, S.pose, inp.steer, v, dt), b = body(S.spec, nx), hit = collides(S.sc, b);
        if (hit) { if (hit.label !== "구역 끝") { const t = S.touch; if (!t || t.label !== hit.label || S.travelled - t.at > 0.3) { S.hits++; const p = touchPoint(b, hit.b); S.hitAt.push({ t: S.elapsed, x: p[0], y: p[1] }); } S.touch = { label: hit.label, at: S.travelled }; }   /* 닿은 채 밀고 있으면 한 번이다: 0.3 m 넘게 떨어졌다 다시 닿아야 또 센다(외부 평가 23차) */ S.phase = "HIT"; S.rec = { hit: hit.label, segs: null, ban: S.gear, banAt: S.travelled }; S.hint = S.told = S.nextHint(inp, v, true); }
        else { S.pose = nx; S.phase = "DRIVING"; S.elapsed += dt; S.travelled += Math.abs(v) * dt; S.trace.push({ t: S.elapsed, steer: inp.steer, v, pose: { x: nx.x, y: nx.y, h: nx.h } }); S.lastReverse = v < 0;
          if (!S.firstLock && Math.abs(inp.steer) > 500) S.firstLock = { ...S.pose, travelled: S.travelled };
          const dir = Math.sign(v); if (S._lastDir && dir !== S._lastDir) S.dirChanges++; S._lastDir = dir;
          const ss = Math.abs(inp.steer) > 150 ? Math.sign(inp.steer) : 0; if (ss && S._lastSteerSign && ss !== S._lastSteerSign) S.steerFlips++; if (ss) S._lastSteerSign = ss;
          S.inSlot = parked(S.sc, b, S.pose.h); S.over = S.past(b);
          if (!S.hazard) S.hint = S.told = S.nextHint(inp, v, braked); }
      } else if (S.phase === "HIT") S.phase = "DRIVING";
      if (v === 0 && !S.hazard) { const h = S.nextHint(inp, 0, braked); if (h !== S.told) S.hint = S.told = h; }   // 서서 하는 일(기어 · 핸들)도 하는 즉시 다음 문장으로
      S.lastV = v;
      // 6초만 보이고 하던 안내로 돌아간다. elapsed 는 서 있으면 멈춰서, 시킨 대로 서면 문장이 안 바뀌었다(외부 평가 27차)
      if (S.rest < 0 && S.elapsed > S.limit) S.rest = S.clock;
      if (S.rest >= 0 && S.clock < S.rest + 6) { if (!S.inSlot && !S.hazard && S.phase !== "HIT") S.hint = REST; } else if (S.hint === REST) S.hint = S.told;
      return S.snap(inp);
    }
    /** 칸 끝을 지나쳤나(직각 · 사선): 들어간 쪽 범퍼가 칸 끝 + 0.3 m 밖 */
    past(b) { const sc = this.sc; if (sc.kind === "parallel") return false; const u = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)], c = sc.slot.c, al = p => (p[0] - c[0]) * u[0] + (p[1] - c[1]) * u[1], ac = p => (p[1] - c[1]) * u[0] - (p[0] - c[0]) * u[1];
      const inn = al([sc.start.x, sc.start.y]) > 0 ? -1 : 1; return Math.abs(ac(b.c)) < sc.slot.hy && Math.max(...corners(b).map(p => al(p) * inn)) > sc.slot.hx + 0.3; }
    /** 이대로(핸들 그대로) 가면 n × 17.5 cm 안에 닿는 것의 이름(없으면 "") */
    danger(steer, v, n = 3) { let q = this.pose; for (let i = 0; i < n; i++) { q = step(this.spec, q, steer, Math.sign(v), 0.175); const o = collides(this.sc, body(this.spec, q)); if (o) return o.label; } return ""; }
    /** 나란해지기 직전(핸들을 풀 때)에는 천천히 간다: 반응이 빠르거나 늦어도 풀린 각이 크게 다르지 않다(외부 평가 10차) */
    aligning(steer) { const S = this, k = S.sc.coach[S.coach][1], g = S.rec && S.rec.segs && S.rec.segs[0];
      if (S.rec) return !!g && g.len - (S.travelled - S.rec.at) < 0.5 || !!S.danger(steer, S.gear === "R" ? -1 : 1);   // 길 찾기에서는 멈출 자리 앞 · 무엇에 가까울 때
      const hd = headingDiff(S.sc, S.pose.h); return k === "Z" && hd < rad(18) || k === "X" && S.sc.formulaX - S.pose.x < 1.1 || k === "W" && turnErr(S.spec, S.sc, S.pose) > -0.9 || k === "D" && hd > S.sc.swing - rad(12); }
    /** 핸들을 푼 채 곧게 가면 칸에 들어가나 */
    straightIn(dir, k = 1) { let q = this.pose; for (let i = 0; i < 40; i++) { const b = body(this.spec, q); if (parked(this.sc, b, q.h) && (this.refits >= 2 || fitOk(this.sc, q, k))) return true; if (collides(this.sc, b)) return false; q = step(this.spec, q, 0, dir, 0.2); } return false; }
    /** 지금 할 일 한 가지: 닿음 → 다 들어옴 → 길 찾기(어긋났을 때) → 단계 문장. 멈출 자리에서는 설 때까지 '지금 멈춰요' */
    nextHint(inp, v, braked) {
      const S = this, c = S.sc.coach, st = inp.steer, hd = headingDiff(S.sc, S.pose.h), gearTxt = g => `브레이크를 밟은 채 ${g}에 넣어요`, goTxt = g => g === "R" ? "브레이크를 떼고 천천히 후진해요" : "브레이크를 떼고 천천히 앞으로 가요";
      if (S.rec && S.rec.hit) { if (v !== 0 && S.phase === "HIT") return S.rec.hit === "구역 끝" ? "너무 멀리 왔어요. 멈춰요" : `${S.rec.hit}에 닿았어요. 멈춰요`; if (v === 0) S.rec.hit = null; }
      if (v === 0 && !S.rec) S.halt = "";
      if (S.inSlot && !(S.sc.kind === "parallel" && !S.rec && v < 0 && Math.abs(st) > 300 && hd > rad(3) && !S.danger(st, v))) {
        const ok = fitOk(S.sc, S.pose, 1.1) || S.refits >= 2 && !(S.rec && S.rec.fine);
        if (ok) { S.rec = S.rec && { hit: null, segs: null }; if (v === 0) { S.halt = S.haltBy = ""; return "P를 눌러 주차를 끝내요"; } if (!S.halt) { S.halt = Math.abs(st) < 60 ? "다 들어왔어요. 지금 멈춰요" : "지금 멈춰요";   /* 핸들이 꺾인 채면 서는 동안 더 돈다: 단정하지 않는다 */ S.haltTill = S.rec ? Infinity : S.clock + 1.3; } return S.halt; }   // 서는 동안 멈춤 문장은 하나만
        // 들어왔지만 치우쳤거나 비스듬하다: 곧게 가면 맞는 중이 아니면 세우고, 왜인지 2초 알린 뒤 한 번 더 맞추는 길을 알려 준다
        if (!S.rec && !(v !== 0 && Math.abs(st) < 60 && S.straightIn(Math.sign(v)))) S.rec = { hit: null, segs: null, inn: true };   // 들어온 것은 맞으니 "어긋났어요"라고 하지 않는다
        if (S.rec && !S.rec.fine && v === 0) { S.refits++; const segs = plan(S.spec, S.sc, S.pose, S.gear, st, false, null, true); if (!segs) { S.refits = 9; return "P를 눌러 주차를 끝내요"; } S.rec = { hit: null, segs, at: S.travelled, fine: true, why: S.clock + 2 }; } }
      if (S.rec && S.rec.why > S.clock && v === 0) return offSide(S.sc, S.pose) > 0.2 ? "옆으로 치우쳤어요. 한 번 더 맞춰요" : "아직 비스듬해요. 한 번 더 맞춰요";
      if (!S.rec && S.over) S.rec = { hit: null, segs: null };
      if (!S.rec) {
        let early = false;   // 칸과 15° 넘게 비스듬한데 핸들을 풀었다(실수 보기와 같은 실수)
        while (S.coach < c.length - 1) {
          const went = S.travelled - S.stepTrav; let go = false, stop = false;
          switch (c[S.coach][1]) {
            case "X": stop = S.pose.x >= S.sc.formulaX - 0.14; break;
            case "R": go = S.gear === "R"; break; case "F": go = S.gear === "D"; break;
            case ">": go = st > 515; break; case "<": go = st < -515; break;
            case "M": go = went > 0.5; break; case "B": stop = went > 1.8; break;
            case "Z": go = Math.abs(st) < 60 && hd < rad(15); early = Math.abs(st) < 60 && !go; break;
            case "T": stop = hd < rad(59); break; case "W": stop = turnErr(S.spec, S.sc, S.pose) >= -0.17; break; case "D": stop = hd > S.sc.swing - rad(2.5); break;
          }
          if (stop) S.met = true;
          if (S.met) { if (v !== 0) return "지금 멈춰요"; go = true; }
          if (!go) break;
          S.coach++; S.stepAt = S.elapsed; S.stepTrav = S.travelled; S.met = false; S.hdMin = 9;
        }
        const k = c[S.coach][1]; let need = "D"; for (let i = 0; i < S.coach; i++) if (c[i][1] === "R") need = "R"; else if (c[i][1] === "F") need = "D";
        const last = S.coach === c.length - 1, par = S.sc.kind === "parallel"; S.hdMin = Math.min(S.hdMin, hd);
        // 순서대로 했는데 어긋난 경우: 곧 닿음 · 나란함을 지나 더 돌아감 · 곧게 가도 칸에 안 들어감 → 여기서부터는 길을 찾아 알려 준다
        // 자리 잡기 · 돌며 들어가기 중에 처음 방향(또는 가장 나란했던 때)에서 15° 넘게 벗어났다
        const h0 = S.pose.h - S.sc.start.h, off = k === "X" ? Math.abs(Math.atan2(Math.sin(h0), Math.cos(h0))) > rad(15) : "MTZ".includes(k) && (!par || k === "Z") && hd > S.hdMin + rad(15);
        if (early) S.rec = { hit: null, segs: null, early: true };
        else if (off) S.rec = { hit: null, segs: null, off: true };
        else if (v !== 0 && S.danger(st, v, k === "W" ? 1 : 3) /* 비스듬히 나갈 때는 앞 벽 40 cm 앞이 설 자리다 */ || (k === "Z" || last) && hd > S.hdMin + rad(5) && S.hdMin < rad(15) || last && Math.abs(st) < 8 && !S.straightIn(need === "R" ? -1 : 1, 2)) S.rec = { hit: null, segs: null };
        else { if (S.gear !== need && (S.gear !== "N" || S.travelled > 0) && k !== (need === "D" ? "R" : "F")) return gearTxt(need);
          if (v === 0 && S.gear === need && S.travelled > 0 && ("XTBDW".includes(k) || last && Math.abs(st) < 60 || (k === "Z" || last && par) && hd > rad(5) && (k !== "Z" || Math.abs(st) > 300))) return goTxt(need);
          if (v === 0 && k === "Z" && S.gear === need && S.travelled > 0) return "핸들을 가운데로 돌려요";   // 서 있는데 움직이며 볼 일이 남았으면 먼저 출발
          if (k === "Z" && v !== 0 && (S.cue === S.coach || Math.abs(st) >= 60 && hd < Math.abs(v) * Math.tan(rad(S.spec.maxWheelDeg * Math.min(1, Math.abs(st) / S.spec.maxSteer))) / S.spec.wheelbase * 1.2)) { S.cue = S.coach; return "지금 핸들을 가운데로 돌려요"; }   // 알아듣고(0.45초) 푸는(1초) 동안 더 도는 만큼 먼저 말한다
          if (k === "X" && v !== 0 && Math.abs(st) > 180) return "핸들을 가운데로 돌려요";   // 자리 잡기는 곧게 간다
          return c[S.coach][0]; } }
      // ---- 길 찾기 안내 ----
      const R = S.rec; if (v === 0) { if (S.haltBy) { R.ban = S.haltBy; R.banAt = S.travelled; R.segs = null; } S.halt = S.haltBy = ""; }   // 가까워서 섰으면 첫 움직임은 반대쪽
      if (v !== 0) { if (S.halt && S.clock < S.haltTill) return S.halt; const g = R.segs && R.segs[0]; if (!g || S.gear !== g.gear || S.travelled - R.at >= Math.max(Math.min(0.3, g.len), g.len - Math.abs(v) * 0.8) || S.danger(st, v, 1) || Math.abs(st - g.steer * S.spec.maxSteer) > 60) { const near = S.danger(st, v, g ? 1 : 3);   // 왜 멈추는지 한마디 붙인다. 서는 동안에는 같은 문장을 둔다(halt)
          S.haltTill = Infinity; S.haltBy = near && !R.segs ? S.gear : ""; return S.halt = near ? (near === "구역 끝" ? "너무 멀리 왔어요. 멈춰요" : `${near}에 가까워요. 지금 멈춰요`) : g || R.inn || R.fine ? "지금 멈춰요" : R.early ? "일찍 풀었어요. 지금 멈춰요" : R.off ? "길을 벗어났어요. 지금 멈춰요" : S.over ? "지나쳤어요. 지금 멈춰요" : "조금 어긋났어요. 지금 멈춰요"; }
        return goTxt(g.gear); }
      if (!R.segs || S.travelled - R.at > 0.05) {   // 섰다: 남은 길이 아직 맞으면 이어 가고, 아니면 다시 찾는다(설 때마다 새로 찾으면 앞뒤로 오가기만 한다)
        const g = R.segs && R.segs[0], went = S.travelled - R.at; let rem = !g ? [] : S.gear === g.gear && g.len - went > 0.3 ? [{ ...g, len: g.len - went }, ...R.segs.slice(1)] : R.segs.slice(1);
        R.segs = rem.length && planOk(S.spec, S.sc, S.pose, rem, R.fine) ? rem : ++S.replans > 16 ? [] : (S.again(R), R.ban && S.travelled - R.banAt < 0.3 && plan(S.spec, S.sc, S.pose, S.gear, st, false, R.ban)) || (S.refits < 9 && plan(S.spec, S.sc, S.pose, S.gear, st, false, null, true)) || plan(S.spec, S.sc, S.pose, S.gear, st) || []; if (R.segs !== rem && R.segs[0]) S.tried.push({ ...S.pose, g: R.segs[0].gear }); R.at = S.travelled; }
      const g = R.segs[0]; S.lost = !g; if (!g) return "P를 눌러 연습을 끝내요";
      if (S.gear !== g.gear) return gearTxt(g.gear);
      if (Math.abs(st - g.steer * S.spec.maxSteer) > (g.steer ? 25 : 60)) return g.steer ? `핸들을 ${g.steer > 0 ? "오른쪽" : "왼쪽"} 끝까지 돌려요` : "핸들을 가운데로 돌려요";
      return goTxt(g.gear);
    }
    /** 같은 자리에서 같은 쪽으로 두 번째 보내려 하면 첫 움직임을 반대쪽으로 바꾼다(같은 왕복을 되풀이하던 것, 외부 평가 9차) */
    again(R) { const p = this.pose, n = this.tried.filter(q => Math.hypot(q.x - p.x, q.y - p.y) < 0.4 && Math.abs(Math.atan2(Math.sin(q.h - p.h), Math.cos(q.h - p.h))) < rad(6)); if (n.length > 1 && !(R.ban && this.travelled - R.banAt < 0.3)) { R.ban = n[n.length - 1].g; R.banAt = this.travelled; } }
    /** 점수 100점(PM 2026-12-25 "초로 하면 안 돼, 얼마나 가운데에 잘 댔는지"): 가운데 50(5 cm 안 만점, 45 cm 에서 0) + 나란함 30(2도 안 만점, 8도에서 0) + 안전 20(충돌 −10 · 사람/카트는 충돌까지 합쳐 −20 · 비상등 안 켬 −5, 0 아래로는 안 내려간다). 시간은 점수에 넣지 않고 같은 점수의 순위만 가른다. 전후진 보정은 감점하지 않는다. Kotlin score() 와 같다 */
    score() {
      const S = this, sc = S.sc, expect = sc.kind === "perp_fwd" && sc.coach.length > 6 ? 2 : (sc.forward ? 0 : 1);
      const corrections = Math.max(0, S.dirChanges - expect), noHazLights = !S.hazLightsBeforeLock, u = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)];
      const off = Math.abs((S.pose.x - sc.slot.c[0]) * -u[1] + (S.pose.y - sc.slot.c[1]) * u[0]) * 100, ang = headingDiff(sc, S.pose.h) * 180 / PI, part = (v, free, zero) => Math.max(0, Math.min(1, (zero - v) / (zero - free)));
      const center = Math.round(50 * part(off, 5, 45)), align = Math.round(30 * part(ang, 2, 8)), safe = Math.max(0, 20 - S.hits * 10 - (S.hazStats.hit + S.hazStats.missed) * 10 - (noHazLights ? 5 : 0)), total = center + align + safe;
      return { total, center, align, safe, elapsed: S.elapsed, angDeg: Math.round(ang), offCm: Math.round(off), hits: S.hits, hazHit: S.hazStats.hit, corrections, noHazLights, clean: S.hits === 0 && S.hazStats.hit === 0 && S.hazStats.total === S.hazStats.avoided && !noHazLights };
    }
    /** 칸에 넣은 뒤 가장 먼저 고칠 것: 가운데 · 나란함 (점수를 많이 잃은 쪽 먼저) */
    fitText() { const S = this, sc = S.sc, r = S.score(), right = (S.pose.x - sc.slot.c[0]) * Math.sin(S.pose.h) - (S.pose.y - sc.slot.c[1]) * Math.cos(S.pose.h) > 0, lo = Math.max(0, r.offCm - 5) * 5 / 4, la = Math.max(0, r.angDeg - 2) * 5;
      if (r.offCm <= 5 && r.angDeg <= 2) return "칸 한가운데에 나란히 넣었어요.";
      return lo >= la ? `칸 가운데에 맞춰요. ${right ? "조수석" : "운전석"} 쪽으로 ${r.offCm} cm 치우쳤어요.` : `칸과 나란히 맞춰요. ${r.angDeg}도 비스듬해요.`; }
    /** 끝난 뒤 피드백: 공식과 비교(핸들을 처음 끝까지 돌린 자리), 보정 횟수, 핸들 뒤집기 */
    review() {
      const S = this, out = [], sc = S.sc;
      if (S.hazStats.hit || S.hazStats.missed) out.push("사람이나 카트가 보이면 바로 멈춰요."); else if (S.hits) out.push("부딪히기 전에 멈춰요.");
      if (S.inSlot) out.push(S.fitText());
      if (S.firstLock && sc.formulaX !== undefined) { const d = (S.firstLock.x - sc.formulaX);   // 자리 잡기는 어느 주차나 앞으로(+x) 간다
        // d > 0 = 공식 자리보다 더 지나쳐서(늦게) 꺾음. 안내가 먼저 세웠거나 길을 다시 찾은 판에서는 말하지 않는다(더 가면 벽에 닿는 판이 있다, 외부 평가 28차)
        if (Math.abs(d) < 0.3 || !S.rec && !S.replans && !S.refits) out.push(Math.abs(d) < 0.3 ? "알맞은 자리에서 핸들을 끝까지 돌렸어요." : d > 0 ? `${d.toFixed(1)} m 먼저 핸들을 돌려요.` : `${(-d).toFixed(1)} m 더 가서 핸들을 돌려요.`); }
      else if (!S.firstLock) out.push("핸들을 끝까지 돌려요. 그래야 좁은 곳도 돌아요.");
      out.push(S.hazLightsBeforeLock ? "주차 전에 비상등을 켜서 뒤차에 알렸어요." : "비상등을 먼저 켜고 시작해요. 이번에는 안 켰어요.");
      const expect = sc.kind === "perp_fwd" && sc.coach.length > 6 ? 2 : (sc.forward ? 0 : 1);   // 접근(D) 뒤 R 로 바꾸는 한 번은 기본
      if (S.dirChanges <= expect && S.phase !== "ENDED") out.push(expect === 2 ? "한 번만 빼고 들어갔어요." : "자리 잡고 한 번에 들어갔어요.");   // 더 오간 것은 안내가 시킨 것일 수 있어 탓하지 않는다
      if (!S.replans && !S.refits && S.steerFlips > (sc.kind === "parallel" ? 1 : expect ? 2 : 0) + 1) out.push(`한 번 정한 방향으로 핸들을 끝까지 돌려요. 이번에는 ${S.steerFlips}번 뒤집었어요.`);
      return out;
    }
    /** P 버튼(PM 2026-10-27 "유저가 다 됐다고 P 누르면 그때 종료"): 멈춘 상태에서만. 칸 안이면 PARKED(쏙), 아니면 ENDED(아직) — 왜 아닌지는 failText(). 돌려주는 값 = "ok" | "moving" | "idle" */
    finish() { const S = this; if (S.phase === "PARKED" || S.phase === "ENDED") return "idle"; if (!S.started || S.travelled < 0.05) return "idle"; if (S.lastV !== 0) return "moving"; if (S.hazard && S.hazard.hitT < 0) { S.hazard = null; S.hazStats.avoided++; }   // 서서 기다리다 P 를 눌렀으면 멈춘 것이다
      if (S.inSlot) { S.phase = "PARKED"; S.hint = S.doneText(); } else { S.phase = "ENDED"; S.hint = S.failText(); } return "ok"; }
    /** 칸에 못 들어간 채 P: 무엇이 모자랐나 — 각(틀어짐) · 칸 밖(앞뒤·옆) */
    failText() { const S = this, sc = S.sc, b = body(S.spec, S.pose), hdDeg = headingDiff(sc, S.pose.h) * 180 / PI, out = [];
      if (hdDeg > 90 && inside(b, obb(sc.slot.c, sc.slot.h, sc.slot.hx + 0.3, sc.slot.hy + 0.15))) return sc.forward ? "아직이에요. 뒤로 들어갔어요. 앞으로 넣어 보세요." : "아직이에요. 앞으로 들어갔어요. 뒤로 넣어 보세요.";
      // 차 가운데가 아직 칸 밖이면 옆 거리 · 각은 뜻이 없다(통로에 서 있는데 "0.8 m 차이"로 읽혔다, 외부 평가 22차)
      const cx = b.c[0] - sc.slot.c[0], cy = b.c[1] - sc.slot.c[1], ch = Math.cos(sc.slot.h), sh = Math.sin(sc.slot.h);
      if (Math.abs(cx * ch + cy * sh) > sc.slot.hx || Math.abs(cy * ch - cx * sh) > sc.slot.hy * 2) return S.over ? "아직이에요. 칸을 지나쳐서 멈췄어요." : "아직이에요. 칸에 다 들어가기 전에 P를 눌렀어요.";
      if (hdDeg >= sc.tol) out.push(`차가 칸과 ${hdDeg.toFixed(0)}° 틀어져 있어요(기준 ${sc.tol}°)`);
      const u = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)], v = [-u[1], u[0]], dx = S.pose.x - sc.slot.c[0], dy = S.pose.y - sc.slot.c[1];
      const along = dx * u[0] + dy * u[1], across = dx * v[0] + dy * v[1];   // 뒷차축 기준 칸 가운데에서 앞뒤·옆으로 얼마나
      if (!inside(b, obb(sc.slot.c, sc.slot.h, sc.slot.hx + 0.3, sc.slot.hy + 0.15))) { if (Math.abs(across) > sc.slot.hy * 0.5) out.push(`옆으로 ${Math.abs(across).toFixed(1)} m 치우쳤어요`); else out.push(S.over ? "칸을 지나쳐서 멈췄어요" : "칸에 다 들어가기 전에 P를 눌렀어요"); }
      return out.length ? "아직이에요. " + out.join(". ") + "." : "아직이에요. 조금만 더 맞춰 보세요."; }
    /** 내려서 보면(PM 2026-10-27 아이디어 ④): 끝난 자세에서 왼쪽·오른쪽·앞(또는 뒤) 간격(cm). 옆 = 차 옆면 세 점 → 가장 가까운 장애물(옆 차·기둥·벽) 또는 주차선 중 가까운 것. 앞/뒤 = 범퍼 → 벽·연석·앞 선 */
    gaps() { const S = this, s = S.spec, p = S.pose, sc = S.sc, b = body(s, p), u = [Math.cos(p.h), Math.sin(p.h)], v = [-Math.sin(p.h), Math.cos(p.h)];
      const at = (du, dv) => [b.c[0] + u[0] * b.hx * du + v[0] * b.hy * dv, b.c[1] + u[1] * b.hx * du + v[1] * b.hy * dv];
      const slotU = [Math.cos(sc.slot.h), Math.sin(sc.slot.h)], slotV = [-slotU[1], slotU[0]], flip = u[0] * slotU[0] + u[1] * slotU[1] < 0 ? -1 : 1;
      const lineGap = (pt, sideSign) => { const d = (pt[0] - sc.slot.c[0]) * slotV[0] + (pt[1] - sc.slot.c[1]) * slotV[1]; return sc.slot.hy - sideSign * flip * d; };   // 그쪽 주차선까지(왼쪽 = +v 쪽). 전면 주차는 차가 칸과 반대로 보니 뒤집는다
      const side = sign => { let best = 1e9, what = "주차선"; for (const du of [0.8, 0, -0.8]) { const pt = at(du, sign); for (const o of sc.obs) { const d = distPoint(o.b, pt); if (d < best) { best = d; what = o.label === "기둥" ? "기둥" : o.car ? "옆 차" : o.label || "벽"; } } const lg = lineGap(pt, sign); if (lg < best) { best = lg; what = "주차선"; } } return { cm: Math.max(0, Math.round(best * 100)), what }; };
      const endSign = sc.forward ? 1 : -1, nose = at(endSign, 0); let fb = 1e9, fwhat = "주차선";
      for (const o of sc.obs) { const d = distPoint(o.b, nose); if (d < fb) { fb = d; fwhat = o.car ? "앞차" : o.label || "벽"; } }
      const dl = sc.slot.hx - ((nose[0] - sc.slot.c[0]) * slotU[0] + (nose[1] - sc.slot.c[1]) * slotU[1]) * (((nose[0] - sc.slot.c[0]) * slotU[0] + (nose[1] - sc.slot.c[1]) * slotU[1]) >= 0 ? 1 : -1); if (dl < fb) { fb = dl; fwhat = "칸 끝 선"; }
      return { left: side(1), right: side(-1), end: { cm: Math.max(0, Math.round(fb * 100)), what: fwhat, label: sc.forward ? "앞" : "뒤" } }; }
    doneText() { const h = this.hazStats, base = this.hits === 0 ? "쏙! 한 번도 부딪히지 않았어요." : `쏙! ${this.hits}번 부딪혔어요. 다시 보기에서 부딪힌 곳을 확인해 보세요.`;
      return h.total ? `${base} 돌발 ${h.total}회 중 ${h.avoided}회 ${h.hit ? `멈추고 ${h.hit}회는 부딪혔어요` : "멈췄어요"}.` : base; }
    snap(inp) { const S = this; return { phase: S.phase, pose: S.pose, body: body(S.spec, S.pose), steer: inp.steer, v: S.lastV, hint: S.hint, hits: S.hits, elapsed: S.elapsed,
      coach: S.coach, coachN: S.sc.coach.length, reverse: S.gear === "R" ? true : S.gear === "D" ? false : S.lastReverse, hazard: S.hazard, hazStats: S.hazStats, flash: S.flash,
      coachText: S.sc.coach[Math.min(S.coach, S.sc.coach.length - 1)][0], dirChanges: S.dirChanges, started: S.started, hazLights: !!inp.hazardLights,
      gear: S.gear, gearRefused: S.gearRefused, inSlot: S.inSlot, brakeD: S.brakeD }; }
  }

  // ---- 시연 운전자(튜토리얼): 공식대로 스스로 주차한다. 테스트의 풀이와 같은 규칙, 핸들은 사람처럼 돌린다(1000°/s). ----
  // 단계마다 자막을 낸다. opt 는 스테이지 옵션(kind·tier·neighbors·side). 시작 자세는 공식 자리(flags.noStartJitter)여야 한다.
  class Demo {
    constructor(S, spec, sc, opt) { this.S = S; this.spec = spec; this.sc = sc; this.opt = opt; this.T = TIERS[opt.tier]; this.side = opt.side === "L" ? -1 : 1; this.phase = 0; this.t0 = 0; this.steer = 0; this.caption = ""; this.done = false; this.hold = 2.0; this.capT = 0; this.wait = 0; this.last = null; this.capP = ""; }
    /** 자막을 읽을 시간(검수 2026-12-25: P 와 기어 자막이 0.02초 만에 사라졌다). 서 있을 때 다음 동작은 앞 자막을 1.5초 보인 뒤, 기어·P 는 자막을 먼저 1.5초 보인 뒤 바꾼다 */
    step(eng, dt) {
      this.capT += dt;
      if (this.wait > 0 && !eng.hazard) { this.wait -= dt; return { ...this.last, brake: true, caption: this.caption = this.capP }; }
      const was = this.steer, r = this.act(eng, dt), still = eng.lastV === 0 && !eng.hazard && !this.done, g = sigOfGear(eng.gear);
      if (still && this.last && r.caption !== this.capP && this.capT < 1.5) { this.wait = 1.5 - this.capT; this.steer = was; this.last = { ...this.last, steer: was, signal: g }; this.caption = this.capP; return { ...this.last, brake: true, caption: this.capP }; }
      if (r.caption !== this.capP) { this.capP = r.caption; this.capT = 0; }
      if (still && eng.gear !== "N" && r.signal !== g && this.capT < 1.5) { this.steer = was; this.wait = 1.5 - this.capT; this.last = { ...r, steer: was, signal: g }; return { ...this.last, brake: true }; }
      this.last = r; return r;
    }
    /** 엔진 상태를 보고 이번 틱 입력을 정한다 */
    act(eng, dt) {
      const { sc, opt, T, side } = this, say = i => sc.coach[i][0], hd = headingDiff(sc, eng.pose.h), trav = eng.travelled, lk = Math.abs(this.steer) > 400, lk0 = Math.abs(this.steer) > 60, slow = trav - (this.tA || 0) < 0.8;   // 시연 자막 = 코치 문장(한 동작 = 한 문장)
      let target = 0, signal = "OFF", cap = this.caption;
      if (eng.phase === "PARKED") { this.done = true; this.caption = "쏙! 이제 직접 해 보세요"; return { steer: 0, signal: "OFF", brake: true, caption: this.caption, done: true }; }
      // 실수 보기(오류 훈련, 리서치 2026-10-27): 후면 직각에서 핸들을 25° 남기고 일찍 풀어 비뚤게 들어가는 모습을 한 번 보여 준다. DemoDriver 와 같다
      const nearHit = opt.mistake === "early" && this.mT !== undefined && (() => { const b = body(eng.spec, eng.pose), cs = corners(b); return sc.obs.some(o => Math.min(...cs.map(p => distPoint(o.b, p)), ...corners(o.b).map(p => distPoint(b, p))) < 0.15); })();   // 닿기 15 cm 전에 멈춘다(어라운드뷰에서 차가 겹쳐 박혀 보이던 것)
      if (opt.mistake === "early" && (eng.phase === "HIT" || nearHit || (this.mT !== undefined && trav - this.mT > 2.2))) { this.done = true; this.caption = "핸들을 일찍 풀면 비뚤어져요"; return { steer: 0, signal: "OFF", brake: true, hazardLights: true, caption: this.caption, done: true }; }
      // 평행: 칸에 들어온 뒤 뒤차에 너무 붙었으면 D 로 살짝 앞으로 가 앞뒤 틈을 맞춘다(연수 마무리, 뒤차 범퍼에 24 cm 로 서던 것)
      if (this.centering && !eng.inSlot) this.centered = true;   // 앞으로 가다 칸을 벗어나면 그만(흔들리며 멈추지 않던 것)
      if (eng.inSlot && opt.kind === "parallel" && opt.neighbors !== "none" && this.phase === 3 && !this.centered) { const cs = corners(body(eng.spec, eng.pose)), cars = sc.obs.filter(o => o.car), gapOf = ps => Math.min(9, ...cars.map(o => Math.min(...ps.map(p => distPoint(o.b, p)))));
        const gf = gapOf([cs[0], cs[1]]), gr = gapOf([cs[2], cs[3]]);
        if (gr < 0.45 && gf - gr > 0.06) { this.centering = true; const sg = sigOfGear("D"); this.caption = sigOfGear(eng.gear) !== sg ? "브레이크를 밟은 채 D에 넣어요" : "브레이크를 떼고 천천히 앞으로 가요"; return { steer: this.steer = 0, signal: sg, brake: sigOfGear(eng.gear) !== sg, hazardLights: true, caption: this.caption, done: false }; }
        this.centered = true; }
      // 굴러 들어온 채로 끝내지 않는다: 먼저 세우고, 선 뒤에 P 자막(외부 평가 14차: P 자막이 한 프레임만 보였다)
      if (eng.lastV !== 0 && !eng.hazard && (this.stopping || eng.inSlot && !(opt.kind === "parallel" && this.phase < 3))) { this.stopping = true; this.caption = "지금 멈춰요"; return { steer: this.steer, signal: sigOfGear(eng.gear), brake: true, hazardLights: true, caption: this.caption, done: false }; }
      this.stopping = false;
      if (eng.inSlot && !(opt.kind === "parallel" && this.phase < 3)) { this.caption = "P를 눌러 주차를 끝내요"; return { steer: this.steer, signal: "OFF", brake: true, hazardLights: true, caption: this.caption, done: false }; }
      if (this.hold > 0) { this.hold -= dt; const lamp = this.hold > 1.0; this.caption = lamp ? "비상등을 켜 보세요" : "브레이크를 밟은 채 D에 넣어요"; return { steer: 0, signal: lamp ? "OFF" : sigOfGear("D"), brake: true, hazardLights: true, caption: this.caption, done: false }; }
      if (eng.hazard) { this.caption = `${eng.hazard.emoji} ${ga(eng.hazard.label)} 지나갈 때까지 기다려요`; return { steer: this.steer, signal: this.arrived && !sc.forward && !(opt.kind === "perp_rev" && this.phase < 2) ? sigOfGear("R") : sigOfGear("D"), brake: true, hazardLights: true, caption: this.caption, done: false }; }
      // 접근: 공식 자리까지 D 로. 후진 코스는 거기서 멈추고 R.
      if (this.phase === 0 && !this.arrived) {
        if (eng.pose.x < sc.formulaX) { this.caption = say(0);
          return { steer: this.steer = 0, signal: sigOfGear("D"), brake: false, hazardLights: true, caption: this.caption, done: false }; }
        this.arrived = true; this.stopHold = 1.0; this.tA = trav;
      }
      if (this.stopHold > 0) { this.stopHold -= dt; this.caption = "지금 멈춰요"; return { steer: this.steer, signal: sigOfGear("D"), brake: true, hazardLights: true, caption: this.caption, done: false }; }   // 레버 방향을 바꾼 뒤 남아 있던 반대 신호(전진 주차에서 한 순간 R·후방 카메라로 튀던 것)
      switch (opt.kind) {
        case "perp_rev":   // 칸 반대쪽으로 비스듬히 나갔다가(1) 칸 쪽으로 꺾어 후진(2) → 곧게(3)
          if (this.phase === 0) this.phase = 1;
          if (this.phase === 1) { signal = sigOfGear("D"); target = -540 * side; cap = say(!lk ? 1 : slow ? 2 : 3);
            if (turnErr(this.spec, sc, eng.pose) >= -0.005) { this.phase = 2; this.stopHold = 1.0; this.tA = trav; this.caption = "지금 멈춰요"; return { steer: this.steer, signal, brake: true, hazardLights: true, caption: this.caption, done: false }; } }
          if (this.phase === 2) { signal = sigOfGear("R"); target = eng.gear !== "R" ? this.steer : 540 * side; cap = say(eng.gear !== "R" ? 4 : this.steer * side < 400 ? 5 : slow || opt.mistake === "early" ? 6 : 7); if (hd < rad(opt.mistake === "early" ? 25 : 0.7)) { this.phase = 3; if (opt.mistake === "early") this.mT = trav; } }
          if (this.phase === 3) { signal = sigOfGear("R"); target = 0; cap = opt.mistake === "early" ? "아직 비스듬한데 풀었어요" : lk0 ? "핸들을 가운데로 돌려요" : say(8); }
          break;
        case "angled": signal = sigOfGear("D");
          if (this.phase === 0) this.phase = 1;
          if (this.phase === 1) { target = 540 * side; cap = say(!lk ? 1 : slow ? 2 : 3); if (hd < rad(0.7)) this.phase = 2; }
          if (this.phase === 2) { target = 0; cap = lk0 ? "핸들을 가운데로 돌려요" : say(4); }
          break;
        case "perp_fwd":
          if (opt.neighbors === "none") { signal = sigOfGear("D");
            if (this.phase === 0) this.phase = 1;
            if (this.phase === 1) { target = 540 * side; cap = say(!lk ? 1 : slow ? 2 : 3); if (hd < rad(0.7)) this.phase = 2; }
            if (this.phase === 2) { target = 0; cap = lk0 ? "핸들을 가운데로 돌려요" : say(4); }
          } else { signal = sigOfGear("D"); const h = -eng.pose.h * side;
            if (this.phase === 0) this.phase = 1;
            if (this.phase === 1) { target = 540 * side; cap = say(lk ? 2 : 1); if (h >= rad(this.spec.length > 4.9 ? 36 : 35)) { this.phase = 2; this.t0 = trav; } }
            if (this.phase === 2) { target = -540 * side; signal = sigOfGear("R"); cap = say(eng.gear !== "R" ? 3 : this.steer * side > -400 ? 4 : 5); if (trav - this.t0 >= (this.spec.length > 4.9 ? 2.06 : 2)   /* 긴 차는 1도 더 꺾고 조금 더 물러나야 옆 차에 안 닿고 가운데에 선다 */) this.phase = 3; }
            if (this.phase === 3) { target = 540 * side; cap = say(eng.gear !== "D" ? 6 : this.steer * side < 400 ? 7 : 8); if (hd < rad(0.7)) this.phase = 4; }
            if (this.phase === 4) { target = 0; cap = lk0 ? "핸들을 가운데로 돌려요" : say(9); }
          }
          break;
        case "parallel": signal = sigOfGear("R");
          if (this.phase === 0) this.phase = 1;
          if (this.phase === 1) { target = 540 * side; cap = say(eng.gear !== "R" ? 1 : !lk ? 2 : slow ? 3 : 4); if (hd > sc.swing - rad(0.5)) this.phase = 2; }
          if (this.phase === 2) { target = -540 * side; cap = say(this.steer * side > -400 ? 5 : 6); if (hd < rad(0.7)) this.phase = 3; }
          if (this.phase === 3) { target = 0; cap = say(6); }
          break;
      }
      // 돌발이 보이면 멈춘다 — 시연에서도 같은 규칙
      let brake = false; if (eng.hazard) { brake = true; cap = `${eng.hazard.emoji} ${ga(eng.hazard.label)} 지나갈 때까지 기다려요`; }
      // 핸들은 사람처럼 900°/s 로 돌리되, 연수 공식대로 '멈춰서 돌리고 움직인다'(끝까지 돌릴 때는 서서) — 그래야 평행·전면 보정이 정확히 맞는다
      const maxStep = 900 * dt, gap = target - this.steer; this.steer += Math.max(-maxStep, Math.min(maxStep, gap));
      if (Math.abs(gap) > 8) brake = true;   // 핸들이 목표에 거의 닿을 때까지는 서서 돌린다(옆 차가 큰 차일 때 여유가 8 cm 뿐)
      if (sigOfGear(eng.gear) !== signal) brake = true;   // 기어를 바꿀 땐 밟고 바꾼다(실차 시프트 록)
      this.caption = cap;
      return { steer: this.steer, signal, brake, hazardLights: true, caption: cap, done: false };
    }
  }

  // 돌발 동작 사진(3d/h_*.webp, 가로 5칸 × rows 줄. walk = 걷기 장수): px 1 m 의 화소 · pad 발밑 여백 · step 걸음 한 바퀴(두 걸음) 거리 m · sw 그늘 폭
  // 파일 이름 끝의 4 = 줄 수. 그림의 칸 배치를 바꾸면 이름도 바꾼다: 배포 중에 옛 코드와 새 그림이 섞이면 윗줄 다리가 같이 나온다(PM 2026-12-26)
  const HAZ_PIC = { walker: { k: "person4", px: 300, pad: 12, step: 1.3, sw: 0.75, rows: 4, walk: 16 }, child: { k: "child4", px: 420, pad: 12, step: 1.25, sw: 0.55, rows: 4, walk: 16 }, cart: { k: "cart", px: 300, pad: 12, step: 1.25, sw: 1.7, rows: 2, walk: 6 } };
  const hazPic = t => HAZ_PIC[t] || HAZ_PIC.walker;
  /** 지금 보일 칸: 0~5 걷기(간 거리로 골라 발이 미끄러지지 않는다) · 6 서기 · 7 인사 · 8, 9 놀람 · 10~19 걷기 이어서(어른 · 아이는 16장) */
  function hazFrame(hz) {
    if (hz.hitT >= 0 && hz.hitT < HIT_HOLD) return hz.hitT < 0.45 ? 8 : hz.hitT < 1.6 ? 9 : 6;
    if (hz.bowT > 0) return hz.bowT > 1.55 || hz.bowT < 0.4 ? 6 : 7;
    if (!(hz.hitT >= 0) && hz.crossed && hz.pauseLeft > 0) return 6;
    const n = Math.hypot(hz.vel[0], hz.vel[1]) || 1, d = (hz.pos[0] * hz.vel[0] + hz.pos[1] * hz.vel[1]) / n / hazPic(hz.type).step, w = hazPic(hz.type).walk, j = Math.floor((d - Math.floor(d)) * w) % w; return j < 6 ? j : j + 4;
  }
  return { START_HINT, BOW, HIT_HOLD, hazPic, hazFrame, SPECS, MODELS, TIERS, KINDS, ENV_LABEL, envOf, NEIGH, SIDES, HAZ, HAZ_TYPES, STAGES, CAR_COLORS, JITTER, Demo, stageTitle, build, collides, parked, headingDiff,
    obb, corners, intersects, inside, distPoint, bboxOf, ratio, frontOverhang, minR, wheelRad, step, body, rearCorners, frontCorners, path, bumper, turnErr, turnStop, Engine };
});
