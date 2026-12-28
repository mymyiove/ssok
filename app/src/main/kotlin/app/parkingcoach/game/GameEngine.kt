package app.parkingcoach.game

import app.parkingcoach.sim.CarModel
import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.HazType
import app.parkingcoach.sim.OBB
import app.parkingcoach.sim.Pose
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Vec
import app.parkingcoach.vehicle.GearState
import app.parkingcoach.vehicle.Signal
import app.parkingcoach.vehicle.VehicleState
import app.parkingcoach.sim.Lcg
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin

enum class Phase { READY, DRIVING, PARKED, HIT, ENDED }   // ENDED = P 를 눌렀지만 칸에 못 들어감

/** 부딪힌 때와 자리(결과의 빨간 점) */
data class HitPoint(val t: Double, val p: Vec)
data class TracePoint(val t: Double, val steeringDeg: Double, val pose: Pose, val v: Double)

/** 돌발(사람·아이·카트): 옆에서 나와 경로 한가운데서 잠깐 멈춰 선 뒤 지나간다. */
class Hazard(val type: HazType, val origin: Vec, val nrm: Vec, side: Double, val lat: Double = type.lat) {   // lat: 벽·차를 피해 당긴 옆 거리(sim.js spawnHazard)
    var pos: Vec = origin + nrm * (lat * side)
    val vel: Vec = nrm * (-type.speed * side)
    var crossed = false
    var pauseLeft = type.pause
    var life = (2 * lat + 1.0) / type.speed + type.pause
    var wasStopped = false; private set
    var halted = false                           // 돌발이 있는 동안 한 번이라도 섰나
    var bowT = 0.0; private set                  // 남은 인사 시간(차가 멈추면 BOW)
    var hitT = -1.0; private set                 // 부딪힌 뒤 지난 시간(안 부딪혔으면 -1)
    var away = Vec(0.0, 0.0); private set        // 부딪혔을 때 물러설 쪽
    /** 차가 멈췄다: 그 자리에서 인사하고 바로 지나간다(PM 2026-12-24) */
    fun stopped() { if (!wasStopped) { wasStopped = true; bowT = BOW; life += BOW } }
    fun hit(car: Pose) { hitT = 0.0; bowT = 0.0; val f = Vec(cos(car.heading), sin(car.heading)); val k = Math.signum((pos - Vec(car.x, car.y)).dot(f)).let { if (it == 0.0) 1.0 else it }; away = f * k }
    /** 부딪힌 뒤: 놀라서 물러섰다가 지나간다. 다 지나가면 true */
    fun afterHit(dt: Double, braked: Boolean, blocked: (Vec) -> Boolean): Boolean {
        hitT = if (!braked && hitT < HIT_HOLD) minOf(hitT + dt, HIT_HOLD - 0.01) else hitT + dt   // 브레이크를 밟을 때까지 기다린다
        val q = if (hitT < HIT_BACK) pos + away * dt else if (hitT < HIT_HOLD) pos else pos + vel * dt
        val wall = blocked(q); if (!wall) pos = q
        return hitT >= HIT_HOLD && (wall || hitT > HIT_HOLD + (lat + 0.6) / type.speed)
    }
    /** 동작 사진(preview/3d/h_*.webp, 가로 5칸)에서 지금 보일 칸: 0~5 걷기 · 6 서기 · 7 인사 · 8, 9 놀람 · 10~19 걷기 이어서(어른 · 아이는 16장). sim.js hazFrame 과 같다 */
    fun frame(): Int {
        if (hitT >= 0 && hitT < HIT_HOLD) return if (hitT < 0.45) 8 else if (hitT < 1.6) 9 else 6
        if (bowT > 0) return if (bowT > 1.55 || bowT < 0.4) 6 else 7
        if (hitT < 0 && crossed && pauseLeft > 0) return 6
        val d = pos.dot(vel) / type.speed / (if (type == HazType.WALKER) 1.3 else 1.25); val w = if (type == HazType.CART) 6 else 16; val j = ((d - Math.floor(d)) * w).toInt() % w; return if (j < 6) j else j + 4
    }
    companion object { const val BOW = 2.0; const val HIT_BACK = 0.5; const val HIT_HOLD = 2.0 }   // sim.js 와 같은 값
    fun advance(dt: Double) {
        life -= dt
        if (bowT > 0) { bowT -= dt; if (bowT <= 0) pauseLeft = 0.0 }
        if (bowT > 0) { /* 인사하는 동안 서 있는다 */ } else if (!crossed) {
            val next = pos + vel * dt
            val s0 = (pos - origin).dot(nrm); val s1 = (next - origin).dot(nrm)
            if (Math.signum(s0) != Math.signum(s1)) { crossed = true; pos = origin } else pos = next
        } else if (pauseLeft > 0) pauseLeft -= dt
        else pos += vel * dt
    }
}

data class HazStats(var total: Int = 0, var hit: Int = 0, var avoided: Int = 0, var missed: Int = 0)

data class GameSnapshot(
    val phase: Phase,
    val pose: Pose,
    val body: OBB,
    val steeringDeg: Double,
    val v: Double,
    val hint: String,
    val hits: Int,
    val elapsed: Double,
    val coachStep: Int,
    val coachCount: Int,
    val reverse: Boolean,
    val hazard: Hazard?,
    val hazStats: HazStats,
    val flash: String?,
    val gear: String = "N",          // 들어간 가상 기어 D/N/R (레버 ≠ 기어: D·R 은 브레이크를 밟아야 들어간다)
    val gearRefused: Boolean = false, // 이번 틱에 브레이크 없이 D·R 을 넣으려 했다
    val inSlot: Boolean = false,      // 칸에 들어옴 → 브레이크 밟고 N 이면 끝
    val brakeDepth: Double = 1.0,
)

