package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.HazStats
import app.parkingcoach.game.Phase
import app.parkingcoach.game.TracePoint
import app.parkingcoach.sim.CarModel
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Vec
import kotlin.math.max
import kotlin.math.min

/**
 * 결과 리플레이(view.js drawReplayTop): 탑뷰 애니메이션(2.5배속) 위에 내가 간 길(파란 실선, 뒷차축)과 공식 궤적(흰 점선 = 같은 상황을 시연 운전자가 간 길)을 겹친다.
 * play() 로 처음부터 다시. 프레임 루프가 invalidate() 를 부른다.
 */
class ReplayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    init { TopDraw.font(Fonts.bold(ctx)) }
    var model: CarModel? = null
    var scenario: Scenario? = null
    var trace: List<TracePoint> = emptyList()
    var ghost: List<Vec> = emptyList()
    /** 부딪힌 곳(빨간 점) */ var hits: List<app.parkingcoach.game.HitPoint> = emptyList()
    /** 3D 그림을 청하는 곳(자세, 핸들, 받는 곳). 없으면 종전 그림 */
    var ask: ((app.parkingcoach.sim.Pose, Double, (android.graphics.Bitmap?) -> Unit) -> Unit)? = null
    private var still: android.graphics.Bitmap? = null; private var stillI = -1; private var asked = false; private var turn = 0; private val rs = android.graphics.RectF(); private val ps = Paint(Paint.FILTER_BITMAP_FLAG)
    /** 내려서 보면: 차 옆 간격(cm). 칸에 들어갔을 때만 */ var gaps: app.parkingcoach.game.GameEngine.Gaps? = null
    private var t0 = 0L; private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    init { Sprites.attach(this) }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold(context) }
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    fun play() { t0 = System.currentTimeMillis(); invalidate() }
    fun set(model: CarModel, sc: Scenario, trace: List<TracePoint>, ghost: List<Vec>, hits: List<app.parkingcoach.game.HitPoint> = emptyList()) { this.hits = hits; this.model = model; this.scenario = sc; this.trace = trace; this.ghost = ghost; frame = range(model, sc, trace, ghost); still = null; stillI = -1; asked = false; turn++; play() }

    /** 그림의 범위 = 지나간 길 + 모범 길 + 파란 칸 + 여유(view.js replayFrame 과 같은 식) */
    var frame: DoubleArray? = null; private set
    private fun range(m: CarModel, sc: Scenario, trace: List<TracePoint>, ghost: List<Vec>): DoubleArray { val f = doubleArrayOf(1e9, -1e9, 1e9, -1e9)
        fun add(p: Vec, k: Double) { f[0] = min(f[0], p.x - k); f[1] = max(f[1], p.x + k); f[2] = min(f[2], p.y - k); f[3] = max(f[3], p.y + k) }
        for (q in sc.slot.corners()) add(q, 1.6); for (p in listOf(sc.start) + trace.map { it.pose }) for (q in m.body(p).corners()) add(q, 1.2); for (p in ghost) add(p, 1.2); return f }

    override fun onDraw(c: Canvas) {
        val m = model ?: return; val sc = scenario ?: return; val T = trace
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val dur = if (T.isEmpty()) 0.0 else T.last().t
        val tt = min(dur, (System.currentTimeMillis() - t0) / 1000.0 * 2.5)
        var i = 0; while (i < T.size - 1 && T[i + 1].t <= tt) i++
        // 3D 그림은 한 장씩 받는다: 받은 장면의 시각으로 길도 그려 차와 길 끝이 어긋나지 않게
        ask?.let { a -> if (!asked && stillI != i) { asked = true; val k = i; val n = turn; val q = T.getOrNull(k); a(q?.pose ?: sc.start, q?.steeringDeg ?: 0.0) { b -> if (n == turn) { asked = false; if (b != null) { still = b; stillI = k; invalidate() } } } } }
        val pic = still; if (pic != null) i = stillI
        val tp = T.getOrNull(i); val pose = tp?.pose ?: sc.start
        val snap = GameSnapshot(Phase.DRIVING, pose, m.body(pose), tp?.steeringDeg ?: 0.0, tp?.v ?: 0.0, "", 0, tp?.t ?: 0.0, 0, 1, (tp?.v ?: 0.0) < 0, null, HazStats(), null)
        val light = !Scene.night(context)
        val map = if (pic != null) { rs.set(0f, 0f, W, H); c.drawBitmap(pic, null, rs, ps); TopDraw.mapOf(W, H, m, sc, frame) } else TopDraw.drawTopView(c, W, H, m, snap, sc, tp?.steeringDeg ?: 0.0, guide = false, blink = false, pdw = false, light = light, ghost = false, frame = frame)
        fun line(pts: List<Vec>, col: Int, lw: Float, dash: FloatArray?) { if (pts.size < 2) return
            path.reset(); pts.forEachIndexed { k, p -> if (k == 0) path.moveTo(map.px(p), map.py(p)) else path.lineTo(map.px(p), map.py(p)) }
            pLine.color = col; pLine.strokeWidth = lw; pLine.pathEffect = dash?.let { android.graphics.DashPathEffect(it, 0f) }; c.drawPath(path, pLine); pLine.pathEffect = null }
        if (ghost.isNotEmpty()) line(ghost, if (light && pic == null) Scene.rgba(30, 34, 40, 0.7) else Scene.rgba(255, 255, 255, 0.9), max(2f, 0.08f * map.scale), floatArrayOf(8f, 7f))
        run { val go = T.take(i + 1).map { Vec(it.pose.x, it.pose.y) }; val w = max(3f, 0.11f * map.scale); line(go, if (light && pic == null) Color.rgb(20, 22, 27) else Color.WHITE, w * 1.9f, null); line(go, Color.rgb(77, 139, 255), w, null) }   // 흰 테두리: 파란 차 위에서도 보이게
        // 글은 알약 바탕 위에(벽 띠와 겹쳐도 읽힌다). 간격(cm)은 다 들어간 마지막 장면에서만
        val fs = 30 * resources.displayMetrics.density; pText.textSize = fs; pText.typeface = Fonts.bold(context); val base = fs * 0.35f
        val g = gaps; if (g != null && i >= T.size - 1) { val b = m.body(pose); val u = Vec(kotlin.math.cos(pose.heading), kotlin.math.sin(pose.heading)); val sg = if (sc.forward) 1 else -1; val off = fs * 2.1 / map.scale; pText.textAlign = Paint.Align.CENTER
            fun tag(du: Double, dv: Double, cm: Int) { val p = Vec(b.c.x + u.x * du - u.y * dv, b.c.y + u.y * du + u.x * dv); val x = map.px(p); val y = map.py(p); val t = "$cm cm"; val w = pText.measureText(t) + fs * 0.8f; val h = fs * 1.5f; rs.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2); pFill.color = Color.rgb(0, 100, 255); c.drawRoundRect(rs, h / 2, h / 2, pFill); pText.color = Color.WHITE; c.drawText(t, x, y + base, pText) }
            tag(0.0, b.hy + off, g.left.cm); tag(0.0, -b.hy - off, g.right.cm); tag(sg * (b.hx + fs * 1.1 / map.scale), 0.0, g.end.cm) }
        // 부딪힌 곳: 그 순간이 지나면 빨간 점이 남는다(view.js 와 같다)
        for (h in hits) if (h.t <= (tp?.t ?: 0.0) + 0.02 || i >= T.size - 1) { val x = map.px(h.p); val y = map.py(h.p); pFill.color = Color.WHITE; c.drawCircle(x, y, fs * 0.57f, pFill); pFill.color = Color.rgb(229, 50, 45); c.drawCircle(x, y, fs * 0.43f, pFill) }
        run { val t = "파란 선 내 길, 점선 모범 길"; pText.textAlign = Paint.Align.LEFT; val w = pText.measureText(t) + fs * 1.1f; val h = fs * 1.8f; val q = fs / 3; rs.set(W - q - w, H - q - h, W - q, H - q); pFill.color = if (light) Scene.rgba(255, 255, 255, 0.88) else Scene.rgba(16, 18, 22, 0.82); c.drawRoundRect(rs, h / 2, h / 2, pFill); pText.color = if (light) Color.rgb(58, 63, 72) else Color.rgb(201, 206, 216); c.drawText(t, rs.left + fs * 0.55f, rs.centerY() + base, pText) }
    }
}
