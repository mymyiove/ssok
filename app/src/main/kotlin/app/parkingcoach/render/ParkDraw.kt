package app.parkingcoach.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Shader
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.Phase
import app.parkingcoach.sim.CarModel
import app.parkingcoach.sim.HazType
import app.parkingcoach.sim.Kind
import app.parkingcoach.sim.OBB
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** 초록 선. h 가 없으면 앞 범퍼가 닿을 선(앞 화면에도 보인다), 있으면 비스듬히 나가 뒷바퀴가 설 선(그 자세의 뒷차축) — 웹 view.js stopMark 와 같다 */
class StopMark(val x: Double, val y: Double, val h: Double? = null) {
    fun ends(): Pair<Vec, Vec> { val a = h ?: 0.0; val l = if (h == null) 2.4 else 1.7; val dx = -kotlin.math.sin(a) * l; val dy = kotlin.math.cos(a) * l; return Vec(x + dx, y + dy) to Vec(x - dx, y - dy) }
}

/**
 * 오토파킹뷰(view.js drawParkView 와 같은 수식 · 같은 그림): 플레오스 순정 자동주차 화면처럼 40° 로 비스듬히 내려다본다. 주차장은 고정, 차만 움직인다.
 * 차 = 4° 간격 90각도로 구운 그림(10칸 × 9줄, 한 칸 5.6 × 4.9 m). 3D 엔진이 필요 없다. 그림을 못 읽으면 TopDraw 의 종전 그림으로 그린다.
 */
object ParkDraw {
    private const val E = 40 * PI / 180; private const val D = 34.0; private const val FW = 5.6; private const val UP = 0.35; private const val N = 90; private const val CO = 10; private const val RO = 9
    /** 큰 그림에서 거울을 뺀 차체 폭 비율 */
    private val HQ = mapOf("sedan_hq_front" to 0.90, "suv_hq_front" to 0.89, "sedan_hq_back" to 0.966, "suv_hq_back" to 0.977)
    class Opts(val steer: Double = 0.0, val guide: Boolean = true, val blink: Boolean = false, val pdw: Boolean = true, val light: Boolean = false, val stopMark: StopMark? = null, val ghost: Boolean = true,
               /** 내 차가 옆을 볼 때 큰 그림(홈 미리보기) */ val hi: Boolean = false)

    private val pF = Paint(Paint.ANTI_ALIAS_FLAG); private val pG = Paint(Paint.ANTI_ALIAS_FLAG); private val pB = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val pS = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path(); private val dst = RectF(); private val src = Rect()

    /** 원근: 바닥점 (x, y, z) → 화면. 보일 범위의 네 모서리가 다 들어오게 배율과 가운데를 정한다 */
    class Proj(val W: Float, val H: Float, fr: DoubleArray) {
        val tx = (fr[0] + fr[1]) / 2; val ty = (fr[2] + fr[3]) / 2; private val sE = sin(E); private val cE = cos(E); val f: Double; private val cx: Double; private val cy: Double
        private fun depth(y: Double, z: Double) = D + (y - ty) * cE - z * sE
        init { var a0 = 1e9; var a1 = -1e9; var b0 = 1e9; var b1 = -1e9
            for (x in doubleArrayOf(fr[0], fr[1])) for (y in doubleArrayOf(fr[2], fr[3])) { val d = depth(y, 0.0); val u = (x - tx) / d; val v = -((y - ty) * sE) / d; a0 = min(a0, u); a1 = max(a1, u); b0 = min(b0, v); b1 = max(b1, v) }
            f = min(W / (a1 - a0), H / (b1 - b0)) * 0.98; cx = W / 2 - f * (a0 + a1) / 2; cy = H / 2 - f * (b0 + b1) / 2 }
        fun x(x: Double, y: Double, z: Double = 0.0) = (cx + f * (x - tx) / depth(y, z)).toFloat()
        fun y(y: Double, z: Double = 0.0) = (cy - f * ((y - ty) * sE + z * cE) / depth(y, z)).toFloat()
        fun at(y: Double) = f / depth(y, 0.0)
        val scale = f / D
        /** 차 그림의 각도(그림 한 칸 = 4°) */
        fun yaw(h: Double, c: Vec) = (h + atan2(c.x - tx, c.y - ty + D * cE)) * 180 / PI / 4
    }