/**
 * 규칙(PM 2026-10-25 · 방향 10-27): 오토 차 주차처럼 '브레이크를 밟은 채 시작 → 기어로 방향(입력 signal 칸: RIGHT = D 전진, LEFT = R 후진, 화면 레버가 넣는다 PM 2026-11-03) → 브레이크를 떼면
 * 크리핑 속도(0.45 m/s)로 움직이고 밟으면 선다'. 가속 페달 없음. 브레이크를 한 번 밟기 전에는 기어를 넣어도 움직이지 않는다.
 * 기어가 P 가 아니면 멈춘다(정차 전용 앱 정책). site/preview/sim.js Engine 과 같은 규칙.
 */
class GameEngine(spec: CarSpec, steeringSign: Double = 1.0, private val seed: Long = 7L) {
    val model = CarModel(spec, steeringSign)
    var scenario: Scenario = Scenario.build(spec, app.parkingcoach.sim.Stages.ALL[0]); private set
    var pose: Pose = scenario.start; private set
    var phase = Phase.READY; private set
    var hits = 0; private set
    var elapsed = 0.0; private set
    var travelled = 0.0; private set
    val trace = ArrayList<TracePoint>(); val hitAt = ArrayList<HitPoint>()
    var hazard: Hazard? = null; private set
    val hazStats = HazStats(); private var touch: Pair<String, Double>? = null
    private var hazPlan = ArrayList<Pair<Double, HazType>>()
    private var rng = Lcg(seed)
    private var coachStep = 0
    private var stepAt = 0.0; private var stepTrav = 0.0
    private class Rec(var hit: String?) { var segs: List<app.parkingcoach.sim.Planner.Seg>? = null; var at = 0.0; var early = false; var off = false; var inn = false; var ban: String? = null; var banAt = 0.0; var fine = false; var why = 0.0 }
    /** 순서대로 했는데 어긋나 길을 다시 찾는 중(단계 숫자가 안내와 맞지 않는다) */
    val rerouting get() = rec != null
    /** 벽 · 차에 닿아 있는 중(구역 끝 제외) */ val touching get() = rec?.hit.let { it != null && it != "구역 끝" }
    var lost = false; private set   // 길을 못 찾아 끝내라고 했다
    private var rec: Rec? = null; val recovering get() = rec != null; private var hdMin = 9.0; private var replans = 0; private val tried = ArrayList<Pair<Pose, String>>(); private var refits = 0; private var clock = 0.0; private var cue = -1; private var halt: String? = null; private var haltBy: String? = null; private var haltTill = Double.MAX_VALUE; var over = false; private set; private var met = false; private var told = ""
    var hint = ""
    var lastV = 0.0; private set
    private var lastReverse = true
    private var flash: String? = null
    var firstLock: Pose? = null; private set        // 처음 핸들을 끝까지(500°↑) 돌렸을 때 자세 — 공식 자리와 비교
    var dirChanges = 0; private set                 // 전후진 전환 횟수(보정)
    var steerFlips = 0; private set                 // 핸들 방향 뒤집기 횟수
    private var lastDir = 0; private var lastSteerSign = 0
    var started = false; private set                 // 브레이크를 한 번 밟았나(출발 조건)
    var gear = "N"; private set                      // 가상 기어(들어간 것). sim.js Engine.gear 와 같은 규칙
    var inSlot = false; private set
    private var gearRefused = false; private var brakeD = 1.0; private var gearBlocked = false
    val startHint = "비상등을 켜 보세요"
    var hazLightsBeforeLock = false; private set       // 처음 핸들을 끝까지 돌리기 전에 비상등을 켰나(주차 전 알림)

    val speed = 0.45  // m/s ≈ 1.6 km/h. 문장을 읽고 0.8초 뒤에 밟아도 늦지 않는 속도(평행은 2/3)
    companion object { /** 조사 이/가 (sim.js ga 와 같다) */ fun ga(w: String) = w + if ((w.last().code - 0xAC00) % 28 != 0) "이" else "가"
        const val BRAKE_STOP = 0.6; const val CREEP_TAU = 1.0; /** 깜빡이 레버 = 가상 기어(PM 2026-10-27, 컬럼 레버와 같은 방향): 레버 위(오른쪽) = D · 아래(왼쪽) = R. 종전 왼쪽 = D 는 뒤집었다 */ fun sigOfGear(g: String) = when (g) { "D" -> Signal.RIGHT; "R" -> Signal.LEFT; else -> Signal.OFF } }
    private var restAt = -1.0
    val sessionLimitSec = 300.0  // EPS 과부하·드라이 스티어링 고려: 5분

    /** 밟음/뗌 브레이크(실차 신호)의 속도: 밟으면 바로 정지(돌발 대응, PM 2026-12-01), 떼면 크리핑까지 서서히 — 처음에 붙고 갈수록 완만하게(시정수 CREEP_TAU 1초: 0.3초 0.56 · 1초 1.4 · 2초 1.9 · 3초 2.1 km/h) */
    private var rampV = 0.0
    private fun ramp(target: Double, dt: Double): Double {
        rampV = if (abs(target) <= abs(rampV) || target * rampV < 0) target   // 느려지거나 방향이 바뀌면 바로
                else { val n = rampV + (target - rampV) * (1 - exp(-dt / CREEP_TAU)); if (abs(target - n) < 0.005) target else n }
        return rampV
    }

    fun load(s: Scenario) { scenario = s; reset() }
    fun reset() {
        pose = scenario.start; phase = Phase.READY; hits = 0; elapsed = 0.0; travelled = 0.0; trace.clear(); hitAt.clear()
        restAt = -1.0; coachStep = 0; stepAt = 0.0; stepTrav = 0.0; rec = null; lost = false; replans = 0; tried.clear(); refits = 0; clock = 0.0; cue = -1; halt = null; haltBy = null; haltTill = Double.MAX_VALUE; hdMin = 9.0; over = false; met = false; told = ""; hint = startHint; started = false; hazLightsBeforeLock = false; lastV = 0.0; rampV = 0.0; lastReverse = false   // 어느 주차나 앞으로 가며 시작한다
        gear = "N"; inSlot = false; gearRefused = false; brakeD = 1.0
        hazard = null; hazStats.total = 0; hazStats.hit = 0; hazStats.avoided = 0; hazStats.missed = 0; touch = null; rng = Lcg(seed); hazPlan.clear()
        firstLock = null; dirChanges = 0; steerFlips = 0; lastDir = 0; lastSteerSign = 0
        val types = HazType.values()
        for (i in 0 until scenario.hazards) hazPlan += (1.2 + rng.next() * 1.3 + i * 2.2) to (scenario.hazType ?: types[(rng.next() * types.size).toInt() % types.size])
    }

