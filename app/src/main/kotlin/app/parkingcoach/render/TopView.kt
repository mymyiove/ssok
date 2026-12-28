package app.parkingcoach.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import app.parkingcoach.game.GameEngine
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.Phase
import app.parkingcoach.sim.CarModel
import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.OBB
import app.parkingcoach.sim.Pose
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Vec
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 어라운드뷰 탑뷰(view.js drawTopView): 아스팔트·주차선·현대차 꼴 탑뷰 차·가이드라인·앞바퀴·주차 거리 경고 호·돌발. 리플레이·미리보기도 같은 그리기를 쓴다. */
object TopDraw {
    class Map(val ox: Float, val oy: Float, val scale: Float, val proj: ParkDraw.Proj? = null) { fun X(x: Double) = ox + (x * scale).toFloat(); fun Y(y: Double) = oy - (y * scale).toFloat()
        /** 바닥점 → 화면(비스듬한 그림이면 원근까지) */ fun px(p: Vec) = proj?.x(p.x, p.y) ?: X(p.x); fun py(p: Vec) = proj?.y(p.y) ?: Y(p.y) }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    /** 글꼴은 화면(View)이 만들어질 때 받는다 */ fun font(t: android.graphics.Typeface) { pText.typeface = t }
    private val path = Path(); private val rect = RectF()
    private var vbSc: Scenario? = null; private var vbBox: OBB? = null

