package app.parkingcoach.run

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import app.parkingcoach.MainActivity
import app.parkingcoach.R
import app.parkingcoach.game.GameEngine
import app.parkingcoach.render.BrakeBarView
import app.parkingcoach.render.ClusterData
import app.parkingcoach.render.ClusterView
import app.parkingcoach.render.MirrorView
import app.parkingcoach.render.PrepView
import app.parkingcoach.render.StalkView
import app.parkingcoach.render.TopView
import app.parkingcoach.sim.HazType
import app.parkingcoach.vehicle.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/**
 * Pleos Connect 2.1.0 앱 창 크기에서 돌려 본다. 에뮬레이터 실측(2026-10-26): 앱 창 1682×1350 px · 160 dpi → MainActivity.attachBaseContext 가 ×1.314 로 dp 를 키워
 * 앱이 보는 화면은 1280×1027 dp. 여기서는 그 dp 상자를 그대로 쓴다(1280×720 기준 레이아웃이 세로로 1.43배 늘어난 상태 — 아래 줄이 가장 많이 변한다).
 * 그림은 NATIVE 그래픽으로 실제로 그려 app/build/pleos-shots/ 에 남긴다(에뮬레이터 캡처가 아니라 Robolectric 소프트웨어 캔버스).
 * 확인 항목(PM 2026-10-27): ① 핸들·기어·조작부·계기판이 잘리거나 겹치지 않는지 ② 미러 탭 = 반대쪽 · 끌기 = 각도 · 두 번 = 원위치 ③ 연습하기 비상등 → D 로 배지 1/7 → 3/7 + ✓ 팝업 + '여기서 멈춤'
 * ④ 타기 전 준비 의자·핸들·룸미러 끌기, 사이드미러 탭 = 거울 맞추기 ⑤ 8번 보행자 등장 ⑥ onPause 중에도 프레임 루프(깜빡이 카메라 창).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h921dp-land-mdpi")   // 플레오스 17인치 가로 창 = 에뮬레이터 실측 1682 × 1210 px(공식 예제 앱 캡처와 같다) ÷ 1.314
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PleosWindowTest {
    private val W = 1280; private val H = 921
    private val outDir = File("build/pleos-shots").apply { mkdirs() }
    @Before fun pauseChoreographer() { app.parkingcoach.render.Sprites.sync = true; MainActivity.use3d = false; ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16)) }
    private fun frames(n: Int) { repeat(n) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40)) } }
    private fun layout(a: MainActivity): View { val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY)); root.layout(0, 0, W, H); return root }
    private fun shot(a: MainActivity, name: String) { val root = layout(a)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
        FileOutputStream(File(outDir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun shotView(v: View, w: Int, h: Int, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp)); FileOutputStream(File(outDir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun field(a: Any, name: String): java.lang.reflect.Field = a.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun tap(v: View, x: Float, y: Float, action: Int) { val t = SystemClock.uptimeMillis(); v.dispatchTouchEvent(MotionEvent.obtain(t, t, action, x, y, 0)) }
    private fun click(v: View, x: Float, y: Float) { tap(v, x, y, MotionEvent.ACTION_DOWN); tap(v, x, y, MotionEvent.ACTION_UP) }
    /** 창 좌표 사각형(레이아웃 뒤) */
    private fun rectOf(root: View, v: View): Rect { val r = Rect(0, 0, v.width, v.height); (root as android.view.ViewGroup).offsetDescendantRectToMyCoords(v, r); return r }
    private fun open(mode: Int = R.id.startGuide): Pair<ActivityController<MainActivity>, MainActivity> {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        a.findViewById<View>(R.id.opening).performClick(); a.findViewById<View>(mode).performClick(); frames(12)
        frames(2); return c to a }
    private fun engine(a: MainActivity) = field(a, "engine").get(a) as GameEngine
    private fun brakeFull(a: MainActivity) { val b = a.findViewById<BrakeBarView>(R.id.brake); tap(b, b.width - 8f, b.height / 2f, MotionEvent.ACTION_DOWN); tap(b, b.width - 8f, b.height / 2f, MotionEvent.ACTION_UP); assertTrue(b.latch) }
    private fun brakeOff(a: MainActivity) { val b = a.findViewById<BrakeBarView>(R.id.brake); click(b, 4f, b.height / 2f); assertEquals(0.0, b.depth, 0.01) }

    /** 홈 · 팁 · 결과 화면을 앱 창 크기로 그려 둔다(눈으로 보는 용도 — 새 디자인을 옮길 때 전후 비교) */
    @Test fun shots_home_tips_done() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        frames(2); shot(a, "pleos-00-opening")
        a.findViewById<View>(R.id.opening).performClick(); frames(4); shot(a, "pleos-0a-home")
        a.findViewById<View>(R.id.dTips).performClick(); frames(2); shot(a, "pleos-0b-tips")
        a.findViewById<View>(R.id.prepSeatBtn).performClick(); frames(2); shot(a, "pleos-0d-prep"); a.findViewById<View>(R.id.dMir).performClick(); frames(2); shot(a, "pleos-0e-mirprac")
        a.findViewById<View>(R.id.dTips).performClick(); a.findViewById<View>(R.id.tabToHelp).performClick(); frames(2); shot(a, "pleos-0f-help"); a.findViewById<View>(R.id.dLb).performClick(); frames(2); shot(a, "pleos-0g-records"); a.findViewById<View>(R.id.dHome).performClick()
        a.findViewById<View>(R.id.startGuide).performClick(); frames(6)
        a.javaClass.getDeclaredMethod("showDone").apply { isAccessible = true }.invoke(a); frames(2); shot(a, "pleos-0c-done")
        a.findViewById<View>(R.id.again).performClick(); frames(2); a.findViewById<View>(R.id.ssokBox).visibility = View.VISIBLE; a.findViewById<View>(R.id.ssokDim).visibility = View.VISIBLE; frames(2); shot(a, "pleos-0h-ssok")
        a.findViewById<View>(R.id.ssokBox).visibility = View.GONE; a.findViewById<View>(R.id.ssokDim).visibility = View.GONE; a.findViewById<View>(R.id.moreBtn).performClick(); frames(2); shot(a, "pleos-0i-more")   // 쏙 순간 판 모양만(시연 끝까지 돌리지 않고 켜서 본다)
    }

    /** 틀린 연습 추천 · 결과의 빨간 점 · 점수 모드 첫 문장의 테두리 */
    @Test fun weak_and_hits() {
        val pf = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ssok", 0); pf.edit().putStringSet("weak", setOf("2|1|10", "5|3|5")).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); a.findViewById<View>(R.id.opening).performClick(); frames(3); assertEquals("가장 많이 틀린 5번이 먼저", 4, field(a, "stageIdx").get(a)); shot(a, "pleos-9a-weak")
        a.findViewById<View>(R.id.startBtn).performClick(); frames(4); shot(a, "pleos-9b-score")
        val e = engine(a); fun go(st: Float, n: Int, sig: app.parkingcoach.vehicle.Signal) = repeat(n) { i -> e.tick(app.parkingcoach.vehicle.VehicleState(steeringDeg = st, signal = if (i < 5) app.parkingcoach.vehicle.Signal.OFF else sig, brake = i < 10, hazardLights = true, gear = app.parkingcoach.vehicle.GearState.PARK, sourceName = "sim"), 0.02) }
        go(-300f, 1500, app.parkingcoach.vehicle.Signal.RIGHT); assertTrue(e.hits > 0); assertEquals(e.hits, e.hitAt.size); val o = e.scenario.obstacles
        for (h in e.hitAt) assertTrue("점이 물건에 닿아 있다", o.minOf { it.box.distTo(h.p) } < 0.1)
        repeat(60) { e.tick(app.parkingcoach.vehicle.VehicleState(steeringDeg = -300f, signal = app.parkingcoach.vehicle.Signal.RIGHT, brake = true, hazardLights = true, gear = app.parkingcoach.vehicle.GearState.PARK, sourceName = "sim"), 0.02) }
        a.findViewById<View>(R.id.pBtn).performClick(); frames(4); assertEquals("결과가 떠야 한다", View.VISIBLE, a.findViewById<View>(R.id.done).visibility); val rp = a.findViewById<app.parkingcoach.render.ReplayView>(R.id.replay); field(rp, "t0").set(rp, 0L); shot(a, "pleos-9c-hit")
        assertTrue("다시 틀리면 4번", pf.getStringSet("weak", emptySet())!!.any { it.startsWith("5|4|") }); pf.edit().remove("weak").commit()
    }
    /** 자동 시연: 켠 뒤 1분 쉬면 시연, 누르면 홈, '직접 하기'는 그 상황을 연습. 끄면 안 뜬다 */
    @Test fun auto_demo() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); a.findViewById<View>(R.id.opening).performClick(); frames(3); val at = field(a, "autoAt")
        fun demo(): Boolean { return field(a, "demo").get(a) != null }
        val home = a.findViewById<View>(R.id.setup)
        fun idle() { at.set(a, System.currentTimeMillis() - 61_000); frames(3) }
        fun press(x: Float, y: Float) { layout(a); val t = SystemClock.uptimeMillis(); for (k in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) a.dispatchTouchEvent(MotionEvent.obtain(t, t, k, x, y, 0)); frames(2) }
        idle(); assertTrue("꺼져 있으면 안 뜬다", !demo()); a.findViewById<View>(R.id.autoBtn).performClick(); idle(); assertTrue(demo()); assertEquals(View.GONE, home.visibility)
        frames(8); shot(a, "pleos-9d-auto")
        press(640f, 300f); assertTrue(!demo()); assertEquals("누르면 홈", View.VISIBLE, home.visibility)
        idle(); assertTrue(demo()); layout(a); val r = rectOf(a.window.decorView, a.findViewById(R.id.demoBtn)); press(r.exactCenterX(), r.exactCenterY()); assertTrue(!demo()); assertEquals("직접 하기는 바로 연습", View.GONE, home.visibility)
        assertTrue(!(field(a, "autoOn").get(a) as Boolean))
        a.getSharedPreferences("ssok", 0).edit().remove("auto").commit()
    }

    @org.junit.After fun lookReset() { androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO) }   // 밝기는 프로세스 전체에 남는다
    /** 카메라 화면을 끌면 고개가 돌고, 손을 떼고 2초 뒤 앞으로 돌아온다. 기어를 바꾸면 바로 앞 */
    @Test fun camera_drag_look() {
        val (_, a) = open(); layout(a); val cam = a.findViewById<app.parkingcoach.render.CameraView>(R.id.cam); val y = cam.height / 2f; val x = cam.width / 2f
        tap(cam, x, y, MotionEvent.ACTION_DOWN); tap(cam, x - 500f, y, MotionEvent.ACTION_MOVE); assertTrue("왼쪽으로 끌면 오른쪽이 보인다 ${cam.lookYaw}", cam.lookYaw < -30); frames(3); assertTrue("누르는 동안 그대로", cam.lookYaw < -30); shot(a, "pleos-8-look-right")
        tap(cam, x - 9000f, y, MotionEvent.ACTION_MOVE); assertEquals(-80.0, cam.lookYaw, 0.01); tap(cam, x, y, MotionEvent.ACTION_UP)
        val t = System.currentTimeMillis(); cam.lookStep(false, false, t + 500); assertEquals("2초 안에는 그대로", -80.0, cam.lookYaw, 0.01); repeat(60) { cam.lookStep(false, false, t + 3000) }; assertEquals("앞으로", 0.0, cam.lookYaw, 0.0)
        tap(cam, x, y, MotionEvent.ACTION_DOWN); tap(cam, x + 300f, y, MotionEvent.ACTION_MOVE); assertTrue(cam.lookYaw > 20); cam.lookStep(true, false, t); assertEquals("기어를 바꾸면 바로 앞", 0.0, cam.lookYaw, 0.0)
        tap(cam, x, y, MotionEvent.ACTION_DOWN); tap(cam, x + 300f, y, MotionEvent.ACTION_MOVE); assertTrue("후방 카메라는 반대 부호", cam.lookYaw < -20); cam.lookStep(true, true, t); assertEquals("돌발이면 바로 앞", 0.0, cam.lookYaw, 0.0)
    }

    /** 어두운 화면: 설정의 '화면 밝기'로 바꿔도 글과 바탕이 같이 바뀐다 */
    @Test @Config(qualifiers = "w1280dp-h921dp-land-night-mdpi") fun dark_screens() {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ssok", 0).edit().putString("look", "auto").commit()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); a.findViewById<View>(R.id.opening).performClick(); frames(3); shot(a, "pleos-7a-dark-home")
        for ((id, n) in listOf(R.id.dTips to "tips", R.id.dMir to "mirror", R.id.dLb to "records", R.id.dSet to "settings")) { a.findViewById<View>(id).performClick(); frames(2); shot(a, "pleos-7b-dark-$n") }
        a.findViewById<View>(R.id.moreClose).performClick(); a.findViewById<View>(R.id.startGuide).performClick(); frames(3); shot(a, "pleos-7c-dark-play")
    }

    /** 차 색: 색 점을 누르면 차 이름 자리가 색 네 개로 바뀌고, 고르면 돌아오며 기억한다 */
    @Test fun car_paint() {
        val P = app.parkingcoach.render.ParkDraw; val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); a.findViewById<View>(R.id.opening).performClick(); frames(3)
        try { val pal = a.findViewById<android.view.ViewGroup>(R.id.paintPal); val seg = a.findViewById<View>(R.id.carSeg); val btn = a.findViewById<View>(R.id.paintBtn); assertEquals("white", P.paint); assertEquals(View.GONE, pal.visibility)
            for ((i, k) in listOf("white", "black", "blue", "red").withIndex().reversed()) { btn.performClick(); frames(1); assertEquals(View.VISIBLE, pal.visibility); assertEquals(View.INVISIBLE, seg.visibility); if (i == 2) shot(a, "pleos-0l-paint-open")
                pal.getChildAt(i).performClick(); frames(2); assertEquals(k, P.paint); assertEquals(View.GONE, pal.visibility); assertEquals(View.VISIBLE, seg.visibility); assertEquals(k, a.getSharedPreferences("ssok", 0).getString("paint", "")); shot(a, "pleos-0l-paint-$k") }
            btn.performClick(); a.findViewById<android.view.ViewGroup>(R.id.homeTabs).getChildAt(2).performClick(); assertEquals("다른 곳을 누르면 닫힌다", View.GONE, pal.visibility)
        } finally { P.paint = "white"; a.getSharedPreferences("ssok", 0).edit().remove("paint").commit() }
    }
    @Test @Config(qualifiers = "w1280dp-h921dp-land-night-mdpi") fun car_paint_dark() {
        val P = app.parkingcoach.render.ParkDraw; org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ssok", 0).edit().putString("look", "auto").putString("paint", "black").commit()
        try { val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); a.findViewById<View>(R.id.opening).performClick(); frames(3); assertEquals("고른 색을 기억한다", "black", P.paint); shot(a, "pleos-0l-paint-dark") } finally { P.paint = "white" }
    }

    /** 확인창 · 점수 결과 · 못 들어간 결과 · 기록 · 자유 연습: 잃을 것이 있을 때만 묻고, 덮은 화면을 봐도 하던 것이 남는다 */
    @Test fun ask_records_result() {
        val (_, a) = open(R.id.startBtn); layout(a); val ask = a.findViewById<View>(R.id.ask); fun tapId(id: Int) { a.findViewById<View>(id).performClick(); frames(2) }; fun vis(id: Int) = a.findViewById<View>(id).visibility == View.VISIBLE
        tapId(R.id.resetBtn); assertEquals("출발 전에는 묻지 않는다", View.GONE, ask.visibility)
        val e = engine(a); field(e, "elapsed").set(e, 9.0); tapId(R.id.resetBtn); assertEquals("하던 연습이 있으면 묻는다", View.VISIBLE, ask.visibility); shot(a, "pleos-6a-ask")
        ask.performClick(); assertEquals("창 밖 = 닫기만", View.GONE, ask.visibility); assertTrue("연습은 그대로", engine(a) === e)
        tapId(R.id.moreBtn); tapId(R.id.helpBtn); assertTrue(vis(R.id.help)); val t0 = e.elapsed; frames(20); assertEquals("덮은 동안 멈춘다", t0, e.elapsed, 1e-9); assertTrue(vis(R.id.dPlay)); tapId(R.id.dPlay); assertTrue("이어 하기 = 같은 판", engine(a) === e && !vis(R.id.help) && !vis(R.id.dock))
        val sl = e.scenario.slot; val b = e.model.body(app.parkingcoach.sim.Pose(0.0, 0.0, sl.heading)).c; fun park(dx: Double, ph: String) { val g = engine(a); field(g, "elapsed").set(g, 52.0); field(g, "pose").set(g, app.parkingcoach.sim.Pose(sl.c.x - b.x + dx, sl.c.y - b.y, sl.heading)); field(g, "inSlot").set(g, ph == "PARKED"); field(g, "phase").set(g, app.parkingcoach.game.Phase.valueOf(ph)); a.javaClass.getDeclaredMethod("showDone").apply { isAccessible = true }.invoke(a) }
        park(0.04, "PARKED"); frames(1); a.findViewById<app.parkingcoach.render.ReplayView>(R.id.replay); shot(a, "pleos-6b-score"); assertTrue(a.findViewById<TextView>(R.id.doneTitle).text.startsWith("쏙! "))
        tapId(R.id.next); assertTrue("저장 안 한 기록", vis(R.id.ask)); tapId(R.id.askYes); assertTrue("저장하고 다음으로", !vis(R.id.done) && a.getSharedPreferences("ssok", 0).getString("pt.1.AVANTE", "")!!.isNotEmpty())
        tapId(R.id.backBtn); assertTrue(vis(R.id.setup)); (a.findViewById<android.widget.LinearLayout>(R.id.stageList)).getChildAt(0).performClick(); frames(1); shot(a, "pleos-6c-home-top5"); tapId(R.id.dLb); shot(a, "pleos-6d-records"); tapId(R.id.dHome)
        (a.findViewById<android.widget.LinearLayout>(R.id.homeTabs)).getChildAt(4).performClick(); (a.findViewById<android.widget.LinearLayout>(R.id.stageList)).getChildAt(1).performClick(); frames(1); shot(a, "pleos-6e-free")
        (a.findViewById<android.widget.LinearLayout>(R.id.homeTabs)).getChildAt(1).performClick(); tapId(R.id.startGuide); val g = engine(a); field(g, "hint").set(g, "아직이에요. 칸에서 옆으로 3.0 m 벗어났어요."); park(3.0, "ENDED"); shot(a, "pleos-6f-ended"); assertTrue(vis(R.id.againPri) && !vis(R.id.next))
    }

    /** ① 아래 줄: 핸들 · 기어 기둥 · 조작부(계기판 / P · 비상등 · 라디오 / 페달) · 미러가 줄 안에 들어오고 서로 겹치지 않는다. 계기판은 조작부 폭 그대로 */
    @Test fun layout_bottomRow_fits_and_noOverlap() {
        val (_, a) = open(); val root = layout(a)
        val bottom = rectOf(root, a.findViewById(R.id.bottom))
        // 새 배치(2026-12-03): 아래 띠 280 = 핸들 280 · 기어 112 · 비상등과 P 100(132 씩) · 어라운드뷰와 미러(남는 폭을 반씩) · 세로 브레이크 132. 계기판은 핸들 뒤(2026-12-28)
        val ids = listOf(R.id.wheelBox, R.id.stalkCol, R.id.ctl, R.id.topView, R.id.mirBox)
        val rs = ids.map { rectOf(root, a.findViewById(it)) }
        assertEquals("띠 높이", 280, bottom.height())
        for ((i, r) in rs.withIndex()) { assertTrue("${ids[i]} 가 아래 띠 밖: $r / $bottom", bottom.contains(r)); assertTrue("${ids[i]} 크기 0", r.width() > 40 && r.height() > 40) }
        for (i in 0 until rs.size - 1) assertTrue("${ids[i]} 와 ${ids[i + 1]} 가 겹침: ${rs[i]} ${rs[i + 1]}", rs[i].right + 16 <= rs[i + 1].left)
        val ctl = rs[2]; val panel = rectOf(root, a.findViewById(R.id.panel)); val haz = rectOf(root, a.findViewById(R.id.hazBtn)); val pb = rectOf(root, a.findViewById(R.id.pBtn)); val brake = rectOf(root, a.findViewById(R.id.brake)); val mir = rs[4]
        assertEquals("계기판은 핸들 칸과 같은 자리", rs[0], panel); assertTrue("비상등 위 · P 아래, 132 씩, 윗선 · 아랫선이 띠와 맞는다: $haz $pb $ctl", haz.height() == 132 && pb.height() == 132 && haz.top == bottom.top && pb.top == haz.bottom + 16 && pb.bottom == bottom.bottom)
        assertTrue("윗선 한 줄(핸들 · 기어 · 비상등 · 어라운드뷰 · 미러)", rs.all { it.top == bottom.top })
        assertTrue("어라운드뷰와 미러는 같은 폭, 그 오른쪽에 세로 브레이크 132 × 280(띠 끝까지)", kotlin.math.abs(mir.width() - rs[3].width()) <= 1 && mir.height() == 280 && brake.width() == 132 && brake.height() == 280 && brake.left == mir.right + 16 && brake.right == bottom.right)
        assertEquals("운전 중에는 독이 없다", View.GONE, a.findViewById<View>(R.id.dock).visibility)
        println("PLEOS bottom=$bottom wheel=${rs[0]} stalk=${rs[1]} ctl=${rs[2]} top=${rs[3]} mir=${rs[4]} panel=$panel brake=$brake")
        shot(a, "pleos-1-play-guide")
        // 계기판만: 실차 모드에서 비상등을 못 읽을 때의 글자('실차 신호 · 비상등 화면')가 TIME 과 겹치지 않는지 눈으로 — 같은 폭으로 따로 그린다
        val cv = ClusterView(a); cv.set(ClusterData(kmh = 2.0, gear = "D", realP = true, sigR = true, brakeD = 1.0, latch = true, steer = -200.0, elapsed = 12.3, src = "pleos-haz"))
        shotView(cv, panel.width(), panel.height(), "pleos-1b-cluster-pleos-haz")
        cv.set(ClusterData(src = "pleos", brakeD = 0.0, latch = false)); shotView(cv, panel.width(), panel.height(), "pleos-1c-cluster-pleos")
    }

    /** 플레오스 공식 화면 규격(Display Layout 표)의 가로 창 여섯: 17 · 14.6 · 12.9인치 · 와이드 셋. 앱이 맞춘 크기(가로 1280 · 세로 720 중 작은 배율)로 재어 아래 띠가 안 잘리고 카메라가 남는지 */
    @Test fun layout_all_pleos_windows() {
        val (_, a) = open(); val root = a.window.decorView
        for ((n, w0, h0) in listOf(Triple("S17", 1700, 1184), Triple("S14.6", 1360, 948), Triple("L12.9", 1274, 855), Triple("W", 1640, 810), Triple("W-ext", 1640, 1400), Triple("WF", 1256, 800))) {
            val k = minOf(w0 / 1280f, h0 / 720f).let { if (it <= 1.05f) 1f else it }; val w = (w0 / k).toInt(); val h = (h0 / k).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val rs = listOf(R.id.wheelBox, R.id.stalkCol, R.id.ctl, R.id.topBox, R.id.mirBox, R.id.brake).map { rectOf(root, a.findViewById(it)) }; val cam = rectOf(root, a.findViewById(R.id.camBox))
            for (i in 0 until rs.size - 1) assertTrue("$n ${rs[i]} ${rs[i + 1]}", rs[i].right + 16 <= rs[i + 1].left)
            assertTrue("$n 오른쪽 끝 ${rs.last()}", rs.last().right <= w - 24 && rs.last().bottom <= h - 24); assertTrue("$n 어라운드뷰 ${rs[3]}", rs[3].width() >= 200); assertTrue("$n 카메라 $cam", cam.height() >= 290)
        }
    }

    /** ② 미러 하나: 탭 = 반대쪽(라벨 '왼쪽'/'오른쪽'), 끌기 = 각도, 두 번 누름 = 그 미러 원위치(반대쪽으로 넘어가 버리지 않는다) */
    @Test fun mirror_tap_drag_doubleTap() {
        val (_, a) = open(); layout(a)
        val mir = a.findViewById<MirrorView>(R.id.mir); val label = a.findViewById<TextView>(R.id.mirLabel); val sw = a.findViewById<View>(R.id.mirSw)
        assertEquals("1번(오른쪽 칸)은 오른쪽 미러가 먼저", 1, mir.side); assertEquals("오른쪽", label.text.toString()); assertEquals("왼쪽 미러로", sw.contentDescription.toString())
        val cx = mir.width / 2f; val cy = mir.height / 2f
        click(mir, cx, cy); assertEquals("한 번 누르면 반대쪽", -1, mir.side); assertEquals("왼쪽", label.text.toString()); assertEquals("오른쪽 미러로", sw.contentDescription.toString())
        frames(10); Thread.sleep(350)   // 두 번 누름 창(300ms) 밖으로
        tap(mir, cx, cy, MotionEvent.ACTION_DOWN); tap(mir, cx - 80, cy + 60, MotionEvent.ACTION_MOVE); tap(mir, cx - 80, cy + 60, MotionEvent.ACTION_UP)
        assertEquals("끌어도 쪽은 그대로", -1, mir.side); assertNotNull("끌면 각도(yaw)", mir.yawDeg); assertNotNull("끌면 각도(pitch)", mir.pitchDeg)
        val yaw = mir.yawDeg!!; val pitch = mir.pitchDeg!!; assertTrue("왼쪽 미러를 왼쪽으로 끌면 바깥(yaw↑): $yaw", yaw > 18.0); assertTrue("아래로 끌면 pitch↑: $pitch", pitch > 8.0)
        frames(2); shot(a, "pleos-2-mirror-left-dragged")
        frames(10); Thread.sleep(350)
        click(mir, cx, cy); click(mir, cx, cy)   // 두 번 누름
        assertEquals("두 번 누르면 그 미러가 원위치(반대쪽으로 안 넘어감)", -1, mir.side); assertNull(mir.yawDeg); assertNull(mir.pitchDeg); assertEquals("왼쪽", label.text.toString())
        frames(10); Thread.sleep(350); click(mir, cx, cy); assertEquals(1, mir.side); assertNull("끌지 않은 오른쪽은 기본 각도", mir.yawDeg)
        sw.performClick(); assertEquals("칩으로도 반대쪽", -1, mir.side)
    }

    /** ③ 연습하기: 비상등(화면 버튼) → 브레이크 밟고 D → 배지 1/7 → 2/7 → 3/7, 계기판 ✓ 팝업, 어라운드뷰 '여기서 멈춤' 점선 */
    @Test fun guideMode_hazard_then_D_advancesBadge() {
        val (_, a) = open(R.id.startGuide); layout(a)
        val step = a.findViewById<TextView>(R.id.step); val panel = a.findViewById<ClusterView>(R.id.panel); val top = a.findViewById<TopView>(R.id.topView)
        assertEquals("연습", a.findViewById<TextView>(R.id.modeChip).text.toString()); assertEquals("1 / 13", step.text.toString()); assertNull(top.stopMark)
        assertTrue(a.findViewById<TextView>(R.id.hintTxt).text.toString().contains("비상등"))
        a.findViewById<View>(R.id.hazBtn).performClick(); frames(2)
        assertEquals("비상등 → 2/13", "2 / 13", step.text.toString()); assertTrue("✓ 팝업: ${panel.data.msg}", panel.data.msg.startsWith("✓ 비상등"))
        assertTrue("브레이크는 시작 때 밟힌 채(고정)", a.findViewById<BrakeBarView>(R.id.brake).latch)
        a.findViewById<StalkView>(R.id.stalk).step(1); frames(2)   // ▼ 한 번 = D
        assertEquals("D 가 들어갔다", "D", engine(a).gear); assertEquals("D → 3/13", "3 / 13", step.text.toString()); assertTrue("✓ 팝업: ${panel.data.msg}", panel.data.msg == "✓ D")   // 완료 이름은 짧게(비상등 · D · 자리 잡기 …, 2026-10-27)
        assertNotNull("공식 자리 단계엔 '여기서 멈춤' 점선", top.stopMark); run { val e = engine(a); val bp = e.model.bumper(e.pose, false); assertEquals("정지선은 뒷바퀴가 아니라 앞범퍼가 닿을 자리", e.scenario.formulaX - 0.15 + kotlin.math.hypot(bp.x - e.pose.x, bp.y - e.pose.y), top.stopMark!!.x, 0.05) }
        shot(a, "pleos-3-guide-3of7")
        // 브레이크를 떼면 크리핑 → 공식 자리에 오면 "지금 멈춰요" → 서면 다음 단계로
        val hint = a.findViewById<TextView>(R.id.hintTxt); brakeOff(a); var i = 0; while (i < 1200 && hint.text.toString() != "지금 멈춰요") { frames(1); i++ }
        assertEquals("공식 자리에서 멈추라고 한다", "지금 멈춰요", hint.text.toString()); a.findViewById<BrakeBarView>(R.id.brake).let { b -> click(b, b.width - 4f, b.height / 2f) }; frames(10)
        assertEquals("공식 자리 도달 → 5/13 (프레임 $i)", "5 / 13", step.text.toString()); assertNull("점선은 그 단계에서만", top.stopMark)
    }

    /** ④ 팁 › 타기 전 준비: 의자·핸들 끌기, 룸미러 탭에서 거울 끌기, 사이드미러 탭 = 거울 맞추기 */
    @Test fun prep_seat_room_side() {
        val (_, a) = open(); layout(a)
        a.findViewById<View>(R.id.dTips).performClick(); assertEquals(View.VISIBLE, a.findViewById<View>(R.id.tips).visibility)
        a.findViewById<View>(R.id.prepSeatBtn).performClick(); frames(2); layout(a)
        val prep = a.findViewById<View>(R.id.prep); val pv = a.findViewById<PrepView>(R.id.prepView); assertEquals(View.VISIBLE, prep.visibility); assertEquals("seat", pv.tab)
        assertTrue("준비 화면이 그려질 크기 ${pv.width}×${pv.height}", pv.width >= 400 && pv.height >= 200)
        val say = a.findViewById<TextView>(R.id.prepTitle); val pass = say
        fun drag(dx: Float, dy: Float) { val x = pv.width / 2f; val y = pv.height / 2f; tap(pv, x, y, MotionEvent.ACTION_DOWN); tap(pv, x + dx, y + dy, MotionEvent.ACTION_MOVE); tap(pv, x + dx, y + dy, MotionEvent.ACTION_UP) }
        assertEquals("처음은 너무 뒤", 4, pv.seatStep); assertTrue(say.text.contains("의자를 앞으로")); drag(-pv.width.toFloat(), 0f)
        assertEquals("끝까지 당기면 핸들에 닿는 자리", 0, pv.seatStep); assertTrue(say.text.contains("의자를 뒤로")); assertTrue("맞췄어요" !in pass.text); shot(a, "pleos-4a-prep-seat0")
        pv.seat = 2.0; pv.onChange?.invoke(); assertEquals("의자를 맞췄어요", pass.text.toString()); shot(a, "pleos-4a-prep-seat")
        a.findViewById<View>(R.id.prepTabWheel).performClick(); frames(1); assertEquals("wheel", pv.tab); assertEquals(0, pv.wheelStep); assertTrue(say.text.contains("핸들을 위로")); drag(0f, -pv.height.toFloat())
        assertEquals("끝까지 올리면 계기판이 가린다", 2, pv.wheelStep); assertTrue(say.text.contains("핸들을 아래로")); shot(a, "pleos-4a-prep-wheel")
        a.findViewById<View>(R.id.prepTabRoom).performClick(); frames(1); assertEquals("room", pv.tab)
        drag(-pv.width.toFloat(), 0f); assertEquals("왼쪽 끝", -40.0, pv.mx, 0.1); assertTrue(say.text.toString().startsWith("미러를 오른쪽으로"))
        pv.mx = 0.0; pv.my = 0.0; pv.onChange?.invoke(); assertEquals("룸미러를 맞췄어요", pass.text.toString()); shot(a, "pleos-4b-prep-room")
        a.findViewById<View>(R.id.dTips).performClick(); a.findViewById<View>(R.id.prepSideBtn).performClick(); frames(2)
        assertEquals("사이드미러 카드 = 미러 맞추기", View.VISIBLE, a.findViewById<View>(R.id.mirprac).visibility); assertEquals(View.GONE, prep.visibility); shot(a, "pleos-4c-mirror-practice")
        a.findViewById<View>(R.id.dPlay).performClick(); assertEquals("이어 하기 = 하던 연습으로", View.GONE, a.findViewById<View>(R.id.mirprac).visibility); assertEquals(View.GONE, a.findViewById<View>(R.id.setup).visibility)
    }

    /** 홈 중급 탭: 통과 체크 · 점수 · 돌발 사람 그림이 한 줄에 맞게 보이는가 */
    @Test fun home_row_marks() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); a.findViewById<View>(R.id.opening).performClick()
        a.getSharedPreferences("ssok", 0).edit().putStringSet("cleared", setOf("6", "8")).putString("pt.7.AVANTE", "96|A|12.25|38.9|1").apply()
        (a.findViewById<android.widget.LinearLayout>(R.id.homeTabs)).getChildAt(2).performClick(); frames(1); layout(a); shot(a, "pleos-0k-home-marks")
    }

    /** ⑤ 8번(중급 · 후면 · 보행자): D 로 가면 사람이 옆에서 걸어 나오고 경보 배너 · 어라운드뷰 · 카메라에 보인다. 멈추면 '멈춤'으로 센다 */
    @Test fun stage8_walker_appears() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        a.findViewById<View>(R.id.opening).performClick(); field(a, "stageIdx").set(a, 7); a.findViewById<View>(R.id.startBtn).performClick(); frames(12)
        frames(2); layout(a)
        val e = engine(a); assertEquals(8, e.scenario.title.substringBefore('.').toInt()); assertEquals(HazType.WALKER, e.scenario.hazType)
        a.findViewById<View>(R.id.hazBtn).performClick(); a.findViewById<StalkView>(R.id.stalk).step(1); frames(2); assertEquals("D", e.gear)
        brakeOff(a); var i = 0; while (i < 400 && e.hazard == null) { frames(1); i++ }
        val hz = e.hazard; assertNotNull("돌발이 나와야 한다(프레임 $i, 이동 ${"%.1f".format(e.travelled)} m)", hz); assertEquals(HazType.WALKER, hz!!.type)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.hazBanner).visibility); assertTrue(a.findViewById<TextView>(R.id.hazBanner).text.toString().contains("보행자"))
        val p0 = hz.pos; brakeFull(a); frames(12); assertTrue("사람이 걸어 나온다", Math.hypot(hz.pos.x - p0.x, hz.pos.y - p0.y) > 0.3)
        shot(a, "pleos-5-stage8-walker")
        var j = 0; val seen = HashSet<Int>(); while (j < 600 && e.hazard != null) { e.hazard?.let { seen += it.frame() }; frames(1); j++ }
        assertTrue("서서(6) 인사하고(7) 걸어서 지나간다: $seen", 6 in seen && 7 in seen && seen.any { it < 6 } && seen.any { it > 9 } && seen.none { it in 8..9 })
        assertEquals("멈춰 섰으니 사고 0", 0, e.hazStats.hit); assertEquals(1, e.hazStats.avoided); assertEquals(View.GONE, a.findViewById<View>(R.id.hazBanner).visibility)
    }

    /** ⑥ 깜빡이를 켜면 Pleos 가 사각지대 카메라 창을 띄워 onPause 된다 — 프레임 루프는 onStart~onStop 이라 그동안에도 돈다. onStop 이면 멈추고 다시 start 하면 이어진다 */
    @Test fun frameLoop_runsWhilePaused_stopsOnStop() {
        val (c, a) = open(R.id.startBtn); layout(a)
        a.findViewById<StalkView>(R.id.stalk).step(1); frames(2); brakeOff(a); frames(5)
        val e = engine(a); val t0 = e.elapsed; assertTrue("움직이는 중", t0 > 0)
        c.pause(); frames(10); val t1 = e.elapsed; assertTrue("onPause 중에도 게임이 간다: $t0 → $t1", t1 > t0 + 0.2)
        c.stop(); frames(10); val t2 = e.elapsed; assertEquals("onStop 이면 멈춘다", t1, t2, 1e-9)
        c.restart().resume(); frames(10); val t3 = e.elapsed; assertTrue("다시 보이면 이어진다: $t2 → $t3", t3 > t2 + 0.2)
        assertFalse("세션은 그대로(홈으로 안 튕김)", a.findViewById<View>(R.id.setup).visibility == View.VISIBLE)
    }
}
