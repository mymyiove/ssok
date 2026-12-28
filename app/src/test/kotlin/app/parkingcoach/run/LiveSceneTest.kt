package app.parkingcoach.run

import app.parkingcoach.game.DemoDriver
import app.parkingcoach.game.GameEngine
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.Phase
import app.parkingcoach.render.LiveScene
import app.parkingcoach.render.MirrorView
import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Stages
import app.parkingcoach.sim.Vec
import app.parkingcoach.vehicle.GearState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 3D 장면(site/drive3d/live.html)에 넘기는 값. build/live/ 에 남긴 것을 tests/live.cjs 가 진짜 페이지에 넣어 그려 본다 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h921dp-land-mdpi")
class LiveSceneTest {
    @Test fun scenes_and_frames_for_the_page() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); val dir = File("build/live").apply { mkdirs() }; val mir = MirrorView(ctx)
        for ((n, car) in listOf(1 to CarSpec.AVANTE, 4 to CarSpec.TUCSON, 7 to CarSpec.GRANDEUR)) {
            val opt = Stages.ALL[n]; val sc = Scenario.build(car, opt, 3L); val e = GameEngine(car, seed = 3L); e.load(sc); val d = DemoDriver(sc, opt); val all = ArrayList<GameSnapshot>(); var t = 0.0
            while (t < 120) { t += 0.02; val s = e.tick(d.step(e, 0.02).copy(gear = GearState.PARK, sourceName = "demo"), 0.02); all += s; if (s.phase == Phase.PARKED || s.phase == Phase.HIT) break }
            val scene = LiveScene.sceneJson(sc, car.key); val o = JSONObject(scene); assertEquals(sc.obstacles.size, o.getJSONArray("obs").length()); assertEquals(5, o.getJSONArray("slot").length()); assertTrue(o.getString("kind") in listOf("perp_rev", "perp_fwd", "parallel", "angled"))
            val pick = listOf(all.first(), all.firstOrNull { it.hazard != null } ?: all[all.size / 3], all[all.size * 2 / 3])
            val top = app.parkingcoach.render.TopView(ctx).apply { engine = e }; val frames = pick.map { top.snap = it; LiveScene.frameJson(it, it.steeringDeg, true, app.parkingcoach.render.StopMark(sc.formulaX, sc.start.y), mir, top) }; assertEquals(4, JSONObject(frames[0]).getJSONArray("tf").length()); assertTrue(JSONObject(frames[0]).getJSONArray("p").length() == 3)
            File(dir, "$n.json").writeText("{\"scene\":$scene,\"frames\":[${frames.joinToString(",")}]}") }
    }
    /** 페이지가 부르는 파일이 APK 안에 다 있어야 한다(인터넷 안 씀) */
    @Test fun page_files_are_inside_the_app() { val a = org.robolectric.RuntimeEnvironment.getApplication().assets
        for (f in listOf("drive3d/live.html", "drive3d/view.js", "preview/sim.js", "preview/view3d.js", "preview/vendor/three.module.min.js", "preview/vendor/GLTFLoader.js", "preview/vendor/RGBELoader.js", "preview/vendor/BufferGeometryUtils.js",
            "preview/3d/avante-27b.glb", "preview/3d/avante-27s.glb", "preview/3d/grandeur-27b.glb", "preview/3d/grandeur-27s.glb", "preview/3d/tucson-27b.glb", "preview/3d/tucson-27s.glb", "preview/3d/parking_garage_1k.hdr", "preview/3d/t_epoxy.webp", "preview/3d/t_wall2.webp", "preview/3d/t_asphalt.webp", "preview/3d/t_ceil2.webp", "preview/3d/sky.webp", "preview/prep/seat2.webp", "drive3d/cars/avante_pv_own.webp")) a.open("site/$f").use { assertTrue(f, it.read() >= 0) } }
}