    private fun blocked(q: Vec, r: Double) = scenario.obstacles.any { it.box.distTo(q) < r + 0.4 }   // 몸·카트 폭까지 여유(sim.js blocked)
    private fun spawnHazard(type: HazType, v: Double) {
        val rev = v < 0; val dir = if (rev) -1.0 else 1.0
        val fwd = Vec(cos(pose.heading) * dir, sin(pose.heading) * dir); val nrm = Vec(-sin(pose.heading), cos(pose.heading))
        val side = if (rng.next() < 0.5) 1.0 else -1.0
        val origin = model.bumper(pose, rev) + fwd * type.ahead
        // 시작점이 벽·차 안이면 길 쪽으로 당긴다(양쪽 중 더 멀리서 나올 수 있는 쪽) — sim.js 와 같다
        fun free(s: Double): Double { var l = type.lat; while (l >= 0.6) { if (!blocked(origin + nrm * (l * s), type.r)) return l; l -= 0.1 }; return 0.6 }
        val la = free(side); val lb = free(-side); val sd = if (lb > la) -side else side
        hazard = Hazard(type, origin, nrm, sd, maxOf(la, lb))
        hazStats.total++; hint = "${type.emoji} ${type.label}! 멈춰요"; flash = type.label
    }

    fun tick(vs: VehicleState, dt: Double): GameSnapshot {
        flash = null; clock += dt
        if (phase == Phase.PARKED || phase == Phase.ENDED) return snapshot(vs)
        if (vs.gear == GearState.OTHER && vs.sourceName == "pleos") { hint = "기어를 P에 두면 계속할 수 있어요"; gearBlocked = true; lastV = 0.0; rampV = 0.0; return snapshot(vs) }   // UNKNOWN(아직 못 읽음)은 막지 않는다
        if (gearBlocked) { gearBlocked = false; hint = if (started) scenario.coach[minOf(coachStep, scenario.coach.size - 1)].text else startHint }   // P 로 돌아오면 안내문도 돌아온다(PC 실측 커밋 ad0f7b7 의 hintBeforeGear 와 같은 뜻, 2026-10-27 합침)
        if (vs.hazardLights && firstLock == null) hazLightsBeforeLock = true
        // 실차 규칙(PM 2026-10-25): 가상 기어 D·R 은 브레이크를 밟고 있어야 들어간다(시프트 록), N 은 언제나. 살살 밟으면 느리게(60% 부터 정지). 들어온 뒤 브레이크 + N 이면 끝.
        val bd = (vs.brakeDepth?.toDouble() ?: (if (vs.brake) 1.0 else 0.0)).coerceIn(0.0, 1.0); val braked = bd >= BRAKE_STOP; brakeD = bd; gearRefused = false
        val want = when (vs.signal) { Signal.RIGHT -> "D"; Signal.LEFT -> "R"; else -> "N" }
        if (want != gear) { if (want == "N" || braked) gear = want else gearRefused = true }
        if (gear == "R") lastReverse = true else if (gear == "D") lastReverse = false   // 카메라·가이드라인은 들어간 기어를 따른다
        if (!started) { if (braked) { started = true; hint = scenario.coach.first().text } else { lastV = 0.0; rampV = 0.0; return snapshot(vs) } }
        // 끝내기 = P 버튼(PM 2026-10-27, 멈춘 상태에서만, finish()). 시연(autoPark)만 들어온 뒤 브레이크 + N 이면 저절로 끝
        if (autoPark && inSlot && braked && gear == "N") { phase = Phase.PARKED; hint = doneText(); lastV = 0.0; rampV = 0.0; return snapshot(vs) }   // 서 있으니 0(계기판에 2 km/h 가 남던 것, 에뮬레이터 2026-11-03) — sim.js 와 같다
        val creep = (if (aligning(vs.steeringDeg.toDouble())) speed * 0.4 else if (scenario.kind == app.parkingcoach.sim.Kind.PARALLEL || rec != null) speed * 2 / 3 else speed) * maxOf(0.0, 1 - bd / BRAKE_STOP)
        val target = when (gear) { "D" -> creep; "R" -> -creep; else -> 0.0 }
        // 실차 브레이크는 밟음/뗌 두 값뿐(Pleos SDK BrakePedalStatus, 2026-12-01 에뮬레이터 확인): 밟으면 바로 서고 떼면 크리핑까지 서서히 오른다 → 짧게 떼었다 밟아 속도를 조절(PM 2026-12-01). 강도(brakeDepth)가 오는 화면 페달·시연은 그대로
        val v = if (vs.brakeDepth == null && vs.sourceName == "pleos") ramp(target, dt) else { rampV = target; target }
        // 돌발: 움직이는 중 계획된 거리에서 등장, 옆에서 가로질러 와 경로 위에 잠깐 선다
        val hz = hazard
        if (hz != null) {
            if (hz.hitT >= 0) {   // 놀라서 물러섰다 지나가는 동안 차는 서 있는다
                rampV = 0.0; phase = Phase.HIT; lastV = 0.0
                hint = "${hz.type.emoji} " + if (braked) "${ga(hz.type.label)} 지나갈 때까지 기다려요" else "${hz.type.label}와 부딪혔어요. 멈춰요"
                if (hz.afterHit(dt, braked) { blocked(it, hz.type.r) }) { hazard = null; hint = "다시 천천히 가요"; stepAt = elapsed; phase = Phase.DRIVING }
                return snapshot(vs)
            }
            hz.advance(dt); if (v == 0.0) hz.halted = true; if (hz.crossed && hz.pauseLeft <= 0 && blocked(hz.pos, hz.type.r)) hz.life = 0.0   // 건너간 뒤 벽·차에 닿으면 사라진다
            val d = model.body(pose).distTo(hz.pos)
            if (d <= hz.type.r + 0.1) {
                if (v != 0.0) { hits++; hitAt += HitPoint(elapsed, hz.pos); hazStats.hit++; phase = Phase.HIT; hint = "${hz.type.emoji} ${hz.type.label}와 부딪혔어요. 멈춰요"; hz.hit(pose); lastV = 0.0; rampV = 0.0; return snapshot(vs) }
            } else if (v == 0.0 && d < 3.0 && !hz.wasStopped) { hz.stopped(); hint = "${hz.type.emoji} ${ga(hz.type.label)} 지나갈 때까지 기다려요" }
            if (hazard != null && hz.life <= 0) { hazard = null; if (hz.halted) hazStats.avoided++ else hazStats.missed++; hint = if (hz.halted) "잘 멈췄어요. 이어서 가요" else "지나갔어요. 다음엔 바로 멈춰요"; stepAt = elapsed }
        } else if (v != 0.0 && hazPlan.isNotEmpty() && travelled >= hazPlan[0].first) spawnHazard(hazPlan.removeAt(0).second, v)

        if (v != 0.0) {
            if (phase == Phase.READY) phase = Phase.DRIVING
            val next = model.step(pose, vs.steeringDeg.toDouble(), v, dt)
            val body = model.body(next)
            val hit = scenario.collides(body)
            if (hit != null) {
                // 닿은 채 밀고 있으면 한 번이다: 0.3 m 넘게 떨어졌다 다시 닿아야 또 센다(sim.js 와 같다, 외부 평가 23차)
                if (hit.label != "구역 끝") { val t = touch; if (t == null || t.first != hit.label || travelled - t.second > 0.3) { hits++; hitAt += HitPoint(elapsed, body.touchPoint(hit.box)) }; touch = hit.label to travelled }
                phase = Phase.HIT; rec = Rec(hit.label).also { it.ban = gear; it.banAt = travelled }; told = nextHint(vs, v, true); hint = told
            } else {
                pose = next; phase = Phase.DRIVING
                elapsed += dt; travelled += abs(v) * dt
                trace += TracePoint(elapsed, vs.steeringDeg.toDouble(), pose, v)
                lastReverse = v < 0
                if (firstLock == null && abs(vs.steeringDeg) > 500) firstLock = pose
                val dir = if (v > 0) 1 else -1; if (lastDir != 0 && dir != lastDir) dirChanges++; lastDir = dir
                val ss = if (abs(vs.steeringDeg) > 150) (if (vs.steeringDeg > 0) 1 else -1) else 0; if (ss != 0 && lastSteerSign != 0 && ss != lastSteerSign) steerFlips++; if (ss != 0) lastSteerSign = ss
                inSlot = scenario.parked(body, pose.heading); over = past(body)
                if (hazard == null) { told = nextHint(vs, v, braked); hint = told }
            }
        } else if (phase == Phase.HIT) {
            phase = Phase.DRIVING   // 멈춘 상태에서 반대 방향으로 움직이면 다시 DRIVING 으로
        }
        if (v == 0.0 && hazard == null) { val h = nextHint(vs, 0.0, braked); if (h != told) { told = h; hint = h } }   // 서서 하는 일(기어 · 핸들)도 하는 즉시 다음 문장으로
        lastV = v
        // 6초만 보이고 하던 안내로 돌아간다. elapsed 는 서 있으면 멈춰서, 시킨 대로 서면 문장이 안 바뀌었다(외부 평가 27차)
        val rest = "5분이 지났어요. 멈춰서 쉬어요"; if (restAt < 0 && elapsed > sessionLimitSec) restAt = clock
        if (restAt >= 0 && clock < restAt + 6) { if (!inSlot && hazard == null && phase != Phase.HIT) hint = rest } else if (hint == rest) hint = told
        return snapshot(vs)
    }

