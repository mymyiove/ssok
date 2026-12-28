package app.parkingcoach.game

import app.parkingcoach.sim.Kind
import app.parkingcoach.sim.Neigh
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Side
import app.parkingcoach.sim.StageOpt
import app.parkingcoach.vehicle.GearState
import app.parkingcoach.vehicle.Signal
import app.parkingcoach.vehicle.VehicleState
import kotlin.math.abs

/**
 * 시연 운전자(튜토리얼): 공식대로 스스로 주차한다. site/preview/sim.js 의 Demo 와 같은 규칙.
 * 핸들은 900°/s 로 돌리되, 연수 공식대로 '멈춰서 돌리고 움직인다'(끝까지 돌릴 때는 서서). 시작 자세는 공식 자리여야 한다(Scenario.build noStartJitter).
 */
class DemoDriver(private val sc: Scenario, private val opt: StageOpt, val mistake: String? = null) {   // mistake = "early": 실수 보기(sim.js Demo opt.mistake 와 같다)
    /** 조사 이/가: 받침 있으면 이, 없으면 가 (sim.js ga 와 같다) */
    private fun ga(w: String) = w + if ((w.last().code - 0xAC00) % 28 != 0) "이" else "가"
    private val T = opt.tier; private val side = if (opt.side == Side.L) -1.0 else 1.0
    /** 후면에서 비스듬히 앞으로 나가는 중(초록 선 = 뒷바퀴 자리) */
    private val turning get() = opt.kind == Kind.PERP_REV && arrived && phase < 2
    private var phase = 0; private var t0 = 0.0; private var hold = 2.0; private var tA = 0.0; private var arrived = false; private var stopHold = 0.0; private var mT: Double? = null; private var centered = false; private var centering = false; private var stopping = false
    var steer = 0.0; private set
    var caption = ""; private set
    var done = false; private set

    private var capT = 0.0; private var wait = 0.0; private var last: VehicleState? = null; private var capP = ""
    /** 자막을 읽을 시간(검수 2026-12-25). 서 있을 때 다음 동작은 앞 자막을 1.5초 보인 뒤, 기어·P 는 자막을 먼저 1.5초 보인 뒤 바꾼다 (sim.js Demo.step 과 같다) */
    fun step(eng: GameEngine, dt: Double): VehicleState {
        capT += dt; val l = last
        if (wait > 0 && l != null && eng.hazard == null) { wait -= dt; caption = capP; return l.copy(brake = true) }
        val was = steer; val r = act(eng, dt); val still = eng.lastV == 0.0 && eng.hazard == null && !done; val g = GameEngine.sigOfGear(eng.gear)
        if (still && l != null && caption != capP && capT < 1.5) { wait = 1.5 - capT; steer = was; caption = capP; return l.copy(steeringDeg = was.toFloat(), signal = g, brake = true).also { last = it } }
        if (caption != capP) { capP = caption; capT = 0.0 }
        if (still && eng.gear != "N" && r.signal != g && capT < 1.5) { steer = was; wait = 1.5 - capT; return r.copy(steeringDeg = was.toFloat(), signal = g, brake = true).also { last = it } }
        last = r; return r
    }

