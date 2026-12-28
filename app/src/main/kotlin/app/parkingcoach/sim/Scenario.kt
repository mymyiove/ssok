package app.parkingcoach.sim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 주차 과제(스테이지). site/preview/sim.js 의 build() 와 같은 수식 — 둘을 같이 고친다.
 * 좌표계: 미터, +x 오른쪽, +y 위(탑뷰), heading 0 = +x 방향.
 * 치수 근거: 주차장법 시행규칙 — 일반형 2.5×5.0(2019~), 확장형 2.6×5.2, 2019 이전 일반형 2.3×5.0, 평행 2.0×6.0,
 * 차로 너비 직각 6.0 · 45° 대향 3.5 · 60° 대향 4.5 · 평행 3.3. 초급은 넓게, 중급은 법정, 고급은 구축 주차장(좁은 칸)·어긋난 시작.
 */
enum class Kind(val label: String) { PERP_REV("후면 주차"), PERP_FWD("전면 주차"), PARALLEL("평행 주차"), ANGLED("사선 주차") }
enum class Neigh(val label: String) { NONE("옆 차 없음"), CARS("양옆 차"), PILLAR("기둥 + 양옆 차") }
enum class Side(val label: String) { R("오른쪽 칸"), L("왼쪽 칸") }

data class Tier(val name: String, val slotW: Double, val slotL: Double, val lane: Double, val gapExtra: Double, val aLane: Double, val tolDeg: Double, val offset: Double, val note: String, val backGap: Double = 0.4, val room: Double = 1.5) {
    companion object {
        val BEGINNER = Tier("초급", 3.0, 5.5, 9.0, 3.0, 6.5, 10.0, 0.0, "넓은 칸 3.0×5.5, 차로 9 m", backGap = 1.5, room = 3.0)   // 초급은 법정 칸보다 넓은 연습용 칸(PM 2026-10-27 "주차칸이 너무 좁다, 움직일 공간이 더 넓어야"), sim.js TIERS 와 같다
        val MIDDLE = Tier("중급", 2.7, 5.3, 7.5, 2.4, 5.5, 8.0, 0.0, "아파트 칸 2.7×5.3, 차로 7.5 m", backGap = 1.0)   // 요즘 아파트 확장형(PM 2026-10-27 "좁은 곳은 고급에")
        val ADVANCED = Tier("고급", 2.5, 5.0, 6.0, 1.8, 3.8, 5.0, 0.0, "최소 칸 2.5×5.0, 차로 6 m", backGap = 0.9)   // 법정 최소, 2.3 m 는 12·15번 slotW
        val ALL = listOf(BEGINNER, MIDDLE, ADVANCED)
    }
}

/** 돌발: ahead 범퍼에서 진행 방향으로 등장 거리, lat 옆에서 등장 거리, speed 가로지르는 속도, pause 경로 한가운데서 멈춰 서는 시간 */
enum class HazType(val label: String, val emoji: String, val ahead: Double, val lat: Double, val speed: Double, val pause: Double, val r: Double, val height: Double) {
    WALKER("보행자", "🚶", 3.0, 3.2, 1.3, 3.0, 0.25, 1.7),
    CHILD("아이", "🧒", 2.0, 1.8, 2.4, 2.5, 0.22, 1.1),
    CART("쇼핑카트", "🛒", 2.6, 2.6, 0.9, 6.0, 0.40, 1.0),
}

data class StageOpt(
    val kind: Kind, val tier: Tier, val neighbors: Neigh, val side: Side = Side.R,
    val hazards: Int = 0, val hazType: HazType? = null, val lane: Double? = null, val slotW: Double? = null,
    val no: Int = 0, val boss: Boolean = false,
) {
    val title: String get() {
        val bits = ArrayList<String>(); bits += kind.label
        if (side == Side.L) bits += if (neighbors == Neigh.PILLAR) "왼쪽 기둥 칸" else "왼쪽 칸"
        bits += if (kind == Kind.PARALLEL) (if (neighbors == Neigh.NONE) "앞뒤 차 없음" else if (tier == Tier.ADVANCED) "좁은 틈" else "앞뒤 차") else neighbors.label
        if (lane != null) bits += "차로 $lane m"
        if (hazards > 0) bits += if (hazards > 1) "돌발 ${hazards}회" else "돌발"
        return (if (no > 0) "$no. " else "") + "[${tier.name}] " + bits.joinToString(", ")
    }
}