    /** 점수 100점: 가운데 50(5 cm 안 만점, 45 cm 에서 0) + 나란함 30(2도 안 만점, 8도에서 0) + 안전 20(충돌 −10 · 돌발에 안 멈춤 −10 · 사람/카트는 충돌까지 합쳐 −20 · 비상등 안 켬 −5). 시간은 같은 점수의 순위만 가른다. (sim.js score() 와 같은 규칙) */
    data class Score(val total: Int, val elapsed: Double, val corrections: Int, val noHazLights: Boolean, val clean: Boolean, val angDeg: Int = 0, val offCm: Int = 0, val center: Int = 0, val align: Int = 0, val safe: Int = 0)
    private fun expectDirChanges() = if (scenario.kind == app.parkingcoach.sim.Kind.PERP_FWD && scenario.coach.size > 6) 2 else if (scenario.forward) 0 else 1   // 접근(D) 뒤 R 한 번은 기본
    fun score(): Score {
        val corrections = maxOf(0, dirChanges - expectDirChanges()); val noHaz = !hazLightsBeforeLock; val sl = scenario.slot
        val off = abs((pose.x - sl.c.x) * -sin(sl.heading) + (pose.y - sl.c.y) * cos(sl.heading)) * 100; val ang = Math.toDegrees(scenario.headingDiff(pose.heading))
        fun part(v: Double, free: Double, zero: Double) = ((zero - v) / (zero - free)).coerceIn(0.0, 1.0)
        val center = (50 * part(off, 5.0, 45.0)).roundToInt(); val align = (30 * part(ang, 2.0, 8.0)).roundToInt(); val safe = maxOf(0, 20 - hits * 10 - (hazStats.hit + hazStats.missed) * 10 - (if (noHaz) 5 else 0))
        return Score(center + align + safe, elapsed, corrections, noHaz, hits == 0 && hazStats.hit == 0 && hazStats.total == hazStats.avoided && !noHaz, ang.roundToInt(), off.roundToInt(), center, align, safe)
    }
    /** 칸에 넣은 뒤 가장 먼저 고칠 것: 가운데 · 나란함 (sim.js fitText 와 같다) */
    fun fitText(): String {
        val r = score(); val sl = scenario.slot; val right = (pose.x - sl.c.x) * sin(pose.heading) - (pose.y - sl.c.y) * cos(pose.heading) > 0
        if (r.offCm <= 5 && r.angDeg <= 2) return "칸 한가운데에 나란히 넣었어요."
        return if (maxOf(0, r.offCm - 5) * 5 / 4.0 >= maxOf(0, r.angDeg - 2) * 5) "칸 가운데에 맞춰요. ${if (right) "조수석" else "운전석"} 쪽으로 ${r.offCm} cm 치우쳤어요." else "칸과 나란히 맞춰요. ${r.angDeg}도 비스듬해요."
    }
    /** 피드백 한 줄이 '된 것'인가(결과 화면이 고칠 것과 나눠 보인다). 웹 index.html GOOD 과 같은 규칙 */
    fun isGood(t: String) = Regex("한가운데에|알맞은 자리에서|켜서 뒤차에|한 번에 들어갔|한 번만 빼고").containsMatchIn(t)
    /** 끝난 뒤 피드백: 공식 자리와 비교, 보정 횟수, 핸들 뒤집기 (sim.js review() 와 같은 규칙) */
    fun review(): List<String> {
        val out = ArrayList<String>(); val sc = scenario; val fl = firstLock
        if (hazStats.hit > 0 || hazStats.missed > 0) out += "사람이나 카트가 보이면 바로 멈춰요." else if (hits > 0) out += "부딪히기 전에 멈춰요."
        if (inSlot) out += fitText()
        if (fl != null) {
            val d = (fl.x - sc.formulaX)   // 자리 잡기는 어느 주차나 앞으로(+x) 간다
            if (abs(d) < 0.3 || rec == null && replans == 0 && refits == 0) out += when { abs(d) < 0.3 -> "알맞은 자리에서 핸들을 끝까지 돌렸어요."; d > 0 -> "%.1f m 먼저 핸들을 돌려요.".format(d); else -> "%.1f m 더 가서 핸들을 돌려요.".format(-d) }
        } else out += "핸들을 끝까지 돌려요. 그래야 좁은 곳도 돌아요."
        out += if (hazLightsBeforeLock) "주차 전에 비상등을 켜서 뒤차에 알렸어요." else "비상등을 먼저 켜고 시작해요. 이번에는 안 켰어요."
        val expect = expectDirChanges()
        if (dirChanges <= expect && phase != Phase.ENDED) out += if (expect == 2) "한 번만 빼고 들어갔어요." else "자리 잡고 한 번에 들어갔어요."   // 더 오간 것은 안내가 시킨 것일 수 있어 탓하지 않는다
        if (replans == 0 && refits == 0 && steerFlips > (if (sc.kind == app.parkingcoach.sim.Kind.PARALLEL) 1 else if (expect > 0) 2 else 0) + 1) out += "한 번 정한 방향으로 핸들을 끝까지 돌려요. 이번에는 ${steerFlips}번 뒤집었어요."
        return out
    }

