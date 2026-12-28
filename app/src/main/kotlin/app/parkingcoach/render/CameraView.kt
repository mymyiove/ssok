package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import app.parkingcoach.game.GameEngine
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.sim.Vec
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 후방/전방 카메라 화면(view.js drawCamera): 장면 + 가이드라인(노란 조향 연동 · 파란 중립 · 빨간 0.5 m) + 거리 표시 0.5/1/2.3 m + 범퍼 띠 + 비네트 + 노이즈.
 * 카메라는 들어간 가상 기어를 따른다(R 후방 · D 전방).
 */
class CameraView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var engine: GameEngine? = null
    var snap: GameSnapshot? = null
    var steer = 0.0
    var guide = true
    /** 3D 장면이 뒤에서 그리는 중이면 여기는 비워 둔다(LiveScene) */
    var live = false
    /** 끌어서 고개 돌려 보기(도): lookYaw + 왼쪽 · lookPitch + 아래. 손을 떼면 2초 뒤 앞으로, 돌발 · 기어를 바꾸면 바로 앞으로 — 웹 S.look 과 같다 */
    var lookYaw = 0.0; private set
    var lookPitch = 0.0; private set
    private var lookD: FloatArray? = null; private var lookRev = false; private var lookHaz = false; private var lookUntil = 0L
    fun lookZero() { lookYaw = 0.0; lookPitch = 0.0; lookD = null }
    fun lookStep(rev: Boolean, haz: Boolean, now: Long) { if (rev != lookRev || haz && !lookHaz) lookZero(); lookRev = rev; lookHaz = haz
        if (lookD == null && now > lookUntil) { lookYaw *= 0.82; lookPitch *= 0.82; if (abs(lookYaw) + abs(lookPitch) < 0.3) { lookYaw = 0.0; lookPitch = 0.0 } } }
    var draggable = false
    @android.annotation.SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: android.view.MotionEvent): Boolean { if (!draggable) return false
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { lookD = floatArrayOf(e.x, e.y, lookYaw.toFloat(), lookPitch.toFloat()); parent?.requestDisallowInterceptTouchEvent(true) }
            android.view.MotionEvent.ACTION_MOVE -> lookD?.let { d -> val k = 100.0 / width; val m = if (lookRev) 60.0 else 80.0; lookYaw = (d[2] + (e.x - d[0]) * k * (if (lookRev) -1 else 1)).coerceIn(-m, m); lookPitch = (d[3] - (e.y - d[1]) * k).coerceIn(-12.0, 18.0) }   // 후방 카메라는 좌우가 뒤집힌 그림
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { lookD = null; lookUntil = System.currentTimeMillis() + 2000 } }
        return true }
    var stopMark: StopMark? = null   // 앞범퍼가 닿을 자리(초록 선 + 여기서 멈춤) — 웹 drive3d/view.js 와 같다
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 0.92); typeface = Fonts.bold(context)   /* 화면 글자와 같은 글꼴(종전 고정폭은 다른 화면과 따로 놀았다, 검수 2026-12-03) */ }
    private val pBump = Paint(Paint.ANTI_ALIAS_FLAG); private val bumpPath = android.graphics.Path()
    private var bumpH = -1f; private var bumpSh: Shader? = null
    /** 앞에 사람 · 카트가 나오면 앞 카메라를 들어 머리까지 보이게 한다(다리만 보였다). 갑자기 튀지 않게 조금씩 */
    private var lift = 0.0
    private fun front(s: GameSnapshot): Scene.CamParams { lift += ((if (s.hazard != null) 1.0 else 0.0) - lift) * 0.25; return if (lift < 0.01) Scene.FRONT else Scene.FRONT.copy(h = Scene.FRONT.h + 0.45 * lift, pitch = Scene.FRONT.pitch - Math.toRadians(30.0) * lift) }
    private fun rear(s: GameSnapshot): Scene.CamParams { lift += ((if (s.hazard != null) 1.0 else 0.0) - lift) * 0.2; return if (lift < 0.01) Scene.REAR else Scene.REAR.copy(pitch = Scene.REAR.pitch - Math.toRadians(9.0) * lift) }
    private val pEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Scene.rgba(170, 200, 255, 0.55) }
    private val pOut = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; color = Scene.rgba(10, 12, 16, 0.75); typeface = Fonts.bold(context) }

    override fun onDraw(c: Canvas) {
        if (live) return
        val e = engine ?: return; val s = snap ?: return
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val rev = s.reverse; val pose = s.pose; val spec = e.model.spec; val sc = e.scenario
        val cam = Scene.Cam(e.model.bumper(pose, rev), (if (rev) pose.heading + Math.PI else pose.heading) + Math.toRadians(lookYaw), (if (rev) rear(s) else front(s)).let { it.copy(pitch = it.pitch + Math.toRadians(lookPitch)) }, W, H)
        Scene.drawScene(cam, c, W, H, spec, s, sc, ownBody = false, blink = false)
        val sm = stopMark
        if (sm != null && sm.h == null && !rev) { val segs = cam.path(listOf(Vec(sm.x, sm.y - 2.6), Vec(sm.x, sm.y + 2.6)), 0.01); Scene.strokeSegs(c, segs, Color.rgb(0, 224, 116), W / 90)
            if (segs.isNotEmpty()) { var x0 = 1e9f; var x1 = -1e9f; var y = 0f; var n = 0; for (sg in segs) for (p in listOf(sg.first, sg.second)) { x0 = min(x0, p[0]); x1 = max(x1, p[0]); y += p[1]; n++ }
                pText.textSize = 30 * resources.displayMetrics.density; pOut.textSize = pText.textSize; pOut.strokeWidth = max(4f, W / 200); pText.textAlign = Paint.Align.CENTER; pOut.textAlign = Paint.Align.CENTER
                val cx = ((x0 + x1) / 2).coerceIn(W * 0.2f, W * 0.8f); val cy = y / n - W / 60; if (y / n < H && x1 > 0 && x0 < W) { c.drawText("여기서 멈춰요", cx, cy, pOut); c.drawText("여기서 멈춰요", cx, cy, pText) }   // 선이 보일 때만 글자를 쓴다(웹과 같다)
                pText.textAlign = Paint.Align.LEFT; pOut.textAlign = Paint.Align.LEFT } }
        if (guide && rev) {   // 가이드선 · 거리 눈금은 후진(R)에서만 — 실차도 후방 카메라에만 나온다(PM 2026-12-04 "드라이브인데 왜 눈금이")
            // 가이드는 바닥 선이라 벽·차를 만나면 거기서 끊는다(낮은 연석은 가리지 않는다) — view.js drawCamera 와 같다
            // 카메라에서 바닥점까지 시선이 장애물 상자를 지나면 그 점도 가려진다(차 옆 바닥을 지나는 선이 차 몸통 위에 그려지던 것, 에뮬레이터 2026-11-03) — view.js sight 와 같다
            val eye = e.model.bumper(pose, rev)
            // 점마다 Vec·배열을 만들지 않게 좌표로 잰다(가이드 한 줄에 수백 점, 에뮬레이터 2026-11-03 메모리)
            fun blocked(px: Double, py: Double): Boolean {
                for (o in sc.obstacles) { if (o.label == "연석") continue; val b = o.box; val cs = cos(b.heading); val sn = sin(b.heading)
                    val vx = (px - b.c.x) * cs + (py - b.c.y) * sn; val vy = -(px - b.c.x) * sn + (py - b.c.y) * cs
                    if (abs(vx) <= b.hx + 0.01 && abs(vy) <= b.hy + 0.01) return true   // 상자 위(= distTo < 0.01)
                    val ux = (eye.x - b.c.x) * cs + (eye.y - b.c.y) * sn; val uy = -(eye.x - b.c.x) * sn + (eye.y - b.c.y) * cs
                    var t0 = 0.0; var t1 = 0.98; var hit = true
                    for (i in 0..1) { val u = if (i == 0) ux else uy; val v = if (i == 0) vx else vy; val h = if (i == 0) b.hx else b.hy; val d = v - u
                        if (abs(d) < 1e-9) { if (abs(u) > h) { hit = false; break }; continue }
                        var lo = (-h - u) / d; var hi = (h - u) / d; if (lo > hi) { val t = lo; lo = hi; hi = t }; t0 = max(t0, lo); t1 = min(t1, hi); if (t0 > t1) { hit = false; break } }
                    if (hit) return true }
                return false }
            fun hitOn(p: Vec, q: Vec): Vec? { val n = max(1, Math.ceil(hypot(q.x - p.x, q.y - p.y) / 0.05).toInt()); for (i in 1..n) { val t = i.toDouble() / n; val x = p.x + (q.x - p.x) * t; val y = p.y + (q.y - p.y) * t; if (blocked(x, y)) return Vec(x, y) }; return null }
            fun cut(pts: List<Vec>): List<Vec> { for (k in 1 until pts.size) { val h = hitOn(pts[k - 1], pts[k]); if (h != null) return pts.subList(0, k) + h }; return pts }
            fun pr(st: Double, range: Double, n: Int, col: Int, lw: Float, dash: FloatArray? = null) { val (L, R) = e.model.predictedPath(pose, st, rev, range, n)
                Scene.strokeSegs(c, cam.path(cut(L), 0.01), col, lw, dash); Scene.strokeSegs(c, cam.path(cut(R), 0.01), col, lw, dash) }
            pr(0.0, 3.0, 2, Scene.rgba(80, 170, 255, 0.95), W / 320, floatArrayOf(W / 90, W / 140)); pr(steer, 2.5, 30, Color.rgb(255, 210, 40), W / 190); pr(steer, 0.5, 6, Color.rgb(255, 77, 77), W / 190)
            val (a, b) = if (rev) e.model.rearCorners(pose) else e.model.frontCorners(pose); val dir = if (rev) -1.0 else 1.0
            pText.textSize = 30 * resources.displayMetrics.density
            // 거리 글자는 가로선 바깥 끝에: 휘는 노란 선과 겹치지 않는 쪽(view.js 와 같다)
            val px = pText.textSize; val yel = ArrayList<FloatArray>(); run { val (l, r) = e.model.predictedPath(pose, steer, rev, 2.5, 60); for (q in listOf(l, r)) for (sg in cam.path(cut(q), 0.01)) { yel += floatArrayOf(sg.first[0].toFloat(), sg.first[1].toFloat()); yel += floatArrayOf(sg.second[0].toFloat(), sg.second[1].toFloat()) } }
            class Row(val t: String, val w: Float, val at: List<FloatArray>); val rows = ArrayList<Row>()
            for (d in doubleArrayOf(0.5, 1.0, 2.3)) { val bk = Vec(cos(pose.heading) * d * dir, sin(pose.heading) * d * dir)
                val m = Vec((a.x + b.x) / 2, (a.y + b.y) / 2); if (hitOn(m, m + bk) != null) continue
                val segs = cam.path(listOf(a + bk, b + bk), 0.01); Scene.strokeSegs(c, segs, Scene.rgba(255, 255, 255, 0.9), W / 480)
                if (segs.isEmpty()) continue
                val p0 = segs[0].first; val p1 = segs[0].second; val l = if (p0[0] < p1[0]) p0 else p1; val r = if (p0[0] < p1[0]) p1 else p0
                val t = (if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()) + " m"; val w = pText.measureText(t)
                rows += Row(t, w, listOf(floatArrayOf((l[0] - px * 0.9 - w).toFloat(), l[1].toFloat()), floatArrayOf((r[0] + px * 0.9).toFloat(), r[1].toFloat()))) }
            fun clear(q: FloatArray, w: Float) = q[0] >= 8 && q[0] + w <= W - 8 && q[1] <= H - 6 && yel.none { it[0] > q[0] - W / 90 && it[0] < q[0] + w + W / 90 && it[1] > q[1] - px * 0.85 - W / 90 && it[1] < q[1] + W / 90 }
            val sd = if (rows.count { clear(it.at[0], it.w) } >= rows.count { clear(it.at[1], it.w) }) 0 else 1
            pOut.textSize = px; pOut.strokeWidth = max(3f, W / 260); val al = pText.textAlign; val ol = pOut.textAlign; pText.textAlign = Paint.Align.LEFT; pOut.textAlign = Paint.Align.LEFT
            for (o in rows) { val q = listOf(o.at[sd], o.at[1 - sd]).firstOrNull { clear(it, o.w) } ?: continue; c.drawText(o.t, q[0], q[1], pOut); c.drawText(o.t, q[0], q[1], pText) }   // 글자 테두리: 흰 주차선 위에서도 읽히게
            pText.textAlign = al; pOut.textAlign = ol
        }
        if (sc.env == "rain") Scene.drawRain(c, W, H); if (sc.env == "night") Scene.drawNight(c, W, H)
        // 화면 아래 파란 범퍼 띠는 뺐다(PM 2026-12-03, 웹 시안과 같다): 빨간 0.5 m 구간이 내 차 끝을 알려 준다
        Scene.vignette(c, W, H, H * 0.45f, H * 0.95f, 0.55)
        Scene.noiseOver(c, W, H, 0.07)
    }
}
