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
    var model: CarModel? = null
    var scenario: Scenario? = null
    var trace: List<TracePoint> = emptyList()
    var ghost: List<Vec> = emptyList()
    /** 3D 그림을 청하는 곳(자세, 핸들, 받는 곳). 없으면 종전 그림 */
    var ask: ((app.parkingcoach.sim.Pose, Double, (android.graphics.Bitmap?) -> Unit) -> Unit)? = null
    private var still: android.graphics.Bitmap? = null; private var stillI = -1; private var asked = false; private var turn = 0; private val rs = android.graphics.RectF(); private val ps = Paint(Paint.FILTER_BITMAP_FLAG)
    private var t0 = 0L
    init { Sprites.attach(this) }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    fun play() { t0 = System.currentTimeMillis(); invalidate() }
    fun set(model: CarModel, sc: Scenario, trace: List<TracePoint>, ghost: List<Vec>) { this.model = model; this.scenario = sc; this.trace = trace; this.ghost = ghost; frame = range(model, sc, trace, ghost); still = null; stillI = -1; asked = false; turn++; play() }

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
        if (ghost.isNotEmpty()) line(ghost, if (light && pic == null) Scene.rgba(30, 34, 40, 0.7) else Scene.rgba(255, 255, 255, 0.75), max(2f, 0.08f * map.scale), floatArrayOf(8f, 7f))
        run { val go = T.take(i + 1).map { Vec(it.pose.x, it.pose.y) }; val w = max(3f, 0.11f * map.scale); line(go, if (light && pic == null) Color.rgb(20, 22, 27) else Color.WHITE, w * 1.9f, null); line(go, Scene.rgba(80, 170, 255, 1.0), w, null) }   // 흰 테두리: 파란 차 위에서도 보이게
        val d = resources.displayMetrics.density; pText.textSize = 20 * d; pText.color = if (light) Scene.rgba(20, 22, 27, 0.9) else Scene.rgba(255, 255, 255, 0.92); pText.textAlign = Paint.Align.LEFT
        // 아래 줄: 왼쪽 = 시각 · 핸들, 오른쪽 = 선 견본 + 이름(그림의 선과 같은 색·모양)
        val st = tp?.steeringDeg ?: 0.0; val by = H - 20 * d
        c.drawText("%.1f초 · 핸들 %s%d°".format(tp?.t ?: 0.0, if (st >= 0) "+" else "", Math.round(st)), 20 * d, by, pText)
        var x = W - 20 * d; fun key(name: String, col: Int, dash: FloatArray?) { x -= pText.measureText(name); c.drawText(name, x, by, pText); x -= 40 * d; path.reset(); path.moveTo(x, by - 7 * d); path.lineTo(x + 32 * d, by - 7 * d); pLine.color = col; pLine.strokeWidth = 4 * d; pLine.pathEffect = dash?.let { android.graphics.DashPathEffect(it, 0f) }; c.drawPath(path, pLine); pLine.pathEffect = null; x -= 24 * d }
        if (ghost.isNotEmpty()) key("모범 길", if (light) Scene.rgba(30, 34, 40, 0.7) else Scene.rgba(255, 255, 255, 0.85), floatArrayOf(8 * d, 8 * d)); key("내가 간 길", Scene.rgba(80, 170, 255, 1.0), null)
    }
}