    private fun act(eng: GameEngine, dt: Double): VehicleState {
        val hd = sc.headingDiff(eng.pose.heading); val trav = eng.travelled
        fun say(i: Int) = sc.coach[i].text   // 시연 자막 = 코치 문장(한 동작 = 한 문장)
        val lk = abs(steer) > 400; val lk0 = abs(steer) > 60; val slow = trav - tA < 0.8
        var target = 0.0; var signal = Signal.OFF; var cap = caption
        if (eng.phase == Phase.PARKED) { done = true; caption = "쏙! 이제 직접 해 보세요"; return VehicleState(steeringDeg = 0f, signal = Signal.OFF, brake = true, gear = GearState.PARK, sourceName = "demo") }
        // 실수 보기(오류 훈련, 리서치 2026-10-27): 핸들을 25° 남기고 일찍 풀어 비뚤게 들어가는 모습을 한 번
        // 실수 보기는 닿기 15 cm 전에 멈춘다(어라운드뷰에서 차가 겹쳐 박혀 보이던 것, sim.js nearHit)
        val nearHit = mistake == "early" && mT != null && run { val b = eng.model.body(eng.pose); val cs = b.corners(); sc.obstacles.any { o -> minOf(cs.minOf { o.box.distTo(it) }, o.box.corners().minOf { b.distTo(it) }) < 0.15 } }
        if (mistake == "early" && (eng.phase == Phase.HIT || nearHit || (mT != null && trav - mT!! > 2.2))) { done = true; caption = "핸들을 일찍 풀면 비뚤어져요"; return VehicleState(steeringDeg = 0f, signal = Signal.OFF, brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        // 평행(앞뒤 차 있음): 곧게 편 뒤(phase 3) 뒤차에 붙었으면 D 로 살짝 앞으로 가 앞뒤 틈을 맞춘다(sim.js 와 같다)
        if (centering && !eng.inSlot) centered = true
        if (eng.inSlot && opt.kind == Kind.PARALLEL && opt.neighbors != Neigh.NONE && phase == 3 && !centered) {
            val cs = eng.model.body(eng.pose).corners(); val cars = sc.obstacles.filter { it.isCar }
            fun gapOf(ps: List<app.parkingcoach.sim.Vec>) = minOf(9.0, cars.minOfOrNull { o -> ps.minOf { o.box.distTo(it) } } ?: 9.0)
            val gf = gapOf(listOf(cs[0], cs[1])); val gr = gapOf(listOf(cs[2], cs[3]))
            if (gr < 0.45 && gf - gr > 0.06) { centering = true; val sg = GameEngine.sigOfGear("D"); caption = if (GameEngine.sigOfGear(eng.gear) != sg) "브레이크를 밟은 채 D에 넣어요" else "브레이크를 떼고 천천히 앞으로 가요"; steer = 0.0
                return VehicleState(steeringDeg = 0f, signal = sg, brake = GameEngine.sigOfGear(eng.gear) != sg, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
            centered = true }
        // 굴러 들어온 채로 끝내지 않는다: 먼저 세우고, 선 뒤에 P 자막(sim.js 와 같다)
        if (eng.lastV != 0.0 && eng.hazard == null && (stopping || eng.inSlot && !(opt.kind == Kind.PARALLEL && phase < 3))) { stopping = true; caption = "지금 멈춰요"
            return VehicleState(steeringDeg = steer.toFloat(), signal = GameEngine.sigOfGear(eng.gear), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        stopping = false
        if (eng.inSlot && !(opt.kind == Kind.PARALLEL && phase < 3)) { caption = "P를 눌러 주차를 끝내요"; return VehicleState(steeringDeg = steer.toFloat(), signal = Signal.OFF, brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        if (hold > 0) { hold -= dt; val lamp = hold > 1.0; caption = if (lamp) "비상등을 켜 보세요" else "브레이크를 밟은 채 D에 넣어요"
            return VehicleState(steeringDeg = 0f, signal = if (lamp) Signal.OFF else GameEngine.sigOfGear("D"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        eng.hazard?.let { caption = "${it.type.emoji} ${ga(it.type.label)} 지나갈 때까지 기다려요"
            return VehicleState(steeringDeg = steer.toFloat(), signal = if (!arrived || sc.forward || turning) GameEngine.sigOfGear("D") else GameEngine.sigOfGear("R"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        if (phase == 0 && !arrived) {
            if (eng.pose.x < sc.formulaX) { caption = say(0)
                steer = 0.0; return VehicleState(steeringDeg = 0f, signal = GameEngine.sigOfGear("D"), brake = false, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
            arrived = true; stopHold = 1.0; tA = trav
        }
        if (stopHold > 0) { stopHold -= dt; caption = "지금 멈춰요"
            return VehicleState(steeringDeg = steer.toFloat(), signal = GameEngine.sigOfGear("D"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        when (opt.kind) {
            Kind.PERP_REV -> {   // 칸 반대쪽으로 비스듬히 나갔다가(1) 칸 쪽으로 꺾어 후진(2) → 곧게(3)
                if (phase == 0) phase = 1
                if (phase == 1) { signal = GameEngine.sigOfGear("D"); target = -540 * side; cap = say(if (!lk) 1 else if (slow) 2 else 3)
                    if (eng.turnErr() >= -0.005) { phase = 2; stopHold = 1.0; tA = trav; caption = "지금 멈춰요"; return VehicleState(steeringDeg = steer.toFloat(), signal = signal, brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") } }
                if (phase == 2) { signal = GameEngine.sigOfGear("R"); target = if (eng.gear != "R") steer else 540 * side; cap = say(if (eng.gear != "R") 4 else if (steer * side < 400) 5 else if (slow || mistake == "early") 6 else 7); if (hd < Math.toRadians(if (mistake == "early") 25.0 else 0.7)) { phase = 3; if (mistake == "early") mT = trav } }
                if (phase == 3) { signal = GameEngine.sigOfGear("R"); target = 0.0; cap = if (mistake == "early") "아직 비스듬한데 풀었어요" else if (lk0) "핸들을 가운데로 돌려요" else say(8) }
            }
            Kind.ANGLED -> { signal = GameEngine.sigOfGear("D")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 1 else if (slow) 2 else 3); if (hd < Math.toRadians(0.7)) phase = 2 }
                if (phase == 2) { target = 0.0; cap = if (lk0) "핸들을 가운데로 돌려요" else say(4) }
            }
            Kind.PERP_FWD -> if (opt.neighbors == Neigh.NONE) { signal = GameEngine.sigOfGear("D")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 1 else if (slow) 2 else 3); if (hd < Math.toRadians(0.7)) phase = 2 }
                if (phase == 2) { target = 0.0; cap = if (lk0) "핸들을 가운데로 돌려요" else say(4) }
            } else { signal = GameEngine.sigOfGear("D"); val h = -eng.pose.heading * side
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (lk) 2 else 1); if (h >= Math.toRadians((if (eng.model.spec.length > 4.9) 36.0 else 35.0))) { phase = 2; t0 = trav } }
                if (phase == 2) { target = -540 * side; signal = GameEngine.sigOfGear("R"); cap = say(if (eng.gear != "R") 3 else if (steer * side > -400) 4 else 5); if (trav - t0 >= (if (eng.model.spec.length > 4.9) 2.06 else 2.0)) phase = 3 }
                if (phase == 3) { target = 540 * side; cap = say(if (eng.gear != "D") 6 else if (steer * side < 400) 7 else 8); if (hd < Math.toRadians(0.7)) phase = 4 }
                if (phase == 4) { target = 0.0; cap = if (lk0) "핸들을 가운데로 돌려요" else say(9) }
            }
            Kind.PARALLEL -> { signal = GameEngine.sigOfGear("R")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (eng.gear != "R") 1 else if (!lk) 2 else if (slow) 3 else 4); if (hd > sc.swing - Math.toRadians(0.5)) phase = 2 }
                if (phase == 2) { target = -540 * side; cap = say(if (steer * side > -400) 5 else 6); if (hd < Math.toRadians(0.7)) phase = 3 }
                if (phase == 3) { target = 0.0; cap = say(6) }
            }
        }
        var brake = false
        eng.hazard?.let { brake = true; cap = "${it.type.emoji} ${ga(it.type.label)} 지나갈 때까지 기다려요" }
        val maxStep = 900 * dt; val gap = target - steer; steer += gap.coerceIn(-maxStep, maxStep)
        if (abs(gap) > 8) brake = true   // 핸들이 목표에 거의 닿을 때까지는 서서 돌린다(옆 차가 큰 차일 때 여유가 8 cm 뿐)
        if (GameEngine.sigOfGear(eng.gear) != signal) brake = true   // 기어를 바꿀 땐 밟고 바꾼다(실차 시프트 록)
        caption = cap
        return VehicleState(steeringDeg = steer.toFloat(), signal = signal, brake = brake, hazardLights = true, gear = GearState.PARK, sourceName = "demo")
    }
}