    private fun poly(c: Canvas, m: Map, pts: List<Vec>, fill: Int?, stroke: Int?, lw: Float = 1f, dash: FloatArray? = null) {
        path.reset(); pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(m.X(p.x), m.Y(p.y)) else path.lineTo(m.X(p.x), m.Y(p.y)) }; path.close()
        if (fill != null) { pFill.color = fill; c.drawPath(path, pFill) }
        if (stroke != null) { pStroke.color = stroke; pStroke.strokeWidth = lw; pStroke.pathEffect = dash?.let { android.graphics.DashPathEffect(it, 0f) }; c.drawPath(path, pStroke); pStroke.pathEffect = null }
    }
    private fun line(c: Canvas, m: Map, pts: List<Vec>, col: Int, lw: Float, dash: FloatArray? = null) {
        if (pts.size < 2) return
        path.reset(); pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(m.X(p.x), m.Y(p.y)) else path.lineTo(m.X(p.x), m.Y(p.y)) }
        pStroke.color = col; pStroke.strokeWidth = lw; pStroke.pathEffect = dash?.let { android.graphics.DashPathEffect(it, 0f) }; c.drawPath(path, pStroke); pStroke.pathEffect = null
    }
    private fun rr(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, fill: Int) { rect.set(x, y, x + w, y + h); pFill.color = fill; pFill.shader = null; c.drawRoundRect(rect, r, r, pFill) }
    /** 현대 엠블럼 꼴(기울어진 H 를 감싼 타원, view.js drawEmblem): 내 차 보닛·트렁크에만 */
    private fun emblem(c: Canvas, x: Float, y: Float, w: Float, angDeg: Float, col: Int) {
        val h = w * 0.5f; val t = w * 0.09f; c.save(); c.translate(x, y); c.rotate(angDeg)
        pStroke.color = col; pStroke.strokeWidth = t; pStroke.pathEffect = null; rect.set(-(w / 2 - t / 2), -(h / 2 - t / 2), w / 2 - t / 2, h / 2 - t / 2); c.drawOval(rect, pStroke)
        val sk = w * 0.08f; val x0 = -w * 0.18f; val x1 = w * 0.18f; val y0 = -h * 0.26f; val y1 = h * 0.26f
        path.reset(); path.moveTo(x0 + sk, y0); path.lineTo(x0 - sk, y1); path.moveTo(x1 + sk, y0); path.lineTo(x1 - sk, y1); path.moveTo(x0, 0f); path.lineTo(x1, 0f); c.drawPath(path, pStroke); c.restore()
    }
    private fun trap(c: Canvas, x0: Float, w0: Float, x1: Float, w1: Float, fill: Int) { path.reset(); path.moveTo(x0, -w0 / 2); path.lineTo(x1, -w1 / 2); path.lineTo(x1, w1 / 2); path.lineTo(x0, w0 / 2); path.close(); pFill.color = fill; c.drawPath(path, pFill) }

    /** 탑뷰 차(현대차 꼴): 세단은 보닛이 길고 캐빈이 뒤로, SUV 는 캐빈이 길고 루프랙. 앞 가로 한 줄 램프(아반떼는 두 토막)·뒤 빨간 띠·미러. */
    fun drawCarTop(c: Canvas, m: Map, b: OBB, hex: Int, mine: Boolean, blink: Boolean, model: String) {
        val suv = CarSpec.byKey(model).shape == "suv"
        c.save(); c.translate(m.X(b.c.x), m.Y(b.c.y)); c.rotate(-Math.toDegrees(b.heading).toFloat())
        val L = (b.hx * 2 * m.scale).toFloat(); val Wd = (b.hy * 2 * m.scale).toFloat()
        rr(c, -L / 2 + 3, -Wd / 2 + 4, L, Wd, Wd * 0.18f, Scene.rgba(0, 0, 0, 0.4))
        for ((fx, fy) in listOf(0.3f to 0.5f, 0.3f to -0.5f, -0.3f to 0.5f, -0.3f to -0.5f)) rr(c, fx * L - Wd * 0.17f, fy * Wd - Wd * 0.07f, Wd * 0.34f, Wd * 0.14f, 2f, Color.rgb(16, 17, 20))
        rect.set(-L / 2, -Wd / 2, L / 2, Wd / 2); pFill.shader = LinearGradient(0f, -Wd / 2, 0f, Wd / 2, intArrayOf(Scene.shade(hex, 0.8), Scene.shade(hex, 1.08), Scene.shade(hex, 0.75)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        pFill.color = Color.WHITE; c.drawRoundRect(rect, Wd * (if (suv) 0.16f else 0.22f), Wd * (if (suv) 0.16f else 0.22f), pFill); pFill.shader = null
        val cab = if (suv) floatArrayOf(0.22f, 0.05f, -0.4f, -0.49f, 0.84f, 0.74f) else floatArrayOf(0.26f, 0.06f, -0.26f, -0.38f, 0.8f, 0.68f)   // f0 f1 r1 r0 w0 w1
        trap(c, cab[0] * L, Wd * cab[4], cab[1] * L, Wd * cab[5], Color.rgb(26, 40, 56))
        rr(c, cab[2] * L, -Wd * cab[5] / 2, (cab[1] - cab[2]) * L, Wd * cab[5], Wd * 0.06f, Scene.shade(hex, 1.15))
        trap(c, cab[2] * L, Wd * cab[5], cab[3] * L, Wd * cab[4], Color.rgb(26, 40, 56))
        if (suv) for (sy in floatArrayOf(-1f, 1f)) rr(c, cab[2] * L, sy * Wd * 0.33f - 1, (cab[1] - cab[2]) * L, 2f, 1f, Color.rgb(42, 44, 49))
        rr(c, cab[0] * L - L * 0.03f, -Wd * 0.62f, L * 0.05f, Wd * 0.12f, 2f, Scene.shade(hex, 0.9)); rr(c, cab[0] * L - L * 0.03f, Wd * 0.5f, L * 0.05f, Wd * 0.12f, 2f, Scene.shade(hex, 0.9))
        val segs = if (model == "AVANTE") listOf(-0.46f to -0.14f, 0.14f to 0.46f) else listOf(-0.46f to 0.46f)
        for ((s0, s1) in segs) rr(c, L / 2 - L * 0.035f, s0 * Wd, L * 0.03f, (s1 - s0) * Wd, 1.5f, Color.rgb(244, 246, 255))
        rr(c, -L / 2 + L * 0.005f, -Wd * 0.46f, L * 0.025f, Wd * 0.92f, 1.5f, Color.rgb(224, 52, 44))
        if (blink) for (sy in floatArrayOf(-1f, 1f)) { rr(c, L * 0.4f, sy * Wd * 0.44f - Wd * 0.06f, L * 0.08f, Wd * 0.12f, 2f, Color.rgb(255, 179, 64)); rr(c, -L * 0.47f, sy * Wd * 0.44f - Wd * 0.06f, L * 0.08f, Wd * 0.12f, 2f, Color.rgb(255, 179, 64)) }
        if (mine) { pStroke.color = Scene.rgba(255, 255, 255, 0.7); pStroke.strokeWidth = 1.5f; c.drawRoundRect(rect, Wd * 0.22f, Wd * 0.22f, pStroke)
            if (Wd > 18) { emblem(c, L * 0.42f, 0f, Wd * 0.22f, 90f, Color.rgb(232, 234, 239)); emblem(c, -L * 0.42f, 0f, Wd * 0.2f, 90f, Color.rgb(232, 234, 239)) } }   // 보닛·트렁크 엠블럼(내 차만, PM 2026-10-27)
        c.restore()
    }

    /** 보이는 범위 = 장면 범위 + 시작 자세(출발할 때 차가 어라운드뷰 밖으로 잘리던 것, view.js _vb) */
    private fun range(model: CarModel, sc: Scenario): OBB = (if (vbSc === sc) vbBox else null) ?: run { var x0 = sc.bounds.c.x - sc.bounds.hx; var x1 = sc.bounds.c.x + sc.bounds.hx; var y0 = sc.bounds.c.y - sc.bounds.hy; var y1 = sc.bounds.c.y + sc.bounds.hy
            for (q in model.body(sc.start).corners()) { x0 = min(x0, q.x - 1.2); x1 = max(x1, q.x + 1.2); y0 = min(y0, q.y - 0.8); y1 = max(y1, q.y + 0.8) }
            OBB(Vec((x0 + x1) / 2, (y0 + y1) / 2), 0.0, (x1 - x0) / 2, (y1 - y0) / 2).also { vbSc = sc; vbBox = it } }
    /** 그림 없이 자리 계산만(3D 그림 위에 길을 얹을 때) */
    fun mapOf(W: Float, H: Float, model: CarModel, sc: Scenario, frame: DoubleArray? = null): Map { val VB = range(model, sc); val pj = ParkDraw.Proj(W, H, frame ?: doubleArrayOf(VB.c.x - VB.hx, VB.c.x + VB.hx, VB.c.y - VB.hy, VB.c.y + VB.hy)); return Map(0f, 0f, pj.scale.toFloat(), pj) }

    /** 어라운드뷰는 순정 탑뷰처럼 내 차가 늘 가운데에서 위를 보고 주차장이 돈다(PM 2026-12-26). view.js drawParkView 의 up 과 같은 범위(UPX · UPY).
     *  3D 를 못 쓸 때만 쓴다. 구운 옆 차 그림은 각도마다 새로 풀어야 해서 바로 위에서 본 그림으로 그린다 */
    private const val UPX = 7.2; private const val UPY = 7.3
    fun drawUp(c: Canvas, W: Float, H: Float, model: CarModel, snap: GameSnapshot, sc: Scenario, steer: Double, guide: Boolean, blink: Boolean, pdw: Boolean, light: Boolean, stopMark: Vec?, ghost: Boolean, ghostCar: Pose?, minText: Float) {
        val a = Math.PI / 2 - snap.pose.heading
        fun p(q: Pose): Pose { val v = Vec(q.x, q.y).rot(a); return Pose(v.x, v.y, q.heading + a) }
        fun b(o: OBB): OBB { return OBB(o.c.rot(a), o.heading + a, o.hx, o.hy) }
        val body = b(snap.body)
        val sc2 = sc.copy(slot = b(sc.slot), marks = sc.marks.map { b(it) }, obstacles = sc.obstacles.map { it.copy(box = b(it.box)) }, start = p(sc.start))
        drawTopView(c, W, H, model, snap.copy(pose = p(snap.pose), body = body), sc2, steer, guide, blink, pdw, light, null, ghost, ghostCar?.let { p(it) }, minText, view = OBB(Vec(body.c.x, body.c.y + (if (snap.reverse) -1.3 else 0.9)), 0.0, UPX, UPY), hazAt = snap.hazard?.pos?.rot(a),
            stopLine = stopMark?.let { Vec(it.x, it.y + 2.4).rot(a) to Vec(it.x, it.y - 2.4).rot(a) }) }

    private val pCut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
    /** 실제 어라운드뷰처럼 앞 · 뒤 범퍼와 양쪽 미러의 카메라 넷이 볼 수 있는 바닥만 남긴다. 그 너머는 막은 것의 색이 바깥으로 늘어진다(PM 2026-12-28, view.js AVM 과 같은 값) */
    private fun avm(c: Canvas, W: Float, H: Float, m: Map, b: OBB, sc: Scenario) {
        val x = b.c.x; val y = b.c.y; val cams = listOf(Vec(x, y + b.hx) to 90, Vec(x, y - b.hx) to -90, Vec(x - b.hy - 0.08, y + 0.55) to 180, Vec(x + b.hy + 0.08, y + 0.55) to 0); val far = 12.0
        c.saveLayer(0f, 0f, W, H, null); val path = android.graphics.Path(); val cuts = ArrayList<android.graphics.Path>()
        for ((p, a0) in cams) { val hit = DoubleArray(191); val kind = IntArray(191)
            val obs = sc.obstacles.filter { it.label != "연석" }.map { it.box.corners() to (if (it.isCar) 1 else 0) }
            for (i in 0..190) { val a = Math.toRadians(a0 + i - 95.0); val dx = cos(a); val dy = sin(a); var t = far; var k = -1
                for ((cs, kk) in obs) for (j in cs.indices) { val q = cs[j]; val r = cs[(j + 1) % cs.size]; val sx = q.x - p.x; val sy = q.y - p.y; val ex = r.x - q.x; val ey = r.y - q.y; val d = dx * ey - dy * ex; if (kotlin.math.abs(d) < 1e-9) continue
                    val u = (sx * dy - sy * dx) / d; if (u < 0 || u > 1) continue; val s = (sx * ey - sy * ex) / d + 0.3; if (s > 0.3 && s < t) { t = s; k = kk } }
                hit[i] = t; kind[i] = k }
            fun at(deg: Double, t: Double, first: Boolean) { val a = Math.toRadians(deg); val px = m.X(p.x + cos(a) * t); val py = m.Y(p.y + sin(a) * t); if (first) path.moveTo(px, py) else path.lineTo(px, py) }
            for (k in 0..1) for (n in 0 until 14) { path.reset(); for (i in 0..190) if (kind[i] == k) { val d = a0 + i - 95.0; val t = hit[i] - 0.1 + n * 0.34; at(d - 0.8, t, true); at(d + 0.8, t, false); at(d + 0.8, t + far, false); at(d - 0.8, t + far, false); path.close() }
                if (path.isEmpty) continue; val f = 1 - Math.pow(1 - n / 13.0, 1.6); val A = if (k == 1) intArrayOf(142, 146, 150) else intArrayOf(169, 171, 166); val B = if (k == 1) intArrayOf(104, 107, 112) else intArrayOf(122, 124, 121); fun mix(j: Int) = (A[j] + (B[j] - A[j]) * f).toInt()
                pFill.shader = null; pFill.color = Color.rgb(mix(0), mix(1), mix(2)); c.drawPath(path, pFill) }
            val cut = android.graphics.Path(); cut.moveTo(m.X(p.x), m.Y(p.y)); for (i in 0..190) { val a = Math.toRadians(a0 + i - 95.0); cut.lineTo(m.X(p.x + cos(a) * hit[i]), m.Y(p.y + sin(a) * hit[i])) }; cut.close(); cuts += cut }
        for (q in cuts) c.drawPath(q, pCut); c.restore() }

    fun drawTopView(c: Canvas, W: Float, H: Float, model: CarModel, snap: GameSnapshot, sc: Scenario, steer: Double, guide: Boolean, blink: Boolean, pdw: Boolean, light: Boolean = false, stopMark: Vec? = null, ghost: Boolean = true, ghostCar: Pose? = null, minText: Float = 11f, frame: DoubleArray? = null, hi: Boolean = false, view: OBB? = null, hazAt: Vec? = null, stopLine: Pair<Vec, Vec>? = stopMark?.let { Vec(it.x, it.y + 2.4) to Vec(it.x, it.y - 2.4) }): Map {
        val spec = model.spec
        val VB = view ?: range(model, sc)
        // 비스듬히 내려다본 그림(ParkDraw). 그림을 읽는 동안은 바닥만, 못 읽으면 아래 종전 그림
        val pj = ParkDraw.Proj(W, H, frame ?: doubleArrayOf(VB.c.x - VB.hx, VB.c.x + VB.hx, VB.c.y - VB.hy, VB.c.y + VB.hy))
        if (view == null) when (ParkDraw.state(pj, spec.key, snap.pose.heading, sc, light, hi)) {
            Sprites.State.READY -> { ParkDraw.draw(c, pj, model, snap, sc, ParkDraw.Opts(steer, guide, blink, pdw, light, stopMark, ghost, hi)); return Map(0f, 0f, pj.scale.toFloat(), pj) }
            Sprites.State.LOADING -> { pFill.shader = null; pFill.color = ParkDraw.floor(light); c.drawRect(0f, 0f, W, H, pFill); return Map(0f, 0f, pj.scale.toFloat(), pj) }
            Sprites.State.FAILED -> {} }
        val scale = min(W / (VB.hx * 2).toFloat(), H / (VB.hy * 2).toFloat()) * (if (view == null) 0.96f else 1f)
        val m = Map(W / 2 - (VB.c.x * scale).toFloat(), H / 2 + (VB.c.y * scale).toFloat(), scale)
        val env = sc.env; val under = env == "underground"
        // 라이트(플레오스 심플) = 밝은 회색 아스팔트 + 진한 회색 주차선 / 다크 = 원래 어두운 바닥 (view.js PAL)
        pFill.shader = null; pFill.color = if (light) (if (under) Color.rgb(217, 219, 224) else if (env == "night") Color.rgb(185, 188, 196) else if (env == "rain") Color.rgb(200, 203, 209) else Color.rgb(226, 228, 232))
            else (if (under) Color.rgb(46, 47, 52) else if (env == "night") Color.rgb(28, 30, 36) else if (env == "rain") Color.rgb(43, 46, 54) else Color.rgb(60, 62, 68)); c.drawRect(0f, 0f, W, H, pFill)
        Scene.noiseOver(c, W, H, if (light) 0.05 else 0.12)
        val markCol = if (light) Scene.rgba(60, 64, 72, 0.45) else Scene.rgba(240, 240, 235, 0.5); val slotCol = if (light) Scene.rgba(40, 44, 52, 0.9) else Scene.rgba(250, 250, 245, 0.95)
        sc.marks.forEach { if (sc.kind != app.parkingcoach.sim.Kind.ANGLED) poly(c, m, it.corners(), null, markCol, max(1.5f, 0.12f * scale))
            else { val cs = it.corners(); pStroke.color = markCol; pStroke.strokeWidth = max(1.5f, 0.12f * scale); pStroke.pathEffect = null; for (i in intArrayOf(1, 3)) c.drawLine(m.X(cs[i].x), m.Y(cs[i].y), m.X(cs[(i + 1) % 4].x), m.Y(cs[(i + 1) % 4].y), pStroke) } }   // 사선 칸은 칸 사이 긴 선만
        poly(c, m, sc.slot.corners(), if (snap.phase == Phase.PARKED) Scene.rgba(58, 209, 124, 0.3) else Scene.rgba(58, 209, 124, if (light) 0.12 else 0.08), slotCol, max(2f, 0.12f * scale))
        for (o in sc.obstacles) {
            if (o.isCar) { drawCarTop(c, m, o.box, o.color, false, false, o.model); continue }
            if (o.label == "기둥") { poly(c, m, o.box.corners(), Color.rgb(142, 139, 132), Color.rgb(240, 192, 32), max(2f, 0.08f * scale)); continue }
            poly(c, m, o.box.corners(), if (o.label == "연석") Color.rgb(139, 141, 147) else Color.rgb(111, 110, 106), null)
            if (o.label != "연석") { val cs = o.box.corners(); line(c, m, listOf(cs[0], cs[1]), Scene.rgba(232, 185, 42, 0.9), 2f) }
        }
        if (view != null) { avm(c, W, H, m, snap.body, sc); poly(c, m, sc.slot.corners(), Color.TRANSPARENT, slotCol, max(2f, 0.12f * scale)) }
        if (guide) { fun pr(st: Double, range: Double, n: Int, col: Int, lw: Float, dash: FloatArray? = null) { val (L, R) = model.predictedPath(snap.pose, st, snap.reverse, range, n); line(c, m, L, col, lw, dash); line(c, m, R, col, lw, dash) }
            pr(0.0, 3.0, 2, Scene.rgba(80, 170, 255, 0.9), 2f, floatArrayOf(8f, 6f)); pr(steer, 4.0, 40, Color.rgb(255, 210, 40), 3.5f); pr(steer, 0.5, 6, Color.rgb(255, 77, 77), 4f)
            // 차량 중앙 연장선(조향 연동, 흰 점선) + 범퍼에서 2 m 눈금 — 현대 GEN5 후방 탑 뷰 규약(리서치 2026-10-27), view.js 와 같다
            val (CL, CR) = model.predictedPath(snap.pose, steer, snap.reverse, 4.0, 40); val C = CL.indices.map { Vec((CL[it].x + CR[it].x) / 2, (CL[it].y + CR[it].y) / 2) }
            line(c, m, C, if (light) Scene.rgba(40, 44, 52, 0.55) else Scene.rgba(255, 255, 255, 0.6), 1.5f, floatArrayOf(5f, 6f))
            var acc = 0.0; for (i in 1 until C.size) { acc += hypot(C[i].x - C[i - 1].x, C[i].y - C[i - 1].y); if (acc >= 2) { val dx = C[i].x - C[i - 1].x; val dy = C[i].y - C[i - 1].y; val n = hypot(dx, dy).coerceAtLeast(1e-6); val nx = -dy / n * 0.35; val ny = dx / n * 0.35
                line(c, m, listOf(Vec(C[i].x - nx, C[i].y - ny), Vec(C[i].x + nx, C[i].y + ny)), if (light) Scene.rgba(40, 44, 52, 0.75) else Scene.rgba(255, 255, 255, 0.85), 2f)
                pText.textSize = max(minText, 0.38f * scale); pText.color = if (light) Scene.rgba(40, 44, 52, 0.8) else Scene.rgba(255, 255, 255, 0.85); c.drawText("2 m", m.X(C[i].x + nx * 5.2), m.Y(C[i].y + ny * 5.2), pText); break } } }
        // 실시간 고스트 차(연습 모드): 공식 경로를 1.5 m 앞서 가는 반투명 파란 차(리서치 2026-10-27)
        if (ghostCar != null) { val off = (spec.wheelbase + spec.frontOverhang - spec.rearOverhang) / 2; val cx = ghostCar.x + cos(ghostCar.heading) * off; val cy = ghostCar.y + sin(ghostCar.heading) * off
            c.save(); c.translate(m.X(cx), m.Y(cy)); c.rotate(-Math.toDegrees(ghostCar.heading).toFloat()); val L = (spec.length * scale).toFloat(); val Wd = (spec.width * scale).toFloat()
            rect.set(-L / 2, -Wd / 2, L / 2, Wd / 2); pFill.shader = null; pFill.color = Scene.rgba(47, 109, 246, 0.2); c.drawRoundRect(rect, Wd * 0.22f, Wd * 0.22f, pFill); pStroke.color = Scene.rgba(47, 109, 246, 0.55); pStroke.strokeWidth = max(1.5f, 0.06f * scale); pStroke.pathEffect = null; c.drawRoundRect(rect, Wd * 0.22f, Wd * 0.22f, pStroke)
            path.reset(); path.moveTo(L / 2 - Wd * 0.05f, 0f); path.lineTo(L / 2 - Wd * 0.45f, -Wd * 0.3f); path.lineTo(L / 2 - Wd * 0.45f, Wd * 0.3f); path.close(); pFill.color = Scene.rgba(47, 109, 246, 0.55); c.drawPath(path, pFill); c.restore() }
        // 목표 자세 유령(PM 2026-10-27 "전진 주차인지 후진 주차인지 딱 안 보인다", view.js 와 같은 그림): 점선 차 + 앞코 + 후진/전진 글자. 들어가면 지운다
        if (ghost && snap.phase != Phase.PARKED) { val gh = if (sc.kind == app.parkingcoach.sim.Kind.PERP_FWD) sc.slot.heading + Math.PI else sc.slot.heading; val col = if (light) Scene.rgba(40, 44, 52, 0.6) else Scene.rgba(255, 255, 255, 0.6)
            c.save(); c.translate(m.X(sc.slot.c.x), m.Y(sc.slot.c.y)); c.rotate(-Math.toDegrees(gh).toFloat()); val L = (spec.length * scale).toFloat(); val Wd = (spec.width * scale).toFloat()
            rect.set(-L / 2, -Wd / 2, L / 2, Wd / 2); pStroke.color = col; pStroke.strokeWidth = max(1.5f, 0.06f * scale); pStroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f); c.drawRoundRect(rect, Wd * 0.22f, Wd * 0.22f, pStroke); pStroke.pathEffect = null
            path.reset(); path.moveTo(L / 2 - Wd * 0.05f, 0f); path.lineTo(L / 2 - Wd * 0.45f, -Wd * 0.3f); path.lineTo(L / 2 - Wd * 0.45f, Wd * 0.3f); path.close(); pFill.shader = null; pFill.color = col; c.drawPath(path, pFill); c.restore() }   // 글자(P · 후진)는 화살표와 겹쳐 뺐다(PM 2026-12-24)
        drawCarTop(c, m, snap.body, Color.rgb(47, 109, 246), true, blink, spec.key)
        val wr = model.wheelAngleRad(steer); val p = snap.pose
        for (sy in doubleArrayOf(spec.width / 2 - 0.12, -(spec.width / 2 - 0.12))) { val cx = p.x + spec.wheelbase * cos(p.heading) - sy * sin(p.heading); val cy = p.y + spec.wheelbase * sin(p.heading) + sy * cos(p.heading)
            poly(c, m, OBB(Vec(cx, cy), p.heading + wr, 0.32, 0.11).corners(), Color.rgb(12, 13, 16), null) }
        if (pdw && snap.phase != Phase.READY) { val b = snap.body
            for (sn in Scene.sensors(snap, sc, hazAt ?: snap.hazard?.pos)) { val lv = Scene.pdwLevel(sn.d); val ang = Scene.angleOf(b.c, sn.p); val base = hypot(sn.p.x - b.c.x, sn.p.y - b.c.y)
                for (k in 1..3) { val r = ((base + 0.12 + k * 0.2) * scale).toFloat(); rect.set(m.X(b.c.x) - r, m.Y(b.c.y) - r, m.X(b.c.x) + r, m.Y(b.c.y) + r)
                    pStroke.color = if (k <= lv) Scene.PDW_COL[lv] else if (light) Scene.rgba(0, 0, 0, 0.07) else Scene.PDW_COL[0]; pStroke.strokeWidth = max(2f, 0.1f * scale)
                    // 캔버스 각은 시계 방향(y 아래) 이라 -(ang) 부터 0.28 rad
                    c.drawArc(rect, Math.toDegrees(-(ang + 0.14)).toFloat(), Math.toDegrees(0.28).toFloat(), false, pStroke) } } }
        stopLine?.let { (q, e) -> val x = m.X((q.x + e.x) / 2); val y = min(m.Y(q.y), m.Y(e.y)); pStroke.color = Color.rgb(0, 224, 116); pStroke.strokeWidth = max(2f, 0.06f * scale); pStroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f)
            c.drawLine(m.X(q.x), m.Y(q.y), m.X(e.x), m.Y(e.y), pStroke); pStroke.pathEffect = null
            if (view == null) { pText.textSize = max(minText * 1.12f, 0.45f * scale); pText.color = Color.rgb(0, 224, 116); val hw = pText.measureText("여기서 멈춰요") / 2 + 8; c.drawText("여기서 멈춰요", x.coerceIn(hw, max(hw, W - hw)), y - 6, pText) } }   // 연습 모드: 핸들을 돌릴 자리(글자는 큰 화면에 있다)
        snap.hazard?.let { hz -> val hp = hazAt ?: hz.pos; val x = m.X(hp.x); val y = m.Y(hp.y); val rr = max(8f, ((hz.type.r + 0.12) * scale).toFloat())
            pFill.color = Scene.rgba(255, 70, 70, 0.28); c.drawCircle(x, y, rr * 1.6f, pFill)                                                 // 경고 테
            pStroke.color = Color.rgb(255, 70, 70); pStroke.strokeWidth = 2f; pStroke.pathEffect = null
            if (hz.type == app.parkingcoach.sim.HazType.CART) { rect.set(x - rr * 0.9f, y - rr * 0.6f, x + rr * 0.9f, y + rr * 0.6f); pFill.color = Color.rgb(215, 218, 224); c.drawRect(rect, pFill); c.drawRect(rect, pStroke) }
            else { rect.set(x - rr * 1.1f, y - rr * 0.7f, x + rr * 1.1f, y + rr * 0.7f); pFill.color = if (hz.type == app.parkingcoach.sim.HazType.CHILD) Color.rgb(242, 201, 76) else Color.rgb(59, 111, 209); c.drawOval(rect, pFill)   // 어깨
                pFill.color = Color.rgb(233, 181, 143); c.drawCircle(x, y, rr * 0.55f, pFill); c.drawOval(rect, pStroke) } }                   // 머리(위에서 본 사람)
        Scene.vignette(c, W, H, min(W, H) * 0.4f, max(W, H) * 0.75f, if (light) 0.12 else 0.45)
        return m
    }
}