object Stages {
    val ALL = listOf(
        StageOpt(Kind.PERP_REV, Tier.BEGINNER, Neigh.NONE, no = 1),
        StageOpt(Kind.PERP_REV, Tier.BEGINNER, Neigh.CARS, no = 2),
        StageOpt(Kind.PERP_FWD, Tier.BEGINNER, Neigh.NONE, no = 3),
        StageOpt(Kind.PARALLEL, Tier.BEGINNER, Neigh.NONE, no = 4),
        StageOpt(Kind.ANGLED, Tier.BEGINNER, Neigh.NONE, no = 5),
        StageOpt(Kind.PERP_REV, Tier.MIDDLE, Neigh.CARS, no = 6),
        StageOpt(Kind.PERP_FWD, Tier.MIDDLE, Neigh.CARS, no = 7),
        StageOpt(Kind.PERP_REV, Tier.MIDDLE, Neigh.CARS, hazards = 1, hazType = HazType.WALKER, no = 8),
        StageOpt(Kind.PARALLEL, Tier.MIDDLE, Neigh.CARS, no = 9),
        StageOpt(Kind.ANGLED, Tier.MIDDLE, Neigh.CARS, no = 10),
        StageOpt(Kind.PERP_REV, Tier.ADVANCED, Neigh.CARS, Side.L, hazards = 1, no = 11),
        StageOpt(Kind.PERP_REV, Tier.ADVANCED, Neigh.PILLAR, hazards = 1, hazType = HazType.CHILD, slotW = 2.3, no = 12),
        StageOpt(Kind.PERP_FWD, Tier.ADVANCED, Neigh.PILLAR, hazards = 1, slotW = 2.5, no = 13),
        StageOpt(Kind.PARALLEL, Tier.ADVANCED, Neigh.CARS, hazards = 1, hazType = HazType.CART, no = 14),
        StageOpt(Kind.PERP_REV, Tier.ADVANCED, Neigh.PILLAR, Side.L, hazards = 2, lane = 5.5, slotW = 2.3, no = 15, boss = true),
    )
}

/** 코칭 한 단계. cond = 이 단계를 떠나는 조건: X 공식 자리 도달 · R 가상 기어 R · F 가상 기어 D · > 핸들 오른쪽 400°↑ · < 왼쪽 400°↑ · 0 가운데(200°↓) · A 칸과 나란함 · D 칸과 45° */
data class CoachStep(val text: String, val cond: Char, val ok: String = "")   // text = 화면 · 음성 · 시연이 함께 쓰는 한 문장 · ok = 완료 이름(sim.js COACH 와 같다)

/** 공식 자리까지 D 로 다가가는 거리(m): 시작 때 칸이 앞에 보인다 (sim.js APPROACH 와 같다) */
const val APPROACH = 7.0

data class Obstacle(val box: OBB, val label: String, val isCar: Boolean = true, val color: Int = 0xFF8A8D94.toInt(), val model: String = "GRANDEUR")

/** sim.js 의 lcg 와 같은 난수(uint32 LCG) — 같은 seed 면 브라우저 시안과 같은 상황이 나온다 */
class Lcg(seed: Long) {
    private var s: Long = (seed and 0xFFFFFFFFL).let { if (it == 0L) 1L else it }
    init { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL }   // 워밍업 한 번: 작은 seed 의 첫 값 쏠림 제거 (sim.js lcg 와 같다)
    fun next(): Double { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; return s.toDouble() / 4294967296.0 }
}