    private val mv = FloatArray(9); private val mx = android.graphics.Matrix()
    private fun up(h: Double) = abs(sin(h)) > 0.995
    private fun hqName(model: String, h: Double) = (if (model == "TUCSON") "suv" else "sedan") + "_hq_" + (if (sin(h) < 0) "front" else "back")
    private fun cellOf(yaw: Double) = Math.floorMod(Math.round(yaw).toInt(), N)
    private fun clay(p: Proj, model: String, h: Double, c: Vec, light: Boolean): Pair<String, () -> Bitmap?> {
        val t = if (light) "L" else "D"
        if (up(h)) { val n = hqName(model, h) + t; return "hq:$n" to { Sprites.load("hq:$n", "drive3d/cars/$n.webp") } }
        val i = cellOf(p.yaw(h, c)); val k = "clay:$model$t:$i"; return k to { Sprites.load(k, "drive3d/cars/${model.lowercase()}_pv_clay$t.webp", i, CO, RO) } }
    /** 내 차 색(PM 2026-12-28, view.js PAINT 와 같은 이름): white · black · blue · red */
    var paint = "white"
    val PAINTS = listOf(Triple("white", "흰색", Color.rgb(244, 245, 246)), Triple("black", "검정", Color.rgb(27, 29, 32)), Triple("blue", "파랑", Color.rgb(31, 76, 140)), Triple("red", "빨강", Color.rgb(160, 28, 36)))
    private val tint get() = if (paint == "white") "" else "_$paint"
    private fun side(model: String) = "side:$model$tint"
    private val pR = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN); alpha = 46 }; private val rd = RectF()
    /** 검은 차는 어두운 바닥에서도 보이게 둘레를 옅게 밝힌다 */
    private fun rim(c: Canvas, im: Bitmap, src: Rect?, k: Float, light: Boolean) { if (light || paint != "black") return; val e = max(1.5f, k * 0.035f)
        for (i in 0 until 8) { rd.set(dst); rd.offset((cos(i * PI / 4) * e).toFloat(), (sin(i * PI / 4) * e).toFloat()); c.drawBitmap(im, src, rd, pR) } }

    /** 필요한 그림을 부르고, 다 있는지 알려 준다 */
    fun state(p: Proj, spec: String, ownH: Double, sc: Scenario, light: Boolean, hi: Boolean): Sprites.State {
        val keys = ArrayList<String>()
        if (hi && abs(cos(ownH)) > 0.995) { keys += side(spec); Sprites.load(side(spec), "drive3d/cars/${spec.lowercase()}_hq_side$tint.webp") }
        else { keys += "own:$spec$tint"; if (Sprites.bitmap("own:$spec$tint") == null) { Sprites.dropOwnExcept("$spec$tint"); Sprites.load("own:$spec$tint", "drive3d/cars/${spec.lowercase()}_pv_own$tint.webp") } }
        for (o in sc.obstacles) if (o.isCar) { val (k, get) = clay(p, o.model, o.box.heading, o.box.c, light); keys += k; get() }
        return if (keys.any { Sprites.state(it) == Sprites.State.FAILED }) Sprites.State.FAILED else if (keys.all { Sprites.state(it) == Sprites.State.READY }) Sprites.State.READY else Sprites.State.LOADING
    }

    private fun trace(p: Proj, pts: List<Vec>, z: Double, close: Boolean) { path.reset(); pts.forEachIndexed { i, q -> val x = p.x(q.x, q.y, z); val y = p.y(q.y, z); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; if (close) path.close() }
    private fun fill(c: Canvas, p: Proj, pts: List<Vec>, col: Int, z: Double = 0.0) { trace(p, pts, z, true); pF.color = col; c.drawPath(path, pF) }
    private fun line(c: Canvas, p: Proj, pts: List<Vec>, col: Int, w: Double, dash: FloatArray? = null, close: Boolean = false) { if (pts.size < 2) return; trace(p, pts, 0.0, close); pS.color = col; pS.strokeWidth = w.toFloat(); pS.pathEffect = dash?.let { DashPathEffect(it, 0f) }; c.drawPath(path, pS); pS.pathEffect = null }
    fun floor(light: Boolean) = if (light) Color.rgb(247, 248, 250) else Color.rgb(29, 30, 33)

    fun draw(c: Canvas, p: Proj, model: CarModel, snap: GameSnapshot, sc: Scenario, o: Opts) {
        val W = p.W; val H = p.H; val light = o.light; val k = p.scale; val spec = model.spec
        val mark = if (light) Color.rgb(211, 214, 224) else Color.rgb(74, 76, 86); val slot = if (light) Color.rgb(26, 102, 240) else Color.rgb(106, 165, 255)
        val top = if (light) Color.rgb(233, 234, 240) else Color.rgb(58, 60, 68); val sideC = if (light) mark else Color.rgb(42, 44, 50); val off = if (light) Color.rgb(221, 223, 230) else top
        pF.shader = null; pF.color = floor(light); c.drawRect(0f, 0f, W, H, pF)
        val mk = max(1.5, 0.11 * k)
        for (m in sc.marks) { val cs = m.corners(); if (sc.kind != Kind.ANGLED) line(c, p, cs, mark, mk, close = true) else for (i in intArrayOf(1, 3)) line(c, p, listOf(cs[i], cs[(i + 1) % 4]), mark, mk) }
        fill(c, p, sc.slot.corners(), if (light) Scene.rgba(26, 102, 240, 0.20) else Scene.rgba(74, 144, 255, 0.32)); line(c, p, sc.slot.corners(), slot, mk * 1.2, close = true)
        if (o.ghost && snap.phase != Phase.PARKED) { val gh = if (sc.kind == Kind.PERP_FWD) sc.slot.heading + PI else sc.slot.heading   // 앞코 방향
            fun at(a: Double, b: Double) = Vec(sc.slot.c.x + cos(gh) * a - sin(gh) * b, sc.slot.c.y + sin(gh) * a + cos(gh) * b)
            for (i in 0..1) { val a = 1.1 - i * 0.75; line(c, p, listOf(at(a - 0.45, 0.55), at(a, 0.0), at(a - 0.45, -0.55)), slot, mk * 1.5) } }
        o.stopMark?.let { line(c, p, it.ends().toList(), Color.rgb(0, 224, 116), max(2.0, 0.08 * k), floatArrayOf(7f, 6f)) }
        if (o.guide) { val (l, r) = model.predictedPath(snap.pose, o.steer, snap.reverse, 4.0, 40)   // 갈 길: 띠
            if (l.size > 1) { val a = l.first(); val b = l.last(); pG.shader = LinearGradient(p.x(a.x, a.y), p.y(a.y), p.x(b.x, b.y), p.y(b.y), if (light) Scene.rgba(245, 180, 0, 0.42) else Scene.rgba(255, 210, 40, 0.40), Scene.rgba(255, 210, 40, 0.04), Shader.TileMode.CLAMP)
                trace(p, l + r.asReversed(), 0.0, true); c.drawPath(path, pG); pG.shader = null; for (q in listOf(l, r)) line(c, p, q, if (light) Color.rgb(224, 164, 0) else Color.rgb(255, 210, 40), max(2.0, 0.06 * k)) } }
        if (o.pdw && snap.phase != Phase.READY) { val b = snap.body   // 주차 거리 경고
            for (sn in Scene.sensors(snap, sc)) { val lv = Scene.pdwLevel(sn.d); if (lv == 0) continue; val ang = Scene.angleOf(b.c, sn.p); val base = hypot(sn.p.x - b.c.x, sn.p.y - b.c.y)
                for (i in 1..3) { val rr = base + 0.1 + i * 0.24; line(c, p, (-5..5).map { Vec(b.c.x + cos(ang + it * 0.032) * rr, b.c.y + sin(ang + it * 0.032) * rr) }, if (4 - i <= lv) (if (i == 1) Color.rgb(255, 90, 90) else if (i == 2) Color.rgb(255, 162, 58) else Color.rgb(255, 210, 122)) else off, max(2.0, 0.13 * k)) } } }
        // 서 있는 것: 먼 것부터
        val st = ArrayList<Pair<Double, () -> Unit>>()
        for (ob in sc.obstacles) st += ob.box.c.y to { if (ob.isCar) car(c, p, ob.box, ob.box.heading, ob.model, false, o) else block(c, p, ob.box, if (ob.label == "기둥") 0.9 else 0.35, top, sideC) }
        st += snap.body.c.y to { car(c, p, snap.body, snap.pose.heading, spec.key, true, o) }
        snap.hazard?.let { hz -> st += hz.pos.y to { val x = hz.pos.x; val y = hz.pos.y; val ring = (0 until 24).map { Vec(x + cos(it / 24.0 * 2 * PI) * (hz.type.r + 0.45), y + sin(it / 24.0 * 2 * PI) * (hz.type.r + 0.45)) }
            fill(c, p, ring, Scene.rgba(255, 70, 70, 0.30)); line(c, p, ring, Color.rgb(255, 70, 70), max(2.0, 0.06 * k), close = true)
            val s = p.at(y); Scene.hazSprite(c, hz, p.x(x, y), p.y(y), (s * 1.25).toFloat(), hz.vel.x < 0) } }   // 작은 그림이라 1.25배
        st.sortByDescending { it.first }; for (q in st) q.second()
        pG.shader = LinearGradient(0f, 0f, 0f, H * 0.09f, floor(light), floor(light) and 0xFFFFFF, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H * 0.09f, pG); pG.shader = null   // 먼 쪽은 옅게
    }

    private val SHADOW = arrayOf(0.26 to 0.07, 0.16 to 0.10, 0.06 to 0.16, -0.04 to 0.24)
    private fun car(c: Canvas, p: Proj, b: OBB, h: Double, model: String, mine: Boolean, o: Opts) {
        val ux = cos(h); val uy = sin(h)
        for ((e, a) in SHADOW) { val pts = (0 until 24).map { val t = it / 24.0 * 2 * PI; val cs = cos(t); val sn = sin(t); val q = 1 / (abs(cs).pow(5) + abs(sn).pow(5)).pow(0.2); val x = cs * q * (b.hx + e); val y = sn * q * (b.hy + e); Vec(b.c.x + ux * x - uy * y, b.c.y + uy * x + ux * y) }
            fill(c, p, pts, Scene.rgba(0, 0, 0, if (o.light) a * 0.32 else a)) }
        val s0 = p.at(b.c.y)
        if (!mine && up(h)) { val nm = hqName(model, h); val im = Sprites.bitmap("hq:$nm" + (if (o.light) "L" else "D")) ?: return
            val ax = p.x(b.c.x, b.c.y + b.hx); val ay = p.y(b.c.y + b.hx); val ex = p.x(b.c.x, b.c.y - b.hx); val ey = p.y(b.c.y - b.hx); val w = (2 * b.hy / HQ.getValue(nm) * s0).toFloat(); val hh = w * im.height / im.width * 1.16f
            c.save(); c.translate(ex, ey); c.skew((ex - ax) / (ey - ay), 0f); dst.set(-w / 2, -hh - 0.02f * s0.toFloat(), w / 2, -0.02f * s0.toFloat()); c.drawBitmap(im, null, dst, pB); c.restore(); return }
        val hs = if (mine && o.hi && abs(ux) > 0.995) Sprites.bitmap(side(model)) else null
        if (hs != null) { val w = (2 * b.hx * s0).toFloat(); val hh = w * hs.height / hs.width; val dy = 0.10f * s0.toFloat()
            c.save(); c.translate(p.x(b.c.x, b.c.y - b.hy), p.y(b.c.y - b.hy)); if (ux < 0) c.scale(-1f, 1f); dst.set(-w / 2, -hh + dy, w / 2, dy); rim(c, hs, null, s0.toFloat(), o.light); c.drawBitmap(hs, null, dst, pB); c.restore(); return }
        val yaw = p.yaw(h, b.c); val i0 = Math.round(yaw); val i = cellOf(yaw); val im = Sprites.bitmap(if (mine) "own:$model$tint" else "clay:$model${if (o.light) "L" else "D"}:$i") ?: return
        val fw = if (mine) im.width / CO else im.width; val fh = if (mine) im.height / RO else im.height; if (mine) src.set(i % CO * fw, i / CO * fh, (i % CO + 1) * fw, (i / CO + 1) * fh) else src.set(0, 0, fw, fh)
        val s = (s0 * FW / fw).toFloat()
        c.save(); c.translate(p.x(b.c.x, b.c.y), p.y(b.c.y)); 
        // 카메라가 차 쪽으로 돈 만큼 사진이 기울어 보이던 것(PM 2026-12-24): 바닥의 가로 · 세로 방향을 화면 원근에 맞춘다(view.js 와 같다)
        run { val ph = i0 * 4 * PI / 180 - h; val cp = cos(ph); val sp = sin(ph); val x = b.c.x; val y = b.c.y
            val xx = (p.x(x + 0.5, y) - p.x(x - 0.5, y)) / s0; val yx = (p.x(x, y + 0.5) - p.x(x, y - 0.5)) / s0; val yy = (p.y(y + 0.5) - p.y(y - 0.5)) / s0   // 가로 방향은 높이가 그대로
            mv[0] = (xx * cp - yx * sp).toFloat(); mv[1] = (-(xx * sp + yx * cp) / sin(E)).toFloat(); mv[2] = 0f; mv[3] = (-yy * sp).toFloat(); mv[4] = (-yy * cp / sin(E)).toFloat(); mv[5] = 0f; mv[6] = 0f; mv[7] = 0f; mv[8] = 1f; mx.setValues(mv); c.concat(mx) }
        val t = -(fh / 2f + (UP * fw / FW).toFloat()) * s; dst.set(-fw * s / 2, t, fw * s / 2, t + fh * s); if (mine) rim(c, im, src, s0.toFloat(), o.light); c.drawBitmap(im, src, dst, pB); c.restore()
        if (mine && o.blink) for (sx in doubleArrayOf(-1.0, 1.0)) for (sy in doubleArrayOf(-1.0, 1.0)) { if (uy * sx > 0.35) continue
            val lx = b.c.x + ux * sx * b.hx * 0.96 - uy * sy * b.hy * 0.86; val ly = b.c.y + uy * sx * b.hx * 0.96 + ux * sy * b.hy * 0.86; val x = p.x(lx, ly, 0.72); val y = p.y(ly, 0.72); val r = (0.5 * p.scale).toFloat()
            pG.shader = RadialGradient(x, y, r, intArrayOf(Color.rgb(255, 170, 40), Scene.rgba(255, 138, 0, 0.75), Scene.rgba(255, 138, 0, 0.0)), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP); c.drawCircle(x, y, r, pG); pG.shader = null }
    }
    private fun block(c: Canvas, p: Proj, b: OBB, z: Double, top: Int, side: Int) { val cs = b.corners()
        for (i in 0 until 4) { val a = cs[i]; val q = cs[(i + 1) % 4]; val nx = q.y - a.y; val ny = -(q.x - a.x); val mx = (a.x + q.x) / 2 - b.c.x; val my = (a.y + q.y) / 2 - b.c.y; val out = if (nx * mx + ny * my > 0) ny else -ny
            if (out < 0) { path.reset(); path.moveTo(p.x(a.x, a.y), p.y(a.y)); path.lineTo(p.x(q.x, q.y), p.y(q.y)); path.lineTo(p.x(q.x, q.y, z), p.y(q.y, z)); path.lineTo(p.x(a.x, a.y, z), p.y(a.y, z)); path.close(); pF.color = side; c.drawPath(path, pF) } }
        fill(c, p, cs, top, z) }
}
