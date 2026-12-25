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
    private var phase = 0; private var t0 = 0.0; private var hold = 2.0; private var tA = 0.0; private var arrived = false; private var stopHold = 0.0; private var mT: Double? = null; private var centered = false; private var centering = false
    var steer = 0.0; private set
    var caption = ""; private set
    var done = false; private set

    fun step(eng: GameEngine, dt: Double): VehicleState {
        val hd = sc.headingDiff(eng.pose.heading); val trav = eng.travelled
        fun say(i: Int) = sc.coach[i].text   // 시연 자막 = 코치 문장(한 동작 = 한 문장)
        val lk = abs(steer) > 400; val slow = trav - tA < 0.8
        var target = 0.0; var signal = Signal.OFF; var cap = caption
        if (eng.phase == Phase.PARKED) { done = true; caption = "쏙! 이제 직접 해 보세요"; return VehicleState(steeringDeg = 0f, signal = Signal.OFF, brake = true, gear = GearState.PARK, sourceName = "demo") }
        // 실수 보기(오류 훈련, 리서치 2026-10-27): 핸들을 25° 남기고 일찍 풀어 비뚤게 들어가는 모습을 한 번
        // 실수 보기는 닿기 15 cm 전에 멈춘다(어라운드뷰에서 차가 겹쳐 박혀 보이던 것, sim.js nearHit)
        val nearHit = mistake == "early" && mT != null && run { val b = eng.model.body(eng.pose); val cs = b.corners(); sc.obstacles.any { o -> minOf(cs.minOf { o.box.distTo(it) }, o.box.corners().minOf { b.distTo(it) }) < 0.15 } }
        if (mistake == "early" && (eng.phase == Phase.HIT || nearHit || (mT != null && trav - mT!! > 2.2))) { done = true; caption = "핸들을 일찍 풀면 이렇게 비뚤어져요. 이제 바르게 해 보세요"; return VehicleState(steeringDeg = 0f, signal = Signal.OFF, brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        // 평행(앞뒤 차 있음): 곧게 편 뒤(phase 3) 뒤차에 붙었으면 D 로 살짝 앞으로 가 앞뒤 틈을 맞춘다(sim.js 와 같다)
        if (centering && !eng.inSlot) centered = true
        if (eng.inSlot && opt.kind == Kind.PARALLEL && opt.neighbors != Neigh.NONE && phase == 3 && !centered) {
            val cs = eng.model.body(eng.pose).corners(); val cars = sc.obstacles.filter { it.isCar }
            fun gapOf(ps: List<app.parkingcoach.sim.Vec>) = minOf(9.0, cars.minOfOrNull { o -> ps.minOf { o.box.distTo(it) } } ?: 9.0)
            val gf = gapOf(listOf(cs[0], cs[1])); val gr = gapOf(listOf(cs[2], cs[3]))
            if (gr < 0.45 && gf - gr > 0.06) { centering = true; caption = "앞뒤 간격이 맞게 D로 조금 앞으로 가요"; steer = 0.0; val sg = GameEngine.sigOfGear("D")
                return VehicleState(steeringDeg = 0f, signal = sg, brake = GameEngine.sigOfGear(eng.gear) != sg, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
            centered = true }
        if (eng.inSlot && !(opt.kind == Kind.PARALLEL && opt.neighbors != Neigh.NONE && phase < 3)) { caption = "다 들어왔으면 멈추고 P를 눌러요"; return VehicleState(steeringDeg = steer.toFloat(), signal = Signal.OFF, brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        if (hold > 0) { hold -= dt; val lamp = hold > 1.0; caption = if (lamp) "비상등을 켜 보세요" else "브레이크를 밟은 채 D에 넣어요"
            return VehicleState(steeringDeg = 0f, signal = if (lamp) Signal.OFF else GameEngine.sigOfGear("D"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        eng.hazard?.let { caption = "${it.type.emoji} ${ga(it.type.label)} 지나갈 때까지 기다려요"
            return VehicleState(steeringDeg = steer.toFloat(), signal = if (!arrived || sc.forward) GameEngine.sigOfGear("D") else GameEngine.sigOfGear("R"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        if (phase == 0 && !arrived) {
            if (eng.pose.x < sc.formulaX) { caption = say(0)
                steer = 0.0; return VehicleState(steeringDeg = 0f, signal = GameEngine.sigOfGear("D"), brake = false, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
            arrived = true; stopHold = 1.0; tA = trav
        }
        if (stopHold > 0) { stopHold -= dt; caption = say(1)
            return VehicleState(steeringDeg = steer.toFloat(), signal = if (sc.forward) GameEngine.sigOfGear("D") else GameEngine.sigOfGear("R"), brake = true, hazardLights = true, gear = GearState.PARK, sourceName = "demo") }
        when (opt.kind) {
            Kind.PERP_REV -> { signal = GameEngine.sigOfGear("R")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 2 else if (slow || mistake == "early") 3 else 4); if (hd < Math.toRadians(if (mistake == "early") 25.0 else 0.7)) { phase = 2; if (mistake == "early") mT = trav } }
                if (phase == 2) { target = 0.0; cap = if (mistake == "early") "아직 비스듬한데 핸들을 일찍 풀었어요" else say(5) }
            }
            Kind.ANGLED -> { signal = GameEngine.sigOfGear("D")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 1 else if (slow) 2 else 3); if (hd < Math.toRadians(0.7)) phase = 2 }
                if (phase == 2) { target = 0.0; cap = say(4) }
            }
            Kind.PERP_FWD -> if (opt.neighbors == Neigh.NONE) { signal = GameEngine.sigOfGear("D")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 1 else if (slow) 2 else 3); if (hd < Math.toRadians(0.7)) phase = 2 }
                if (phase == 2) { target = 0.0; cap = say(4) }
            } else { signal = GameEngine.sigOfGear("D"); val h = -eng.pose.heading * side
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (lk) 2 else 1); if (h >= Math.toRadians(35.0)) { phase = 2; t0 = trav } }
                if (phase == 2) { target = -540 * side; signal = GameEngine.sigOfGear("R"); cap = say(if (eng.gear != "R") 3 else if (steer * side > -400) 4 else 5); if (trav - t0 >= 2.0) phase = 3 }
                if (phase == 3) { target = 540 * side; cap = say(if (eng.gear != "D") 6 else if (steer * side < 400) 7 else 8); if (hd < Math.toRadians(0.7)) phase = 4 }
                if (phase == 4) { target = 0.0; cap = say(9) }
            }
            Kind.PARALLEL -> { signal = GameEngine.sigOfGear("R")
                if (phase == 0) phase = 1
                if (phase == 1) { target = 540 * side; cap = say(if (!lk) 2 else if (slow) 3 else 4); if (hd > Math.toRadians(44.5)) phase = 2 }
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