data class Scenario(
    val title: String,
    val kind: Kind,
    val tier: Tier,
    val forward: Boolean,             // 주 진행 방향이 전진이면 전방 카메라 화면
    val slot: OBB,                    // 목표 칸
    val obstacles: List<Obstacle>,
    val marks: List<OBB>,             // 주차선만(장애물 아님)
    val start: Pose,
    val coach: List<CoachStep>,
    val tolDeg: Double,
    val hazards: Int,
    val hazType: HazType?,
    val bounds: OBB,                  // 화면 범위
    val env: String = "underground",  // underground | outdoor
    val seed: Long? = null,
    val lane: Double = 6.0,
    val formulaX: Double = 0.0,       // 공식대로라면 핸들을 끝까지 돌리는 뒷차축 x (끝난 뒤 비교용 · 코칭 'X' 조건)
    val swing: Double = PI / 4,       // 평행: 첫 번째로 꺾어 도는 각. 시작 자세에 맞춘다(코칭 'D' 조건)
    val approach: Double = APPROACH,  // 시작 → 공식 자리까지 D 로 다가가는 거리
    val room: Double = 1.5,           // 연습 구역 여유(화면 범위 밖으로 이만큼, 초급 3 m)
) {
    fun collides(body: OBB): Obstacle? = obstacles.firstOrNull { it.box.intersects(body) }
        ?: if (!body.inside(OBB(bounds.c, 0.0, bounds.hx + room, bounds.hy + room))) Obstacle(bounds, "구역 끝", isCar = false) else null   // 끝없이 후진해 사라지지 않게
    /** 끝났을 때 차 앞머리가 향할 쪽과의 차(0~180°). 전면은 칸 안쪽, 후면은 칸 바깥쪽이라 거꾸로 들어가면 180° */
    fun headingDiff(heading: Double): Double { val f = if (kind == Kind.PERP_FWD) slot.heading + PI else slot.heading; val dh = ((heading - f) % (2 * PI) + 2 * PI) % (2 * PI); return min(dh, 2 * PI - dh) }
    fun parked(body: OBB, heading: Double): Boolean =
        headingDiff(heading) < Math.toRadians(tolDeg) && body.inside(OBB(slot.c, slot.heading, slot.hx + 0.3, slot.hy + 0.15))

    companion object {
        /** 후면: 옆 차와 띄우는 거리 · 앞 벽 여유 · 가장 작은 각(sim.js REV) */
        const val REV_SIDE = 0.8; const val REV_FRONT = 0.4; const val REV_MIN = 30.0
        /** 이 자세에서 칸 쪽으로 끝까지 꺾어 후진하면 칸 가운데에서 얼마나 벗어나나(m, 음수 = 더 가야 한다). sim.js turnErr */
        fun turnErr(spec: CarSpec, slot: OBB, q: Pose): Double { val s = if (slot.c.y < 0) 1 else -1; return q.x - slot.c.x - spec.minTurnRadius * (1 - sin(q.heading * s)) }
        /** 지금 자세에서 칸 반대쪽으로 끝까지 꺾고 나아가면 설 자리(뒷차축) = 초록 선. sim.js turnStop */
        fun turnStop(spec: CarSpec, slot: OBB, q: Pose): Pose { val s = if (slot.c.y < 0) 1 else -1; val R = spec.minTurnRadius; val h0 = q.heading * s; val a = asin(((R - (q.x - slot.c.x) + R * sin(h0)) / (2 * R)).coerceIn(-1.0, 1.0))
            return Pose(slot.c.x + R * (1 - sin(a)), q.y + s * R * (cos(h0) - cos(a)), a * s) }
        // 코칭 표(PM 2026-10-27 "글자 극단적으로 줄여": 코치 ≤ 22자 · 연습 ≤ 24자 · 완료 이름 ≤ 8자) = sim.js COACH
        private val COACH: Map<String, List<CoachStep>> = mapOf(
            "perp_rev" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("핸들을 {L} 끝까지 돌려요", '<', "핸들 끝까지"), CoachStep("브레이크를 떼고 천천히 앞으로 가요", 'M', "전진"), CoachStep("뒷바퀴가 초록 선에 오면 멈춰요", 'W', "비스듬히"), CoachStep("브레이크를 밟은 채 R에 넣어요", 'R', "R"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 반대로"), CoachStep("브레이크를 떼고 천천히 후진해요", 'M', "후진"), CoachStep("천천히 들어가요", 'Z', "핸들 가운데로"), CoachStep("주차선 안까지 곧게 들어가요", 'E', "들어가기")),
            "perp_fwd" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("브레이크를 떼고 천천히 앞으로 가요", 'M', "전진"), CoachStep("천천히 들어가요", 'Z', "핸들 가운데로"), CoachStep("주차선 안까지 곧게 들어가요", 'E', "들어가기")),
            "perp_fwd_tight" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("차가 30도쯤 돌면 멈춰요", 'T', "30도"), CoachStep("브레이크를 밟은 채 R에 넣어요", 'R', "R"), CoachStep("핸들을 {L} 끝까지 돌려요", '<', "핸들 반대로"), CoachStep("2 m쯤 뒤로 빼요", 'B', "한 번 빼기"), CoachStep("브레이크를 밟은 채 D에 넣어요", 'F', "D"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("천천히 들어가요", 'Z', "핸들 가운데로"), CoachStep("주차선 안까지 곧게 들어가요", 'E', "들어가기")),
            "parallel" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("브레이크를 밟은 채 R에 넣어요", 'R', "R"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("브레이크를 떼고 천천히 후진해요", 'M', "후진"), CoachStep("차가 45도쯤 돌면 멈춰요", 'D', "45도"), CoachStep("핸들을 {L} 끝까지 돌려요", '<', "핸들 반대로"), CoachStep("연석과 나란해지면 멈춰요", 'E', "나란히")),
            "parallel_none" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("브레이크를 밟은 채 R에 넣어요", 'R', "R"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("브레이크를 떼고 천천히 후진해요", 'M', "후진"), CoachStep("차가 45도쯤 돌면 멈춰요", 'D', "45도"), CoachStep("핸들을 {L} 끝까지 돌려요", '<', "핸들 반대로"), CoachStep("연석과 나란해지면 멈춰요", 'E', "나란히")),
            "angled" to listOf(CoachStep("앞 범퍼가 초록 선에 오면 멈춰요", 'X', "자리 잡기"), CoachStep("핸들을 {R} 끝까지 돌려요", '>', "핸들 끝까지"), CoachStep("브레이크를 떼고 천천히 앞으로 가요", 'M', "전진"), CoachStep("천천히 들어가요", 'Z', "핸들 가운데로"), CoachStep("주차선 안까지 곧게 들어가요", 'E', "들어가기")),
        )

        val CAR_COLORS = intArrayOf(0xFFE8E8EA.toInt(), 0xFFC9CCD2.toInt(), 0xFF2B2D33.toInt(), 0xFF6B6F78.toInt(), 0xFF3D5A99.toInt(), 0xFF8A2B2B.toInt(), 0xFFD8D2C2.toInt(), 0xFF4A5D4F.toInt())
        private data class Jit(val x: Double, val y: Double, val h: Double, val nb: Double)
        private val JITTER = mapOf("초급" to Jit(0.15, 0.1, 2.0, 0.12), "중급" to Jit(0.25, 0.15, 3.0, 0.15), "고급" to Jit(0.4, 0.2, 4.0, 0.15))
        private fun mirror(b: OBB) = OBB(Vec(b.c.x, -b.c.y), -b.heading, b.hx, b.hy)

        /** 환경: 지하 60% · 지상 40%. 고급은 지상 몫을 지상 20 · 밤 12 · 비 8 로 나눈다 (sim.js envOf 와 같은 식) */
        fun envOf(r: Double, tier: Tier): String = if (r < 0.6) "underground" else if (tier != Tier.ADVANCED) "outdoor" else if (r < 0.8) "outdoor" else if (r < 0.92) "night" else "rain"
        /** seed 를 주면 매번 다른 상황(시작 자세·옆 차 자리·색·지하/지상). null 이면 정본 자리(테스트·공식 검증 기준). */
        /** noStartJitter: 시연용 — 옆 차·색은 seed 대로, 시작 자세만 공식 자리 */
        fun build(spec: CarSpec, opt: StageOpt, seed: Long? = null, noStartJitter: Boolean = false): Scenario {
            val T = opt.tier; val SW = opt.slotW ?: T.slotW; val SL = T.slotL; val R = spec.minTurnRadius
            val lcg = seed?.let { Lcg(it) }; val rng = { lcg?.next() ?: 0.5 }; val J = JITTER.getValue(T.name); val rnd = { a: Double -> (rng() - 0.5) * 2 * a }
            val env = if (lcg == null) "underground" else envOf(rng(), T)
            val colorOf = { CAR_COLORS[(rng() * CAR_COLORS.size).toInt() % CAR_COLORS.size] }
            val modelOf = { CarSpec.MODELS[(rng() * CarSpec.MODELS.size).toInt() % CarSpec.MODELS.size] }
            // 옆 차 = 현대차 셋 중 하나, 실제 치수. 평행 앞뒤 차는 차 길이와 무관하게 틈이 같도록 범퍼 선 기준(bumperAt ±1)으로 놓는다.
            fun car(c: Vec, h: Double, label: String, bumperAt: Int = 0): Obstacle {
                // 평행에선 앞뒤 차를 틈 방향으로 흔들지 않는다(고급 틈은 한 번에 들어가는 최소)
                val u = Vec(cos(h), sin(h)); val v = Vec(-sin(h), cos(h)); val dl0 = if (opt.kind == Kind.PARALLEL) rnd(0.0) else rnd(J.nb * 1.6); val dw = rnd(J.nb * 0.6)
                val color = colorOf(); val M = modelOf(); val hx = M.length / 2; val hy = M.width / 2; val room = maxOf(0.0, SL / 2 - hx - 0.06); val dl = dl0.coerceIn(-room, room); val shift = bumperAt * hx
                return Obstacle(OBB(c + u * (dl + shift) + v * dw, h, hx, hy), label, isCar = true, color = color, model = M.key)
            }
            var formulaX = 0.0; var swing = PI / 4
            val lane = opt.lane ?: when { opt.kind == Kind.ANGLED -> T.aLane; opt.kind == Kind.PERP_FWD && opt.neighbors != Neigh.NONE -> maxOf(T.lane, 6.5); else -> T.lane }
            val obs = ArrayList<Obstacle>(); val marks = ArrayList<OBB>()
            var slot: OBB; var start: Pose; var forward = false; var coachKey = when (opt.kind) { Kind.PERP_REV -> "perp_rev"; Kind.PERP_FWD -> "perp_fwd"; Kind.PARALLEL -> "parallel"; Kind.ANGLED -> "angled" }
            when (opt.kind) {
                Kind.PERP_REV, Kind.PERP_FWD -> {
                    forward = opt.kind == Kind.PERP_FWD
                    if (forward && opt.neighbors != Neigh.NONE) coachKey = "perp_fwd_tight"
                    slot = OBB(Vec(0.0, -SL / 2), PI / 2, SL / 2, SW / 2)
                    // 기둥 자리 1 m 만큼 그쪽 칸은 선과 차가 같이 밀린다(sim.js off)
                    val pillarSide = if (forward) -1.0 else 1.0; val hasPillar = opt.neighbors == Neigh.PILLAR; val off = { k: Int -> if (hasPillar && Math.signum(k.toDouble()) == pillarSide) pillarSide else 0.0 }
                    for (k in listOf(-2, -1, 1, 2)) marks += OBB(Vec(k * SW + off(k), -SL / 2), PI / 2, SL / 2, SW / 2)
                    obs += Obstacle(OBB(Vec(0.0, -SL - T.backGap), 0.0, 9.0, 0.25), "벽", isCar = false)   // 뒤 벽 거리는 난이도별(sim.js backGap)
                    obs += Obstacle(OBB(Vec(0.0, lane + 0.3), 0.0, 12.0, 0.3), "벽", isCar = false)
                    // 기둥은 입구 모서리. 후면은 회전 안쪽(오른쪽), 전면은 접근 쪽(왼쪽) — 전면에서 바깥쪽 기둥은 한 번에 들어갈 수 없는 기하.
                    if (hasPillar) obs += Obstacle(OBB(Vec(pillarSide * (SW / 2 + 0.5), -0.5), 0.0, 0.3, 0.3), "기둥", isCar = false)
                    if (opt.neighbors != Neigh.NONE) {
                        obs += car(Vec(-SW + off(-1), -SL / 2), PI / 2, "옆 차")
                        obs += car(Vec(SW + off(1), -SL / 2), PI / 2, "옆 차")
                        if (lcg != null) for (k in listOf(-2, 2)) if (rng() < 0.7) obs += car(Vec(k * SW + off(k), -SL / 2), PI / 2, "옆 차")
                    }
                    // 전면에 옆 차가 있으면 반대쪽(먼 벽 쪽)으로 붙여서 시작 — 연수 공식 '전면주차는 바깥쪽으로 최대한 붙여서'
                    val y0 = if (forward) lane / 2 + 0.2 + (if (opt.neighbors != Neigh.NONE) 0.7 else 0.0) else REV_SIDE + spec.width / 2
                    // 후면(PM 2026-12-28): 옆 차와 0.8 m 띄워 곧게 가다가 칸 반대쪽으로 끝까지 꺾어 swing 만큼 비스듬히 나간 뒤, 칸 쪽으로 끝까지 꺾어 후진한다.
                    // swing 은 섰을 때 뒷차축이 칸 앞쪽 선에 오는 각. 앞이 벽에 0.4 m 안으로 가까워지는 좁은 통로에서는 그만큼 덜 꺾는다(sim.js 와 같다)
                    if (!forward) { swing = asin(1 - SW / 2 / R); val f = spec.length - spec.rearOverhang; while (swing > Math.toRadians(REV_MIN) && y0 + R * (1 - cos(swing)) + f * sin(swing) + spec.width / 2 * cos(swing) > lane - REV_FRONT) swing -= Math.toRadians(0.5) }
                    // 전면: 뒷차축이 칸 중심선에서 R 뒤일 때 가득 꺾으면 정렬(옆 차 없을 때). 그 1 m 전에서 시작.
                    formulaX = if (forward) (if (opt.neighbors == Neigh.NONE) -R else -R + 2.5) else R * (1 - 2 * sin(swing))
                    start = Pose(formulaX - APPROACH, y0, 0.0)   // 칸이 앞에 보이는 자리에서 D 로 다가가 자리를 잡는다
                }
                Kind.PARALLEL -> {
                    val gap = spec.length + T.gapExtra; val W = 2.3; val cy = -W / 2          // 평행 칸 폭 2.3(법정 2.0 + 연석 여유)
                    slot = OBB(Vec(0.0, cy), 0.0, gap / 2, W / 2)
                    obs += Obstacle(OBB(Vec(0.0, -W - 0.15), 0.0, 12.0, 0.15), "연석", isCar = false)
                    if (opt.neighbors != Neigh.NONE) { obs += car(Vec(gap / 2 + 0.1, cy), 0.0, "앞차", 1); obs += car(Vec(-(gap / 2 + 0.1), cy), 0.0, "뒤차", -1) }
                    else coachKey = "parallel_none"
                    // 45° 두 번 꺾는 공식: 옆으로 2·R(1−cos45°) 들어간다 → 시작 y 를 거기에 맞춘다. 뒷차축 = 앞차 뒷범퍼 선(= 칸 앞 끝).
                    formulaX = gap / 2
                    start = Pose(formulaX - APPROACH, cy + 2 * R * (1 - cos(PI / 4)), 0.0)
                }
                Kind.ANGLED -> {
                    forward = true
                    val h = -PI / 4; val s2 = sqrt(0.5); val cy = -(SL / 2 + SW / 2) * s2          // 칸 윗 모서리가 y=0 (차로 가장자리)
                    slot = OBB(Vec(0.0, cy), h, SL / 2, SW / 2)
                    val pitch = SW * sqrt(2.0)
                    for (k in listOf(-2, -1, 1, 2)) marks += OBB(Vec(k * pitch, cy), h, SL / 2, SW / 2)
                    if (opt.neighbors != Neigh.NONE) { obs += car(Vec(-pitch, cy), h, "옆 차"); obs += car(Vec(pitch, cy), h, "옆 차"); if (lcg != null) for (k in listOf(-2, 2)) if (rng() < 0.7) obs += car(Vec(k * pitch, cy), h, "옆 차") }
                    obs += Obstacle(OBB(Vec(0.0, cy - (SL / 2) * s2 - SW / 2 * s2 - T.backGap), 0.0, 14.0, 0.25), "벽", isCar = false)
                    obs += Obstacle(OBB(Vec(0.0, lane + 0.3), 0.0, 14.0, 0.3), "벽", isCar = false)
                    // 45° 가득 꺾으면 y 가 R(1−cos45°) 내려가고 x 가 R·sin45° 나아간다. 그 끝이 칸 축 위에 오도록 꺾는 점을 잡고 1 m 전에서 시작.
                    val y0 = lane / 2 + 0.2; val yEnd = y0 - R * (1 - s2)
                    val sAxis = -(yEnd - cy) / s2; val xEnd = sAxis * s2
                    formulaX = xEnd - R * s2
                    start = Pose(formulaX - APPROACH, y0, 0.0)
                }
            }
            if (lcg != null) { val dx = rnd(J.x); val dy = rnd(J.y); val dh = Math.toRadians(rnd(if (opt.kind == Kind.PARALLEL) min(J.h, 1.5) else if (opt.kind == Kind.PERP_REV) min(J.h, 1.0) else J.h)); if (!noStartJitter) start = Pose(start.x + dx, start.y + dy, start.heading + dh) }
            // 멈출 자리는 실제 시작 자세에 맞춘다: 그 각에서 끝까지 꺾은 원이 칸 가운데로 끝나는 x. h = 0 이면 위 공식 그대로 (sim.js 와 같다)
            run { val h = start.heading; val t = tan(h); val cy = slot.c.y; val s2 = sqrt(0.5)
                when (opt.kind) {
                    Kind.ANGLED -> formulaX = (cy - 2 * R * s2 - R * sin(h) + R * cos(h) - start.y + start.x * t) / (1 + t)
                    Kind.PARALLEL -> { val x0 = formulaX; repeat(4) { swing = acos(((cos(h) + 1 - (start.y + (formulaX - start.x) * t - cy) / R) / 2).coerceIn(0.6, 0.8)); formulaX = x0 + 2 * R * (sin(swing) - s2) - R * sin(h) } }
                    Kind.PERP_REV -> formulaX += R * sin(h)
                    else -> formulaX -= R * sin(h)
                } }
            // 고급은 자리가 좁다: 지킬 수 있는 문장으로(sim.js HARD 와 같다)
            val hard = if (opt.tier.name != "고급") emptyMap() else when (coachKey) { "perp_fwd_tight" -> mapOf('B' to "브레이크를 떼고 천천히 후진해요"); "parallel" -> mapOf('E' to "뒤차에 가까워지면 멈춰요"); else -> emptyMap() }
            var coach = COACH.getValue(coachKey).map { s -> hard[s.cond]?.let { s.copy(text = it) } ?: s }
            val flip = opt.side == Side.L
            if (flip) {
                slot = mirror(slot)
                for (i in obs.indices) obs[i] = obs[i].copy(box = mirror(obs[i].box))
                for (i in marks.indices) marks[i] = mirror(marks[i])
                start = Pose(start.x, -start.y, -start.heading)
                coach = coach.map { CoachStep(it.text, when (it.cond) { '>' -> '<'; '<' -> '>'; else -> it.cond }, it.ok) }
            }
            val rw = if (flip) "왼쪽" else "오른쪽"; val lw = if (flip) "오른쪽" else "왼쪽"
            coach = coach.map { CoachStep(it.text.replace("{R}", rw).replace("{L}", lw), it.cond, it.ok) }
            // 화면 범위: 긴 벽은 세로 범위에만 넣는다
            val walls = obs.filter { it.box.hx > 5 }
            val rest = listOf(slot) + obs.filter { it.box.hx <= 5 }.map { it.box } + marks + listOf(CarModel(spec).body(start), CarModel(spec).body(Pose(formulaX, start.y, 0.0))) + (if (opt.kind == Kind.PERP_REV) listOf(CarModel(spec).body(turnStop(spec, slot, Pose(formulaX, start.y, start.heading)))) else emptyList())
            var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
            rest.forEach { b -> b.corners().forEach { p -> x0 = min(x0, p.x); y0 = min(y0, p.y); x1 = maxOf(x1, p.x); y1 = maxOf(y1, p.y) } }
            var bx = (x1 - x0) / 2 + 0.4; var by = (y1 - y0) / 2 + 0.4; var cx = (x0 + x1) / 2; var cyb = (y0 + y1) / 2
            if (walls.isNotEmpty()) {
                var wy0 = cyb - by; var wy1 = cyb + by
                walls.forEach { w -> w.box.corners().forEach { p -> wy0 = min(wy0, p.y); wy1 = maxOf(wy1, p.y) } }
                cyb = (wy0 + wy1) / 2; by = (wy1 - wy0) / 2 + 0.2
            }
            return Scenario(opt.title, opt.kind, T, forward, slot, obs, marks, start, coach, T.tolDeg, opt.hazards, opt.hazType, OBB(Vec(cx, cyb), 0.0, bx, by), env, seed, lane, formulaX, swing, APPROACH, T.room)
        }

        fun all(spec: CarSpec) = Stages.ALL.map { build(spec, it) }
    }
}