    /** 시연·테스트는 N + 브레이크로 저절로 끝, 사람은 P 로 끝(화면이 false 로 둔다) */
    var autoPark = true
    enum class Finish { OK, MOVING, IDLE }
    /** P 버튼(PM 2026-10-27 "유저가 다 됐다고 P 누르면 그때 종료", 멈춘 상태에서만): 칸 안이면 PARKED(쏙), 아니면 ENDED(아직) */
    fun finish(): Finish {
        if (phase == Phase.PARKED || phase == Phase.ENDED || !started || travelled < 0.05) return Finish.IDLE
        if (lastV != 0.0) return Finish.MOVING
        hazard?.let { if (it.hitT < 0) { hazard = null; hazStats.avoided++ } }   // 서서 기다리다 P 를 눌렀으면 멈춘 것이다
        if (inSlot) { phase = Phase.PARKED; hint = doneText() } else { phase = Phase.ENDED; hint = failText() }
        return Finish.OK
    }
    /** 칸에 못 들어간 채 P: 무엇이 모자랐나 — 각(틀어짐) · 옆 치우침 · 칸 밖 (sim.js failText 와 같은 규칙) */
    fun failText(): String {
        val sc = scenario; val b = model.body(pose); val hdDeg = Math.toDegrees(sc.headingDiff(pose.heading)); val out = ArrayList<String>()
        // 차 가운데가 아직 칸 밖이면 옆 거리 · 각은 뜻이 없다(외부 평가 22차)
        val cx = b.c.x - sc.slot.c.x; val cy = b.c.y - sc.slot.c.y; val ch = cos(sc.slot.heading); val sh = sin(sc.slot.heading)
        if (abs(cx * ch + cy * sh) > sc.slot.hx || abs(cy * ch - cx * sh) > sc.slot.hy * 2) return if (over) "아직이에요. 칸을 지나쳐서 멈췄어요." else "아직이에요. 칸에 다 들어가기 전에 P를 눌렀어요."
        if (hdDeg >= sc.tolDeg) out += "차가 칸과 ${hdDeg.toInt()}° 틀어져 있어요(기준 ${sc.tolDeg.toInt()}°)"
        if (hdDeg > 90 && b.inside(OBB(sc.slot.c, sc.slot.heading, sc.slot.hx + 0.3, sc.slot.hy + 0.15))) return if (sc.forward) "아직이에요. 뒤로 들어갔어요. 앞으로 넣어 보세요." else "아직이에요. 앞으로 들어갔어요. 뒤로 넣어 보세요."
        val ux = cos(sc.slot.heading); val uy = sin(sc.slot.heading); val dx = pose.x - sc.slot.c.x; val dy = pose.y - sc.slot.c.y
        val along = dx * ux + dy * uy; val across = dx * -uy + dy * ux
        if (!b.inside(OBB(sc.slot.c, sc.slot.heading, sc.slot.hx + 0.3, sc.slot.hy + 0.15))) { if (abs(across) > sc.slot.hy * 0.5) out += "옆으로 %.1f m 치우쳤어요".format(abs(across)) else out += if (over) "칸을 지나쳐서 멈췄어요" else "칸에 다 들어가기 전에 P를 눌렀어요" }
        return if (out.isEmpty()) "아직이에요. 조금만 더 맞춰 보세요." else "아직이에요. " + out.joinToString(". ") + "."
    }
    data class Gap(val cm: Int, val what: String)
    data class Gaps(val left: Gap, val right: Gap, val end: Gap, val endLabel: String)
    /** 내려서 보면(PM 2026-10-27 아이디어 ④, sim.js gaps() 와 같은 규칙): 끝난 자세에서 왼쪽·오른쪽·앞(뒤) 간격(cm) — 옆 차·기둥·벽·주차선 중 가까운 것 */
    fun gaps(): Gaps {
        val p = pose; val sc = scenario; val b = model.body(p); val u = Vec(cos(p.heading), sin(p.heading)); val v = Vec(-sin(p.heading), cos(p.heading))
        fun at(du: Double, dv: Double) = Vec(b.c.x + u.x * b.hx * du + v.x * b.hy * dv, b.c.y + u.y * b.hx * du + v.y * b.hy * dv)
        val su = Vec(cos(sc.slot.heading), sin(sc.slot.heading)); val sv = Vec(-su.y, su.x); val flip = if (u.x * su.x + u.y * su.y < 0) -1.0 else 1.0   // 전면 주차는 차가 칸과 반대로 본다
        fun lineGap(pt: Vec, sign: Double): Double { val d = (pt.x - sc.slot.c.x) * sv.x + (pt.y - sc.slot.c.y) * sv.y; return sc.slot.hy - sign * flip * d }
        fun side(sign: Double): Gap { var best = 1e9; var what = "주차선"
            for (du in doubleArrayOf(0.8, 0.0, -0.8)) { val pt = at(du, sign)
                for (o in sc.obstacles) { val d = o.box.distTo(pt); if (d < best) { best = d; what = if (o.label == "기둥") "기둥" else if (o.isCar) "옆 차" else o.label.ifEmpty { "벽" } } }
                val lg = lineGap(pt, sign); if (lg < best) { best = lg; what = "주차선" } }
            return Gap(maxOf(0.0, best * 100).roundToInt(), what) }
        val endSign = if (sc.forward) 1.0 else -1.0; val nose = at(endSign, 0.0); var fb = 1e9; var fwhat = "주차선"
        for (o in sc.obstacles) { val d = o.box.distTo(nose); if (d < fb) { fb = d; fwhat = if (o.isCar) "앞차" else o.label.ifEmpty { "벽" } } }
        val along = (nose.x - sc.slot.c.x) * su.x + (nose.y - sc.slot.c.y) * su.y; val dl = sc.slot.hx - along * (if (along >= 0) 1 else -1); if (dl < fb) { fb = dl; fwhat = "칸 끝 선" }
        return Gaps(side(1.0), side(-1.0), Gap(maxOf(0.0, fb * 100).roundToInt(), fwhat), if (sc.forward) "앞" else "뒤")
    }
    fun doneText(): String {
        val base = if (hits == 0) "쏙! 한 번도 부딪히지 않았어요." else "쏙! ${hits}번 부딪혔어요. 다시 보기에서 부딪힌 곳을 확인해 보세요."
        val h = hazStats
        return if (h.total > 0) "$base 돌발 ${h.total}회 중 ${h.avoided}회 ${if (h.hit > 0) "멈추고 ${h.hit}회는 부딪혔어요" else "멈췄어요"}." else base
    }