class TopView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    init { TopDraw.font(Fonts.bold(ctx)) }
    /** 운전 화면의 어라운드뷰는 낮에도 어두운 그림(조작 띠가 늘 어둡다, 2026-12-03). 홈 미리보기는 테마를 따른다 */
    var engine: GameEngine? = null
    var snap: GameSnapshot? = null
    var steer = 0.0
    var guide = true
    var blink = false
    var pdw = true
    /** 연습 모드: 핸들을 돌릴 자리(공식 자리) 점선 */
    var stopMark: Vec? = null
    /** 칸 안 목표 자세(점선 차 + 후진/전진). 미리보기·리플레이는 끈다 */
    var ghost = true
    /** 연습 모드 실시간 고스트 차: 공식 경로 자세 목록 + 지금 보일 자세 */
    var ghostPoses: List<Pose> = emptyList()
    var ghostCar: Pose? = null
    /** 홈 미리보기: 칸과 출발 자리만 크게, 내 차는 큰 옆모습 그림 */
    var preview = false
    /** 3D 가 이 자리에 그린다(LiveScene) → 여기는 비운다 */
    var live = false
    /** 3D 로 그려 받은 멈춘 그림(홈 미리보기) */
    var still: Bitmap? = null
    fun light() = !Scene.night(context)
    fun range(): DoubleArray? { val e = engine ?: return null; val s = snap ?: return null; return frame(e, s) }
    private val pStill = Paint(Paint.FILTER_BITMAP_FLAG); private val rStill = RectF()
    private var fxSc: Scenario? = null; private var fx: DoubleArray? = null
    init { Sprites.attach(this) }
    /** 보일 범위(시안 dvTop · drawPreview): 장면마다 한 번 정하고, 차가 벗어날 때만 넓힌다 */
    private fun frame(e: GameEngine, s: GameSnapshot): DoubleArray { val sc = e.scenario; val t = sc.slot.c
        if (preview) { val st = sc.start; val fr = doubleArrayOf(min(t.x - 5.4, st.x - 1.9), max(t.x + 5.4, st.x + e.model.spec.length - 0.3), t.y - (if (kotlin.math.abs(cos(sc.slot.heading)) > 0.7) 1.9 else 3.3), max(st.y + 3.6, t.y + 4.4)); for (q in sc.slot.corners()) { fr[0] = min(fr[0], q.x - 0.4); fr[1] = max(fr[1], q.x + 0.4); fr[2] = min(fr[2], q.y - 0.4); fr[3] = max(fr[3], q.y + 0.4) }; return fr }   // 파란 칸은 늘 다 보인다(view.js drawPreview 와 같다)
        val c = s.body.c; var f = if (fxSc === sc) fx else null
        if (f == null) { val hd = cos(s.pose.heading); val d = if (kotlin.math.abs(hd) > 0.5) kotlin.math.sign(hd) * 6.5 else 0.0; f = doubleArrayOf(min(min(c.x, t.x), t.x + d) - 3, max(max(c.x, t.x), t.x + d) + 3, min(c.y, t.y) - 3, max(c.y, t.y) + 3); fxSc = sc; fx = f }
        val m = 2.6; f[0] = min(f[0], c.x - m); f[1] = max(f[1], c.x + m); f[2] = min(f[2], c.y - m); f[3] = max(f[3], c.y + m); return f }
    fun ghostCarNow(pose: Pose): Pose? { val P = ghostPoses; if (P.isEmpty()) return null; var bi = 0; var bd = 1e9
        for (i in P.indices) { val d = (P[i].x - pose.x) * (P[i].x - pose.x) + (P[i].y - pose.y) * (P[i].y - pose.y); if (d < bd) { bd = d; bi = i } }
        val gi = minOf(P.size - 1, bi + 31); return if (gi <= bi || bd > 9) null else P[gi] }   // 4틱마다 한 점 ≈ 4.8 cm → 31점 ≈ 1.5 m 앞, 3 m 넘게 벗어나면 숨김
    override fun onDraw(c: Canvas) {
        val e = engine ?: return; val s = snap ?: return
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0 || live) return
        still?.let { rStill.set(0f, 0f, W, H); c.drawBitmap(it, null, rStill, pStill); return }
        if (!preview) { TopDraw.drawUp(c, W, H, e.model, s, e.scenario, steer, guide, blink, pdw, !Scene.night(context), stopMark, ghost, ghostCar, 16 * resources.displayMetrics.density); return }
        TopDraw.drawTopView(c, W, H, e.model, s, e.scenario, steer, guide, blink, pdw, minText = 16 * resources.displayMetrics.density, light = !Scene.night(context), stopMark = stopMark, ghost = ghost, ghostCar = ghostCar, frame = frame(e, s), hi = preview)
    }
}
