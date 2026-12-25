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

/** 실차 브레이크(밟음/뗌만)로도 속도를 조절할 수 있나: 밟으면 바로 정지, 떼면 서서히 크리핑까지(시정수 1초), 짧게 떼면 조금만 */
class BrakeRampTest {
    private val dt = 0.02
    private fun car(brake: Boolean, sig: Signal = Signal.RIGHT) = VehicleState(signal = sig, brake = brake, gear = GearState.PARK, sourceName = "pleos")
    private fun engine(): GameEngine { val spec = CarSpec.AVANTE; val e = GameEngine(spec, seed = 3); e.load(Scenario.build(spec, Stages.ALL[0], 3)); e.autoPark = false; return e }
    private fun run(e: GameEngine, vs: VehicleState, sec: Double): Double { var v = 0.0; var t = 0.0; while (t < sec - 1e-9) { v = e.tick(vs, dt).v; t += dt }; return v }

    @Test fun releaseRampsUpToCreep() {
        val e = engine(); run(e, car(true), 0.2)            // 밟고 D
        val v03 = run(e, car(false), 0.3); val v1 = run(e, car(false), 0.7); val v2 = run(e, car(false), 1.0); val v6 = run(e, car(false), 4.0)
        assertEquals(e.speed * (1 - Math.exp(-0.3)), v03, 0.005); assertEquals(e.speed * (1 - Math.exp(-1.0)), v1, 0.005); assertEquals(e.speed * (1 - Math.exp(-2.0)), v2, 0.005); assertEquals(e.speed, v6, 1e-9)
    }

    @Test fun pressStopsAtOnce() {
        val e = engine(); run(e, car(true), 0.2); run(e, car(false), 6.0)
        assertEquals("밟은 그 프레임에 서야 한다(돌발)", 0.0, e.tick(car(true), dt).v, 1e-9)
        val x0 = e.pose.x; val y0 = e.pose.y; run(e, car(true), 0.5); assertEquals(x0, e.pose.x, 1e-9); assertEquals(y0, e.pose.y, 1e-9)
    }

    @Test fun shortReleaseMovesOnlyAFewCm() {
        val e = engine(); run(e, car(true), 0.2)
        val x0 = e.pose.x; val y0 = e.pose.y; run(e, car(false), 0.3); run(e, car(true), 0.1)
        val d = Math.hypot(e.pose.x - x0, e.pose.y - y0)
        assertTrue("0.3초 떼면 1~3 cm: $d", d in 0.01..0.03)
    }

    @Test fun screenPedalAndDemoKeepDepthModel() {
        val e = engine(); val sim = VehicleState(signal = Signal.RIGHT, brake = true, brakeDepth = 1f, gear = GearState.PARK, sourceName = "sim")
        e.tick(sim, dt); val v = e.tick(sim.copy(brake = false, brakeDepth = 0.3f), dt).v
        assertEquals(e.speed * 0.5, v, 1e-6)                // 살살 밟기(깊이)는 바로 그 속도 — 종전과 같다
    }
}