    /** 코칭 진행: 단계마다 '떠나는 조건'(Scenario.CoachStep.cond)이 맞으면 다음 문장으로. */
    /** 칸 끝을 지나쳤나(sim.js past 와 같다) */
    private fun past(b: OBB): Boolean { val sc = scenario; if (sc.kind == app.parkingcoach.sim.Kind.PARALLEL) return false; val ux = cos(sc.slot.heading); val uy = sin(sc.slot.heading); val c = sc.slot.c
        fun al(p: Vec) = (p.x - c.x) * ux + (p.y - c.y) * uy
        val ac = (b.c.y - c.y) * ux - (b.c.x - c.x) * uy
        val inn = if (al(Vec(sc.start.x, sc.start.y)) > 0) -1 else 1; return abs(ac) < sc.slot.hy && b.corners().maxOf { al(it) * inn } > sc.slot.hx + 0.3 }
    /** 이대로(핸들 그대로) 가면 n × 17.5 cm 안에 닿는 것의 이름(없으면 null) */
    private fun danger(steer: Double, v: Double, n: Int = 3): String? { var q = pose; repeat(n) { q = model.step(q, steer, if (v > 0) 1.0 else -1.0, 0.175); scenario.collides(model.body(q))?.let { return it.label } }; return null }
    /** 멈출 자리 · 나란해지기 직전에는 천천히 간다: 반응이 빠르거나 늦어도 자리와 각이 크게 다르지 않다(sim.js aligning 과 같다) */
    private fun aligning(steer: Double): Boolean { val k = scenario.coach[coachStep].cond; val r = rec
        if (r != null) { val g = r.segs?.firstOrNull(); return g != null && g.len - (travelled - r.at) < 0.5 || danger(steer, if (gear == "R") -1.0 else 1.0) != null }   // 길 찾기에서는 멈출 자리 앞 · 무엇에 가까울 때
        val hd = scenario.headingDiff(pose.heading); return k == 'Z' && hd < Math.toRadians(18.0) || k == 'X' && scenario.formulaX - pose.x < 1.1 || k == 'D' && hd > scenario.swing - Math.toRadians(12.0) || k == 'W' && turnErr() > -0.9 }
    /** 여기서 칸 쪽으로 끝까지 꺾어 후진하면 칸 가운데에서 벗어나는 거리(음수 = 더 가야) */
    fun turnErr() = Scenario.turnErr(model.spec, scenario.slot, pose)
    /** 핸들을 푼 채 곧게 가면 칸에 들어가나 */
    private fun straightIn(dir: Double, k: Double = 1.0): Boolean { var q = pose; repeat(40) { val b = model.body(q); if (scenario.parked(b, q.heading) && (refits >= 2 || app.parkingcoach.sim.Planner.fitOk(scenario, q, k))) return true; if (scenario.collides(b) != null) return false; q = model.step(q, 0.0, dir, 0.2) }; return false }
    /** 지금 할 일 한 가지(sim.js nextHint 와 같다): 닿음 → 다 들어옴 → 길 찾기(어긋났을 때) → 단계 문장. 멈출 자리에서는 설 때까지 '지금 멈춰요' */
    private fun nextHint(vs: VehicleState, v: Double, braked: Boolean): String {
        val c = scenario.coach; val st = vs.steeringDeg.toDouble(); val hd = scenario.headingDiff(pose.heading)
        fun gearTxt(g: String) = "브레이크를 밟은 채 ${g}에 넣어요"
        fun goTxt(g: String) = if (g == "R") "브레이크를 떼고 천천히 후진해요" else "브레이크를 떼고 천천히 앞으로 가요"
        rec?.let { r -> r.hit?.let { h -> if (v != 0.0 && phase == Phase.HIT) return if (h == "구역 끝") "너무 멀리 왔어요. 멈춰요" else "${h}에 닿았어요. 멈춰요"; if (v == 0.0) r.hit = null } }
        if (v == 0.0 && rec == null) halt = null
        if (inSlot && !(scenario.kind == app.parkingcoach.sim.Kind.PARALLEL && rec == null && v < 0 && abs(st) > 300 && hd > Math.toRadians(3.0) && danger(st, v) == null)) {
            if (app.parkingcoach.sim.Planner.fitOk(scenario, pose, 1.1) || refits >= 2 && rec?.fine != true) { if (rec != null) rec = Rec(null); if (v == 0.0) { halt = null; haltBy = null; return "P를 눌러 주차를 끝내요" }; if (halt == null) { halt = if (abs(st) < 60) "다 들어왔어요. 지금 멈춰요" else "지금 멈춰요"; haltTill = if (rec != null) Double.MAX_VALUE else clock + 1.3 }; return halt!! }   // 서는 동안 멈춤 문장은 하나만
            // 들어왔지만 치우쳤거나 비스듬하다: 세우고, 왜인지 2초 알린 뒤 한 번 더 맞추는 길을 알려 준다
            if (rec == null && !(v != 0.0 && abs(st) < 60 && straightIn(kotlin.math.sign(v)))) rec = Rec(null).also { it.inn = true }   // 들어온 것은 맞으니 "어긋났어요"라고 하지 않는다
            if (rec != null && !rec!!.fine && v == 0.0) { refits++; val s = app.parkingcoach.sim.Planner.plan(model, scenario, pose, gear, st, 0, null, true); if (s == null) { refits = 9; return "P를 눌러 주차를 끝내요" }; rec = Rec(null).also { it.segs = s; it.at = travelled; it.fine = true; it.why = clock + 2 } }
        }
        rec?.let { if (it.why > clock && v == 0.0) return if (app.parkingcoach.sim.Planner.offSide(scenario, pose) > 0.2) "옆으로 치우쳤어요. 한 번 더 맞춰요" else "아직 비스듬해요. 한 번 더 맞춰요" }
        if (rec == null && over) rec = Rec(null)
        if (rec == null) {
            var early = false   // 칸과 15° 넘게 비스듬한데 핸들을 풀었다(실수 보기와 같은 실수)
            while (coachStep < c.size - 1) {
                val went = travelled - stepTrav; var go = false; var stop = false
                when (c[coachStep].cond) {
                    'X' -> stop = pose.x >= scenario.formulaX - 0.14
                    'R' -> go = gear == "R"; 'F' -> go = gear == "D"
                    '>' -> go = st > 515; '<' -> go = st < -515
                    'M' -> go = went > 0.5; 'B' -> stop = went > 1.8
                    'Z' -> { go = abs(st) < 60 && hd < Math.toRadians(15.0); early = abs(st) < 60 && !go }
                    'T' -> stop = hd < Math.toRadians(59.0); 'W' -> stop = turnErr() >= -0.17; 'D' -> stop = hd > scenario.swing - Math.toRadians(2.5)
                }
                if (stop) met = true
                if (met) { if (v != 0.0) return "지금 멈춰요"; go = true }
                if (!go) break
                coachStep++; stepAt = elapsed; stepTrav = travelled; met = false; hdMin = 9.0
            }
            val k = c[coachStep].cond; var need = "D"; for (i in 0 until coachStep) if (c[i].cond == 'R') need = "R" else if (c[i].cond == 'F') need = "D"
            val last = coachStep == c.size - 1; val par = scenario.kind == app.parkingcoach.sim.Kind.PARALLEL; hdMin = minOf(hdMin, hd)
            // 순서대로 했는데 어긋난 경우: 곧 닿음 · 나란함을 지나 더 돌아감 · 곧게 가도 칸에 안 들어감 → 여기서부터는 길을 찾아 알려 준다
            // 자리 잡기 · 돌며 들어가기 중에 처음 방향(또는 가장 나란했던 때)에서 15° 넘게 벗어났다
            val h0 = pose.heading - scenario.start.heading; val off = if (k == 'X') abs(kotlin.math.atan2(sin(h0), cos(h0))) > Math.toRadians(15.0) else k in "MTZ" && (!par || k == 'Z') && hd > hdMin + Math.toRadians(15.0)
            if (early) { rec = Rec(null); rec!!.early = true }
            else if (off) { rec = Rec(null); rec!!.off = true }
            else if (v != 0.0 && danger(st, v, if (k == 'W') 1 else 3) != null /* 비스듬히 나갈 때는 앞 벽 40 cm 앞이 설 자리다 */ || (k == 'Z' || last) && hd > hdMin + Math.toRadians(5.0) && hdMin < Math.toRadians(15.0) || last && abs(st) < 8 && !straightIn(if (need == "R") -1.0 else 1.0, 2.0)) rec = Rec(null)
            else {
                if (gear != need && (gear != "N" || travelled > 0) && k != (if (need == "D") 'R' else 'F')) return gearTxt(need)
                if (v == 0.0 && gear == need && travelled > 0 && (k in "XTBDW" || last && abs(st) < 60 || (k == 'Z' || last && par) && hd > Math.toRadians(5.0) && (k != 'Z' || abs(st) > 300))) return goTxt(need)   // 서 있는데 움직이며 볼 일이 남았으면 먼저 출발
                if (v == 0.0 && k == 'Z' && gear == need && travelled > 0) return "핸들을 가운데로 돌려요"
                if (k == 'Z' && v != 0.0 && (cue == coachStep || abs(st) >= 60 && hd < abs(v) * kotlin.math.tan(Math.toRadians(model.spec.maxWheelDeg * kotlin.math.min(1.0, abs(st) / model.spec.maxSteeringDeg))) / model.spec.wheelbase * 1.2)) { cue = coachStep; return "지금 핸들을 가운데로 돌려요" }   // 알아듣고 푸는 동안 더 도는 만큼 먼저 말한다
                if (k == 'X' && v != 0.0 && abs(st) > 180) return "핸들을 가운데로 돌려요"   // 자리 잡기는 곧게 간다
                return c[coachStep].text
            }
        }
        // ---- 길 찾기 안내 ----
        val r = rec!!; if (v == 0.0) { haltBy?.let { r.ban = it; r.banAt = travelled; r.segs = null }; halt = null; haltBy = null }   // 가까워서 섰으면 첫 움직임은 반대쪽
        if (v != 0.0) { if (clock < haltTill) halt?.let { return it }; val g = r.segs?.firstOrNull()   // 서는 동안에는 같은 문장을 둔다
            if (g == null || gear != g.gear || travelled - r.at >= maxOf(minOf(0.3, g.len), g.len - abs(v) * 0.8) || danger(st, v, 1) != null || abs(st - g.steer * app.parkingcoach.sim.Planner.LOCK) > 60) {
                val near = danger(st, v, if (g != null) 1 else 3); haltTill = Double.MAX_VALUE; haltBy = if (near != null && r.segs == null) gear else null
                val say = if (near != null) (if (near == "구역 끝") "너무 멀리 왔어요. 멈춰요" else "${near}에 가까워요. 지금 멈춰요") else if (g != null || r.inn || r.fine) "지금 멈춰요" else if (r.early) "일찍 풀었어요. 지금 멈춰요" else if (r.off) "길을 벗어났어요. 지금 멈춰요" else if (over) "지나쳤어요. 지금 멈춰요" else "조금 어긋났어요. 지금 멈춰요"
                halt = say; return say }
            return goTxt(g.gear) }
        if (r.segs == null || travelled - r.at > 0.05) {   // 섰다: 남은 길이 아직 맞으면 이어 가고, 아니면 다시 찾는다
            val old = r.segs ?: emptyList(); val g = old.firstOrNull(); val went = travelled - r.at
            val rem = if (g != null && gear == g.gear && g.len - went > 0.3) listOf(g.copy(len = g.len - went)) + old.drop(1) else old.drop(1)
            val keep = rem.isNotEmpty() && app.parkingcoach.sim.Planner.ok(model, scenario, pose, rem, r.fine); if (!keep) again(r)
            r.segs = if (keep) rem else if (++replans > 16) emptyList() else (if (r.ban != null && travelled - r.banAt < 0.3) app.parkingcoach.sim.Planner.plan(model, scenario, pose, gear, st, 0, r.ban) else null) ?: (if (refits < 9) app.parkingcoach.sim.Planner.plan(model, scenario, pose, gear, st, 0, null, true) else null) ?: app.parkingcoach.sim.Planner.plan(model, scenario, pose, gear, st) ?: emptyList(); if (!keep) r.segs!!.firstOrNull()?.let { tried += pose to it.gear }; r.at = travelled
        }
        val g = r.segs!!.firstOrNull(); lost = g == null; if (g == null) return "P를 눌러 연습을 끝내요"
        if (gear != g.gear) return gearTxt(g.gear)
        if (abs(st - g.steer * app.parkingcoach.sim.Planner.LOCK) > (if (g.steer != 0) 25 else 60)) return if (g.steer != 0) "핸들을 ${if (g.steer > 0) "오른쪽" else "왼쪽"} 끝까지 돌려요" else "핸들을 가운데로 돌려요"
        return goTxt(g.gear)
    }

    /** 같은 자리에서 같은 쪽으로 두 번째 보내려 하면 첫 움직임을 반대쪽으로 바꾼다(sim.js again 과 같다) */
    private fun again(r: Rec) { val n = tried.filter { (q, _) -> val dh = q.heading - pose.heading; kotlin.math.hypot(q.x - pose.x, q.y - pose.y) < 0.4 && abs(kotlin.math.atan2(sin(dh), cos(dh))) < Math.toRadians(6.0) }
        if (n.size > 1 && !(r.ban != null && travelled - r.banAt < 0.3)) { r.ban = n.last().second; r.banAt = travelled } }

    private fun snapshot(vs: VehicleState) = GameSnapshot(
        phase, pose, model.body(pose), vs.steeringDeg.toDouble(), lastV, hint, hits, elapsed, coachStep, scenario.coach.size,
        reverse = when (gear) { "R" -> true; "D" -> false; else -> lastReverse }, hazard = hazard, hazStats = hazStats, flash = flash,
        gear = gear, gearRefused = gearRefused, inSlot = inSlot, brakeDepth = brakeD)
}
