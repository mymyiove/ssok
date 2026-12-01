package app.parkingcoach.game

import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Stages
import app.parkingcoach.vehicle.GearState
import app.parkingcoach.vehicle.Signal
import app.parkingcoach.vehicle.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 실차 브레이크(밟음/뗌만)로도 속도를 조절할 수 있나: 떼면 서서히 크리핑까지, 밟으면 서서히 정지, 톡톡 끊으면 그 사이 속도 */
class BrakeRampTest {
    private val dt = 0.02
    private fun car(brake: Boolean, sig: Signal = Signal.RIGHT) = VehicleState(signal = sig, brake = brake, gear = GearState.PARK, sourceName = "pleos")
    private fun engine(): GameEngine { val spec = CarSpec.AVANTE; val e = GameEngine(spec, seed = 3); e.load(Scenario.build(spec, Stages.ALL[0], 3)); e.autoPark = false; return e }
    private fun run(e: GameEngine, vs: VehicleState, sec: Double): Double { var v = 0.0; var t = 0.0; while (t < sec - 1e-9) { v = e.tick(vs, dt).v; t += dt }; return v }

    @Test fun releaseRampsUpToCreep() {
        val e = engine(); run(e, car(true), 0.2)            // 밟고 D
        val v05 = run(e, car(false), 0.5); val v1 = run(e, car(false), 0.5); val v3 = run(e, car(false), 2.0)
        assertEquals(0.15, v05, 0.02); assertEquals(0.30, v1, 0.02); assertEquals(e.speed, v3, 1e-9)
    }

    @Test fun pressStopsWithinHalfSecondAndTapsHoldMiddleSpeed() {
        val e = engine(); run(e, car(true), 0.2); run(e, car(false), 3.0)
        assertEquals(0.0, run(e, car(true), 0.5), 1e-9)   // 0.6 → 0 은 0.4초
        // 0.5초 떼고 0.1초 밟기를 되풀이하면 크리핑보다 느린 속도에 머문다
        var peak = 0.0; repeat(10) { peak = maxOf(peak, run(e, car(false), 0.5)); run(e, car(true), 0.1) }
        assertTrue("톡톡 밟으면 크리핑보다 느려야: $peak", peak < e.speed * 0.6)
    }

    @Test fun screenPedalAndDemoKeepDepthModel() {
        val e = engine(); val sim = VehicleState(signal = Signal.RIGHT, brake = true, brakeDepth = 1f, gear = GearState.PARK, sourceName = "sim")
        e.tick(sim, dt); val v = e.tick(sim.copy(brake = false, brakeDepth = 0.3f), dt).v
        assertEquals(e.speed * 0.5, v, 1e-6)                // 살살 밟기(깊이)는 바로 그 속도 — 종전과 같다
    }
}
